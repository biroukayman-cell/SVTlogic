package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DownloadForOffline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OfflinePin
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import org.json.JSONObject
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.AppLanguage
import com.example.core.AvatarStorageHelper
import com.example.core.DiagramExerciseLogic
import com.example.core.ExternalAiParsedQuiz
import com.example.core.ExternalAiQuizHelper
import com.example.core.QrCodeUtils
import com.example.core.TeacherAnalyticsLogic
import com.example.data.ai.GeneratedQuizDraft
import com.example.data.model.DiagramTargetZone
import com.example.data.model.Enrollment
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.QuizQuestion
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import com.example.data.svt.SvtKnowledgeCatalog
import com.example.ui.components.CreateDiagramExerciseDialog
import com.example.ui.components.DiagramCorrectionPreview
import com.example.ui.components.DiagramZoneEditorCanvas
import com.example.ui.components.InteractiveDiagramQuestionPlayer
import com.example.ui.components.QuestionSuccessRatioBar
import com.example.ui.components.QuizQuestionImageBanner
import com.example.ui.components.StudentQuizAnswersReviewDialog
import com.example.ui.components.StudentQuizReviewEntry
import com.example.ui.components.SvtEmptyStateCard
import com.example.ui.components.SvtHeroBannerCard
import com.example.ui.theme.SvtCoralError
import com.example.ui.theme.SvtEmeraldPrimary
import com.example.ui.theme.SvtOceanSecondary
import com.example.ui.theme.SvtSuccess
import com.example.ui.theme.SvtWarning
import com.example.ui.viewmodel.AiQuizState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExercisesTab(
    isTeacher: Boolean,
    isOnline: Boolean,
    selectedClassId: String?,
    teacherClasses: List<SvtClass> = emptyList(),
    teacherRoster: List<RosterStudent> = emptyList(),
    teacherEnrollments: List<Enrollment> = emptyList(),
    quizzes: List<Quiz>,
    attempts: List<QuizAttempt>,
    downloadedQuizIds: Set<String>,
    pendingAttemptQuizIds: Set<String>,
    aiQuizState: AiQuizState,
    onGenerateWithAi: (chapter: String, level: String, count: Int) -> Unit,
    onResetAiState: () -> Unit,
    onPublishQuiz: (
        classIds: List<String>,
        title: String,
        description: String,
        chapter: String,
        questions: List<QuizQuestion>,
        isDownloadable: Boolean
    ) -> Unit,
    onToggleQuizDownloadable: (Quiz) -> Unit,
    onDownloadQuizOffline: (Quiz) -> Unit,
    onRemoveOfflineQuiz: (String) -> Unit,
    onSubmitAttempt: (
        quiz: Quiz,
        selectedAnswers: List<Int>,
        perQuestionSeconds: List<Long>,
        totalSeconds: Long,
        diagramAnswers: Map<Int, Map<String, String>>,
        onDone: (QuizAttempt) -> Unit
    ) -> Unit,
    onDeleteQuiz: (Quiz) -> Unit = {},
    onOpenQcmResults: (() -> Unit)? = null,
    onAnalyzeQuizErrorsWithAi: ((Quiz) -> Unit)? = null,
    currentLanguage: AppLanguage = AppLanguage.FR,
    isGuestMode: Boolean = false,
    onGuestBlocked: () -> Unit = {}
) {
    var activeQuizId by rememberSaveable { mutableStateOf<String?>(null) }
    var attemptQuizId by rememberSaveable { mutableStateOf<String?>(null) }
    var justSubmittedAttempt by remember { mutableStateOf<QuizAttempt?>(null) }
    var showCreateQuizDialog by rememberSaveable { mutableStateOf(false) }
    var showCreateDiagramDialog by rememberSaveable { mutableStateOf(false) }
    var preFilledManualChapter by rememberSaveable { mutableStateOf("") }
    var preFilledDraft by remember { mutableStateOf<GeneratedQuizDraft?>(null) }
    var preFilledTargetClassIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAiGeneratorDialog by rememberSaveable { mutableStateOf(false) }
    var showExternalAiDialog by rememberSaveable { mutableStateOf(false) }
    var statsQuizId by rememberSaveable { mutableStateOf<String?>(null) }
    var quizToDeleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var offlineOnlyFilter by rememberSaveable { mutableStateOf(false) }
    val activeQuizToPlay = activeQuizId?.let { id -> quizzes.firstOrNull { it.id == id } }
    val attemptToView = justSubmittedAttempt ?: attemptQuizId?.let { id -> attempts.firstOrNull { it.quizId == id } }
    val statsQuiz = statsQuizId?.let { id -> quizzes.firstOrNull { it.id == id } }
    val quizToDelete = quizToDeleteId?.let { id -> quizzes.firstOrNull { it.id == id } }

    val classQuizzes = remember(quizzes, selectedClassId, isTeacher) {
        if (isTeacher && selectedClassId != null) quizzes.filter { it.classId == selectedClassId }
        else quizzes
    }

    val visibleQuizzes = remember(classQuizzes, offlineOnlyFilter, downloadedQuizIds, isTeacher) {
        if (!isTeacher && offlineOnlyFilter) {
            classQuizzes.filter { downloadedQuizIds.contains(it.id) }
        } else {
            classQuizzes
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            SvtHeroBannerCard(
                title = stringResource(id = R.string.tab_exercises),
                subtitle = stringResource(id = R.string.app_subtitle),
                backgroundResId = R.drawable.img_tab_exercises
            )
        }

        if (isTeacher) {
            item {
                if (teacherClasses.isEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                    ) {
                        Text(
                            text = stringResource(id = R.string.no_class_selected),
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                } else {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                preFilledManualChapter = ""
                                preFilledDraft = null
                                preFilledTargetClassIds = emptySet()
                                showCreateQuizDialog = true
                            },
                            modifier = Modifier.testTag("create_quiz_button")
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.quiz_create))
                        }
                        FilledTonalButton(
                            onClick = { showCreateDiagramDialog = true },
                            modifier = Modifier.testTag("create_diagram_quiz_button")
                        ) {
                            Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.diagram_create_btn))
                        }
                        OutlinedButton(
                            onClick = {
                                onResetAiState()
                                showAiGeneratorDialog = true
                            },
                            modifier = Modifier.testTag("ai_generate_quiz_button")
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.quiz_ai_generate))
                        }
                        OutlinedButton(
                            onClick = { showExternalAiDialog = true },
                            modifier = Modifier.testTag("external_ai_quiz_button")
                        ) {
                            Icon(Icons.Filled.Psychology, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.quiz_external_ai_button))
                        }
                        if (onOpenQcmResults != null) {
                            OutlinedButton(
                                onClick = onOpenQcmResults,
                                modifier = Modifier.testTag("open_teacher_qcm_results_button")
                            ) {
                                Icon(Icons.Filled.BarChart, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(id = R.string.quiz_view_student_results_btn))
                            }
                        }
                    }
                }
            }
        } else {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !offlineOnlyFilter,
                        onClick = { offlineOnlyFilter = false },
                        label = { Text(stringResource(id = R.string.resource_type_all)) }
                    )
                    FilterChip(
                        selected = offlineOnlyFilter,
                        onClick = { offlineOnlyFilter = true },
                        leadingIcon = {
                            Icon(Icons.Filled.OfflinePin, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(stringResource(id = R.string.offline_filter_downloaded, downloadedQuizIds.size))
                        },
                        modifier = Modifier.testTag("quiz_offline_filter_chip")
                    )
                }
            }
        }

        if (visibleQuizzes.isEmpty()) {
            item {
                SvtEmptyStateCard(
                    title = stringResource(id = R.string.quiz_empty)
                )
            }
        } else {
            items(visibleQuizzes, key = { it.id }) { quiz ->
                val studentAttempt = if (!isTeacher) {
                    attempts.firstOrNull { it.quizId == quiz.id }
                } else null
                val quizAttempts = if (isTeacher) {
                    attempts.filter { it.quizId == quiz.id }
                } else emptyList()
                val isDownloaded = downloadedQuizIds.contains(quiz.id)
                val isPendingSync = pendingAttemptQuizIds.contains(quiz.id)

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = quiz.chapterSvt,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                                Text(
                                    text = quiz.title,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            if (isTeacher) {
                                IconButton(
                                    onClick = { quizToDeleteId = quiz.id },
                                    modifier = Modifier.testTag("delete_quiz_${quiz.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringResource(id = R.string.delete),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (studentAttempt != null) SvtSuccess.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = if (studentAttempt != null) {
                                            stringResource(
                                                id = R.string.quiz_completed_tag,
                                                studentAttempt.score,
                                                studentAttempt.maxScore
                                            )
                                        } else {
                                            stringResource(id = R.string.quiz_pending_tag)
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (studentAttempt != null) SvtSuccess else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        if (!isTeacher && (isDownloaded || isPendingSync)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (isDownloaded) {
                                    Surface(
                                        color = SvtSuccess.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.OfflinePin,
                                                contentDescription = null,
                                                tint = SvtSuccess,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = stringResource(id = R.string.offline_downloaded_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SvtSuccess
                                            )
                                        }
                                    }
                                }
                                if (isPendingSync) {
                                    Surface(
                                        color = SvtWarning.copy(alpha = 0.16f),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                Icons.Filled.CloudUpload,
                                                contentDescription = null,
                                                tint = SvtWarning,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = stringResource(id = R.string.offline_pending_sync_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = SvtWarning
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        if (quiz.description.isNotBlank()) {
                            Text(
                                text = quiz.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (isTeacher) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = quizSummaryBadgeText(quiz),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FilterChip(
                                    selected = quiz.isDownloadable,
                                    onClick = { onToggleQuizDownloadable(quiz) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (quiz.isDownloadable) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            stringResource(
                                                id = if (quiz.isDownloadable) R.string.teacher_downloadable_on
                                                else R.string.teacher_downloadable_off
                                            )
                                        )
                                    },
                                    modifier = Modifier.testTag("toggle_quiz_downloadable_${quiz.id}")
                                )
                            }
                            OutlinedButton(
                                onClick = { statsQuizId = quiz.id },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("quiz_stats_${quiz.id}")
                            ) {
                                Icon(Icons.Filled.BarChart, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("${stringResource(id = R.string.quiz_stats_title)} (${quizAttempts.size})")
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = quizSummaryBadgeText(quiz),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.weight(1f))

                                if (isDownloaded) {
                                    IconButton(
                                        onClick = {
                                            if (isGuestMode) onGuestBlocked() else onRemoveOfflineQuiz(quiz.id)
                                        },
                                        modifier = Modifier.testTag("remove_offline_quiz_${quiz.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = stringResource(id = R.string.offline_remove_download),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                } else if (quiz.isDownloadable) {
                                    OutlinedButton(
                                        onClick = {
                                            if (isGuestMode) onGuestBlocked() else onDownloadQuizOffline(quiz)
                                        },
                                        modifier = Modifier.testTag("download_quiz_${quiz.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DownloadForOffline,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(id = R.string.offline_download_button))
                                    }
                                }

                                if (studentAttempt == null) {
                                    val canPlay = isGuestMode || isOnline || isDownloaded
                                    Button(
                                        onClick = { activeQuizId = quiz.id },
                                        enabled = canPlay,
                                        modifier = Modifier.testTag("start_quiz_${quiz.id}")
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(id = R.string.quiz_start))
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { attemptQuizId = studentAttempt.quizId },
                                        modifier = Modifier.testTag("view_result_${quiz.id}")
                                    ) {
                                        Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(id = R.string.quiz_result_title))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeQuizToPlay?.let { quiz ->
        TimedQuizPlayerDialog(
            quiz = quiz,
            isGuestMode = isGuestMode,
            onGuestBlocked = onGuestBlocked,
            onDismiss = { activeQuizId = null },
            onComplete = { answers, perQuestionSecs, totalSecs, diagramAnswers ->
                activeQuizId = null
                if (isGuestMode) {
                    onGuestBlocked()
                } else {
                    onSubmitAttempt(quiz, answers, perQuestionSecs, totalSecs, diagramAnswers) { savedAttempt ->
                        attemptQuizId = savedAttempt.quizId
                        justSubmittedAttempt = savedAttempt
                    }
                }
            }
        )
    }

    attemptToView?.let { attempt ->
        val quiz = quizzes.firstOrNull { it.id == attempt.quizId }
        QuizResultDetailDialog(
            quiz = quiz,
            attempt = attempt,
            isPendingSync = pendingAttemptQuizIds.contains(attempt.quizId),
            onDismiss = {
                attemptQuizId = null
                justSubmittedAttempt = null
            }
        )
    }

    statsQuiz?.let { quiz ->
        val quizAttempts = attempts.filter { it.quizId == quiz.id }
        TeacherQuizStatsDialog(
            quiz = quiz,
            attempts = quizAttempts,
            roster = teacherRoster,
            enrollments = teacherEnrollments,
            onAnalyzeErrorsWithAi = onAnalyzeQuizErrorsWithAi?.let { callback ->
                { callback(quiz) }
            },
            onDismiss = { statsQuizId = null }
        )
    }

    quizToDelete?.let { quiz ->
        AlertDialog(
            onDismissRequest = { quizToDeleteId = null },
            title = { Text(stringResource(id = R.string.confirm_delete_title)) },
            text = { Text(stringResource(id = R.string.confirm_delete_quiz_msg, quiz.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteQuiz(quiz)
                        quizToDeleteId = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_delete_quiz_button")
                ) {
                    Text(stringResource(id = R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { quizToDeleteId = null }) {
                    Text(stringResource(id = R.string.cancel))
                }
            }
        )
    }

    if (showAiGeneratorDialog && teacherClasses.isNotEmpty()) {
        AiQuizGeneratorDialog(
            aiQuizState = aiQuizState,
            teacherClasses = teacherClasses,
            defaultClassId = selectedClassId,
            currentLanguage = currentLanguage,
            onGenerate = onGenerateWithAi,
            onPublishDraft = { targetClassIds, draftTitle, draftDesc, chapter, questions, isDownloadable ->
                onPublishQuiz(targetClassIds, draftTitle, draftDesc, chapter, questions, isDownloadable)
                showAiGeneratorDialog = false
            },
            onFallbackToManual = { chapterText ->
                showAiGeneratorDialog = false
                preFilledManualChapter = chapterText
                preFilledDraft = null
                preFilledTargetClassIds = emptySet()
                showCreateQuizDialog = true
            },
            onDismiss = { showAiGeneratorDialog = false }
        )
    }

    if (showExternalAiDialog && teacherClasses.isNotEmpty()) {
        ExternalAiQuizDialog(
            teacherClasses = teacherClasses,
            defaultClassId = selectedClassId,
            currentLanguage = currentLanguage,
            onPublishDraft = { targetClassIds, draftTitle, draftDesc, chapter, questions, isDownloadable ->
                onPublishQuiz(targetClassIds, draftTitle, draftDesc, chapter, questions, isDownloadable)
                showExternalAiDialog = false
            },
            onEditInManual = { draft, chapter, chosenClassIds ->
                showExternalAiDialog = false
                preFilledDraft = draft
                preFilledManualChapter = chapter
                preFilledTargetClassIds = chosenClassIds
                showCreateQuizDialog = true
            },
            onDismiss = { showExternalAiDialog = false }
        )
    }

    if (showCreateQuizDialog && teacherClasses.isNotEmpty()) {
        ManualCreateQuizDialog(
            teacherClasses = teacherClasses,
            defaultClassId = selectedClassId,
            initialChapter = preFilledManualChapter,
            initialDraft = preFilledDraft,
            initialTargetClassIds = preFilledTargetClassIds,
            onPublish = { targetClassIds, title, desc, chapter, questions, isDownloadable ->
                onPublishQuiz(targetClassIds, title, desc, chapter, questions, isDownloadable)
                showCreateQuizDialog = false
                preFilledManualChapter = ""
                preFilledDraft = null
                preFilledTargetClassIds = emptySet()
            },
            onDismiss = {
                showCreateQuizDialog = false
                preFilledManualChapter = ""
                preFilledDraft = null
                preFilledTargetClassIds = emptySet()
            }
        )
    }

    if (showCreateDiagramDialog && teacherClasses.isNotEmpty()) {
        CreateDiagramExerciseDialog(
            teacherClasses = teacherClasses,
            defaultClassId = selectedClassId,
            onPublish = { targetClassIds, title, desc, chapter, questions, isDownloadable ->
                onPublishQuiz(targetClassIds, title, desc, chapter, questions, isDownloadable)
                showCreateDiagramDialog = false
            },
            onDismiss = { showCreateDiagramDialog = false }
        )
    }
}

@Composable
private fun quizSummaryBadgeText(quiz: Quiz): String {
    val breakdown = remember(quiz.questions) {
        DiagramExerciseLogic.analyzeQuizTypes(quiz.questions)
    }
    return when {
        breakdown.diagramCount > 0 && breakdown.mcqCount == 0 ->
            stringResource(id = R.string.diagram_card_badge, breakdown.totalDiagramZones)
        breakdown.diagramCount > 0 ->
            stringResource(id = R.string.diagram_mixed_badge, breakdown.mcqCount, breakdown.diagramCount)
        else -> "${quiz.questions.size} ${stringResource(id = R.string.quiz_type_mcq)}"
    }
}

@Composable
private fun TimedQuizPlayerDialog(
    quiz: Quiz,
    isGuestMode: Boolean = false,
    onGuestBlocked: () -> Unit = {},
    onDismiss: () -> Unit,
    onComplete: (
        selectedAnswers: List<Int>,
        perQuestionSeconds: List<Long>,
        totalSeconds: Long,
        diagramAnswers: Map<Int, Map<String, String>>
    ) -> Unit
) {
    val questions = quiz.questions
    var currentIndex by rememberSaveable(quiz.id) { mutableIntStateOf(0) }
    var selectedArray by rememberSaveable(quiz.id) { mutableStateOf(IntArray(questions.size) { -1 }) }
    var perQuestionArray by rememberSaveable(quiz.id) { mutableStateOf(LongArray(questions.size) { 0L }) }
    val diagramAnswersSaver = remember {
        Saver<Map<Int, Map<String, String>>, String>(
            save = { map ->
                JSONObject().apply {
                    map.forEach { (qIdx, zoneMap) ->
                        val inner = JSONObject()
                        zoneMap.forEach { (zId, lbl) -> inner.put(zId, lbl) }
                        put(qIdx.toString(), inner)
                    }
                }.toString()
            },
            restore = { raw ->
                runCatching {
                    val root = JSONObject(raw)
                    buildMap<Int, Map<String, String>> {
                        val keys = root.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val idx = k.toIntOrNull() ?: continue
                            val inner = root.optJSONObject(k) ?: continue
                            val zoneMap = buildMap<String, String> {
                                val zKeys = inner.keys()
                                while (zKeys.hasNext()) {
                                    val zk = zKeys.next()
                                    val zv = inner.optString(zk, "")
                                    if (zk.isNotBlank() && zv.isNotBlank()) put(zk, zv)
                                }
                            }
                            if (zoneMap.isNotEmpty()) put(idx, zoneMap)
                        }
                    }
                }.getOrDefault(emptyMap())
            }
        )
    }
    var diagramAnswersMap by rememberSaveable(quiz.id, stateSaver = diagramAnswersSaver) {
        mutableStateOf(emptyMap())
    }
    var totalSeconds by rememberSaveable(quiz.id) { mutableLongStateOf(0L) }
    var questionElapsedMillis by remember(quiz.id, currentIndex) {
        mutableLongStateOf(perQuestionArray.getOrElse(currentIndex) { 0L } * 1000L)
    }

    LaunchedEffect(quiz.id, currentIndex) {
        var tickCount = 0
        while (true) {
            delay(100L)
            questionElapsedMillis += 100L
            tickCount += 1
            if (tickCount % 10 == 0) {
                totalSeconds += 1L
                if (currentIndex in perQuestionArray.indices) {
                    val copy = perQuestionArray.copyOf()
                    copy[currentIndex] = copy[currentIndex] + 1L
                    perQuestionArray = copy
                }
            }
        }
    }

    val currentQ = questions.getOrNull(currentIndex) ?: return
    val animatedQuestionProgress by animateFloatAsState(
        targetValue = (currentIndex + 1).toFloat() / questions.size.coerceAtLeast(1),
        animationSpec = tween(durationMillis = 360),
        label = "quiz_question_progress"
    )
    // Smooth continuous per-question pace bar (45s target pace per question)
    val paceTargetMs = 45_000f
    val rawPaceFraction = (questionElapsedMillis / paceTargetMs).coerceIn(0f, 1f)
    val animatedTimerProgress by animateFloatAsState(
        targetValue = rawPaceFraction,
        animationSpec = tween(durationMillis = 120, easing = LinearEasing),
        label = "quiz_timer_pace"
    )
    val timerBarColor by animateColorAsState(
        targetValue = when {
            rawPaceFraction < 0.6f -> SvtEmeraldPrimary
            rawPaceFraction < 0.85f -> SvtWarning
            else -> SvtCoralError
        },
        animationSpec = tween(durationMillis = 300),
        label = "quiz_timer_color"
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        com.example.ui.components.SecureDialogWindowEffect()
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 600.dp)
                .heightIn(max = 780.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(id = R.string.quiz_question_progress, currentIndex + 1, questions.size),
                            style = MaterialTheme.typography.titleMedium
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(id = R.string.cancel))
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Filled.Timer, contentDescription = null, modifier = Modifier.size(14.dp))
                                Text(
                                    text = stringResource(
                                        id = R.string.quiz_timer_question,
                                        formatDuration(perQuestionArray.getOrElse(currentIndex) { 0L })
                                    ),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.quiz_timer_total, formatDuration(totalSeconds)),
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { animatedQuestionProgress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    LinearProgressIndicator(
                        progress = { animatedTimerProgress },
                        color = timerBarColor,
                        trackColor = timerBarColor.copy(alpha = 0.18f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("quiz_timer_pace_bar")
                    )
                }

                AnimatedContent(
                    targetState = currentIndex,
                    transitionSpec = {
                        val forward = targetState >= initialState
                        (slideInHorizontally(animationSpec = tween(280)) { w -> if (forward) w / 2 else -w / 2 } +
                            fadeIn(animationSpec = tween(260))) togetherWith
                            (slideOutHorizontally(animationSpec = tween(220)) { w -> if (forward) -w / 2 else w / 2 } +
                                fadeOut(animationSpec = tween(200)))
                    },
                    modifier = Modifier.weight(1f, fill = false),
                    label = "quiz_question_transition"
                ) { animatedIdx ->
                    val displayQ = questions.getOrNull(animatedIdx) ?: currentQ
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (displayQ.isDiagramQuestion) {
                            InteractiveDiagramQuestionPlayer(
                                quizId = quiz.id,
                                questionIndex = animatedIdx,
                                question = displayQ,
                                placements = diagramAnswersMap[animatedIdx].orEmpty(),
                                isGuestMode = isGuestMode,
                                onGuestBlocked = onGuestBlocked,
                                onAssignPlacement = { zoneId, label ->
                                    val updated = DiagramExerciseLogic.assignLabelWithMove(
                                        zones = displayQ.diagramZones,
                                        currentPlacements = diagramAnswersMap[animatedIdx].orEmpty(),
                                        targetZoneId = zoneId,
                                        label = label
                                    )
                                    diagramAnswersMap = diagramAnswersMap + (animatedIdx to updated)
                                }
                            )
                        } else {
                            if (displayQ.imageUrl.isNotBlank()) {
                                QuizQuestionImageBanner(
                                    imageUrl = displayQ.imageUrl,
                                    contentDescription = stringResource(id = R.string.quiz_question_image_desc),
                                    modifier = Modifier.testTag("quiz_question_image_$animatedIdx")
                                )
                            }
                            Text(
                                text = displayQ.questionText,
                                style = MaterialTheme.typography.titleMedium
                            )
                            displayQ.options.forEachIndexed { optIdx, optionText ->
                                val isSelected = selectedArray.getOrElse(animatedIdx) { -1 } == optIdx
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.primaryContainer
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(MaterialTheme.shapes.medium)
                                        .border(
                                            width = if (isSelected) 1.5.dp else 0.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                            shape = MaterialTheme.shapes.medium
                                        )
                                        .clickable {
                                            if (isGuestMode) {
                                                onGuestBlocked()
                                            } else {
                                                val copy = selectedArray.copyOf()
                                                copy[animatedIdx] = optIdx
                                                selectedArray = copy
                                            }
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = {
                                                if (isGuestMode) {
                                                    onGuestBlocked()
                                                } else {
                                                    val copy = selectedArray.copyOf()
                                                    copy[animatedIdx] = optIdx
                                                    selectedArray = copy
                                                }
                                            }
                                        )
                                        Text(
                                            text = optionText,
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                val hasSelection = DiagramExerciseLogic.isQuestionCompleteForNavigation(
                    question = currentQ,
                    selectedOptionIndex = selectedArray.getOrElse(currentIndex) { -1 },
                    diagramPlacements = diagramAnswersMap[currentIndex].orEmpty()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (currentIndex > 0) {
                        TextButton(
                            onClick = { currentIndex -= 1 },
                            modifier = Modifier.testTag("quiz_previous_button")
                        ) {
                            Text(stringResource(id = R.string.quiz_previous))
                        }
                    } else {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(id = R.string.cancel))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    if (currentIndex < questions.lastIndex) {
                        Button(
                            onClick = { currentIndex += 1 },
                            enabled = isGuestMode || hasSelection
                        ) {
                            Text(stringResource(id = R.string.quiz_next))
                        }
                    } else {
                        Button(
                            onClick = {
                                if (isGuestMode) {
                                    onDismiss()
                                    onGuestBlocked()
                                } else {
                                    onComplete(
                                        selectedArray.toList(),
                                        perQuestionArray.toList(),
                                        totalSeconds,
                                        diagramAnswersMap
                                    )
                                }
                            },
                            enabled = isGuestMode || hasSelection
                        ) {
                            Text(stringResource(id = R.string.quiz_finish))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuizResultDetailDialog(
    quiz: Quiz?,
    attempt: QuizAttempt,
    isPendingSync: Boolean,
    onDismiss: () -> Unit
) {
    val (effectiveScore, effectiveMaxScore) = remember(quiz, attempt) {
        DiagramExerciseLogic.resolveEffectiveScore(
            questions = quiz?.questions,
            answers = attempt.answers,
            fallbackScore = attempt.score,
            fallbackMaxScore = attempt.maxScore
        )
    }
    val pct = if (effectiveMaxScore > 0.0) ((effectiveScore / effectiveMaxScore) * 100.0).toInt() else 0
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            com.example.ui.components.SecureDialogWindowEffect()
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(id = R.string.quiz_result_title))
                Text(
                    text = stringResource(id = R.string.quiz_result_score, effectiveScore, effectiveMaxScore, pct),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (pct >= 50) SvtSuccess else SvtCoralError
                )
                Text(
                    text = stringResource(id = R.string.quiz_result_time, formatDuration(attempt.totalDurationSeconds)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isPendingSync) {
                    Surface(
                        color = SvtWarning.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(
                            text = stringResource(id = R.string.offline_pending_sync_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = SvtWarning,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                attempt.answers.forEach { rec ->
                    val q = quiz?.questions?.getOrNull(rec.questionIndex)
                    val isAnswerCorrect = DiagramExerciseLogic.isAnswerRecordCorrect(q, rec)
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = if (isAnswerCorrect) SvtSuccess.copy(alpha = 0.1f)
                            else SvtCoralError.copy(alpha = 0.1f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Q${rec.questionIndex + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (isAnswerCorrect) SvtSuccess else SvtCoralError
                                )
                                Text(
                                    text = stringResource(id = R.string.quiz_time_spent, rec.timeSpentSeconds),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            if (q != null) {
                                if (q.isDiagramQuestion) {
                                    Text(q.questionText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    DiagramCorrectionPreview(
                                        question = q,
                                        placements = rec.zonePlacements
                                    )
                                } else {
                                    if (q.imageUrl.isNotBlank()) {
                                        QuizQuestionImageBanner(
                                            imageUrl = q.imageUrl,
                                            contentDescription = stringResource(id = R.string.quiz_question_image_desc),
                                            modifier = Modifier.padding(vertical = 4.dp)
                                        )
                                    }
                                    Text(q.questionText, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    val chosen = q.options.getOrNull(rec.selectedIndex) ?: "-"
                                    val correct = q.options.getOrNull(q.correctIndex) ?: "-"
                                    Text("→ $chosen", style = MaterialTheme.typography.bodySmall)
                                    if (!isAnswerCorrect) {
                                        Text("✓ $correct", style = MaterialTheme.typography.bodySmall, color = SvtSuccess)
                                    }
                                }
                                if (q.explanation.isNotBlank()) {
                                    Text(
                                        text = q.explanation,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(stringResource(id = R.string.close)) }
        }
    )
}

@Composable
private fun TeacherQuizStatsDialog(
    quiz: Quiz,
    attempts: List<QuizAttempt>,
    roster: List<RosterStudent>,
    enrollments: List<Enrollment>,
    onAnalyzeErrorsWithAi: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var selectedAttemptForReview by remember { mutableStateOf<QuizAttempt?>(null) }

    val avgPct = remember(attempts, quiz) {
        if (attempts.isEmpty()) 0 else {
            attempts.map { att ->
                val (s, m) = DiagramExerciseLogic.resolveEffectiveScore(quiz.questions, att.answers, att.score, att.maxScore)
                if (m > 0.0) (s / m) * 100.0 else 0.0
            }.average().toInt()
        }
    }
    val avgTime = if (attempts.isEmpty()) 0 else attempts.map { it.totalDurationSeconds }.average().toInt()
    val questionTotals = remember(attempts, quiz) {
        var ok = 0
        var ko = 0
        attempts.forEach { att ->
            val (s, f) = TeacherAnalyticsLogic.extractAttemptQuestionCounts(att, quiz)
            ok += s
            ko += f
        }
        ok to ko
    }
    val totalSucceeded = questionTotals.first
    val totalFailed = questionTotals.second

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${stringResource(id = R.string.quiz_stats_title)} — ${quiz.title}") },
        text = {
            com.example.ui.components.SecureDialogWindowEffect()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatMetricChip(
                        label = stringResource(id = R.string.quiz_stats_avg_score, avgPct),
                        color = SvtEmeraldPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    StatMetricChip(
                        label = stringResource(id = R.string.quiz_stats_avg_time, avgTime),
                        color = SvtOceanSecondary,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (attempts.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        QuestionSuccessRatioBar(
                            succeededCount = totalSucceeded,
                            failedCount = totalFailed
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            StatMetricChip(
                                label = stringResource(id = R.string.teacher_questions_succeeded_count, totalSucceeded),
                                color = SvtSuccess,
                                modifier = Modifier.weight(1f)
                            )
                            StatMetricChip(
                                label = stringResource(id = R.string.teacher_questions_failed_count, totalFailed),
                                color = SvtCoralError,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(id = R.string.quiz_stats_attempts, attempts.size),
                    style = MaterialTheme.typography.labelMedium
                )
                if (attempts.isNotEmpty() && onAnalyzeErrorsWithAi != null) {
                    FilledTonalButton(
                        onClick = onAnalyzeErrorsWithAi,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("quiz_stats_ai_errors_button_${quiz.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ContentCopy,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.teacher_quiz_ai_errors_btn))
                    }
                }
                if (attempts.isNotEmpty()) {
                    Text(
                        text = stringResource(id = R.string.quiz_stats_by_student),
                        style = MaterialTheme.typography.titleSmall
                    )
                    attempts.forEach { att ->
                        val (attScore, attMax) = DiagramExerciseLogic.resolveEffectiveScore(
                            quiz.questions,
                            att.answers,
                            att.score,
                            att.maxScore
                        )
                        val pct = if (attMax > 0.0) ((attScore / attMax) * 100.0).toInt() else 0
                        val (qOk, qKo) = TeacherAnalyticsLogic.extractAttemptQuestionCounts(att, quiz)
                        val officialName = TeacherAnalyticsLogic.resolveOfficialStudentName(
                            studentId = att.studentId,
                            classId = quiz.classId,
                            fallbackName = att.studentName,
                            roster = roster,
                            enrollments = enrollments
                        )
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            shape = MaterialTheme.shapes.small
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = officialName,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${attScore}/${attMax} ($pct%) • ${att.totalDurationSeconds}s",
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp))
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            text = stringResource(id = R.string.teacher_questions_succeeded_count, qOk),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SvtSuccess,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = stringResource(id = R.string.teacher_questions_failed_count, qKo),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = SvtCoralError,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    TextButton(
                                        onClick = { selectedAttemptForReview = att },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                        modifier = Modifier.testTag("quiz_stats_view_answers_${att.studentId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FactCheck,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = stringResource(id = R.string.teacher_student_answers_btn),
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(stringResource(id = R.string.close)) }
        }
    )

    selectedAttemptForReview?.let { att ->
        val officialName = TeacherAnalyticsLogic.resolveOfficialStudentName(
            studentId = att.studentId,
            classId = quiz.classId,
            fallbackName = att.studentName,
            roster = roster,
            enrollments = enrollments
        )
        StudentQuizAnswersReviewDialog(
            studentName = officialName,
            studentSubtitle = quiz.title,
            entries = listOf(StudentQuizReviewEntry(quiz = quiz, attempt = att)),
            initialQuizId = quiz.id,
            onDismiss = { selectedAttemptForReview = null }
        )
    }
}

@Composable
private fun StatMetricChip(label: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            modifier = Modifier.padding(10.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TargetClassesSelector(
    teacherClasses: List<SvtClass>,
    selectedClassIds: Set<String>,
    onToggleClass: (String) -> Unit,
    onSelectAll: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(id = R.string.quiz_target_classes_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            if (teacherClasses.size > 1) {
                TextButton(
                    onClick = onSelectAll,
                    modifier = Modifier.testTag("select_all_target_classes_button")
                ) {
                    Text(stringResource(id = R.string.quiz_select_all_classes))
                }
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            teacherClasses.forEach { svtClass ->
                val isSelected = selectedClassIds.contains(svtClass.id)
                FilterChip(
                    selected = isSelected,
                    onClick = { onToggleClass(svtClass.id) },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    } else null,
                    label = {
                        Text(
                            text = svtClass.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    modifier = Modifier.testTag("target_class_chip_${svtClass.id}")
                )
            }
        }
        if (selectedClassIds.isEmpty()) {
            Text(
                text = stringResource(id = R.string.quiz_min_one_class_error),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }
    }
}

@Composable
private fun AiQuizGeneratorDialog(
    aiQuizState: AiQuizState,
    teacherClasses: List<SvtClass>,
    defaultClassId: String?,
    currentLanguage: AppLanguage = AppLanguage.FR,
    onGenerate: (chapter: String, level: String, count: Int) -> Unit,
    onPublishDraft: (
        classIds: List<String>,
        title: String,
        desc: String,
        chapter: String,
        questions: List<QuizQuestion>,
        isDownloadable: Boolean
    ) -> Unit,
    onFallbackToManual: (chapter: String) -> Unit,
    onDismiss: () -> Unit
) {
    var chapter by remember { mutableStateOf("La division cellulaire (Mitose & Méiose)") }
    var level by remember { mutableStateOf("2ème Bac SVT") }
    var countText by remember { mutableStateOf("4") }
    var isDownloadable by remember { mutableStateOf(true) }
    var selectedClassIds by remember(defaultClassId, teacherClasses) {
        val initial = defaultClassId?.takeIf { id -> teacherClasses.any { it.id == id } }
            ?: teacherClasses.firstOrNull()?.id
        mutableStateOf(if (initial != null) setOf(initial) else emptySet())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(id = R.string.quiz_ai_title))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TargetClassesSelector(
                    teacherClasses = teacherClasses,
                    selectedClassIds = selectedClassIds,
                    onToggleClass = { clsId ->
                        selectedClassIds = if (selectedClassIds.contains(clsId)) {
                            selectedClassIds - clsId
                        } else {
                            selectedClassIds + clsId
                        }
                    },
                    onSelectAll = {
                        selectedClassIds = teacherClasses.map { it.id }.toSet()
                    }
                )

                Text(
                    text = stringResource(id = R.string.svt_ai_chapter_presets_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SvtKnowledgeCatalog.chapterPresets) { preset ->
                        val topic = preset.get(currentLanguage)
                        FilterChip(
                            selected = chapter == topic,
                            onClick = { chapter = topic },
                            label = { Text(topic, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
                OutlinedTextField(
                    value = chapter,
                    onValueChange = { chapter = it },
                    label = { Text(stringResource(id = R.string.quiz_ai_chapter)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = level,
                    onValueChange = { level = it },
                    label = { Text(stringResource(id = R.string.quiz_ai_level)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = countText,
                    onValueChange = { countText = it.filter { ch -> ch.isDigit() } },
                    label = { Text(stringResource(id = R.string.quiz_ai_count)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(id = R.string.teacher_mark_downloadable),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isDownloadable,
                        onCheckedChange = { isDownloadable = it }
                    )
                }

                when (aiQuizState) {
                    is AiQuizState.Loading -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(22.dp))
                            Text(stringResource(id = R.string.quiz_ai_generating))
                        }
                    }
                    is AiQuizState.Error -> {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = stringResource(id = R.string.quiz_ai_error, aiQuizState.message),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                            OutlinedButton(
                                onClick = { onFallbackToManual(chapter.trim()) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ai_fallback_manual_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(id = R.string.quiz_ai_fallback_manual))
                            }
                        }
                    }
                    is AiQuizState.Success -> {
                        val draft = aiQuizState.draft
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            )
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(draft.title, style = MaterialTheme.typography.titleSmall)
                                draft.questions.forEachIndexed { idx, q ->
                                    Text(
                                        text = "${idx + 1}. ${q.questionText}",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                    }
                    AiQuizState.Idle -> {}
                }
            }
        },
        confirmButton = {
            if (aiQuizState is AiQuizState.Success) {
                Button(
                    onClick = {
                        val draft = aiQuizState.draft
                        onPublishDraft(
                            selectedClassIds.toList(),
                            draft.title,
                            draft.description,
                            chapter,
                            draft.questions,
                            isDownloadable
                        )
                    },
                    enabled = selectedClassIds.isNotEmpty(),
                    modifier = Modifier.testTag("ai_publish_button")
                ) {
                    Text(stringResource(id = R.string.quiz_publish_classes_count, selectedClassIds.size))
                }
            } else {
                Button(
                    onClick = {
                        val count = (countText.toIntOrNull() ?: 4).coerceIn(1, 10)
                        onGenerate(chapter.trim(), level.trim(), count)
                    },
                    enabled = aiQuizState !is AiQuizState.Loading && chapter.isNotBlank()
                ) {
                    Text(stringResource(id = R.string.quiz_ai_generate))
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(id = R.string.cancel)) }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExternalAiQuizDialog(
    teacherClasses: List<SvtClass>,
    defaultClassId: String?,
    currentLanguage: AppLanguage,
    onPublishDraft: (
        classIds: List<String>,
        title: String,
        desc: String,
        chapter: String,
        questions: List<QuizQuestion>,
        isDownloadable: Boolean
    ) -> Unit,
    onEditInManual: (
        draft: GeneratedQuizDraft,
        chapter: String,
        selectedClassIds: Set<String>
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var chapter by remember { mutableStateOf("La division cellulaire (Mitose & Méiose)") }
    var level by remember { mutableStateOf("2ème Bac SVT") }
    var countText by remember { mutableStateOf("5") }
    var sourceNotes by remember { mutableStateOf("") }
    var pastedResponse by remember { mutableStateOf("") }
    var isDownloadable by remember { mutableStateOf(true) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var parseError by remember { mutableStateOf<String?>(null) }
    var parsedQuiz by remember { mutableStateOf<ExternalAiParsedQuiz?>(null) }
    var selectedClassIds by remember(defaultClassId, teacherClasses) {
        val initial = defaultClassId?.takeIf { id -> teacherClasses.any { it.id == id } }
            ?: teacherClasses.firstOrNull()?.id
        mutableStateOf(if (initial != null) setOf(initial) else emptySet())
    }

    fun buildCurrentPrompt(): String {
        val count = (countText.toIntOrNull() ?: 5).coerceIn(1, 20)
        return ExternalAiQuizHelper.buildExternalAiQuizPrompt(
            chapter = chapter,
            level = level,
            questionCount = count,
            sourceNotes = sourceNotes,
            language = currentLanguage
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Filled.Psychology, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(id = R.string.quiz_external_ai_title))
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.quiz_external_ai_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                TargetClassesSelector(
                    teacherClasses = teacherClasses,
                    selectedClassIds = selectedClassIds,
                    onToggleClass = { clsId ->
                        selectedClassIds = if (selectedClassIds.contains(clsId)) {
                            selectedClassIds - clsId
                        } else {
                            selectedClassIds + clsId
                        }
                    },
                    onSelectAll = {
                        selectedClassIds = teacherClasses.map { it.id }.toSet()
                    }
                )

                Text(
                    text = stringResource(id = R.string.svt_ai_chapter_presets_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SvtKnowledgeCatalog.chapterPresets) { preset ->
                        val topic = preset.get(currentLanguage)
                        FilterChip(
                            selected = chapter == topic,
                            onClick = { chapter = topic },
                            label = { Text(topic, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }

                OutlinedTextField(
                    value = chapter,
                    onValueChange = { chapter = it },
                    label = { Text(stringResource(id = R.string.quiz_ai_chapter)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = level,
                        onValueChange = { level = it },
                        label = { Text(stringResource(id = R.string.quiz_ai_level)) },
                        modifier = Modifier.weight(1.4f)
                    )
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it.filter { ch -> ch.isDigit() } },
                        label = { Text(stringResource(id = R.string.quiz_ai_count)) },
                        singleLine = true,
                        modifier = Modifier.weight(0.8f)
                    )
                }

                OutlinedTextField(
                    value = sourceNotes,
                    onValueChange = { sourceNotes = it },
                    label = { Text(stringResource(id = R.string.quiz_external_ai_notes_label)) },
                    placeholder = { Text(stringResource(id = R.string.quiz_external_ai_notes_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("external_ai_notes_input")
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            val prompt = buildCurrentPrompt()
                            QrCodeUtils.copyTextToClipboard(context, "SVT Prompt", prompt)
                            statusNotice = context.getString(R.string.quiz_external_ai_prompt_copied)
                        },
                        modifier = Modifier.testTag("external_ai_copy_prompt_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.quiz_external_ai_copy_prompt))
                    }

                    Button(
                        onClick = {
                            val prompt = buildCurrentPrompt()
                            QrCodeUtils.copyTextToClipboard(context, "SVT Prompt", prompt)
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, prompt)
                            }
                            val chooser = Intent.createChooser(
                                sendIntent,
                                context.getString(R.string.quiz_external_ai_send_app)
                            )
                            val launched = runCatching { context.startActivity(chooser) }.isSuccess
                            statusNotice = if (launched) {
                                context.getString(R.string.quiz_external_ai_prompt_copied)
                            } else {
                                context.getString(R.string.quiz_external_ai_no_app_error)
                            }
                        },
                        modifier = Modifier.testTag("external_ai_send_app_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.quiz_external_ai_send_app))
                    }

                    OutlinedButton(
                        onClick = {
                            val prompt = buildCurrentPrompt()
                            QrCodeUtils.copyTextToClipboard(context, "SVT Prompt", prompt)
                            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://chatgpt.com/"))
                            val launched = runCatching { context.startActivity(viewIntent) }.isSuccess
                            statusNotice = if (launched) {
                                context.getString(R.string.quiz_external_ai_prompt_copied)
                            } else {
                                context.getString(R.string.quiz_external_ai_no_app_error)
                            }
                        },
                        modifier = Modifier.testTag("external_ai_open_chatgpt_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.quiz_external_ai_open_chatgpt))
                    }

                    OutlinedButton(
                        onClick = {
                            val prompt = buildCurrentPrompt()
                            QrCodeUtils.copyTextToClipboard(context, "SVT Prompt", prompt)
                            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://gemini.google.com/"))
                            val launched = runCatching { context.startActivity(viewIntent) }.isSuccess
                            statusNotice = if (launched) {
                                context.getString(R.string.quiz_external_ai_prompt_copied)
                            } else {
                                context.getString(R.string.quiz_external_ai_no_app_error)
                            }
                        },
                        modifier = Modifier.testTag("external_ai_open_gemini_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(id = R.string.quiz_external_ai_open_gemini))
                    }
                }

                statusNotice?.let { notice ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = notice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = pastedResponse,
                    onValueChange = {
                        pastedResponse = it
                        parseError = null
                    },
                    label = { Text(stringResource(id = R.string.quiz_external_ai_paste_label)) },
                    placeholder = { Text(stringResource(id = R.string.quiz_external_ai_paste_hint)) },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("external_ai_paste_input")
                )

                OutlinedButton(
                    onClick = {
                        val res = ExternalAiQuizHelper.parseExternalAiQuizResponse(
                            rawText = pastedResponse,
                            fallbackChapter = chapter
                        )
                        res.onSuccess { parsed ->
                            parsedQuiz = parsed
                            parseError = null
                        }.onFailure {
                            parsedQuiz = null
                            parseError = context.getString(R.string.quiz_external_ai_parse_error)
                        }
                    },
                    enabled = pastedResponse.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("external_ai_parse_button")
                ) {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.quiz_external_ai_parse_btn))
                }

                parseError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                parsedQuiz?.let { parsed ->
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        )
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(
                                    id = R.string.quiz_external_ai_preview_ok,
                                    parsed.draft.questions.size
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = SvtSuccess,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = parsed.draft.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            parsed.draft.questions.forEachIndexed { idx, q ->
                                val correctText = q.options.getOrElse(q.correctIndex) { "" }
                                Text(
                                    text = "${idx + 1}. ${q.questionText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "✓ $correctText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onEditInManual(parsed.draft, parsed.chapterSvt, selectedClassIds)
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("external_ai_edit_manual_button")
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(id = R.string.quiz_external_ai_edit_manual))
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(id = R.string.teacher_mark_downloadable),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isDownloadable,
                        onCheckedChange = { isDownloadable = it },
                        modifier = Modifier.testTag("external_ai_downloadable_switch")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val parsed = parsedQuiz ?: return@Button
                    onPublishDraft(
                        selectedClassIds.toList(),
                        parsed.draft.title,
                        parsed.draft.description,
                        parsed.chapterSvt,
                        parsed.draft.questions,
                        isDownloadable
                    )
                },
                enabled = parsedQuiz != null && selectedClassIds.isNotEmpty(),
                modifier = Modifier.testTag("external_ai_publish_button")
            ) {
                Text(stringResource(id = R.string.quiz_publish_classes_count, selectedClassIds.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(id = R.string.cancel)) }
        }
    )
}

@Composable
private fun ManualCreateQuizDialog(
    teacherClasses: List<SvtClass>,
    defaultClassId: String?,
    initialChapter: String = "",
    initialDraft: GeneratedQuizDraft? = null,
    initialTargetClassIds: Set<String> = emptySet(),
    onPublish: (
        classIds: List<String>,
        title: String,
        desc: String,
        chapter: String,
        questions: List<QuizQuestion>,
        isDownloadable: Boolean
    ) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var title by remember(initialDraft) { mutableStateOf(initialDraft?.title.orEmpty()) }
    var chapter by remember(initialChapter) { mutableStateOf(initialChapter) }
    var desc by remember(initialDraft) { mutableStateOf(initialDraft?.description.orEmpty()) }
    var isDownloadable by remember { mutableStateOf(true) }
    var qText by remember { mutableStateOf("") }
    var qImageUrl by remember { mutableStateOf("") }
    var qType by remember { mutableStateOf(QuizQuestion.QUESTION_TYPE_MCQ) }
    var diagramZoneCounter by remember { mutableIntStateOf(1) }
    val draftDiagramZones = remember { mutableStateListOf<DiagramTargetZone>() }
    var selectedDiagramZoneId by remember { mutableStateOf<String?>(null) }
    var isProcessingImage by remember { mutableStateOf(false) }
    var imagePickError by remember { mutableStateOf<String?>(null) }
    var opt1 by remember { mutableStateOf("") }
    var opt2 by remember { mutableStateOf("") }
    var opt3 by remember { mutableStateOf("") }
    var correctIdx by remember { mutableIntStateOf(0) }
    var explanation by remember { mutableStateOf("") }
    val questionsList = remember(initialDraft) {
        mutableStateListOf<QuizQuestion>().apply {
            initialDraft?.questions?.let { addAll(it) }
        }
    }
    var selectedClassIds by remember(defaultClassId, teacherClasses, initialTargetClassIds) {
        val seed = initialTargetClassIds.filter { id -> teacherClasses.any { it.id == id } }.toSet()
        val fallback = defaultClassId?.takeIf { id -> teacherClasses.any { it.id == id } }
            ?: teacherClasses.firstOrNull()?.id
        mutableStateOf(
            when {
                seed.isNotEmpty() -> seed
                fallback != null -> setOf(fallback)
                else -> emptySet()
            }
        )
    }

    val questionImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingImage = true
            imagePickError = null
            coroutineScope.launch {
                val res = if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                    AvatarStorageHelper.encodeDiagramChartImage(context, uri)
                } else {
                    AvatarStorageHelper.encodeQuizQuestionImage(context, uri)
                }
                isProcessingImage = false
                res.onSuccess { encoded ->
                    qImageUrl = encoded
                }.onFailure { err ->
                    imagePickError = err.message ?: context.getString(R.string.quiz_question_image_error)
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(id = R.string.quiz_create)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TargetClassesSelector(
                    teacherClasses = teacherClasses,
                    selectedClassIds = selectedClassIds,
                    onToggleClass = { clsId ->
                        selectedClassIds = if (selectedClassIds.contains(clsId)) {
                            selectedClassIds - clsId
                        } else {
                            selectedClassIds + clsId
                        }
                    },
                    onSelectAll = {
                        selectedClassIds = teacherClasses.map { it.id }.toSet()
                    }
                )

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(id = R.string.quiz_title_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = chapter,
                    onValueChange = { chapter = it },
                    label = { Text(stringResource(id = R.string.quiz_chapter_label)) },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text(stringResource(id = R.string.quiz_desc_label)) },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(id = R.string.teacher_mark_downloadable),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(
                        checked = isDownloadable,
                        onCheckedChange = { isDownloadable = it }
                    )
                }

                if (questionsList.isNotEmpty()) {
                    questionsList.forEachIndexed { idx, existingQ ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${idx + 1}. ${existingQ.questionText}",
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (existingQ.isDiagramQuestion) {
                                        Text(
                                            text = stringResource(id = R.string.diagram_card_badge, existingQ.diagramZones.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    } else if (existingQ.imageUrl.isNotBlank()) {
                                        Text(
                                            text = stringResource(id = R.string.quiz_question_has_image_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { questionsList.removeAt(idx) },
                                    modifier = Modifier.testTag("manual_remove_question_$idx")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DeleteOutline,
                                        contentDescription = stringResource(id = R.string.cancel),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("${stringResource(id = R.string.quiz_add_question)} (${questionsList.size})", style = MaterialTheme.typography.titleSmall)

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = qType == QuizQuestion.QUESTION_TYPE_MCQ,
                        onClick = { qType = QuizQuestion.QUESTION_TYPE_MCQ },
                        label = { Text(stringResource(id = R.string.quiz_type_mcq)) },
                        modifier = Modifier.testTag("manual_type_mcq_chip")
                    )
                    FilterChip(
                        selected = qType == QuizQuestion.QUESTION_TYPE_DIAGRAM,
                        onClick = { qType = QuizQuestion.QUESTION_TYPE_DIAGRAM },
                        label = { Text(stringResource(id = R.string.quiz_type_diagram)) },
                        modifier = Modifier.testTag("manual_type_diagram_chip")
                    )
                }

                OutlinedTextField(
                    value = qText,
                    onValueChange = { qText = it },
                    label = { Text(stringResource(id = R.string.quiz_question_text)) },
                    modifier = Modifier.fillMaxWidth()
                )

                // Question image / diagram chart attachment
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = stringResource(
                                id = if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) R.string.diagram_pick_chart
                                else R.string.quiz_question_image_optional
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (qImageUrl.isNotBlank() && qType == QuizQuestion.QUESTION_TYPE_MCQ) {
                            QuizQuestionImageBanner(
                                imageUrl = qImageUrl,
                                contentDescription = stringResource(id = R.string.quiz_question_image_desc)
                            )
                        }
                        if (isProcessingImage) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(id = R.string.quiz_question_image_loading),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        if (!imagePickError.isNullOrBlank()) {
                            Text(
                                text = imagePickError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    questionImagePicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !isProcessingImage,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("manual_question_pick_image_btn")
                            ) {
                                Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(
                                        id = if (qImageUrl.isBlank()) R.string.quiz_question_add_image
                                        else R.string.quiz_question_change_image
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (qImageUrl.isNotBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        qImageUrl = ""
                                        imagePickError = null
                                        draftDiagramZones.clear()
                                        selectedDiagramZoneId = null
                                    },
                                    modifier = Modifier.testTag("manual_question_remove_image_btn")
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(id = R.string.quiz_question_remove_image))
                                }
                            }
                        }
                    }
                }

                if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                    if (qImageUrl.isNotBlank()) {
                        DiagramZoneEditorCanvas(
                            imageUrl = qImageUrl,
                            zones = draftDiagramZones,
                            selectedZoneId = selectedDiagramZoneId,
                            onSelectZone = { selectedDiagramZoneId = it },
                            onAddZoneAt = { nx, ny ->
                                if (draftDiagramZones.size < DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM) {
                                    val newId = "z$diagramZoneCounter"
                                    diagramZoneCounter++
                                    draftDiagramZones.add(
                                        DiagramTargetZone(
                                            id = newId,
                                            label = "",
                                            x = nx,
                                            y = ny
                                        )
                                    )
                                    selectedDiagramZoneId = newId
                                }
                            },
                            onMoveZone = { id, nx, ny ->
                                val zIdx = draftDiagramZones.indexOfFirst { it.id == id }
                                if (zIdx >= 0) {
                                    draftDiagramZones[zIdx] = draftDiagramZones[zIdx].copy(x = nx, y = ny)
                                }
                            },
                            onUpdateZoneLabel = { id, lbl ->
                                val zIdx = draftDiagramZones.indexOfFirst { it.id == id }
                                if (zIdx >= 0) {
                                    draftDiagramZones[zIdx] = draftDiagramZones[zIdx].copy(label = lbl)
                                }
                            },
                            onDeleteZone = { id ->
                                draftDiagramZones.removeAll { it.id == id }
                                if (selectedDiagramZoneId == id) selectedDiagramZoneId = null
                            }
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = opt1,
                        onValueChange = { opt1 = it },
                        label = { Text(stringResource(id = R.string.quiz_option_label, 1)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = opt2,
                        onValueChange = { opt2 = it },
                        label = { Text(stringResource(id = R.string.quiz_option_label, 2)) },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = opt3,
                        onValueChange = { opt3 = it },
                        label = { Text(stringResource(id = R.string.quiz_option_label, 3)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(id = R.string.quiz_correct_option), style = MaterialTheme.typography.labelMedium)
                        (0..2).forEach { idx ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = correctIdx == idx, onClick = { correctIdx = idx })
                                Text("${idx + 1}")
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = explanation,
                    onValueChange = { explanation = it },
                    label = { Text(stringResource(id = R.string.quiz_explanation_label)) },
                    modifier = Modifier.fillMaxWidth()
                )

                val defaultDiagramPrompt = stringResource(id = R.string.diagram_default_prompt)
                val cleanDraftZones = DiagramExerciseLogic.sanitizeZones(draftDiagramZones)
                val pendingOpts = listOf(opt1.trim(), opt2.trim(), opt3.trim()).filter { it.isNotEmpty() }
                val canAddCurrent = if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                    qImageUrl.isNotBlank() && cleanDraftZones.isNotEmpty()
                } else {
                    qText.isNotBlank() && pendingOpts.size >= 2
                }

                OutlinedButton(
                    onClick = {
                        if (canAddCurrent) {
                            val newQ = if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                                QuizQuestion(
                                    questionText = qText.trim().ifBlank { defaultDiagramPrompt },
                                    options = cleanDraftZones.map { it.label },
                                    correctIndex = 0,
                                    explanation = explanation.trim(),
                                    imageUrl = qImageUrl,
                                    questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                                    diagramZones = cleanDraftZones
                                )
                            } else {
                                QuizQuestion(
                                    questionText = qText.trim(),
                                    options = pendingOpts,
                                    correctIndex = correctIdx.coerceIn(0, pendingOpts.lastIndex),
                                    explanation = explanation.trim(),
                                    imageUrl = qImageUrl
                                )
                            }
                            questionsList.add(newQ)
                            qText = ""
                            qImageUrl = ""
                            imagePickError = null
                            draftDiagramZones.clear()
                            selectedDiagramZoneId = null
                            diagramZoneCounter = 1
                            opt1 = ""
                            opt2 = ""
                            opt3 = ""
                            explanation = ""
                        }
                    },
                    enabled = canAddCurrent,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.quiz_add_question))
                }
            }
        },
        confirmButton = {
            val defaultDiagramPrompt = stringResource(id = R.string.diagram_default_prompt)
            val cleanDraftZones = DiagramExerciseLogic.sanitizeZones(draftDiagramZones)
            val pendingOpts = listOf(opt1.trim(), opt2.trim(), opt3.trim()).filter { it.isNotEmpty() }
            val hasPendingQuestion = if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                qImageUrl.isNotBlank() && cleanDraftZones.isNotEmpty()
            } else {
                qText.isNotBlank() && pendingOpts.size >= 2
            }
            val hasAtLeastOneQuestion = questionsList.isNotEmpty() || hasPendingQuestion
            Button(
                onClick = {
                    val finalQuestions = questionsList.toMutableList()
                    if (hasPendingQuestion) {
                        finalQuestions.add(
                            if (qType == QuizQuestion.QUESTION_TYPE_DIAGRAM) {
                                QuizQuestion(
                                    questionText = qText.trim().ifBlank { defaultDiagramPrompt },
                                    options = cleanDraftZones.map { it.label },
                                    correctIndex = 0,
                                    explanation = explanation.trim(),
                                    imageUrl = qImageUrl,
                                    questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                                    diagramZones = cleanDraftZones
                                )
                            } else {
                                QuizQuestion(
                                    questionText = qText.trim(),
                                    options = pendingOpts,
                                    correctIndex = correctIdx.coerceIn(0, pendingOpts.lastIndex),
                                    explanation = explanation.trim(),
                                    imageUrl = qImageUrl
                                )
                            }
                        )
                    }
                    if (title.trim().length >= 2 && finalQuestions.isNotEmpty() && selectedClassIds.isNotEmpty()) {
                        onPublish(
                            selectedClassIds.toList(),
                            title.trim().take(200),
                            desc.trim().take(1000),
                            chapter.trim().ifBlank { "SVT" }.take(150),
                            finalQuestions.take(20),
                            isDownloadable
                        )
                    }
                },
                enabled = !isProcessingImage && title.trim().length >= 2 && hasAtLeastOneQuestion && selectedClassIds.isNotEmpty(),
                modifier = Modifier.testTag("manual_publish_button")
            ) {
                Text(stringResource(id = R.string.quiz_publish_classes_count, selectedClassIds.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(id = R.string.cancel)) }
        }
    )
}

private fun formatDuration(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return "%02d:%02d".format(m, s)
}
