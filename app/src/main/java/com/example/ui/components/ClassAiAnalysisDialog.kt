package com.example.ui.components

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.example.R
import com.example.core.AiAnalysisPdfExporter
import com.example.core.AiPdfDownloadResult
import com.example.core.AppLanguage
import com.example.core.LocalPedagogicalPdfExporter
import com.example.core.TeacherAnalyticsLogic
import com.example.data.model.CourseResource
import com.example.data.model.Enrollment
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import com.example.data.model.VideoTracking
import com.example.ui.theme.SvtEmeraldPrimary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Generates a unified Class(es) + QCM Frequent Errors PDF report directly in-app
 * from already-loaded state (0 external AI calls, 0 network/database quota consumed).
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ClassAiAnalysisDialog(
    initialClassId: String?,
    classes: List<SvtClass>,
    enrollments: List<Enrollment>,
    roster: List<RosterStudent>,
    quizzes: List<Quiz>,
    attempts: List<QuizAttempt>,
    resources: List<CourseResource>,
    videoTrackings: List<VideoTracking>,
    currentLanguage: AppLanguage,
    teacherName: String = "",
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedClassId by rememberSaveable(initialClassId) { mutableStateOf(initialClassId) }
    var isGenerating by remember { mutableStateOf(false) }
    var pdfResult by remember { mutableStateOf<AiPdfDownloadResult?>(null) }

    val targetClasses = remember(classes, selectedClassId) {
        if (selectedClassId.isNullOrBlank()) {
            classes
        } else {
            classes.filter { it.id == selectedClassId }.ifEmpty { classes }
        }
    }

    val analysisInputs = remember(
        targetClasses, enrollments, roster, quizzes, attempts, resources, videoTrackings
    ) {
        targetClasses.map { cls ->
            TeacherAnalyticsLogic.buildClassAiAnalysisInput(
                svtClass = cls,
                enrollments = enrollments,
                roster = roster,
                quizzes = quizzes,
                attempts = attempts,
                resources = resources,
                videoTrackings = videoTrackings
            )
        }
    }

    // Build detailed error breakdown for every quiz in every selected class (100% in-memory, 0 quota)
    val quizErrorsByClass = remember(targetClasses, quizzes, attempts, roster, enrollments) {
        targetClasses.associate { cls ->
            val clsQuizzes = quizzes.filter { it.classId == cls.id }
            val errorInputs = clsQuizzes.map { quiz ->
                TeacherAnalyticsLogic.buildQuizFrequentErrorsInput(
                    quiz = quiz,
                    svtClass = cls,
                    attempts = attempts,
                    roster = roster,
                    enrollments = enrollments
                )
            }.sortedByDescending { it.attemptsCount }
            cls.id to errorInputs
        }
    }

    val scopeDisplayName = remember(selectedClassId, targetClasses, classes) {
        if (selectedClassId.isNullOrBlank() && classes.size > 1) {
            context.getString(R.string.teacher_ai_prompt_all_classes, classes.size)
        } else {
            targetClasses.firstOrNull()?.name.orEmpty().ifBlank { "SVT" }
        }
    }

    // Compute preview summary strictly using the 3-category rule (non-participants in Non maîtrisé)
    val allStudentMetrics = remember(analysisInputs) {
        analysisInputs.flatMap { it.studentMetrics }
    }
    val totalStudents = allStudentMetrics.size.takeIf { it > 0 } ?: analysisInputs.sumOf { it.totalStudentsCount }
    val masteredCount = allStudentMetrics.count { it.quizzesTakenCount > 0 && it.overallPercentage >= 70 }
    val inProgressCount = allStudentMetrics.count { it.quizzesTakenCount > 0 && it.overallPercentage in 50..69 }
    val notMasteredCount = allStudentMetrics.count { it.quizzesTakenCount == 0 || it.overallPercentage < 50 }
    val inactiveCount = allStudentMetrics.count { it.quizzesTakenCount == 0 }
    val avgPct = if (analysisInputs.isNotEmpty()) analysisInputs.map { it.classAveragePct }.average().roundToInt() else 0
    val totalOk = analysisInputs.sumOf { it.totalSucceededQuestions }
    val totalKo = analysisInputs.sumOf { it.totalFailedQuestions }
    val errorRatePct = if (totalOk + totalKo > 0) ((totalKo * 100.0) / (totalOk + totalKo)).roundToInt() else 0
    val analyzedQuizzesCount = remember(quizErrorsByClass) {
        quizErrorsByClass.values.flatten().count { it.attemptsCount > 0 }
    }
    val totalQuizzesCount = remember(quizErrorsByClass) {
        quizErrorsByClass.values.flatten().size
    }
    val topErrorPreview = remember(quizErrorsByClass) {
        quizErrorsByClass.values.flatten()
            .flatMap { q ->
                q.questionErrorMetrics.filter { it.errorRatePct > 0 }.map { q.quizTitle to it }
            }
            .sortedByDescending { it.second.errorRatePct }
            .take(3)
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { targetUri ->
        if (targetUri == null) return@rememberLauncherForActivityResult
        isGenerating = true
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                LocalPedagogicalPdfExporter.exportClassWithErrorsReport(
                    context = context,
                    teacherName = teacherName,
                    scopeLabel = scopeDisplayName,
                    classInputs = analysisInputs,
                    quizErrorsByClass = quizErrorsByClass,
                    targetUri = targetUri
                )
            }
            isGenerating = false
            res.onSuccess { ready ->
                pdfResult = ready
                Toast.makeText(context, context.getString(R.string.teacher_ai_pdf_saved_generic), Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    context.getString(R.string.teacher_ai_pdf_error, err.localizedMessage ?: "PDF"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isGenerating) onDismiss() },
        modifier = Modifier.testTag("class_ai_analysis_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Analytics,
                    contentDescription = null,
                    tint = SvtEmeraldPrimary
                )
                Text(
                    text = stringResource(id = R.string.teacher_ai_analysis_dialog_title, scopeDisplayName),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            SecureDialogWindowEffect()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.teacher_ai_prompt_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (classes.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(
                                selected = selectedClassId == null,
                                onClick = {
                                    selectedClassId = null
                                    pdfResult = null
                                },
                                label = {
                                    Text(stringResource(id = R.string.teacher_ai_prompt_all_classes, classes.size))
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("class_prompt_all_classes_chip")
                            )
                        }
                        items(classes, key = { it.id }) { cls ->
                            FilterChip(
                                selected = selectedClassId == cls.id,
                                onClick = {
                                    selectedClassId = cls.id
                                    pdfResult = null
                                },
                                label = {
                                    Text(cls.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("class_prompt_chip_${cls.id}")
                            )
                        }
                    }
                }

                // Live compact metrics card
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.36f)
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ReportMiniPill(stringResource(id = R.string.direct_report_pill_students, totalStudents))
                            ReportMiniPill(stringResource(id = R.string.direct_report_pill_avg, "$avgPct%"))
                            ReportMiniPill(stringResource(id = R.string.direct_report_pill_err, "$errorRatePct%"))
                            ReportMiniPill(
                                stringResource(
                                    id = R.string.direct_report_pill_quizzes_errors,
                                    analyzedQuizzesCount,
                                    totalQuizzesCount
                                )
                            )
                        }

                        if (allStudentMetrics.isNotEmpty()) {
                            // 3-category stacked mastery bar
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(5.dp))
                            ) {
                                val safeSum = (masteredCount + inProgressCount + notMasteredCount).coerceAtLeast(1)
                                if (masteredCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight(masteredCount.toFloat() / safeSum)
                                            .height(10.dp)
                                            .background(Color(21, 128, 61))
                                    )
                                }
                                if (inProgressCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight(inProgressCount.toFloat() / safeSum)
                                            .height(10.dp)
                                            .background(Color(180, 108, 12))
                                    )
                                }
                                if (notMasteredCount > 0) {
                                    Box(
                                        modifier = Modifier
                                            .weight(notMasteredCount.toFloat() / safeSum)
                                            .height(10.dp)
                                            .background(Color(185, 28, 28))
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CategoryBadgeBox(
                                    modifier = Modifier.weight(1f),
                                    count = masteredCount,
                                    label = stringResource(id = R.string.qcm_exam_cat1_short),
                                    color = Color(21, 128, 61)
                                )
                                CategoryBadgeBox(
                                    modifier = Modifier.weight(1f),
                                    count = inProgressCount,
                                    label = stringResource(id = R.string.qcm_exam_cat2_short),
                                    color = Color(180, 108, 12)
                                )
                                CategoryBadgeBox(
                                    modifier = Modifier.weight(1f),
                                    count = notMasteredCount,
                                    label = stringResource(id = R.string.qcm_exam_cat3_short),
                                    color = Color(185, 28, 28)
                                )
                            }
                            if (inactiveCount > 0) {
                                Text(
                                    text = stringResource(id = R.string.direct_report_inactive_note, inactiveCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // Preview of top missed questions integrated into the PDF
                if (topErrorPreview.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = stringResource(id = R.string.direct_report_errors_included_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(185, 28, 28)
                            )
                            topErrorPreview.forEach { (quizTitle, qErr) ->
                                Text(
                                    text = "• $quizTitle (Q${qErr.questionNumber}, ${qErr.errorRatePct}%) — ${qErr.questionText}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                pdfResult?.let { ready ->
                    Surface(
                        color = Color(0xFF15803D).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF15803D).copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Color(0xFF15803D))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(id = R.string.qcm_exam_pdf_ready_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF15803D)
                                )
                                Text(
                                    text = ready.fileName,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    AiAnalysisPdfExporter.openOrSharePdf(
                                        context = context,
                                        result = ready,
                                        title = context.getString(R.string.teacher_ai_analysis_dialog_title, scopeDisplayName)
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("class_analysis_open_pdf_btn")
                            ) {
                                Icon(Icons.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(id = R.string.qcm_exam_open_share_btn))
                            }
                        }
                    }
                }

                Button(
                    onClick = {
                        val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
                            prefix = "Analyse_Classe_Erreurs",
                            subjectName = scopeDisplayName
                        )
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            isGenerating = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    LocalPedagogicalPdfExporter.exportClassWithErrorsReport(
                                        context = context,
                                        teacherName = teacherName,
                                        scopeLabel = scopeDisplayName,
                                        classInputs = analysisInputs,
                                        quizErrorsByClass = quizErrorsByClass
                                    )
                                }
                                isGenerating = false
                                res.onSuccess { ready ->
                                    pdfResult = ready
                                    val msg = if (ready.savedToDownloads) {
                                        context.getString(R.string.teacher_ai_pdf_saved, ready.fileName)
                                    } else {
                                        context.getString(R.string.teacher_ai_pdf_saved_generic)
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                    AiAnalysisPdfExporter.openOrSharePdf(
                                        context,
                                        ready,
                                        context.getString(R.string.teacher_ai_analysis_dialog_title, scopeDisplayName)
                                    )
                                }.onFailure { err ->
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.teacher_ai_pdf_error, err.localizedMessage ?: "PDF"),
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        } else {
                            createPdfLauncher.launch(fileName)
                        }
                    },
                    enabled = analysisInputs.isNotEmpty() && !isGenerating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("class_ai_analysis_download_pdf_button")
                ) {
                    if (isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(id = R.string.qcm_exam_generating_pdf))
                    } else {
                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(id = R.string.teacher_ai_download_pdf))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isGenerating,
                modifier = Modifier.testTag("class_ai_analysis_close_button")
            ) {
                Text(stringResource(id = R.string.close))
            }
        }
    )
}

@Composable
internal fun ReportMiniPill(text: String) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
internal fun CategoryBadgeBox(
    count: Int,
    label: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = color
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
