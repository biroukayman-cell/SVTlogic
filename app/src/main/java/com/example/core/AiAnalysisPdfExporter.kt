package com.example.core

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.FileProvider
import com.example.R
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AiPdfKpiItem(
    val label: String,
    val value: String,
    val colorRgb: Triple<Int, Int, Int>,
    val subtitle: String = ""
)

data class AiPdfTable(
    val title: String = "",
    val subtitle: String = "",
    val headers: List<String>,
    val rows: List<List<String>>,
    val columnWeights: List<Float> = emptyList(),
    val headerColorRgb: Triple<Int, Int, Int> = Triple(18, 92, 62),
    val statusColumnIndex: Int? = null
)

data class AiPdfBarItem(
    val label: String,
    val value: Float,
    val valueText: String,
    val colorRgb: Triple<Int, Int, Int>,
    val secondaryValue: Float? = null,
    val secondaryValueText: String = "",
    val secondaryColorRgb: Triple<Int, Int, Int>? = null
)

data class AiPdfBarChart(
    val title: String,
    val subtitle: String = "",
    val maxValue: Float = 20f,
    val primaryLegend: String = "",
    val primaryColorRgb: Triple<Int, Int, Int> = Triple(18, 92, 62),
    val secondaryLegend: String = "",
    val secondaryColorRgb: Triple<Int, Int, Int> = Triple(29, 78, 216),
    val items: List<AiPdfBarItem>
)

data class AiPdfSection(
    val title: String,
    val bodyLines: List<String> = emptyList(),
    val accentColorRgb: Triple<Int, Int, Int> = Triple(18, 92, 62),
    val subtitle: String = "",
    val kpis: List<AiPdfKpiItem> = emptyList(),
    val barCharts: List<AiPdfBarChart> = emptyList(),
    val tables: List<AiPdfTable> = emptyList(),
    val parseMarkdownBlocks: Boolean = false
)

enum class AiBlockTone {
    NEUTRAL,
    POSITIVE,
    WARNING,
    CRITICAL,
    ACTION,
    SUMMARY
}

sealed class AiMarkdownBlock {
    data class Heading(
        val level: Int,
        val text: String,
        val tone: AiBlockTone = AiBlockTone.NEUTRAL
    ) : AiMarkdownBlock()
    data class Bullet(val text: String) : AiMarkdownBlock()
    data class Paragraph(val text: String) : AiMarkdownBlock()
    data class Callout(
        val label: String,
        val text: String,
        val tone: AiBlockTone = AiBlockTone.WARNING
    ) : AiMarkdownBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : AiMarkdownBlock()
}

data class AiPdfDownloadResult(
    val fileName: String,
    val uri: Uri,
    val savedToDownloads: Boolean
)

object AiAnalysisPdfExporter {

    internal const val PAGE_WIDTH = 595
    internal const val PAGE_HEIGHT = 842
    internal const val MARGIN_X = 32f
    internal const val MARGIN_TOP = 32f
    internal const val MARGIN_BOTTOM = 44f

    private val EMERALD_DARK = rgbInt(12, 68, 46)
    private val EMERALD_ACCENT = rgbInt(16, 185, 129)
    private val TEXT_PRIMARY = rgbInt(24, 34, 30)
    private val TEXT_SECONDARY = rgbInt(82, 96, 90)
    private val BORDER_LIGHT = rgbInt(214, 224, 219)
    private val ZEBRA_BG = rgbInt(244, 249, 246)

    private fun rgbInt(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)

    fun buildSuggestedFileName(prefix: String, subjectName: String): String {
        val cleanSubject = subjectName
            .trim()
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(36)
            .ifBlank { "SVT" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        return "${prefix}_${cleanSubject}_$stamp.pdf"
    }

    /**
     * Parses free-form pasted AI text (Markdown or plain symbol-free structured text)
     * into headings, thematic sub-headings, callouts, bullets, paragraphs, and tables
     * so every paragraph and section stands out clearly in size and color inside the PDF.
     */
    fun parseMarkdownBlocks(rawText: String): List<AiMarkdownBlock> {
        val lines = rawText.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<AiMarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty() || isDecorativeDivider(trimmed)) {
                i++
                continue
            }

            // 1. Markdown pipe table: header row with '|' followed by separator row '---|---'
            if (trimmed.contains('|') && i + 1 < lines.size && isMarkdownTableSeparator(lines[i + 1])) {
                val headers = splitMarkdownTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (rowLine.isEmpty() || !rowLine.contains('|')) break
                    val cells = splitMarkdownTableRow(rowLine)
                    if (cells.isNotEmpty()) {
                        rows.add(normalizeTableRow(cells, headers.size))
                    }
                    i++
                }
                if (headers.isNotEmpty() && rows.isNotEmpty()) {
                    blocks.add(AiMarkdownBlock.Table(headers = headers, rows = rows))
                }
                continue
            }

            // 2. Semicolon-separated structured table (from symbol-free prompt format)
            if (trimmed.count { it == ';' } >= 2 && i + 1 < lines.size) {
                val headerCells = splitSemicolonRow(trimmed)
                val nextCells = splitSemicolonRow(lines[i + 1].trim())
                if (headerCells.size >= 3 && nextCells.size >= 2 &&
                    !trimmed.endsWith('.') && headerCells.all { it.length <= 48 }
                ) {
                    val rows = mutableListOf<List<String>>()
                    i++
                    while (i < lines.size) {
                        val rowLine = lines[i].trim()
                        if (rowLine.isEmpty() || rowLine.count { it == ';' } < 1) break
                        val cells = splitSemicolonRow(rowLine)
                        if (cells.size < 2) break
                        rows.add(normalizeTableRow(cells, headerCells.size))
                        i++
                    }
                    if (rows.isNotEmpty()) {
                        blocks.add(AiMarkdownBlock.Table(headers = headerCells, rows = rows))
                        continue
                    }
                }
            }

            val cleaned = stripInlineMarkdown(trimmed)
            if (cleaned.isEmpty()) {
                i++
                continue
            }

            // 3. Explicit Markdown headings
            when {
                trimmed.startsWith("### ") -> {
                    val h = stripInlineMarkdown(trimmed.removePrefix("### ").trim())
                    blocks.add(AiMarkdownBlock.Heading(3, h, detectBlockTone(h)))
                    i++
                    continue
                }
                trimmed.startsWith("## ") -> {
                    val h = stripInlineMarkdown(trimmed.removePrefix("## ").trim())
                    blocks.add(AiMarkdownBlock.Heading(2, h, detectBlockTone(h)))
                    i++
                    continue
                }
                trimmed.startsWith("# ") -> {
                    val h = stripInlineMarkdown(trimmed.removePrefix("# ").trim())
                    blocks.add(AiMarkdownBlock.Heading(1, h, detectBlockTone(h)))
                    i++
                    continue
                }
            }

            // 4. Callout boxes ("Remarque importante : ...", "Priorité : ...", "Objectif : ...")
            val callout = tryParseCallout(cleaned)
            if (callout != null) {
                blocks.add(callout)
                i++
                continue
            }

            // 5. Bullet lines
            if (trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ")) {
                blocks.add(AiMarkdownBlock.Bullet(stripInlineMarkdown(trimmed.drop(2).trim())))
                i++
                continue
            }

            // 6. Plain numbered section headings ("1. Synthèse générale", "2. Analyse statistique")
            val numberedMatch = Regex("^(\\d{1,2})[.)]\\s+(.+)$").matchEntire(cleaned)
            if (numberedMatch != null) {
                val body = numberedMatch.groupValues[2].trim()
                val looksLikeHeading = body.length <= 92 && !body.endsWith(".")
                if (looksLikeHeading) {
                    blocks.add(AiMarkdownBlock.Heading(1, cleaned, detectBlockTone(body)))
                } else {
                    blocks.add(AiMarkdownBlock.Bullet(cleaned))
                }
                i++
                continue
            }

            // 7. Major uppercase/class label headings ("CLASSE 1 SUR 3 :", "RÉSUMÉ GLOBAL :")
            if (isMajorPlainHeading(cleaned)) {
                blocks.add(AiMarkdownBlock.Heading(1, cleaned.trimEnd(':').trim(), detectBlockTone(cleaned)))
                i++
                continue
            }

            // 8. Standalone thematic sub-headings ("Points forts :", "Plan de remédiation :")
            if (isPlainSubHeading(cleaned)) {
                val cleanSub = cleaned.trimEnd(':').trim()
                blocks.add(AiMarkdownBlock.Heading(2, cleanSub, detectBlockTone(cleanSub)))
                i++
                continue
            }

            // 9. Standard paragraph
            blocks.add(AiMarkdownBlock.Paragraph(cleaned))
            i++
        }
        return blocks
    }

    private fun normalizeTableRow(cells: List<String>, targetSize: Int): List<String> {
        return if (cells.size < targetSize) {
            cells + List(targetSize - cells.size) { "" }
        } else {
            cells.take(targetSize)
        }
    }

    private fun isDecorativeDivider(line: String): Boolean {
        val noSpaces = line.replace(" ", "")
        return noSpaces.length >= 3 && noSpaces.all { it == '=' || it == '-' || it == '_' || it == '*' }
    }

    private fun isMajorPlainHeading(line: String): Boolean {
        val clean = line.trim().trimEnd(':').trim()
        if (clean.length !in 4..78) return false
        val upper = clean.uppercase(Locale.ROOT)
        return upper.startsWith("CLASSE ") ||
            upper.startsWith("CLASS ") ||
            upper.startsWith("RÉSUMÉ GLOBAL") ||
            upper.startsWith("RESUME GLOBAL") ||
            upper.startsWith("BILAN GLOBAL") ||
            upper.startsWith("GLOBAL SUMMARY") ||
            clean.startsWith("القسم ") ||
            clean.startsWith("الملخص العام")
    }

    private fun isPlainSubHeading(line: String): Boolean {
        if (line.length > 82 || line.length < 4) return false
        val endsWithColon = line.endsWith(":")
        val withoutColon = line.trimEnd(':').trim()
        val tone = detectBlockTone(withoutColon)
        if (endsWithColon && !withoutColon.contains(". ")) return true
        return tone != AiBlockTone.NEUTRAL && !line.endsWith(".") && line.split(" ").size <= 9
    }

    private fun tryParseCallout(line: String): AiMarkdownBlock.Callout? {
        val colonIdx = line.indexOf(':')
        if (colonIdx <= 1 || colonIdx > 32) return null
        val label = line.substring(0, colonIdx).trim()
        val body = line.substring(colonIdx + 1).trim()
        if (body.length < 12) return null
        val lower = label.lowercase(Locale.ROOT)
        val tone = when {
            lower.startsWith("priorit") || lower.startsWith("alerte") ||
                lower.startsWith("attention") || lower.startsWith("vigilance") ||
                lower.startsWith("أولوية") || lower.startsWith("تنبيه") -> AiBlockTone.CRITICAL
            lower.startsWith("important") || lower.startsWith("remarque") ||
                lower.startsWith("observation") || lower.startsWith("note") ||
                lower.startsWith("à retenir") || lower.startsWith("a retenir") ||
                lower.startsWith("key takeaway") || lower.startsWith("ملاحظة") -> AiBlockTone.WARNING
            lower.startsWith("objectif") || lower.startsWith("conseil") ||
                lower.startsWith("action") || lower.startsWith("objective") ||
                lower.startsWith("tip") || lower.startsWith("الهدف") -> AiBlockTone.ACTION
            lower.startsWith("conclusion") || lower.startsWith("bilan") ||
                lower.startsWith("خلاصة") -> AiBlockTone.SUMMARY
            else -> return null
        }
        return AiMarkdownBlock.Callout(label = label, text = body, tone = tone)
    }

    internal fun detectBlockTone(text: String): AiBlockTone {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("point fort") || lower.contains("points forts") ||
                lower.contains("acquis") || lower.contains("réussi") || lower.contains("reussi") ||
                lower.contains("maîtrise satisfaisante") || lower.contains("maitrise satisfaisante") ||
                lower.contains("groupe avancé") || lower.contains("strength") ||
                lower.contains("high mastery") || lower.contains("نقاط القوة") ||
                lower.contains("التمكن الجيد") -> AiBlockTone.POSITIVE
            lower.contains("lacune") || lower.contains("difficulté") || lower.contains("difficulte") ||
                lower.contains("erreur") || lower.contains("échou") || lower.contains("echou") ||
                lower.contains("prioritaire") || lower.contains("en difficulté") ||
                lower.contains("sans copie") || lower.contains("inactif") ||
                lower.contains("gap") || lower.contains("struggling") || lower.contains("weak") ||
                lower.contains("الثغرات") || lower.contains("الصعوبات") || lower.contains("الأخطاء") -> AiBlockTone.CRITICAL
            lower.contains("consolider") || lower.contains("intermédiaire") || lower.contains("intermediaire") ||
                lower.contains("moyen") || lower.contains("vigilance") || lower.contains("attention") ||
                lower.contains("amélioration") || lower.contains("amelioration") ||
                lower.contains("consolidation") || lower.contains("المتوسطة") -> AiBlockTone.WARNING
            lower.contains("remédiation") || lower.contains("remediation") ||
                lower.contains("recommandation") || lower.contains("plan d'action") ||
                lower.contains("objectif") || lower.contains("suivi") || lower.contains("piste") ||
                lower.contains("action") || lower.contains("stratégie") ||
                lower.contains("توصيات") || lower.contains("معالجة") || lower.contains("أهداف") -> AiBlockTone.ACTION
            lower.contains("synthèse") || lower.contains("synthese") || lower.contains("bilan") ||
                lower.contains("statistique") || lower.contains("comparative") ||
                lower.contains("conclusion") || lower.contains("résumé") || lower.contains("resume") ||
                lower.contains("summary") || lower.contains("conclusion") || lower.contains("statistical") ||
                lower.contains("ملخص") || lower.contains("إحصائي") || lower.contains("خلاصة") -> AiBlockTone.SUMMARY
            else -> AiBlockTone.NEUTRAL
        }
    }

    private fun toneRgb(tone: AiBlockTone): Triple<Int, Int, Int> = when (tone) {
        AiBlockTone.POSITIVE -> Triple(21, 128, 61)   // Emerald green
        AiBlockTone.CRITICAL -> Triple(185, 28, 28)   // Crimson red
        AiBlockTone.WARNING -> Triple(180, 108, 12)   // Warm amber
        AiBlockTone.ACTION -> Triple(29, 78, 216)     // Royal blue
        AiBlockTone.SUMMARY -> Triple(79, 70, 229)    // Indigo
        AiBlockTone.NEUTRAL -> Triple(15, 118, 110)   // Deep teal
    }

    private fun isMarkdownTableSeparator(line: String): Boolean {
        val cleaned = line.trim().trim('|').trim()
        if (cleaned.isEmpty() || !cleaned.contains('-')) return false
        return cleaned.split('|').all { cell ->
            val t = cell.trim()
            t.isNotEmpty() && t.all { it == '-' || it == ':' || it == ' ' } && t.contains('-')
        }
    }

    private fun splitMarkdownTableRow(line: String): List<String> {
        return line.trim()
            .removePrefix("|")
            .removeSuffix("|")
            .split('|')
            .map { stripInlineMarkdown(it.trim()) }
    }

    private fun splitSemicolonRow(line: String): List<String> {
        return line.trim()
            .trimEnd(';')
            .split(';')
            .map { stripInlineMarkdown(it.trim()) }
    }

    private fun stripInlineMarkdown(text: String): String {
        return text
            .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
            .replace(Regex("__(.*?)__"), "$1")
            .replace(Regex("`(.*?)`"), "$1")
            .replace(Regex("[✓✔☑]"), "Réussi ")
            .replace(Regex("[✗✘✕✖]"), "Échoué ")
            .replace(Regex("[→➔➜⟶]"), " : ")
            .replace(Regex("[•▪▸►◆◇★☆]"), "")
            .replace(Regex("[📊📈📉🎯⚠✅❌📌🔹🔸💡📋📝🔍🏆👥👤🧠📚]"), "")
            .replace(Regex("={3,}"), "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    fun buildExternalAnalysisSections(
        context: Context,
        metricsTitle: String,
        metricsLines: List<String>,
        pastedAiAnalysis: String,
        promptText: String,
        metricsSubtitle: String = "",
        kpis: List<AiPdfKpiItem> = emptyList(),
        extraTables: List<AiPdfTable> = emptyList()
    ): List<AiPdfSection> = buildList {
        if (kpis.isNotEmpty() || metricsLines.isNotEmpty()) {
            add(
                AiPdfSection(
                    title = metricsTitle,
                    subtitle = metricsSubtitle,
                    bodyLines = metricsLines,
                    accentColorRgb = Triple(18, 92, 62),
                    kpis = kpis
                )
            )
        }
        extraTables.forEachIndexed { idx, table ->
            val accent = when (idx % 3) {
                0 -> Triple(15, 118, 110) // Teal
                1 -> Triple(29, 78, 216)  // Royal Blue
                else -> Triple(180, 83, 9) // Amber
            }
            add(
                AiPdfSection(
                    title = table.title.ifBlank { metricsTitle },
                    subtitle = table.subtitle,
                    accentColorRgb = accent,
                    tables = listOf(table.copy(title = "", subtitle = ""))
                )
            )
        }
        val cleanAnalysis = pastedAiAnalysis.trim()
        if (cleanAnalysis.isNotBlank()) {
            add(
                AiPdfSection(
                    title = context.getString(R.string.teacher_ai_pdf_external_analysis_section),
                    subtitle = context.getString(R.string.teacher_ai_pdf_external_analysis_subtitle),
                    bodyLines = listOf(cleanAnalysis),
                    accentColorRgb = Triple(22, 128, 61),
                    parseMarkdownBlocks = true
                )
            )
        } else if (promptText.isNotBlank()) {
            add(
                AiPdfSection(
                    title = context.getString(R.string.teacher_ai_pdf_prompt_section),
                    subtitle = context.getString(R.string.teacher_ai_pdf_prompt_subtitle),
                    bodyLines = promptText.split(Regex("\\n+")).map { it.trim() }.filter { it.isNotEmpty() },
                    accentColorRgb = Triple(180, 108, 12)
                )
            )
        }
    }

    fun exportToDownloadsAndGetUri(
        context: Context,
        fileName: String,
        documentTitle: String,
        subtitle: String,
        sections: List<AiPdfSection>,
        headerMetaPills: List<String> = emptyList(),
        headerAvatarBitmap: Bitmap? = null,
        footerNote: String = ""
    ): Result<AiPdfDownloadResult> {
        return try {
            require(sections.isNotEmpty()) { "No analysis content to export" }
            val appName = context.getString(R.string.app_name)
            val generatedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/BioTerre_SVT"
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                val itemUri = resolver.insert(collection, values)
                if (itemUri != null) {
                    try {
                        resolver.openOutputStream(itemUri)?.use { out ->
                            writePdfToStream(
                                outputStream = out,
                                appName = appName,
                                documentTitle = documentTitle,
                                subtitle = subtitle,
                                generatedAt = generatedAt,
                                sections = sections,
                                headerMetaPills = headerMetaPills,
                                headerAvatarBitmap = headerAvatarBitmap,
                                footerNote = footerNote
                            )
                        } ?: throw IllegalStateException("Cannot open MediaStore output stream")

                        val completeValues = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        resolver.update(itemUri, completeValues, null, null)
                        return Result.success(
                            AiPdfDownloadResult(
                                fileName = fileName,
                                uri = itemUri,
                                savedToDownloads = true
                            )
                        )
                    } catch (e: Exception) {
                        runCatching { resolver.delete(itemUri, null, null) }
                        throw e
                    }
                }
            }

            val exportsDir = File(context.filesDir, "exports").apply { mkdirs() }
            val pdfFile = File(exportsDir, fileName)
            FileOutputStream(pdfFile).use { out ->
                writePdfToStream(
                    outputStream = out,
                    appName = appName,
                    documentTitle = documentTitle,
                    subtitle = subtitle,
                    generatedAt = generatedAt,
                    sections = sections,
                    headerMetaPills = headerMetaPills,
                    headerAvatarBitmap = headerAvatarBitmap,
                    footerNote = footerNote
                )
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                pdfFile
            )
            Result.success(
                AiPdfDownloadResult(
                    fileName = fileName,
                    uri = uri,
                    savedToDownloads = false
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun writePdfToUri(
        context: Context,
        targetUri: Uri,
        documentTitle: String,
        subtitle: String,
        sections: List<AiPdfSection>,
        headerMetaPills: List<String> = emptyList(),
        headerAvatarBitmap: Bitmap? = null,
        footerNote: String = ""
    ): Result<Unit> {
        return try {
            require(sections.isNotEmpty()) { "No analysis content to export" }
            val appName = context.getString(R.string.app_name)
            val generatedAt = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                writePdfToStream(
                    outputStream = out,
                    appName = appName,
                    documentTitle = documentTitle,
                    subtitle = subtitle,
                    generatedAt = generatedAt,
                    sections = sections,
                    headerMetaPills = headerMetaPills,
                    headerAvatarBitmap = headerAvatarBitmap,
                    footerNote = footerNote
                )
            } ?: throw IllegalStateException("Unable to open target PDF stream")
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun openOrSharePdf(context: Context, result: AiPdfDownloadResult, title: String) {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(result.uri, "application/pdf")
            clipData = ClipData.newRawUri(title, result.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val canView = viewIntent.resolveActivity(context.packageManager) != null
        if (canView) {
            val launched = runCatching {
                context.startActivity(viewIntent)
            }.isSuccess
            if (launched) return
        }
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, result.uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            clipData = ClipData.newRawUri(title, result.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(
            shareIntent,
            context.getString(R.string.teacher_ai_pdf_share_chooser)
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(chooser) }
    }

    internal fun writePdfToStream(
        outputStream: OutputStream,
        appName: String,
        documentTitle: String,
        subtitle: String,
        generatedAt: String,
        sections: List<AiPdfSection>,
        headerMetaPills: List<String> = emptyList(),
        headerAvatarBitmap: Bitmap? = null,
        footerNote: String = ""
    ) {
        val document = PdfDocument()
        val contentWidth = (PAGE_WIDTH - MARGIN_X * 2).toInt()
        val maxContentBottom = PAGE_HEIGHT - MARGIN_BOTTOM

        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 9.5f
        }
        val bulletTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 9.3f
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 8f
        }
        val footerLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER_LIGHT
            strokeWidth = 0.8f
        }

        var pageNumber = 1
        var currentPage = document.startPage(
            PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        )
        var canvas = currentPage.canvas
        canvas.drawColor(Color.WHITE)

        // First-page deep emerald banner header
        var cursorY = drawHeaderBanner(
            canvas = canvas,
            appName = appName,
            documentTitle = documentTitle,
            subtitle = subtitle,
            generatedAt = generatedAt,
            contentWidth = contentWidth,
            headerMetaPills = headerMetaPills,
            avatarBitmap = headerAvatarBitmap
        )

        fun startNextPage() {
            drawPageFooter(canvas, appName, footerNote, pageNumber, footerPaint, footerLinePaint)
            document.finishPage(currentPage)
            pageNumber += 1
            currentPage = document.startPage(
                PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            )
            canvas = currentPage.canvas
            canvas.drawColor(Color.WHITE)
            // Compact running top accent strip on subsequent pages
            val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMERALD_DARK }
            canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 8f, stripPaint)
            val runTitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = EMERALD_DARK
                textSize = 8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(
                "$appName • ${documentTitle.take(65)}",
                MARGIN_X,
                22f,
                runTitlePaint
            )
            canvas.drawLine(MARGIN_X, 27f, PAGE_WIDTH - MARGIN_X, 27f, footerLinePaint)
            cursorY = MARGIN_TOP + 8f
        }

        fun ensureSpace(neededHeight: Float) {
            if (cursorY + neededHeight > maxContentBottom) {
                startNextPage()
            }
        }

        for (section in sections) {
            val (r, g, b) = section.accentColorRgb
            val accentColor = Color.rgb(r, g, b)

            val sectionTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                textSize = 11.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val sectionSubtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TEXT_SECONDARY
                textSize = 8.6f
            }
            val accentBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accentColor
                style = Paint.Style.FILL
            }
            val sectionBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(22, r, g, b)
                style = Paint.Style.FILL
            }
            val sectionBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(70, r, g, b)
                style = Paint.Style.STROKE
                strokeWidth = 0.8f
            }

            val titleLayout = buildTextLayout(section.title, sectionTitlePaint, contentWidth - 24)
            val subLayout = if (section.subtitle.isNotBlank()) {
                buildTextLayout(section.subtitle, sectionSubtitlePaint, contentWidth - 24)
            } else null
            val headerHeight = titleLayout.height + (subLayout?.let { it.height + 3f } ?: 0f) + 14f

            ensureSpace(headerHeight + 24f)

            val stripRect = RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + headerHeight)
            canvas.drawRoundRect(stripRect, 6f, 6f, sectionBgPaint)
            canvas.drawRoundRect(stripRect, 6f, 6f, sectionBorderPaint)
            val barRect = RectF(MARGIN_X, cursorY, MARGIN_X + 5f, cursorY + headerHeight)
            canvas.drawRoundRect(barRect, 3f, 3f, accentBarPaint)

            canvas.save()
            canvas.translate(MARGIN_X + 13f, cursorY + 7f)
            titleLayout.draw(canvas)
            if (subLayout != null) {
                canvas.translate(0f, titleLayout.height + 3f)
                subLayout.draw(canvas)
            }
            canvas.restore()
            cursorY += headerHeight + 10f

            // Render KPI cards row (up to 4 cards per row)
            if (section.kpis.isNotEmpty()) {
                section.kpis.chunked(4).forEach { rowItems ->
                    val cardCount = rowItems.size
                    val gap = 8f
                    val cardW = (contentWidth - gap * (cardCount - 1)) / cardCount
                    val cardH = 58f
                    ensureSpace(cardH + 10f)
                    rowItems.forEachIndexed { idx, kpi ->
                        val left = MARGIN_X + idx * (cardW + gap)
                        drawKpiCard(canvas, left, cursorY, cardW, cardH, kpi)
                    }
                    cursorY += cardH + 10f
                }
            }

            // Render vector horizontal bar charts
            for (chart in section.barCharts) {
                if (chart.items.isNotEmpty()) {
                    cursorY = drawBarChartCard(
                        chart = chart,
                        contentWidth = contentWidth,
                        maxContentBottom = maxContentBottom,
                        startY = cursorY,
                        getCanvas = { canvas },
                        onNextPage = { startNextPage(); cursorY }
                    )
                }
            }

            // Render structured tables
            for (table in section.tables) {
                cursorY = drawStyledTable(
                    table = table,
                    contentWidth = contentWidth,
                    maxContentBottom = maxContentBottom,
                    startY = cursorY,
                    getCanvas = { canvas },
                    onNextPage = { startNextPage(); cursorY }
                )
            }

            // Render body lines (either markdown-parsed or clean paragraphs/bullets)
            if (section.bodyLines.isNotEmpty()) {
                if (section.parseMarkdownBlocks) {
                    // Compact semantic color legend strip for quick visual reading
                    ensureSpace(24f)
                    cursorY = drawColorLegendStrip(canvas, cursorY, contentWidth) + 8f

                    val blocks = parseMarkdownBlocks(section.bodyLines.joinToString("\n"))
                    var activeTone = AiBlockTone.NEUTRAL
                    var activeRgb = section.accentColorRgb
                    var paragraphIndex = 0
                    var tableCountInAnalysis = 0

                    for (block in blocks) {
                        when (block) {
                            is AiMarkdownBlock.Heading -> {
                                activeTone = if (block.tone != AiBlockTone.NEUTRAL) block.tone else {
                                    if (block.level == 1) AiBlockTone.SUMMARY else activeTone
                                }
                                activeRgb = toneRgb(activeTone)
                                val (hr, hg, hb) = activeRgb
                                val hColor = Color.rgb(hr, hg, hb)

                                when (block.level) {
                                    1 -> {
                                        val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = hColor
                                            textSize = 11.8f
                                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                        }
                                        val hLayout = buildTextLayout(block.text, hPaint, contentWidth - 26)
                                        val boxH = hLayout.height + 14f
                                        ensureSpace(boxH + 22f)
                                        cursorY += 8f
                                        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, hr, hg, hb) }
                                        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = Color.argb(85, hr, hg, hb)
                                            style = Paint.Style.STROKE
                                            strokeWidth = 0.8f
                                        }
                                        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hColor }
                                        val rect = RectF(MARGIN_X + 2f, cursorY, PAGE_WIDTH - MARGIN_X - 2f, cursorY + boxH)
                                        canvas.drawRoundRect(rect, 6f, 6f, bg)
                                        canvas.drawRoundRect(rect, 6f, 6f, border)
                                        canvas.drawRoundRect(
                                            RectF(MARGIN_X + 2f, cursorY, MARGIN_X + 7f, cursorY + boxH),
                                            3f, 3f, bar
                                        )
                                        canvas.save()
                                        canvas.translate(MARGIN_X + 15f, cursorY + 7f)
                                        hLayout.draw(canvas)
                                        canvas.restore()
                                        cursorY += boxH + 7f
                                        paragraphIndex = 0
                                    }
                                    2 -> {
                                        val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = hColor
                                            textSize = 10.2f
                                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                        }
                                        val hLayout = buildTextLayout(block.text, hPaint, contentWidth - 24)
                                        val pillH = hLayout.height + 8f
                                        ensureSpace(pillH + 14f)
                                        cursorY += 5f
                                        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(18, hr, hg, hb) }
                                        val rect = RectF(MARGIN_X + 6f, cursorY, PAGE_WIDTH - MARGIN_X - 6f, cursorY + pillH)
                                        canvas.drawRoundRect(rect, 4f, 4f, pillBg)
                                        val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = Color.argb(150, hr, hg, hb)
                                            strokeWidth = 1.1f
                                        }
                                        canvas.drawLine(MARGIN_X + 6f, cursorY + pillH, PAGE_WIDTH - MARGIN_X - 6f, cursorY + pillH, ulPaint)
                                        canvas.save()
                                        canvas.translate(MARGIN_X + 13f, cursorY + 4f)
                                        hLayout.draw(canvas)
                                        canvas.restore()
                                        cursorY += pillH + 5f
                                        paragraphIndex = 0
                                    }
                                    else -> {
                                        val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                            color = hColor
                                            textSize = 9.5f
                                            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                        }
                                        val hLayout = buildTextLayout(block.text, hPaint, contentWidth - 22)
                                        ensureSpace(hLayout.height + 10f)
                                        cursorY += 3f
                                        val miniBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hColor }
                                        canvas.drawRoundRect(
                                            RectF(MARGIN_X + 8f, cursorY + 1f, MARGIN_X + 11.2f, cursorY + hLayout.height),
                                            1.5f, 1.5f, miniBar
                                        )
                                        canvas.save()
                                        canvas.translate(MARGIN_X + 16f, cursorY)
                                        hLayout.draw(canvas)
                                        canvas.restore()
                                        cursorY += hLayout.height + 4f
                                    }
                                }
                            }
                            is AiMarkdownBlock.Callout -> {
                                val (cr, cg, cb) = toneRgb(block.tone)
                                val cColor = Color.rgb(cr, cg, cb)
                                val combined = "${block.label.uppercase(Locale.ROOT)} : ${block.text}"
                                val spanned = buildLabeledSpan(combined, block.label.length + 2, cColor)
                                val cPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = TEXT_PRIMARY
                                    textSize = 9.0f
                                }
                                val cLayout = buildStyledTextLayout(spanned, cPaint, contentWidth - 32)
                                val boxH = cLayout.height + 14f
                                ensureSpace(boxH + 8f)
                                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(24, cr, cg, cb) }
                                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = Color.argb(95, cr, cg, cb)
                                    style = Paint.Style.STROKE
                                    strokeWidth = 0.8f
                                }
                                val leftBar = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cColor }
                                val rect = RectF(MARGIN_X + 6f, cursorY, PAGE_WIDTH - MARGIN_X - 6f, cursorY + boxH)
                                canvas.drawRoundRect(rect, 5f, 5f, bg)
                                canvas.drawRoundRect(rect, 5f, 5f, border)
                                canvas.drawRoundRect(
                                    RectF(MARGIN_X + 6f, cursorY, MARGIN_X + 10.2f, cursorY + boxH),
                                    2.5f, 2.5f, leftBar
                                )
                                canvas.save()
                                canvas.translate(MARGIN_X + 18f, cursorY + 7f)
                                cLayout.draw(canvas)
                                canvas.restore()
                                cursorY += boxH + 7f
                            }
                            is AiMarkdownBlock.Bullet -> {
                                val (br, bgc, bb) = activeRgb
                                val bulletColor = Color.rgb(br, bgc, bb)
                                val colonIdx = block.text.indexOf(':')
                                val hasLabel = colonIdx in 2..36 && !block.text.substring(0, colonIdx).contains('.')
                                val bLayout = if (hasLabel) {
                                    buildStyledTextLayout(
                                        buildLabeledSpan(block.text, colonIdx + 1, bulletColor),
                                        bulletTextPaint,
                                        contentWidth - 30
                                    )
                                } else {
                                    buildTextLayout(block.text, bulletTextPaint, contentWidth - 30)
                                }
                                ensureSpace(bLayout.height + 6f)
                                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bulletColor }
                                canvas.drawCircle(MARGIN_X + 15f, cursorY + 5.6f, 2.4f, dotPaint)
                                canvas.save()
                                canvas.translate(MARGIN_X + 23f, cursorY)
                                bLayout.draw(canvas)
                                canvas.restore()
                                cursorY += bLayout.height + 4.8f
                            }
                            is AiMarkdownBlock.Paragraph -> {
                                val (pr, pg, pb) = activeRgb
                                val pToneColor = Color.rgb(pr, pg, pb)
                                val colonIdx = block.text.indexOf(':')
                                val hasLabel = colonIdx in 2..42 && !block.text.substring(0, colonIdx).contains('.')
                                val pLayout = if (hasLabel) {
                                    buildStyledTextLayout(
                                        buildLabeledSpan(block.text, colonIdx + 1, pToneColor),
                                        bodyPaint,
                                        contentWidth - 26
                                    )
                                } else {
                                    buildTextLayout(block.text, bodyPaint, contentWidth - 26)
                                }
                                val boxH = pLayout.height + 8f
                                ensureSpace(boxH + 6f)
                                // Subtle alternating tinted surface so adjacent paragraphs remain visually distinct
                                if (paragraphIndex % 2 == 1) {
                                    val altBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(10, pr, pg, pb) }
                                    canvas.drawRoundRect(
                                        RectF(MARGIN_X + 6f, cursorY - 2f, PAGE_WIDTH - MARGIN_X - 6f, cursorY + pLayout.height + 4f),
                                        4f, 4f, altBg
                                    )
                                }
                                if (activeTone != AiBlockTone.NEUTRAL) {
                                    val sidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.argb(120, pr, pg, pb)
                                    }
                                    canvas.drawRect(MARGIN_X + 8f, cursorY, MARGIN_X + 10.2f, cursorY + pLayout.height, sidePaint)
                                }
                                canvas.save()
                                canvas.translate(MARGIN_X + 16f, cursorY)
                                pLayout.draw(canvas)
                                canvas.restore()
                                cursorY += pLayout.height + 7.5f
                                paragraphIndex++
                            }
                            is AiMarkdownBlock.Table -> {
                                val tablePalette = when (tableCountInAnalysis % 4) {
                                    0 -> activeRgb
                                    1 -> Triple(29, 78, 216)
                                    2 -> Triple(15, 118, 110)
                                    else -> Triple(79, 70, 229)
                                }
                                tableCountInAnalysis++
                                val mdTable = AiPdfTable(
                                    headers = block.headers,
                                    rows = block.rows,
                                    headerColorRgb = tablePalette
                                )
                                cursorY = drawStyledTable(
                                    table = mdTable,
                                    contentWidth = contentWidth,
                                    maxContentBottom = maxContentBottom,
                                    startY = cursorY + 4f,
                                    getCanvas = { canvas },
                                    onNextPage = { startNextPage(); cursorY }
                                )
                            }
                        }
                    }
                } else {
                    for (line in section.bodyLines) {
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue
                        val isBullet = trimmed.startsWith("• ") || trimmed.startsWith("- ")
                        if (isBullet) {
                            val content = trimmed.drop(2).trim()
                            val bLayout = buildTextLayout(content, bulletTextPaint, contentWidth - 26)
                            ensureSpace(bLayout.height + 6f)
                            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                            canvas.drawCircle(MARGIN_X + 12f, cursorY + 5.5f, 2.2f, dotPaint)
                            canvas.save()
                            canvas.translate(MARGIN_X + 20f, cursorY)
                            bLayout.draw(canvas)
                            canvas.restore()
                            cursorY += bLayout.height + 4.5f
                        } else {
                            val pLayout = buildTextLayout(trimmed, bodyPaint, contentWidth - 14)
                            ensureSpace(pLayout.height + 6f)
                            canvas.save()
                            canvas.translate(MARGIN_X + 6f, cursorY)
                            pLayout.draw(canvas)
                            canvas.restore()
                            cursorY += pLayout.height + 5f
                        }
                    }
                }
            }

            cursorY += 10f
        }

        drawPageFooter(canvas, appName, footerNote, pageNumber, footerPaint, footerLinePaint)
        document.finishPage(currentPage)

        try {
            document.writeTo(outputStream)
        } finally {
            document.close()
        }
    }

    private fun drawHeaderBanner(
        canvas: Canvas,
        appName: String,
        documentTitle: String,
        subtitle: String,
        generatedAt: String,
        contentWidth: Int,
        headerMetaPills: List<String>,
        avatarBitmap: Bitmap?
    ): Float {
        val bannerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMERALD_DARK }
        val accentStrip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = EMERALD_ACCENT }
        val brandPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(167, 243, 208)
            textSize = 9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 15.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 240, 232)
            textSize = 9.5f
        }
        val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(46, 255, 255, 255)
        }
        val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        val avatarSpace = if (avatarBitmap != null) 70f else 0f
        val textWidth = (contentWidth - 32 - avatarSpace.toInt()).coerceAtLeast(160)
        val titleLayout = buildTextLayout(documentTitle, titlePaint, textWidth)
        val subText = listOfNotNull(subtitle.takeIf { it.isNotBlank() }, generatedAt).joinToString("  •  ")
        val subLayout = buildTextLayout(subText, subPaint, textWidth)
        val pillsHeight = if (headerMetaPills.isNotEmpty()) 22f else 0f
        val minAvatarHeight = if (avatarBitmap != null) 72f else 0f
        val bannerHeight = maxOf(
            24f + titleLayout.height + 4f + subLayout.height + pillsHeight + 16f,
            minAvatarHeight + 24f
        )

        val bannerRect = RectF(MARGIN_X, MARGIN_TOP, PAGE_WIDTH - MARGIN_X, MARGIN_TOP + bannerHeight)
        canvas.drawRoundRect(bannerRect, 12f, 12f, bannerBg)
        val leftBar = RectF(MARGIN_X, MARGIN_TOP, MARGIN_X + 7f, MARGIN_TOP + bannerHeight)
        canvas.drawRoundRect(leftBar, 4f, 4f, accentStrip)

        val textStartX = MARGIN_X + 18f
        canvas.drawText(appName.uppercase(Locale.getDefault()), textStartX, MARGIN_TOP + 18f, brandPaint)

        canvas.save()
        canvas.translate(textStartX, MARGIN_TOP + 24f)
        titleLayout.draw(canvas)
        canvas.translate(0f, titleLayout.height + 4f)
        subLayout.draw(canvas)
        canvas.restore()

        if (headerMetaPills.isNotEmpty()) {
            var pillX = textStartX
            val pillY = MARGIN_TOP + bannerHeight - 23f
            headerMetaPills.take(4).forEach { label ->
                val clean = label.trim().take(28)
                val tw = pillText.measureText(clean)
                val pw = tw + 14f
                if (pillX + pw <= PAGE_WIDTH - MARGIN_X - 12f - avatarSpace) {
                    val pRect = RectF(pillX, pillY, pillX + pw, pillY + 15f)
                    canvas.drawRoundRect(pRect, 7.5f, 7.5f, pillBg)
                    canvas.drawText(clean, pillX + 7f, pillY + 10.6f, pillText)
                    pillX += pw + 6f
                }
            }
        }

        if (avatarBitmap != null) {
            val size = 56f
            val cx = PAGE_WIDTH - MARGIN_X - 14f - size / 2f
            val cy = MARGIN_TOP + bannerHeight / 2f
            val radius = size / 2f
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
            }
            val dst = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
            val clipPath = Path().apply { addCircle(cx, cy, radius, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(avatarBitmap, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            canvas.restore()
            canvas.drawCircle(cx, cy, radius, ringPaint)
        }

        return MARGIN_TOP + bannerHeight + 14f
    }

    private fun drawKpiCard(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        height: Float,
        kpi: AiPdfKpiItem
    ) {
        val (r, g, b) = kpi.colorRgb
        val cardRect = RectF(left, top, left + width, top + height)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(18, r, g, b) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(95, r, g, b)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val topBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(r, g, b) }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(r, g, b)
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 7.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 6.9f
            textAlign = Paint.Align.CENTER
        }

        canvas.drawRoundRect(cardRect, 7f, 7f, bgPaint)
        canvas.drawRoundRect(cardRect, 7f, 7f, borderPaint)
        canvas.drawRoundRect(RectF(left, top, left + width, top + 4f), 3f, 3f, topBarPaint)

        val cx = left + width / 2f
        val pctMatch = Regex("^(\\d{1,3})\\s*%$").matchEntire(kpi.value.trim())
        canvas.drawText(kpi.value.take(14), cx, top + 23f, valuePaint)
        canvas.drawText(kpi.label.take(22), cx, top + 34f, labelPaint)
        if (pctMatch != null) {
            val pct = pctMatch.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: 0
            val barLeft = left + 12f
            val barRight = left + width - 12f
            val barTop = top + 39f
            val barBottom = barTop + 3.8f
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(38, r, g, b) }
            val fillWidth = (barRight - barLeft) * (pct / 100f)
            canvas.drawRoundRect(RectF(barLeft, barTop, barRight, barBottom), 2f, 2f, trackPaint)
            if (fillWidth > 0f) {
                canvas.drawRoundRect(RectF(barLeft, barTop, barLeft + fillWidth, barBottom), 2f, 2f, topBarPaint)
            }
            if (kpi.subtitle.isNotBlank()) {
                canvas.drawText(kpi.subtitle.take(24), cx, top + 50f, subPaint)
            }
        } else if (kpi.subtitle.isNotBlank()) {
            canvas.drawText(kpi.subtitle.take(24), cx, top + 46f, subPaint)
        }
    }

    private fun drawColorLegendStrip(canvas: Canvas, top: Float, contentWidth: Int): Float {
        val items = listOf(
            "Points forts" to Color.rgb(21, 128, 61),
            "Recommandations" to Color.rgb(29, 78, 216),
            "Suivi / Attention" to Color.rgb(180, 108, 12),
            "Priorités / Lacunes" to Color.rgb(185, 28, 28),
            "Synthèse" to Color.rgb(79, 70, 229)
        )
        val stripH = 19f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(245, 248, 247) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER_LIGHT
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 7.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val rect = RectF(MARGIN_X + 2f, top, MARGIN_X + contentWidth - 2f, top + stripH)
        canvas.drawRoundRect(rect, 5f, 5f, bgPaint)
        canvas.drawRoundRect(rect, 5f, 5f, borderPaint)

        val colW = (contentWidth - 16f) / items.size.toFloat()
        items.forEachIndexed { idx, (label, color) ->
            val x = MARGIN_X + 12f + idx * colW
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
            canvas.drawCircle(x, top + stripH / 2f, 3.2f, dotPaint)
            canvas.drawText(label, x + 7f, top + stripH / 2f + 2.6f, textPaint)
        }
        return top + stripH
    }

    private fun buildLabeledSpan(fullText: String, labelEndIndex: Int, labelColor: Int): SpannableString {
        val safeEnd = labelEndIndex.coerceIn(0, fullText.length)
        return SpannableString(fullText).apply {
            if (safeEnd > 0) {
                setSpan(StyleSpan(Typeface.BOLD), 0, safeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(labelColor), 0, safeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    private fun buildStyledTextLayout(text: CharSequence, paint: TextPaint, width: Int): StaticLayout {
        val safeWidth = width.coerceAtLeast(28)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(1.6f, 1.14f)
            .setIncludePad(false)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .build()
    }

    private fun drawBarChartCard(
        chart: AiPdfBarChart,
        contentWidth: Int,
        maxContentBottom: Float,
        startY: Float,
        getCanvas: () -> Canvas,
        onNextPage: () -> Float
    ): Float {
        if (chart.items.isEmpty()) return startY
        var y = startY
        val cardPaddingX = 12f
        val cardPaddingTop = 10f
        val cardPaddingBottom = 10f
        val innerWidth = (contentWidth - cardPaddingX * 2).toInt().coerceAtLeast(100)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = EMERALD_DARK
            textSize = 9.6f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 7.8f
        }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 7.9f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 7.6f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val legendPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 7.4f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(250, 252, 251) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER_LIGHT
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(230, 236, 233) }
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(220, 228, 224)
            strokeWidth = 0.6f
        }
        val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 6.8f
            textAlign = Paint.Align.CENTER
        }

        val hasSecondary = chart.items.any { it.secondaryValue != null }
        val titleLayout = buildTextLayout(chart.title, titlePaint, innerWidth)
        val subLayout = if (chart.subtitle.isNotBlank()) {
            buildTextLayout(chart.subtitle, subtitlePaint, innerWidth)
        } else null
        val hasLegend = chart.primaryLegend.isNotBlank() || (hasSecondary && chart.secondaryLegend.isNotBlank())

        val rowHeight = if (hasSecondary) 26f else 19f
        val rowGap = 5f
        val headerH = titleLayout.height + (subLayout?.let { it.height + 2f } ?: 0f) + (if (hasLegend) 16f else 4f) + 6f
        val axisH = 14f
        val totalCardH = cardPaddingTop + headerH + chart.items.size * rowHeight + (chart.items.size - 1).coerceAtLeast(0) * rowGap + axisH + cardPaddingBottom

        // Move whole chart card to next page if it doesn't fit
        if (y + totalCardH > maxContentBottom && y > MARGIN_TOP + 20f) {
            y = onNextPage()
        }

        val cardTop = y
        val cardLeft = MARGIN_X
        val cardRight = MARGIN_X + contentWidth
        val cardRect = RectF(cardLeft, cardTop, cardRight, cardTop + totalCardH)
        val canvas = getCanvas()
        canvas.drawRoundRect(cardRect, 7f, 7f, bgPaint)
        canvas.drawRoundRect(cardRect, 7f, 7f, borderPaint)

        var cy = cardTop + cardPaddingTop
        canvas.save()
        canvas.translate(cardLeft + cardPaddingX, cy)
        titleLayout.draw(canvas)
        cy += titleLayout.height
        if (subLayout != null) {
            canvas.translate(0f, titleLayout.height + 2f)
            subLayout.draw(canvas)
            cy += subLayout.height + 2f
        }
        canvas.restore()

        if (hasLegend) {
            cy += 6f
            var lx = cardLeft + cardPaddingX
            if (chart.primaryLegend.isNotBlank()) {
                val (pr, pg, pb) = chart.primaryColorRgb
                val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(pr, pg, pb) }
                canvas.drawRoundRect(RectF(lx, cy, lx + 10f, cy + 6f), 2f, 2f, dotP)
                canvas.drawText(chart.primaryLegend.take(36), lx + 14f, cy + 6f, legendPaint)
                lx += 14f + legendPaint.measureText(chart.primaryLegend.take(36)) + 18f
            }
            if (hasSecondary && chart.secondaryLegend.isNotBlank()) {
                val (sr, sg, sb) = chart.secondaryColorRgb
                val dotS = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(sr, sg, sb) }
                canvas.drawRoundRect(RectF(lx, cy, lx + 10f, cy + 6f), 2f, 2f, dotS)
                canvas.drawText(chart.secondaryLegend.take(36), lx + 14f, cy + 6f, legendPaint)
            }
            cy += 10f
        } else {
            cy += 4f
        }
        cy += 6f

        val labelColW = (innerWidth * 0.31f).coerceIn(105f, 165f)
        val valueColW = 58f
        val barAreaLeft = cardLeft + cardPaddingX + labelColW + 6f
        val barAreaRight = cardRight - cardPaddingX - valueColW - 4f
        val barAreaW = (barAreaRight - barAreaLeft).coerceAtLeast(60f)
        val maxVal = chart.maxValue.coerceAtLeast(1f)

        // Vertical grid lines (0%, 25%, 50%, 75%, 100%)
        val barsStartY = cy
        val barsEndY = barsStartY + chart.items.size * rowHeight + (chart.items.size - 1).coerceAtLeast(0) * rowGap
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { frac ->
            val gx = barAreaLeft + barAreaW * frac
            canvas.drawLine(gx, barsStartY - 2f, gx, barsEndY, gridPaint)
            val tickVal = maxVal * frac
            val tickText = if (tickVal % 1f == 0f) tickVal.toInt().toString() else String.format(Locale.US, "%.1f", tickVal)
            canvas.drawText(tickText, gx, barsEndY + 10f, axisLabelPaint)
        }

        chart.items.forEachIndexed { idx, item ->
            val ry = barsStartY + idx * (rowHeight + rowGap)
            val (pr, pg, pb) = item.colorRgb
            val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(pr, pg, pb) }

            val itemLabelLayout = buildTextLayout(item.label.take(36), labelPaint, labelColW.toInt())
            val labelOffsetY = (rowHeight - itemLabelLayout.height) / 2f
            canvas.save()
            canvas.translate(cardLeft + cardPaddingX, ry + labelOffsetY.coerceAtLeast(0f))
            itemLabelLayout.draw(canvas)
            canvas.restore()

            if (hasSecondary) {
                val barH = 9f
                val b1Top = ry + 3f
                canvas.drawRoundRect(RectF(barAreaLeft, b1Top, barAreaRight, b1Top + barH), 3f, 3f, trackPaint)
                val w1 = (barAreaW * (item.value.coerceIn(0f, maxVal) / maxVal))
                if (w1 > 0.5f) {
                    canvas.drawRoundRect(RectF(barAreaLeft, b1Top, barAreaLeft + w1, b1Top + barH), 3f, 3f, primaryPaint)
                }
                valuePaint.color = Color.rgb(pr, pg, pb)
                canvas.drawText(item.valueText.take(14), barAreaRight + 6f, b1Top + barH - 1.2f, valuePaint)

                val secVal = item.secondaryValue
                if (secVal != null) {
                    val (sr, sg, sb) = item.secondaryColorRgb ?: chart.secondaryColorRgb
                    val secondaryPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(sr, sg, sb) }
                    val b2Top = b1Top + barH + 3f
                    canvas.drawRoundRect(RectF(barAreaLeft, b2Top, barAreaRight, b2Top + barH), 3f, 3f, trackPaint)
                    val w2 = (barAreaW * (secVal.coerceIn(0f, maxVal) / maxVal))
                    if (w2 > 0.5f) {
                        canvas.drawRoundRect(RectF(barAreaLeft, b2Top, barAreaLeft + w2, b2Top + barH), 3f, 3f, secondaryPaint)
                    }
                    valuePaint.color = Color.rgb(sr, sg, sb)
                    canvas.drawText(item.secondaryValueText.take(14), barAreaRight + 6f, b2Top + barH - 1.2f, valuePaint)
                }
            } else {
                val barH = 11f
                val bTop = ry + (rowHeight - barH) / 2f
                canvas.drawRoundRect(RectF(barAreaLeft, bTop, barAreaRight, bTop + barH), 3.5f, 3.5f, trackPaint)
                val w = (barAreaW * (item.value.coerceIn(0f, maxVal) / maxVal))
                if (w > 0.5f) {
                    canvas.drawRoundRect(RectF(barAreaLeft, bTop, barAreaLeft + w, bTop + barH), 3.5f, 3.5f, primaryPaint)
                }
                valuePaint.color = Color.rgb(pr, pg, pb)
                canvas.drawText(item.valueText.take(14), barAreaRight + 6f, bTop + barH - 1.8f, valuePaint)
            }
        }

        return cardTop + totalCardH + 10f
    }

    private fun drawStyledTable(
        table: AiPdfTable,
        contentWidth: Int,
        maxContentBottom: Float,
        startY: Float,
        getCanvas: () -> Canvas,
        onNextPage: () -> Float
    ): Float {
        if (table.headers.isEmpty()) return startY
        var y = startY
        val colCount = table.headers.size
        val weights = if (table.columnWeights.size == colCount) {
            table.columnWeights
        } else {
            List(colCount) { 1f }
        }
        val totalWeight = weights.sum().coerceAtLeast(1f)
        val colWidths = weights.map { (contentWidth * (it / totalWeight)).toInt().coerceAtLeast(36) }
        // Adjust last col to match exact contentWidth
        val adjustedWidths = colWidths.toMutableList()
        val diff = contentWidth - adjustedWidths.sum()
        if (adjustedWidths.isNotEmpty()) {
            adjustedWidths[adjustedWidths.lastIndex] = (adjustedWidths.last() + diff).coerceAtLeast(32)
        }

        val (hr, hg, hb) = table.headerColorRgb
        val headerBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(hr, hg, hb) }
        val zebraPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ZEBRA_BG }
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER_LIGHT
            style = Paint.Style.STROKE
            strokeWidth = 0.7f
        }
        val tableTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(hr, hg, hb)
            textSize = 9.8f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val tableSubPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_SECONDARY
            textSize = 8f
        }
        val headerTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.2f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val cellTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = TEXT_PRIMARY
            textSize = 8.1f
        }

        if (table.title.isNotBlank()) {
            val tLayout = buildTextLayout(table.title, tableTitlePaint, contentWidth)
            val sLayout = if (table.subtitle.isNotBlank()) {
                buildTextLayout(table.subtitle, tableSubPaint, contentWidth)
            } else null
            val need = tLayout.height + (sLayout?.height ?: 0) + 36f
            if (y + need > maxContentBottom) {
                y = onNextPage()
            }
            getCanvas().save()
            getCanvas().translate(MARGIN_X, y)
            tLayout.draw(getCanvas())
            if (sLayout != null) {
                getCanvas().translate(0f, tLayout.height + 2f)
                sLayout.draw(getCanvas())
            }
            getCanvas().restore()
            y += tLayout.height + (sLayout?.let { it.height + 2f } ?: 0f) + 5f
        }

        fun drawHeaderRow(targetY: Float): Float {
            val layouts = table.headers.mapIndexed { idx, h ->
                buildTextLayout(h, headerTextPaint, adjustedWidths[idx] - 8)
            }
            val rowH = (layouts.maxOfOrNull { it.height } ?: 12) + 12f
            val canvas = getCanvas()
            canvas.drawRect(MARGIN_X, targetY, MARGIN_X + contentWidth, targetY + rowH, headerBgPaint)
            var x = MARGIN_X
            layouts.forEachIndexed { idx, layout ->
                canvas.save()
                canvas.translate(x + 4f, targetY + 6f)
                layout.draw(canvas)
                canvas.restore()
                x += adjustedWidths[idx]
            }
            canvas.drawRect(MARGIN_X, targetY, MARGIN_X + contentWidth, targetY + rowH, borderPaint)
            return targetY + rowH
        }

        // Keep header with at least one row
        val headerPreviewH = 28f
        if (y + headerPreviewH + 22f > maxContentBottom) {
            y = onNextPage()
        }
        y = drawHeaderRow(y)

        table.rows.forEachIndexed { rowIdx, row ->
            val cellLayouts = adjustedWidths.mapIndexed { idx, cw ->
                val text = row.getOrElse(idx) { "" }
                val isStatus = table.statusColumnIndex == idx
                val paintToUse = if (isStatus) {
                    TextPaint(cellTextPaint).apply {
                        color = resolveStatusColor(text)
                        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    }
                } else cellTextPaint
                buildTextLayout(text, paintToUse, cw - 8)
            }
            val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 11) + 10f
            if (y + rowH > maxContentBottom) {
                y = onNextPage()
                y = drawHeaderRow(y)
            }

            val canvas = getCanvas()
            val rowBg = if (rowIdx % 2 == 1) zebraPaint else whitePaint
            canvas.drawRect(MARGIN_X, y, MARGIN_X + contentWidth, y + rowH, rowBg)

            var x = MARGIN_X
            cellLayouts.forEachIndexed { idx, layout ->
                val isStatus = table.statusColumnIndex == idx
                if (isStatus) {
                    val statusColor = resolveStatusColor(row.getOrElse(idx) { "" })
                    val tintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(
                            24,
                            Color.red(statusColor),
                            Color.green(statusColor),
                            Color.blue(statusColor)
                        )
                    }
                    canvas.drawRect(x, y, x + adjustedWidths[idx], y + rowH, tintPaint)
                }
                canvas.save()
                canvas.translate(x + 4f, y + 5f)
                layout.draw(canvas)
                canvas.restore()
                if (idx > 0) {
                    canvas.drawLine(x, y, x, y + rowH, borderPaint)
                }
                x += adjustedWidths[idx]
            }
            canvas.drawRect(MARGIN_X, y, MARGIN_X + contentWidth, y + rowH, borderPaint)
            y += rowH
        }

        return y + 10f
    }

    internal fun resolveStatusColor(statusText: String): Int {
        val lower = statusText.lowercase(Locale.ROOT)
        return when {
            lower.contains("non fait") || lower.contains("absent") || lower.contains("not taken") ||
                lower.contains("لم يُنجز") || lower.contains("soutien") || lower.contains("priorit") ||
                lower.contains("catégorie 3") || lower.contains("cat. 3") || lower.contains("دعم") -> Color.rgb(185, 28, 28)
            lower.contains("échou") || lower.contains("echou") || lower.contains("fail") ||
                lower.contains("insuff") || lower.contains("راسب") -> Color.rgb(217, 70, 56)
            lower.contains("réussi") || lower.contains("reussi") || lower.contains("pass") ||
                lower.contains("acquis") || lower.contains("excellent") || lower.contains("consolid") ||
                lower.contains("approfond") || lower.contains("catégorie 1") || lower.contains("cat. 1") ||
                lower.contains("ناجح") || lower.contains("تعميق") -> Color.rgb(21, 128, 61)
            lower.contains("moyen") || lower.contains("amélior") || lower.contains("amelior") ||
                lower.contains("renforc") || lower.contains("catégorie 2") || lower.contains("cat. 2") ||
                lower.contains("تقوية") -> Color.rgb(180, 108, 12)
            else -> TEXT_PRIMARY
        }
    }

    private fun drawPageFooter(
        canvas: Canvas,
        appName: String,
        footerNote: String,
        pageNumber: Int,
        paint: Paint,
        linePaint: Paint
    ) {
        val lineY = PAGE_HEIGHT - 30f
        canvas.drawLine(MARGIN_X, lineY, PAGE_WIDTH - MARGIN_X, lineY, linePaint)
        val textY = PAGE_HEIGHT - 16f
        val leftText = if (footerNote.isNotBlank()) "$appName • $footerNote" else appName
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(leftText.take(78), MARGIN_X, textY, paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Page $pageNumber", PAGE_WIDTH - MARGIN_X, textY, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun buildTextLayout(text: String, paint: TextPaint, width: Int): StaticLayout {
        val safeWidth = width.coerceAtLeast(28)
        return StaticLayout.Builder.obtain(text, 0, text.length, paint, safeWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(1.5f, 1.12f)
            .setIncludePad(false)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .build()
    }
}
