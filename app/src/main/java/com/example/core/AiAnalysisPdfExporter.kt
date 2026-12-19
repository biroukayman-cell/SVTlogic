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
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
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

data class AiPdfSection(
    val title: String,
    val bodyLines: List<String> = emptyList(),
    val accentColorRgb: Triple<Int, Int, Int> = Triple(18, 92, 62),
    val subtitle: String = "",
    val kpis: List<AiPdfKpiItem> = emptyList(),
    val tables: List<AiPdfTable> = emptyList(),
    val parseMarkdownBlocks: Boolean = false
)

sealed class AiMarkdownBlock {
    data class Heading(val level: Int, val text: String) : AiMarkdownBlock()
    data class Bullet(val text: String) : AiMarkdownBlock()
    data class Paragraph(val text: String) : AiMarkdownBlock()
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
     * Parses free-form / Markdown text (headings, bullets, and pipe-delimited tables)
     * into structured blocks so pasted AI analyses render cleanly inside the PDF.
     */
    fun parseMarkdownBlocks(rawText: String): List<AiMarkdownBlock> {
        val lines = rawText.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<AiMarkdownBlock>()
        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }

            // Detect Markdown table: header row with '|' followed by separator row '---|---'
            if (trimmed.contains('|') && i + 1 < lines.size && isMarkdownTableSeparator(lines[i + 1])) {
                val headers = splitMarkdownTableRow(trimmed)
                i += 2
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowLine = lines[i].trim()
                    if (rowLine.isEmpty() || !rowLine.contains('|')) break
                    val cells = splitMarkdownTableRow(rowLine)
                    if (cells.isNotEmpty()) {
                        val normalized = if (cells.size < headers.size) {
                            cells + List(headers.size - cells.size) { "" }
                        } else {
                            cells.take(headers.size)
                        }
                        rows.add(normalized)
                    }
                    i++
                }
                if (headers.isNotEmpty() && rows.isNotEmpty()) {
                    blocks.add(AiMarkdownBlock.Table(headers = headers, rows = rows))
                }
                continue
            }

            when {
                trimmed.startsWith("### ") -> blocks.add(
                    AiMarkdownBlock.Heading(3, stripInlineMarkdown(trimmed.removePrefix("### ").trim()))
                )
                trimmed.startsWith("## ") -> blocks.add(
                    AiMarkdownBlock.Heading(2, stripInlineMarkdown(trimmed.removePrefix("## ").trim()))
                )
                trimmed.startsWith("# ") -> blocks.add(
                    AiMarkdownBlock.Heading(1, stripInlineMarkdown(trimmed.removePrefix("# ").trim()))
                )
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> blocks.add(
                    AiMarkdownBlock.Bullet(stripInlineMarkdown(trimmed.drop(2).trim()))
                )
                Regex("^\\d+\\.\\s+.*").matches(trimmed) -> blocks.add(
                    AiMarkdownBlock.Bullet(stripInlineMarkdown(trimmed))
                )
                else -> blocks.add(
                    AiMarkdownBlock.Paragraph(stripInlineMarkdown(trimmed))
                )
            }
            i++
        }
        return blocks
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

    private fun stripInlineMarkdown(text: String): String {
        return text
            .replace(Regex("\\*\\*(.*?)\\*\\*"), "$1")
            .replace(Regex("__(.*?)__"), "$1")
            .replace(Regex("`(.*?)`"), "$1")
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
                    val cardH = 54f
                    ensureSpace(cardH + 10f)
                    rowItems.forEachIndexed { idx, kpi ->
                        val left = MARGIN_X + idx * (cardW + gap)
                        drawKpiCard(canvas, left, cursorY, cardW, cardH, kpi)
                    }
                    cursorY += cardH + 10f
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
                    val blocks = parseMarkdownBlocks(section.bodyLines.joinToString("\n"))
                    for (block in blocks) {
                        when (block) {
                            is AiMarkdownBlock.Heading -> {
                                val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = if (block.level <= 2) accentColor else TEXT_PRIMARY
                                    textSize = when (block.level) {
                                        1 -> 11.2f
                                        2 -> 10.4f
                                        else -> 9.8f
                                    }
                                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                }
                                val hLayout = buildTextLayout(block.text, hPaint, contentWidth - 16)
                                ensureSpace(hLayout.height + 10f)
                                cursorY += 4f
                                canvas.save()
                                canvas.translate(MARGIN_X + 6f, cursorY)
                                hLayout.draw(canvas)
                                canvas.restore()
                                cursorY += hLayout.height + 4f
                                if (block.level <= 2) {
                                    val ulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                        color = Color.argb(90, r, g, b)
                                        strokeWidth = 0.8f
                                    }
                                    canvas.drawLine(MARGIN_X + 6f, cursorY - 2f, PAGE_WIDTH - MARGIN_X - 6f, cursorY - 2f, ulPaint)
                                    cursorY += 3f
                                }
                            }
                            is AiMarkdownBlock.Bullet -> {
                                val bLayout = buildTextLayout(block.text, bulletTextPaint, contentWidth - 26)
                                ensureSpace(bLayout.height + 6f)
                                val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
                                canvas.drawCircle(MARGIN_X + 12f, cursorY + 5.5f, 2.3f, dotPaint)
                                canvas.save()
                                canvas.translate(MARGIN_X + 20f, cursorY)
                                bLayout.draw(canvas)
                                canvas.restore()
                                cursorY += bLayout.height + 4.5f
                            }
                            is AiMarkdownBlock.Paragraph -> {
                                val pLayout = buildTextLayout(block.text, bodyPaint, contentWidth - 14)
                                ensureSpace(pLayout.height + 6f)
                                canvas.save()
                                canvas.translate(MARGIN_X + 6f, cursorY)
                                pLayout.draw(canvas)
                                canvas.restore()
                                cursorY += pLayout.height + 5f
                            }
                            is AiMarkdownBlock.Table -> {
                                val mdTable = AiPdfTable(
                                    headers = block.headers,
                                    rows = block.rows,
                                    headerColorRgb = section.accentColorRgb
                                )
                                cursorY = drawStyledTable(
                                    table = mdTable,
                                    contentWidth = contentWidth,
                                    maxContentBottom = maxContentBottom,
                                    startY = cursorY + 3f,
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
        canvas.drawText(kpi.value.take(14), cx, top + 24f, valuePaint)
        canvas.drawText(kpi.label.take(22), cx, top + 36f, labelPaint)
        if (kpi.subtitle.isNotBlank()) {
            canvas.drawText(kpi.subtitle.take(24), cx, top + 46f, subPaint)
        }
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
                lower.contains("لم يُنجز") -> Color.rgb(185, 28, 28)
            lower.contains("échou") || lower.contains("echou") || lower.contains("fail") ||
                lower.contains("insuff") || lower.contains("renforc") || lower.contains("راسب") -> Color.rgb(217, 70, 56)
            lower.contains("réussi") || lower.contains("reussi") || lower.contains("pass") ||
                lower.contains("acquis") || lower.contains("excellent") || lower.contains("ناجح") -> Color.rgb(21, 128, 61)
            lower.contains("moyen") || lower.contains("amélior") || lower.contains("amelior") -> Color.rgb(180, 108, 12)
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
