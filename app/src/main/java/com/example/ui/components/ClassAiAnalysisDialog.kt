package com.example.ui.components

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.AiAnalysisPdfExporter
import com.example.core.AiPdfKpiItem
import com.example.core.AiPdfTable
import com.example.core.AppLanguage
import com.example.core.ExternalAiAnalysisHelper
import com.example.core.TeacherAnalyticsLogic
import com.example.data.model.CourseResource
import com.example.data.model.Enrollment
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import com.example.data.model.VideoTracking
import com.example.ui.theme.SvtEmeraldPrimary
import kotlin.math.roundToInt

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
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current

    var selectedClassId by rememberSaveable(initialClassId) { mutableStateOf(initialClassId) }
    var pastedAiResponse by rememberSaveable { mutableStateOf("") }
    var copiedNotice by remember { mutableStateOf(false) }

    val targetClasses = remember(classes, selectedClassId) {
        if (selectedClassId.isNullOrBlank()) {
            classes
        } else {
            classes.filter { it.id == selectedClassId }.ifEmpty { classes }
        }
    }

    val analysisInputs = remember(
        targetClasses,
        enrollments,
        roster,
        quizzes,
        attempts,
        resources,
        videoTrackings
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

    val promptText = remember(analysisInputs, currentLanguage) {
        if (analysisInputs.isEmpty()) {
            ""
        } else {
            ExternalAiAnalysisHelper.buildAllClassesAnalysisPrompt(analysisInputs, currentLanguage)
        }
    }

    val scopeDisplayName = remember(selectedClassId, targetClasses, classes) {
        if (selectedClassId.isNullOrBlank() && classes.size > 1) {
            context.getString(R.string.teacher_ai_prompt_all_classes, classes.size)
        } else {
            targetClasses.firstOrNull()?.name.orEmpty().ifBlank { "SVT" }
        }
    }

    val metricsLines = remember(analysisInputs) {
        if (analysisInputs.isEmpty()) {
            emptyList()
        } else {
            val totalStudents = analysisInputs.sumOf { it.totalStudentsCount }
            val activeStudents = analysisInputs.sumOf { it.activeQcmStudentsCount }
            val avgPct = analysisInputs.map { it.classAveragePct }.average().roundToInt()
            val totalOk = analysisInputs.sumOf { it.totalSucceededQuestions }
            val totalKo = analysisInputs.sumOf { it.totalFailedQuestions }
            val totalAns = totalOk + totalKo
            val qRate = if (totalAns > 0) ((totalOk.toDouble() / totalAns) * 100.0).roundToInt() else 0
            buildList {
                add("Classes analysées : ${analysisInputs.joinToString(", ") { it.className }}")
                add("Élèves suivis : $totalStudents élèves, dont $activeStudents actifs sur les QCM")
                add("Moyenne QCM : $avgPct % — Réussite aux questions : $qRate % ($totalOk bonnes réponses, $totalKo réponses erronées)")
                analysisInputs.forEach { inp ->
                    add("${inp.className} : moyenne ${inp.classAveragePct} %, ${inp.totalSucceededQuestions} bonnes réponses, ${inp.totalFailedQuestions} réponses erronées (${inp.questionSuccessRatePct} % de réussite)")
                }
            }
        }
    }

    val pdfKpis = remember(analysisInputs) {
        if (analysisInputs.isEmpty()) {
            emptyList()
        } else {
            val totalStudents = analysisInputs.sumOf { it.totalStudentsCount }
            val activeStudents = analysisInputs.sumOf { it.activeQcmStudentsCount }
            val avgPct = analysisInputs.map { it.classAveragePct }.average().roundToInt()
            val totalOk = analysisInputs.sumOf { it.totalSucceededQuestions }
            val totalKo = analysisInputs.sumOf { it.totalFailedQuestions }
            val totalAns = totalOk + totalKo
            val qRate = if (totalAns > 0) ((totalOk.toDouble() / totalAns) * 100.0).roundToInt() else 0
            listOf(
                AiPdfKpiItem(
                    label = context.getString(R.string.pdf_kpi_avg_qcm),
                    value = "$avgPct%",
                    subtitle = "${analysisInputs.size} classe(s)",
                    colorRgb = if (avgPct >= 50) Triple(21, 128, 61) else Triple(185, 28, 28)
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.pdf_kpi_students),
                    value = "$activeStudents/$totalStudents",
                    subtitle = context.getString(R.string.pdf_kpi_active_sub),
                    colorRgb = Triple(29, 78, 216)
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.pdf_kpi_success_rate),
                    value = "$qRate%",
                    subtitle = "$totalOk justes / $totalKo fausses",
                    colorRgb = Triple(15, 118, 110)
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.pdf_kpi_struggling),
                    value = "${analysisInputs.sumOf { it.strugglingStudentsCount }}",
                    subtitle = "${analysisInputs.sumOf { it.inactiveStudentsCount }} sans copie",
                    colorRgb = Triple(180, 108, 12)
                )
            )
        }
    }

    val pdfTables = remember(analysisInputs) {
        buildList {
            if (analysisInputs.isNotEmpty()) {
                add(
                    AiPdfTable(
                        title = context.getString(R.string.pdf_table_classes_title),
                        subtitle = context.getString(R.string.pdf_table_classes_sub),
                        headers = listOf("Classe", "Niveau", "Élèves", "Actifs", "Moyenne", "Justes / Fausses", "Statut"),
                        rows = analysisInputs.map { inp ->
                            val status = when {
                                inp.classAveragePct >= 65 -> "Excellent"
                                inp.classAveragePct >= 50 -> "Moyen"
                                else -> "À renforcer"
                            }
                            listOf(
                                inp.className,
                                inp.level.ifBlank { "Non précisé" },
                                "${inp.totalStudentsCount}",
                                "${inp.activeQcmStudentsCount}",
                                "${inp.classAveragePct}%",
                                "${inp.totalSucceededQuestions} / ${inp.totalFailedQuestions}",
                                status
                            )
                        },
                        columnWeights = listOf(1.5f, 1.0f, 0.65f, 0.65f, 0.8f, 1.1f, 1.05f),
                        headerColorRgb = Triple(15, 118, 110),
                        statusColumnIndex = 6
                    )
                )
            }
            val studentRows = analysisInputs.flatMap { inp ->
                inp.studentMetrics.map { st ->
                    val status = when {
                        st.quizzesTakenCount == 0 -> "Non fait"
                        st.overallPercentage >= 65 -> "Réussi"
                        st.overallPercentage >= 50 -> "Moyen"
                        else -> "Échoué"
                    }
                    listOf(
                        st.studentName,
                        st.massarNumber.ifBlank { "Non renseigné" },
                        inp.className,
                        "${st.quizzesTakenCount}/${st.totalClassQuizzesCount}",
                        "${st.overallPercentage}%",
                        "${st.succeededQuestions}/${st.failedQuestions}",
                        status
                    )
                }
            }
            if (studentRows.isNotEmpty()) {
                add(
                    AiPdfTable(
                        title = context.getString(R.string.pdf_table_students_title),
                        subtitle = context.getString(R.string.pdf_table_students_sub),
                        headers = listOf("Élève", "Massar", "Classe", "QCM", "Moyenne", "Justes / Fausses", "Statut"),
                        rows = studentRows.take(120),
                        columnWeights = listOf(1.8f, 1.0f, 0.95f, 0.6f, 0.7f, 1.0f, 0.9f),
                        headerColorRgb = Triple(29, 78, 216),
                        statusColumnIndex = 6
                    )
                )
            }
            val quizRows = analysisInputs.flatMap { inp ->
                inp.quizMetrics.map { q ->
                    val status = when {
                        q.attemptsCount == 0 -> "Non fait"
                        q.averagePct >= 65 -> "Acquis"
                        q.averagePct >= 50 -> "Moyen"
                        else -> "À renforcer"
                    }
                    listOf(
                        q.quizTitle,
                        q.chapterSvt.ifBlank { "SVT" },
                        inp.className,
                        "${q.attemptsCount}",
                        "${q.averagePct}%",
                        "${q.succeededQuestions}/${q.failedQuestions}",
                        status
                    )
                }
            }
            if (quizRows.isNotEmpty()) {
                add(
                    AiPdfTable(
                        title = context.getString(R.string.pdf_table_quizzes_title),
                        subtitle = context.getString(R.string.pdf_table_quizzes_sub),
                        headers = listOf("QCM", "Chapitre", "Classe", "Copies", "Moyenne", "Justes / Fausses", "Statut"),
                        rows = quizRows.take(60),
                        columnWeights = listOf(1.9f, 1.0f, 0.9f, 0.6f, 0.75f, 1.0f, 0.95f),
                        headerColorRgb = Triple(180, 83, 9),
                        statusColumnIndex = 6
                    )
                )
            }
            val weakQuestions = analysisInputs.flatMap { it.weakestQuestions }
                .sortedBy { it.successRatePct }
                .take(15)
            if (weakQuestions.isNotEmpty()) {
                add(
                    AiPdfTable(
                        title = context.getString(R.string.pdf_table_weak_questions_title),
                        subtitle = context.getString(R.string.pdf_table_weak_questions_sub),
                        headers = listOf("QCM", "Question", "Justes", "Fausses", "Réussite"),
                        rows = weakQuestions.map { w ->
                            listOf(
                                w.quizTitle,
                                w.questionText,
                                "${w.succeededCount}",
                                "${w.failedCount}",
                                "${w.successRatePct}%"
                            )
                        },
                        columnWeights = listOf(1.25f, 2.55f, 0.65f, 0.65f, 0.8f),
                        headerColorRgb = Triple(185, 28, 28)
                    )
                )
            }
        }
    }

    val pdfHeaderPills = remember(analysisInputs) {
        buildList {
            add("${analysisInputs.size} classe(s)")
            add("${analysisInputs.sumOf { it.totalStudentsCount }} élèves")
            val levels = analysisInputs.map { it.level }.filter { it.isNotBlank() }.distinct()
            if (levels.size == 1) add(levels.first())
        }
    }

    val createPdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { targetUri ->
        if (targetUri == null) return@rememberLauncherForActivityResult
        val docTitle = context.getString(R.string.teacher_ai_analysis_dialog_title, scopeDisplayName)
        val sections = AiAnalysisPdfExporter.buildExternalAnalysisSections(
            context = context,
            metricsTitle = context.getString(R.string.teacher_ai_pdf_metrics_section),
            metricsLines = metricsLines,
            pastedAiAnalysis = pastedAiResponse,
            promptText = promptText,
            metricsSubtitle = context.getString(R.string.pdf_metrics_section_sub),
            kpis = pdfKpis,
            extraTables = pdfTables
        )
        AiAnalysisPdfExporter.writePdfToUri(
            context = context,
            targetUri = targetUri,
            documentTitle = docTitle,
            subtitle = scopeDisplayName,
            sections = sections,
            headerMetaPills = pdfHeaderPills
        ).onSuccess {
            Toast.makeText(
                context,
                context.getString(R.string.teacher_ai_pdf_saved_generic),
                Toast.LENGTH_SHORT
            ).show()
        }.onFailure { err ->
            Toast.makeText(
                context,
                context.getString(R.string.teacher_ai_pdf_error, err.localizedMessage ?: "PDF"),
                Toast.LENGTH_LONG
            ).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("class_ai_analysis_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.Psychology,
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
                                    copiedNotice = false
                                },
                                label = {
                                    Text(stringResource(id = R.string.teacher_ai_prompt_all_classes, classes.size))
                                },
                                modifier = Modifier.testTag("class_prompt_all_classes_chip")
                            )
                        }
                        items(classes, key = { it.id }) { cls ->
                            FilterChip(
                                selected = selectedClassId == cls.id,
                                onClick = {
                                    selectedClassId = cls.id
                                    copiedNotice = false
                                },
                                label = {
                                    Text(cls.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                },
                                modifier = Modifier.testTag("class_prompt_chip_${cls.id}")
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(id = R.string.teacher_ai_prompt_preview_label),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    SelectionContainer {
                        Text(
                            text = promptText.ifBlank { stringResource(id = R.string.no_class_selected) },
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 170.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                                .testTag("class_ai_prompt_preview_text")
                        )
                    }
                }

                if (copiedNotice) {
                    Text(
                        text = stringResource(id = R.string.teacher_ai_prompt_copied),
                        style = MaterialTheme.typography.labelMedium,
                        color = SvtEmeraldPrimary,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(promptText))
                            copiedNotice = true
                            Toast.makeText(
                                context,
                                context.getString(R.string.teacher_ai_prompt_copied),
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        enabled = promptText.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("class_ai_analysis_copy_button")
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(id = R.string.teacher_ai_prompt_copy),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, scopeDisplayName)
                                putExtra(Intent.EXTRA_TEXT, promptText)
                            }
                            val chooser = Intent.createChooser(
                                sendIntent,
                                context.getString(R.string.teacher_ai_prompt_share_chooser)
                            ).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            runCatching { context.startActivity(chooser) }
                        },
                        enabled = promptText.isNotBlank(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("class_ai_prompt_share_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(id = R.string.teacher_ai_prompt_share),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                HorizontalDivider()

                OutlinedTextField(
                    value = pastedAiResponse,
                    onValueChange = { pastedAiResponse = it },
                    label = { Text(stringResource(id = R.string.teacher_ai_paste_response_label)) },
                    placeholder = { Text(stringResource(id = R.string.teacher_ai_paste_response_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_ai_paste_response_input")
                )

                FilledTonalButton(
                    onClick = {
                        val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
                            prefix = "Analyse_Classe",
                            subjectName = scopeDisplayName
                        )
                        val docTitle = context.getString(R.string.teacher_ai_analysis_dialog_title, scopeDisplayName)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val sections = AiAnalysisPdfExporter.buildExternalAnalysisSections(
                                context = context,
                                metricsTitle = context.getString(R.string.teacher_ai_pdf_metrics_section),
                                metricsLines = metricsLines,
                                pastedAiAnalysis = pastedAiResponse,
                                promptText = promptText,
                                metricsSubtitle = context.getString(R.string.pdf_metrics_section_sub),
                                kpis = pdfKpis,
                                extraTables = pdfTables
                            )
                            AiAnalysisPdfExporter.exportToDownloadsAndGetUri(
                                context = context,
                                fileName = fileName,
                                documentTitle = docTitle,
                                subtitle = scopeDisplayName,
                                sections = sections,
                                headerMetaPills = pdfHeaderPills
                            ).onSuccess { result ->
                                val toastText = if (result.savedToDownloads) {
                                    context.getString(R.string.teacher_ai_pdf_saved, result.fileName)
                                } else {
                                    context.getString(R.string.teacher_ai_pdf_saved_generic)
                                }
                                Toast.makeText(context, toastText, Toast.LENGTH_LONG).show()
                                AiAnalysisPdfExporter.openOrSharePdf(context, result, docTitle)
                            }.onFailure { err ->
                                Toast.makeText(
                                    context,
                                    context.getString(
                                        R.string.teacher_ai_pdf_error,
                                        err.localizedMessage ?: "PDF"
                                    ),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        } else {
                            createPdfLauncher.launch(fileName)
                        }
                    },
                    enabled = promptText.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_ai_analysis_download_pdf_button")
                ) {
                    Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(id = R.string.teacher_ai_download_pdf))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("class_ai_analysis_close_button")
            ) {
                Text(stringResource(id = R.string.close))
            }
        }
    )
}
