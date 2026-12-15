package com.example.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.core.AvatarStorageHelper
import com.example.core.DiagramExerciseLogic
import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuizQuestion
import com.example.data.model.SvtClass
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateDiagramExerciseDialog(
    teacherClasses: List<SvtClass>,
    defaultClassId: String?,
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
    val defaultPrompt = stringResource(id = R.string.diagram_default_prompt)

    var title by remember { mutableStateOf("") }
    var chapter by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var isDownloadable by remember { mutableStateOf(true) }

    var promptText by remember { mutableStateOf(defaultPrompt) }
    var chartImageUrl by remember { mutableStateOf("") }
    var explanation by remember { mutableStateOf("") }
    var isProcessingImage by remember { mutableStateOf(false) }
    var imagePickError by remember { mutableStateOf<String?>(null) }

    var zoneCounter by remember { mutableIntStateOf(1) }
    val draftZones = remember { mutableStateListOf<DiagramTargetZone>() }
    var selectedZoneId by remember { mutableStateOf<String?>(null) }
    val savedDiagramQuestions = remember { mutableStateListOf<QuizQuestion>() }

    var selectedClassIds by remember(defaultClassId, teacherClasses) {
        val fallback = defaultClassId?.takeIf { id -> teacherClasses.any { it.id == id } }
            ?: teacherClasses.firstOrNull()?.id
        mutableStateOf(if (fallback != null) setOf(fallback) else emptySet())
    }

    val chartPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            isProcessingImage = true
            imagePickError = null
            coroutineScope.launch {
                val res = AvatarStorageHelper.encodeDiagramChartImage(context, uri)
                isProcessingImage = false
                res.onSuccess { encoded ->
                    chartImageUrl = encoded
                }.onFailure { err ->
                    imagePickError = err.message ?: context.getString(R.string.quiz_question_image_error)
                }
            }
        }
    }

    fun buildCurrentQuestionOrNull(): QuizQuestion? {
        val cleanZones = DiagramExerciseLogic.sanitizeZones(draftZones)
        if (chartImageUrl.isBlank() || cleanZones.isEmpty()) return null
        return QuizQuestion(
            questionText = promptText.trim().ifBlank { defaultPrompt },
            options = cleanZones.map { it.label },
            correctIndex = 0,
            explanation = explanation.trim(),
            imageUrl = chartImageUrl,
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            diagramZones = cleanZones
        )
    }

    fun resetCurrentChartEditor() {
        promptText = defaultPrompt
        chartImageUrl = ""
        explanation = ""
        imagePickError = null
        draftZones.clear()
        selectedZoneId = null
        zoneCounter = 1
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        SecureDialogWindowEffect()
        Surface(
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .widthIn(max = 620.dp)
                .heightIn(max = 780.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(id = R.string.diagram_builder_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Target classes selector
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
                                TextButton(onClick = { selectedClassIds = teacherClasses.map { it.id }.toSet() }) {
                                    Text(stringResource(id = R.string.quiz_select_all_classes))
                                }
                            }
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            teacherClasses.forEach { svtClass ->
                                val isSel = selectedClassIds.contains(svtClass.id)
                                FilterChip(
                                    selected = isSel,
                                    onClick = {
                                        selectedClassIds = if (isSel) selectedClassIds - svtClass.id
                                        else selectedClassIds + svtClass.id
                                    },
                                    leadingIcon = if (isSel) {
                                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    label = { Text(svtClass.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                                )
                            }
                        }
                        if (selectedClassIds.isEmpty()) {
                            Text(
                                text = stringResource(id = R.string.quiz_min_one_class_error),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text(stringResource(id = R.string.quiz_title_label)) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("diagram_title_input")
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

                    if (savedDiagramQuestions.isNotEmpty()) {
                        savedDiagramQuestions.forEachIndexed { idx, existing ->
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
                                            text = "${idx + 1}. ${existing.questionText}",
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = stringResource(id = R.string.diagram_zones_count, existing.diagramZones.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(onClick = { savedDiagramQuestions.removeAt(idx) }) {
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

                    HorizontalDivider()

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        label = { Text(stringResource(id = R.string.quiz_question_text)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                chartPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            enabled = !isProcessingImage,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("diagram_pick_chart_button")
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(
                                    id = if (chartImageUrl.isBlank()) R.string.diagram_pick_chart
                                    else R.string.diagram_change_chart
                                )
                            )
                        }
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

                    if (chartImageUrl.isNotBlank()) {
                        DiagramZoneEditorCanvas(
                            imageUrl = chartImageUrl,
                            zones = draftZones,
                            selectedZoneId = selectedZoneId,
                            onSelectZone = { selectedZoneId = it },
                            onAddZoneAt = { nx, ny ->
                                if (draftZones.size < DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM) {
                                    val newId = "z$zoneCounter"
                                    zoneCounter++
                                    draftZones.add(
                                        DiagramTargetZone(
                                            id = newId,
                                            label = "",
                                            x = nx,
                                            y = ny
                                        )
                                    )
                                    selectedZoneId = newId
                                }
                            },
                            onMoveZone = { id, nx, ny ->
                                val idx = draftZones.indexOfFirst { it.id == id }
                                if (idx >= 0) {
                                    draftZones[idx] = draftZones[idx].copy(x = nx, y = ny)
                                }
                            },
                            onUpdateZoneLabel = { id, lbl ->
                                val idx = draftZones.indexOfFirst { it.id == id }
                                if (idx >= 0) {
                                    draftZones[idx] = draftZones[idx].copy(label = lbl)
                                }
                            },
                            onDeleteZone = { id ->
                                draftZones.removeAll { it.id == id }
                                if (selectedZoneId == id) selectedZoneId = null
                            }
                        )
                    }

                    OutlinedTextField(
                        value = explanation,
                        onValueChange = { explanation = it },
                        label = { Text(stringResource(id = R.string.quiz_explanation_label)) },
                        modifier = Modifier.fillMaxWidth()
                    )

                    val pendingDiagram = buildCurrentQuestionOrNull()
                    if (savedDiagramQuestions.size + (if (pendingDiagram != null) 1 else 0) < 10) {
                        OutlinedButton(
                            onClick = {
                                val built = buildCurrentQuestionOrNull() ?: return@OutlinedButton
                                savedDiagramQuestions.add(built)
                                resetCurrentChartEditor()
                            },
                            enabled = pendingDiagram != null && !isProcessingImage,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(id = R.string.quiz_add_question))
                        }
                    }

                    if (pendingDiagram == null && savedDiagramQuestions.isEmpty()) {
                        Text(
                            text = stringResource(id = R.string.diagram_min_zones_error),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                val pendingQuestion = buildCurrentQuestionOrNull()
                val totalPublishable = savedDiagramQuestions.size + (if (pendingQuestion != null) 1 else 0)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(id = R.string.cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val finalList = savedDiagramQuestions.toMutableList()
                            if (pendingQuestion != null) {
                                finalList.add(pendingQuestion)
                            }
                            if (title.trim().length >= 2 && finalList.isNotEmpty() && selectedClassIds.isNotEmpty()) {
                                onPublish(
                                    selectedClassIds.toList(),
                                    title.trim().take(200),
                                    desc.trim().take(1000),
                                    chapter.trim().ifBlank { "SVT" }.take(150),
                                    finalList.take(20),
                                    isDownloadable
                                )
                            }
                        },
                        enabled = !isProcessingImage &&
                            title.trim().length >= 2 &&
                            totalPublishable > 0 &&
                            selectedClassIds.isNotEmpty(),
                        modifier = Modifier.testTag("diagram_publish_button")
                    ) {
                        Text(stringResource(id = R.string.quiz_publish_classes_count, selectedClassIds.size))
                    }
                }
            }
        }
    }
}
