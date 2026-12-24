package com.example.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.data.offline.OfflineStorageManager
import com.example.data.offline.PickedFileTooLargeException
import com.example.data.offline.StagedPickedFile
import com.example.data.repository.SvtRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface PendingPdfClassPickEvent {
    data class Reading(val id: String) : PendingPdfClassPickEvent
    data class FilesReady(
        val id: String,
        val preselectedEstId: String,
        val files: List<CachedPdfFileInput>,
        val hadReadError: Boolean
    ) : PendingPdfClassPickEvent
}

sealed interface PendingResourcePickEvent {
    data class Staging(val id: String) : PendingResourcePickEvent
    data class Success(val id: String, val staged: StagedPickedFile) : PendingResourcePickEvent
    data class TooLarge(val id: String, val maxBytes: Long) : PendingResourcePickEvent
    data class ReadFailed(val id: String) : PendingResourcePickEvent
}

sealed interface PendingExcelPickEvent {
    data class Reading(val id: String, val targetClassId: String) : PendingExcelPickEvent
    data class Ready(
        val id: String,
        val targetClassId: String,
        val result: ExcelParseResult
    ) : PendingExcelPickEvent
}

sealed interface PendingGradesExcelPickEvent {
    data class Reading(val id: String) : PendingGradesExcelPickEvent
    data class Ready(
        val id: String,
        val fileName: String,
        val sheets: List<ParsedExcelSheet>?,
        val errorMessage: String? = null
    ) : PendingGradesExcelPickEvent
}

object PendingFilePickStore {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _pdfClassPickEvent = MutableStateFlow<PendingPdfClassPickEvent?>(null)
    val pdfClassPickEvent: StateFlow<PendingPdfClassPickEvent?> = _pdfClassPickEvent.asStateFlow()

    private val _resourcePickEvent = MutableStateFlow<PendingResourcePickEvent?>(null)
    val resourcePickEvent: StateFlow<PendingResourcePickEvent?> = _resourcePickEvent.asStateFlow()

    private val _excelPickEvent = MutableStateFlow<PendingExcelPickEvent?>(null)
    val excelPickEvent: StateFlow<PendingExcelPickEvent?> = _excelPickEvent.asStateFlow()

    private val _gradesExcelPickEvent = MutableStateFlow<PendingGradesExcelPickEvent?>(null)
    val gradesExcelPickEvent: StateFlow<PendingGradesExcelPickEvent?> = _gradesExcelPickEvent.asStateFlow()

    fun enqueuePdfClassUris(context: Context, uris: List<Uri>, preselectedEstId: String) {
        if (uris.isEmpty()) return
        val appCtx = context.applicationContext
        val requestId = UUID.randomUUID().toString()
        _pdfClassPickEvent.value = PendingPdfClassPickEvent.Reading(requestId)
        ioScope.launch {
            try {
                val (cached, hadReadError) = PdfClassRosterParser.readPdfInputsFromUris(appCtx, uris)
                _pdfClassPickEvent.value = PendingPdfClassPickEvent.FilesReady(
                    id = requestId,
                    preselectedEstId = preselectedEstId,
                    files = cached,
                    hadReadError = hadReadError
                )
            } catch (_: Exception) {
                _pdfClassPickEvent.value = PendingPdfClassPickEvent.FilesReady(
                    id = requestId,
                    preselectedEstId = preselectedEstId,
                    files = emptyList(),
                    hadReadError = true
                )
            }
        }
    }

    fun consumePdfClassFilesReady(eventId: String) {
        val current = _pdfClassPickEvent.value
        if (current is PendingPdfClassPickEvent.FilesReady && current.id == eventId) {
            _pdfClassPickEvent.value = null
        }
    }

    fun enqueueResourceUri(context: Context, uri: Uri, typeHint: String) {
        val appCtx = context.applicationContext
        val requestId = UUID.randomUUID().toString()
        _resourcePickEvent.value = PendingResourcePickEvent.Staging(requestId)
        ioScope.launch {
            try {
                try {
                    appCtx.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                val staged = OfflineStorageManager.stagePickedUriToCache(
                    context = appCtx,
                    uri = uri,
                    typeHint = typeHint,
                    maxBytes = SvtRepository.MAX_CHUNKED_UPLOAD_BYTES
                )
                _resourcePickEvent.value = PendingResourcePickEvent.Success(
                    id = requestId,
                    staged = staged
                )
            } catch (_: PickedFileTooLargeException) {
                _resourcePickEvent.value = PendingResourcePickEvent.TooLarge(
                    id = requestId,
                    maxBytes = SvtRepository.MAX_CHUNKED_UPLOAD_BYTES
                )
            } catch (_: Exception) {
                _resourcePickEvent.value = PendingResourcePickEvent.ReadFailed(id = requestId)
            }
        }
    }

    fun consumeResourcePickEvent(eventId: String) {
        val current = _resourcePickEvent.value
        val currentId = when (current) {
            is PendingResourcePickEvent.Success -> current.id
            is PendingResourcePickEvent.TooLarge -> current.id
            is PendingResourcePickEvent.ReadFailed -> current.id
            else -> null
        }
        if (currentId == eventId) {
            _resourcePickEvent.value = null
        }
    }

    fun enqueueExcelUri(context: Context, uri: Uri, targetClassId: String) {
        if (targetClassId.isBlank()) return
        val appCtx = context.applicationContext
        val requestId = UUID.randomUUID().toString()
        _excelPickEvent.value = PendingExcelPickEvent.Reading(
            id = requestId,
            targetClassId = targetClassId
        )
        ioScope.launch {
            try {
                appCtx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val res = try {
                ExcelRosterParser.parseUri(appCtx, uri)
            } catch (_: Exception) {
                ExcelParseResult.Error(ExcelParseErrorReason.READ_FAILED)
            }
            _excelPickEvent.value = PendingExcelPickEvent.Ready(
                id = requestId,
                targetClassId = targetClassId,
                result = res
            )
        }
    }

    fun consumeExcelPickEvent(eventId: String) {
        val current = _excelPickEvent.value
        if (current is PendingExcelPickEvent.Ready && current.id == eventId) {
            _excelPickEvent.value = null
        }
    }

    fun enqueueGradesExcelUri(context: Context, uri: Uri) {
        val appCtx = context.applicationContext
        val requestId = UUID.randomUUID().toString()
        _gradesExcelPickEvent.value = PendingGradesExcelPickEvent.Reading(requestId)
        ioScope.launch {
            try {
                appCtx.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            val displayName = resolveDisplayName(appCtx, uri)
            val res = ExcelRosterParser.readAllSheetsFromUri(appCtx, uri)
            if (res.isSuccess) {
                _gradesExcelPickEvent.value = PendingGradesExcelPickEvent.Ready(
                    id = requestId,
                    fileName = displayName,
                    sheets = res.getOrNull().orEmpty(),
                    errorMessage = null
                )
            } else {
                _gradesExcelPickEvent.value = PendingGradesExcelPickEvent.Ready(
                    id = requestId,
                    fileName = displayName,
                    sheets = null,
                    errorMessage = res.exceptionOrNull()?.localizedMessage ?: "Lecture impossible"
                )
            }
        }
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: (uri.lastPathSegment?.substringAfterLast('/') ?: "notes.xlsx")
    }

    fun consumeGradesExcelPickEvent(eventId: String) {
        val current = _gradesExcelPickEvent.value
        if (current is PendingGradesExcelPickEvent.Ready && current.id == eventId) {
            _gradesExcelPickEvent.value = null
        }
    }

    fun clearAll() {
        _pdfClassPickEvent.value = null
        _resourcePickEvent.value = null
        _excelPickEvent.value = null
        _gradesExcelPickEvent.value = null
    }
}

@Stable
class AppFilePickerController internal constructor(
    private val onLaunchPdfClass: (preselectedEstId: String) -> Unit,
    private val onLaunchResourceDoc: (typeHint: String) -> Unit,
    private val onLaunchResourceVisual: (typeHint: String, isVideo: Boolean) -> Unit,
    private val onLaunchExcel: (targetClassId: String) -> Unit,
    private val onLaunchGradesExcel: () -> Unit
) {
    fun launchPdfClassImport(preselectedEstablishmentId: String = "") {
        onLaunchPdfClass(preselectedEstablishmentId)
    }

    fun launchResourceDocumentPicker(typeHint: String) {
        onLaunchResourceDoc(typeHint)
    }

    fun launchResourceMediaPicker(typeHint: String, isVideo: Boolean) {
        onLaunchResourceVisual(typeHint, isVideo)
    }

    fun launchExcelRosterPicker(targetClassId: String) {
        onLaunchExcel(targetClassId)
    }

    fun launchGradesExcelPicker() {
        onLaunchGradesExcel()
    }
}

val LocalAppFilePickerController = staticCompositionLocalOf<AppFilePickerController?> { null }

@Composable
fun rememberRootAppFilePickerController(appContext: Context): AppFilePickerController {
    var pendingPdfEstId by rememberSaveable { mutableStateOf("") }
    var pendingResourceType by rememberSaveable { mutableStateOf("pdf") }
    var pendingExcelClassId by rememberSaveable { mutableStateOf("") }

    val pdfClassPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            PendingFilePickStore.enqueuePdfClassUris(
                context = appContext,
                uris = uris,
                preselectedEstId = pendingPdfEstId
            )
        }
    }

    val resourceDocumentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            PendingFilePickStore.enqueueResourceUri(
                context = appContext,
                uri = uri,
                typeHint = pendingResourceType
            )
        }
    }

    val resourceVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            PendingFilePickStore.enqueueResourceUri(
                context = appContext,
                uri = uri,
                typeHint = pendingResourceType
            )
        }
    }

    val excelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null && pendingExcelClassId.isNotBlank()) {
            PendingFilePickStore.enqueueExcelUri(
                context = appContext,
                uri = uri,
                targetClassId = pendingExcelClassId
            )
        }
    }

    val gradesExcelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            PendingFilePickStore.enqueueGradesExcelUri(
                context = appContext,
                uri = uri
            )
        }
    }

    return remember {
        AppFilePickerController(
            onLaunchPdfClass = { estId ->
                pendingPdfEstId = estId
                runCatching {
                    pdfClassPickerLauncher.launch(arrayOf("application/pdf", "application/x-pdf"))
                }
            },
            onLaunchResourceDoc = { typeHint ->
                pendingResourceType = typeHint
                runCatching {
                    resourceDocumentPickerLauncher.launch(
                        arrayOf(
                            "application/pdf",
                            "application/x-pdf",
                            "application/msword",
                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                        )
                    )
                }
            },
            onLaunchResourceVisual = { typeHint, isVideo ->
                pendingResourceType = typeHint
                val mediaType = if (isVideo) {
                    ActivityResultContracts.PickVisualMedia.VideoOnly
                } else {
                    ActivityResultContracts.PickVisualMedia.ImageOnly
                }
                runCatching {
                    resourceVisualMediaLauncher.launch(PickVisualMediaRequest(mediaType))
                }
            },
            onLaunchExcel = { classId ->
                pendingExcelClassId = classId
                runCatching {
                    excelPickerLauncher.launch(arrayOf("*/*"))
                }
            },
            onLaunchGradesExcel = {
                runCatching {
                    gradesExcelPickerLauncher.launch(arrayOf("*/*"))
                }
            }
        )
    }
}
