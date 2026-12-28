package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.R
import com.example.core.AvatarStorageHelper
import com.example.core.DiagramExerciseLogic
import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuizQuestion
import com.example.ui.theme.SvtCoralError
import com.example.ui.theme.SvtSuccess
import kotlin.math.roundToInt

@Composable
fun DiagramAspectImageSurface(
    imageUrl: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    maxHeight: Dp = 300.dp,
    onImageSizeChanged: (IntSize) -> Unit = {},
    onBoundsInRootChanged: (Rect) -> Unit = {},
    overlayContent: @Composable BoxScope.(IntSize) -> Unit = {}
) {
    if (imageUrl.isBlank()) return
    val isDataUri = AvatarStorageHelper.isDataUri(imageUrl)
    val decodedBitmap by produceState<Bitmap?>(initialValue = null, imageUrl) {
        value = if (isDataUri) AvatarStorageHelper.decodeDataUriBitmap(imageUrl) else null
    }
    var remoteAspectRatio by remember(imageUrl) { mutableFloatStateOf(4f / 3f) }
    val aspectRatio = remember(decodedBitmap, remoteAspectRatio) {
        val bmp = decodedBitmap
        if (bmp != null && bmp.height > 0) {
            (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 2.5f)
        } else {
            remoteAspectRatio.coerceIn(0.45f, 2.5f)
        }
    }

    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val maxW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val maxHPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val (targetW, targetH) = remember(maxW, maxHPx, aspectRatio) {
            val byWidthH = maxW / aspectRatio
            if (byWidthH <= maxHPx) {
                maxW to byWidthH
            } else {
                (maxHPx * aspectRatio) to maxHPx
            }
        }
        val widthDp = with(density) { targetW.toDp() }
        val heightDp = with(density) { targetH.toDp() }
        var boxSize by remember { mutableStateOf(IntSize.Zero) }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
            modifier = Modifier
                .width(widthDp)
                .height(heightDp)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(12.dp)
                )
        ) {
            // Always lock image & overlay pins to physical LTR coordinates so AR (RTL) never mirrors zone.x
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    contentAlignment = Alignment.TopStart,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .onSizeChanged {
                            boxSize = it
                            onImageSizeChanged(it)
                        }
                        .onGloballyPositioned { coords ->
                            onBoundsInRootChanged(coords.boundsInRoot())
                        }
                ) {
                    when {
                        isDataUri && decodedBitmap != null -> {
                            Image(
                                bitmap = decodedBitmap!!.asImageBitmap(),
                                contentDescription = contentDescription,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        AvatarStorageHelper.isRemoteHttpUrl(imageUrl) -> {
                            val context = LocalContext.current
                            val request = remember(imageUrl, context) {
                                ImageRequest.Builder(context)
                                    .data(imageUrl)
                                    .diskCachePolicy(CachePolicy.ENABLED)
                                    .memoryCachePolicy(CachePolicy.ENABLED)
                                    .build()
                            }
                            AsyncImage(
                                model = request,
                                contentDescription = contentDescription,
                                contentScale = ContentScale.FillBounds,
                                onSuccess = { state ->
                                    val s = state.painter.intrinsicSize
                                    if (s.width > 0f && s.height > 0f) {
                                        remoteAspectRatio = (s.width / s.height).coerceIn(0.45f, 2.5f)
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    if (boxSize.width > 0 && boxSize.height > 0) {
                        overlayContent(boxSize)
                    }
                }
            }
        }
    }
}

@Composable
fun DiagramZoneEditorCanvas(
    imageUrl: String,
    zones: List<DiagramTargetZone>,
    selectedZoneId: String?,
    onSelectZone: (String?) -> Unit,
    onAddZoneAt: (Float, Float) -> Unit,
    onMoveZone: (String, Float, Float) -> Unit,
    onUpdateZoneLabel: (String, String) -> Unit,
    onDeleteZone: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = stringResource(id = R.string.diagram_tap_to_add_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        var imageBoxSize by remember { mutableStateOf(IntSize.Zero) }
        val latestZones by rememberUpdatedState(zones)

        val latestOnAddZoneAt by rememberUpdatedState(onAddZoneAt)
        val latestOnSelectZone by rememberUpdatedState(onSelectZone)
        val latestOnMoveZone by rememberUpdatedState(onMoveZone)

        DiagramAspectImageSurface(
            imageUrl = imageUrl,
            contentDescription = stringResource(id = R.string.diagram_chart_desc),
            maxHeight = 290.dp,
            onImageSizeChanged = { imageBoxSize = it },
            modifier = Modifier.testTag("diagram_editor_canvas")
        ) { boxSize ->
            val latestBoxSize by rememberUpdatedState(boxSize)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(zones.size < DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM) {
                        detectTapGestures { tapOffset ->
                            val sz = latestBoxSize
                            if (sz.width > 0 && sz.height > 0 &&
                                latestZones.size < DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM
                            ) {
                                val nx = DiagramExerciseLogic.clampCoord(tapOffset.x / sz.width.toFloat())
                                val ny = DiagramExerciseLogic.clampCoord(tapOffset.y / sz.height.toFloat())
                                latestOnAddZoneAt(nx, ny)
                            }
                        }
                    }
            )

            zones.forEachIndexed { idx, zone ->
                val currentZone by rememberUpdatedState(zone)
                val isSelected = zone.id == selectedZoneId
                val pinSizePx = with(LocalDensity.current) { 48.dp.toPx() }
                val offsetX = (zone.x * boxSize.width - pinSizePx / 2f).roundToInt()
                    .coerceIn(0, (boxSize.width - pinSizePx.roundToInt()).coerceAtLeast(0))
                val offsetY = (zone.y * boxSize.height - pinSizePx / 2f).roundToInt()
                    .coerceIn(0, (boxSize.height - pinSizePx.roundToInt()).coerceAtLeast(0))

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .absoluteOffset { IntOffset(offsetX, offsetY) }
                        .size(48.dp)
                        .zIndex(if (isSelected) 2f else 1f)
                        .pointerInput(zone.id) {
                            detectDragGestures(
                                onDragStart = { latestOnSelectZone(currentZone.id) }
                            ) { change, dragAmount ->
                                change.consume()
                                val sz = if (imageBoxSize.width > 0 && imageBoxSize.height > 0) imageBoxSize else latestBoxSize
                                if (sz.width > 0 && sz.height > 0) {
                                    val dx = dragAmount.x / sz.width.toFloat()
                                    val dy = dragAmount.y / sz.height.toFloat()
                                    latestOnMoveZone(
                                        currentZone.id,
                                        DiagramExerciseLogic.clampCoord(currentZone.x + dx),
                                        DiagramExerciseLogic.clampCoord(currentZone.y + dy)
                                    )
                                }
                            }
                        }
                        .clickable { latestOnSelectZone(zone.id) }
                        .testTag("diagram_editor_pin_$idx")
                        .semantics {
                            contentDescription = "Zone ${idx + 1}: ${zone.label}"
                        }
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        shadowElevation = 4.dp,
                        modifier = Modifier
                            .size(30.dp)
                            .border(2.dp, Color.White, CircleShape)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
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
                text = stringResource(id = R.string.diagram_zones_count, zones.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            OutlinedButton(
                onClick = {
                    val shift = ((zones.size % 5) - 2) * 0.08f
                    onAddZoneAt(
                        DiagramExerciseLogic.clampCoord(0.5f + shift),
                        DiagramExerciseLogic.clampCoord(0.5f + shift)
                    )
                },
                enabled = zones.size < DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM,
                modifier = Modifier.testTag("diagram_add_center_zone_btn")
            ) {
                Icon(Icons.Filled.AddLocationAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(id = R.string.diagram_add_zone_btn))
            }
        }

        zones.forEachIndexed { idx, zone ->
            val isSelected = zone.id == selectedZoneId
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${idx + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
                OutlinedTextField(
                    value = zone.label,
                    onValueChange = { onUpdateZoneLabel(zone.id, it.take(DiagramExerciseLogic.MAX_LABEL_LENGTH)) },
                    label = { Text(stringResource(id = R.string.diagram_zone_tag, idx + 1)) },
                    placeholder = { Text(stringResource(id = R.string.diagram_zone_label_hint)) },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("diagram_zone_label_input_$idx")
                )
                IconButton(
                    onClick = { onDeleteZone(zone.id) },
                    modifier = Modifier.testTag("diagram_delete_zone_$idx")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = stringResource(id = R.string.diagram_delete_zone_desc),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InteractiveDiagramQuestionPlayer(
    quizId: String,
    questionIndex: Int,
    question: QuizQuestion,
    placements: Map<String, String>,
    isGuestMode: Boolean,
    onGuestBlocked: () -> Unit,
    onAssignPlacement: (zoneId: String, label: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val parentLayoutDirection = LocalLayoutDirection.current
    val zones = question.diagramZones
    val shuffledLabels = remember(quizId, questionIndex, zones) {
        DiagramExerciseLogic.buildShuffledLabelBank(zones, "${quizId}_$questionIndex")
    }
    var selectedLabel by remember(quizId, questionIndex) { mutableStateOf<String?>(null) }
    var selectedZoneId by remember(quizId, questionIndex) { mutableStateOf<String?>(null) }

    var rootPosInWindow by remember { mutableStateOf(Offset.Zero) }
    var imageBoundsInRoot by remember { mutableStateOf(Rect.Zero) }
    var draggingLabel by remember { mutableStateOf<String?>(null) }
    var dragPointerInRoot by remember { mutableStateOf(Offset.Zero) }
    var hoveredZoneId by remember { mutableStateOf<String?>(null) }
    var floatingChipSize by remember { mutableStateOf(IntSize.Zero) }
    var pinSizes by remember(quizId, questionIndex) { mutableStateOf<Map<String, IntSize>>(emptyMap()) }

    val latestZones by rememberUpdatedState(zones)
    val latestOnAssignPlacement by rememberUpdatedState(onAssignPlacement)
    val latestOnGuestBlocked by rememberUpdatedState(onGuestBlocked)
    val latestIsGuestMode by rememberUpdatedState(isGuestMode)

    fun updateHoveredZone(pointerRoot: Offset) {
        val rect = imageBoundsInRoot
        if (rect.width <= 0f || rect.height <= 0f) {
            hoveredZoneId = null
            return
        }
        val normX = (pointerRoot.x - rect.left) / rect.width
        val normY = (pointerRoot.y - rect.top) / rect.height
        hoveredZoneId = if (normX in -0.08f..1.08f && normY in -0.08f..1.08f) {
            DiagramExerciseLogic.findNearestZone(
                zones = latestZones,
                normX = normX.coerceIn(0f, 1f),
                normY = normY.coerceIn(0f, 1f)
            )?.id
        } else {
            null
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                rootPosInWindow = coords.positionInRoot()
            }
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = question.questionText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = stringResource(id = R.string.diagram_student_instructions),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (selectedLabel != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(id = R.string.diagram_selected_label_banner, selectedLabel!!),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            } else if (selectedZoneId != null) {
                val zIdx = zones.indexOfFirst { it.id == selectedZoneId }
                if (zIdx >= 0) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(id = R.string.diagram_selected_zone_banner, zIdx + 1),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            DiagramAspectImageSurface(
                imageUrl = question.imageUrl,
                contentDescription = stringResource(id = R.string.diagram_chart_desc),
                maxHeight = 290.dp,
                onBoundsInRootChanged = { imageBoundsInRoot = it },
                modifier = Modifier.testTag("student_diagram_canvas_$questionIndex")
            ) { boxSize ->
                val density = LocalDensity.current
                zones.forEachIndexed { idx, zone ->
                    val placed = placements[zone.id].orEmpty()
                    val isFilled = placed.isNotBlank()
                    val isTargeted = zone.id == hoveredZoneId || zone.id == selectedZoneId
                    val pinScale by animateFloatAsState(
                        targetValue = if (isTargeted) 1.15f else 1f,
                        label = "diagram_zone_scale"
                    )
                    val anchorPxX = zone.x * boxSize.width
                    val anchorPxY = zone.y * boxSize.height
                    val minPinPx = with(density) { 48.dp.toPx() }.roundToInt()
                    val measured = pinSizes[zone.id]
                    val pinW = (measured?.width ?: minPinPx).coerceAtLeast(minPinPx)
                    val pinH = (measured?.height ?: minPinPx).coerceAtLeast(minPinPx)
                    val offsetX = (anchorPxX - pinW / 2f).roundToInt()
                        .coerceIn(0, (boxSize.width - pinW).coerceAtLeast(0))
                    val offsetY = (anchorPxY - pinH / 2f).roundToInt()
                        .coerceIn(0, (boxSize.height - pinH).coerceAtLeast(0))

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .absoluteOffset { IntOffset(offsetX, offsetY) }
                            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                            .onSizeChanged { sz ->
                                if (pinSizes[zone.id] != sz) {
                                    pinSizes = pinSizes + (zone.id to sz)
                                }
                            }
                            .zIndex(if (isTargeted) 3f else if (isFilled) 2f else 1f)
                            .scale(pinScale)
                            .clickable {
                                if (latestIsGuestMode) {
                                    latestOnGuestBlocked()
                                } else {
                                    val activeLbl = selectedLabel
                                    when {
                                        activeLbl != null -> {
                                            latestOnAssignPlacement(zone.id, activeLbl)
                                            selectedLabel = null
                                            selectedZoneId = null
                                        }
                                        isFilled -> {
                                            latestOnAssignPlacement(zone.id, null)
                                            selectedZoneId = null
                                        }
                                        selectedZoneId == zone.id -> {
                                            selectedZoneId = null
                                        }
                                        else -> {
                                            selectedZoneId = zone.id
                                        }
                                    }
                                }
                            }
                            .testTag("student_diagram_zone_${questionIndex}_$idx")
                            .semantics {
                                contentDescription = if (isFilled) {
                                    "Zone ${idx + 1}: $placed"
                                } else {
                                    "Zone ${idx + 1}"
                                }
                            }
                    ) {
                        if (isFilled) {
                            CompositionLocalProvider(LocalLayoutDirection provides parentLayoutDirection) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    shadowElevation = 4.dp,
                                    modifier = Modifier
                                        .widthIn(max = 128.dp)
                                        .border(
                                            width = if (isTargeted) 2.dp else 1.dp,
                                            color = Color.White,
                                            shape = RoundedCornerShape(14.dp)
                                        )
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = "${idx + 1}. $placed",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(12.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = if (isTargeted) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.secondaryContainer,
                                shadowElevation = 4.dp,
                                modifier = Modifier
                                    .size(32.dp)
                                    .border(
                                        width = 2.dp,
                                        color = if (isTargeted) MaterialTheme.colorScheme.primary else Color.White,
                                        shape = CircleShape
                                    )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "${idx + 1}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isTargeted) MaterialTheme.colorScheme.onTertiary
                                        else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val placedCount = zones.count { !placements[it.id].isNullOrBlank() }
            Text(
                text = stringResource(id = R.string.diagram_labels_bank_title, placedCount, zones.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )

            val placedCountsByNorm = remember(placements) {
                placements.values
                    .map { DiagramExerciseLogic.normalizeLabel(it) }
                    .filter { it.isNotEmpty() }
                    .groupingBy { it }
                    .eachCount()
            }
            val seenChipCounts = mutableMapOf<String, Int>()
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                shuffledLabels.forEachIndexed { labelIdx, labelText ->
                    val currentLabel by rememberUpdatedState(labelText)
                    val normLbl = DiagramExerciseLogic.normalizeLabel(labelText)
                    val occurrenceIdx = seenChipCounts.getOrDefault(normLbl, 0)
                    seenChipCounts[normLbl] = occurrenceIdx + 1
                    val isUsed = occurrenceIdx < (placedCountsByNorm[normLbl] ?: 0)
                    val isSelected = selectedLabel == labelText
                    var chipRootOrigin by remember { mutableStateOf(Offset.Zero) }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            isSelected -> MaterialTheme.colorScheme.primary
                            isUsed -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        },
                        modifier = Modifier
                            .sizeIn(minHeight = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(
                                width = if (isSelected) 2.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .onGloballyPositioned { coords ->
                                chipRootOrigin = coords.positionInRoot()
                            }
                            .pointerInput(labelIdx, labelText) {
                                detectDragGestures(
                                    onDragStart = { localOffset ->
                                        if (latestIsGuestMode) {
                                            latestOnGuestBlocked()
                                        } else {
                                            draggingLabel = currentLabel
                                            val p = chipRootOrigin + localOffset
                                            dragPointerInRoot = p
                                            updateHoveredZone(p)
                                        }
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        if (!latestIsGuestMode && draggingLabel != null) {
                                            dragPointerInRoot += dragAmount
                                            updateHoveredZone(dragPointerInRoot)
                                        }
                                    },
                                    onDragEnd = {
                                        val active = draggingLabel
                                        val targetZoneId = hoveredZoneId
                                        if (active != null && targetZoneId != null) {
                                            latestOnAssignPlacement(targetZoneId, active)
                                            selectedLabel = null
                                            selectedZoneId = null
                                        }
                                        draggingLabel = null
                                        hoveredZoneId = null
                                    },
                                    onDragCancel = {
                                        draggingLabel = null
                                        hoveredZoneId = null
                                    }
                                )
                            }
                            .clickable {
                                if (latestIsGuestMode) {
                                    latestOnGuestBlocked()
                                } else {
                                    val targetZ = selectedZoneId
                                    if (targetZ != null) {
                                        latestOnAssignPlacement(targetZ, labelText)
                                        selectedZoneId = null
                                        selectedLabel = null
                                    } else {
                                        selectedLabel = if (isSelected) null else labelText
                                    }
                                }
                            }
                            .testTag("student_diagram_label_${questionIndex}_$labelIdx")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = if (isUsed) Icons.Filled.Check else Icons.Filled.DragIndicator,
                                contentDescription = null,
                                tint = when {
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isUsed -> SvtSuccess
                                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                                },
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = labelText,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = when {
                                    isSelected -> MaterialTheme.colorScheme.onPrimary
                                    isUsed -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> MaterialTheme.colorScheme.onSecondaryContainer
                                }
                            )
                        }
                    }
                }
            }

            if (placedCount > 0) {
                Text(
                    text = stringResource(id = R.string.diagram_clear_zone_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val activeDrag = draggingLabel
        if (activeDrag != null) {
            val localOffset = dragPointerInRoot - rootPosInWindow
            val halfW = if (floatingChipSize.width > 0) floatingChipSize.width / 2f else 60f
            val halfH = if (floatingChipSize.height > 0) floatingChipSize.height / 2f else 24f
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(modifier = Modifier.matchParentSize(), contentAlignment = Alignment.TopStart) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 8.dp,
                        modifier = Modifier
                            .onSizeChanged { floatingChipSize = it }
                            .absoluteOffset {
                                IntOffset(
                                    (localOffset.x - halfW).roundToInt(),
                                    (localOffset.y - halfH - 28f).roundToInt()
                                )
                            }
                            .zIndex(10f)
                    ) {
                        CompositionLocalProvider(LocalLayoutDirection provides parentLayoutDirection) {
                            Text(
                                text = activeDrag,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DiagramCorrectionPreview(
    question: QuizQuestion,
    placements: Map<String, String>,
    modifier: Modifier = Modifier
) {
    val eval = remember(question, placements) {
        DiagramExerciseLogic.evaluateDiagramQuestion(question, placements)
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = (if (eval.isFullyCorrect) SvtSuccess else SvtCoralError).copy(alpha = 0.14f),
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(
                text = stringResource(
                    id = R.string.diagram_score_summary,
                    eval.correctCount,
                    eval.totalCount
                ),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = if (eval.isFullyCorrect) SvtSuccess else SvtCoralError,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }

        if (question.imageUrl.isNotBlank()) {
            DiagramAspectImageSurface(
                imageUrl = question.imageUrl,
                contentDescription = stringResource(id = R.string.diagram_chart_desc),
                maxHeight = 230.dp
            ) { boxSize ->
                val pinPx = with(LocalDensity.current) { 26.dp.toPx() }
                eval.zoneResults.forEachIndexed { idx, res ->
                    val markerColor = if (res.isCorrect) SvtSuccess else SvtCoralError
                    val ox = (res.zone.x * boxSize.width - pinPx / 2f).roundToInt()
                        .coerceIn(0, (boxSize.width - pinPx.roundToInt()).coerceAtLeast(0))
                    val oy = (res.zone.y * boxSize.height - pinPx / 2f).roundToInt()
                        .coerceIn(0, (boxSize.height - pinPx.roundToInt()).coerceAtLeast(0))

                    Surface(
                        shape = CircleShape,
                        color = markerColor,
                        shadowElevation = 3.dp,
                        modifier = Modifier
                            .absoluteOffset { IntOffset(ox, oy) }
                            .size(26.dp)
                            .border(1.5.dp, Color.White, CircleShape)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        eval.zoneResults.forEachIndexed { idx, res ->
            val accent = if (res.isCorrect) SvtSuccess else SvtCoralError
            val placedDisplay = res.placedLabel.ifBlank {
                stringResource(id = R.string.diagram_zone_empty)
            }
            Row(
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(accent.copy(alpha = 0.08f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = if (res.isCorrect) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier
                        .size(16.dp)
                        .padding(top = 2.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${idx + 1}. ${stringResource(id = R.string.diagram_zone_placed, placedDisplay)}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent
                    )
                    if (!res.isCorrect) {
                        Text(
                            text = stringResource(id = R.string.diagram_zone_expected, res.zone.label),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = SvtSuccess
                        )
                    }
                }
            }
        }
    }
}
