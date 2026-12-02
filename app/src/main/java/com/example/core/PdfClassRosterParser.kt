package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.multi.qrcode.QRCodeMultiReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.Normalizer
import java.util.Locale
import java.util.zip.Inflater

data class ParsedPdfClassDraft(
    val sourceFileName: String,
    val suggestedClassName: String,
    val suggestedLevel: String,
    val suggestedAcademicYear: String,
    val suggestedJoinCode: String,
    val students: List<ImportedStudentRow>,
    val extractedViaQr: Int = 0,
    val extractedViaText: Int = 0
)

sealed class PdfClassParseResult {
    data class Success(val drafts: List<ParsedPdfClassDraft>) : PdfClassParseResult()
    data class Error(val reason: PdfClassParseErrorReason) : PdfClassParseResult()
}

enum class PdfClassParseErrorReason {
    NOT_A_PDF,
    EMPTY_OR_NO_STUDENTS,
    READ_FAILED
}

data class CachedPdfFileInput(
    val fileName: String,
    val bytes: ByteArray
)

object PdfClassRosterParser {

    private const val MAX_PDF_BYTES = 20 * 1024 * 1024
    private const val MAX_DECOMPRESSED_STREAM_BYTES = 8 * 1024 * 1024
    private const val MAX_QR_SCAN_PAGES = 40

    private val QR_MULTI_HINTS: Map<DecodeHintType, Any> = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true,
        DecodeHintType.CHARACTER_SET to "UTF-8"
    )

    private val VALID_JOIN_CODE_REGEX = Regex("^[A-Za-z0-9_-]{4,64}$")
    private val ACADEMIC_YEAR_REGEX = Regex("\\b(20\\d{2}\\s*[-/]\\s*20\\d{2})\\b")
    private val STRICT_MASSAR_REGEX = Regex("\\b([A-Za-z]\\d{7,12})\\b")
    private val GENERAL_MASSAR_REGEX = Regex("\\b([A-Za-z][A-Za-z0-9_-]{6,15})\\b")

    fun readPdfInputsFromUris(context: Context, uris: List<Uri>): Pair<List<CachedPdfFileInput>, Boolean> {
        val cached = mutableListOf<CachedPdfFileInput>()
        var hadReadError = false
        for (uri in uris) {
            val fileName = resolveDisplayName(context, uri)
            val bytes = try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    readBoundedBytes(stream, MAX_PDF_BYTES)
                }
            } catch (_: Exception) {
                null
            }
            if (bytes == null || bytes.isEmpty()) {
                hadReadError = true
            } else {
                cached.add(CachedPdfFileInput(fileName = fileName, bytes = bytes))
            }
        }
        return cached to hadReadError
    }

    fun parseUris(context: Context, uris: List<Uri>): PdfClassParseResult {
        if (uris.isEmpty()) return PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS)
        val (cached, hadReadError) = readPdfInputsFromUris(context, uris)
        return parseCachedInputs(context, cached, hadReadError)
    }

    fun parseCachedInputs(
        context: Context,
        cachedFiles: List<CachedPdfFileInput>,
        hadPriorReadError: Boolean = false
    ): PdfClassParseResult {
        if (cachedFiles.isEmpty()) {
            return if (hadPriorReadError) {
                PdfClassParseResult.Error(PdfClassParseErrorReason.READ_FAILED)
            } else {
                PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS)
            }
        }

        val drafts = mutableListOf<ParsedPdfClassDraft>()
        var hadNonPdf = false
        var hadReadError = hadPriorReadError

        for (item in cachedFiles) {
            val bytes = item.bytes
            if (!looksLikePdf(bytes)) {
                hadNonPdf = true
                continue
            }

            val qrResults = extractQrResultsWithPdfRenderer(context, bytes)
            when (val parsed = parseBytes(bytes, item.fileName, qrResults)) {
                is PdfClassParseResult.Success -> drafts.addAll(parsed.drafts)
                is PdfClassParseResult.Error -> {
                    if (parsed.reason == PdfClassParseErrorReason.NOT_A_PDF) hadNonPdf = true
                    else if (parsed.reason == PdfClassParseErrorReason.READ_FAILED) hadReadError = true
                }
            }
        }

        return when {
            drafts.isNotEmpty() -> PdfClassParseResult.Success(drafts)
            hadNonPdf && !hadReadError -> PdfClassParseResult.Error(PdfClassParseErrorReason.NOT_A_PDF)
            hadReadError && !hadNonPdf -> PdfClassParseResult.Error(PdfClassParseErrorReason.READ_FAILED)
            else -> PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS)
        }
    }

    fun parseStream(
        inputStream: InputStream,
        sourceFileName: String = "",
        extraQrPayloads: List<QrScanResult> = emptyList()
    ): PdfClassParseResult {
        val bytes = readBoundedBytes(inputStream, MAX_PDF_BYTES)
            ?: return PdfClassParseResult.Error(PdfClassParseErrorReason.READ_FAILED)
        return parseBytes(bytes, sourceFileName, extraQrPayloads)
    }

    fun parseBytes(
        bytes: ByteArray,
        sourceFileName: String = "",
        extraQrPayloads: List<QrScanResult> = emptyList()
    ): PdfClassParseResult {
        if (bytes.isEmpty()) {
            return PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS)
        }
        if (!looksLikePdf(bytes)) {
            return PdfClassParseResult.Error(PdfClassParseErrorReason.NOT_A_PDF)
        }

        return try {
            val streams = extractPdfStreams(bytes)
            val cmapContext = buildToUnicodeCmapContext(bytes, streams)
            val textLines = extractLinesFromStreams(streams, cmapContext)

            val metadata = extractClassMetadata(
                lines = textLines,
                qrResults = extraQrPayloads,
                sourceFileName = sourceFileName
            )

            val cardStudents = extractStudentsFromCredentialCards(
                lines = textLines,
                detectedJoinCode = metadata.joinCode
            )
            val lineStudents = if (cardStudents.isEmpty()) {
                extractStudentsFromGeneralLines(
                    lines = textLines,
                    detectedJoinCode = metadata.joinCode
                )
            } else {
                emptyList()
            }
            val textStudents = if (cardStudents.isNotEmpty()) cardStudents else lineStudents

            val mergedStudents = mergeTextAndQrStudents(
                textStudents = textStudents,
                qrResults = extraQrPayloads
            )

            if (mergedStudents.isEmpty()) {
                PdfClassParseResult.Error(PdfClassParseErrorReason.EMPTY_OR_NO_STUDENTS)
            } else {
                val qrMassarCount = extraQrPayloads
                    .mapNotNull { it.massarNumber?.let(AuthSessionDraft::normalizeMassar) }
                    .filter { it.length >= 2 }
                    .toSet()
                    .size

                PdfClassParseResult.Success(
                    listOf(
                        ParsedPdfClassDraft(
                            sourceFileName = sourceFileName.ifBlank { "${metadata.className}.pdf" },
                            suggestedClassName = metadata.className,
                            suggestedLevel = metadata.level,
                            suggestedAcademicYear = metadata.academicYear,
                            suggestedJoinCode = metadata.joinCode,
                            students = mergedStudents,
                            extractedViaQr = qrMassarCount,
                            extractedViaText = textStudents.size
                        )
                    )
                )
            }
        } catch (_: Exception) {
            PdfClassParseResult.Error(PdfClassParseErrorReason.READ_FAILED)
        }
    }

    internal fun looksLikePdf(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        val headerWindow = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1)
        return headerWindow.contains("%PDF-")
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val name = cursor.getString(idx)
                            if (!name.isNullOrBlank()) return name
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { "Classe.pdf" } ?: "Classe.pdf"
    }

    private fun extractQrResultsWithPdfRenderer(context: Context, pdfBytes: ByteArray): List<QrScanResult> {
        val tempFile = File.createTempFile("bioterre_import_", ".pdf", context.cacheDir)
        return try {
            FileOutputStream(tempFile).use { it.write(pdfBytes) }
            val pfd = ParcelFileDescriptor.open(tempFile, ParcelFileDescriptor.MODE_READ_ONLY)
            val collected = linkedMapOf<String, QrScanResult>()
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val pageLimit = minOf(renderer.pageCount, MAX_QR_SCAN_PAGES)
                    for (pageIndex in 0 until pageLimit) {
                        renderer.openPage(pageIndex).use { page ->
                            val targetWidth = (page.width * 2.5f).toInt().coerceIn(1100, 1650)
                            val scale = targetWidth.toFloat() / page.width.coerceAtLeast(1).toFloat()
                            val targetHeight = (page.height * scale).toInt().coerceIn(1400, 2400)
                            val pageBitmap = Bitmap.createBitmap(
                                targetWidth,
                                targetHeight,
                                Bitmap.Config.ARGB_8888
                            )
                            try {
                                Canvas(pageBitmap).drawColor(Color.WHITE)
                                page.render(pageBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                decodeAllQrsInBitmap(pageBitmap).forEach { qr ->
                                    collected.putIfAbsent(qrKey(qr), qr)
                                }

                                // Also scan the 2x3 BioTerre credential card regions (plus right-half QR crops)
                                val cardCols = 2
                                val cardRows = 3
                                val headerOffsetPx = (pageBitmap.height * 0.055f).toInt()
                                val cardsAreaHeight = (pageBitmap.height - headerOffsetPx).coerceAtLeast(1)
                                val cellW = pageBitmap.width / cardCols
                                val cellH = cardsAreaHeight / cardRows
                                val padW = (cellW * 0.08f).toInt()
                                val padH = (cellH * 0.08f).toInt()

                                for (r in 0 until cardRows) {
                                    for (c in 0 until cardCols) {
                                        val left = (c * cellW - padW).coerceAtLeast(0)
                                        val top = (headerOffsetPx + r * cellH - padH).coerceAtLeast(0)
                                        val right = ((c + 1) * cellW + padW).coerceAtMost(pageBitmap.width)
                                        val bottom = (headerOffsetPx + (r + 1) * cellH + padH).coerceAtMost(pageBitmap.height)
                                        val cropW = (right - left).coerceAtLeast(1)
                                        val cropH = (bottom - top).coerceAtLeast(1)

                                        // Right half of card (where QR sits on StudentCredentialsPdfExporter slips)
                                        val qrHalfLeft = left + (cropW * 0.40f).toInt()
                                        val qrHalfW = (right - qrHalfLeft).coerceAtLeast(1)
                                        if (qrHalfW >= 80 && cropH >= 80) {
                                            val rightCrop = Bitmap.createBitmap(pageBitmap, qrHalfLeft, top, qrHalfW, cropH)
                                            try {
                                                QrCodeUtils.decodeQrFromBitmap(rightCrop)?.let { qr ->
                                                    collected.putIfAbsent(qrKey(qr), qr)
                                                }
                                            } finally {
                                                rightCrop.recycle()
                                            }
                                        }

                                        // Full card fallback crop
                                        if (cropW >= 100 && cropH >= 100) {
                                            val cellCrop = Bitmap.createBitmap(pageBitmap, left, top, cropW, cropH)
                                            try {
                                                decodeAllQrsInBitmap(cellCrop).forEach { qr ->
                                                    collected.putIfAbsent(qrKey(qr), qr)
                                                }
                                            } finally {
                                                cellCrop.recycle()
                                            }
                                        }
                                    }
                                }
                            } finally {
                                pageBitmap.recycle()
                            }
                        }
                    }
                }
            }
            collected.values.toList()
        } catch (_: Exception) {
            emptyList()
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun qrKey(qr: QrScanResult): String {
        val token = qr.classToken.uppercase(Locale.US)
        val massar = qr.massarNumber?.let(AuthSessionDraft::normalizeMassar).orEmpty()
        return "$token|$massar"
    }

    private fun decodeAllQrsInBitmap(bitmap: Bitmap): List<QrScanResult> {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return emptyList()
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        val multiReader = QRCodeMultiReader()
        val results = linkedMapOf<String, QrScanResult>()

        val attempts = listOf(
            { BinaryBitmap(HybridBinarizer(source)) },
            { BinaryBitmap(GlobalHistogramBinarizer(source)) }
        )
        for (makeBinary in attempts) {
            runCatching {
                val decoded = multiReader.decodeMultiple(makeBinary(), QR_MULTI_HINTS)
                decoded.forEach { res ->
                    val raw = res.text.orEmpty().trim()
                    if (raw.isNotEmpty()) {
                        val parsed = QrCodeUtils.parseScanPayload(raw)
                        results.putIfAbsent(qrKey(parsed), parsed)
                    }
                }
            }
            if (results.isNotEmpty()) break
        }
        if (results.isEmpty()) {
            QrCodeUtils.decodeWithFallbacks(source)?.let { raw ->
                val parsed = QrCodeUtils.parseScanPayload(raw)
                results[qrKey(parsed)] = parsed
            }
        }
        return results.values.toList()
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    // ---------------------------------------------------------
    // Pure PDF Content Stream + ToUnicode CMap Extraction
    // ---------------------------------------------------------

    private data class PdfStreamChunk(
        val objNum: Int?,
        val dictHeader: String,
        val payloadBytes: ByteArray
    )

    private fun extractPdfStreams(pdfBytes: ByteArray): List<PdfStreamChunk> {
        val rawLatin = String(pdfBytes, Charsets.ISO_8859_1)
        val chunks = mutableListOf<PdfStreamChunk>()
        val objHeaderRegex = Regex("(\\d+)\\s+\\d+\\s+obj\\b")
        var searchFrom = 0

        while (searchFrom < rawLatin.length) {
            val streamIdx = findTokenBoundary(rawLatin, "stream", searchFrom)
            if (streamIdx == -1) break

            var dataStart = streamIdx + 6
            if (dataStart < rawLatin.length && rawLatin[dataStart] == '\r') {
                dataStart++
            }
            if (dataStart < rawLatin.length && rawLatin[dataStart] == '\n') {
                dataStart++
            } else {
                searchFrom = streamIdx + 6
                continue
            }

            val endStreamIdx = rawLatin.indexOf("endstream", dataStart)
            if (endStreamIdx == -1) break

            var dataEnd = endStreamIdx
            while (dataEnd > dataStart && (rawLatin[dataEnd - 1] == '\n' || rawLatin[dataEnd - 1] == '\r')) {
                dataEnd--
            }

            val windowStart = (streamIdx - 2048).coerceAtLeast(0)
            val prevEndObj = rawLatin.lastIndexOf("endobj", streamIdx)
            val dictLookbackStart = maxOf(windowStart, if (prevEndObj >= 0) prevEndObj + 6 else 0)
            val dictHeader = rawLatin.substring(dictLookbackStart, streamIdx)
            val objNum = objHeaderRegex.findAll(dictHeader).lastOrNull()?.groupValues?.getOrNull(1)?.toIntOrNull()
            val rawSlice = pdfBytes.copyOfRange(dataStart, dataEnd.coerceAtLeast(dataStart))

            val isFlate = dictHeader.contains("/FlateDecode", ignoreCase = true) ||
                Regex("/Filter\\s*(?:\\[[^\\]]*)?/Fl\\b").containsMatchIn(dictHeader)

            val decoded = if (isFlate) {
                inflatePdfStream(rawSlice) ?: rawSlice
            } else {
                rawSlice
            }
            chunks.add(PdfStreamChunk(objNum = objNum, dictHeader = dictHeader, payloadBytes = decoded))
            searchFrom = endStreamIdx + 9
        }

        if (chunks.isEmpty()) {
            chunks.add(PdfStreamChunk(objNum = null, dictHeader = "", payloadBytes = pdfBytes))
        }
        return chunks
    }

    private fun findTokenBoundary(text: String, token: String, startIndex: Int): Int {
        var idx = text.indexOf(token, startIndex)
        while (idx != -1) {
            val beforeOk = idx == 0 || text[idx - 1].isWhitespace() || text[idx - 1] == '>'
            val afterIdx = idx + token.length
            val afterOk = afterIdx < text.length && (text[afterIdx] == '\r' || text[afterIdx] == '\n')
            if (beforeOk && afterOk) return idx
            idx = text.indexOf(token, idx + 1)
        }
        return -1
    }

    private fun inflatePdfStream(compressed: ByteArray): ByteArray? {
        if (compressed.isEmpty()) return compressed
        return inflateWithInflater(compressed, nowrap = false)
            ?: inflateWithInflater(compressed, nowrap = true)
    }

    private fun inflateWithInflater(compressed: ByteArray, nowrap: Boolean): ByteArray? {
        val inflater = Inflater(nowrap)
        return try {
            inflater.setInput(compressed)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val count = inflater.inflate(buf)
                if (count == 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                } else {
                    if (out.size() + count > MAX_DECOMPRESSED_STREAM_BYTES) break
                    out.write(buf, 0, count)
                }
            }
            out.toByteArray().takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        } finally {
            inflater.end()
        }
    }

    private class ToUnicodeLookup(
        val exactHexToText: Map<String, String>
    ) {
        fun decodeHexString(hexRaw: String): String {
            val clean = hexRaw.filter { !it.isWhitespace() }.uppercase(Locale.US)
            if (clean.isEmpty()) return ""
            if (clean.startsWith("FEFF") && clean.length >= 8 && clean.length % 4 == 0) {
                return decodeUtf16BeHex(clean.substring(4))
            }
            if (exactHexToText.isNotEmpty()) {
                exactHexToText[clean]?.let { return it }

                if (clean.length % 4 == 0) {
                    val sb = StringBuilder()
                    var matchedAll = true
                    for (i in clean.indices step 4) {
                        val key = clean.substring(i, i + 4)
                        val mapped = exactHexToText[key]
                        if (mapped != null) {
                            sb.append(mapped)
                        } else {
                            matchedAll = false
                            break
                        }
                    }
                    if (matchedAll && sb.isNotEmpty()) return sb.toString()
                }
                if (clean.length % 2 == 0) {
                    val sb = StringBuilder()
                    var anyMapped = false
                    for (i in clean.indices step 2) {
                        val key = clean.substring(i, i + 2)
                        val mapped = exactHexToText[key]
                        if (mapped != null) {
                            sb.append(mapped)
                            anyMapped = true
                        } else {
                            val code = key.toInt(16)
                            if (code in 32..255) sb.append(code.toChar())
                        }
                    }
                    if (anyMapped && sb.isNotEmpty()) return sb.toString()
                }
            }

            if (clean.length >= 4 && clean.length % 4 == 0) {
                val zeroHighCount = (clean.indices step 4).count { clean[it] == '0' && clean[it + 1] == '0' }
                if (zeroHighCount * 2 >= clean.length / 4) {
                    return decodeUtf16BeHex(clean)
                }
            }

            val out = StringBuilder()
            val evenLen = clean.length - (clean.length % 2)
            for (i in 0 until evenLen step 2) {
                val byteVal = clean.substring(i, i + 2).toIntOrNull(16) ?: continue
                if (byteVal >= 32 || byteVal == 9 || byteVal == 10) {
                    out.append(winAnsiByteToChar(byteVal))
                }
            }
            return out.toString()
        }
    }

    private class ToUnicodeCmapContext(
        private val fontAliasToLookup: Map<String, ToUnicodeLookup>,
        private val fallbackLookup: ToUnicodeLookup
    ) {
        fun lookupForFont(fontAlias: String?): ToUnicodeLookup {
            if (!fontAlias.isNullOrBlank()) {
                fontAliasToLookup[fontAlias]?.let { return it }
            }
            return fallbackLookup
        }
    }

    private fun parseSingleCmapContent(content: String, targetMap: MutableMap<String, String>) {
        val bfCharRegex = Regex("<([0-9A-Fa-f\\s]+)>\\s*<([0-9A-Fa-f\\s]+)>")
        val bfRangeScalarRegex = Regex("<([0-9A-Fa-f\\s]+)>\\s*<([0-9A-Fa-f\\s]+)>\\s*<([0-9A-Fa-f\\s]+)>")
        val bfRangeArrayRegex = Regex("<([0-9A-Fa-f\\s]+)>\\s*<([0-9A-Fa-f\\s]+)>\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL)
        val hexTokenRegex = Regex("<([0-9A-Fa-f\\s]+)>")

        val bfCharBlocks = Regex("beginbfchar(.*?)endbfchar", RegexOption.DOT_MATCHES_ALL)
            .findAll(content)
        for (block in bfCharBlocks) {
            for (entry in bfCharRegex.findAll(block.groupValues[1])) {
                val src = entry.groupValues[1].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val dst = decodeUtf16BeHex(entry.groupValues[2].filter { !it.isWhitespace() }.uppercase(Locale.US))
                if (src.isNotEmpty() && dst.isNotEmpty()) targetMap[src] = dst
            }
        }

        val bfRangeBlocks = Regex("beginbfrange(.*?)endbfrange", RegexOption.DOT_MATCHES_ALL)
            .findAll(content)
        for (block in bfRangeBlocks) {
            val body = block.groupValues[1]
            for (entry in bfRangeArrayRegex.findAll(body)) {
                val startHex = entry.groupValues[1].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val endHex = entry.groupValues[2].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val start = startHex.toIntOrNull(16) ?: continue
                val end = endHex.toIntOrNull(16) ?: continue
                val dstTokens = hexTokenRegex.findAll(entry.groupValues[3])
                    .map { it.groupValues[1].filter { ch -> !ch.isWhitespace() }.uppercase(Locale.US) }
                    .toList()
                val count = minOf((end - start).coerceIn(0, 512), dstTokens.size - 1)
                for (offset in 0..count) {
                    val key = (start + offset).toString(16).uppercase(Locale.US).padStart(startHex.length, '0')
                    val dst = decodeUtf16BeHex(dstTokens[offset])
                    if (dst.isNotEmpty()) targetMap[key] = dst
                }
            }
            for (entry in bfRangeScalarRegex.findAll(body)) {
                val startHex = entry.groupValues[1].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val endHex = entry.groupValues[2].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val dstStartHex = entry.groupValues[3].filter { !it.isWhitespace() }.uppercase(Locale.US)
                val start = startHex.toIntOrNull(16) ?: continue
                val end = endHex.toIntOrNull(16) ?: continue
                val dstStart = dstStartHex.toIntOrNull(16) ?: continue
                val count = (end - start).coerceIn(0, 512)
                for (offset in 0..count) {
                    val key = (start + offset).toString(16)
                        .uppercase(Locale.US)
                        .padStart(startHex.length, '0')
                    val ch = (dstStart + offset).toChar()
                    targetMap[key] = ch.toString()
                }
            }
        }
    }

    private fun buildToUnicodeCmapContext(
        pdfBytes: ByteArray,
        chunks: List<PdfStreamChunk>
    ): ToUnicodeCmapContext {
        val globalMap = hashMapOf<String, String>()
        val cmapByObjNum = hashMapOf<Int, ToUnicodeLookup>()

        for (chunk in chunks) {
            val content = String(chunk.payloadBytes, Charsets.ISO_8859_1)
            if (!content.contains("beginbfchar") && !content.contains("beginbfrange")) continue
            val localMap = hashMapOf<String, String>()
            parseSingleCmapContent(content, localMap)
            if (localMap.isNotEmpty()) {
                globalMap.putAll(localMap)
                if (chunk.objNum != null) {
                    cmapByObjNum[chunk.objNum] = ToUnicodeLookup(localMap)
                }
            }
        }

        val fontAliasToLookup = hashMapOf<String, ToUnicodeLookup>()
        if (cmapByObjNum.isNotEmpty()) {
            val rawLatin = String(pdfBytes, Charsets.ISO_8859_1)
            val fontObjToCmap = hashMapOf<Int, ToUnicodeLookup>()

            val objRegex = Regex("(\\d+)\\s+\\d+\\s+obj\\b(.*?)(?:stream\\r?\\n|endobj\\b)", RegexOption.DOT_MATCHES_ALL)
            val toUnicodeRefRegex = Regex("/ToUnicode\\s+(\\d+)\\s+0\\s+R")
            for (match in objRegex.findAll(rawLatin)) {
                val objNum = match.groupValues[1].toIntOrNull() ?: continue
                val body = match.groupValues[2]
                val cmapRef = toUnicodeRefRegex.find(body)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (cmapRef != null) {
                    cmapByObjNum[cmapRef]?.let { fontObjToCmap[objNum] = it }
                }
            }

            if (fontObjToCmap.isNotEmpty()) {
                val fontDictBlockRegex = Regex("/Font\\s*<<(.*?)>>", RegexOption.DOT_MATCHES_ALL)
                val fontEntryRegex = Regex("/([A-Za-z0-9_+.-]+)\\s+(\\d+)\\s+0\\s+R")
                for (dictMatch in fontDictBlockRegex.findAll(rawLatin)) {
                    for (entry in fontEntryRegex.findAll(dictMatch.groupValues[1])) {
                        val alias = entry.groupValues[1]
                        val fontObjNum = entry.groupValues[2].toIntOrNull() ?: continue
                        val lookup = fontObjToCmap[fontObjNum] ?: continue
                        fontAliasToLookup.putIfAbsent(alias, lookup)
                    }
                }
            }
        }

        return ToUnicodeCmapContext(
            fontAliasToLookup = fontAliasToLookup,
            fallbackLookup = ToUnicodeLookup(globalMap)
        )
    }

    private fun decodeUtf16BeHex(hex: String): String {
        val clean = hex.filter { !it.isWhitespace() }
        if (clean.length < 2) return ""
        val sb = StringBuilder()
        var i = 0
        while (i + 3 < clean.length) {
            val code = clean.substring(i, i + 4).toIntOrNull(16) ?: 0
            if (code >= 32 || code == 9 || code == 10) {
                sb.append(code.toChar())
            }
            i += 4
        }
        return sb.toString()
    }

    private fun extractLinesFromStreams(
        chunks: List<PdfStreamChunk>,
        cmapContext: ToUnicodeCmapContext
    ): List<String> {
        val allLines = mutableListOf<String>()

        for (chunk in chunks) {
            val text = String(chunk.payloadBytes, Charsets.ISO_8859_1)
            if (text.contains("begincmap", ignoreCase = true)) continue
            if (!text.contains("Tj") && !text.contains("TJ")) continue

            val btBlocks = Regex("\\bBT\\b(.*?)\\bET\\b", RegexOption.DOT_MATCHES_ALL)
                .findAll(text)
                .map { it.groupValues[1] }
                .toList()
            val blocksToScan = btBlocks.ifEmpty { listOf(text) }

            for (block in blocksToScan) {
                val currentLine = StringBuilder()
                var lastY: Float? = null
                var curY = 0f
                var lastNameToken: String? = null
                var currentToUnicode = cmapContext.lookupForFont(null)

                var i = 0
                val len = block.length
                val numberStack = ArrayDeque<Float>()

                fun flushLine() {
                    val trimmed = currentLine.toString()
                        .replace(Regex("[ \\t\\u00A0]+"), " ")
                        .trim()
                    if (trimmed.isNotEmpty()) {
                        allLines.add(trimmed)
                    }
                    currentLine.setLength(0)
                }

                while (i < len) {
                    val ch = block[i]
                    when {
                        ch.isWhitespace() -> i++
                        ch == '%' -> {
                            while (i < len && block[i] != '\n' && block[i] != '\r') i++
                        }
                        ch == '/' -> {
                            val start = i + 1
                            var end = start
                            while (end < len && !block[end].isWhitespace() && block[end] !in "()<>[]/%") {
                                end++
                            }
                            lastNameToken = block.substring(start, end)
                            i = end
                        }
                        ch == '(' -> {
                            val (literal, nextIdx) = readPdfLiteralString(block, i)
                            i = nextIdx
                            val upcoming = peekNextOperator(block, i)
                            if (upcoming == "Tj" || upcoming == "'" || upcoming == "\"") {
                                if (upcoming == "'" || upcoming == "\"") {
                                    flushLine()
                                }
                                currentLine.append(literal)
                            }
                        }
                        ch == '<' -> {
                            if (i + 1 < len && block[i + 1] == '<') {
                                i += 2
                            } else {
                                val (hexRaw, nextIdx) = readPdfHexString(block, i)
                                i = nextIdx
                                val upcoming = peekNextOperator(block, i)
                                if (upcoming == "Tj" || upcoming == "'" || upcoming == "\"") {
                                    if (upcoming == "'" || upcoming == "\"") {
                                        flushLine()
                                    }
                                    currentLine.append(currentToUnicode.decodeHexString(hexRaw))
                                }
                            }
                        }
                        ch == '[' -> {
                            val (arrayText, nextIdx) = readPdfTjArray(block, i, currentToUnicode)
                            i = nextIdx
                            val upcoming = peekNextOperator(block, i)
                            if (upcoming == "TJ") {
                                currentLine.append(arrayText)
                            }
                        }
                        ch.isDigit() || ch == '-' || ch == '+' || ch == '.' -> {
                            val start = i
                            i++
                            while (i < len && (block[i].isDigit() || block[i] == '.')) i++
                            block.substring(start, i).toFloatOrNull()?.let { num ->
                                if (numberStack.size >= 8) numberStack.removeFirst()
                                numberStack.addLast(num)
                            }
                        }
                        ch.isLetter() || ch == '*' || ch == '\'' || ch == '"' -> {
                            val start = i
                            i++
                            while (i < len && (block[i].isLetterOrDigit() || block[i] == '*')) i++
                            val op = block.substring(start, i)
                            when (op) {
                                "Tf" -> {
                                    currentToUnicode = cmapContext.lookupForFont(lastNameToken)
                                    numberStack.clear()
                                }
                                "Td", "TD" -> {
                                    val ty = numberStack.removeLastOrNull()
                                    val tx = numberStack.removeLastOrNull()
                                    if (ty != null) {
                                        curY += ty
                                        if (kotlin.math.abs(ty) > 2.5f) {
                                            flushLine()
                                        } else if (tx != null && kotlin.math.abs(tx) > 4f && currentLine.isNotEmpty() && !currentLine.last().isWhitespace()) {
                                            currentLine.append(' ')
                                        }
                                        lastY = curY
                                    }
                                    numberStack.clear()
                                }
                                "Tm" -> {
                                    val newY = numberStack.removeLastOrNull()
                                    val newX = numberStack.removeLastOrNull()
                                    if (newY != null) {
                                        val prev = lastY
                                        curY = newY
                                        if (prev != null && kotlin.math.abs(curY - prev) > 2.5f) {
                                            flushLine()
                                        } else if (newX != null && currentLine.isNotEmpty() && !currentLine.last().isWhitespace()) {
                                            currentLine.append(' ')
                                        }
                                        lastY = curY
                                    }
                                    numberStack.clear()
                                }
                                "T*" -> {
                                    flushLine()
                                    numberStack.clear()
                                }
                                else -> numberStack.clear()
                            }
                        }
                        else -> i++
                    }
                }
                flushLine()
            }
        }
        return allLines
    }

    private fun peekNextOperator(source: String, startIndex: Int): String {
        var i = startIndex
        while (i < source.length && source[i].isWhitespace()) i++
        if (i >= source.length) return ""
        val start = i
        while (i < source.length && !source[i].isWhitespace() && source[i] !in "()<>[]/%") {
            i++
        }
        return source.substring(start, i)
    }

    private fun readPdfLiteralString(source: String, openParenIndex: Int): Pair<String, Int> {
        val rawBytes = ByteArrayOutputStream()
        var i = openParenIndex + 1
        var depth = 1
        val len = source.length
        while (i < len && depth > 0) {
            val c = source[i]
            when (c) {
                '\\' -> {
                    i++
                    if (i >= len) break
                    val esc = source[i]
                    when (esc) {
                        'n' -> rawBytes.write('\n'.code)
                        'r' -> rawBytes.write('\r'.code)
                        't' -> rawBytes.write('\t'.code)
                        'b' -> rawBytes.write('\b'.code)
                        'f' -> rawBytes.write(0x0C)
                        '(', ')', '\\' -> rawBytes.write(esc.code)
                        in '0'..'7' -> {
                            val octStart = i
                            var octEnd = i + 1
                            while (octEnd < len && octEnd - octStart < 3 && source[octEnd] in '0'..'7') {
                                octEnd++
                            }
                            val code = source.substring(octStart, octEnd).toIntOrNull(8) ?: 0
                            rawBytes.write(code and 0xFF)
                            i = octEnd - 1
                        }
                        '\r' -> {
                            if (i + 1 < len && source[i + 1] == '\n') i++
                        }
                        '\n' -> { /* line continuation */ }
                        else -> rawBytes.write(esc.code and 0xFF)
                    }
                }
                '(' -> {
                    depth++
                    rawBytes.write('('.code)
                }
                ')' -> {
                    depth--
                    if (depth > 0) rawBytes.write(')'.code)
                }
                else -> rawBytes.write(c.code and 0xFF)
            }
            i++
        }
        val bytes = rawBytes.toByteArray()
        val decoded = if (bytes.size >= 4 && (bytes[0].toInt() and 0xFF) == 0xFE && (bytes[1].toInt() and 0xFF) == 0xFF) {
            String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        } else {
            val sb = StringBuilder(bytes.size)
            for (b in bytes) {
                sb.append(winAnsiByteToChar(b.toInt() and 0xFF))
            }
            sb.toString()
        }
        return decoded to i
    }

    private fun readPdfHexString(source: String, openAngleIndex: Int): Pair<String, Int> {
        val closeIdx = source.indexOf('>', openAngleIndex + 1)
        if (closeIdx == -1) return "" to source.length
        return source.substring(openAngleIndex + 1, closeIdx) to (closeIdx + 1)
    }

    private fun readPdfTjArray(
        source: String,
        openBracketIndex: Int,
        toUnicode: ToUnicodeLookup
    ): Pair<String, Int> {
        val sb = StringBuilder()
        var i = openBracketIndex + 1
        val len = source.length
        while (i < len) {
            val ch = source[i]
            when {
                ch == ']' -> {
                    i++
                    break
                }
                ch.isWhitespace() -> i++
                ch == '(' -> {
                    val (lit, nextIdx) = readPdfLiteralString(source, i)
                    sb.append(lit)
                    i = nextIdx
                }
                ch == '<' -> {
                    val (hex, nextIdx) = readPdfHexString(source, i)
                    sb.append(toUnicode.decodeHexString(hex))
                    i = nextIdx
                }
                ch == '-' || ch.isDigit() -> {
                    val start = i
                    i++
                    while (i < len && (source[i].isDigit() || source[i] == '.')) i++
                    val adjustment = source.substring(start, i).toFloatOrNull() ?: 0f
                    if (adjustment <= -140f && sb.isNotEmpty() && !sb.last().isWhitespace()) {
                        sb.append(' ')
                    }
                }
                else -> i++
            }
        }
        return sb.toString() to i
    }

    private fun winAnsiByteToChar(b: Int): Char {
        return when (b) {
            0x80 -> '\u20AC'
            0x82 -> '\u201A'
            0x83 -> '\u0192'
            0x84 -> '\u201E'
            0x85 -> '\u2026'
            0x88 -> '\u02C6'
            0x89 -> '\u2030'
            0x8A -> '\u0160'
            0x8B -> '\u2039'
            0x8C -> '\u0152'
            0x91 -> '\u2018'
            0x92 -> '\u2019'
            0x93 -> '\u201C'
            0x94 -> '\u201D'
            0x95 -> '\u2022'
            0x96 -> '\u2013'
            0x97 -> '\u2014'
            0x98 -> '\u02DC'
            0x99 -> '\u2122'
            0x9A -> '\u0161'
            0x9B -> '\u203A'
            0x9C -> '\u0153'
            0x9F -> '\u0178'
            else -> b.toChar()
        }
    }

    // ---------------------------------------------------------
    // Metadata & Student Extraction
    // ---------------------------------------------------------

    private data class ExtractedPdfMetadata(
        val className: String,
        val level: String,
        val academicYear: String,
        val joinCode: String
    )

    private fun extractClassMetadata(
        lines: List<String>,
        qrResults: List<QrScanResult>,
        sourceFileName: String
    ): ExtractedPdfMetadata {
        val qrJoinCode = qrResults
            .map { it.classToken.trim() }
            .firstOrNull { VALID_JOIN_CODE_REGEX.matches(it) }
            .orEmpty()

        val textJoinCode = lines.firstNotNullOfOrNull { line ->
            val explicit = Regex(
                "(?:Code\\s*classe|Class\\s*code|Code\\s*QR|رمز\\s*القسم)\\s*[:：]\\s*([A-Za-z0-9_-]{4,64})",
                RegexOption.IGNORE_CASE
            ).find(line)?.groupValues?.getOrNull(1)
            val bioterre = Regex("BIOTERRE:([A-Za-z0-9_-]{4,64})", RegexOption.IGNORE_CASE)
                .find(line)?.groupValues?.getOrNull(1)
            (explicit ?: bioterre)?.trim()
        }.orEmpty()

        val joinCode = qrJoinCode.ifBlank { textJoinCode }

        var className = ""
        var level = ""
        var academicYear = ""

        for (line in lines.take(40)) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            if (academicYear.isBlank()) {
                ACADEMIC_YEAR_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { yr ->
                    academicYear = yr.replace(Regex("\\s*[-/]\\s*"), "-")
                }
            }

            // BioTerre header: "BioTerre SVT — 2ème Bac SVT A"
            if (className.isBlank()) {
                val dashMatch = Regex("^BioTerre(?:\\s+SVT)?\\s*[—–-]\\s*(.+)$", RegexOption.IGNORE_CASE)
                    .find(trimmed)
                if (dashMatch != null) {
                    val candidate = dashMatch.groupValues[1].trim()
                    if (candidate.length >= 2) className = candidate
                }
            }

            // Card header: "Classe : 2Bac A (2ème Bac SVT)" / "Class: ..." / "القسم: ..."
            val cardClassMatch = Regex(
                "^(?:Classe|Class|Section|القسم)\\s*[:：]\\s*(.+?)(?:\\s*\\(([^)]+)\\))?$",
                RegexOption.IGNORE_CASE
            ).find(trimmed)
            if (cardClassMatch != null) {
                val cls = cardClassMatch.groupValues[1].trim()
                val lvl = cardClassMatch.groupValues.getOrNull(2).orEmpty().trim()
                if (className.isBlank() && cls.length >= 2) className = cls
                if (level.isBlank() && lvl.length >= 2) level = lvl
            }

            // Subheader: "2ème Bac SVT • 2025-2026 • Page 1/5"
            if (level.isBlank() && (trimmed.contains("•") || trimmed.contains("Page "))) {
                val firstPart = trimmed.substringBefore("•").trim()
                if (firstPart.isNotBlank() &&
                    !ACADEMIC_YEAR_REGEX.containsMatchIn(firstPart) &&
                    !firstPart.startsWith("Page", ignoreCase = true) &&
                    firstPart.length in 2..48
                ) {
                    level = firstPart
                }
            }

            // Explicit Niveau / Level label
            if (level.isBlank()) {
                Regex("^(?:Niveau|Level|المستوى)\\s*[:：]\\s*(.+)$", RegexOption.IGNORE_CASE)
                    .find(trimmed)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.length >= 2 }?.let {
                        level = it
                    }
            }
        }

        if (className.isBlank()) {
            className = cleanClassNameFromFileName(sourceFileName)
        }
        if (level.isBlank()) {
            level = inferLevelFromText(className, lines)
        }
        if (academicYear.isBlank()) {
            academicYear = "2026-2027"
        }

        return ExtractedPdfMetadata(
            className = className.take(100),
            level = level.take(50),
            academicYear = academicYear.take(30),
            joinCode = joinCode.take(64)
        )
    }

    private fun cleanClassNameFromFileName(fileName: String): String {
        val stem = fileName.substringAfterLast('/')
            .substringBeforeLast('.')
            .replace(Regex("^BioTerre_", RegexOption.IGNORE_CASE), "")
            .replace(Regex("_Acces_Eleves$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("[_-]+"), " ")
            .trim()
        return if (stem.length >= 2) stem else "Classe SVT"
    }

    private fun inferLevelFromText(className: String, lines: List<String>): String {
        val sample = (listOf(className) + lines.take(25)).joinToString(" ")
        return when {
            Regex("2\\s*(?:e|ème|eme)?\\s*bac", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "2ème Bac SVT"
            Regex("1\\s*(?:e|ère|ere)?\\s*bac", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "1ère Bac SVT"
            Regex("tronc\\s*commun|tcs|tc\\b", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "Tronc Commun"
            Regex("3\\s*(?:e|ème|eme)?\\s*ac|3ac", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "3ème AC"
            Regex("2\\s*(?:e|ème|eme)?\\s*ac|2ac", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "2ème AC"
            Regex("1\\s*(?:e|ère|ere)?\\s*ac|1ac", RegexOption.IGNORE_CASE).containsMatchIn(sample) -> "1ère AC"
            else -> "2ème Bac SVT"
        }
    }

    private fun extractStudentsFromCredentialCards(
        lines: List<String>,
        detectedJoinCode: String
    ): List<ImportedStudentRow> {
        val hasMassarLabel = lines.any { line ->
            val norm = normalizeText(line)
            norm.contains("massar") || norm.contains("identifiant") || norm.contains("motdepasse") ||
                norm.contains("provisionalpassword") || norm.contains("رقممسار")
        }
        if (!hasMassarLabel) return emptyList()

        val results = mutableListOf<ImportedStudentRow>()
        val seenMassar = linkedSetOf<String>()

        var currentName = ""
        var currentMassar = ""
        var currentPassword = ""
        var expectingMassarNext = false
        var expectingPasswordNext = false
        var expectingNameNext = false

        fun flushCard() {
            val cleanMassar = AuthSessionDraft.normalizeMassar(currentMassar)
            val cleanName = cleanStudentName(currentName)
            val cleanPass = currentPassword.trim().takeIf { it.length >= 6 }.orEmpty()
            if (cleanMassar.length >= 4 && cleanName.length >= 2 && seenMassar.add(cleanMassar)) {
                results.add(
                    ImportedStudentRow(
                        fullName = cleanName,
                        massarNumber = cleanMassar,
                        generatedMassar = false,
                        provisionalPassword = cleanPass
                    )
                )
            }
            currentName = ""
            currentMassar = ""
            currentPassword = ""
            expectingMassarNext = false
            expectingPasswordNext = false
            expectingNameNext = false
        }

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            val norm = normalizeText(line)

            if (isGlobalHeaderOrFooterLine(line, norm)) {
                continue
            }

            // Card boundary markers
            if (Regex("^(?:Classe|Class|القسم)\\s*[:：]", RegexOption.IGNORE_CASE).containsMatchIn(line)) {
                if (currentMassar.isNotBlank() && currentName.isNotBlank()) {
                    flushCard()
                }
                expectingMassarNext = false
                expectingPasswordNext = false
                expectingNameNext = true
                continue
            }

            if (Regex("^(?:Code\\s*classe|Class\\s*code|رمز\\s*القسم)\\s*[:：]", RegexOption.IGNORE_CASE).containsMatchIn(line) ||
                norm.contains("scannezceqr") || norm.contains("scanthisqr")
            ) {
                if (currentMassar.isNotBlank()) {
                    flushCard()
                }
                continue
            }

            if (expectingMassarNext) {
                val candidate = extractMassarFromLine(line, detectedJoinCode)
                    ?: AuthSessionDraft.normalizeMassar(line).takeIf { it.length in 4..20 }
                if (!candidate.isNullOrBlank()) {
                    currentMassar = candidate
                    expectingMassarNext = false
                    continue
                }
            }

            if (expectingPasswordNext) {
                val passToken = extractPasswordCandidate(line)
                if (passToken.isNotBlank()) {
                    currentPassword = passToken
                    expectingPasswordNext = false
                    continue
                }
            }

            if (norm.contains("massar") || norm.contains("identifiant") || norm.contains("username") || norm.contains("رقممسار")) {
                val afterColon = line.substringAfter(':', "").substringAfter('：', "").trim()
                val inlineMassar = extractMassarFromLine(afterColon.ifBlank { line }, detectedJoinCode)
                if (!inlineMassar.isNullOrBlank()) {
                    currentMassar = inlineMassar
                    expectingMassarNext = false
                } else {
                    expectingMassarNext = true
                }
                continue
            }

            if (norm.contains("motdepasse") || norm.contains("provisionalpassword") ||
                norm.contains("passeprovisoire") || norm.contains("كلمةالمرور")
            ) {
                val afterColon = line.substringAfter(':', "").substringAfter('：', "").trim()
                val inlinePass = extractPasswordCandidate(afterColon)
                if (inlinePass.isNotBlank()) {
                    currentPassword = inlinePass
                    expectingPasswordNext = false
                } else {
                    expectingPasswordNext = true
                }
                continue
            }

            val explicitNameMatch = Regex(
                "^(?:Nom\\s*(?:complet)?|Élève|Eleve|Étudiant|Etudiant|Student|Full\\s*name|الاسم(?:\\s*الكامل)?)\\s*[:：]\\s*(.+)$",
                RegexOption.IGNORE_CASE
            ).find(line)
            if (explicitNameMatch != null) {
                if (currentMassar.isNotBlank() && currentName.isNotBlank()) {
                    flushCard()
                }
                currentName = explicitNameMatch.groupValues[1].trim()
                expectingNameNext = false
                continue
            }

            // Otherwise, if this line looks like a student's full name (no digits, not a label)
            val cleaned = cleanStudentName(line)
            if (cleaned.length >= 2 && looksLikeStudentName(cleaned) &&
                !isLikelyPassword(cleaned) && !cleaned.equals(detectedJoinCode, ignoreCase = true)
            ) {
                if (currentMassar.isNotBlank() && currentName.isNotBlank()) {
                    flushCard()
                }
                if (currentName.isBlank() || expectingNameNext) {
                    currentName = cleaned
                    expectingNameNext = false
                }
            }
        }
        flushCard()
        return results
    }

    private fun extractStudentsFromGeneralLines(
        lines: List<String>,
        detectedJoinCode: String
    ): List<ImportedStudentRow> {
        val results = mutableListOf<ImportedStudentRow>()
        val seenMassar = linkedSetOf<String>()
        var autoSeq = 1
        var sawTableHeader = false

        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty()) {
                i++
                continue
            }
            val norm = normalizeText(line)
            if (isTableHeaderLine(norm)) {
                sawTableHeader = true
                i++
                continue
            }
            if (isGlobalHeaderOrFooterLine(line, norm)) {
                i++
                continue
            }

            val massar = extractMassarFromLine(line, detectedJoinCode)
            if (!massar.isNullOrBlank()) {
                var pass = ""
                var nameCandidate = line
                    .replace(Regex("(?i)\\b${Regex.escape(massar)}\\b"), " ")
                    .replace(Regex("^\\d{1,3}\\s*[.)-]?\\s*"), "")
                    .trim()

                // Check if another token on the same line is a provisional password
                val tokens = nameCandidate.split(Regex("\\s+")).filter { it.isNotBlank() }
                val filteredTokens = mutableListOf<String>()
                for (tok in tokens) {
                    if (pass.isBlank() && isLikelyPassword(tok)) {
                        pass = tok
                    } else if (!ACADEMIC_YEAR_REGEX.matches(tok) && !tok.equals(detectedJoinCode, ignoreCase = true)) {
                        filteredTokens.add(tok)
                    }
                }
                nameCandidate = cleanStudentName(filteredTokens.joinToString(" "))

                // If line only contained Massar, check adjacent lines for the name
                if (nameCandidate.length < 2 && i > 0) {
                    val prev = cleanStudentName(lines[i - 1])
                    if (looksLikeStudentName(prev) && !isGlobalHeaderOrFooterLine(lines[i - 1], normalizeText(lines[i - 1]))) {
                        nameCandidate = prev
                    }
                }
                if (nameCandidate.length < 2 && i + 1 < lines.size) {
                    val next = cleanStudentName(lines[i + 1])
                    if (looksLikeStudentName(next) && !isGlobalHeaderOrFooterLine(lines[i + 1], normalizeText(lines[i + 1]))) {
                        nameCandidate = next
                        i++
                    }
                }

                if (nameCandidate.length >= 2 && seenMassar.add(massar)) {
                    results.add(
                        ImportedStudentRow(
                            fullName = nameCandidate,
                            massarNumber = massar,
                            generatedMassar = false,
                            provisionalPassword = pass
                        )
                    )
                }
                i++
                continue
            }

            // Fallback: numbered row ("1. Salma El Amrani") or table row after explicit header
            val numberedMatch = Regex("^\\d{1,3}\\s*[.)-:]\\s*(.+)$").find(line)
            val candidateName = when {
                numberedMatch != null -> cleanStudentName(numberedMatch.groupValues[1])
                sawTableHeader && looksLikeStudentName(cleanStudentName(line)) -> cleanStudentName(line)
                else -> ""
            }
            if (candidateName.length >= 3 && looksLikeStudentName(candidateName)) {
                val slug = normalizeText(candidateName).uppercase(Locale.US).take(4).ifBlank { "ELV" }
                val generatedId = "M$slug${autoSeq.toString().padStart(3, '0')}"
                autoSeq++
                if (seenMassar.add(generatedId)) {
                    results.add(
                        ImportedStudentRow(
                            fullName = candidateName,
                            massarNumber = generatedId,
                            generatedMassar = true
                        )
                    )
                }
            }
            i++
        }
        return results
    }

    private fun mergeTextAndQrStudents(
        textStudents: List<ImportedStudentRow>,
        qrResults: List<QrScanResult>
    ): List<ImportedStudentRow> {
        val byMassar = linkedMapOf<String, ImportedStudentRow>()
        textStudents.forEach { row ->
            val key = AuthSessionDraft.normalizeMassar(row.massarNumber)
            if (key.length >= 2) {
                byMassar.putIfAbsent(key, row.copy(massarNumber = key))
            }
        }
        qrResults.forEach { qr ->
            val cleanMassar = qr.massarNumber?.let(AuthSessionDraft::normalizeMassar).orEmpty()
            if (cleanMassar.length >= 4 && !byMassar.containsKey(cleanMassar)) {
                byMassar[cleanMassar] = ImportedStudentRow(
                    fullName = "Élève $cleanMassar",
                    massarNumber = cleanMassar,
                    generatedMassar = false
                )
            }
        }
        return byMassar.values.toList()
    }

    private fun extractMassarFromLine(line: String, detectedJoinCode: String): String? {
        val strict = STRICT_MASSAR_REGEX.findAll(line)
            .map { AuthSessionDraft.normalizeMassar(it.groupValues[1]) }
            .firstOrNull { isValidMassarCandidate(it, detectedJoinCode) }
        if (strict != null) return strict

        return GENERAL_MASSAR_REGEX.findAll(line)
            .map { AuthSessionDraft.normalizeMassar(it.groupValues[1]) }
            .firstOrNull { candidate ->
                candidate.any { it.isDigit() } &&
                    isValidMassarCandidate(candidate, detectedJoinCode) &&
                    !candidate.startsWith("SVT", ignoreCase = true)
            }
    }

    private fun isValidMassarCandidate(candidate: String, detectedJoinCode: String): Boolean {
        if (candidate.length !in 4..20) return false
        if (detectedJoinCode.isNotBlank() && candidate.equals(AuthSessionDraft.normalizeMassar(detectedJoinCode), ignoreCase = true)) {
            return false
        }
        if (candidate.startsWith("BIOTERRE", ignoreCase = true)) return false
        if (candidate.startsWith("SVT-", ignoreCase = true)) return false
        if (Regex("^20\\d{2}20\\d{2}$").matches(candidate)) return false
        return true
    }

    private fun extractPasswordCandidate(raw: String): String {
        val token = raw.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        return if (token.length in 6..40 && !token.contains(':')) token else ""
    }

    private fun isLikelyPassword(token: String): Boolean {
        if (token.length !in 6..32) return false
        val hasLetter = token.any { it.isLetter() }
        val hasDigit = token.any { it.isDigit() }
        return hasLetter && hasDigit && token.startsWith("Svt")
    }

    private fun isGlobalHeaderOrFooterLine(line: String, norm: String): Boolean {
        return line.startsWith("BioTerre", ignoreCase = true) ||
            Regex("^Page\\s+\\d+\\s*/\\s*\\d+", RegexOption.IGNORE_CASE).containsMatchIn(line) ||
            line.contains("• Page ", ignoreCase = true) ||
            ACADEMIC_YEAR_REGEX.matches(line.trim()) ||
            norm.startsWith("bioterre") ||
            norm.startsWith("scannezceqr") ||
            norm.startsWith("scanthisqr") ||
            norm.startsWith("liste") && norm.contains("eleve") ||
            norm.startsWith("ministere") ||
            norm.startsWith("academie") ||
            norm.startsWith("direction") ||
            norm.startsWith("anneescolaire")
    }

    private fun isTableHeaderLine(norm: String): Boolean {
        return norm.contains("nomcomplet") ||
            norm.contains("codemassar") ||
            norm.contains("nomprenom") ||
            norm.contains("fullname") ||
            norm == "massar" ||
            norm == "nom" ||
            norm == "eleve" ||
            norm == "eleves"
    }

    private fun looksLikeStudentName(text: String): Boolean {
        if (text.length < 3) return false
        if (text.any { it.isDigit() }) return false
        if (text.contains('@') || text.contains("http", ignoreCase = true)) return false
        val letterCount = text.count { it.isLetter() }
        if (letterCount < 3) return false
        val norm = normalizeText(text)
        if (isGlobalHeaderOrFooterLine(text, norm) || isTableHeaderLine(norm)) return false
        return text.trim().split(Regex("\\s+")).size in 1..6
    }

    private fun cleanStudentName(raw: String): String {
        return raw
            .replace(Regex("^\\d{1,3}\\s*[.)-]+\\s*"), "")
            .replace(Regex("[|;]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(100)
    }

    private fun normalizeText(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.US), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .replace(Regex("[\\s_°:'\"()\\[\\]/.-]+"), "")
    }
}
