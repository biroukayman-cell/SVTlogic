package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.core.AppLanguage
import com.example.core.AppUpdateUrlHelper
import com.example.core.AuthSessionDraft
import com.example.core.AvatarStorageHelper
import com.example.core.BiometricAuthHelper
import com.example.core.CacheTtlPolicy
import com.example.core.CachedPdfFileInput
import com.example.core.ConnectivityObserver
import com.example.core.DeviceSessionManager
import com.example.core.DiagramExerciseLogic
import com.example.core.ImportedStudentRow
import com.example.core.NotificationHelper
import com.example.core.ParsedPdfClassDraft
import com.example.core.PdfClassParseErrorReason
import com.example.core.PdfClassParseResult
import com.example.core.PdfClassRosterParser
import com.example.core.SvtBackgroundNotificationWorker
import com.example.core.SvtLabLogic
import com.example.core.TeacherAnalyticsLogic
import com.example.core.appCheckDiagnosticTag
import com.example.core.catchPreservingLast
import com.example.core.isAppCheckError
import com.example.core.isPermissionDeniedError
import com.example.core.isQuotaExceededError
import com.example.core.studentSafeErrorMessage
import com.example.core.userFriendlyErrorForRole
import com.example.core.userFriendlyFirestoreErrorMessage
import com.example.data.ai.AiAppCheckException
import com.example.data.ai.AiQuotaExceededException
import com.example.data.ai.GeneratedQuizDraft
import com.example.data.ai.SvtAiRepository
import com.example.data.badges.SvtBadgeDefinition
import com.example.data.model.Announcement
import com.example.data.model.AppUpdateRelease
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
import com.example.data.model.UserProfile
import com.example.data.model.VideoTracking
import com.example.data.offline.DownloadedResource
import com.example.data.offline.LocalUriUnavailableException
import com.example.data.offline.OfflineStorageManager
import com.example.data.offline.PendingQuizAttempt
import com.example.data.offline.PendingVideoTracking
import com.example.data.repository.ResourceReadException
import com.example.data.repository.ResourceUploadTooLargeException
import com.example.data.repository.SvtRepository
import com.example.data.svt.SvtDomain
import com.example.core.SupabaseClientProvider
import com.example.ui.screens.isInvalidCredentialsError
import com.example.ui.screens.isUserAlreadyExistsError
import com.example.ui.screens.mapFirebaseAuthError
import com.example.ui.screens.normalizedAuthCode
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.exception.AuthRestException
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale

sealed interface ProfileGateState {
    data object Loading : ProfileGateState
    data object NeedsSetup : ProfileGateState
    data class Ready(val profile: UserProfile) : ProfileGateState
    data class Error(val message: String) : ProfileGateState
}

sealed interface AiQuizState {
    data object Idle : AiQuizState
    data object Loading : AiQuizState
    data class Success(val draft: GeneratedQuizDraft) : AiQuizState
    data class Error(val message: String) : AiQuizState
}

sealed interface LabSvtSearchState {
    data object Idle : LabSvtSearchState
    data object Loading : LabSvtSearchState
    data class Definition(val query: String, val term: String, val definition: String) : LabSvtSearchState
    data class NonSvtRejected(val query: String) : LabSvtSearchState
    data class Error(val query: String, val message: String, val isOfflineOrAppCheck: Boolean = false) : LabSvtSearchState
}

data class PdfClassCreationDraftInput(
    val name: String,
    val level: String,
    val academicYear: String,
    val establishmentId: String = "",
    val establishmentName: String = "",
    val preferredQrToken: String = "",
    val students: List<ImportedStudentRow>
)

sealed interface PdfImportUiState {
    data object Idle : PdfImportUiState
    data object Parsing : PdfImportUiState
    data class Preview(
        val preselectedEstId: String,
        val drafts: List<ParsedPdfClassDraft>,
        val hadReadError: Boolean = false
    ) : PdfImportUiState
    data class Error(val message: String) : PdfImportUiState
}

@OptIn(ExperimentalCoroutinesApi::class)
class SvtMainViewModel(
    appContext: Context,
    private val repository: SvtRepository,
    private val aiRepository: SvtAiRepository,
    private val offlineStorage: OfflineStorageManager,
    private val connectivityObserver: ConnectivityObserver,
    private val currentUserId: String
) : ViewModel() {

    private val context = appContext.applicationContext
    private val syncMutex = Mutex()
    private val deviceBindMutex = Mutex()
    private var deviceBindAttempted = false

    val currentDeviceId: String = DeviceSessionManager.getDeviceId(context)
    val currentDeviceModel: String = DeviceSessionManager.getDeviceModel()

    val isOnline: StateFlow<Boolean> = connectivityObserver.isOnline

    val downloadedResources: StateFlow<Map<String, DownloadedResource>> = offlineStorage.downloadedResources
    val downloadedQuizzes: StateFlow<Map<String, Quiz>> = offlineStorage.downloadedQuizzes
    val downloadingProgress: StateFlow<Map<String, Float>> = offlineStorage.downloadingProgress
    val pendingAttempts: StateFlow<List<PendingQuizAttempt>> = offlineStorage.pendingAttempts
    val pendingVideoTrackings: StateFlow<List<PendingVideoTracking>> = offlineStorage.pendingVideoTrackings

    private val _isSyncingOffline = MutableStateFlow(false)
    val isSyncingOffline: StateFlow<Boolean> = _isSyncingOffline.asStateFlow()

    private val _optimisticProfile = MutableStateFlow<UserProfile?>(null)
    private val _lastKnownProfile = MutableStateFlow<UserProfile?>(null)
    private val _optimisticAvatarUrl = MutableStateFlow<String?>(null)
    private val _optimisticEnrollment = MutableStateFlow<Enrollment?>(null)
    private val _lastKnownEnrollment = MutableStateFlow<Enrollment?>(null)
    private val _isSettingUpProfile = MutableStateFlow(false)
    val isSettingUpProfile: StateFlow<Boolean> = _isSettingUpProfile.asStateFlow()

    private val _isSavingAvatar = MutableStateFlow(false)
    val isSavingAvatar: StateFlow<Boolean> = _isSavingAvatar.asStateFlow()

    private val _isJoiningClass = MutableStateFlow(false)
    val isJoiningClass: StateFlow<Boolean> = _isJoiningClass.asStateFlow()

    private val _isAcceptingTerms = MutableStateFlow(false)
    val isAcceptingTerms: StateFlow<Boolean> = _isAcceptingTerms.asStateFlow()

    private val _sessionEnded = MutableStateFlow(false)
    private val _isMessagingTabActive = MutableStateFlow(false)
    private val _profileRetryTrigger = MutableStateFlow(0)
    private val _streamRetryTrigger = MutableStateFlow(0)
    private val _authReloadTick = MutableStateFlow(0)
    private var lastNotificationRefreshMs = 0L
    private var lastManualStreamRetryMs = 0L

    private val authActiveForUserFlow: Flow<Boolean> = SupabaseClientProvider.authStateFlow()
        .map { user -> user?.id == currentUserId }
        .distinctUntilChanged()

    private val isSessionActiveFlow: StateFlow<Boolean> = combine(
        _sessionEnded,
        authActiveForUserFlow
    ) { ended, authMatches ->
        !ended && authMatches
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = !_sessionEnded.value && SupabaseClientProvider.currentUserIdOrNull() == currentUserId
    )

    val isOwnerAdminEmail: StateFlow<Boolean> = combine(
        SupabaseClientProvider.authStateFlow(),
        _authReloadTick
    ) { user, _ ->
        user?.email.equals(
            SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL,
            ignoreCase = true
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS),
        initialValue = SupabaseClientProvider.currentUserEmailOrNull().equals(
            SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL,
            ignoreCase = true
        )
    )

    val isVerifiedOwnerAdmin: StateFlow<Boolean> = combine(
        SupabaseClientProvider.authStateFlow(),
        _authReloadTick
    ) { user, _ ->
        user != null &&
            user.email.equals(SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL, ignoreCase = true) &&
            (user.emailConfirmedAt != null || user.confirmedAt != null)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS),
        initialValue = SupabaseClientProvider.currentUserEmailOrNull().equals(
            SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL,
            ignoreCase = true
        ) && SupabaseClientProvider.isCurrentEmailVerified()
    )

    val profileState: StateFlow<ProfileGateState> = combine(
        combine(
            isSessionActiveFlow,
            _profileRetryTrigger
        ) { active, trigger -> active to trigger }
            .flatMapLatest { (active, _) ->
                if (!active) {
                    flowOf(Result.success<UserProfile?>(null))
                } else {
                    repository.observeUserProfile(currentUserId)
                        .map<UserProfile?, Result<UserProfile?>> { Result.success(it) }
                        .catch { error ->
                            val pgErr = generateSequence(error) { it.cause }
                                .filterIsInstance<PostgrestRestException>()
                                .firstOrNull()
                            if (pgErr == null && error is CancellationException) throw error
                            val reportedError: Throwable = pgErr ?: error
                            Log.w(TAG, "Profile stream error", reportedError)
                            emit(Result.failure(reportedError))
                        }
                }
            },
        isSessionActiveFlow,
        _optimisticProfile,
        _optimisticAvatarUrl
    ) { remoteResult, active, optimistic, optimisticAvatar ->
        if (!active) return@combine ProfileGateState.Loading
        remoteResult.fold(
            onSuccess = { remote ->
                if (remote != null) {
                    _lastKnownProfile.value = remote
                } else if (optimistic == null) {
                    _lastKnownProfile.value = null
                }
                val base = remote ?: optimistic
                val withTerms = if (base != null && optimistic?.acceptedTerms == true && !base.acceptedTerms) {
                    base.copy(acceptedTerms = true)
                } else {
                    base
                }
                val resolved = if (withTerms != null && !optimisticAvatar.isNullOrBlank()) {
                    if (withTerms.avatarUrl == optimisticAvatar) {
                        _optimisticAvatarUrl.value = null
                        withTerms
                    } else {
                        withTerms.copy(avatarUrl = optimisticAvatar)
                    }
                } else {
                    withTerms
                }
                if (resolved == null) ProfileGateState.NeedsSetup
                else ProfileGateState.Ready(resolved)
            },
            onFailure = { err ->
                val isStudent = isStudentActor()
                val cachedFallback = optimistic ?: _lastKnownProfile.value
                if (cachedFallback != null) {
                    _streamSyncError.value = userFriendlyErrorForRole(
                        context = context,
                        error = err,
                        fallback = err.message ?: context.getString(R.string.permission_denied_error),
                        isStudent = cachedFallback.role == "student" || isStudent,
                        isSelfProfileRead = true
                    )
                    val withAvatar = if (!optimisticAvatar.isNullOrBlank()) {
                        cachedFallback.copy(avatarUrl = optimisticAvatar)
                    } else cachedFallback
                    ProfileGateState.Ready(withAvatar)
                } else {
                    ProfileGateState.Error(
                        userFriendlyErrorForRole(
                            context = context,
                            error = err,
                            fallback = err.message ?: "Error loading profile",
                            isStudent = isStudent,
                            isSelfProfileRead = true
                        )
                    )
                }
            }
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS),
        initialValue = ProfileGateState.Loading
    )

    private val roleFlow = profileState.map { state ->
        (state as? ProfileGateState.Ready)?.profile?.role
    }

    private val canTeacherAccessFlow: Flow<Boolean> = combine(
        isSessionActiveFlow,
        profileState,
        isVerifiedOwnerAdmin,
        _streamRetryTrigger
    ) { active, state, verifiedAdmin, _ ->
        if (!active) return@combine false
        val profile = (state as? ProfileGateState.Ready)?.profile ?: return@combine false
        profile.role == "teacher" && (profile.teacherStatus == "approved" || verifiedAdmin)
    }.distinctUntilChanged()

    val allTeachersForAdmin: StateFlow<List<UserProfile>> = combine(
        isSessionActiveFlow,
        roleFlow,
        isVerifiedOwnerAdmin
    ) { active, role, isVerifiedAdmin ->
        active && role == "teacher" && isVerifiedAdmin
    }.distinctUntilChanged().flatMapLatest { eligible ->
        if (eligible) repository.observeAllTeachers()
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    // Teacher streams (strictly gated on active session + approved teacher or verified admin)
    val teacherClasses: StateFlow<List<SvtClass>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherClasses(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherEnrollments: StateFlow<List<Enrollment>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherEnrollments(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherQuizzes: StateFlow<List<Quiz>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherQuizzes(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherAttempts: StateFlow<List<QuizAttempt>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherAttempts(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherResources: StateFlow<List<CourseResource>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherResources(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherVideoTracking: StateFlow<List<VideoTracking>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherVideoTracking(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherAnnouncements: StateFlow<List<Announcement>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherAnnouncements(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherMessages: StateFlow<List<PrivateMessage>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherMessages(currentUserId, _isMessagingTabActive)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherRoster: StateFlow<List<RosterStudent>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherRoster(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherEstablishments: StateFlow<List<Establishment>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherEstablishments(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherCustomGlossary: StateFlow<List<CustomGlossaryEntry>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherGlossaryEntries(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val teacherStudentAvatars: StateFlow<Map<String, String>> = canTeacherAccessFlow.flatMapLatest { eligible ->
        if (eligible) repository.observeTeacherStudentAvatars(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyMap())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyMap())

    // Student streams
    val studentRoster: StateFlow<RosterStudent?> = combine(
        isSessionActiveFlow,
        profileState
    ) { active, state ->
        active &&
            state !is ProfileGateState.Loading &&
            state !is ProfileGateState.Error &&
            ((state as? ProfileGateState.Ready)?.profile?.role != "teacher")
    }.distinctUntilChanged().flatMapLatest { eligible ->
        if (eligible) repository.observeStudentRoster(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentEnrollment: StateFlow<Enrollment?> = combine(
        combine(
            combine(
                isSessionActiveFlow,
                roleFlow
            ) { active, role -> active && role == "student" }.distinctUntilChanged(),
            _streamRetryTrigger
        ) { eligible, _ -> eligible }
            .flatMapLatest { eligible ->
                if (eligible) repository.observeStudentEnrollment(currentUserId)
                    .onEach { remote ->
                        _lastKnownEnrollment.value = remote
                        if (remote != null) {
                            _optimisticEnrollment.value = null
                        }
                    }
                    .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {
                        reportStreamError(it)
                    }
                else flowOf(null)
            },
        isSessionActiveFlow,
        _optimisticEnrollment,
        _lastKnownEnrollment
    ) { remote, active, optimistic, lastKnown ->
        if (!active) null else (remote ?: optimistic ?: lastKnown)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    private val approvedClassId = combine(
        isSessionActiveFlow,
        studentEnrollment
    ) { active, enr ->
        if (active && enr?.status == "approved" && enr.classId.isNotBlank()) enr.classId else null
    }.distinctUntilChanged()

    private val isApprovedStudent = approvedClassId.map { it != null }.distinctUntilChanged()

    val studentClass: StateFlow<SvtClass?> = combine(approvedClassId, _streamRetryTrigger) { classId, _ -> classId }
        .flatMapLatest { classId ->
            if (classId != null) repository.observeClassById(classId)
                .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) { reportStreamError(it) }
            else flowOf(null)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentAllowedLabDomains: StateFlow<Set<SvtDomain>> = studentClass.map { cls ->
        if (cls == null) {
            SvtDomain.entries.toSet()
        } else {
            SvtLabLogic.resolveVisibleLabDomains(cls.visibleLabDomains)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), SvtDomain.entries.toSet())

    private val remoteStudentQuizzes: StateFlow<List<Quiz>?> = approvedClassId.flatMapLatest { classId ->
        if (classId != null) repository.observeStudentQuizzes(classId)
            .onEach { offlineStorage.saveCachedStudentQuizzes(it) }
            .map<List<Quiz>, List<Quiz>?> { it }
            .catch { error ->
                val pgErr = generateSequence(error) { it.cause }
                    .filterIsInstance<PostgrestRestException>()
                    .firstOrNull()
                if (pgErr == null && error is CancellationException) throw error
                reportStreamError(pgErr ?: error)
            }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentQuizzes: StateFlow<List<Quiz>> = combine(
        remoteStudentQuizzes,
        offlineStorage.cachedStudentQuizzes,
        downloadedQuizzes,
        isOnline
    ) { remote, cachedCatalog, offlineMap, online ->
        val base = if (!online && remote.isNullOrEmpty()) cachedCatalog else (remote ?: cachedCatalog)
        val byId = LinkedHashMap<String, Quiz>()
        base.forEach { byId[it.id] = it }
        offlineMap.values.forEach { offlineQuiz ->
            if (!byId.containsKey(offlineQuiz.id)) {
                byId[offlineQuiz.id] = offlineQuiz
            }
        }
        byId.values.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val remoteStudentAttempts: StateFlow<List<QuizAttempt>> = isApprovedStudent.flatMapLatest { approved ->
        if (approved) repository.observeStudentAttempts(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val studentAttempts: StateFlow<List<QuizAttempt>> = combine(
        remoteStudentAttempts,
        pendingAttempts
    ) { remote, pending ->
        val remoteQuizIds = remote.map { it.quizId }.toSet()
        val pendingAsAttempts = pending
            .filterNot { remoteQuizIds.contains(it.quizId) }
            .map { it.toQuizAttempt() }
        pendingAsAttempts + remote
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val remoteStudentResources: StateFlow<List<CourseResource>?> = approvedClassId.flatMapLatest { classId ->
        if (classId != null) repository.observeStudentResources(classId)
            .onEach { offlineStorage.saveCachedStudentResources(it) }
            .map<List<CourseResource>, List<CourseResource>?> { it }
            .catch { error ->
                if (error is CancellationException) throw error
            }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentResources: StateFlow<List<CourseResource>> = combine(
        remoteStudentResources,
        offlineStorage.cachedStudentResources,
        downloadedResources,
        isOnline
    ) { remote, cachedCatalog, offlineMap, online ->
        val base = if (!online && remote.isNullOrEmpty()) cachedCatalog else (remote ?: cachedCatalog)
        val byId = LinkedHashMap<String, CourseResource>()
        base.forEach { byId[it.id] = it }
        offlineMap.values.forEach { downloaded ->
            if (!byId.containsKey(downloaded.resourceId)) {
                byId[downloaded.resourceId] = downloaded.toCourseResource()
            }
        }
        byId.values.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val remoteStudentVideoTracking: StateFlow<List<VideoTracking>> = isApprovedStudent.flatMapLatest { approved ->
        if (approved) repository.observeStudentVideoTracking(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val studentVideoTracking: StateFlow<List<VideoTracking>> = combine(
        remoteStudentVideoTracking,
        pendingVideoTrackings
    ) { remote, pending ->
        val byResId = LinkedHashMap<String, VideoTracking>()
        remote.forEach { byResId[it.resourceId] = it }
        pending.forEach { p ->
            val localTracking = p.toVideoTracking(currentUserId)
            val existing = byResId[p.resource.id]
            if (existing == null || localTracking.watchedPercentage > existing.watchedPercentage) {
                byResId[p.resource.id] = localTracking
            }
        }
        byResId.values.toList()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val studentVideoOnlyTracking: StateFlow<List<VideoTracking>> = combine(
        studentVideoTracking,
        studentResources
    ) { trackings, resources ->
        filterVideoOnlyTrackings(trackings, resources)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val remoteStudentAnnouncements: StateFlow<List<Announcement>?> = approvedClassId.flatMapLatest { classId ->
        if (classId != null) repository.observeStudentAnnouncements(classId)
            .onEach { offlineStorage.saveCachedStudentAnnouncements(it) }
            .map<List<Announcement>, List<Announcement>?> { it }
            .catch { error ->
                if (error is CancellationException) throw error
            }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentAnnouncements: StateFlow<List<Announcement>> = combine(
        remoteStudentAnnouncements,
        offlineStorage.cachedStudentAnnouncements,
        isOnline
    ) { remote, cachedCatalog, online ->
        if (!online && remote.isNullOrEmpty()) cachedCatalog else (remote ?: cachedCatalog)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val studentMessages: StateFlow<List<PrivateMessage>> = isApprovedStudent.flatMapLatest { approved ->
        if (approved) repository.observeStudentMessages(currentUserId, _isMessagingTabActive)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val remoteStudentCustomGlossary: StateFlow<List<CustomGlossaryEntry>?> = isApprovedStudent.flatMapLatest { approved ->
        if (approved) repository.observeStudentGlossaryEntries(currentUserId)
            .onEach { offlineStorage.saveCachedStudentGlossary(it) }
            .map<List<CustomGlossaryEntry>, List<CustomGlossaryEntry>?> { it }
            .catch { error ->
                if (error is CancellationException) throw error
            }
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    val studentCustomGlossary: StateFlow<List<CustomGlossaryEntry>> = combine(
        remoteStudentCustomGlossary,
        offlineStorage.cachedStudentGlossary,
        isOnline
    ) { remote, cachedCatalog, online ->
        if (!online && remote.isNullOrEmpty()) cachedCatalog else (remote ?: cachedCatalog)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val studentNotifications: StateFlow<List<StudentNotification>> = combine(
        isSessionActiveFlow,
        roleFlow
    ) { active, role ->
        active && role == "student"
    }.distinctUntilChanged().flatMapLatest { eligible ->
        if (eligible) repository.observeStudentNotifications(currentUserId)
            .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
        else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    val appUpdates: StateFlow<List<AppUpdateRelease>> = combine(
        isSessionActiveFlow,
        canTeacherAccessFlow,
        approvedClassId
    ) { active, teacherOk, classId ->
        Triple(active, teacherOk, classId)
    }.distinctUntilChanged().flatMapLatest { (active, teacherOk, classId) ->
        when {
            !active -> flowOf(emptyList())
            teacherOk -> repository.observeTeacherAppUpdates(currentUserId)
                .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
            classId != null -> repository.observeClassAppUpdates(classId)
                .catchPreservingLast(isNonCancellableFirestoreError = { it is PostgrestRestException }) {}
            else -> flowOf(emptyList())
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), emptyList())

    private val _selectedEstablishmentId = MutableStateFlow<String?>(null)
    val selectedEstablishmentId: StateFlow<String?> = combine(
        teacherEstablishments,
        _selectedEstablishmentId
    ) { establishments, chosen ->
        when {
            chosen == null -> null
            chosen == TeacherAnalyticsLogic.UNASSIGNED_ESTABLISHMENT_FILTER -> chosen
            establishments.any { it.id == chosen } -> chosen
            else -> null
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    private val _selectedClassId = MutableStateFlow<String?>(null)
    val selectedClassId: StateFlow<String?> = combine(teacherClasses, _selectedClassId) { classes, chosen ->
        if (chosen != null && classes.any { it.id == chosen }) chosen
        else classes.firstOrNull()?.id
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STREAM_STOP_TIMEOUT_MS), null)

    private val _actionError = MutableStateFlow<String?>(null)
    val actionError: StateFlow<String?> = _actionError.asStateFlow()

    private val _streamSyncError = MutableStateFlow<String?>(null)
    val streamSyncError: StateFlow<String?> = _streamSyncError.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _newlyUnlockedBadges = MutableStateFlow<List<SvtBadgeDefinition>>(emptyList())
    val newlyUnlockedBadges: StateFlow<List<SvtBadgeDefinition>> = _newlyUnlockedBadges.asStateFlow()

    private val _aiQuizState = MutableStateFlow<AiQuizState>(AiQuizState.Idle)
    val aiQuizState: StateFlow<AiQuizState> = _aiQuizState.asStateFlow()

    private val _labSvtSearchState = MutableStateFlow<LabSvtSearchState>(LabSvtSearchState.Idle)
    val labSvtSearchState: StateFlow<LabSvtSearchState> = _labSvtSearchState.asStateFlow()
    private var labSearchJob: Job? = null
    private var lastLabSearchKey: String? = null

    private val _isImportingRoster = MutableStateFlow(false)
    val isImportingRoster: StateFlow<Boolean> = _isImportingRoster.asStateFlow()

    private val _isUploadingResource = MutableStateFlow(false)
    val isUploadingResource: StateFlow<Boolean> = _isUploadingResource.asStateFlow()

    private val _pdfImportState = MutableStateFlow<PdfImportUiState>(PdfImportUiState.Idle)
    val pdfImportState: StateFlow<PdfImportUiState> = _pdfImportState.asStateFlow()
    private var pdfParseJob: Job? = null

    private var streakCheckedThisSession = false

    private fun isStudentActor(): Boolean {
        val knownProfile = (profileState.value as? ProfileGateState.Ready)?.profile
            ?: _optimisticProfile.value
            ?: _lastKnownProfile.value
        if (knownProfile != null) {
            return knownProfile.role == "student"
        }
        val authEmail = SupabaseClientProvider.currentUserEmailOrNull().orEmpty()
        if (authEmail.endsWith("@student.bioterre.svt", ignoreCase = true)) {
            return true
        }
        val draft = AuthSessionDraft.load(context)
        if (draft.role == "student") return true
        if (draft.role == "teacher") return false
        return !authEmail.equals(SvtBackgroundNotificationWorker.OWNER_ADMIN_EMAIL, ignoreCase = true)
    }

    init {
        viewModelScope.launch {
            combine(isOnline, isSessionActiveFlow, isApprovedStudent) { online, active, approved ->
                online && active && approved
            }.distinctUntilChanged().collect { readyToSync ->
                if (readyToSync) {
                    syncPendingOfflineData(context)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        _sessionEnded.value = true
        _isMessagingTabActive.value = false
        _lastKnownProfile.value = null
        _lastKnownEnrollment.value = null
        labSearchJob?.cancel()
        pdfParseJob?.cancel()
        connectivityObserver.stop()
    }

    fun setMessagingTabActive(active: Boolean) {
        _isMessagingTabActive.value = active
    }

    fun refreshNotificationsIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - lastNotificationRefreshMs >= CacheTtlPolicy.NOTIFICATION_DRAWER_REFRESH_COOLDOWN_MS) {
            lastNotificationRefreshMs = now
            repository.forceRefreshTables("student_notifications")
        }
    }

    fun endSession() {
        _sessionEnded.value = true
        _isMessagingTabActive.value = false
        _lastKnownProfile.value = null
        _lastKnownEnrollment.value = null
        _optimisticProfile.value = null
        _optimisticAvatarUrl.value = null
        _optimisticEnrollment.value = null
        _actionError.value = null
        _statusMessage.value = null
        _streamSyncError.value = null
        _pdfImportState.value = PdfImportUiState.Idle
        labSearchJob?.cancel()
        labSearchJob = null
        pdfParseJob?.cancel()
        pdfParseJob = null
    }

    fun processPickedPdfFiles(
        uiContext: Context,
        preselectedEstId: String,
        files: List<CachedPdfFileInput>,
        hadReadError: Boolean = false
    ) {
        pdfParseJob?.cancel()
        if (files.isEmpty()) {
            _pdfImportState.value = PdfImportUiState.Error(
                uiContext.getString(
                    if (hadReadError) R.string.pdf_class_read_error
                    else R.string.pdf_class_empty_error
                )
            )
            return
        }
        pdfParseJob = viewModelScope.launch {
            _pdfImportState.value = PdfImportUiState.Parsing
            val result = withContext(Dispatchers.IO) {
                PdfClassRosterParser.parseCachedInputs(uiContext.applicationContext, files)
            }
            _pdfImportState.value = when (result) {
                is PdfClassParseResult.Success -> PdfImportUiState.Preview(
                    preselectedEstId = preselectedEstId,
                    drafts = result.drafts,
                    hadReadError = hadReadError
                )
                is PdfClassParseResult.Error -> {
                    val errMsg = when (result.reason) {
                        PdfClassParseErrorReason.NOT_A_PDF -> uiContext.getString(R.string.pdf_class_not_pdf_error)
                        PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS -> uiContext.getString(R.string.pdf_class_empty_error)
                        PdfClassParseErrorReason.READ_FAILED -> uiContext.getString(R.string.pdf_class_read_error)
                    }
                    PdfImportUiState.Error(errMsg)
                }
            }
        }
    }

    fun dismissPdfImportState() {
        pdfParseJob?.cancel()
        pdfParseJob = null
        _pdfImportState.value = PdfImportUiState.Idle
    }

    fun onAuthenticatedSessionResumed() {
        if (_sessionEnded.value) {
            _sessionEnded.value = false
            _actionError.value = null
            _streamSyncError.value = null
            _authReloadTick.value += 1
            _profileRetryTrigger.value += 1
            _streamRetryTrigger.value += 1
        }
    }

    fun retryProfileLoad() {
        _actionError.value = null
        _streamSyncError.value = null
        viewModelScope.launch {
            SupabaseClientProvider.refreshSession()
            repository.forceRefreshTables("users")
            _authReloadTick.value += 1
            _profileRetryTrigger.value += 1
        }
    }

    fun retryAllStreams() {
        val now = System.currentTimeMillis()
        if (now - lastManualStreamRetryMs < CacheTtlPolicy.FORCE_REFRESH_COOLDOWN_MS) {
            return
        }
        lastManualStreamRetryMs = now
        _streamSyncError.value = null
        repository.forceRefreshTables(
            "users",
            "classes",
            "enrollments",
            "quizzes",
            "quiz_attempts",
            "resources",
            "video_tracking",
            "announcements",
            "private_messages",
            "glossary_entries",
            "student_notifications",
            "class_rosters",
            "establishments",
            "app_updates"
        )
        _streamRetryTrigger.value += 1
        retryProfileLoad()
    }

    fun clearStreamSyncError() {
        _streamSyncError.value = null
    }

    private fun reportStreamError(error: Throwable) {
        val pgErr = generateSequence(error) { it.cause }
            .filterIsInstance<PostgrestRestException>()
            .firstOrNull()
        if (pgErr == null && error is CancellationException) throw error
        if (isQuotaExceededError(error) || isPermissionDeniedError(error) || pgErr != null) {
            _streamSyncError.value = userFriendlyErrorForRole(
                context = context,
                error = pgErr ?: error,
                fallback = error.localizedMessage ?: context.getString(R.string.permission_denied_error),
                isStudent = isStudentActor()
            )
        }
    }

    fun selectClass(classId: String) {
        _selectedClassId.value = classId
    }

    fun clearError() {
        _actionError.value = null
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun dismissUnlockedBadges() {
        _newlyUnlockedBadges.value = emptyList()
    }

    fun resetAiState() {
        _aiQuizState.value = AiQuizState.Idle
    }

    fun clearLabSvtSearch() {
        labSearchJob?.cancel()
        labSearchJob = null
        lastLabSearchKey = null
        _labSvtSearchState.value = LabSvtSearchState.Idle
    }

    fun searchLabSvtTerm(rawQuery: String, language: AppLanguage) {
        val cleanQuery = rawQuery.trim()
        if (!SvtLabLogic.isSearchableSvtQuery(cleanQuery)) {
            labSearchJob?.cancel()
            labSearchJob = null
            lastLabSearchKey = null
            _labSvtSearchState.value = if (cleanQuery.isBlank()) {
                LabSvtSearchState.Idle
            } else {
                LabSvtSearchState.NonSvtRejected(cleanQuery)
            }
            return
        }

        if (!isOnline.value) {
            labSearchJob?.cancel()
            labSearchJob = null
            lastLabSearchKey = null
            _labSvtSearchState.value = LabSvtSearchState.Error(
                query = cleanQuery,
                message = context.getString(R.string.svt_glossary_offline_miss),
                isOfflineOrAppCheck = true
            )
            return
        }

        val searchKey = "${language.name}:${cleanQuery.lowercase(Locale.ROOT)}"
        val currentState = _labSvtSearchState.value
        if (searchKey == lastLabSearchKey &&
            (currentState is LabSvtSearchState.Loading ||
                currentState is LabSvtSearchState.Definition ||
                currentState is LabSvtSearchState.NonSvtRejected)
        ) {
            return
        }

        labSearchJob?.cancel()
        lastLabSearchKey = searchKey
        labSearchJob = viewModelScope.launch {
            _labSvtSearchState.value = LabSvtSearchState.Loading
            try {
                val result = aiRepository.lookupSvtTermDefinition(cleanQuery, language)
                _labSvtSearchState.value = if (result.isSvtTerm && result.definition.isNotBlank()) {
                    LabSvtSearchState.Definition(
                        query = cleanQuery,
                        term = result.term.ifBlank { cleanQuery },
                        definition = result.definition.trim()
                    )
                } else {
                    LabSvtSearchState.NonSvtRejected(cleanQuery)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: AiQuotaExceededException) {
                lastLabSearchKey = null
                _labSvtSearchState.value = LabSvtSearchState.Error(
                    query = cleanQuery,
                    message = studentSafeErrorMessage(
                        context = context,
                        isStudent = isStudentActor(),
                        detailedMessage = context.getString(R.string.quota_exceeded_ai_error)
                    ),
                    isOfflineOrAppCheck = false
                )
            } catch (_: AiAppCheckException) {
                lastLabSearchKey = null
                val isStudent = isStudentActor()
                _labSvtSearchState.value = LabSvtSearchState.Error(
                    query = cleanQuery,
                    message = if (isStudent) {
                        context.getString(R.string.student_system_unavailable_error)
                    } else {
                        context.getString(R.string.svt_glossary_offline_miss)
                    },
                    isOfflineOrAppCheck = !isStudent
                )
            } catch (e: Exception) {
                lastLabSearchKey = null
                val isStudent = isStudentActor()
                val detailed = context.getString(
                    R.string.svt_glossary_lookup_error,
                    userFriendlyFirestoreErrorMessage(context, e, e.localizedMessage ?: "Error")
                )
                _labSvtSearchState.value = LabSvtSearchState.Error(
                    query = cleanQuery,
                    message = studentSafeErrorMessage(
                        context = context,
                        isStudent = isStudent,
                        detailedMessage = detailed
                    ),
                    isOfflineOrAppCheck = false
                )
            }
        }
    }

    fun setupProfile(
        fullName: String,
        phone: String,
        role: String,
        massarNumber: String = "",
        birthDate: String = "",
        email: String = "",
        establishment: String = "",
        mustChangePassword: Boolean = false,
        pendingQrToken: String = "",
        onComplete: (Boolean) -> Unit = {}
    ) {
        if (_isSettingUpProfile.value) return
        viewModelScope.launch {
            _isSettingUpProfile.value = true
            try {
                val resolvedEmail = if (role == "student") {
                    email.trim().ifBlank { AuthSessionDraft.defaultStudentTaalimEmail(massarNumber) }
                } else {
                    email.trim()
                }
                val createdProfile = repository.createUserProfile(
                    fullName = fullName,
                    phoneNumber = phone,
                    role = role,
                    avatarUrl = null,
                    massarNumber = massarNumber,
                    birthDate = birthDate,
                    email = resolvedEmail,
                    establishment = establishment,
                    mustChangePassword = mustChangePassword,
                    boundDeviceId = if (role == "student") currentDeviceId else "",
                    boundDeviceModel = if (role == "student") currentDeviceModel else ""
                )
                _optimisticProfile.value = createdProfile
                _profileRetryTrigger.value += 1

                val cleanToken = pendingQrToken.trim()
                if (role == "student" && cleanToken.isNotBlank()) {
                    val code = repository.lookupClassByQrToken(cleanToken)
                    if (code != null) {
                        val enrollment = repository.requestEnrollment(
                            classCode = code,
                            studentName = createdProfile.fullName,
                            studentPhone = createdProfile.phoneNumber,
                            massarNumber = createdProfile.massarNumber,
                            qrToken = code.id.ifBlank { cleanToken }
                        )
                        _optimisticEnrollment.value = enrollment
                    }
                }
                onComplete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = context,
                    error = e,
                    fallback = "Failed to create profile",
                    isStudent = role == "student" || isStudentActor()
                )
                onComplete(false)
            } finally {
                _isSettingUpProfile.value = false
            }
        }
    }

    fun updateProfile(
        fullName: String,
        phone: String,
        avatarUrl: String?,
        birthDate: String? = null,
        email: String? = null,
        uiContext: Context? = null
    ) {
        viewModelScope.launch {
            try {
                val currentProfile = (profileState.value as? ProfileGateState.Ready)?.profile
                val isQrRegisteredStudent = currentProfile?.role == "student" &&
                    (!studentEnrollment.value?.qrToken.isNullOrBlank() || !studentRoster.value?.qrToken.isNullOrBlank())
                val effectiveName = if (isQrRegisteredStudent) {
                    currentProfile?.fullName?.takeIf { it.isNotBlank() } ?: fullName
                } else {
                    fullName
                }
                val cleanEmail = email?.trim()
                repository.updateProfileInfo(
                    fullName = effectiveName,
                    phoneNumber = phone,
                    avatarUrl = avatarUrl,
                    birthDate = birthDate,
                    email = cleanEmail,
                    skipQrLockCheck = currentProfile != null
                )
                uiContext?.let { ctx ->
                    BiometricAuthHelper.updateDisplayNameIfSaved(ctx, currentUserId, effectiveName)
                }
                if (!cleanEmail.isNullOrBlank() &&
                    android.util.Patterns.EMAIL_ADDRESS.matcher(cleanEmail).matches() &&
                    !AuthSessionDraft.isSyntheticOrDefaultStudentEmail(
                        cleanEmail,
                        currentProfile?.massarNumber.orEmpty()
                    )
                ) {
                    val user = SupabaseClientProvider.currentUserOrNull()
                    if (user != null && !cleanEmail.equals(user.email, ignoreCase = true)) {
                        try {
                            SupabaseClientProvider.updateEmail(cleanEmail)
                            uiContext?.let { ctx ->
                                _statusMessage.value = ctx.getString(
                                    R.string.recovery_email_verification_sent,
                                    cleanEmail
                                )
                            }
                        } catch (e: AuthRestException) {
                            if (e.statusCode == 401 || e.message?.contains("reauth", ignoreCase = true) == true) {
                                uiContext?.let { ctx ->
                                    _statusMessage.value = ctx.getString(R.string.recovery_email_reauth_hint)
                                }
                            }
                        } catch (_: Exception) {
                            // Profile email already saved; ignore transient auth verification errors
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val targetContext = uiContext ?: context
                _actionError.value = userFriendlyErrorForRole(
                    context = targetContext,
                    error = e,
                    fallback = "Failed to update profile",
                    isStudent = isStudentActor()
                )
            }
        }
    }

    fun updateProfileAvatar(uiContext: Context, uri: Uri) {
        if (_isSavingAvatar.value) return
        viewModelScope.launch {
            _isSavingAvatar.value = true
            try {
                val dataUri = AvatarStorageHelper.saveAndEncodeAvatar(
                    context = uiContext,
                    userId = currentUserId,
                    sourceUri = uri
                ).getOrThrow()
                _optimisticAvatarUrl.value = dataUri
                repository.updateProfileAvatar(dataUri)
                _statusMessage.value = uiContext.getString(R.string.avatar_updated_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = studentSafeErrorMessage(
                    context = uiContext,
                    isStudent = isStudentActor(),
                    detailedMessage = uiContext.getString(
                        R.string.avatar_update_error,
                        e.localizedMessage ?: "Error"
                    )
                )
            } finally {
                _isSavingAvatar.value = false
            }
        }
    }

    fun approveTeacher(uiContext: Context, teacher: UserProfile) {
        viewModelScope.launch {
            try {
                repository.updateTeacherApprovalStatus(teacher.userId, "approved")
                _statusMessage.value = uiContext.getString(R.string.admin_teacher_approved_msg, teacher.fullName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun rejectTeacher(uiContext: Context, teacher: UserProfile) {
        viewModelScope.launch {
            try {
                repository.updateTeacherApprovalStatus(teacher.userId, "rejected")
                _statusMessage.value = uiContext.getString(R.string.admin_teacher_rejected_msg, teacher.fullName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun sendOwnerAdminVerificationEmail(uiContext: Context) {
        val email = SupabaseClientProvider.currentUserEmailOrNull() ?: return
        viewModelScope.launch {
            try {
                SupabaseClientProvider.resendVerificationEmail(email)
                _statusMessage.value = uiContext.getString(R.string.admin_verification_email_sent)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun refreshAuthAndProfile(uiContext: Context) {
        SupabaseClientProvider.currentUserOrNull() ?: return
        viewModelScope.launch {
            try {
                SupabaseClientProvider.refreshSession()
                repository.forceRefreshTables("users")
                _authReloadTick.value += 1
                _profileRetryTrigger.value += 1
                _statusMessage.value = uiContext.getString(R.string.teacher_status_refreshed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun acceptTermsOfUse(onComplete: (Boolean) -> Unit = {}) {
        if (_isAcceptingTerms.value) return
        val currentProfile = (profileState.value as? ProfileGateState.Ready)?.profile
        viewModelScope.launch {
            _isAcceptingTerms.value = true
            try {
                repository.acceptTermsOfUse()
                if (currentProfile != null) {
                    _optimisticProfile.value = currentProfile.copy(acceptedTerms = true)
                }
                onComplete(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = context,
                    error = e,
                    fallback = "Failed to accept terms",
                    isStudent = currentProfile?.role == "student" || isStudentActor()
                )
                onComplete(false)
            } finally {
                _isAcceptingTerms.value = false
            }
        }
    }

    fun changeUserPassword(
        uiContext: Context,
        currentPassword: String?,
        newPassword: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val user = SupabaseClientProvider.currentUserOrNull()
        val isStudent = isStudentActor()
        if (user == null) {
            onResult(
                false,
                studentSafeErrorMessage(
                    uiContext,
                    isStudent,
                    uiContext.getString(R.string.auth_error_generic)
                )
            )
            return
        }
        viewModelScope.launch {
            try {
                val userEmail = user.email
                if (!currentPassword.isNullOrBlank() && !userEmail.isNullOrBlank()) {
                    SupabaseClientProvider.verifyCurrentPassword(userEmail, currentPassword)
                }
                SupabaseClientProvider.updatePassword(newPassword)
                repository.markPasswordChanged(mustChange = false)
                BiometricAuthHelper.updatePasswordIfSaved(uiContext, user.id, newPassword)
                val okMsg = uiContext.getString(R.string.password_changed_success)
                _statusMessage.value = okMsg
                onResult(true, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                val raw = "${e.errorDescription} ${e.message.orEmpty()}"
                val msg = when {
                    e.isInvalidCredentialsError() -> {
                        uiContext.getString(R.string.password_current_incorrect)
                    }
                    isStudent -> uiContext.getString(R.string.student_system_unavailable_error)
                    e.statusCode == 401 || raw.contains("reauth", ignoreCase = true) -> {
                        val reauthMsg = uiContext.getString(R.string.password_reauth_required)
                        _actionError.value = reauthMsg
                        reauthMsg
                    }
                    else -> mapFirebaseAuthError(uiContext, e)
                }
                onResult(false, msg)
            } catch (e: Exception) {
                val raw = e.localizedMessage.orEmpty()
                val msg = if (raw.contains("credential", ignoreCase = true) ||
                    raw.contains("invalid login", ignoreCase = true)
                ) {
                    uiContext.getString(R.string.password_current_incorrect)
                } else {
                    studentSafeErrorMessage(
                        uiContext,
                        isStudent,
                        raw.ifBlank { uiContext.getString(R.string.password_change_error) }
                    )
                }
                onResult(false, msg)
            }
        }
    }

    fun forgotPasswordWhileSignedIn(
        uiContext: Context,
        registeredPhone: String,
        recoveryEmail: String = "",
        onResult: (ok: Boolean, provisionalPassword: String?, sentResetEmail: String?, error: String?) -> Unit
    ) {
        val user = SupabaseClientProvider.currentUserOrNull()
        val isStudent = isStudentActor()
        if (user == null) {
            onResult(
                false,
                null,
                null,
                studentSafeErrorMessage(
                    uiContext,
                    isStudent,
                    uiContext.getString(R.string.auth_error_generic)
                )
            )
            return
        }
        viewModelScope.launch {
            val newProvisional = AuthSessionDraft.generateProvisionalPassword()
            try {
                SupabaseClientProvider.updatePassword(newProvisional)
                repository.markPasswordChanged(mustChange = true)
                val phoneLabel = registeredPhone.trim().ifBlank { "-" }
                NotificationHelper.showBadgeOrAlertNotification(
                    context = uiContext,
                    title = uiContext.getString(R.string.password_forgot_provisional_notif_title),
                    body = uiContext.getString(
                        R.string.password_forgot_provisional_notif_body,
                        phoneLabel,
                        newProvisional
                    ),
                    notificationId = 90501
                )
                onResult(true, newProvisional, null, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val authEmail = user.email.orEmpty()
                val targetEmail = when {
                    authEmail.isNotBlank() && !authEmail.endsWith("@student.bioterre.svt", ignoreCase = true) -> authEmail
                    recoveryEmail.trim().isNotBlank() &&
                        android.util.Patterns.EMAIL_ADDRESS.matcher(recoveryEmail.trim()).matches() -> recoveryEmail.trim()
                    else -> ""
                }
                if (targetEmail.isNotBlank() && e is AuthRestException && e.statusCode == 401) {
                    try {
                        SupabaseClientProvider.sendPasswordReset(targetEmail)
                        onResult(true, null, targetEmail, null)
                    } catch (mailEx: Exception) {
                        onResult(
                            false,
                            null,
                            null,
                            studentSafeErrorMessage(
                                uiContext,
                                isStudent,
                                mapFirebaseAuthError(uiContext, mailEx)
                            )
                        )
                    }
                } else if (targetEmail.isBlank() && e is AuthRestException && e.statusCode == 401) {
                    onResult(
                        false,
                        null,
                        null,
                        studentSafeErrorMessage(
                            uiContext,
                            isStudent,
                            uiContext.getString(R.string.password_forgot_reauth_student)
                        )
                    )
                } else {
                    onResult(
                        false,
                        null,
                        null,
                        studentSafeErrorMessage(
                            uiContext,
                            isStudent,
                            mapFirebaseAuthError(uiContext, e)
                        )
                    )
                }
            }
        }
    }

    fun resetStudentProvisionalPassword(
        uiContext: Context,
        rosterStudent: RosterStudent,
        onResult: (ok: Boolean, newProvisional: String?, error: String?) -> Unit
    ) {
        viewModelScope.launch {
            val newProvisional = AuthSessionDraft.generateProvisionalPassword()
            val provClient = try {
                SupabaseClientProvider.createEphemeralProvisionerClient()
            } catch (e: Exception) {
                onResult(false, null, e.localizedMessage)
                return@launch
            }
            try {
                val cleanMassar = AuthSessionDraft.normalizeMassar(rosterStudent.massarNumber)
                val authEmail = AuthSessionDraft.massarToAuthEmail(cleanMassar)
                val oldPassword = rosterStudent.provisionalPassword
                if (oldPassword.length < 6) {
                    onResult(false, null, uiContext.getString(R.string.teacher_reset_student_already_changed))
                    return@launch
                }
                provClient.auth.signInWith(Email) {
                    email = authEmail
                    password = oldPassword
                }
                val studentUser = provClient.auth.currentUserOrNull()
                if (studentUser == null) {
                    onResult(false, null, uiContext.getString(R.string.auth_error_generic))
                    return@launch
                }
                provClient.auth.updateUser {
                    password = newProvisional
                }
                repository.updateRosterProvisionalPassword(rosterStudent.id, newProvisional)
                onResult(true, newProvisional, null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: AuthRestException) {
                if (e.isInvalidCredentialsError()) {
                    onResult(false, null, uiContext.getString(R.string.teacher_reset_student_already_changed))
                } else {
                    onResult(false, null, mapFirebaseAuthError(uiContext, e))
                }
            } catch (e: Exception) {
                onResult(false, null, mapFirebaseAuthError(uiContext, e))
            } finally {
                withContext(NonCancellable) {
                    runCatching { provClient.auth.signOut() }
                    runCatching { provClient.close() }
                }
            }
        }
    }

    fun sendAdminTeacherPasswordReset(
        uiContext: Context,
        teacher: UserProfile,
        onPreparedSms: (phone: String, smsBody: String) -> Unit
    ) {
        val cleanEmail = teacher.email.trim()
        if (cleanEmail.isBlank()) {
            _actionError.value = uiContext.getString(R.string.auth_error_email_invalid)
            return
        }
        viewModelScope.launch {
            try {
                SupabaseClientProvider.sendPasswordReset(cleanEmail)
                val phone = teacher.phoneNumber.trim()
                if (phone.isNotBlank()) {
                    val smsBody = uiContext.getString(
                        R.string.admin_reset_teacher_sms_body,
                        teacher.fullName,
                        cleanEmail
                    )
                    _statusMessage.value = uiContext.getString(
                        R.string.admin_reset_teacher_password_sent,
                        cleanEmail,
                        phone
                    )
                    onPreparedSms(phone, smsBody)
                } else {
                    _statusMessage.value = uiContext.getString(
                        R.string.password_forgot_email_sent,
                        cleanEmail
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(
                    uiContext,
                    e,
                    uiContext.getString(R.string.auth_error_generic)
                )
            }
        }
    }

    fun syncStreakAndBadgesIfNeeded(uiContext: Context) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "student" || streakCheckedThisSession) return
        streakCheckedThisSession = true
        val teacherId = studentEnrollment.value?.teacherId ?: ""
        evaluateAndNotifyBadges(uiContext, profile, studentAttempts.value, studentVideoOnlyTracking.value, teacherId)
    }

    private fun evaluateAndNotifyBadges(
        uiContext: Context,
        profile: UserProfile,
        attempts: List<QuizAttempt>,
        trackings: List<VideoTracking>,
        teacherId: String
    ) {
        viewModelScope.launch {
            try {
                val unlocked = repository.refreshLoginStreakAndEvaluateBadges(
                    profile = profile,
                    attempts = attempts,
                    videoTrackings = trackings,
                    teacherId = teacherId
                )
                if (unlocked.isNotEmpty()) {
                    _newlyUnlockedBadges.value = unlocked
                    unlocked.forEach { badge ->
                        val title = uiContext.getString(R.string.badge_unlocked_banner_title)
                        val badgeName = uiContext.getString(badge.titleRes)
                        val body = uiContext.getString(R.string.badge_unlocked_banner_body, badgeName, badge.xpReward)
                        NotificationHelper.showBadgeOrAlertNotification(uiContext, title, body, badge.id.hashCode())
                        repository.createBadgeNotification(profile.userId, teacherId, title, body)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Badge evaluation warning", e)
            }
        }
    }

    fun joinClassByQrToken(
        qrToken: String,
        studentName: String,
        studentPhone: String,
        invalidCodeMessage: String,
        massarNumber: String = "",
        onResult: (Boolean) -> Unit
    ) {
        if (_isJoiningClass.value) return
        viewModelScope.launch {
            _isJoiningClass.value = true
            try {
                val cleanToken = qrToken.trim()
                val code = repository.lookupClassByQrToken(cleanToken)
                if (code == null) {
                    _actionError.value = invalidCodeMessage
                    onResult(false)
                } else {
                    val enrollment = repository.requestEnrollment(
                        classCode = code,
                        studentName = studentName,
                        studentPhone = studentPhone,
                        massarNumber = massarNumber,
                        qrToken = code.id.ifBlank { cleanToken }
                    )
                    _optimisticEnrollment.value = enrollment
                    onResult(true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = context,
                    error = e,
                    fallback = invalidCodeMessage,
                    isStudent = true
                )
                onResult(false)
            } finally {
                _isJoiningClass.value = false
            }
        }
    }

    fun resetRejectedEnrollment() {
        viewModelScope.launch {
            try {
                _optimisticEnrollment.value = null
                repository.clearOwnEnrollment()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = context,
                    error = e,
                    fallback = "Error",
                    isStudent = true
                )
            }
        }
    }

    fun claimStudentDeviceIfNeeded() {
        val currentProfile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (currentProfile.role != "student" || currentProfile.boundDeviceId.isNotBlank()) return
        viewModelScope.launch {
            deviceBindMutex.withLock {
                if (deviceBindAttempted) return@withLock
                deviceBindAttempted = true
                try {
                    val bound = repository.bindStudentDeviceIfUnbound(currentDeviceId, currentDeviceModel)
                    if (bound) {
                        _optimisticProfile.value = currentProfile.copy(
                            boundDeviceId = currentDeviceId,
                            boundDeviceModel = currentDeviceModel
                        )
                    } else {
                        _profileRetryTrigger.value += 1
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    deviceBindAttempted = false
                    Log.w(TAG, "Device lock bind warning", e)
                }
            }
        }
    }

    fun resetStudentBoundDevice(uiContext: Context, studentId: String) {
        viewModelScope.launch {
            try {
                repository.resetStudentBoundDevice(studentId)
                _statusMessage.value = uiContext.getString(R.string.device_lock_reset_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun updateClassLabDomains(uiContext: Context, classId: String, domains: List<String>) {
        if (domains.isEmpty()) {
            _actionError.value = uiContext.getString(R.string.teacher_lab_themes_min_one)
            return
        }
        viewModelScope.launch {
            try {
                repository.updateClassLabDomains(classId, domains)
                _statusMessage.value = uiContext.getString(R.string.teacher_lab_themes_updated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun selectEstablishment(establishmentId: String?) {
        _selectedEstablishmentId.value = establishmentId
    }

    fun createEstablishment(
        uiContext: Context,
        teacherName: String,
        name: String,
        city: String = "",
        onCreated: (Establishment) -> Unit = {}
    ) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            _actionError.value = uiContext.getString(R.string.establishment_name_required)
            return
        }
        viewModelScope.launch {
            try {
                val created = repository.createEstablishment(teacherName, cleanName, city)
                _selectedEstablishmentId.value = created.id
                _statusMessage.value = uiContext.getString(R.string.establishment_created_success, created.name)
                onCreated(created)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun updateEstablishment(
        uiContext: Context,
        establishmentId: String,
        name: String,
        city: String = ""
    ) {
        val cleanName = name.trim()
        if (cleanName.length < 2) {
            _actionError.value = uiContext.getString(R.string.establishment_name_required)
            return
        }
        viewModelScope.launch {
            try {
                repository.updateEstablishment(establishmentId, cleanName, city)
                _statusMessage.value = uiContext.getString(R.string.establishment_updated_success, cleanName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun deleteEstablishment(uiContext: Context, establishment: Establishment) {
        viewModelScope.launch {
            try {
                repository.deleteEstablishment(establishment.id)
                if (_selectedEstablishmentId.value == establishment.id) {
                    _selectedEstablishmentId.value = null
                }
                _statusMessage.value = uiContext.getString(R.string.establishment_deleted_success, establishment.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun createClass(
        teacherName: String,
        name: String,
        level: String,
        academicYear: String,
        establishmentId: String = "",
        establishmentName: String = ""
    ) {
        viewModelScope.launch {
            try {
                val created = repository.createClass(
                    teacherName = teacherName,
                    name = name,
                    level = level,
                    academicYear = academicYear,
                    establishmentId = establishmentId,
                    establishmentName = establishmentName
                )
                _selectedClassId.value = created.id
                if (created.establishmentId.isNotBlank()) {
                    _selectedEstablishmentId.value = created.establishmentId
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun updateClassDetails(
        uiContext: Context,
        svtClass: SvtClass,
        name: String,
        level: String,
        academicYear: String,
        establishmentId: String,
        establishmentName: String
    ) {
        viewModelScope.launch {
            try {
                repository.updateClassDetails(
                    svtClass = svtClass,
                    name = name,
                    level = level,
                    academicYear = academicYear,
                    establishmentId = establishmentId,
                    establishmentName = establishmentName
                )
                _statusMessage.value = uiContext.getString(R.string.class_updated_success, name.trim())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun deleteClass(svtClass: SvtClass) {
        viewModelScope.launch {
            try {
                repository.deleteClassCascade(svtClass)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun approveEnrollment(enrollment: Enrollment, notifTitle: String, notifBody: String) {
        viewModelScope.launch {
            try {
                repository.approveStudentEnrollment(enrollment, notifTitle, notifBody)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Failed to approve enrollment")
            }
        }
    }

    fun approveAllPending(enrollments: List<Enrollment>, notifTitle: String, notifBody: String) {
        if (enrollments.isEmpty()) return
        viewModelScope.launch {
            try {
                repository.approvePendingEnrollmentsBatch(enrollments, notifTitle, notifBody)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Failed to approve enrollments")
            }
        }
    }

    fun rejectEnrollment(enrollment: Enrollment) {
        viewModelScope.launch {
            try {
                repository.rejectStudentEnrollment(enrollment)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Failed to reject enrollment")
            }
        }
    }

    fun deleteStudent(enrollment: Enrollment) {
        viewModelScope.launch {
            try {
                repository.deleteStudentFromClass(enrollment)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Failed to delete student")
            }
        }
    }

    fun importRosterStudentsToClass(
        uiContext: Context,
        svtClass: SvtClass,
        rows: List<ImportedStudentRow>
    ) {
        if (rows.isEmpty()) return
        viewModelScope.launch {
            _isImportingRoster.value = true
            val provClient = try {
                SupabaseClientProvider.createEphemeralProvisionerClient()
            } catch (e: Exception) {
                _isImportingRoster.value = false
                _actionError.value = e.localizedMessage
                return@launch
            }
            try {
                val savedCount = provisionAndSaveRosterStudents(
                    uiContext = uiContext,
                    svtClass = svtClass,
                    rows = rows,
                    provClient = provClient
                ) ?: return@launch
                if (savedCount > 0) {
                    _statusMessage.value = uiContext.getString(R.string.roster_import_success, savedCount)
                } else {
                    _actionError.value = uiContext.getString(R.string.excel_empty_error)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(
                    uiContext,
                    e,
                    uiContext.getString(R.string.excel_read_error)
                )
            } finally {
                withContext(NonCancellable) {
                    runCatching { provClient.auth.signOut() }
                    runCatching { provClient.close() }
                }
                _isImportingRoster.value = false
            }
        }
    }

    fun createClassesFromPdfDrafts(
        uiContext: Context,
        teacherName: String,
        drafts: List<PdfClassCreationDraftInput>
    ) {
        val validDrafts = drafts.filter { it.name.trim().length >= 2 && it.students.isNotEmpty() }
        if (validDrafts.isEmpty()) return

        viewModelScope.launch {
            _isImportingRoster.value = true
            val provClient = try {
                SupabaseClientProvider.createEphemeralProvisionerClient()
            } catch (e: Exception) {
                _isImportingRoster.value = false
                _actionError.value = e.localizedMessage
                return@launch
            }
            var createdClassesCount = 0
            var totalSavedStudents = 0
            var lastCreatedClassName = ""
            try {
                for (draft in validDrafts) {
                    val created = repository.createClass(
                        teacherName = teacherName,
                        name = draft.name,
                        level = draft.level,
                        academicYear = draft.academicYear,
                        establishmentId = draft.establishmentId,
                        establishmentName = draft.establishmentName,
                        preferredQrToken = draft.preferredQrToken
                    )
                    createdClassesCount++
                    lastCreatedClassName = created.name
                    _selectedClassId.value = created.id
                    if (created.establishmentId.isNotBlank()) {
                        _selectedEstablishmentId.value = created.establishmentId
                    }

                    val savedCount = provisionAndSaveRosterStudents(
                        uiContext = uiContext,
                        svtClass = created,
                        rows = draft.students,
                        provClient = provClient
                    ) ?: return@launch
                    totalSavedStudents += savedCount
                }

                if (createdClassesCount == 1) {
                    _statusMessage.value = uiContext.getString(
                        R.string.pdf_class_create_single_success,
                        lastCreatedClassName,
                        totalSavedStudents
                    )
                } else if (createdClassesCount > 1) {
                    _statusMessage.value = uiContext.getString(
                        R.string.pdf_class_create_multi_success,
                        createdClassesCount,
                        totalSavedStudents
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(
                    uiContext,
                    e,
                    uiContext.getString(R.string.pdf_class_read_error)
                )
            } finally {
                withContext(NonCancellable) {
                    runCatching { provClient.auth.signOut() }
                    runCatching { provClient.close() }
                }
                _isImportingRoster.value = false
            }
        }
    }

    private suspend fun provisionAndSaveRosterStudents(
        uiContext: Context,
        svtClass: SvtClass,
        rows: List<ImportedStudentRow>,
        provClient: io.github.jan.supabase.SupabaseClient
    ): Int? {
        var savedCount = 0
        var authSignUpRateLimited = false
        val existingByMassar = teacherRoster.value
            .filter { it.classId == svtClass.id }
            .associateBy { AuthSessionDraft.normalizeMassar(it.massarNumber) }

        try {
            for ((idx, row) in rows.withIndex()) {
                val cleanMassar = AuthSessionDraft.normalizeMassar(row.massarNumber)
                if (cleanMassar.length < 2 || row.fullName.trim().length < 2) continue

                val existing = existingByMassar[cleanMassar]
                val password = existing?.provisionalPassword?.takeIf { it.length >= 6 }
                    ?: row.provisionalPassword.trim().takeIf { it.length >= 6 }
                    ?: AuthSessionDraft.generateProvisionalPassword()
                val authEmail = AuthSessionDraft.massarToAuthEmail(cleanMassar)

                var studentUid = existing?.studentUid.orEmpty()
                if (studentUid.isBlank() && !authSignUpRateLimited) {
                    if (idx > 0 && rows.size > 5) {
                        delay(80L)
                    }
                    try {
                        val createdUser = provClient.auth.signUpWith(Email) {
                            email = authEmail
                            this.password = password
                            data = buildJsonObject {
                                put("full_name", row.fullName.trim())
                            }
                        }
                        studentUid = (createdUser?.id ?: provClient.auth.currentUserOrNull()?.id).orEmpty()
                    } catch (authEx: AuthRestException) {
                        val code = authEx.normalizedAuthCode()
                        val msg = "${authEx.errorDescription} ${authEx.message.orEmpty()}"
                        when {
                            authEx.isUserAlreadyExistsError() -> {
                                val signedIn = runCatching {
                                    provClient.auth.signInWith(Email) {
                                        email = authEmail
                                        this.password = password
                                    }
                                    provClient.auth.currentUserOrNull()
                                }.getOrNull()
                                studentUid = signedIn?.id ?: studentUid
                            }
                            code == "signupdisabled" ||
                                code == "emailproviderdisabled" ||
                                msg.contains("Signups not allowed", ignoreCase = true) -> {
                                _actionError.value = uiContext.getString(R.string.auth_error_email_disabled)
                                return null
                            }
                            authEx.statusCode == 429 ||
                                code.contains("ratelimit") ||
                                msg.contains("rate limit", ignoreCase = true) -> {
                                // Brief single retry, then fall back to saving roster rows without blocking import
                                delay(1000L)
                                val retriedUser = runCatching {
                                    provClient.auth.signUpWith(Email) {
                                        email = authEmail
                                        this.password = password
                                        data = buildJsonObject {
                                            put("full_name", row.fullName.trim())
                                        }
                                    }
                                }.getOrNull()
                                studentUid = (retriedUser?.id ?: provClient.auth.currentUserOrNull()?.id).orEmpty()
                                if (studentUid.isBlank()) {
                                    authSignUpRateLimited = true
                                }
                            }
                            else -> {
                                Log.w("SvtMainViewModel", "Skipping auth pre-provisioning for $cleanMassar: ${authEx.message}")
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("SvtMainViewModel", "Transient auth pre-provisioning failure for $cleanMassar", e)
                    }
                }

                val rosterItem = RosterStudent(
                    id = "${svtClass.id}_$cleanMassar",
                    classId = svtClass.id,
                    className = svtClass.name,
                    teacherId = currentUserId,
                    teacherName = svtClass.teacherName,
                    qrToken = svtClass.qrToken,
                    fullName = row.fullName.trim(),
                    massarNumber = cleanMassar,
                    provisionalPassword = password,
                    studentUid = studentUid,
                    qrPayload = "BIOTERRE:${svtClass.qrToken}|$cleanMassar"
                )
                repository.saveRosterStudent(rosterItem, notify = false)
                savedCount++
            }
        } finally {
            if (savedCount > 0) {
                repository.notifyRosterChanged()
            }
        }
        return savedCount
    }

    fun addManualRosterStudent(
        uiContext: Context,
        svtClass: SvtClass,
        fullName: String,
        massarNumber: String
    ) {
        val cleanMassar = AuthSessionDraft.normalizeMassar(massarNumber)
        val cleanName = fullName.trim()
        if (cleanMassar.length < 4 || cleanName.length < 2) {
            _actionError.value = uiContext.getString(R.string.error_massar_required)
            return
        }
        importRosterStudentsToClass(
            uiContext = uiContext,
            svtClass = svtClass,
            rows = listOf(ImportedStudentRow(fullName = cleanName, massarNumber = cleanMassar))
        )
    }

    fun updateStudentOfficialName(
        uiContext: Context,
        studentId: String?,
        rosterId: String?,
        classId: String,
        massarNumber: String,
        newName: String,
        onDone: (Boolean) -> Unit = {}
    ) {
        val cleanName = newName.trim()
        if (cleanName.length < 2) {
            _actionError.value = uiContext.getString(R.string.student_name_invalid_error)
            onDone(false)
            return
        }
        viewModelScope.launch {
            try {
                repository.updateStudentNameByTeacher(
                    studentId = studentId,
                    rosterId = rosterId,
                    classId = classId,
                    massarNumber = massarNumber,
                    newName = cleanName
                )
                _statusMessage.value = uiContext.getString(R.string.student_name_updated_success, cleanName)
                onDone(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
                onDone(false)
            }
        }
    }

    fun deleteRosterStudent(roster: RosterStudent) {
        viewModelScope.launch {
            try {
                repository.deleteRosterStudent(roster.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun generateQuizWithAi(chapter: String, level: String, count: Int, language: AppLanguage) {
        viewModelScope.launch {
            _aiQuizState.value = AiQuizState.Loading
            try {
                val draft = aiRepository.generateSvtQuiz(chapter, level, count, language)
                _aiQuizState.value = AiQuizState.Success(draft)
            } catch (e: CancellationException) {
                throw e
            } catch (_: AiQuotaExceededException) {
                _aiQuizState.value = AiQuizState.Error(context.getString(R.string.quota_exceeded_ai_error))
            } catch (e: AiAppCheckException) {
                val rawDetail = e.cause?.localizedMessage ?: e.localizedMessage.orEmpty()
                val diag = appCheckDiagnosticTag()
                val detail = if (rawDetail.isNotBlank()) "$rawDetail • $diag" else diag
                val base = context.getString(R.string.quiz_ai_error_appcheck)
                _aiQuizState.value = AiQuizState.Error("$base\n($detail)")
            } catch (e: Exception) {
                _aiQuizState.value = AiQuizState.Error(
                    userFriendlyFirestoreErrorMessage(context, e, "AI generation error")
                )
            }
        }
    }

    fun publishQuiz(
        classId: String,
        title: String,
        description: String,
        chapterSvt: String,
        questions: List<QuizQuestion>,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ) {
        publishQuizToClasses(
            uiContext = context,
            classIds = listOf(classId),
            title = title,
            description = description,
            chapterSvt = chapterSvt,
            questions = questions,
            notifTitle = notifTitle,
            notifBody = notifBody,
            isDownloadable = isDownloadable
        )
    }

    fun publishQuizToClasses(
        uiContext: Context,
        classIds: List<String>,
        title: String,
        description: String,
        chapterSvt: String,
        questions: List<QuizQuestion>,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ) {
        val targetClassIds = classIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targetClassIds.isEmpty()) {
            _actionError.value = uiContext.getString(R.string.quiz_min_one_class_error)
            return
        }
        val enrollmentsSnapshot = teacherEnrollments.value
        viewModelScope.launch {
            var publishedCount = 0
            try {
                for (targetClassId in targetClassIds) {
                    val approvedIds = enrollmentsSnapshot
                        .filter { it.classId == targetClassId && it.status == "approved" }
                        .map { it.studentId }
                    repository.createQuizForClass(
                        classId = targetClassId,
                        title = title,
                        description = description,
                        chapterSvt = chapterSvt,
                        questions = questions,
                        approvedStudentIds = approvedIds,
                        notifTitle = notifTitle,
                        notifBody = notifBody,
                        isDownloadable = isDownloadable
                    )
                    publishedCount++
                }
                if (publishedCount > 0) {
                    _statusMessage.value = uiContext.getString(
                        R.string.quiz_published_classes_success,
                        publishedCount
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun toggleQuizDownloadable(quiz: Quiz) {
        viewModelScope.launch {
            try {
                repository.updateQuizDownloadable(quiz.id, !quiz.isDownloadable)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun deleteQuiz(uiContext: Context, quiz: Quiz) {
        viewModelScope.launch {
            try {
                repository.deleteQuiz(quiz)
                offlineStorage.removeOfflineQuiz(quiz.id)
                _statusMessage.value = uiContext.getString(R.string.quiz_deleted_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun downloadQuizOffline(uiContext: Context, quiz: Quiz) {
        viewModelScope.launch {
            try {
                offlineStorage.saveQuizOffline(quiz)
                _statusMessage.value = uiContext.getString(R.string.offline_download_success, quiz.title)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = uiContext,
                    error = e,
                    fallback = "Error",
                    isStudent = isStudentActor()
                )
            }
        }
    }

    fun removeOfflineQuiz(quizId: String) {
        viewModelScope.launch {
            offlineStorage.removeOfflineQuiz(quizId)
        }
    }

    fun submitQuizAttempt(
        uiContext: Context,
        quiz: Quiz,
        selectedAnswers: List<Int>,
        perQuestionSeconds: List<Long>,
        totalDurationSeconds: Long,
        diagramAnswers: Map<Int, Map<String, String>> = emptyMap(),
        onSubmitted: (QuizAttempt) -> Unit
    ) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        val computed = DiagramExerciseLogic.computeAttemptScoring(
            questions = quiz.questions,
            selectedAnswers = selectedAnswers,
            perQuestionSeconds = perQuestionSeconds,
            diagramAnswers = diagramAnswers
        )
        val answersRecords = computed.answers
        val score = computed.score
        val maxScore = computed.maxScore
        val deterministicAttemptId = buildDeterministicAttemptId(quiz.id, currentUserId)

        val localAttempt = QuizAttempt(
            id = deterministicAttemptId,
            quizId = quiz.id,
            quizTitle = quiz.title,
            classId = quiz.classId,
            teacherId = quiz.teacherId,
            studentId = currentUserId,
            studentName = profile.fullName,
            score = score,
            maxScore = maxScore,
            totalDurationSeconds = totalDurationSeconds.coerceAtLeast(0L),
            answers = answersRecords
        )

        val pendingRecord = PendingQuizAttempt(
            attemptId = deterministicAttemptId,
            quizId = quiz.id,
            quizTitle = quiz.title,
            classId = quiz.classId,
            teacherId = quiz.teacherId,
            studentId = currentUserId,
            studentName = profile.fullName,
            score = score,
            maxScore = maxScore,
            totalDurationSeconds = totalDurationSeconds.coerceAtLeast(0L),
            answers = answersRecords,
            createdAtMillis = System.currentTimeMillis()
        )

        viewModelScope.launch {
            if (!isOnline.value) {
                offlineStorage.enqueuePendingAttempt(pendingRecord)
                _statusMessage.value = uiContext.getString(R.string.offline_attempt_cached_msg)
                onSubmitted(localAttempt)
                return@launch
            }

            try {
                val savedAttempt = repository.submitQuizAttempt(
                    quiz = quiz,
                    studentName = profile.fullName,
                    selectedAnswers = selectedAnswers,
                    perQuestionSeconds = perQuestionSeconds,
                    totalDurationSeconds = totalDurationSeconds,
                    attemptId = deterministicAttemptId,
                    diagramAnswers = diagramAnswers
                )
                onSubmitted(savedAttempt)
                val updatedAttempts = studentAttempts.value.filterNot { it.quizId == quiz.id } + savedAttempt
                evaluateAndNotifyBadges(
                    uiContext = uiContext,
                    profile = profile,
                    attempts = updatedAttempts,
                    trackings = studentVideoOnlyTracking.value,
                    teacherId = quiz.teacherId
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Online attempt submission failed, caching offline for auto-sync", e)
                offlineStorage.enqueuePendingAttempt(pendingRecord)
                _statusMessage.value = uiContext.getString(R.string.offline_attempt_cached_msg)
                onSubmitted(localAttempt)
            }
        }
    }

    private fun isPermanentOfflineSyncFailure(error: Throwable): Boolean {
        if (isPermissionDeniedError(error)) return true
        val pgErr = generateSequence(error) { it.cause }
            .filterIsInstance<PostgrestRestException>()
            .firstOrNull() ?: return false
        val code = pgErr.code.orEmpty()
        return (pgErr.statusCode in 400..499 && pgErr.statusCode != 408 && pgErr.statusCode != 429) ||
            code in setOf("23505", "23503", "22P02", "42501")
    }

    fun syncPendingOfflineData(uiContext: Context) {
        if (!isOnline.value || _sessionEnded.value) return
        if (SupabaseClientProvider.currentUserIdOrNull() != currentUserId) return
        if (studentEnrollment.value?.status != "approved") return
        viewModelScope.launch {
            syncMutex.withLock {
                if (!isOnline.value || _sessionEnded.value) return@withLock
                if (SupabaseClientProvider.currentUserIdOrNull() != currentUserId) return@withLock
                if (studentEnrollment.value?.status != "approved") return@withLock
                val attemptsToSync = offlineStorage.pendingAttempts.value
                val trackingsToSync = offlineStorage.pendingVideoTrackings.value
                if (attemptsToSync.isEmpty() && trackingsToSync.isEmpty()) return@withLock

                _isSyncingOffline.value = true
                var syncedCount = 0
                var lastTeacherId = ""
                var quotaExhausted = false
                try {
                    for (pending in attemptsToSync) {
                        if (quotaExhausted || _sessionEnded.value) break
                        try {
                            repository.syncPendingQuizAttempt(
                                attemptId = pending.attemptId,
                                quizId = pending.quizId,
                                quizTitle = pending.quizTitle,
                                classId = pending.classId,
                                teacherId = pending.teacherId,
                                studentName = pending.studentName,
                                score = pending.score,
                                maxScore = pending.maxScore,
                                totalDurationSeconds = pending.totalDurationSeconds,
                                answers = pending.answers
                            )
                            offlineStorage.removePendingAttempt(pending.attemptId)
                            lastTeacherId = pending.teacherId
                            syncedCount++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (isQuotaExceededError(e)) {
                                quotaExhausted = true
                                _actionError.value = studentSafeErrorMessage(
                                    uiContext,
                                    isStudentActor(),
                                    uiContext.getString(R.string.quota_exceeded_error)
                                )
                                break
                            }
                            if (isPermanentOfflineSyncFailure(e)) {
                                Log.w(TAG, "Dropping unrecoverable pending attempt ${pending.attemptId}", e)
                                offlineStorage.removePendingAttempt(pending.attemptId)
                            } else {
                                Log.w(TAG, "Failed syncing pending attempt ${pending.attemptId}", e)
                            }
                        }
                    }

                    for (tracking in trackingsToSync) {
                        if (quotaExhausted || _sessionEnded.value) break
                        try {
                            val remoteExisting = remoteStudentVideoTracking.value.firstOrNull {
                                it.resourceId == tracking.resource.id
                            }
                            val metrics = SvtRepository.computeVideoTrackingMetrics(
                                positionSeconds = tracking.maxPositionSeconds,
                                totalDurationSeconds = tracking.totalDurationSeconds,
                                resourceDurationSeconds = tracking.resource.durationSeconds,
                                prevPositionSeconds = remoteExisting?.maxPositionSeconds ?: 0L,
                                prevPercentage = remoteExisting?.watchedPercentage ?: 0.0,
                                watchedPercentOverride = tracking.watchedPercentageOverride.takeIf { it > 0.0 }
                            )
                            if (remoteExisting != null && SvtRepository.shouldSkipVideoTrackingSync(remoteExisting, metrics)) {
                                offlineStorage.removePendingVideoTracking(tracking.resource.id)
                                continue
                            }
                            repository.upsertVideoTracking(
                                resource = tracking.resource,
                                studentName = tracking.studentName,
                                positionSeconds = tracking.maxPositionSeconds,
                                totalDurationSeconds = tracking.totalDurationSeconds,
                                existingTracking = remoteExisting,
                                watchedPercentOverride = tracking.watchedPercentageOverride.takeIf { it > 0.0 },
                                knownRemoteExists = remoteExisting != null
                            )
                            offlineStorage.removePendingVideoTracking(tracking.resource.id)
                            lastTeacherId = tracking.resource.teacherId
                            syncedCount++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (isQuotaExceededError(e)) {
                                quotaExhausted = true
                                _actionError.value = studentSafeErrorMessage(
                                    uiContext,
                                    isStudentActor(),
                                    uiContext.getString(R.string.quota_exceeded_error)
                                )
                                break
                            }
                            if (isPermanentOfflineSyncFailure(e)) {
                                Log.w(TAG, "Dropping unrecoverable pending tracking ${tracking.resource.id}", e)
                                offlineStorage.removePendingVideoTracking(tracking.resource.id)
                            } else {
                                Log.w(TAG, "Failed syncing pending video tracking ${tracking.resource.id}", e)
                            }
                        }
                    }

                    if (syncedCount > 0 && !quotaExhausted) {
                        _statusMessage.value = uiContext.getString(R.string.offline_sync_completed, syncedCount)
                        val profile = (profileState.value as? ProfileGateState.Ready)?.profile
                        if (profile != null && profile.role == "student") {
                            evaluateAndNotifyBadges(
                                uiContext = uiContext,
                                profile = profile,
                                attempts = studentAttempts.value,
                                trackings = studentVideoOnlyTracking.value,
                                teacherId = lastTeacherId.ifBlank { studentEnrollment.value?.teacherId.orEmpty() }
                            )
                        }
                    }
                } finally {
                    _isSyncingOffline.value = false
                }
            }
        }
    }

    fun addResource(
        uiContext: Context,
        classId: String,
        title: String,
        description: String,
        type: String,
        fileUrl: String,
        durationSeconds: Long,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ) {
        addResourceToClasses(
            uiContext = uiContext,
            classIds = listOf(classId),
            title = title,
            description = description,
            type = type,
            fileUrl = fileUrl,
            durationSeconds = durationSeconds,
            notifTitle = notifTitle,
            notifBody = notifBody,
            isDownloadable = isDownloadable
        )
    }

    fun addResourceToClasses(
        uiContext: Context,
        classIds: List<String>,
        title: String,
        description: String,
        type: String,
        fileUrl: String,
        durationSeconds: Long,
        notifTitle: String,
        notifBody: String,
        isDownloadable: Boolean = false
    ) {
        val targetClassIds = classIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targetClassIds.isEmpty()) {
            _actionError.value = uiContext.getString(R.string.resource_min_one_class_error)
            return
        }
        val enrollmentsSnapshot = teacherEnrollments.value
        val approvedByClass = targetClassIds.associateWith { cid ->
            enrollmentsSnapshot
                .filter { it.classId == cid && it.status == "approved" }
                .map { it.studentId }
        }
        val trimmedUrl = fileUrl.trim()
        val isLocalPickedUri = trimmedUrl.startsWith("content://", ignoreCase = true) ||
            trimmedUrl.startsWith("file://", ignoreCase = true)

        viewModelScope.launch {
            if (isLocalPickedUri) {
                _isUploadingResource.value = true
            }
            try {
                if (isLocalPickedUri) {
                    repository.uploadChunkedResourceToClasses(
                        appContext = uiContext.applicationContext,
                        classIds = targetClassIds,
                        title = title,
                        description = description,
                        type = type,
                        contentUriString = trimmedUrl,
                        durationSeconds = durationSeconds,
                        approvedStudentIdsByClass = approvedByClass,
                        notifTitle = notifTitle,
                        notifBody = notifBody,
                        isDownloadable = isDownloadable
                    )
                } else {
                    val normalized = OfflineStorageManager.normalizeDownloadUrl(trimmedUrl)
                    repository.createResourceForClasses(
                        classIds = targetClassIds,
                        title = title,
                        description = description,
                        type = type,
                        fileUrl = normalized,
                        durationSeconds = durationSeconds,
                        approvedStudentIdsByClass = approvedByClass,
                        notifTitle = notifTitle,
                        notifBody = notifBody,
                        isDownloadable = isDownloadable
                    )
                }
                _statusMessage.value = if (targetClassIds.size > 1) {
                    uiContext.getString(
                        R.string.resource_published_classes_success,
                        targetClassIds.size
                    )
                } else {
                    uiContext.getString(R.string.resource_upload_success, title.trim())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: ResourceUploadTooLargeException) {
                val maxMb = (e.maxBytes / (1024L * 1024L)).toInt()
                _actionError.value = uiContext.getString(R.string.resource_too_large_error, maxMb)
            } catch (_: ResourceReadException) {
                _actionError.value = uiContext.getString(R.string.resource_read_error)
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(
                    uiContext,
                    e,
                    uiContext.getString(R.string.resource_read_error)
                )
            } finally {
                _isUploadingResource.value = false
            }
        }
    }

    fun deleteResource(resource: CourseResource) {
        viewModelScope.launch {
            try {
                repository.deleteResource(resource)
                offlineStorage.removeDownloadedResource(resource.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun prepareResourceUriForViewing(
        uiContext: Context,
        resource: CourseResource,
        currentUri: String,
        onReady: (String) -> Unit
    ) {
        val scheme = Uri.parse(currentUri).scheme?.lowercase()
        val shouldCacheLocally = scheme == OfflineStorageManager.FIRESTORE_CHUNK_SCHEME ||
            scheme == "content" ||
            (resource.type in listOf("pdf", "word", "image") && (scheme == "http" || scheme == "https"))

        if (!shouldCacheLocally) {
            onReady(currentUri)
            return
        }

        viewModelScope.launch {
            try {
                val cachedFile = offlineStorage.ensureLocalCacheForViewing(resource)
                onReady(Uri.fromFile(cachedFile).toString())
            } catch (e: CancellationException) {
                throw e
            } catch (_: LocalUriUnavailableException) {
                _actionError.value = studentSafeErrorMessage(
                    uiContext,
                    isStudentActor(),
                    uiContext.getString(R.string.resource_legacy_local_uri_error)
                )
            } catch (e: Exception) {
                val detailed = if (isQuotaExceededError(e)) {
                    uiContext.getString(R.string.quota_exceeded_error)
                } else {
                    uiContext.getString(
                        R.string.offline_download_error,
                        e.localizedMessage ?: "Error"
                    )
                }
                _actionError.value = studentSafeErrorMessage(uiContext, isStudentActor(), detailed)
            }
        }
    }

    fun toggleResourceDownloadable(resource: CourseResource) {
        viewModelScope.launch {
            try {
                repository.updateResourceDownloadable(resource.id, !resource.isDownloadable)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun downloadResourceOffline(uiContext: Context, resource: CourseResource) {
        viewModelScope.launch {
            try {
                val record = offlineStorage.downloadResource(resource, exportToPublicDownloads = true)
                val sizeLabel = OfflineStorageManager.formatBytesReadable(record.fileSizeBytes)
                _statusMessage.value = if (record.publicDisplayPath.isNotBlank()) {
                    uiContext.getString(R.string.offline_download_saved_device, resource.title, sizeLabel)
                } else {
                    uiContext.getString(R.string.offline_download_success, resource.title)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: LocalUriUnavailableException) {
                _actionError.value = studentSafeErrorMessage(
                    uiContext,
                    isStudentActor(),
                    uiContext.getString(R.string.resource_legacy_local_uri_error)
                )
            } catch (e: Exception) {
                val detailed = if (isQuotaExceededError(e)) {
                    uiContext.getString(R.string.quota_exceeded_error)
                } else {
                    uiContext.getString(
                        R.string.offline_download_error,
                        e.localizedMessage ?: "Error"
                    )
                }
                _actionError.value = studentSafeErrorMessage(uiContext, isStudentActor(), detailed)
            }
        }
    }

    fun removeOfflineResource(resourceId: String) {
        viewModelScope.launch {
            offlineStorage.removeDownloadedResource(resourceId)
        }
    }

    fun recordFileOpened(
        uiContext: Context,
        resource: CourseResource
    ) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "student" || resource.id.isBlank()) return

        val existing = studentVideoTracking.value.firstOrNull { it.resourceId == resource.id }
        if (existing != null && existing.watchedPercentage >= 100.0) return
        val remoteExisting = remoteStudentVideoTracking.value.firstOrNull { it.resourceId == resource.id }

        viewModelScope.launch {
            if (!isOnline.value) {
                offlineStorage.enqueuePendingVideoTracking(
                    PendingVideoTracking(
                        resource = resource,
                        studentName = profile.fullName,
                        maxPositionSeconds = 1L,
                        totalDurationSeconds = 1L,
                        updatedAtMillis = System.currentTimeMillis(),
                        watchedPercentageOverride = 100.0
                    )
                )
                return@launch
            }
            try {
                repository.recordFileOpenedTracking(
                    resource = resource,
                    studentName = profile.fullName,
                    existingTracking = remoteExisting,
                    knownRemoteExists = remoteExisting != null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "File open tracking offline fallback", e)
                offlineStorage.enqueuePendingVideoTracking(
                    PendingVideoTracking(
                        resource = resource,
                        studentName = profile.fullName,
                        maxPositionSeconds = 1L,
                        totalDurationSeconds = 1L,
                        updatedAtMillis = System.currentTimeMillis(),
                        watchedPercentageOverride = 100.0
                    )
                )
            }
        }
    }

    fun recordVideoProgress(
        uiContext: Context,
        resource: CourseResource,
        positionSeconds: Long,
        durationSeconds: Long,
        watchedPercentOverride: Double? = null
    ) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "student") return
        val hasProgress = positionSeconds > 0L || (watchedPercentOverride != null && watchedPercentOverride > 0.0)
        if (!hasProgress) return

        val existing = studentVideoTracking.value.firstOrNull { it.resourceId == resource.id }
        val metrics = SvtRepository.computeVideoTrackingMetrics(
            positionSeconds = positionSeconds,
            totalDurationSeconds = durationSeconds,
            resourceDurationSeconds = resource.durationSeconds,
            prevPositionSeconds = existing?.maxPositionSeconds ?: 0L,
            prevPercentage = existing?.watchedPercentage ?: 0.0,
            watchedPercentOverride = watchedPercentOverride
        )
        if (SvtRepository.shouldSkipVideoTrackingSync(existing, metrics)) {
            return
        }

        val remoteExisting = remoteStudentVideoTracking.value.firstOrNull { it.resourceId == resource.id }
        val safeOverride = watchedPercentOverride?.coerceIn(0.0, 100.0) ?: 0.0
        viewModelScope.launch {
            if (!isOnline.value) {
                offlineStorage.enqueuePendingVideoTracking(
                    PendingVideoTracking(
                        resource = resource,
                        studentName = profile.fullName,
                        maxPositionSeconds = metrics.maxPositionSeconds,
                        totalDurationSeconds = metrics.durationSeconds,
                        updatedAtMillis = System.currentTimeMillis(),
                        watchedPercentageOverride = safeOverride
                    )
                )
                return@launch
            }
            try {
                val updated = repository.upsertVideoTracking(
                    resource = resource,
                    studentName = profile.fullName,
                    positionSeconds = positionSeconds,
                    totalDurationSeconds = durationSeconds,
                    existingTracking = remoteExisting ?: existing,
                    watchedPercentOverride = watchedPercentOverride,
                    knownRemoteExists = remoteExisting != null
                )
                if (updated.status == "completed" && existing?.status != "completed") {
                    val mergedTrackings = filterVideoOnlyTrackings(
                        studentVideoTracking.value.filterNot { it.resourceId == resource.id } + updated,
                        studentResources.value
                    )
                    evaluateAndNotifyBadges(
                        uiContext = uiContext,
                        profile = profile,
                        attempts = studentAttempts.value,
                        trackings = mergedTrackings,
                        teacherId = resource.teacherId
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Video tracking offline fallback", e)
                offlineStorage.enqueuePendingVideoTracking(
                    PendingVideoTracking(
                        resource = resource,
                        studentName = profile.fullName,
                        maxPositionSeconds = metrics.maxPositionSeconds,
                        totalDurationSeconds = metrics.durationSeconds,
                        updatedAtMillis = System.currentTimeMillis(),
                        watchedPercentageOverride = safeOverride
                    )
                )
            }
        }
    }

    fun publishAnnouncement(
        classId: String,
        title: String,
        content: String,
        notifTitle: String,
        notifBody: String
    ) {
        publishAnnouncementToClasses(
            targetClassIds = listOf(classId),
            title = title,
            content = content,
            notifTitle = notifTitle,
            notifBody = notifBody
        )
    }

    fun publishAnnouncementToClasses(
        targetClassIds: List<String>,
        title: String,
        content: String,
        notifTitle: String,
        notifBody: String
    ) {
        val cleanClassIds = targetClassIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (cleanClassIds.isEmpty()) return
        viewModelScope.launch {
            try {
                for (classId in cleanClassIds) {
                    val approvedIds = teacherEnrollments.value
                        .filter { it.classId == classId && it.status == "approved" }
                        .map { it.studentId }
                    repository.createAnnouncement(
                        classId = classId,
                        title = title,
                        content = content,
                        approvedStudentIds = approvedIds,
                        notifTitle = notifTitle,
                        notifBody = notifBody
                    )
                }
                if (cleanClassIds.size > 1) {
                    _statusMessage.value = context.getString(
                        R.string.announcement_published_classes_success,
                        cleanClassIds.size
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun deleteAnnouncement(uiContext: Context, announcement: Announcement) {
        viewModelScope.launch {
            try {
                repository.deleteAnnouncement(announcement)
                _statusMessage.value = uiContext.getString(R.string.announcement_deleted_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun sendMessageAsStudent(content: String) {
        val enrollment = studentEnrollment.value ?: return
        if (enrollment.status != "approved") return
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (content.isBlank()) return
        viewModelScope.launch {
            try {
                repository.sendPrivateMessage(
                    classId = enrollment.classId,
                    teacherId = enrollment.teacherId,
                    studentId = currentUserId,
                    studentName = profile.fullName,
                    senderRole = "student",
                    content = content
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyErrorForRole(
                    context = context,
                    error = e,
                    fallback = "Error",
                    isStudent = true
                )
            }
        }
    }

    fun sendMessageAsTeacher(
        classId: String,
        studentId: String,
        studentName: String,
        content: String,
        notifTitle: String
    ) {
        if (content.isBlank()) return
        viewModelScope.launch {
            try {
                repository.sendPrivateMessage(
                    classId = classId,
                    teacherId = currentUserId,
                    studentId = studentId,
                    studentName = studentName,
                    senderRole = "teacher",
                    content = content,
                    notifTitleForStudent = notifTitle
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    fun markThreadRead(messages: List<PrivateMessage>) {
        viewModelScope.launch {
            repository.markMessagesAsRead(messages)
        }
    }

    fun deletePrivateMessageAsTeacher(uiContext: Context, message: PrivateMessage) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "teacher") return
        viewModelScope.launch {
            try {
                repository.deletePrivateMessage(message.id)
                _statusMessage.value = uiContext.getString(R.string.message_deleted_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun addCustomGlossaryEntry(
        uiContext: Context,
        domain: SvtDomain,
        term: String,
        definition: String,
        keyHint: String,
        keywordsRaw: String
    ) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "teacher") return
        val cleanTerm = term.trim()
        val cleanDef = definition.trim()
        if (cleanTerm.length < 2 || cleanDef.length < 4) {
            _actionError.value = uiContext.getString(R.string.glossary_add_validation_error)
            return
        }
        val keywords = keywordsRaw
            .split(',', ';', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(15)
        val approvedIds = teacherEnrollments.value
            .filter { it.status == "approved" }
            .map { it.studentId }
            .distinct()
            .take(500)
        viewModelScope.launch {
            try {
                repository.createCustomGlossaryEntry(
                    teacherName = profile.fullName,
                    domain = domain.name,
                    term = cleanTerm,
                    definition = cleanDef,
                    keyHint = keyHint,
                    keywords = keywords,
                    approvedStudentIds = approvedIds
                )
                _statusMessage.value = uiContext.getString(R.string.glossary_added_success, cleanTerm)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun deleteCustomGlossaryEntry(uiContext: Context, entry: CustomGlossaryEntry) {
        val profile = (profileState.value as? ProfileGateState.Ready)?.profile ?: return
        if (profile.role != "teacher") return
        viewModelScope.launch {
            try {
                repository.deleteCustomGlossaryEntry(entry.id)
                _statusMessage.value = uiContext.getString(R.string.glossary_deleted_success)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun markAllNotificationsRead() {
        viewModelScope.launch {
            repository.markAllNotificationsRead(studentNotifications.value)
        }
    }

    fun publishAppUpdate(
        uiContext: Context,
        classId: String,
        teacherName: String,
        versionCode: Int,
        versionName: String,
        releaseNotes: String,
        downloadUrl: String
    ) {
        publishAppUpdateToClasses(
            uiContext = uiContext,
            classIds = listOf(classId),
            teacherName = teacherName,
            versionCode = versionCode,
            versionName = versionName,
            releaseNotes = releaseNotes,
            downloadUrl = downloadUrl
        )
    }

    fun publishAppUpdateToClasses(
        uiContext: Context,
        classIds: List<String>,
        teacherName: String,
        versionCode: Int,
        versionName: String,
        releaseNotes: String,
        downloadUrl: String
    ) {
        val targetClassIds = classIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (targetClassIds.isEmpty()) {
            _actionError.value = uiContext.getString(R.string.quiz_min_one_class_error)
            return
        }
        if (AppUpdateUrlHelper.isGoogleDriveFolderUrl(downloadUrl)) {
            _actionError.value = uiContext.getString(R.string.app_update_drive_folder_error)
            return
        }
        val cleanUrl = AppUpdateUrlHelper.normalizeDownloadUrl(downloadUrl)
        if (!cleanUrl.startsWith("https://", ignoreCase = true) || cleanUrl.length < 10) {
            _actionError.value = uiContext.getString(R.string.app_update_invalid_url)
            return
        }
        if (versionCode < 1 || versionName.trim().isEmpty()) {
            _actionError.value = uiContext.getString(R.string.app_update_invalid_version)
            return
        }
        val enrollmentsSnapshot = teacherEnrollments.value
        val cleanVersion = versionName.trim()
        val notifTitle = uiContext.getString(R.string.app_update_notif_title, cleanVersion)
        val notifBody = releaseNotes.trim().ifBlank {
            uiContext.getString(R.string.app_update_available_title, cleanVersion, versionCode)
        }
        viewModelScope.launch {
            var publishedCount = 0
            try {
                for (targetClassId in targetClassIds) {
                    val approvedIds = enrollmentsSnapshot
                        .filter { it.classId == targetClassId && it.status == "approved" }
                        .map { it.studentId }
                    repository.publishAppUpdate(
                        classId = targetClassId,
                        teacherName = teacherName,
                        versionCode = versionCode,
                        versionName = cleanVersion,
                        releaseNotes = releaseNotes,
                        downloadUrl = cleanUrl,
                        approvedStudentIds = approvedIds,
                        notifTitle = notifTitle,
                        notifBody = notifBody
                    )
                    publishedCount++
                }
                if (publishedCount > 0) {
                    _statusMessage.value = if (publishedCount == 1) {
                        uiContext.getString(R.string.app_update_published_success, cleanVersion)
                    } else {
                        uiContext.getString(R.string.app_update_published_classes_success, cleanVersion, publishedCount)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(uiContext, e, "Error")
            }
        }
    }

    fun deleteAppUpdate(updateId: String) {
        viewModelScope.launch {
            try {
                repository.deleteAppUpdate(updateId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _actionError.value = userFriendlyFirestoreErrorMessage(context, e, "Error")
            }
        }
    }

    private fun buildDeterministicAttemptId(quizId: String, studentId: String): String {
        val raw = "att_${quizId}_$studentId"
        return raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(120)
    }

    companion object {
        private const val TAG = "SvtMainViewModel"
        private const val STREAM_STOP_TIMEOUT_MS = 120_000L

        fun filterVideoOnlyTrackings(
            trackings: List<VideoTracking>,
            resources: List<CourseResource>
        ): List<VideoTracking> {
            if (resources.isEmpty()) return trackings
            val nonVideoIds = resources.filter { it.type != "video" }.map { it.id }.toSet()
            return trackings.filterNot { it.resourceId in nonVideoIds }
        }
    }
}
