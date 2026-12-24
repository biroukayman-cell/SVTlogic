package com.example.ui.components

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.AiAnalysisPdfExporter
import com.example.core.AiPdfDownloadResult
import com.example.core.ExamGradesWorkbookSummary
import com.example.core.LocalAppFilePickerController
import com.example.core.PendingFilePickStore
import com.example.core.PendingGradesExcelPickEvent
import com.example.core.QcmExamAnalysisReport
import com.example.core.QcmExamPdfExporter
import com.example.core.QcmExamScope
import com.example.core.QcmVsExamAnalysisLogic
import com.example.core.StudentExamCategory
import com.example.data.model.Enrollment
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun QcmExamAnalysisDialog(
    teacherName: String,
    classes: List<SvtClass>,
    roster: List<RosterStudent>,
    enrollments: List<Enrollment>,
    quizzes: List<Quiz>,
    attempts: List<QuizAttempt>,
    initialClassId: String?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val filePickerController = LocalAppFilePickerController.current
    val gradesPickEvent by PendingFilePickStore.gradesExcelPickEvent.collectAsStateWithLifecycle()

    var selectedClassId by remember(initialClassId) { mutableStateOf(initialClassId) }
    var workbook by remember { mutableStateOf<ExamGradesWorkbookSummary?>(null) }
    var selectedColumnIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var chaptersInput by remember { mutableStateOf("") }
    var filterByChapters by remember { mutableStateOf(true) }
    var isReadingExcel by remember { mutableStateOf(false) }
    var excelError by remember { mutableStateOf<String?>(null) }
    var isGeneratingPdf by remember { mutableStateOf(false) }
    var pdfResult by remember { mutableStateOf<AiPdfDownloadResult?>(null) }
    var pdfError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(gradesPickEvent) {
        when (val evt = gradesPickEvent) {
            is PendingGradesExcelPickEvent.Reading -> {
                isReadingExcel = true
                excelError = null
                pdfResult = null
            }
            is PendingGradesExcelPickEvent.Ready -> {
                isReadingExcel = false
                if (evt.sheets != null) {
                    val parsed = withContext(Dispatchers.Default) {
                        QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets(evt.fileName, evt.sheets)
                    }
                    if (parsed.examColumns.isEmpty()) {
                        workbook = null
                        selectedColumnIds = emptySet()
                        val sheetsSummary = evt.sheets.joinToString(", ") { it.name.ifBlank { "Feuille" } }.ifBlank { "—" }
                        val rowTotal = evt.sheets.sumOf { s -> s.rows.count { r -> r.any { it.isNotBlank() } } }
                        excelError = context.getString(
                            R.string.qcm_exam_diag_no_columns_detail,
                            sheetsSummary,
                            rowTotal
                        )
                    } else {
                        workbook = parsed
                        selectedColumnIds = parsed.examColumns.map { it.id }.toSet()
                        excelError = null
                    }
                } else {
                    excelError = evt.errorMessage ?: context.getString(R.string.qcm_exam_no_columns)
                }
                pdfResult = null
                PendingFilePickStore.consumeGradesExcelPickEvent(evt.id)
            }
            null -> Unit
        }
    }

    val currentScope: QcmExamScope = remember(selectedClassId, classes) {
        val target = selectedClassId?.let { id -> classes.find { it.id == id } }
        if (target != null) QcmExamScope.SingleClass(target) else QcmExamScope.AllClasses
    }

    val (matchedQuizCount, totalQuizCount) = remember(chaptersInput, quizzes, currentScope) {
        QcmVsExamAnalysisLogic.countMatchingQuizzes(chaptersInput, quizzes, currentScope)
    }

    val liveReport: QcmExamAnalysisReport? = remember(
        currentScope, workbook, selectedColumnIds, chaptersInput, filterByChapters,
        classes, roster, enrollments, quizzes, attempts
    ) {
        val wb = workbook ?: return@remember null
        if (selectedColumnIds.isEmpty()) return@remember null
        QcmVsExamAnalysisLogic.analyze(
            scope = currentScope,
            workbook = wb,
            selectedColumnIds = selectedColumnIds,
            chaptersInput = chaptersInput,
            filterQuizzesByChapters = filterByChapters,
            classes = classes,
            roster = roster,
            enrollments = enrollments,
            quizzes = quizzes,
            attempts = attempts
        )
    }

    Dialog(
        onDismissRequest = { if (!isGeneratingPdf) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 6.dp,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Analytics,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(id = R.string.qcm_exam_dialog_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(id = R.string.qcm_exam_dialog_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isGeneratingPdf,
                        modifier = Modifier.testTag("qcm_exam_close_icon_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(id = R.string.qcm_exam_close_btn)
                        )
                    }
                }

                // Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Quota badge
                    Surface(
                        color = Color(0xFF15803D).copy(alpha = 0.12f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFF15803D).copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Shield,
                                contentDescription = null,
                                tint = Color(0xFF15803D),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(id = R.string.qcm_exam_quota_badge),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF15803D)
                            )
                        }
                    }

                    // 1. Scope selector
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(id = R.string.qcm_exam_scope_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FilterChip(
                                selected = selectedClassId == null,
                                onClick = {
                                    selectedClassId = null
                                    pdfResult = null
                                },
                                label = { Text(stringResource(id = R.string.qcm_exam_scope_all)) },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("qcm_exam_scope_all_chip")
                            )
                            classes.forEach { cls ->
                                FilterChip(
                                    selected = selectedClassId == cls.id,
                                    onClick = {
                                        selectedClassId = cls.id
                                        pdfResult = null
                                    },
                                    label = { Text(cls.name) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("qcm_exam_scope_class_${cls.id}")
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // 2. Excel grades file picker
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(id = R.string.qcm_exam_import_label),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = { filePickerController?.launchGradesExcelPicker() },
                                enabled = !isReadingExcel && !isGeneratingPdf,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("qcm_exam_import_excel_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.UploadFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(
                                        id = if (workbook == null) R.string.qcm_exam_import_btn
                                        else R.string.qcm_exam_change_file_btn
                                    )
                                )
                            }
                            if (isReadingExcel) {
                                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = stringResource(id = R.string.qcm_exam_reading_excel),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        excelError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }

                        workbook?.let { wb ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "${wb.fileName} • ${wb.sheetNames.size} feuille(s) • ${wb.studentRows.size} ligne(s) élèves",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(id = R.string.qcm_exam_select_exams_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        val allSelected = selectedColumnIds.size == wb.examColumns.size
                                        FilterChip(
                                            selected = allSelected,
                                            onClick = {
                                                selectedColumnIds = wb.examColumns.map { it.id }.toSet()
                                                pdfResult = null
                                            },
                                            label = { Text(stringResource(id = R.string.qcm_exam_select_all_exams)) },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("qcm_exam_all_cols_chip")
                                        )
                                        wb.examColumns.forEach { col ->
                                            val isSelected = col.id in selectedColumnIds
                                            FilterChip(
                                                selected = isSelected,
                                                onClick = {
                                                    selectedColumnIds = if (isSelected && selectedColumnIds.size > 1) {
                                                        selectedColumnIds - col.id
                                                    } else if (!isSelected) {
                                                        selectedColumnIds + col.id
                                                    } else {
                                                        selectedColumnIds
                                                    }
                                                    pdfResult = null
                                                },
                                                label = { Text("${col.label} (${col.validScoreCount})") },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("qcm_exam_col_${col.id}")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Chapters input
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedTextField(
                            value = chaptersInput,
                            onValueChange = {
                                chaptersInput = it
                                pdfResult = null
                            },
                            label = { Text(stringResource(id = R.string.qcm_exam_chapters_label)) },
                            placeholder = { Text(stringResource(id = R.string.qcm_exam_chapters_placeholder)) },
                            minLines = 2,
                            maxLines = 3,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("qcm_exam_chapters_input")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(id = R.string.qcm_exam_matched_quizzes, matchedQuizCount, totalQuizCount),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (chaptersInput.isNotBlank()) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = stringResource(id = R.string.qcm_exam_filter_by_chapters),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Switch(
                                        checked = filterByChapters,
                                        onCheckedChange = {
                                            filterByChapters = it
                                            pdfResult = null
                                        },
                                        modifier = Modifier.testTag("qcm_exam_filter_chapters_switch")
                                    )
                                }
                            }
                        }
                    }

                    // 4. Live Preview & 3 Categories Summary
                    liveReport?.let { report ->
                        if (report.totalMatchedStudents == 0) {
                            Surface(
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = if (report.totalAppStudentsInScope == 0) {
                                            stringResource(id = R.string.qcm_exam_diag_empty_class)
                                        } else {
                                            stringResource(id = R.string.qcm_exam_no_matches)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = stringResource(id = R.string.qcm_exam_diag_excel_count, report.totalExcelStudentsInScope),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = stringResource(
                                            id = R.string.qcm_exam_diag_app_count,
                                            report.scopeLabel,
                                            report.totalAppStudentsInScope
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    if (report.excelSampleStudents.isNotEmpty()) {
                                        Text(
                                            text = stringResource(
                                                id = R.string.qcm_exam_diag_sample_excel,
                                                report.excelSampleStudents.joinToString(" | ")
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                    if (report.appSampleStudents.isNotEmpty()) {
                                        Text(
                                            text = stringResource(
                                                id = R.string.qcm_exam_diag_sample_app,
                                                report.appSampleStudents.joinToString(" | ")
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                    if (report.matchesInOtherClassesCount > 0 && selectedClassId != null) {
                                        Spacer(Modifier.height(4.dp))
                                        FilledTonalButton(
                                            onClick = {
                                                selectedClassId = null
                                                pdfResult = null
                                            },
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("qcm_exam_switch_all_classes_btn")
                                        ) {
                                            Text(
                                                stringResource(
                                                    id = R.string.qcm_exam_diag_switch_all,
                                                    report.matchesInOtherClassesCount
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        } else {
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.38f)
                                ),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = stringResource(id = R.string.qcm_exam_preview_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        PreviewMetricPill(
                                            stringResource(id = R.string.qcm_exam_preview_matched, report.totalMatchedStudents)
                                        )
                                        PreviewMetricPill(
                                            stringResource(
                                                id = R.string.qcm_exam_preview_qcm_avg,
                                                report.averageQcmOutOf20?.let { "${fmt1(it)}/20" } ?: "—"
                                            )
                                        )
                                        PreviewMetricPill(
                                            stringResource(
                                                id = R.string.qcm_exam_preview_cc_avg,
                                                "${fmt1(report.averageExamOutOf20)}/20"
                                            )
                                        )
                                        PreviewMetricPill(
                                            stringResource(
                                                id = R.string.qcm_exam_preview_corr,
                                                report.pearsonR?.let { fmt2(it) } ?: "—"
                                            )
                                        )
                                        report.qcmGainPointsOutOf20?.let { gain ->
                                            PreviewMetricPill(
                                                stringResource(
                                                    id = R.string.qcm_exam_preview_gain,
                                                    if (gain >= 0) "+${fmt1(gain)}" else fmt1(gain)
                                                )
                                            )
                                        }
                                    }

                                    // Stacked 3-category bar
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(10.dp)
                                            .clip(RoundedCornerShape(5.dp))
                                    ) {
                                        report.categoryGroups.forEach { cg ->
                                            if (cg.count > 0) {
                                                val (r, g, b) = cg.category.colorRgb
                                                Box(
                                                    modifier = Modifier
                                                        .weight(cg.count.toFloat())
                                                        .height(10.dp)
                                                        .background(Color(r, g, b))
                                                )
                                            }
                                        }
                                    }

                                    // 3 category count badges
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        report.categoryGroups.forEach { cg ->
                                            val (r, g, b) = cg.category.colorRgb
                                            val catLabel = when (cg.category) {
                                                StudentExamCategory.CONSOLIDATION -> stringResource(id = R.string.qcm_exam_cat1_short)
                                                StudentExamCategory.REINFORCEMENT -> stringResource(id = R.string.qcm_exam_cat2_short)
                                                StudentExamCategory.PRIORITY_SUPPORT -> stringResource(id = R.string.qcm_exam_cat3_short)
                                            }
                                            Surface(
                                                modifier = Modifier.weight(1f),
                                                color = Color(r, g, b).copy(alpha = 0.12f),
                                                shape = RoundedCornerShape(10.dp),
                                                border = BorderStroke(1.dp, Color(r, g, b).copy(alpha = 0.3f))
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally
                                                ) {
                                                    Text(
                                                        text = "${cg.count} (${cg.sharePercent.toInt()}%)",
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = Color(r, g, b)
                                                    )
                                                    Text(
                                                        text = catLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // PDF Error
                    pdfError?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    // PDF Ready card
                    pdfResult?.let { ready ->
                        Surface(
                            color = Color(0xFF15803D).copy(alpha = 0.12f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFF15803D).copy(alpha = 0.35f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF15803D)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(id = R.string.qcm_exam_pdf_ready_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF15803D)
                                    )
                                    Text(
                                        text = ready.fileName,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        AiAnalysisPdfExporter.openOrSharePdf(
                                            context = context,
                                            result = ready,
                                            title = context.getString(R.string.qcm_exam_dialog_title)
                                        )
                                    },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("qcm_exam_open_share_pdf_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.OpenInNew,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(id = R.string.qcm_exam_open_share_btn))
                                }
                            }
                        }
                    }
                }

                // Footer actions
                HorizontalDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onDismiss,
                        enabled = !isGeneratingPdf,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qcm_exam_cancel_btn")
                    ) {
                        Text(stringResource(id = R.string.qcm_exam_close_btn))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val reportToExport = liveReport ?: return@Button
                            isGeneratingPdf = true
                            pdfError = null
                            pdfResult = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    QcmExamPdfExporter.exportReport(
                                        context = context,
                                        teacherName = teacherName,
                                        report = reportToExport
                                    )
                                }
                                isGeneratingPdf = false
                                res.onSuccess { pdfResult = it }
                                    .onFailure { pdfError = it.localizedMessage ?: "Erreur lors de la création du PDF" }
                            }
                        },
                        enabled = liveReport != null && liveReport.totalMatchedStudents > 0 && !isGeneratingPdf && !isReadingExcel,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("qcm_exam_generate_pdf_btn")
                    ) {
                        if (isGeneratingPdf) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(id = R.string.qcm_exam_generating_pdf))
                        } else {
                            Icon(
                                imageVector = Icons.Filled.PictureAsPdf,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(id = R.string.qcm_exam_generate_pdf_btn))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewMetricPill(text: String) {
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

private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v).replace('.', ',')
private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v).replace('.', ',')
