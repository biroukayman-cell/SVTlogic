package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ParsedPdfClassDraft
import com.example.core.PdfClassParseErrorReason
import com.example.core.PdfClassParseResult
import com.example.core.PdfClassRosterParser
import com.example.data.model.Establishment
import com.example.ui.viewmodel.PdfClassCreationDraftInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PdfClassImporterHandle internal constructor(
    private val launchPicker: (preselectedEstId: String) -> Unit
) {
    fun launch(preselectedEstablishmentId: String = "") {
        launchPicker(preselectedEstablishmentId)
    }
}

@Composable
fun rememberPdfClassImporter(
    establishments: List<Establishment>,
    onCreateClassesFromPdf: (List<PdfClassCreationDraftInput>) -> Unit,
    onShowError: (String) -> Unit
): PdfClassImporterHandle {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var preselectedEstId by remember { mutableStateOf("") }
    var isParsingPdf by remember { mutableStateOf(false) }
    var parsedDrafts by remember { mutableStateOf<List<ParsedPdfClassDraft>?>(null) }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        isParsingPdf = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                PdfClassRosterParser.parseUris(context, uris)
            }
            isParsingPdf = false
            when (result) {
                is PdfClassParseResult.Success -> {
                    parsedDrafts = result.drafts
                }
                is PdfClassParseResult.Error -> {
                    val errMsg = when (result.reason) {
                        PdfClassParseErrorReason.NOT_A_PDF -> context.getString(R.string.pdf_class_not_pdf_error)
                        PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS -> context.getString(R.string.pdf_class_empty_error)
                        PdfClassParseErrorReason.READ_FAILED -> context.getString(R.string.pdf_class_read_error)
                    }
                    onShowError(errMsg)
                }
            }
        }
    }

    if (isParsingPdf) {
        AlertDialog(
            onDismissRequest = {},
            icon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
            title = { Text(stringResource(id = R.string.teacher_create_from_pdf)) },
            text = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    Text(
                        text = stringResource(id = R.string.pdf_parsing_progress),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {}
        )
    }

    parsedDrafts?.let { drafts ->
        PdfClassImportPreviewDialog(
            drafts = drafts,
            establishments = establishments,
            preselectedEstablishmentId = preselectedEstId,
            onDismiss = { parsedDrafts = null },
            onConfirm = { inputs ->
                parsedDrafts = null
                onCreateClassesFromPdf(inputs)
            }
        )
    }

    return remember {
        PdfClassImporterHandle { estId ->
            preselectedEstId = estId
            pdfPickerLauncher.launch(arrayOf("application/pdf"))
        }
    }
}

private class EditablePdfClassDraftState(
    val source: ParsedPdfClassDraft,
    initialEstId: String
) {
    var included by mutableStateOf(true)
    var className by mutableStateOf(source.suggestedClassName)
    var level by mutableStateOf(source.suggestedLevel)
    var academicYear by mutableStateOf(source.suggestedAcademicYear)
    var establishmentId by mutableStateOf(initialEstId)
    var keepJoinCode by mutableStateOf(source.suggestedJoinCode.isNotBlank())
    var expandedStudents by mutableStateOf(false)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PdfClassImportPreviewDialog(
    drafts: List<ParsedPdfClassDraft>,
    establishments: List<Establishment>,
    preselectedEstablishmentId: String = "",
    onDismiss: () -> Unit,
    onConfirm: (List<PdfClassCreationDraftInput>) -> Unit
) {
    val resolvedPreselectedEstId = remember(preselectedEstablishmentId, establishments) {
        preselectedEstablishmentId.takeIf { id -> establishments.any { it.id == id } }.orEmpty()
    }
    val draftStates = remember(drafts, resolvedPreselectedEstId) {
        mutableStateListOf<EditablePdfClassDraftState>().apply {
            drafts.forEach { draft ->
                add(EditablePdfClassDraftState(draft, resolvedPreselectedEstId))
            }
        }
    }

    val validSelected = draftStates.filter { state ->
        state.included &&
            state.className.trim().length >= 2 &&
            state.level.trim().isNotBlank() &&
            state.academicYear.trim().isNotBlank() &&
            state.source.students.isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.PictureAsPdf, contentDescription = null) },
        title = { Text(stringResource(id = R.string.pdf_class_preview_title, draftStates.size)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.pdf_class_preview_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                draftStates.forEachIndexed { idx, state ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (draftStates.size > 1) {
                                        Checkbox(
                                            checked = state.included,
                                            onCheckedChange = { state.included = it },
                                            modifier = Modifier.testTag("pdf_draft_include_$idx")
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(
                                                id = R.string.pdf_class_source_file,
                                                state.source.sourceFileName
                                            ),
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Text(
                                                text = stringResource(
                                                    id = R.string.pdf_class_detected_students,
                                                    state.source.students.size
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.Bold
                                            )
                                            if (state.source.extractedViaQr > 0) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.primaryContainer,
                                                    shape = RoundedCornerShape(6.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                                                    ) {
                                                        Icon(
                                                            Icons.Filled.QrCode2,
                                                            contentDescription = null,
                                                            modifier = Modifier.size(12.dp),
                                                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                                                        )
                                                        Text(
                                                            text = stringResource(id = R.string.pdf_class_qr_recovered_badge),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.included) {
                                OutlinedTextField(
                                    value = state.className,
                                    onValueChange = { state.className = it },
                                    label = { Text(stringResource(id = R.string.teacher_class_name)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pdf_draft_name_$idx")
                                )
                                OutlinedTextField(
                                    value = state.level,
                                    onValueChange = { state.level = it },
                                    label = { Text(stringResource(id = R.string.teacher_class_level)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pdf_draft_level_$idx")
                                )
                                OutlinedTextField(
                                    value = state.academicYear,
                                    onValueChange = { state.academicYear = it },
                                    label = { Text(stringResource(id = R.string.teacher_class_year)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pdf_draft_year_$idx")
                                )

                                if (establishments.isNotEmpty()) {
                                    Text(
                                        text = stringResource(id = R.string.class_establishment_picker_label),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = state.establishmentId.isBlank(),
                                            onClick = { state.establishmentId = "" },
                                            label = { Text(stringResource(id = R.string.establishment_none_chip)) }
                                        )
                                        establishments.forEach { est ->
                                            FilterChip(
                                                selected = state.establishmentId == est.id,
                                                onClick = { state.establishmentId = est.id },
                                                label = { Text(est.name) }
                                            )
                                        }
                                    }
                                }

                                if (state.source.suggestedJoinCode.isNotBlank()) {
                                    FilterChip(
                                        selected = state.keepJoinCode,
                                        onClick = { state.keepJoinCode = !state.keepJoinCode },
                                        leadingIcon = {
                                            if (state.keepJoinCode) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            } else {
                                                Icon(
                                                    Icons.Filled.QrCode2,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        },
                                        label = {
                                            Text(
                                                stringResource(
                                                    id = R.string.pdf_class_keep_qr_code,
                                                    state.source.suggestedJoinCode
                                                ),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag("pdf_draft_keep_qr_$idx")
                                    )
                                }

                                HorizontalDivider()

                                TextButton(
                                    onClick = { state.expandedStudents = !state.expandedStudents },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pdf_draft_toggle_students_$idx")
                                ) {
                                    Text(
                                        text = stringResource(
                                            id = R.string.pdf_class_detected_students,
                                            state.source.students.size
                                        ),
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        imageVector = if (state.expandedStudents) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                        contentDescription = null
                                    )
                                }

                                if (state.expandedStudents || draftStates.size == 1) {
                                    val previewStudents = if (state.expandedStudents) {
                                        state.source.students
                                    } else {
                                        state.source.students.take(5)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        previewStudents.forEach { st ->
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = st.fullName,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        fontWeight = FontWeight.Medium,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = st.massarNumber,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                if (st.provisionalPassword.isNotBlank()) {
                                                    Surface(
                                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                                        shape = RoundedCornerShape(6.dp)
                                                    ) {
                                                        Text(
                                                            text = stringResource(id = R.string.pdf_class_password_preserved_hint),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                        if (!state.expandedStudents && state.source.students.size > 5) {
                                            TextButton(
                                                onClick = { state.expandedStudents = true },
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text("+ ${state.source.students.size - 5} ...")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val inputs = validSelected.map { state ->
                        val estName = establishments.firstOrNull { it.id == state.establishmentId }?.name.orEmpty()
                        PdfClassCreationDraftInput(
                            name = state.className.trim(),
                            level = state.level.trim(),
                            academicYear = state.academicYear.trim(),
                            establishmentId = state.establishmentId,
                            establishmentName = estName,
                            preferredQrToken = if (state.keepJoinCode) state.source.suggestedJoinCode else "",
                            students = state.source.students
                        )
                    }
                    onConfirm(inputs)
                },
                enabled = validSelected.isNotEmpty(),
                modifier = Modifier.testTag("confirm_create_class_from_pdf_button")
            ) {
                Text(stringResource(id = R.string.pdf_class_create_confirm, validSelected.size))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(id = R.string.cancel))
            }
        }
    )
}
