package com.example.data.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Serializable(with = SvtTimestampSerializer::class)
data class SvtTimestamp(
    val seconds: Long = 0L,
    val nanoseconds: Int = 0
) : Comparable<SvtTimestamp> {
    constructor(date: Date) : this(
        seconds = date.time / 1000L,
        nanoseconds = ((date.time % 1000L) * 1_000_000L).toInt().coerceAtLeast(0)
    )

    fun toDate(): Date = Date(seconds * 1000L + nanoseconds / 1_000_000L)

    fun toIsoString(): String = SvtTimestampSerializer.formatIsoUtc(this)

    override fun compareTo(other: SvtTimestamp): Int {
        val secCmp = seconds.compareTo(other.seconds)
        return if (secCmp != 0) secCmp else nanoseconds.compareTo(other.nanoseconds)
    }

    companion object {
        fun now(): SvtTimestamp = SvtTimestamp(Date())

        fun nowIsoString(): String = now().toIsoString()

        fun parseOrNull(raw: String?): SvtTimestamp? = SvtTimestampSerializer.parseIsoUtc(raw)
    }
}

object SvtTimestampSerializer : KSerializer<SvtTimestamp> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("SvtTimestamp", PrimitiveKind.STRING)

    private val isoRegex = Regex(
        """^(\d{4}-\d{2}-\d{2})[T ](\d{2}:\d{2}:\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:?\d{2})?$"""
    )

    override fun serialize(encoder: Encoder, value: SvtTimestamp) {
        encoder.encodeString(formatIsoUtc(value))
    }

    override fun deserialize(decoder: Decoder): SvtTimestamp {
        val raw = decoder.decodeString()
        return parseIsoUtc(raw) ?: SvtTimestamp(0L, 0)
    }

    fun formatIsoUtc(ts: SvtTimestamp): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return sdf.format(ts.toDate())
    }

    fun parseIsoUtc(raw: String?): SvtTimestamp? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val match = isoRegex.matchEntire(trimmed)
        if (match == null) {
            // Fallback: try epoch millis or seconds if numeric
            trimmed.toLongOrNull()?.let { num ->
                return if (num > 10_000_000_000L) {
                    SvtTimestamp(num / 1000L, ((num % 1000L) * 1_000_000L).toInt())
                } else {
                    SvtTimestamp(num, 0)
                }
            }
            return null
        }

        val datePart = match.groupValues[1]
        val timePart = match.groupValues[2]
        val fracPart = match.groupValues[3]
        val zonePart = match.groupValues[4].ifBlank { "Z" }

        val normalizedZone = when {
            zonePart.equals("Z", ignoreCase = true) -> "+0000"
            zonePart.contains(':') -> zonePart.replace(":", "")
            else -> zonePart
        }

        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val baseDate = runCatching { sdf.parse("${datePart}T$timePart$normalizedZone") }.getOrNull()
            ?: return null
        val nanos = if (fracPart.isNotEmpty()) {
            val padded = fracPart.take(9).padEnd(9, '0')
            padded.toIntOrNull() ?: 0
        } else {
            0
        }
        return SvtTimestamp(seconds = baseDate.time / 1000L, nanoseconds = nanos)
    }
}

@Serializable
data class UserProfile(
    @SerialName("id") val id: String = "",
    @SerialName("user_id") val userId: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("phone_number") val phoneNumber: String = "",
    @SerialName("role") val role: String = "student", // "teacher" or "student"
    @SerialName("massar_code") val massarNumber: String = "",
    @SerialName("birth_date") val birthDate: String = "",
    @SerialName("email") val email: String = "",
    @SerialName("establishment") val establishment: String = "",
    @SerialName("status") val teacherStatus: String = "approved", // "pending", "approved", "rejected"
    @SerialName("must_change_password") val mustChangePassword: Boolean = false,
    @SerialName("accepted_terms") val acceptedTerms: Boolean = false,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("xp") val xp: Long = 0L,
    @SerialName("streak_days") val loginStreak: Long = 1L,
    @SerialName("last_login_date") val lastLoginDate: String = "",
    @SerialName("badges") val unlockedBadgeIds: List<String> = emptyList(),
    @SerialName("device_id") val boundDeviceId: String = "",
    @SerialName("device_model") val boundDeviceModel: String = "",
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class SvtClass(
    @SerialName("id") val id: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("academic_year") val academicYear: String = "",
    @SerialName("level") val level: String = "",
    @SerialName("join_code") val qrToken: String = "",
    @SerialName("establishment_id") val establishmentId: String = "",
    @SerialName("establishment_name") val establishmentName: String = "",
    @SerialName("visible_domains") val visibleLabDomains: List<String> = DEFAULT_LAB_DOMAINS,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
) {
    companion object {
        val DEFAULT_LAB_DOMAINS: List<String> = listOf(
            "CELL_GENETICS",
            "IMMUNITY",
            "REPRODUCTION",
            "PHYSIOLOGY_IMMUNITY",
            "NERVOUS_MUSCULAR",
            "GEOLOGY",
            "ECOLOGY"
        )
    }
}

@Serializable
data class ClassCode(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("class_name") val className: String = "",
    @SerialName("academic_year") val academicYear: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("is_active") val isActive: Boolean = true,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null
)

@Serializable
data class Enrollment(
    @SerialName("id") val id: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("class_name") val className: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("student_name") val studentName: String = "",
    @SerialName("student_phone") val studentPhone: String = "",
    @SerialName("massar_code") val massarNumber: String = "",
    @SerialName("join_code") val qrToken: String = "",
    @SerialName("status") val status: String = "pending", // "pending", "approved", "rejected"
    @SerialName("requested_at") val requestedAt: SvtTimestamp? = null,
    @SerialName("validated_at") val validatedAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class RosterStudent(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("class_name") val className: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("join_code") val qrToken: String = "",
    @SerialName("full_name") val fullName: String = "",
    @SerialName("massar_code") val massarNumber: String = "",
    @SerialName("provisional_password") val provisionalPassword: String = "",
    @SerialName("student_uid") val studentUid: String = "",
    @SerialName("qr_payload") val qrPayload: String = "",
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class DiagramTargetZone(
    val id: String = "",
    val label: String = "",
    val x: Float = 0.5f,
    val y: Float = 0.5f
)

@Serializable
data class QuizQuestion(
    val questionText: String = "",
    val options: List<String> = emptyList(),
    val correctIndex: Int = 0,
    val explanation: String = "",
    val imageUrl: String = "",
    val questionType: String = QUESTION_TYPE_MCQ,
    val diagramZones: List<DiagramTargetZone> = emptyList()
) {
    val isDiagramQuestion: Boolean
        get() = questionType == QUESTION_TYPE_DIAGRAM && diagramZones.isNotEmpty()

    companion object {
        const val QUESTION_TYPE_MCQ = "mcq"
        const val QUESTION_TYPE_DIAGRAM = "diagram"
    }
}

@Serializable
data class Quiz(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("chapter_svt") val chapterSvt: String = "",
    @SerialName("questions") val questions: List<QuizQuestion> = emptyList(),
    @SerialName("approved_student_ids") val approvedStudentIds: List<String> = emptyList(),
    @SerialName("is_published") val isPublished: Boolean = true,
    @SerialName("is_downloadable") val isDownloadable: Boolean = false,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class QuestionAnswerRecord(
    val questionIndex: Int = 0,
    val selectedIndex: Int = -1,
    val isCorrect: Boolean = false,
    val timeSpentSeconds: Long = 0L,
    val zonePlacements: Map<String, String> = emptyMap()
)

@Serializable
data class QuizAttempt(
    @SerialName("id") val id: String = "",
    @SerialName("quiz_id") val quizId: String = "",
    @SerialName("quiz_title") val quizTitle: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("student_name") val studentName: String = "",
    @SerialName("score") val score: Double = 0.0,
    @SerialName("max_score") val maxScore: Double = 1.0,
    @SerialName("total_duration_seconds") val totalDurationSeconds: Long = 0L,
    @SerialName("answers") val answers: List<QuestionAnswerRecord> = emptyList(),
    @SerialName("completed_at") val completedAt: SvtTimestamp? = null,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null
)

@Serializable
data class CourseResource(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("description") val description: String = "",
    @SerialName("type") val type: String = "pdf", // "pdf", "word", "image", "video"
    @SerialName("file_url") val fileUrl: String = "",
    @SerialName("duration_seconds") val durationSeconds: Long = 0L,
    @SerialName("approved_student_ids") val approvedStudentIds: List<String> = emptyList(),
    @SerialName("is_downloadable") val isDownloadable: Boolean = false,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class VideoTracking(
    @SerialName("id") val id: String = "",
    @SerialName("resource_id") val resourceId: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("student_name") val studentName: String = "",
    @SerialName("max_position_seconds") val maxPositionSeconds: Long = 0L,
    @SerialName("duration_seconds") val durationSeconds: Long = 0L,
    @SerialName("watched_percentage") val watchedPercentage: Double = 0.0,
    @SerialName("status") val status: String = "not_started", // "not_started", "partial", "completed"
    @SerialName("last_watched_at") val lastWatchedAt: SvtTimestamp? = null,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class Announcement(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("content") val content: String = "",
    @SerialName("attachment_url") val attachmentUrl: String? = null,
    @SerialName("approved_student_ids") val approvedStudentIds: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class PrivateMessage(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("student_name") val studentName: String = "",
    @SerialName("sender_id") val senderId: String = "",
    @SerialName("sender_role") val senderRole: String = "student", // "student" or "teacher"
    @SerialName("content") val content: String = "",
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null
)

@Serializable
data class StudentNotification(
    @SerialName("id") val id: String = "",
    @SerialName("student_id") val studentId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("type") val type: String = "announcement", // "quiz", "resource", "announcement", "badge", "message", "enrollment"
    @SerialName("title") val title: String = "",
    @SerialName("body") val body: String = "",
    @SerialName("is_read") val isRead: Boolean = false,
    @SerialName("created_at") val createdAt: SvtTimestamp? = null
)

@Serializable
data class AppUpdateRelease(
    @SerialName("id") val id: String = "",
    @SerialName("class_id") val classId: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("version_code") val versionCode: Int = 1,
    @SerialName("version_name") val versionName: String = "",
    @SerialName("release_notes") val releaseNotes: String = "",
    @SerialName("download_url") val downloadUrl: String = "",
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class Establishment(
    @SerialName("id") val id: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("name") val name: String = "",
    @SerialName("city") val city: String = "",
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)

@Serializable
data class CustomGlossaryEntry(
    @SerialName("id") val id: String = "",
    @SerialName("teacher_id") val teacherId: String = "",
    @SerialName("teacher_name") val teacherName: String = "",
    @SerialName("domain") val domain: String = "NERVOUS_MUSCULAR",
    @SerialName("term") val term: String = "",
    @SerialName("definition") val definition: String = "",
    @SerialName("key_hint") val keyHint: String = "",
    @SerialName("keywords") val keywords: List<String> = emptyList(),
    @SerialName("approved_student_ids") val approvedStudentIds: List<String> = emptyList(),
    @SerialName("created_at") val createdAt: SvtTimestamp? = null,
    @SerialName("updated_at") val updatedAt: SvtTimestamp? = null
)
