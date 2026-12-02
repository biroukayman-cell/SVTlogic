package com.example.data.repository

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.example.core.AppUpdateUrlHelper
import com.example.core.AuthSessionDraft
import com.example.core.OperationType
import com.example.core.SupabaseClientProvider
import com.example.core.SvtBackgroundNotificationWorker
import com.example.core.handleFirestoreError
import com.example.core.isPermissionDeniedError
import com.example.core.isQuotaExceededError
import com.example.data.badges.BadgeEngine
import com.example.data.badges.SvtBadgeDefinition
import com.example.data.model.Announcement
import com.example.data.model.AppUpdateRelease
import com.example.data.model.ClassCode
import com.example.data.model.CourseResource
import com.example.data.model.CustomGlossaryEntry
import com.example.data.model.Enrollment
import com.example.data.model.Establishment
import com.example.data.model.PrivateMessage
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.QuizQuestion
import com.example.data.model.RosterStudent
import com.example.data.model.StudentNotification
import com.example.data.model.SvtClass
import com.example.data.model.SvtTimestamp
import com.example.data.model.UserProfile
import com.example.data.model.VideoTracking
import com.example.data.offline.OfflineStorageManager
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class ResourceUploadTooLargeException(
    val sizeBytes: Long,
    val maxBytes: Long
) : IllegalStateException("File size $sizeBytes exceeds max allowed $maxBytes bytes")

class ResourceReadException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

class SvtRepository(
    private val clientProvider: () -> SupabaseClient = { SupabaseClientProvider.client }
) {
    private val client: SupabaseClient
        get() = clientProvider()

    private val videoTrackingMutex = Mutex()

    constructor(context: Context) : this({ SupabaseClientProvider.client })

    private fun requireUserId(): String {
        return SupabaseClientProvider.currentUserIdOrNull()
            ?: throw IllegalStateException("User must be signed in before accessing Supabase.")
    }

    private fun notifyTableChanged(vararg tables: String) {
        if (tables.isNotEmpty()) {
            tableInvalidations.tryEmit(tables.toSet())
        }
    }

    private suspend fun <T> withTransientRetry(
        op: OperationType,
        path: String,
        block: suspend () -> T
    ): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isQuotaExceededError(e)) {
                    handleFirestoreError(e, op, path)
                    throw e
                }
                val restErr = generateSequence<Throwable>(e) { it.cause }
                    .filterIsInstance<PostgrestRestException>()
                    .firstOrNull()
                val statusCode = restErr?.statusCode
                val needsSessionRefresh = statusCode == 401 ||
                    e.message.orEmpty().contains("JWT", ignoreCase = true) ||
                    restErr?.message.orEmpty().contains("JWT", ignoreCase = true)
                val isTransient = statusCode == 408 || statusCode == 502 || statusCode == 503 || statusCode == 504 ||
                    e is java.io.IOException ||
                    needsSessionRefresh ||
                    (isPermissionDeniedError(e) && attempt < 1)
                if (isTransient && attempt < 2) {
                    attempt++
                    if (needsSessionRefresh) {
                        SupabaseClientProvider.refreshSession()
                    }
                    delay(450L * attempt)
                } else {
                    handleFirestoreError(e, op, path)
                    throw e
                }
            }
        }
    }

    private fun <T> observeOnDemandTable(
        table: String,
        op: OperationType,
        path: String,
        fetcher: suspend () -> T
    ): Flow<T> = observeOnDemandFlow(
        table = table,
        invalidations = tableInvalidations
    ) {
        withTransientRetry(op, path, fetcher)
    }

    private fun <T> observeRealtimeTable(
        table: String,
        channelKey: String,
        op: OperationType,
        path: String,
        fetcher: suspend () -> T
    ): Flow<T> = channelFlow {
        send(withTransientRetry(op, path, fetcher))

        val localJob = launch {
            tableInvalidations
                .filter { table in it }
                .collectLatest {
                    val refreshed = runCatching { withTransientRetry(op, path, fetcher) }.getOrNull()
                    if (refreshed != null) {
                        send(refreshed)
                    }
                }
        }

        val channel = client.realtime.channel("svt_${table}_$channelKey")
        val changesFlow = channel.postgresChangeFlow<PostgresAction>(schema = "public") {
            this.table = table
        }
        val realtimeJob = launch {
            runCatching {
                channel.subscribe()
                changesFlow.collect {
                    val refreshed = runCatching { withTransientRetry(op, path, fetcher) }.getOrNull()
                    if (refreshed != null) {
                        send(refreshed)
                    }
                }
            }
        }

        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            localJob.cancel()
            realtimeJob.cancel()
            withContext(NonCancellable) {
                runCatching { channel.unsubscribe() }
                runCatching { client.realtime.removeChannel(channel) }
            }
        }
    }

    private fun toJsonStringArray(values: List<String>): JsonArray {
        return buildJsonArray {
            values.forEach { add(JsonPrimitive(it)) }
        }
    }

    // ---------------------------------------------------------
    // 1. User Profile & Streak
    // ---------------------------------------------------------
    fun observeUserProfile(userId: String): Flow<UserProfile?> = observeOnDemandTable(
        table = "users",
        op = OperationType.GET,
        path = "users/$userId"
    ) {
        client.postgrest.from("users")
            .select {
                filter { eq("id", userId) }
            }
            .decodeSingleOrNull<UserProfile>()
    }

    suspend fun createUserProfile(
        fullName: String,
        phoneNumber: String,
        role: String,
        avatarUrl: String? = null,
        massarNumber: String = "",
        birthDate: String = "",
        email: String = "",
        establishment: String = "",
        mustChangePassword: Boolean = false,
        boundDeviceId: String = "",
        boundDeviceModel: String = ""
    ): UserProfile {
        val uid = requireUserId()
        val today = todayDateString()
        val cleanFullName = clampMinMax(fullName, "Utilisateur SVT", 2, 100)
        val cleanPhone = phoneNumber.trim().take(30)
        val cleanMassar = massarNumber.trim().take(40)
        val cleanBirthDate = birthDate.trim().take(30)
        val rawEmail = email.trim()
        val cleanEmail = (if (role == "student" && rawEmail.isBlank()) {
            AuthSessionDraft.defaultStudentTaalimEmail(cleanMassar)
        } else {
            rawEmail
        }).take(150)
        val cleanEstablishment = establishment.trim().take(150)
        val isVerifiedOwnerAdmin = SupabaseClientProvider.currentUserEmailOrNull()
            .equals(SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL, ignoreCase = true) &&
            SupabaseClientProvider.isCurrentEmailVerified()
        val teacherStatus = if (role == "teacher") {
            if (isVerifiedOwnerAdmin) "approved" else "pending"
        } else {
            "approved"
        }
        val acceptedTerms = role != "student"
        val cleanDeviceId = if (role == "student") sanitizeId(boundDeviceId, 128) else ""
        val cleanDeviceModel = if (role == "student") boundDeviceModel.trim().take(100) else ""
        val nowIso = SvtTimestamp.nowIsoString()

        try {
            val existingObj = runCatching {
                client.postgrest.from("users")
                    .select { filter { eq("id", uid) } }
                    .decodeSingleOrNull<UserProfile>()
            }.getOrNull()

            if (existingObj != null) {
                val existingBoundId = existingObj.boundDeviceId.trim()
                val resolvedAvatar = avatarUrl?.takeIf { it.isNotBlank() } ?: existingObj.avatarUrl
                client.postgrest.from("users").update({
                    set("full_name", cleanFullName)
                    set("phone_number", cleanPhone)
                    set("massar_code", cleanMassar)
                    set("birth_date", cleanBirthDate)
                    set("email", cleanEmail)
                    set("establishment", cleanEstablishment)
                    set("must_change_password", mustChangePassword)
                    if (!avatarUrl.isNullOrBlank()) {
                        set("avatar_url", avatarUrl)
                    }
                    if (existingBoundId.isBlank() && cleanDeviceId.isNotBlank()) {
                        set("device_id", cleanDeviceId)
                        set("device_model", cleanDeviceModel)
                    }
                    set("updated_at", nowIso)
                }) {
                    filter { eq("id", uid) }
                }
                notifyTableChanged("users")
                return existingObj.copy(
                    id = uid,
                    userId = uid,
                    fullName = cleanFullName,
                    phoneNumber = cleanPhone,
                    massarNumber = cleanMassar,
                    birthDate = cleanBirthDate,
                    email = cleanEmail,
                    establishment = cleanEstablishment,
                    mustChangePassword = mustChangePassword,
                    avatarUrl = resolvedAvatar,
                    boundDeviceId = existingBoundId.ifBlank { cleanDeviceId },
                    boundDeviceModel = if (existingBoundId.isBlank()) cleanDeviceModel else existingObj.boundDeviceModel
                )
            }

            val created = UserProfile(
                id = uid,
                userId = uid,
                fullName = cleanFullName,
                phoneNumber = cleanPhone,
                role = role,
                massarNumber = cleanMassar,
                birthDate = cleanBirthDate,
                email = cleanEmail,
                establishment = cleanEstablishment,
                teacherStatus = teacherStatus,
                mustChangePassword = mustChangePassword,
                acceptedTerms = acceptedTerms,
                avatarUrl = avatarUrl?.takeIf { it.isNotBlank() },
                xp = 0L,
                loginStreak = 1L,
                lastLoginDate = today,
                unlockedBadgeIds = emptyList(),
                boundDeviceId = cleanDeviceId,
                boundDeviceModel = cleanDeviceModel,
                createdAt = SvtTimestamp.now(),
                updatedAt = SvtTimestamp.now()
            )
            client.postgrest.from("users").insert(created)
            notifyTableChanged("users")
            return created
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users/$uid")
            throw e
        }
    }

    suspend fun bindStudentDeviceIfUnbound(deviceId: String, deviceModel: String): Boolean {
        val uid = requireUserId()
        val cleanId = sanitizeId(deviceId, 128)
        val cleanModel = deviceModel.trim().take(100)
        require(cleanId.isNotBlank()) { "Device ID cannot be blank" }
        return try {
            val snap = runCatching {
                client.postgrest.from("users")
                    .select { filter { eq("id", uid) } }
                    .decodeSingleOrNull<UserProfile>()
            }.getOrNull()
            val existingId = snap?.boundDeviceId.orEmpty().trim()
            if (existingId.isNotBlank()) {
                return existingId == cleanId
            }
            client.postgrest.from("users").update({
                set("device_id", cleanId)
                set("device_model", cleanModel)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", uid) }
            }
            notifyTableChanged("users")
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            throw e
        }
    }

    suspend fun resetStudentBoundDevice(studentId: String) {
        requireUserId()
        require(studentId.isNotBlank()) { "Student ID cannot be blank" }
        try {
            client.postgrest.from("users").update({
                set("device_id", "")
                set("device_model", "")
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", studentId) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$studentId")
            throw e
        }
    }

    suspend fun updateProfileInfo(
        fullName: String,
        phoneNumber: String,
        avatarUrl: String?,
        birthDate: String? = null,
        mustChangePassword: Boolean? = null,
        email: String? = null,
        skipQrLockCheck: Boolean = false
    ) {
        val uid = requireUserId()

        val effectiveName = if (skipQrLockCheck) {
            fullName.trim()
        } else {
            val existingEnrollment = runCatching {
                client.postgrest.from("enrollments")
                    .select { filter { eq("id", uid) } }
                    .decodeSingleOrNull<Enrollment>()
            }.getOrNull()
            val enrolledViaQr = existingEnrollment != null && existingEnrollment.qrToken.isNotBlank()
            if (enrolledViaQr) {
                val currentProfile = runCatching {
                    client.postgrest.from("users")
                        .select { filter { eq("id", uid) } }
                        .decodeSingleOrNull<UserProfile>()
                }.getOrNull()
                val storedName = currentProfile?.fullName.orEmpty().trim()
                storedName.ifBlank { fullName.trim() }
            } else {
                fullName.trim()
            }
        }

        val clampedName = clampMinMax(effectiveName, "Utilisateur SVT", 2, 100)
        try {
            client.postgrest.from("users").update({
                set("full_name", clampedName)
                set("phone_number", phoneNumber.trim().take(30))
                if (!avatarUrl.isNullOrBlank()) {
                    set("avatar_url", avatarUrl)
                }
                if (birthDate != null) {
                    set("birth_date", birthDate.trim().take(30))
                }
                if (mustChangePassword != null) {
                    set("must_change_password", mustChangePassword)
                }
                if (email != null) {
                    set("email", email.trim().take(150))
                }
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", uid) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            throw e
        }
    }

    suspend fun updateProfileAvatar(avatarUrl: String) {
        val uid = requireUserId()
        try {
            client.postgrest.from("users").update({
                set("avatar_url", avatarUrl)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", uid) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            throw e
        }
    }

    fun observeAllTeachers(): Flow<List<UserProfile>> = observeOnDemandTable(
        table = "users",
        op = OperationType.LIST,
        path = "users"
    ) {
        client.postgrest.from("users")
            .select {
                filter { eq("role", "teacher") }
            }
            .decodeList<UserProfile>()
            .sortedWith(
                compareBy<UserProfile>(
                    { when (it.teacherStatus) { "pending" -> 0; "rejected" -> 1; else -> 2 } },
                    { -(it.createdAt?.seconds ?: 0L) }
                )
            )
    }

    suspend fun updateTeacherApprovalStatus(teacherUserId: String, status: String) {
        requireUserId()
        require(status in setOf("pending", "approved", "rejected")) { "Invalid teacher status" }
        try {
            client.postgrest.from("users").update({
                set("status", status)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", teacherUserId) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$teacherUserId")
            throw e
        }
    }

    suspend fun markPasswordChanged(mustChange: Boolean = false) {
        val uid = requireUserId()
        try {
            client.postgrest.from("users").update({
                set("must_change_password", mustChange)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", uid) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            throw e
        }
    }

    suspend fun acceptTermsOfUse() {
        val uid = requireUserId()
        try {
            client.postgrest.from("users").update({
                set("accepted_terms", true)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter { eq("id", uid) }
            }
            notifyTableChanged("users")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
            throw e
        }
    }

    suspend fun refreshLoginStreakAndEvaluateBadges(
        profile: UserProfile,
        attempts: List<QuizAttempt>,
        videoTrackings: List<VideoTracking>,
        teacherId: String
    ): List<SvtBadgeDefinition> {
        val uid = requireUserId()
        if (profile.userId != uid) return emptyList()

        val today = todayDateString()
        val yesterday = yesterdayDateString()
        var newStreak = profile.loginStreak
        var streakChanged = false

        if (profile.lastLoginDate != today) {
            newStreak = if (profile.lastLoginDate == yesterday) {
                profile.loginStreak + 1L
            } else {
                1L
            }
            streakChanged = true
        }

        val updatedProfileForEval = profile.copy(
            loginStreak = newStreak,
            lastLoginDate = today
        )

        val newlyUnlocked = if (profile.role == "student") {
            BadgeEngine.evaluateUnlockedBadges(updatedProfileForEval, attempts, videoTrackings)
        } else {
            emptyList()
        }

        if (streakChanged || newlyUnlocked.isNotEmpty()) {
            val addedXp = newlyUnlocked.sumOf { it.xpReward }
            val mergedBadges = (profile.unlockedBadgeIds + newlyUnlocked.map { it.id }).distinct()
            try {
                client.postgrest.from("users").update({
                    set("streak_days", newStreak)
                    set("last_login_date", today)
                    set("xp", profile.xp + addedXp)
                    set("badges", mergedBadges)
                    set("updated_at", SvtTimestamp.nowIsoString())
                }) {
                    filter { eq("id", uid) }
                }
                notifyTableChanged("users")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, OperationType.UPDATE, "users/$uid")
                throw e
            }
        }
        return newlyUnlocked
    }

    // ---------------------------------------------------------
    // 2. Classes & QR Codes (Teacher + Student Lookup)
    // ---------------------------------------------------------
    fun observeTeacherClasses(teacherId: String): Flow<List<SvtClass>> = observeOnDemandTable(
        table = "classes",
        op = OperationType.LIST,
        path = "classes"
    ) {
        client.postgrest.from("classes")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<SvtClass>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeClassById(classId: String): Flow<SvtClass?> = observeOnDemandTable(
        table = "classes",
        op = OperationType.GET,
        path = "classes/$classId"
    ) {
        client.postgrest.from("classes")
            .select {
                filter { eq("id", classId) }
            }
            .decodeSingleOrNull<SvtClass>()
    }

    // ---------------------------------------------------------
    // 1b. Establishments (Teacher Schools / Centers)
    // ---------------------------------------------------------
    fun observeTeacherEstablishments(teacherId: String): Flow<List<Establishment>> = observeOnDemandTable(
        table = "establishments",
        op = OperationType.LIST,
        path = "establishments"
    ) {
        client.postgrest.from("establishments")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<Establishment>()
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }

    suspend fun createEstablishment(
        teacherName: String,
        name: String,
        city: String = ""
    ): Establishment {
        val uid = requireUserId()
        val estId = "est_${UUID.randomUUID().toString().take(8)}"
        val cleanTeacher = teacherName.trim().ifBlank { "Professeur" }.take(100)
        val cleanName = name.trim().take(120)
        val cleanCity = city.trim().take(100)
        require(cleanName.length >= 2) { "Establishment name must be at least 2 characters" }
        val now = SvtTimestamp.now()
        val created = Establishment(
            id = estId,
            teacherId = uid,
            teacherName = cleanTeacher,
            name = cleanName,
            city = cleanCity,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("establishments").insert(created)
            notifyTableChanged("establishments")
            return created
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "establishments/$estId")
            throw e
        }
    }

    suspend fun updateEstablishment(
        establishmentId: String,
        name: String,
        city: String = ""
    ) {
        val uid = requireUserId()
        val cleanName = name.trim().take(120)
        val cleanCity = city.trim().take(100)
        require(establishmentId.isNotBlank() && cleanName.length >= 2) {
            "Establishment name must be at least 2 characters"
        }
        val nowIso = SvtTimestamp.nowIsoString()
        try {
            client.postgrest.from("establishments").update({
                set("name", cleanName)
                set("city", cleanCity)
                set("updated_at", nowIso)
            }) {
                filter {
                    eq("id", establishmentId)
                    eq("teacher_id", uid)
                }
            }
            client.postgrest.from("classes").update({
                set("establishment_name", cleanName)
                set("updated_at", nowIso)
            }) {
                filter {
                    eq("teacher_id", uid)
                    eq("establishment_id", establishmentId)
                }
            }
            notifyTableChanged("establishments", "classes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "establishments/$establishmentId")
            throw e
        }
    }

    suspend fun deleteEstablishment(establishmentId: String) {
        val uid = requireUserId()
        if (establishmentId.isBlank()) return
        try {
            client.postgrest.from("classes").update({
                set("establishment_id", "")
                set("establishment_name", "")
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("teacher_id", uid)
                    eq("establishment_id", establishmentId)
                }
            }
            client.postgrest.from("establishments").delete {
                filter {
                    eq("id", establishmentId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("establishments", "classes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "establishments/$establishmentId")
            throw e
        }
    }

    suspend fun createClass(
        teacherName: String,
        name: String,
        level: String,
        academicYear: String,
        establishmentId: String = "",
        establishmentName: String = "",
        preferredQrToken: String = ""
    ): SvtClass {
        val uid = requireUserId()
        val classId = "cls_${UUID.randomUUID().toString().take(8)}"
        val cleanPreferred = preferredQrToken.trim().take(64)
        val canTryPreferred = cleanPreferred.length >= 4 && VALID_CLASS_CODE_ID_REGEX.matches(cleanPreferred) &&
            runCatching {
                client.postgrest.from("class_codes")
                    .select { filter { eq("id", cleanPreferred) } }
                    .decodeSingleOrNull<ClassCode>() == null
            }.getOrDefault(false)
        val initialQrToken = if (canTryPreferred) {
            cleanPreferred
        } else {
            "SVT-${UUID.randomUUID().toString().replace("-", "").take(8).uppercase(Locale.US)}"
        }
        val cleanTeacher = teacherName.trim().ifBlank { "Professeur" }.take(100)
        val cleanName = clampMinMax(name, "Classe SVT", 2, 100)
        val cleanYear = clampMinMax(academicYear, "2025-2026", 2, 30)
        val cleanLevel = level.trim().ifBlank { "SVT" }.take(50)
        val cleanEstId = establishmentId.trim().take(128)
        val cleanEstName = if (cleanEstId.isNotEmpty()) establishmentName.trim().take(120) else ""
        val now = SvtTimestamp.now()

        suspend fun insertWithToken(token: String): SvtClass {
            val svtClass = SvtClass(
                id = classId,
                teacherId = uid,
                teacherName = cleanTeacher,
                name = cleanName,
                academicYear = cleanYear,
                level = cleanLevel,
                qrToken = token,
                establishmentId = cleanEstId,
                establishmentName = cleanEstName,
                visibleLabDomains = SvtClass.DEFAULT_LAB_DOMAINS,
                createdAt = now,
                updatedAt = now
            )
            val classCode = ClassCode(
                id = token,
                classId = classId,
                className = cleanName,
                academicYear = cleanYear,
                teacherId = uid,
                teacherName = cleanTeacher,
                isActive = true,
                createdAt = now
            )
            client.postgrest.from("classes").insert(svtClass)
            client.postgrest.from("class_codes").insert(classCode)
            return svtClass
        }

        try {
            val created = try {
                insertWithToken(initialQrToken)
            } catch (e: CancellationException) {
                throw e
            } catch (dupEx: Exception) {
                val msg = dupEx.message.orEmpty()
                val isDuplicate = canTryPreferred && (
                    msg.contains("23505") ||
                        msg.contains("duplicate key", ignoreCase = true) ||
                        msg.contains("unique constraint", ignoreCase = true)
                    )
                if (!isDuplicate) throw dupEx
                // Clean up partial class row if class_codes conflicted, then retry with a fresh token
                runCatching {
                    client.postgrest.from("classes").delete {
                        filter {
                            eq("id", classId)
                            eq("teacher_id", uid)
                        }
                    }
                }
                val fallbackToken = "SVT-${UUID.randomUUID().toString().replace("-", "").take(8).uppercase(Locale.US)}"
                insertWithToken(fallbackToken)
            }
            notifyTableChanged("classes", "class_codes")
            return created
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "classes/$classId")
            throw e
        }
    }

    suspend fun updateClassDetails(
        svtClass: SvtClass,
        name: String,
        level: String,
        academicYear: String,
        establishmentId: String,
        establishmentName: String
    ) {
        val uid = requireUserId()
        val cleanName = name.trim().take(100)
        val cleanLevel = level.trim().ifBlank { "SVT" }.take(50)
        val cleanYear = academicYear.trim().ifBlank { "2025-2026" }.take(30)
        val cleanEstId = establishmentId.trim().take(128)
        val cleanEstName = if (cleanEstId.isNotEmpty()) establishmentName.trim().take(120) else ""
        require(svtClass.id.isNotBlank() && cleanName.length >= 2) {
            "Class name must be at least 2 characters"
        }
        try {
            client.postgrest.from("classes").update({
                set("name", cleanName)
                set("level", cleanLevel)
                set("academic_year", cleanYear)
                set("establishment_id", cleanEstId)
                set("establishment_name", cleanEstName)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("id", svtClass.id)
                    eq("teacher_id", uid)
                }
            }
            if (svtClass.qrToken.isNotBlank() &&
                (svtClass.name.trim() != cleanName || svtClass.academicYear.trim() != cleanYear)
            ) {
                runCatching {
                    client.postgrest.from("class_codes").update({
                        set("class_name", cleanName)
                        set("academic_year", cleanYear)
                    }) {
                        filter {
                            eq("id", svtClass.qrToken)
                            eq("teacher_id", uid)
                        }
                    }
                }
            }
            notifyTableChanged("classes", "class_codes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "classes/${svtClass.id}")
            throw e
        }
    }

    suspend fun updateClassLabDomains(classId: String, domains: List<String>) {
        val uid = requireUserId()
        val sanitized = domains.map { it.trim() }.filter { it in SvtClass.DEFAULT_LAB_DOMAINS }.distinct()
        require(sanitized.isNotEmpty()) { "At least one Labo SVT domain must remain selected." }
        try {
            client.postgrest.from("classes").update({
                set("visible_domains", sanitized)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("id", classId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("classes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "classes/$classId")
            throw e
        }
    }

    suspend fun lookupClassByQrToken(qrToken: String): ClassCode? {
        requireUserId()
        val clean = qrToken.trim()
        if (clean.isEmpty()) return null
        val candidates = listOf(clean, clean.uppercase(Locale.US))
            .distinct()
            .filter { VALID_CLASS_CODE_ID_REGEX.matches(it) }
        if (candidates.isEmpty()) return null
        var lastPath = "class_codes/${candidates.first()}"
        return try {
            for (candidate in candidates) {
                lastPath = "class_codes/$candidate"
                val found = client.postgrest.from("class_codes")
                    .select {
                        filter {
                            eq("id", candidate)
                            eq("is_active", true)
                        }
                    }
                    .decodeSingleOrNull<ClassCode>()
                if (found != null) {
                    return found
                }
            }
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, lastPath)
            null
        }
    }

    suspend fun deleteClassCascade(svtClass: SvtClass) {
        val uid = requireUserId()
        val classId = svtClass.id
        require(classId.isNotBlank()) { "Class ID cannot be blank" }
        try {
            // Delete Storage files belonging to this class's resources cleanly first
            val classResources = runCatching {
                client.postgrest.from("resources")
                    .select {
                        filter {
                            eq("teacher_id", uid)
                            eq("class_id", classId)
                        }
                    }
                    .decodeList<CourseResource>()
            }.getOrDefault(emptyList())
            classResources.forEach { res ->
                deleteStorageObjectForResource(res.fileUrl)
            }

            // PostgreSQL ON DELETE CASCADE removes child rows across enrollments, rosters, quizzes, attempts, resources, video_tracking, announcements, private_messages, app_updates, class_codes
            client.postgrest.from("classes").delete {
                filter {
                    eq("id", classId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged(
                "classes",
                "class_codes",
                "enrollments",
                "class_rosters",
                "quizzes",
                "quiz_attempts",
                "resources",
                "video_tracking",
                "announcements",
                "private_messages",
                "app_updates"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "classes/$classId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 3. Enrollments (Realtime + QR Join + Teacher Validation)
    // ---------------------------------------------------------
    fun observeStudentEnrollment(studentId: String): Flow<Enrollment?> = observeRealtimeTable(
        table = "enrollments",
        channelKey = "stu_$studentId",
        op = OperationType.GET,
        path = "enrollments/$studentId"
    ) {
        client.postgrest.from("enrollments")
            .select {
                filter { eq("id", studentId) }
            }
            .decodeSingleOrNull<Enrollment>()
    }

    fun observeTeacherEnrollments(teacherId: String): Flow<List<Enrollment>> = observeRealtimeTable(
        table = "enrollments",
        channelKey = "tch_$teacherId",
        op = OperationType.LIST,
        path = "enrollments"
    ) {
        client.postgrest.from("enrollments")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<Enrollment>()
            .sortedByDescending { it.requestedAt ?: SvtTimestamp(0L, 0) }
    }

    suspend fun requestEnrollment(
        classCode: ClassCode,
        studentName: String,
        studentPhone: String,
        massarNumber: String = "",
        qrToken: String = ""
    ): Enrollment {
        val uid = requireUserId()
        val resolvedToken = classCode.id.trim().ifBlank { qrToken.trim() }.take(64)
        val status = if (resolvedToken.isNotBlank()) "approved" else "pending"
        val cleanName = clampMinMax(studentName, "Élève SVT", 2, 100)
        val cleanPhone = studentPhone.trim().take(30)
        val cleanMassar = massarNumber.trim().take(40)
        val cleanClassName = clampMinMax(classCode.className, "Classe SVT", 2, 100)
        val cleanTeacherName = classCode.teacherName.trim().ifBlank { "Professeur" }.take(100)
        val now = SvtTimestamp.now()
        val enrollment = Enrollment(
            id = uid,
            studentId = uid,
            classId = classCode.classId,
            className = cleanClassName,
            teacherId = classCode.teacherId,
            teacherName = cleanTeacherName,
            studentName = cleanName,
            studentPhone = cleanPhone,
            massarNumber = cleanMassar,
            qrToken = resolvedToken,
            status = status,
            requestedAt = now,
            validatedAt = if (resolvedToken.isNotBlank()) now else null,
            updatedAt = now
        )
        try {
            // Clear any prior enrollment row first so RLS INSERT checks apply cleanly
            runCatching {
                client.postgrest.from("enrollments").delete {
                    filter { eq("id", uid) }
                }
            }
            client.postgrest.from("enrollments").insert(enrollment)
            notifyTableChanged("enrollments", "classes", "quizzes", "resources", "announcements", "glossary_entries", "app_updates")
            return enrollment
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "enrollments/$uid")
            throw e
        }
    }

    suspend fun clearOwnEnrollment() {
        val uid = requireUserId()
        try {
            client.postgrest.from("enrollments").delete {
                filter { eq("id", uid) }
            }
            notifyTableChanged("enrollments")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "enrollments/$uid")
            throw e
        }
    }

    suspend fun approveStudentEnrollment(
        enrollment: Enrollment,
        notifTitle: String,
        notifBody: String
    ) {
        approvePendingEnrollmentsBatch(
            enrollments = listOf(enrollment),
            notifTitle = notifTitle,
            notifBody = notifBody
        )
    }

    suspend fun approvePendingEnrollmentsBatch(
        enrollments: List<Enrollment>,
        notifTitle: String,
        notifBody: String
    ) {
        val uid = requireUserId()
        val distinctEnrollments = enrollments
            .filter { it.studentId.isNotBlank() }
            .distinctBy { it.studentId }
        if (distinctEnrollments.isEmpty()) return

        val cleanNotifTitle = notifTitle.trim().ifBlank { "BioTerre SVT" }.take(200)
        val cleanNotifBody = notifBody.trim().ifBlank { cleanNotifTitle }.take(1000)
        val now = SvtTimestamp.now()
        val nowIso = SvtTimestamp.nowIsoString()
        val firstPath = "enrollments/${distinctEnrollments.first().studentId}"
        try {
            val studentIds = distinctEnrollments.map { it.studentId }
            client.postgrest.from("enrollments").update({
                set("status", "approved")
                set("validated_at", nowIso)
                set("updated_at", nowIso)
            }) {
                filter {
                    eq("teacher_id", uid)
                    isIn("student_id", studentIds)
                }
            }

            val notifs = distinctEnrollments.map { enr ->
                StudentNotification(
                    id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                    studentId = enr.studentId,
                    teacherId = uid,
                    type = "enrollment",
                    title = cleanNotifTitle,
                    body = cleanNotifBody,
                    isRead = false,
                    createdAt = now
                )
            }
            client.postgrest.from("student_notifications").insert(notifs)

            // Backfill approved_student_ids on teacher class content and glossary
            val byClass = distinctEnrollments.groupBy { it.classId }
            for ((classId, classEnrollments) in byClass) {
                if (classId.isBlank()) continue
                val clsStudentIds = classEnrollments.map { it.studentId }.distinct()

                val quizzes = runCatching {
                    client.postgrest.from("quizzes")
                        .select { filter { eq("teacher_id", uid); eq("class_id", classId) } }
                        .decodeList<Quiz>()
                }.getOrDefault(emptyList())
                for (quiz in quizzes) {
                    val merged = (quiz.approvedStudentIds + clsStudentIds).distinct().take(500)
                    if (merged.size > quiz.approvedStudentIds.size) {
                        runCatching {
                            client.postgrest.from("quizzes").update({
                                set("approved_student_ids", merged)
                                set("updated_at", nowIso)
                            }) { filter { eq("id", quiz.id) } }
                        }
                    }
                }

                val resources = runCatching {
                    client.postgrest.from("resources")
                        .select { filter { eq("teacher_id", uid); eq("class_id", classId) } }
                        .decodeList<CourseResource>()
                }.getOrDefault(emptyList())
                for (res in resources) {
                    val merged = (res.approvedStudentIds + clsStudentIds).distinct().take(500)
                    if (merged.size > res.approvedStudentIds.size) {
                        runCatching {
                            client.postgrest.from("resources").update({
                                set("approved_student_ids", merged)
                                set("updated_at", nowIso)
                            }) { filter { eq("id", res.id) } }
                        }
                    }
                }

                val announcements = runCatching {
                    client.postgrest.from("announcements")
                        .select { filter { eq("teacher_id", uid); eq("class_id", classId) } }
                        .decodeList<Announcement>()
                }.getOrDefault(emptyList())
                for (ann in announcements) {
                    val merged = (ann.approvedStudentIds + clsStudentIds).distinct().take(500)
                    if (merged.size > ann.approvedStudentIds.size) {
                        runCatching {
                            client.postgrest.from("announcements").update({
                                set("approved_student_ids", merged)
                                set("updated_at", nowIso)
                            }) { filter { eq("id", ann.id) } }
                        }
                    }
                }
            }

            val allStudentIds = distinctEnrollments.map { it.studentId }.distinct()
            val glossary = runCatching {
                client.postgrest.from("glossary_entries")
                    .select { filter { eq("teacher_id", uid) } }
                    .decodeList<CustomGlossaryEntry>()
            }.getOrDefault(emptyList())
            for (entry in glossary) {
                val merged = (entry.approvedStudentIds + allStudentIds).distinct().take(500)
                if (merged.size > entry.approvedStudentIds.size) {
                    runCatching {
                        client.postgrest.from("glossary_entries").update({
                            set("approved_student_ids", merged)
                            set("updated_at", nowIso)
                        }) { filter { eq("id", entry.id) } }
                    }
                }
            }

            notifyTableChanged("enrollments", "student_notifications", "quizzes", "resources", "announcements", "glossary_entries")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, firstPath)
            throw e
        }
    }

    suspend fun rejectStudentEnrollment(enrollment: Enrollment) {
        val uid = requireUserId()
        val nowIso = SvtTimestamp.nowIsoString()
        try {
            client.postgrest.from("enrollments").update({
                set("status", "rejected")
                set("validated_at", nowIso)
                set("updated_at", nowIso)
            }) {
                filter {
                    eq("id", enrollment.studentId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("enrollments")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "enrollments/${enrollment.studentId}")
            throw e
        }
    }

    suspend fun deleteStudentFromClass(enrollment: Enrollment) {
        val uid = requireUserId()
        val studentId = enrollment.studentId
        val nowIso = SvtTimestamp.nowIsoString()
        try {
            client.postgrest.from("quiz_attempts").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("student_id", studentId)
                }
            }
            client.postgrest.from("video_tracking").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("student_id", studentId)
                }
            }
            client.postgrest.from("private_messages").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("student_id", studentId)
                }
            }
            client.postgrest.from("class_rosters").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("class_id", enrollment.classId)
                    eq("student_uid", studentId)
                }
            }
            client.postgrest.from("enrollments").delete {
                filter {
                    eq("id", studentId)
                    eq("teacher_id", uid)
                }
            }

            // Remove studentId from approved_student_ids on teacher class content & glossary
            runCatching {
                val quizzes = client.postgrest.from("quizzes")
                    .select { filter { eq("teacher_id", uid); eq("class_id", enrollment.classId) } }
                    .decodeList<Quiz>()
                quizzes.filter { studentId in it.approvedStudentIds }.forEach { q ->
                    client.postgrest.from("quizzes").update({
                        set("approved_student_ids", q.approvedStudentIds.filterNot { it == studentId })
                        set("updated_at", nowIso)
                    }) { filter { eq("id", q.id) } }
                }
            }
            runCatching {
                val resources = client.postgrest.from("resources")
                    .select { filter { eq("teacher_id", uid); eq("class_id", enrollment.classId) } }
                    .decodeList<CourseResource>()
                resources.filter { studentId in it.approvedStudentIds }.forEach { r ->
                    client.postgrest.from("resources").update({
                        set("approved_student_ids", r.approvedStudentIds.filterNot { it == studentId })
                        set("updated_at", nowIso)
                    }) { filter { eq("id", r.id) } }
                }
            }
            runCatching {
                val announcements = client.postgrest.from("announcements")
                    .select { filter { eq("teacher_id", uid); eq("class_id", enrollment.classId) } }
                    .decodeList<Announcement>()
                announcements.filter { studentId in it.approvedStudentIds }.forEach { a ->
                    client.postgrest.from("announcements").update({
                        set("approved_student_ids", a.approvedStudentIds.filterNot { it == studentId })
                        set("updated_at", nowIso)
                    }) { filter { eq("id", a.id) } }
                }
            }
            runCatching {
                val glossary = client.postgrest.from("glossary_entries")
                    .select { filter { eq("teacher_id", uid) } }
                    .decodeList<CustomGlossaryEntry>()
                glossary.filter { studentId in it.approvedStudentIds }.forEach { g ->
                    client.postgrest.from("glossary_entries").update({
                        set("approved_student_ids", g.approvedStudentIds.filterNot { it == studentId })
                        set("updated_at", nowIso)
                    }) { filter { eq("id", g.id) } }
                }
            }

            notifyTableChanged(
                "enrollments",
                "quiz_attempts",
                "video_tracking",
                "private_messages",
                "class_rosters",
                "quizzes",
                "resources",
                "announcements",
                "glossary_entries"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "enrollments/$studentId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 4. Quizzes & Timed Attempts
    // ---------------------------------------------------------
    fun observeTeacherQuizzes(teacherId: String): Flow<List<Quiz>> = observeOnDemandTable(
        table = "quizzes",
        op = OperationType.LIST,
        path = "quizzes"
    ) {
        client.postgrest.from("quizzes")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<Quiz>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeStudentQuizzes(classId: String): Flow<List<Quiz>> = observeOnDemandTable(
        table = "quizzes",
        op = OperationType.LIST,
        path = "quizzes"
    ) {
        client.postgrest.from("quizzes")
            .select {
                filter {
                    eq("class_id", classId)
                    eq("is_published", true)
                }
            }
            .decodeList<Quiz>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeTeacherAttempts(teacherId: String): Flow<List<QuizAttempt>> = observeOnDemandTable(
        table = "quiz_attempts",
        op = OperationType.LIST,
        path = "quiz_attempts"
    ) {
        client.postgrest.from("quiz_attempts")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<QuizAttempt>()
            .sortedByDescending { it.completedAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeStudentAttempts(studentId: String): Flow<List<QuizAttempt>> = observeOnDemandTable(
        table = "quiz_attempts",
        op = OperationType.LIST,
        path = "quiz_attempts"
    ) {
        client.postgrest.from("quiz_attempts")
            .select {
                filter { eq("student_id", studentId) }
            }
            .decodeList<QuizAttempt>()
            .sortedByDescending { it.completedAt ?: SvtTimestamp(0L, 0) }
    }

    suspend fun createQuizForClass(
        classId: String,
        title: String,
        description: String,
        chapterSvt: String,
        questions: List<QuizQuestion>,
        approvedStudentIds: List<String>,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ): String {
        val uid = requireUserId()
        val quizId = "qcm_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val cleanTitle = clampMinMax(title, "QCM SVT", 2, 200)
        val cleanDesc = description.trim().take(1000)
        val cleanChapter = chapterSvt.trim().ifBlank { "SVT" }.take(150)
        val cleanNotifTitle = notifTitle.trim().ifBlank { cleanTitle }.take(200)
        val cleanNotifBody = notifBody.trim().ifBlank { cleanTitle }.take(1000)
        val cleanQuestions = questions.take(20).map { q ->
            q.copy(
                questionText = q.questionText.trim(),
                options = q.options.map { it.trim() },
                explanation = q.explanation.trim(),
                imageUrl = q.imageUrl.trim()
            )
        }
        val cleanStudents = approvedStudentIds.distinct().take(500)
        val now = SvtTimestamp.now()
        val quiz = Quiz(
            id = quizId,
            classId = classId,
            teacherId = uid,
            title = cleanTitle,
            description = cleanDesc,
            chapterSvt = cleanChapter,
            questions = cleanQuestions,
            approvedStudentIds = cleanStudents,
            isPublished = true,
            isDownloadable = isDownloadable,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("quizzes").insert(quiz)
            if (cleanStudents.isNotEmpty()) {
                val notifs = cleanStudents.map { studentId ->
                    StudentNotification(
                        id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        studentId = studentId,
                        teacherId = uid,
                        type = "quiz",
                        title = cleanNotifTitle,
                        body = cleanNotifBody,
                        isRead = false,
                        createdAt = now
                    )
                }
                client.postgrest.from("student_notifications").insert(notifs)
            }
            notifyTableChanged("quizzes", "student_notifications")
            return quizId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "quizzes/$quizId")
            throw e
        }
    }

    suspend fun updateQuizDownloadable(quizId: String, isDownloadable: Boolean) {
        val uid = requireUserId()
        try {
            client.postgrest.from("quizzes").update({
                set("is_downloadable", isDownloadable)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("id", quizId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("quizzes")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "quizzes/$quizId")
            throw e
        }
    }

    suspend fun deleteQuiz(quiz: Quiz) {
        val uid = requireUserId()
        if (quiz.id.isBlank()) return
        try {
            client.postgrest.from("quiz_attempts").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("quiz_id", quiz.id)
                }
            }
            client.postgrest.from("quizzes").delete {
                filter {
                    eq("id", quiz.id)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("quizzes", "quiz_attempts")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "quizzes/${quiz.id}")
            throw e
        }
    }

    suspend fun submitQuizAttempt(
        quiz: Quiz,
        studentName: String,
        selectedAnswers: List<Int>,
        perQuestionSeconds: List<Long>,
        totalDurationSeconds: Long,
        attemptId: String? = null
    ): QuizAttempt {
        val uid = requireUserId()
        val limitedQuestions = quiz.questions.take(20)
        val answersRecords = limitedQuestions.mapIndexed { index, q ->
            val selected = selectedAnswers.getOrElse(index) { -1 }
            val isCorrect = selected == q.correctIndex
            val timeSpent = perQuestionSeconds.getOrElse(index) { 0L }.coerceAtLeast(0L)
            QuestionAnswerRecord(
                questionIndex = index,
                selectedIndex = selected,
                isCorrect = isCorrect,
                timeSpentSeconds = timeSpent
            )
        }
        val maxScore = limitedQuestions.size.coerceIn(1, 1000).toDouble()
        val score = answersRecords.count { it.isCorrect }.toDouble().coerceIn(0.0, maxScore)
        val safeQuizTitle = quiz.title.trim().ifBlank { "QCM SVT" }.take(200)
        val safeStudentName = studentName.trim().ifBlank { "Élève" }.take(100)
        val safeDuration = totalDurationSeconds.coerceIn(0L, 86400L)
        val safeId = if (!attemptId.isNullOrBlank()) {
            sanitizeId(attemptId, 128)
        } else {
            "att_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        }
        val now = SvtTimestamp.now()
        val attempt = QuizAttempt(
            id = safeId,
            quizId = quiz.id,
            quizTitle = safeQuizTitle,
            classId = quiz.classId,
            teacherId = quiz.teacherId,
            studentId = uid,
            studentName = safeStudentName,
            score = score,
            maxScore = maxScore,
            totalDurationSeconds = safeDuration,
            answers = answersRecords,
            completedAt = now,
            createdAt = now
        )
        try {
            client.postgrest.from("quiz_attempts").insert(attempt)
            notifyTableChanged("quiz_attempts")
            return attempt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restErr = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<PostgrestRestException>()
                .firstOrNull()
            if (restErr?.code == "23505") {
                return attempt
            }
            handleFirestoreError(e, OperationType.CREATE, "quiz_attempts/$safeId")
            throw e
        }
    }

    suspend fun syncPendingQuizAttempt(
        attemptId: String,
        quizId: String,
        quizTitle: String,
        classId: String,
        teacherId: String,
        studentName: String,
        score: Double,
        maxScore: Double,
        totalDurationSeconds: Long,
        answers: List<QuestionAnswerRecord>
    ): QuizAttempt {
        val uid = requireUserId()
        val safeAttemptId = sanitizeId(attemptId, 128)
        val safeQuizTitle = quizTitle.trim().ifBlank { "QCM SVT" }.take(200)
        val safeStudentName = studentName.trim().ifBlank { "Élève" }.take(100)
        val safeMaxScore = maxScore.coerceIn(1.0, 1000.0)
        val safeScore = score.coerceIn(0.0, safeMaxScore)
        val safeDuration = totalDurationSeconds.coerceIn(0L, 86400L)
        val safeAnswers = answers.take(20)
        val now = SvtTimestamp.now()
        val attempt = QuizAttempt(
            id = safeAttemptId,
            quizId = quizId,
            quizTitle = safeQuizTitle,
            classId = classId,
            teacherId = teacherId,
            studentId = uid,
            studentName = safeStudentName,
            score = safeScore,
            maxScore = safeMaxScore,
            totalDurationSeconds = safeDuration,
            answers = safeAnswers,
            completedAt = now,
            createdAt = now
        )
        try {
            val existing = runCatching {
                client.postgrest.from("quiz_attempts")
                    .select { filter { eq("id", safeAttemptId) } }
                    .decodeSingleOrNull<QuizAttempt>()
            }.getOrNull()
            if (existing != null) {
                return existing
            }
            client.postgrest.from("quiz_attempts").insert(attempt)
            notifyTableChanged("quiz_attempts")
            return attempt
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val restErr = generateSequence<Throwable>(e) { it.cause }
                .filterIsInstance<PostgrestRestException>()
                .firstOrNull()
            if (restErr?.code == "23505") {
                return attempt
            }
            handleFirestoreError(e, OperationType.CREATE, "quiz_attempts/$safeAttemptId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 5. Resources (Supabase Storage + Postgrest) & Video Tracking
    // ---------------------------------------------------------
    fun observeTeacherResources(teacherId: String): Flow<List<CourseResource>> = observeOnDemandTable(
        table = "resources",
        op = OperationType.LIST,
        path = "resources"
    ) {
        client.postgrest.from("resources")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<CourseResource>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeStudentResources(classId: String): Flow<List<CourseResource>> = observeOnDemandTable(
        table = "resources",
        op = OperationType.LIST,
        path = "resources"
    ) {
        client.postgrest.from("resources")
            .select {
                filter { eq("class_id", classId) }
            }
            .decodeList<CourseResource>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeTeacherVideoTracking(teacherId: String): Flow<List<VideoTracking>> = observeOnDemandTable(
        table = "video_tracking",
        op = OperationType.LIST,
        path = "video_tracking"
    ) {
        client.postgrest.from("video_tracking")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<VideoTracking>()
    }

    fun observeStudentVideoTracking(studentId: String): Flow<List<VideoTracking>> = observeOnDemandTable(
        table = "video_tracking",
        op = OperationType.LIST,
        path = "video_tracking"
    ) {
        client.postgrest.from("video_tracking")
            .select {
                filter { eq("student_id", studentId) }
            }
            .decodeList<VideoTracking>()
    }

    suspend fun createResource(
        classId: String,
        title: String,
        description: String,
        type: String,
        fileUrl: String,
        durationSeconds: Long,
        approvedStudentIds: List<String>,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ): String {
        val uid = requireUserId()
        val resId = "res_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val cleanTitle = clampMinMax(title, "Ressource SVT", 2, 200)
        val cleanDesc = description.trim().take(1000)
        val cleanUrl = fileUrl.trim().take(1000)
        val cleanNotifTitle = notifTitle.trim().ifBlank { cleanTitle }.take(200)
        val cleanNotifBody = notifBody.trim().ifBlank { cleanTitle }.take(1000)
        val cleanStudents = approvedStudentIds.distinct().take(500)
        val now = SvtTimestamp.now()
        val resource = CourseResource(
            id = resId,
            classId = classId,
            teacherId = uid,
            title = cleanTitle,
            description = cleanDesc,
            type = type,
            fileUrl = cleanUrl,
            durationSeconds = durationSeconds.coerceIn(0L, 86400L),
            approvedStudentIds = cleanStudents,
            isDownloadable = isDownloadable,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("resources").insert(resource)
            if (cleanStudents.isNotEmpty()) {
                val notifs = cleanStudents.map { studentId ->
                    StudentNotification(
                        id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        studentId = studentId,
                        teacherId = uid,
                        type = "resource",
                        title = cleanNotifTitle,
                        body = cleanNotifBody,
                        isRead = false,
                        createdAt = now
                    )
                }
                client.postgrest.from("student_notifications").insert(notifs)
            }
            notifyTableChanged("resources", "student_notifications")
            return resId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "resources/$resId")
            throw e
        }
    }

    suspend fun uploadChunkedResource(
        appContext: Context,
        classId: String,
        title: String,
        description: String,
        type: String,
        contentUriString: String,
        durationSeconds: Long,
        approvedStudentIds: List<String>,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ): String {
        val uid = requireUserId()
        val uri = Uri.parse(contentUriString)
        val (fileBytes, ext) = withContext(Dispatchers.IO) {
            val resolver = appContext.contentResolver
            val mime = resolver.getType(uri)
            val fromMime = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
            val displayName = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            val extResolved = when {
                !fromMime.isNullOrBlank() -> fromMime.lowercase(Locale.US)
                !displayName.isNullOrBlank() && displayName.contains('.') ->
                    displayName.substringAfterLast('.').lowercase(Locale.US).take(5)
                else -> OfflineStorageManager.inferExtension(contentUriString, type)
            }

            val input = try {
                resolver.openInputStream(uri)
            } catch (e: Exception) {
                throw ResourceReadException("Cannot read selected file", e)
            } ?: throw ResourceReadException("Cannot open selected file")

            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0L
            input.use { stream ->
                while (true) {
                    val read = stream.read(buf)
                    if (read == -1) break
                    total += read
                    if (total > MAX_CHUNKED_UPLOAD_BYTES) {
                        throw ResourceUploadTooLargeException(total, MAX_CHUNKED_UPLOAD_BYTES)
                    }
                    out.write(buf, 0, read)
                }
            }
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) {
                throw ResourceReadException("Selected file is empty")
            }
            bytes to extResolved
        }

        val resourceId = "res_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val safeExt = ext.replace(Regex("[^a-z0-9]"), "").ifBlank { "bin" }
        val storagePath = "$uid/$resourceId.$safeExt"
        val bucket = client.storage.from(COURSE_RESOURCES_BUCKET)

        try {
            bucket.upload(path = storagePath, data = fileBytes) {
                upsert = true
            }
            val publicUrl = bucket.publicUrl(storagePath).trim().take(1000)

            val cleanTitle = clampMinMax(title, "Ressource SVT", 2, 200)
            val cleanDesc = description.trim().take(1000)
            val cleanNotifTitle = notifTitle.trim().ifBlank { cleanTitle }.take(200)
            val cleanNotifBody = notifBody.trim().ifBlank { cleanTitle }.take(1000)
            val cleanStudents = approvedStudentIds.distinct().take(500)
            val now = SvtTimestamp.now()

            val resource = CourseResource(
                id = resourceId,
                classId = classId,
                teacherId = uid,
                title = cleanTitle,
                description = cleanDesc,
                type = type,
                fileUrl = publicUrl,
                durationSeconds = durationSeconds.coerceIn(0L, 86400L),
                approvedStudentIds = cleanStudents,
                isDownloadable = isDownloadable,
                createdAt = now,
                updatedAt = now
            )
            client.postgrest.from("resources").insert(resource)
            if (cleanStudents.isNotEmpty()) {
                val notifs = cleanStudents.map { studentId ->
                    StudentNotification(
                        id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        studentId = studentId,
                        teacherId = uid,
                        type = "resource",
                        title = cleanNotifTitle,
                        body = cleanNotifBody,
                        isRead = false,
                        createdAt = now
                    )
                }
                client.postgrest.from("student_notifications").insert(notifs)
            }
            notifyTableChanged("resources", "student_notifications")
            return resourceId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            runCatching { bucket.delete(storagePath) }
            handleFirestoreError(e, OperationType.CREATE, "resources/$resourceId")
            throw e
        }
    }

    private suspend fun deleteStorageObjectForResource(fileUrl: String) {
        val marker = "/storage/v1/object/public/$COURSE_RESOURCES_BUCKET/"
        val idx = fileUrl.indexOf(marker)
        if (idx >= 0) {
            val objectPath = fileUrl.substring(idx + marker.length).substringBefore('?')
            if (objectPath.isNotBlank()) {
                runCatching { client.storage.from(COURSE_RESOURCES_BUCKET).delete(objectPath) }
            }
        }
    }

    suspend fun deleteResource(resource: CourseResource) {
        val uid = requireUserId()
        if (resource.id.isBlank()) return
        try {
            deleteStorageObjectForResource(resource.fileUrl)
            client.postgrest.from("video_tracking").delete {
                filter {
                    eq("teacher_id", uid)
                    eq("resource_id", resource.id)
                }
            }
            client.postgrest.from("resources").delete {
                filter {
                    eq("id", resource.id)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("resources", "video_tracking")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "resources/${resource.id}")
            throw e
        }
    }

    suspend fun updateResourceDownloadable(resourceId: String, isDownloadable: Boolean) {
        val uid = requireUserId()
        try {
            client.postgrest.from("resources").update({
                set("is_downloadable", isDownloadable)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("id", resourceId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("resources")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "resources/$resourceId")
            throw e
        }
    }

    suspend fun upsertVideoTracking(
        resource: CourseResource,
        studentName: String,
        positionSeconds: Long,
        totalDurationSeconds: Long,
        existingTracking: VideoTracking?,
        watchedPercentOverride: Double? = null,
        knownRemoteExists: Boolean = false
    ): VideoTracking = videoTrackingMutex.withLock {
        val uid = requireUserId()
        val trackingId = "${resource.id}_$uid"
        val safeStudentName = studentName.trim().ifBlank { "Élève" }.take(100)

        try {
            val remoteSnap = if (knownRemoteExists && existingTracking != null) {
                existingTracking
            } else {
                runCatching {
                    client.postgrest.from("video_tracking")
                        .select { filter { eq("id", trackingId) } }
                        .decodeSingleOrNull<VideoTracking>()
                }.getOrNull()
            }
            val docExists = remoteSnap != null
            val remotePrevPos = remoteSnap?.maxPositionSeconds ?: 0L
            val remotePrevPct = remoteSnap?.watchedPercentage ?: 0.0

            val prevMax = maxOf(existingTracking?.maxPositionSeconds ?: 0L, remotePrevPos)
            val prevPct = maxOf(existingTracking?.watchedPercentage ?: 0.0, remotePrevPct)
            val metrics = computeVideoTrackingMetrics(
                positionSeconds = positionSeconds,
                totalDurationSeconds = totalDurationSeconds,
                resourceDurationSeconds = resource.durationSeconds,
                prevPositionSeconds = prevMax,
                prevPercentage = prevPct,
                watchedPercentOverride = watchedPercentOverride
            )
            val (safeDuration, maxPos, pct, status) = metrics

            if (docExists && shouldSkipVideoTrackingSync(existingTracking, metrics)) {
                return@withLock existingTracking!!.copy(
                    studentName = safeStudentName,
                    maxPositionSeconds = maxPos,
                    durationSeconds = safeDuration,
                    watchedPercentage = pct,
                    status = status
                )
            }

            val now = SvtTimestamp.now()
            val tracking = VideoTracking(
                id = trackingId,
                resourceId = resource.id,
                classId = resource.classId,
                teacherId = resource.teacherId,
                studentId = uid,
                studentName = safeStudentName,
                maxPositionSeconds = maxPos,
                durationSeconds = safeDuration,
                watchedPercentage = pct,
                status = status,
                lastWatchedAt = now,
                createdAt = remoteSnap?.createdAt ?: now,
                updatedAt = now
            )

            client.postgrest.from("video_tracking").upsert(tracking)
            notifyTableChanged("video_tracking")
            return@withLock tracking
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "video_tracking/$trackingId")
            throw e
        }
    }

    suspend fun recordFileOpenedTracking(
        resource: CourseResource,
        studentName: String,
        existingTracking: VideoTracking? = null,
        knownRemoteExists: Boolean = false
    ): VideoTracking {
        return upsertVideoTracking(
            resource = resource,
            studentName = studentName,
            positionSeconds = 1L,
            totalDurationSeconds = 1L,
            existingTracking = existingTracking,
            watchedPercentOverride = 100.0,
            knownRemoteExists = knownRemoteExists
        )
    }

    // ---------------------------------------------------------
    // 6. Announcements
    // ---------------------------------------------------------
    fun observeTeacherAnnouncements(teacherId: String): Flow<List<Announcement>> = observeOnDemandTable(
        table = "announcements",
        op = OperationType.LIST,
        path = "announcements"
    ) {
        client.postgrest.from("announcements")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<Announcement>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeStudentAnnouncements(classId: String): Flow<List<Announcement>> = observeOnDemandTable(
        table = "announcements",
        op = OperationType.LIST,
        path = "announcements"
    ) {
        client.postgrest.from("announcements")
            .select {
                filter { eq("class_id", classId) }
            }
            .decodeList<Announcement>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    suspend fun createAnnouncement(
        classId: String,
        title: String,
        content: String,
        approvedStudentIds: List<String>,
        notifTitle: String,
        notifBody: String
    ) {
        val uid = requireUserId()
        val annId = "ann_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val cleanTitle = clampMinMax(title, "Annonce SVT", 2, 200)
        val cleanContent = content.trim().ifBlank { cleanTitle }.take(4000)
        val cleanNotifTitle = notifTitle.trim().ifBlank { cleanTitle }.take(200)
        val cleanNotifBody = notifBody.trim().ifBlank { cleanContent }.take(1000)
        val cleanStudents = approvedStudentIds.distinct().take(500)
        val now = SvtTimestamp.now()
        val announcement = Announcement(
            id = annId,
            classId = classId,
            teacherId = uid,
            title = cleanTitle,
            content = cleanContent,
            approvedStudentIds = cleanStudents,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("announcements").insert(announcement)
            if (cleanStudents.isNotEmpty()) {
                val notifs = cleanStudents.map { studentId ->
                    StudentNotification(
                        id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        studentId = studentId,
                        teacherId = uid,
                        type = "announcement",
                        title = cleanNotifTitle,
                        body = cleanNotifBody,
                        isRead = false,
                        createdAt = now
                    )
                }
                client.postgrest.from("student_notifications").insert(notifs)
            }
            notifyTableChanged("announcements", "student_notifications")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "announcements/$annId")
            throw e
        }
    }

    suspend fun deleteAnnouncement(announcement: Announcement) {
        val uid = requireUserId()
        if (announcement.id.isBlank()) return
        try {
            client.postgrest.from("announcements").delete {
                filter {
                    eq("id", announcement.id)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("announcements")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "announcements/${announcement.id}")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 7. Private Messaging (Realtime — Strictly Student <-> Teacher)
    // ---------------------------------------------------------
    fun observeTeacherMessages(teacherId: String): Flow<List<PrivateMessage>> = observeRealtimeTable(
        table = "private_messages",
        channelKey = "msg_tch_$teacherId",
        op = OperationType.LIST,
        path = "private_messages"
    ) {
        client.postgrest.from("private_messages")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<PrivateMessage>()
            .sortedBy { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    fun observeStudentMessages(studentId: String): Flow<List<PrivateMessage>> = observeRealtimeTable(
        table = "private_messages",
        channelKey = "msg_stu_$studentId",
        op = OperationType.LIST,
        path = "private_messages"
    ) {
        client.postgrest.from("private_messages")
            .select {
                filter { eq("student_id", studentId) }
            }
            .decodeList<PrivateMessage>()
            .sortedBy { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    suspend fun sendPrivateMessage(
        classId: String,
        teacherId: String,
        studentId: String,
        studentName: String,
        senderRole: String,
        content: String,
        notifTitleForStudent: String? = null
    ) {
        val uid = requireUserId()
        val msgId = "msg_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val cleanStudentName = studentName.trim().ifBlank { "Élève" }.take(100)
        val cleanContent = content.trim().take(2000)
        val now = SvtTimestamp.now()
        val msg = PrivateMessage(
            id = msgId,
            classId = classId,
            teacherId = teacherId,
            studentId = studentId,
            studentName = cleanStudentName,
            senderId = uid,
            senderRole = senderRole,
            content = cleanContent,
            isRead = false,
            createdAt = now
        )
        try {
            client.postgrest.from("private_messages").insert(msg)
            if (senderRole == "teacher" && !notifTitleForStudent.isNullOrBlank()) {
                val notif = StudentNotification(
                    id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                    studentId = studentId,
                    teacherId = teacherId,
                    type = "message",
                    title = notifTitleForStudent.trim().take(200),
                    body = cleanContent.take(120),
                    isRead = false,
                    createdAt = now
                )
                client.postgrest.from("student_notifications").insert(notif)
            }
            notifyTableChanged("private_messages", "student_notifications")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "private_messages/$msgId")
            throw e
        }
    }

    suspend fun markMessagesAsRead(messages: List<PrivateMessage>) {
        requireUserId()
        val unreadIds = messages.filter { !it.isRead && it.id.isNotBlank() }.map { it.id }
        if (unreadIds.isEmpty()) return
        try {
            client.postgrest.from("private_messages").update({
                set("is_read", true)
            }) {
                filter {
                    isIn("id", unreadIds)
                }
            }
            notifyTableChanged("private_messages")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "private_messages")
        }
    }

    suspend fun deletePrivateMessage(messageId: String) {
        val uid = requireUserId()
        if (messageId.isBlank()) return
        try {
            client.postgrest.from("private_messages").delete {
                filter {
                    eq("id", messageId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("private_messages")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "private_messages/$messageId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 7b. Teacher Custom Glossary Notions
    // ---------------------------------------------------------
    fun observeTeacherGlossaryEntries(teacherId: String): Flow<List<CustomGlossaryEntry>> = observeOnDemandTable(
        table = "glossary_entries",
        op = OperationType.LIST,
        path = "glossary_entries"
    ) {
        client.postgrest.from("glossary_entries")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<CustomGlossaryEntry>()
            .sortedBy { it.term.lowercase(Locale.getDefault()) }
    }

    fun observeStudentGlossaryEntries(studentId: String): Flow<List<CustomGlossaryEntry>> = observeOnDemandTable(
        table = "glossary_entries",
        op = OperationType.LIST,
        path = "glossary_entries"
    ) {
        // RLS enforces student access (approvedStudentIds or enrolled with teacher)
        client.postgrest.from("glossary_entries")
            .select()
            .decodeList<CustomGlossaryEntry>()
            .sortedBy { it.term.lowercase(Locale.getDefault()) }
    }

    suspend fun createCustomGlossaryEntry(
        teacherName: String,
        domain: String,
        term: String,
        definition: String,
        keyHint: String,
        keywords: List<String>,
        approvedStudentIds: List<String>
    ): CustomGlossaryEntry {
        val uid = requireUserId()
        val entryId = "gloss_${UUID.randomUUID().toString().take(8)}"
        val cleanTeacher = teacherName.trim().ifBlank { "Professeur" }.take(100)
        val cleanDomain = domain.trim().takeIf { it in SvtClass.DEFAULT_LAB_DOMAINS } ?: "NERVOUS_MUSCULAR"
        val cleanTerm = term.trim().take(120)
        val cleanDef = definition.trim().take(1500)
        val cleanHint = keyHint.trim().take(400)
        val cleanKeywords = keywords.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(15)
        val cleanStudents = approvedStudentIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(500)
        require(cleanTerm.length >= 2 && cleanDef.length >= 4) {
            "Term and definition are required"
        }
        val now = SvtTimestamp.now()
        val entry = CustomGlossaryEntry(
            id = entryId,
            teacherId = uid,
            teacherName = cleanTeacher,
            domain = cleanDomain,
            term = cleanTerm,
            definition = cleanDef,
            keyHint = cleanHint,
            keywords = cleanKeywords,
            approvedStudentIds = cleanStudents,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("glossary_entries").insert(entry)
            notifyTableChanged("glossary_entries")
            return entry
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "glossary_entries/$entryId")
            throw e
        }
    }

    suspend fun deleteCustomGlossaryEntry(entryId: String) {
        val uid = requireUserId()
        if (entryId.isBlank()) return
        try {
            client.postgrest.from("glossary_entries").delete {
                filter {
                    eq("id", entryId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("glossary_entries")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "glossary_entries/$entryId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 8. Student Notifications (Realtime — including Badge Unlocks)
    // ---------------------------------------------------------
    fun observeStudentNotifications(studentId: String): Flow<List<StudentNotification>> = observeRealtimeTable(
        table = "student_notifications",
        channelKey = "notif_$studentId",
        op = OperationType.LIST,
        path = "student_notifications"
    ) {
        client.postgrest.from("student_notifications")
            .select {
                filter { eq("student_id", studentId) }
            }
            .decodeList<StudentNotification>()
            .sortedByDescending { it.createdAt ?: SvtTimestamp(0L, 0) }
    }

    suspend fun createBadgeNotification(
        studentId: String,
        teacherId: String,
        title: String,
        body: String
    ) {
        requireUserId()
        val notifId = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val cleanTitle = title.trim().ifBlank { "BioTerre SVT" }.take(200)
        val cleanBody = body.trim().ifBlank { cleanTitle }.take(1000)
        val notif = StudentNotification(
            id = notifId,
            studentId = studentId,
            teacherId = teacherId.trim().take(128),
            type = "badge",
            title = cleanTitle,
            body = cleanBody,
            isRead = false,
            createdAt = SvtTimestamp.now()
        )
        try {
            client.postgrest.from("student_notifications").insert(notif)
            notifyTableChanged("student_notifications")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "student_notifications/$notifId")
        }
    }

    suspend fun markAllNotificationsRead(notifications: List<StudentNotification>) {
        val uid = requireUserId()
        val unreadIds = notifications.filter { !it.isRead && it.id.isNotBlank() }.map { it.id }
        if (unreadIds.isEmpty()) return
        try {
            client.postgrest.from("student_notifications").update({
                set("is_read", true)
            }) {
                filter {
                    eq("student_id", uid)
                    isIn("id", unreadIds)
                }
            }
            notifyTableChanged("student_notifications")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "student_notifications")
        }
    }

    // ---------------------------------------------------------
    // 9. Class Rosters (Excel Import & Provisional Passwords)
    // ---------------------------------------------------------
    fun observeTeacherRoster(teacherId: String): Flow<List<RosterStudent>> = observeOnDemandTable(
        table = "class_rosters",
        op = OperationType.LIST,
        path = "class_rosters"
    ) {
        client.postgrest.from("class_rosters")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<RosterStudent>()
            .sortedBy { it.fullName.lowercase(Locale.getDefault()) }
    }

    fun observeStudentRoster(studentUid: String): Flow<RosterStudent?> = observeOnDemandTable(
        table = "class_rosters",
        op = OperationType.LIST,
        path = "class_rosters"
    ) {
        client.postgrest.from("class_rosters")
            .select {
                filter { eq("student_uid", studentUid) }
            }
            .decodeList<RosterStudent>()
            .firstOrNull()
    }

    suspend fun saveRosterStudent(roster: RosterStudent, notify: Boolean = true): RosterStudent {
        val uid = requireUserId()
        val safeDocId = sanitizeId(roster.id.ifBlank { "${roster.classId}_${roster.massarNumber}" }, 120)
        val cleanClassName = clampMinMax(roster.className, "Classe SVT", 2, 100)
        val cleanTeacherName = roster.teacherName.trim().ifBlank { "Professeur" }.take(100)
        val cleanQrToken = clampMinMax(roster.qrToken, "SVT000", 6, 64)
        val cleanFullName = clampMinMax(roster.fullName, "Élève SVT", 2, 100)
        val cleanMassar = clampMinMax(roster.massarNumber, "M0", 2, 40)
        val cleanProvPass = clampMinMax(roster.provisionalPassword, "Svt123", 6, 64)
        val cleanStudentUid = roster.studentUid.trim().take(128)
        val cleanQrPayload = clampMinMax(roster.qrPayload, cleanQrToken, 6, 160)
        val now = SvtTimestamp.now()
        val payload = RosterStudent(
            id = safeDocId,
            classId = roster.classId,
            className = cleanClassName,
            teacherId = uid,
            teacherName = cleanTeacherName,
            qrToken = cleanQrToken,
            fullName = cleanFullName,
            massarNumber = cleanMassar,
            provisionalPassword = cleanProvPass,
            studentUid = cleanStudentUid,
            qrPayload = cleanQrPayload,
            createdAt = roster.createdAt ?: now,
            updatedAt = now
        )
        try {
            client.postgrest.from("class_rosters").upsert(payload)
            if (notify) {
                notifyTableChanged("class_rosters")
            }
            return payload
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "class_rosters/$safeDocId")
            throw e
        }
    }

    fun notifyRosterChanged() {
        notifyTableChanged("class_rosters")
    }

    suspend fun deleteRosterStudent(rosterId: String) {
        val uid = requireUserId()
        if (rosterId.isBlank()) return
        try {
            client.postgrest.from("class_rosters").delete {
                filter {
                    eq("id", rosterId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("class_rosters")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "class_rosters/$rosterId")
            throw e
        }
    }

    suspend fun updateRosterProvisionalPassword(rosterId: String, newPassword: String) {
        val uid = requireUserId()
        require(rosterId.isNotBlank()) { "Roster ID cannot be blank" }
        require(newPassword.length >= 6) { "Password must be at least 6 characters" }
        try {
            client.postgrest.from("class_rosters").update({
                set("provisional_password", newPassword)
                set("updated_at", SvtTimestamp.nowIsoString())
            }) {
                filter {
                    eq("id", rosterId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("class_rosters")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, "class_rosters/$rosterId")
            throw e
        }
    }

    // ---------------------------------------------------------
    // 10. Teacher-Published App Updates (HTTPS distribution URL)
    // ---------------------------------------------------------
    fun observeTeacherAppUpdates(teacherId: String): Flow<List<AppUpdateRelease>> = observeOnDemandTable(
        table = "app_updates",
        op = OperationType.LIST,
        path = "app_updates"
    ) {
        client.postgrest.from("app_updates")
            .select {
                filter { eq("teacher_id", teacherId) }
            }
            .decodeList<AppUpdateRelease>()
            .sortedByDescending { it.versionCode }
    }

    fun observeClassAppUpdates(classId: String): Flow<List<AppUpdateRelease>> = observeOnDemandTable(
        table = "app_updates",
        op = OperationType.LIST,
        path = "app_updates"
    ) {
        client.postgrest.from("app_updates")
            .select {
                filter { eq("class_id", classId) }
            }
            .decodeList<AppUpdateRelease>()
            .sortedByDescending { it.versionCode }
    }

    suspend fun publishAppUpdate(
        classId: String,
        teacherName: String,
        versionCode: Int,
        versionName: String,
        releaseNotes: String,
        downloadUrl: String,
        approvedStudentIds: List<String> = emptyList(),
        notifTitle: String = "",
        notifBody: String = ""
    ): String {
        val uid = requireUserId()
        val updateId = "upd_${UUID.randomUUID().toString().replace("-", "").take(10)}"
        val normalizedUrl = AppUpdateUrlHelper.normalizeDownloadUrl(downloadUrl).take(1000)
        val now = SvtTimestamp.now()
        val release = AppUpdateRelease(
            id = updateId,
            classId = classId,
            teacherId = uid,
            teacherName = teacherName.trim().ifBlank { "Professeur" }.take(100),
            versionCode = versionCode.coerceIn(1, 1_000_000),
            versionName = versionName.trim().ifBlank { "1.0" }.take(40),
            releaseNotes = releaseNotes.trim().take(2000),
            downloadUrl = normalizedUrl,
            createdAt = now,
            updatedAt = now
        )
        try {
            client.postgrest.from("app_updates").insert(release)
            val cleanNotifTitle = notifTitle.trim().take(200)
            val cleanNotifBody = notifBody.trim().take(1000)
            val targets = approvedStudentIds.distinct()
            if (targets.isNotEmpty() && cleanNotifTitle.isNotEmpty() && cleanNotifBody.isNotEmpty()) {
                val notifs = targets.map { studentId ->
                    StudentNotification(
                        id = "notif_${UUID.randomUUID().toString().replace("-", "").take(12)}",
                        studentId = studentId,
                        teacherId = uid,
                        type = "announcement",
                        title = cleanNotifTitle,
                        body = cleanNotifBody,
                        isRead = false,
                        createdAt = now
                    )
                }
                client.postgrest.from("student_notifications").insert(notifs)
            }
            notifyTableChanged("app_updates", "student_notifications")
            return updateId
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "app_updates/$updateId")
            throw e
        }
    }

    suspend fun deleteAppUpdate(updateId: String) {
        val uid = requireUserId()
        if (updateId.isBlank()) return
        try {
            client.postgrest.from("app_updates").delete {
                filter {
                    eq("id", updateId)
                    eq("teacher_id", uid)
                }
            }
            notifyTableChanged("app_updates")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "app_updates/$updateId")
            throw e
        }
    }

    private fun todayDateString(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date())
    }

    private fun yesterdayDateString(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        return sdf.format(Date(System.currentTimeMillis() - 86_400_000L))
    }

    data class VideoTrackingMetrics(
        val durationSeconds: Long,
        val maxPositionSeconds: Long,
        val watchedPercentage: Double,
        val status: String
    )

    companion object {
        const val COURSE_RESOURCES_BUCKET = "course-resources"
        const val MAX_CHUNKED_UPLOAD_BYTES: Long = 20L * 1024L * 1024L
        private val VALID_RESOURCE_URL_REGEX =
            Regex("^(https://.+|firestore://resource_chunks/[a-zA-Z0-9_-]+.*)")
        private val INVALID_ID_CHARS_REGEX = Regex("[^a-zA-Z0-9_-]")
        private val VALID_CLASS_CODE_ID_REGEX = Regex("^[a-zA-Z0-9_-]{1,128}$")

        private val tableInvalidations = MutableSharedFlow<Set<String>>(extraBufferCapacity = 64)

        @OptIn(ExperimentalCoroutinesApi::class)
        internal fun <T> observeOnDemandFlow(
            table: String,
            invalidations: Flow<Set<String>>,
            fetcher: suspend () -> T
        ): Flow<T> = invalidations
            .filter { table in it }
            .onStart { emit(emptySet()) }
            .mapLatest {
                fetcher()
            }

        internal fun sanitizeId(raw: String, maxLen: Int = 128): String {
            return raw.trim().replace(INVALID_ID_CHARS_REGEX, "_").take(maxLen)
        }

        internal fun clampMinMax(
            raw: String,
            fallback: String,
            minLen: Int,
            maxLen: Int
        ): String {
            val cleaned = raw.trim()
            val candidate = when {
                cleaned.isBlank() -> fallback
                cleaned.length < minLen -> cleaned.padEnd(minLen, '_')
                else -> cleaned
            }
            return candidate.take(maxLen)
        }

        internal fun isValidResourceUrlForRules(url: String): Boolean {
            val clean = url.trim()
            return clean.length in 1..1000 && VALID_RESOURCE_URL_REGEX.matches(clean)
        }

        fun shouldSkipVideoTrackingSync(
            existing: VideoTracking?,
            metrics: VideoTrackingMetrics
        ): Boolean {
            if (existing == null) return false
            if (existing.status == "completed" && existing.watchedPercentage >= 100.0) return true
            if (metrics.status != existing.status) return false
            if (metrics.watchedPercentage >= 100.0 && existing.watchedPercentage < 100.0) return false
            val pctGain = metrics.watchedPercentage - existing.watchedPercentage
            val posGain = metrics.maxPositionSeconds - existing.maxPositionSeconds
            return posGain < 5L && pctGain < 5.0
        }

        fun computeVideoTrackingMetrics(
            positionSeconds: Long,
            totalDurationSeconds: Long,
            resourceDurationSeconds: Long,
            prevPositionSeconds: Long = 0L,
            prevPercentage: Double = 0.0,
            watchedPercentOverride: Double? = null
        ): VideoTrackingMetrics {
            val safeDuration = (if (totalDurationSeconds > 0L) totalDurationSeconds else resourceDurationSeconds)
                .coerceIn(1L, 86400L)
            val maxPos = maxOf(prevPositionSeconds, positionSeconds).coerceIn(0L, safeDuration)
            val computedPct = ((maxPos.toDouble() / safeDuration.toDouble()) * 100.0).coerceIn(0.0, 100.0)
            val pct = maxOf(
                prevPercentage.coerceIn(0.0, 100.0),
                computedPct,
                watchedPercentOverride?.coerceIn(0.0, 100.0) ?: 0.0
            ).coerceIn(0.0, 100.0)
            val status = when {
                pct >= 90.0 -> "completed"
                pct > 0.0 -> "partial"
                else -> "not_started"
            }
            return VideoTrackingMetrics(
                durationSeconds = safeDuration,
                maxPositionSeconds = maxPos,
                watchedPercentage = pct,
                status = status
            )
        }
    }
}
