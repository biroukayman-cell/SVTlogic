package com.example.core

import android.content.Context
import android.net.Uri
import org.xml.sax.Attributes
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.xml.parsers.SAXParser
import javax.xml.parsers.SAXParserFactory
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.math.pow

data class ImportedStudentRow(
    val fullName: String,
    val massarNumber: String,
    val generatedMassar: Boolean = false,
    val provisionalPassword: String = ""
)

sealed class ExcelParseResult {
    data class Success(val students: List<ImportedStudentRow>) : ExcelParseResult()
    data class Error(val reason: ExcelParseErrorReason) : ExcelParseResult()
}

enum class ExcelParseErrorReason {
    BINARY_XLS_UNSUPPORTED,
    EMPTY_OR_NO_STUDENTS,
    READ_FAILED
}

data class ParsedExcelSheet(
    val name: String,
    val rows: List<List<String>>
)

object ExcelRosterParser {

    private const val MAX_FILE_BYTES = 20 * 1024 * 1024
    private const val MAX_XML_ENTRY_BYTES = 16 * 1024 * 1024
    private const val MAX_ZIP_ENTRIES = 400

    fun readAllSheetsFromUri(context: Context, uri: Uri): Result<List<ParsedExcelSheet>> {
        return try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return Result.failure(IllegalStateException("Unable to open file stream"))
            stream.use { readAllSheetsFromStream(it) }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun readAllSheetsFromStream(inputStream: InputStream): Result<List<ParsedExcelSheet>> {
        return try {
            val bytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
                ?: return Result.failure(IllegalStateException("File exceeds size limit"))
            if (bytes.isEmpty()) {
                return Result.success(emptyList())
            }

            // Legacy OLE2 binary .xls (D0 CF 11 E0 A1 B1 1A E1)
            if (bytes.size >= 8 &&
                bytes[0] == 0xD0.toByte() &&
                bytes[1] == 0xCF.toByte() &&
                bytes[2] == 0x11.toByte() &&
                bytes[3] == 0xE0.toByte()
            ) {
                val workbookBytes = extractOle2WorkbookStream(bytes)
                    ?: return Result.failure(IllegalStateException("Unsupported binary XLS"))
                val outcome = parseBiffWorkbookSheets(workbookBytes)
                if (outcome.isEncrypted) {
                    return Result.failure(IllegalStateException("Encrypted XLS"))
                }
                return Result.success(
                    outcome.sheets.mapIndexed { idx, rows ->
                        ParsedExcelSheet(name = "Feuille ${idx + 1}", rows = rows)
                    }
                )
            }

            // PKZip magic bytes -> .xlsx
            if (bytes.size >= 4 &&
                bytes[0] == 0x50.toByte() &&
                bytes[1] == 0x4B.toByte() &&
                bytes[2] == 0x03.toByte() &&
                bytes[3] == 0x04.toByte()
            ) {
                val sheets = parseXlsxSheetsNamed(bytes)
                return Result.success(sheets)
            }

            val text = decodeTextBytes(bytes).removePrefix("\uFEFF")
            val trimmedLower = text.trimStart().lowercase(Locale.US)
            val rows = when {
                trimmedLower.contains("<workbook") || trimmedLower.contains("<ss:workbook") ->
                    parseSpreadsheetMl(text)
                trimmedLower.contains("<table") ||
                    trimmedLower.contains("<html") ||
                    trimmedLower.contains("<tr") ->
                    parseHtmlTable(text)
                else -> parseDelimitedText(text)
            }
            Result.success(listOf(ParsedExcelSheet(name = "Feuille 1", rows = rows)))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun parseUri(context: Context, uri: Uri): ExcelParseResult {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                parseStream(stream)
            } ?: ExcelParseResult.Error(ExcelParseErrorReason.READ_FAILED)
        } catch (_: Exception) {
            ExcelParseResult.Error(ExcelParseErrorReason.READ_FAILED)
        }
    }

    fun parseStream(inputStream: InputStream): ExcelParseResult {
        return try {
            val bytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
                ?: return ExcelParseResult.Error(ExcelParseErrorReason.READ_FAILED)
            if (bytes.isEmpty()) {
                return ExcelParseResult.Error(ExcelParseErrorReason.EMPTY_OR_NO_STUDENTS)
            }

            // Legacy OLE2 binary .xls (D0 CF 11 E0 A1 B1 1A E1)
            if (bytes.size >= 8 &&
                bytes[0] == 0xD0.toByte() &&
                bytes[1] == 0xCF.toByte() &&
                bytes[2] == 0x11.toByte() &&
                bytes[3] == 0xE0.toByte()
            ) {
                return parseBinaryXlsResult(bytes)
            }

            val sheetCandidates: List<SheetExtraction> = when {
                // PKZip magic bytes -> .xlsx
                bytes.size >= 4 &&
                    bytes[0] == 0x50.toByte() &&
                    bytes[1] == 0x4B.toByte() &&
                    bytes[2] == 0x03.toByte() &&
                    bytes[3] == 0x04.toByte() -> {
                    parseXlsxSheets(bytes).map { sheetRows -> extractStudentsFromGridDetailed(sheetRows) }
                }

                else -> {
                    val text = decodeTextBytes(bytes).removePrefix("\uFEFF")
                    val trimmedLower = text.trimStart().lowercase(Locale.US)
                    val rows = when {
                        trimmedLower.contains("<workbook") || trimmedLower.contains("<ss:workbook") ->
                            parseSpreadsheetMl(text)
                        trimmedLower.contains("<table") ||
                            trimmedLower.contains("<html") ||
                            trimmedLower.contains("<tr") ->
                            parseHtmlTable(text)
                        else -> parseDelimitedText(text)
                    }
                    listOf(extractStudentsFromGridDetailed(rows))
                }
            }

            val students = pickBestSheetStudents(sheetCandidates)
            if (students.isEmpty()) {
                ExcelParseResult.Error(ExcelParseErrorReason.EMPTY_OR_NO_STUDENTS)
            } else {
                ExcelParseResult.Success(students)
            }
        } catch (_: Exception) {
            ExcelParseResult.Error(ExcelParseErrorReason.READ_FAILED)
        }
    }

    private fun parseBinaryXlsResult(bytes: ByteArray): ExcelParseResult {
        val workbookBytes = try {
            extractOle2WorkbookStream(bytes)
        } catch (_: Exception) {
            null
        } ?: return ExcelParseResult.Error(ExcelParseErrorReason.BINARY_XLS_UNSUPPORTED)

        return try {
            val parseOutcome = parseBiffWorkbookSheets(workbookBytes)
            if (parseOutcome.isEncrypted) {
                return ExcelParseResult.Error(ExcelParseErrorReason.BINARY_XLS_UNSUPPORTED)
            }
            val students = pickBestSheetStudents(
                parseOutcome.sheets.map { sheetRows -> extractStudentsFromGridDetailed(sheetRows) }
            )
            if (students.isEmpty()) {
                ExcelParseResult.Error(ExcelParseErrorReason.EMPTY_OR_NO_STUDENTS)
            } else {
                ExcelParseResult.Success(students)
            }
        } catch (_: Exception) {
            ExcelParseResult.Error(ExcelParseErrorReason.BINARY_XLS_UNSUPPORTED)
        }
    }

    private data class SheetExtraction(
        val students: List<ImportedStudentRow>,
        val hasExplicitHeader: Boolean
    )

    private fun pickBestSheetStudents(candidates: List<SheetExtraction>): List<ImportedStudentRow> {
        return candidates
            .filter { it.students.isNotEmpty() }
            .maxByOrNull { candidate ->
                val headerScore = if (candidate.hasExplicitHeader) 1_000_000 else 0
                val realMassarScore = candidate.students.count { !it.generatedMassar } * 1_000
                headerScore + realMassarScore + candidate.students.size
            }
            ?.students
            .orEmpty()
    }

    private fun parseXlsxSheets(bytes: ByteArray): List<List<List<String>>> =
        parseXlsxSheetsNamed(bytes).map { it.rows }

    private fun parseXlsxSheetsNamed(bytes: ByteArray): List<ParsedExcelSheet> {
        var sharedStringsXml: ByteArray? = null
        var workbookXml: ByteArray? = null
        val sheetEntries = linkedMapOf<String, ByteArray>()

        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entryCount = 0
            var entry = zis.nextEntry
            while (entry != null && entryCount < MAX_ZIP_ENTRIES) {
                entryCount++
                val name = entry.name
                    .replace('\\', '/')
                    .trimStart('/')
                    .lowercase(Locale.US)
                if (!entry.isDirectory) {
                    when {
                        name == "xl/sharedstrings.xml" -> {
                            sharedStringsXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                                ?: throw IllegalStateException("XLSX sharedStrings exceeds size limit")
                        }
                        name == "xl/workbook.xml" -> {
                            workbookXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                        }
                        name.startsWith("xl/worksheets/") && name.endsWith(".xml") -> {
                            sheetEntries[name] = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                                ?: throw IllegalStateException("XLSX worksheet exceeds size limit")
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        if (sheetEntries.isEmpty()) return emptyList()

        val sheetNames = workbookXml?.let { parseWorkbookSheetNames(it) }.orEmpty()
        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        val orderedSheets = sheetEntries.entries.sortedWith(
            compareBy<Map.Entry<String, ByteArray>>(
                { extractTrailingNumber(it.key) ?: Int.MAX_VALUE },
                { it.key }
            )
        )
        return orderedSheets.mapIndexed { idx, (_, xmlBytes) ->
            ParsedExcelSheet(
                name = sheetNames.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: "Feuille ${idx + 1}",
                rows = parseWorksheetXml(xmlBytes, sharedStrings)
            )
        }
    }

    private fun parseWorkbookSheetNames(xmlBytes: ByteArray): List<String> {
        val names = mutableListOf<String>()
        runCatching {
            val parser = newSecureSaxParser()
            parser.parse(
                ByteArrayInputStream(xmlBytes),
                object : DefaultHandler() {
                    override fun startElement(
                        uri: String?,
                        localName: String?,
                        qName: String?,
                        attributes: Attributes?
                    ) {
                        if (localTag(qName ?: localName).equals("sheet", ignoreCase = true)) {
                            val name = attributes?.getValue("name")?.trim().orEmpty()
                            if (name.isNotEmpty()) names.add(name)
                        }
                    }
                }
            )
        }
        return names
    }

    private fun extractTrailingNumber(path: String): Int? {
        val fileName = path.substringAfterLast('/')
        val match = Regex("(\\d+)").find(fileName) ?: return null
        return match.groupValues[1].toIntOrNull()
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

    private fun newSecureSaxParser(): SAXParser {
        val factory = SAXParserFactory.newInstance().apply {
            isNamespaceAware = false
            isValidating = false
        }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        return factory.newSAXParser()
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = newSecureSaxParser()
        var inSi = false
        var inPhonetic = false
        var inText = false
        val currentSi = StringBuilder()

        parser.parse(
            ByteArrayInputStream(xmlBytes),
            object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    val tag = localTag(qName ?: localName)
                    when {
                        tag == "si" -> {
                            inSi = true
                            inPhonetic = false
                            inText = false
                            currentSi.setLength(0)
                        }
                        inSi && tag == "rPh" -> inPhonetic = true
                        inSi && !inPhonetic && tag == "t" -> inText = true
                    }
                }

                override fun characters(ch: CharArray?, start: Int, length: Int) {
                    if (ch != null && inSi && inText && !inPhonetic && length > 0) {
                        currentSi.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (localTag(qName ?: localName)) {
                        "t" -> inText = false
                        "rPh" -> inPhonetic = false
                        "si" -> {
                            strings.add(currentSi.toString().trim())
                            inSi = false
                            inPhonetic = false
                            inText = false
                        }
                    }
                }
            }
        )
        return strings
    }

    private fun parseWorksheetXml(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = newSecureSaxParser()

        var currentRow = mutableMapOf<Int, String>()
        var currentColIndex = -1
        var currentCellType = ""
        var inCell = false
        var inValue = false
        var inInlineText = false
        var inPhonetic = false
        val cellBuffer = StringBuilder()

        parser.parse(
            ByteArrayInputStream(xmlBytes),
            object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    when (localTag(qName ?: localName)) {
                        "row" -> {
                            currentRow = mutableMapOf()
                            currentColIndex = -1
                        }
                        "c" -> {
                            inCell = true
                            inPhonetic = false
                            inValue = false
                            inInlineText = false
                            val ref = attributes?.getValue("r")
                            currentColIndex = if (!ref.isNullOrBlank()) {
                                columnLettersToIndex(ref)
                            } else {
                                currentColIndex + 1
                            }
                            currentCellType = attributes?.getValue("t") ?: ""
                            cellBuffer.setLength(0)
                        }
                        "rPh" -> if (inCell) inPhonetic = true
                        "v" -> if (inCell && !inPhonetic) inValue = true
                        "t" -> if (inCell && !inPhonetic && currentCellType == "inlineStr") inInlineText = true
                    }
                }

                override fun characters(ch: CharArray?, start: Int, length: Int) {
                    if (ch != null && (inValue || inInlineText) && !inPhonetic && length > 0) {
                        cellBuffer.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (localTag(qName ?: localName)) {
                        "v" -> inValue = false
                        "t" -> inInlineText = false
                        "rPh" -> inPhonetic = false
                        "c" -> {
                            val raw = cellBuffer.toString().trim()
                            val value = if (currentCellType == "s") {
                                val idx = raw.toIntOrNull()
                                if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                            } else {
                                normalizeNumericString(raw)
                            }
                            if (currentColIndex >= 0 && value.isNotBlank()) {
                                currentRow[currentColIndex] = value
                            }
                            inCell = false
                            inPhonetic = false
                            inValue = false
                            inInlineText = false
                        }
                        "row" -> {
                            if (currentRow.isNotEmpty()) {
                                val maxCol = currentRow.keys.maxOrNull() ?: 0
                                val dense = MutableList(maxCol + 1) { idx -> currentRow[idx].orEmpty() }
                                rows.add(dense)
                            }
                        }
                    }
                }
            }
        )
        return rows
    }

    private fun parseSpreadsheetMl(xmlText: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = newSecureSaxParser()

        var currentRow = mutableListOf<String>()
        var inRow = false
        var inData = false
        val buffer = StringBuilder()

        parser.parse(
            ByteArrayInputStream(xmlText.toByteArray(Charsets.UTF_8)),
            object : DefaultHandler() {
                override fun startElement(
                    uri: String?,
                    localName: String?,
                    qName: String?,
                    attributes: Attributes?
                ) {
                    when (localTag(qName ?: localName).lowercase(Locale.US)) {
                        "row" -> {
                            inRow = true
                            currentRow = mutableListOf()
                        }
                        "cell" -> {
                            if (inRow) {
                                val ssIndex = attributes?.getValue("ss:Index")?.toIntOrNull()
                                    ?: attributes?.getValue("Index")?.toIntOrNull()
                                if (ssIndex != null && ssIndex >= 1) {
                                    while (currentRow.size < ssIndex - 1) {
                                        currentRow.add("")
                                    }
                                }
                            }
                        }
                        "data" -> {
                            if (inRow) {
                                inData = true
                                buffer.setLength(0)
                            }
                        }
                    }
                }

                override fun characters(ch: CharArray?, start: Int, length: Int) {
                    if (ch != null && inData && length > 0) {
                        buffer.append(ch, start, length)
                    }
                }

                override fun endElement(uri: String?, localName: String?, qName: String?) {
                    when (localTag(qName ?: localName).lowercase(Locale.US)) {
                        "data" -> {
                            if (inData) {
                                currentRow.add(buffer.toString().trim())
                                inData = false
                            }
                        }
                        "row" -> {
                            if (currentRow.any { it.isNotBlank() }) {
                                rows.add(currentRow)
                            }
                            inRow = false
                        }
                    }
                }
            }
        )
        return rows
    }

    private fun parseHtmlTable(html: String): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val trRegex = Regex("(?is)<tr[^>]*>(.*?)</tr>")
        val cellRegex = Regex("(?is)<t[dh]([^>]*)>(.*?)</t[dh]>")
        val colspanRegex = Regex("(?i)colspan\\s*=\\s*[\"']?(\\d+)")
        val tagStripRegex = Regex("(?is)<[^>]+>")
        for (trMatch in trRegex.findAll(html)) {
            val cells = mutableListOf<String>()
            for (m in cellRegex.findAll(trMatch.groupValues[1])) {
                val attrs = m.groupValues[1]
                val stripped = tagStripRegex.replace(m.groupValues[2], " ")
                val value = decodeHtmlEntities(stripped).replace(Regex("\\s+"), " ").trim()
                val colspan = colspanRegex.find(attrs)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 20) ?: 1
                cells.add(value)
                repeat(colspan - 1) { cells.add("") }
            }
            if (cells.any { it.isNotBlank() }) {
                rows.add(cells)
            }
        }
        return rows
    }

    private fun decodeHtmlEntities(input: String): String {
        var text = input
            .replace("&nbsp;", " ")
            .replace("&#160;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&rsquo;", "'")
            .replace("&lsquo;", "'")
            .replace("&eacute;", "é")
            .replace("&Eacute;", "É")
            .replace("&egrave;", "è")
            .replace("&Egrave;", "È")
            .replace("&ecirc;", "ê")
            .replace("&Ecirc;", "Ê")
            .replace("&agrave;", "à")
            .replace("&Agrave;", "À")
            .replace("&ccedil;", "ç")
            .replace("&Ccedil;", "Ç")
            .replace("&icirc;", "î")
            .replace("&ocirc;", "ô")
            .replace("&ucirc;", "û")
        text = Regex("&#(\\d+);").replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 1..0xFFFF) code.toChar().toString() else m.value
        }
        text = Regex("&#x([0-9A-Fa-f]+);").replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 1..0xFFFF) code.toChar().toString() else m.value
        }
        return text
    }

    private fun parseDelimitedText(text: String): List<List<String>> {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return emptyList()
        val sampleLines = lines.take(20)
        val semiCount = sampleLines.sumOf { it.count { c -> c == ';' } }
        val tabCount = sampleLines.sumOf { it.count { c -> c == '\t' } }
        val commaCount = sampleLines.sumOf { it.count { c -> c == ',' } }
        val delimiter = when {
            tabCount > semiCount && tabCount > commaCount && tabCount > 0 -> '\t'
            semiCount >= commaCount && semiCount > 0 -> ';'
            else -> ','
        }
        return lines.map { splitCsvLine(it, delimiter) }
    }

    private fun splitCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            if (ch == '"') {
                if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                    current.append('"')
                    i++
                } else {
                    inQuotes = !inQuotes
                }
            } else if (ch == delimiter && !inQuotes) {
                result.add(current.toString().trim())
                current.setLength(0)
            } else {
                current.append(ch)
            }
            i++
        }
        result.add(current.toString().trim())
        return result
    }

    private fun decodeTextBytes(bytes: ByteArray): String {
        if (bytes.size >= 3 &&
            bytes[0] == 0xEF.toByte() &&
            bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }

        // Strict UTF-8 first
        try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
        }

        val asciiPreview = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
            .lowercase(Locale.US)
        if (asciiPreview.contains("windows-1256") || asciiPreview.contains("iso-8859-6")) {
            return runCatching {
                String(bytes, Charset.forName("windows-1256"))
            }.getOrElse { String(bytes, Charsets.ISO_8859_1) }
        }

        // Heuristic for Arabic Windows-1256 ("ال" = 0xC7 0xE1) vs French Windows-1252
        var alDigramCount = 0
        for (i in 0 until bytes.size - 1) {
            if (bytes[i] == 0xC7.toByte() && bytes[i + 1] == 0xE1.toByte()) {
                alDigramCount++
                if (alDigramCount >= 2) break
            }
        }
        if (alDigramCount >= 2) {
            return runCatching {
                String(bytes, Charset.forName("windows-1256"))
            }.getOrElse { String(bytes, Charsets.ISO_8859_1) }
        }

        return runCatching {
            String(bytes, Charset.forName("windows-1252"))
        }.getOrElse { String(bytes, Charsets.ISO_8859_1) }
    }

    // ---------------------------------------------------------
    // Pure-Kotlin OLE2 + BIFF8/BIFF5 (.xls) Reader
    // ---------------------------------------------------------
    private data class BiffParseOutcome(
        val sheets: List<List<List<String>>>,
        val isEncrypted: Boolean = false
    )

    private fun extractOle2WorkbookStream(bytes: ByteArray): ByteArray? {
        if (bytes.size < 512) return null
        val sectorShift = readU16Le(bytes, 0x1E)
        val miniSectorShift = readU16Le(bytes, 0x20)
        if (sectorShift !in 9..12 || miniSectorShift !in 5..8) return null
        val sectorSize = 1 shl sectorShift
        val miniSectorSize = 1 shl miniSectorShift
        if (bytes.size < sectorSize) return null

        val firstDirSector = readS32Le(bytes, 0x30)
        val miniStreamCutoff = readU32Le(bytes, 0x38).let { if (it <= 0L) 4096L else it }
        val firstMiniFatSector = readS32Le(bytes, 0x3C)
        val numMiniFatSectors = readS32Le(bytes, 0x40).coerceAtLeast(0)
        val firstDifatSector = readS32Le(bytes, 0x44)
        val numDifatSectors = readS32Le(bytes, 0x48).coerceAtLeast(0)

        fun sectorOffset(sectorId: Int): Int = (sectorId + 1) * sectorSize

        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val id = readS32Le(bytes, 0x4C + i * 4)
            if (id >= 0) fatSectorIds.add(id)
        }
        var curDifat = firstDifatSector
        var difatSteps = 0
        val entriesPerDifat = (sectorSize / 4) - 1
        while (curDifat >= 0 && difatSteps < numDifatSectors + 2 && difatSteps < 200) {
            difatSteps++
            val off = sectorOffset(curDifat)
            if (off < 0 || off + sectorSize > bytes.size) break
            for (i in 0 until entriesPerDifat) {
                val id = readS32Le(bytes, off + i * 4)
                if (id >= 0) fatSectorIds.add(id)
            }
            curDifat = readS32Le(bytes, off + entriesPerDifat * 4)
        }
        if (fatSectorIds.isEmpty()) return null

        val entriesPerFatSector = sectorSize / 4
        val fat = IntArray(fatSectorIds.size * entriesPerFatSector) { -1 }
        fatSectorIds.forEachIndexed { fIdx, secId ->
            val off = sectorOffset(secId)
            if (off >= 0 && off + sectorSize <= bytes.size) {
                val base = fIdx * entriesPerFatSector
                for (i in 0 until entriesPerFatSector) {
                    fat[base + i] = readS32Le(bytes, off + i * 4)
                }
            }
        }

        fun readFatChain(startSector: Int, expectedSize: Int): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val out = ByteArrayOutputStream()
            val visited = HashSet<Int>()
            var cur = startSector
            val cap = expectedSize.coerceIn(0, MAX_FILE_BYTES)
            while (cur >= 0 && cur < fat.size && visited.add(cur)) {
                val off = sectorOffset(cur)
                if (off < 0 || off >= bytes.size) break
                val avail = minOf(sectorSize, bytes.size - off)
                val toWrite = if (expectedSize > 0) minOf(avail, cap - out.size()) else avail
                if (toWrite <= 0) break
                out.write(bytes, off, toWrite)
                if (expectedSize > 0 && out.size() >= cap) break
                cur = fat[cur]
            }
            return out.toByteArray()
        }

        val dirBytes = readFatChain(firstDirSector, MAX_XML_ENTRY_BYTES)
        if (dirBytes.size < 128) return null

        data class OleDirEntry(
            val name: String,
            val type: Int,
            val startSector: Int,
            val size: Int
        )

        val entries = mutableListOf<OleDirEntry>()
        val entryCount = dirBytes.size / 128
        for (i in 0 until entryCount) {
            val base = i * 128
            val objType = dirBytes[base + 0x42].toInt() and 0xFF
            if (objType == 0) continue
            val nameBytesLen = readU16Le(dirBytes, base + 0x40).coerceIn(0, 64)
            val cleanNameLen = (nameBytesLen - 2).coerceAtLeast(0)
            val name = if (cleanNameLen > 0) {
                String(dirBytes, base, cleanNameLen, Charsets.UTF_16LE)
            } else {
                ""
            }
            val startSector = readS32Le(dirBytes, base + 0x74)
            val sizeLong = readU32Le(dirBytes, base + 0x78)
            val safeSize = sizeLong.coerceAtMost(MAX_FILE_BYTES.toLong()).toInt()
            entries.add(OleDirEntry(name = name, type = objType, startSector = startSector, size = safeSize))
        }

        val rootEntry = entries.firstOrNull { it.type == 5 }
        val targetEntry = entries.firstOrNull {
            it.type == 2 && it.name.equals("Workbook", ignoreCase = true)
        } ?: entries.firstOrNull {
            it.type == 2 && it.name.equals("Book", ignoreCase = true)
        } ?: return null

        if (targetEntry.size <= 0 || targetEntry.startSector < 0) return null

        if (targetEntry.size < miniStreamCutoff && rootEntry != null && rootEntry.startSector >= 0) {
            val miniStream = readFatChain(rootEntry.startSector, rootEntry.size)
            val miniFatRaw = if (firstMiniFatSector >= 0 && numMiniFatSectors > 0) {
                readFatChain(firstMiniFatSector, numMiniFatSectors * sectorSize)
            } else {
                ByteArray(0)
            }
            val miniFat = IntArray(miniFatRaw.size / 4) { idx -> readS32Le(miniFatRaw, idx * 4) }
            val out = ByteArrayOutputStream(targetEntry.size)
            val visited = HashSet<Int>()
            var cur = targetEntry.startSector
            while (cur >= 0 && cur < miniFat.size && visited.add(cur) && out.size() < targetEntry.size) {
                val off = cur * miniSectorSize
                if (off < 0 || off >= miniStream.size) break
                val avail = minOf(miniSectorSize, miniStream.size - off)
                val toWrite = minOf(avail, targetEntry.size - out.size())
                if (toWrite <= 0) break
                out.write(miniStream, off, toWrite)
                cur = miniFat[cur]
            }
            return out.toByteArray()
        }

        return readFatChain(targetEntry.startSector, targetEntry.size)
    }

    private fun parseBiffWorkbookSheets(workbookBytes: ByteArray): BiffParseOutcome {
        data class BiffRecord(val id: Int, val data: ByteArray)

        val records = mutableListOf<BiffRecord>()
        var pos = 0
        while (pos + 4 <= workbookBytes.size) {
            val recId = readU16Le(workbookBytes, pos)
            val recLen = readU16Le(workbookBytes, pos + 2)
            pos += 4
            if (recLen < 0 || pos + recLen > workbookBytes.size) break
            val data = workbookBytes.copyOfRange(pos, pos + recLen)
            records.add(BiffRecord(recId, data))
            pos += recLen
        }

        if (records.any { it.id == 0x002F }) {
            return BiffParseOutcome(sheets = emptyList(), isEncrypted = true)
        }

        var codepageCharset: Charset = runCatching { Charset.forName("windows-1252") }
            .getOrElse { Charsets.ISO_8859_1 }
        var isBiff8 = true
        val sharedStrings = mutableListOf<String>()
        val sheets = mutableListOf<List<List<String>>>()

        var bofDepth = 0
        var topLevelSubstreamType = -1
        var curSheetCells = mutableMapOf<Int, MutableMap<Int, String>>()
        var lastFormulaCell: Pair<Int, Int>? = null

        var i = 0
        while (i < records.size) {
            val rec = records[i]
            when (rec.id) {
                0x0809, 0x0409, 0x0209, 0x0009 -> { // BOF
                    if (bofDepth == 0) {
                        val ver = if (rec.data.size >= 2) readU16Le(rec.data, 0) else 0x0600
                        isBiff8 = ver >= 0x0600 || rec.id == 0x0809 && ver == 0x0600
                        topLevelSubstreamType = if (rec.data.size >= 4) readU16Le(rec.data, 2) else 0x0010
                        if (topLevelSubstreamType == 0x0010) {
                            curSheetCells = mutableMapOf()
                            lastFormulaCell = null
                        }
                    }
                    bofDepth++
                }
                0x000A -> { // EOF
                    if (bofDepth == 1 && topLevelSubstreamType == 0x0010) {
                        if (curSheetCells.isNotEmpty()) {
                            sheets.add(denseRowsFromCellMap(curSheetCells))
                        }
                        topLevelSubstreamType = -1
                    }
                    if (bofDepth > 0) bofDepth--
                }
                0x0042 -> { // CODEPAGE
                    if (rec.data.size >= 2) {
                        codepageCharset = charsetForBiffCodepage(readU16Le(rec.data, 0))
                    }
                }
                0x00FC -> { // SST (+ trailing CONTINUE 0x003C records)
                    val slices = mutableListOf(rec.data)
                    var j = i + 1
                    while (j < records.size && records[j].id == 0x003C) {
                        slices.add(records[j].data)
                        j++
                    }
                    sharedStrings.clear()
                    sharedStrings.addAll(parseBiff8Sst(slices))
                    i = j - 1
                }
                else -> if (bofDepth == 1 && topLevelSubstreamType == 0x0010) {
                    when (rec.id) {
                        0x00FD -> { // LABELSST
                            if (rec.data.size >= 10) {
                                val row = readU16Le(rec.data, 0)
                                val col = readU16Le(rec.data, 2)
                                val sstIdx = readS32Le(rec.data, 6)
                                val text = sharedStrings.getOrNull(sstIdx).orEmpty()
                                if (text.isNotBlank()) {
                                    curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text.trim()
                                }
                            }
                            lastFormulaCell = null
                        }
                        0x0204, 0x00D6 -> { // LABEL / RSTRING
                            if (rec.data.size >= 8) {
                                val row = readU16Le(rec.data, 0)
                                val col = readU16Le(rec.data, 2)
                                val charCount = readU16Le(rec.data, 6)
                                val text = decodeBiffCellLabel(rec.data, 8, charCount, isBiff8, codepageCharset)
                                if (text.isNotBlank()) {
                                    curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text.trim()
                                }
                            }
                            lastFormulaCell = null
                        }
                        0x0203 -> { // NUMBER
                            if (rec.data.size >= 14) {
                                val row = readU16Le(rec.data, 0)
                                val col = readU16Le(rec.data, 2)
                                val num = Double.fromBits(readS64Le(rec.data, 6))
                                val text = formatBiffNumber(num)
                                if (text.isNotBlank()) {
                                    curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text
                                }
                            }
                            lastFormulaCell = null
                        }
                        0x027E -> { // RK
                            if (rec.data.size >= 10) {
                                val row = readU16Le(rec.data, 0)
                                val col = readU16Le(rec.data, 2)
                                val text = formatBiffNumber(decodeRkValue(readS32Le(rec.data, 6)))
                                if (text.isNotBlank()) {
                                    curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text
                                }
                            }
                            lastFormulaCell = null
                        }
                        0x00BD -> { // MULRK
                            if (rec.data.size >= 12) {
                                val row = readU16Le(rec.data, 0)
                                var col = readU16Le(rec.data, 2)
                                var offset = 4
                                while (offset + 6 <= rec.data.size - 2) {
                                    val rk = readS32Le(rec.data, offset + 2)
                                    val text = formatBiffNumber(decodeRkValue(rk))
                                    if (text.isNotBlank()) {
                                        curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text
                                    }
                                    col++
                                    offset += 6
                                }
                            }
                            lastFormulaCell = null
                        }
                        0x0006 -> { // FORMULA
                            if (rec.data.size >= 14) {
                                val row = readU16Le(rec.data, 0)
                                val col = readU16Le(rec.data, 2)
                                val typeMarker = readU16Le(rec.data, 12)
                                val kind = rec.data[6].toInt() and 0xFF
                                if (typeMarker == 0xFFFF && kind == 0) {
                                    lastFormulaCell = row to col
                                } else {
                                    lastFormulaCell = null
                                    if (typeMarker != 0xFFFF) {
                                        val num = Double.fromBits(readS64Le(rec.data, 6))
                                        val text = formatBiffNumber(num)
                                        if (text.isNotBlank()) {
                                            curSheetCells.getOrPut(row) { mutableMapOf() }[col] = text
                                        }
                                    }
                                }
                            }
                        }
                        0x0207 -> { // STRING (cached result of previous FORMULA)
                            val target = lastFormulaCell
                            if (target != null && rec.data.size >= 3) {
                                val charCount = readU16Le(rec.data, 0)
                                val text = decodeBiffCellLabel(rec.data, 2, charCount, isBiff8, codepageCharset)
                                if (text.isNotBlank()) {
                                    curSheetCells.getOrPut(target.first) { mutableMapOf() }[target.second] = text.trim()
                                }
                            }
                            lastFormulaCell = null
                        }
                        else -> lastFormulaCell = null
                    }
                }
            }
            i++
        }

        // Fallback if file lacked explicit worksheet BOF wrapper (rare malformed files)
        if (sheets.isEmpty() && curSheetCells.isNotEmpty()) {
            sheets.add(denseRowsFromCellMap(curSheetCells))
        }

        return BiffParseOutcome(sheets = sheets, isEncrypted = false)
    }

    private fun denseRowsFromCellMap(cells: Map<Int, Map<Int, String>>): List<List<String>> {
        if (cells.isEmpty()) return emptyList()
        return cells.toSortedMap().values.map { rowCols ->
            val maxCol = rowCols.keys.maxOrNull() ?: 0
            MutableList(maxCol + 1) { col -> rowCols[col].orEmpty() }
        }
    }

    private fun decodeBiffCellLabel(
        data: ByteArray,
        offset: Int,
        charCount: Int,
        isBiff8: Boolean,
        codepageCharset: Charset
    ): String {
        if (charCount <= 0 || offset >= data.size) return ""
        val avail = data.size - offset
        return if (isBiff8 && avail >= 1) {
            val flags = data[offset].toInt() and 0xFF
            val isUtf16 = (flags and 0x01) != 0
            val charBytes = if (isUtf16) 2 else 1
            val maxChars = (avail - 1) / charBytes
            val take = minOf(charCount, maxChars)
            if (take <= 0) "" else if (isUtf16) {
                String(data, offset + 1, take * 2, Charsets.UTF_16LE)
            } else {
                String(data, offset + 1, take, Charsets.ISO_8859_1)
            }
        } else {
            val take = minOf(charCount, avail)
            String(data, offset, take, codepageCharset)
        }
    }

    private fun parseBiff8Sst(slices: List<ByteArray>): List<String> {
        if (slices.isEmpty() || slices[0].size < 8) return emptyList()
        val uniqueCount = readU32Le(slices[0], 4).coerceAtMost(200_000L).toInt()
        val result = ArrayList<String>(minOf(uniqueCount, 4096))

        var sliceIdx = 0
        var pos = 8

        fun ensureSlice(): Boolean {
            while (sliceIdx < slices.size && pos >= slices[sliceIdx].size) {
                sliceIdx++
                pos = 0
            }
            return sliceIdx < slices.size
        }

        fun readByte(): Int {
            if (!ensureSlice()) return -1
            return slices[sliceIdx][pos++].toInt() and 0xFF
        }

        fun readU16(): Int {
            val b0 = readByte()
            val b1 = readByte()
            if (b0 < 0 || b1 < 0) return -1
            return b0 or (b1 shl 8)
        }

        fun readS32(): Int {
            val b0 = readByte()
            val b1 = readByte()
            val b2 = readByte()
            val b3 = readByte()
            if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) return -1
            return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        }

        fun skipBytes(count: Int) {
            var remaining = count
            while (remaining > 0 && ensureSlice()) {
                val slice = slices[sliceIdx]
                val avail = slice.size - pos
                val take = minOf(remaining, avail)
                pos += take
                remaining -= take
            }
        }

        for (s in 0 until uniqueCount) {
            val charCount = readU16()
            val flags = readByte()
            if (charCount < 0 || flags < 0) break

            var isUtf16 = (flags and 0x01) != 0
            val hasExt = (flags and 0x04) != 0
            val hasRich = (flags and 0x08) != 0
            val richRuns = if (hasRich) readU16().coerceAtLeast(0) else 0
            val extSize = if (hasExt) readS32().coerceAtLeast(0) else 0

            val sb = StringBuilder(charCount)
            var charsLeft = charCount
            while (charsLeft > 0) {
                if (sliceIdx >= slices.size) break
                val slice = slices[sliceIdx]
                if (pos >= slice.size) {
                    sliceIdx++
                    pos = 0
                    if (sliceIdx < slices.size && pos < slices[sliceIdx].size) {
                        val contFlag = slices[sliceIdx][pos++].toInt() and 0xFF
                        isUtf16 = (contFlag and 0x01) != 0
                    }
                    continue
                }
                val bytesAvail = slice.size - pos
                val charWidth = if (isUtf16) 2 else 1
                val takeChars = minOf(charsLeft, bytesAvail / charWidth)
                if (takeChars <= 0) {
                    sliceIdx++
                    pos = 0
                    if (sliceIdx < slices.size && pos < slices[sliceIdx].size) {
                        val contFlag = slices[sliceIdx][pos++].toInt() and 0xFF
                        isUtf16 = (contFlag and 0x01) != 0
                    }
                    continue
                }
                val byteCount = takeChars * charWidth
                if (isUtf16) {
                    sb.append(String(slice, pos, byteCount, Charsets.UTF_16LE))
                } else {
                    sb.append(String(slice, pos, byteCount, Charsets.ISO_8859_1))
                }
                pos += byteCount
                charsLeft -= takeChars
            }

            if (richRuns > 0) skipBytes(richRuns * 4)
            if (extSize > 0) skipBytes(extSize)

            result.add(sb.toString().trim())
        }
        return result
    }

    private fun charsetForBiffCodepage(cp: Int): Charset {
        val name = when (cp) {
            1256 -> "windows-1256"
            1252 -> "windows-1252"
            65001 -> "UTF-8"
            28591 -> "ISO-8859-1"
            28596 -> "ISO-8859-6"
            else -> "windows-1252"
        }
        return runCatching { Charset.forName(name) }.getOrElse { Charsets.ISO_8859_1 }
    }

    private fun decodeRkValue(rk: Int): Double {
        val isInt = (rk and 0x02) != 0
        val div100 = (rk and 0x01) != 0
        val raw = if (isInt) {
            (rk shr 2).toDouble()
        } else {
            val bits = ((rk and -4).toLong() and 0xFFFFFFFFL) shl 32
            Double.fromBits(bits)
        }
        return if (div100) raw / 100.0 else raw
    }

    private fun formatBiffNumber(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return ""
        val rounded = kotlin.math.round(value)
        return if (kotlin.math.abs(value - rounded) < 1e-9 &&
            rounded >= Long.MIN_VALUE.toDouble() &&
            rounded <= Long.MAX_VALUE.toDouble()
        ) {
            rounded.toLong().toString()
        } else {
            normalizeNumericString(value.toString())
        }
    }

    private fun normalizeNumericString(raw: String): String {
        val clean = raw.trim()
        if (clean.endsWith(".0")) {
            val prefix = clean.removeSuffix(".0")
            if (prefix.all { it.isDigit() || it == '-' }) return prefix
        }
        return clean
    }

    private fun readU16Le(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 2 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8)
    }

    private fun readS32Le(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) return 0
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun readU32Le(bytes: ByteArray, offset: Int): Long {
        return readS32Le(bytes, offset).toLong() and 0xFFFFFFFFL
    }

    private fun readS64Le(bytes: ByteArray, offset: Int): Long {
        if (offset < 0 || offset + 8 > bytes.size) return 0L
        var value = 0L
        for (i in 0 until 8) {
            value = value or ((bytes[offset + i].toLong() and 0xFFL) shl (i * 8))
        }
        return value
    }

    // ---------------------------------------------------------
    // Grid Header Detection & Student Extraction
    // ---------------------------------------------------------
    private fun extractStudentsFromGridDetailed(rows: List<List<String>>): SheetExtraction {
        val nonEmptyRows = rows.filter { row -> row.any { it.isNotBlank() } }
        if (nonEmptyRows.isEmpty()) return SheetExtraction(emptyList(), hasExplicitHeader = false)

        var headerRowIndex = -1
        var massarCol = -1
        var fullNameCol = -1
        var lastNameCol = -1
        var firstNameCol = -1

        // Massar & school administrative spreadsheets often place 10..25 metadata rows above the table header
        val searchLimit = minOf(nonEmptyRows.size, 60)
        for (r in 0 until searchLimit) {
            val row = nonEmptyRows[r]
            var foundMassar = -1
            var foundFull = -1
            var foundLast = -1
            var foundFirst = -1

            row.forEachIndexed { idx, rawCell ->
                val norm = normalizeHeader(rawCell)
                if (norm.isBlank()) return@forEachIndexed

                val isOrderOrNumberHeader = norm == "n" ||
                    norm == "no" ||
                    norm == "num" ||
                    norm == "numero" ||
                    norm == "ordre" ||
                    norm == "nordre" ||
                    norm == "ndordre" ||
                    norm == "numordre" ||
                    norm == "noordre" ||
                    norm == "#" ||
                    norm == "الرقم" ||
                    norm == "رقم" ||
                    norm == "رت" ||
                    norm == "ر.ت"

                if (isOrderOrNumberHeader) return@forEachIndexed

                val isMassarHeader = norm.contains("massar") ||
                    norm.contains("masar") ||
                    norm == "cne" ||
                    norm.contains("codemassar") ||
                    norm.contains("codeeleve") ||
                    norm.contains("codeetudiant") ||
                    norm == "code" ||
                    norm.contains("identifiant") ||
                    norm.contains("matricule") ||
                    norm.contains("مسار") ||
                    norm.contains("مصار") ||
                    norm.contains("رقمالتلميذ") ||
                    norm == "الرمز" ||
                    norm == "رمزالتلميذ"

                val isIdOrNumberLike = isMassarHeader ||
                    norm.startsWith("num") ||
                    norm == "no" ||
                    norm == "noordre" ||
                    norm == "ndordre" ||
                    norm == "id" ||
                    norm.startsWith("identifiant") ||
                    norm.startsWith("id_") ||
                    norm.contains("code") ||
                    norm.contains("massar") ||
                    norm.contains("cne") ||
                    norm.contains("naissance") ||
                    norm.contains("date") ||
                    norm.contains("الازدياد") ||
                    norm.contains("تاريخ") ||
                    norm.contains("genre") ||
                    norm.contains("sexe") ||
                    norm.contains("الجنس")

                when {
                    foundMassar == -1 && isMassarHeader -> foundMassar = idx

                    foundFull == -1 && !isIdOrNumberLike && (
                        norm.contains("nomcomplet") ||
                            norm.contains("fullname") ||
                            norm.contains("nometprenom") ||
                            norm.contains("nomsetprenoms") ||
                            norm.contains("prenometnom") ||
                            norm.contains("prenomsetnoms") ||
                            norm.contains("nomprenom") ||
                            norm.contains("prenomnom") ||
                            norm.contains("nomdeleve") ||
                            norm.contains("nomdetudiant") ||
                            norm == "eleve" ||
                            norm == "etudiant" ||
                            norm == "student" ||
                            norm == "name" ||
                            norm.contains("الاسمالكامل") ||
                            norm.contains("اسمالكامل") ||
                            norm.contains("الاسموالنسب") ||
                            norm.contains("الاسمواللقب") ||
                            norm.contains("اسمالتلميذ") ||
                            norm.contains("اسمالطالب") ||
                            norm == "التلميذ" ||
                            norm == "المتعلم"
                        ) -> foundFull = idx

                    foundFirst == -1 && !isIdOrNumberLike && (
                        norm == "prenom" ||
                            norm == "firstname" ||
                            norm.contains("الاسمالشخصي") ||
                            norm == "الاسم"
                        ) -> foundFirst = idx

                    foundLast == -1 && !isIdOrNumberLike && (
                        norm == "nom" ||
                            norm == "lastname" ||
                            norm.contains("الاسمالعايلي") ||
                            norm == "النسب" ||
                            norm == "اللقب"
                        ) -> foundLast = idx
                }
            }

            if (foundFull != -1 || (foundLast != -1 && foundFirst != -1) ||
                (foundMassar != -1 && (foundLast != -1 || foundFirst != -1))
            ) {
                headerRowIndex = r
                massarCol = foundMassar
                fullNameCol = foundFull
                lastNameCol = foundLast
                firstNameCol = foundFirst
                break
            }
        }

        val dataRows = if (headerRowIndex >= 0) {
            nonEmptyRows.drop(headerRowIndex + 1)
        } else {
            nonEmptyRows
        }

        val seenMassar = linkedSetOf<String>()
        val results = mutableListOf<ImportedStudentRow>()
        var autoSeq = 1

        for (row in dataRows) {
            val rawName = when {
                fullNameCol in row.indices && row[fullNameCol].isNotBlank() -> row[fullNameCol].trim()
                firstNameCol in row.indices || lastNameCol in row.indices -> {
                    val first = row.getOrNull(firstNameCol).orEmpty().trim()
                    val last = row.getOrNull(lastNameCol).orEmpty().trim()
                    listOf(first, last).filter { it.isNotBlank() }.joinToString(" ")
                }
                headerRowIndex == -1 -> inferNameFromUnheadedRow(row)
                else -> row.firstOrNull {
                    it.isNotBlank() && !looksLikeMassar(it) && !looksLikeRowNumberOrDate(it)
                }.orEmpty().trim()
            }

            if (rawName.length < 2 || !rawName.any { it.isLetter() }) continue
            if (looksLikeRepeatedHeaderOrFooter(rawName)) continue
            if (headerRowIndex == -1 && looksLikeDocumentBanner(rawName)) continue

            val rawMassar = when {
                massarCol in row.indices && row[massarCol].isNotBlank() -> row[massarCol]
                else -> row.firstOrNull { looksLikeMassar(it) }.orEmpty()
            }

            var cleanMassar = AuthSessionDraft.normalizeMassar(rawMassar)
            var generated = false
            if (cleanMassar.length < 4) {
                val slug = normalizeHeader(rawName).uppercase(Locale.US)
                    .filter { it in 'A'..'Z' || it in '0'..'9' }
                    .take(4)
                    .ifBlank { "ELV" }
                cleanMassar = "M${slug}${autoSeq.toString().padStart(3, '0')}"
                autoSeq++
                generated = true
            }

            if (seenMassar.add(cleanMassar)) {
                results.add(
                    ImportedStudentRow(
                        fullName = rawName.replace(Regex("\\s+"), " "),
                        massarNumber = cleanMassar,
                        generatedMassar = generated
                    )
                )
            }
        }

        val hasExplicitHeader = headerRowIndex >= 0
        if (!hasExplicitHeader && results.none { !it.generatedMassar } && results.size < 2) {
            return SheetExtraction(emptyList(), hasExplicitHeader = false)
        }
        return SheetExtraction(results, hasExplicitHeader = hasExplicitHeader)
    }

    private fun looksLikeDocumentBanner(rawName: String): Boolean {
        val norm = normalizeHeader(rawName)
        return norm.contains("ministere") ||
            norm.contains("academie") ||
            norm.contains("royaumedumaroc") ||
            norm.contains("directionprovinciale") ||
            norm.contains("anneescolaire") ||
            norm.contains("الاكاديمية") ||
            norm.contains("وزارةالتربية") ||
            norm.contains("المملكةالمغربية") ||
            norm.contains("السنةالدراسية")
    }

    private fun inferNameFromUnheadedRow(row: List<String>): String {
        val nonBlank = row.map { it.trim() }.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return ""
        val candidates = nonBlank.filter { cell ->
            !looksLikeMassar(cell) &&
                !looksLikeRowNumberOrDate(cell) &&
                cell.any { it.isLetter() }
        }
        if (candidates.isEmpty()) return ""
        // In unheaded spreadsheets without Massar column, skip obvious metadata banner rows (single giant sentence with ':')
        val cleanNames = candidates.filterNot { it.contains(':') && it.length > 18 }
        val pool = if (cleanNames.isNotEmpty()) cleanNames else candidates
        val firstCandidate = pool.first()
        // Avoid concatenating gender/status columns onto a full name
        return if (pool.size >= 2 &&
            !firstCandidate.contains(' ') &&
            pool[1].length >= 2 &&
            !pool[1].equals("M", ignoreCase = true) &&
            !pool[1].equals("F", ignoreCase = true) &&
            !pool[1].equals("G", ignoreCase = true)
        ) {
            "${pool[0]} ${pool[1]}"
        } else {
            firstCandidate
        }
    }

    private fun looksLikeRowNumberOrDate(value: String): Boolean {
        val clean = value.trim()
        if (clean.matches(Regex("^\\d{1,5}[.)]?$"))) return true
        if (clean.matches(Regex("^\\d{1,4}[/-]\\d{1,2}[/-]\\d{1,4}$"))) return true
        return false
    }

    private fun looksLikeRepeatedHeaderOrFooter(rawName: String): Boolean {
        val norm = normalizeHeader(rawName)
        return norm in setOf(
            "nomcomplet",
            "nometprenom",
            "nomsetprenoms",
            "nomprenom",
            "prenometnom",
            "fullname",
            "eleve",
            "etudiant",
            "student",
            "الاسمالكامل",
            "الاسموالنسب",
            "total",
            "effectif",
            "moyenne",
            "المجموع"
        )
    }

    private fun looksLikeMassar(value: String): Boolean {
        val clean = value.trim()
        return clean.matches(Regex("^[A-Za-z]\\d{6,12}$")) ||
            (clean.matches(Regex("^[A-Za-z0-9_-]{7,16}$")) && clean.any { it.isDigit() } && !clean.contains('/'))
    }

    private fun columnLettersToIndex(cellRef: String): Int {
        var idx = 0
        for (ch in cellRef) {
            if (ch.isLetter()) {
                idx = idx * 26 + (ch.uppercaseChar() - 'A' + 1)
            } else {
                break
            }
        }
        return (idx - 1).coerceAtLeast(0)
    }

    private fun localTag(name: String?): String {
        val n = name ?: return ""
        return n.substringAfter(':')
    }

    private fun normalizeHeader(raw: String): String {
        val decomposed = Normalizer.normalize(raw.trim().lowercase(Locale.US), Normalizer.Form.NFD)
        return decomposed
            .replace(Regex("\\p{Mn}+"), "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace('ى', 'ي')
            .replace(Regex("[\\s_°'’\".,:/&()+\\-]+"), "")
    }
}
