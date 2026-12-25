package com.example.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import com.example.R
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Clean, visual PDF exporter for QCM & Exam pedagogical analysis.
 * Uses the bundled Plus Jakarta Sans font, 3 vector charts, minimal tables,
 * and strictly pedagogical wording (no technical/quota terms).
 */
object QcmExamPdfExporter {

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN_X = 32f
    private const val MARGIN_TOP = 28f
    private const val MARGIN_BOTTOM = 42f
    private const val CONTENT_W = PAGE_W - 2f * MARGIN_X

    // Brand & Semantic Palette
    private val EMERALD_DEEP = Color.rgb(11, 79, 55)
    private val EMERALD_MID = Color.rgb(17, 122, 83)
    private val EMERALD_SOFT = Color.rgb(236, 253, 245)
    private val EMERALD_BORDER = Color.rgb(167, 243, 208)

    private val CAT_MASTERED = Color.rgb(21, 128, 61)
    private val CAT_MASTERED_BG = Color.rgb(240, 253, 244)
    private val CAT_IN_PROGRESS = Color.rgb(180, 108, 12)
    private val CAT_IN_PROGRESS_BG = Color.rgb(255, 251, 235)
    private val CAT_NOT_MASTERED = Color.rgb(185, 28, 28)
    private val CAT_NOT_MASTERED_BG = Color.rgb(254, 242, 242)

    private val BLUE_QCM = Color.rgb(29, 78, 216)
    private val BLUE_SOFT = Color.rgb(239, 246, 255)
    private val INK_PRIMARY = Color.rgb(20, 30, 26)
    private val INK_SECONDARY = Color.rgb(86, 98, 92)
    private val INK_MUTED = Color.rgb(130, 142, 136)
    private val SURFACE_CARD = Color.rgb(250, 252, 251)
    private val SURFACE_TRACK = Color.rgb(232, 238, 235)
    private val BORDER_LIGHT = Color.rgb(217, 226, 221)
    private val WHITE = Color.WHITE

    private data class FontSet(
        val regular: Typeface,
        val bold: Typeface
    )

    fun exportReport(
        context: Context,
        teacherName: String,
        report: QcmExamAnalysisReport
    ): Result<AiPdfDownloadResult> {
        return try {
            val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
                prefix = "Analyse_Pedagogique",
                subjectName = when (report.scope) {
                    is QcmExamScope.AllClasses -> "Toutes_Classes"
                    is QcmExamScope.SingleClass -> report.scope.svtClass.name
                }
            )
            val baseFont = runCatching {
                ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
            }.getOrNull() ?: Typeface.DEFAULT
            val fonts = FontSet(
                regular = Typeface.create(baseFont, Typeface.NORMAL),
                bold = Typeface.create(baseFont, Typeface.BOLD)
            )
            val generatedDate = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date())
            val safeTeacher = teacherName.ifBlank { "Enseignant SVT" }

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
                            writeVisualPdf(out, fonts, safeTeacher, generatedDate, report)
                        } ?: throw IllegalStateException("Impossible d'ouvrir le fichier PDF")

                        val doneValues = ContentValues().apply {
                            put(MediaStore.Downloads.IS_PENDING, 0)
                        }
                        resolver.update(itemUri, doneValues, null, null)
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
                writeVisualPdf(out, fonts, safeTeacher, generatedDate, report)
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

    private fun writeVisualPdf(
        outputStream: OutputStream,
        fonts: FontSet,
        teacherName: String,
        generatedDate: String,
        report: QcmExamAnalysisReport
    ) {
        val doc = PdfDocument()
        val writer = VisualPdfWriter(doc, fonts, report.scopeLabel)

        try {
            // ---------------- PAGE 1: Header + KPIs + 3 Core Vector Charts ----------------
            writer.startNewPage()
            drawHeaderBanner(writer.canvas, fonts, teacherName, generatedDate, report, writer)
            writer.y += 14f

            drawKpiRow(writer.canvas, fonts, report, writer.y)
            writer.y += 66f

            // Chart 1: Donut Chart — 3 Levels of Mastery
            drawMasteryDonutCard(writer.canvas, fonts, report, writer.y)
            writer.y += 196f

            // Chart 2: Horizontal Bar Chart — Effect of Pre-Exam QCM Preparation
            drawQcmImpactChartCard(writer.canvas, fonts, report, writer.y)
            writer.y += 192f

            // Chart 3: Vertical Column Chart — Exam Score Distribution
            drawDistributionChartCard(writer.canvas, fonts, report, writer.y)
            writer.y += 186f

            // ---------------- Optional Multi-Class & Multi-Exam Visual Cards ----------------
            val hasClassChart = report.classSummaries.size > 1
            val hasExamTrend = report.columnStats.size >= 2
            if (hasClassChart || hasExamTrend) {
                writer.startNewPage()
                drawCompactPageHeader(writer, "Analyses comparatives")
                if (hasClassChart) {
                    val cardH = 56f + report.classSummaries.size * 34f + 16f
                    writer.ensureSpace(cardH)
                    drawClassComparisonChartCard(writer.canvas, fonts, report, writer.y, cardH)
                    writer.y += cardH + 16f
                }
                if (hasExamTrend) {
                    val cardH = 192f
                    writer.ensureSpace(cardH)
                    drawExamProgressionChartCard(writer.canvas, fonts, report, writer.y, cardH)
                    writer.y += cardH + 16f
                }
            }

            // ---------------- Student Lists Grouped by 3 Categories (Minimal Visual Cards) ----------------
            if (report.categoryGroups.any { it.students.isNotEmpty() }) {
                writer.ensureSpace(220f, startFreshIfUsed = !hasClassChart && !hasExamTrend)
                if (writer.y <= MARGIN_TOP + 6f) {
                    drawCompactPageHeader(writer, "Répartition des élèves par niveau de maîtrise")
                } else {
                    drawSectionHeading(
                        writer,
                        "Répartition des élèves par niveau de maîtrise",
                        "Les élèves sans participation aux QCM sont intégrés à la catégorie « Non maîtrisé »."
                    )
                }

                val showClassTag = report.scope is QcmExamScope.AllClasses
                for (group in report.categoryGroups) {
                    if (group.students.isEmpty()) continue
                    drawCategoryStudentList(writer, fonts, group, showClassTag)
                    writer.y += 12f
                }
            }

            // ---------------- Concise Pedagogical Action Plan ----------------
            val actionBlockH = 178f
            val hasTopicsBlock = hasRevisitTopics(report)
            writer.ensureSpace(actionBlockH + if (hasTopicsBlock) 92f else 0f)
            drawSectionHeading(
                writer,
                "Pistes d'accompagnement pédagogique",
                "Actions concrètes pour consolider les acquis et préparer la prochaine évaluation."
            )
            drawActionCards(writer.canvas, fonts, report, writer.y)
            writer.y += 128f

            if (hasTopicsBlock) {
                drawRevisitTopicsCard(writer, fonts, report)
            }

            writer.finishCurrentPage()
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }

    private class VisualPdfWriter(
        private val doc: PdfDocument,
        val fonts: FontSet,
        private val scopeLabel: String
    ) {
        private var currentPage: PdfDocument.Page? = null
        var pageNumber: Int = 0
            private set
        var y: Float = MARGIN_TOP
        val canvas: Canvas
            get() = currentPage!!.canvas

        fun startNewPage() {
            finishCurrentPage()
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
            currentPage = doc.startPage(info)
            y = MARGIN_TOP
            // Subtle white canvas background
            canvas.drawColor(WHITE)
        }

        fun ensureSpace(needed: Float, startFreshIfUsed: Boolean = false) {
            val remaining = (PAGE_H - MARGIN_BOTTOM) - y
            if (startFreshIfUsed && y > MARGIN_TOP + 8f) {
                startNewPage()
            } else if (remaining < needed) {
                startNewPage()
            }
        }

        fun finishCurrentPage() {
            val page = currentPage ?: return
            drawFooter(page.canvas, fonts, scopeLabel, pageNumber)
            doc.finishPage(page)
            currentPage = null
        }
    }

    private fun drawFooter(canvas: Canvas, fonts: FontSet, scopeLabel: String, pageNumber: Int) {
        val lineY = PAGE_H - 30f
        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BORDER_LIGHT
            strokeWidth = 0.8f
        }
        canvas.drawLine(MARGIN_X, lineY, PAGE_W - MARGIN_X, lineY, linePaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 7.8f
            color = INK_MUTED
        }
        canvas.drawText("BioTerre SVT • Rapport pédagogique", MARGIN_X, lineY + 13f, textPaint)

        val scopeW = textPaint.measureText(scopeLabel)
        canvas.drawText(scopeLabel, (PAGE_W - scopeW) / 2f, lineY + 13f, textPaint)

        val pageLabel = "Page $pageNumber"
        val pageW = textPaint.measureText(pageLabel)
        textPaint.typeface = fonts.bold
        textPaint.color = EMERALD_DEEP
        canvas.drawText(pageLabel, PAGE_W - MARGIN_X - pageW, lineY + 13f, textPaint)
    }

    private fun drawCompactPageHeader(writer: VisualPdfWriter, title: String) {
        val c = writer.canvas
        val barRect = RectF(MARGIN_X, writer.y, MARGIN_X + 4f, writer.y + 22f)
        c.drawRoundRect(barRect, 2f, 2f, fillPaint(EMERALD_MID))

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = writer.fonts.bold
            textSize = 14.5f
            color = EMERALD_DEEP
        }
        c.drawText(title, MARGIN_X + 12f, writer.y + 16f, titlePaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = writer.fonts.bold
            textSize = 8.5f
            color = INK_MUTED
        }
        val brand = "BioTerre SVT"
        c.drawText(brand, PAGE_W - MARGIN_X - brandPaint.measureText(brand), writer.y + 15f, brandPaint)

        val lineY = writer.y + 29f
        c.drawLine(MARGIN_X, lineY, PAGE_W - MARGIN_X, lineY, strokePaint(BORDER_LIGHT, 0.8f))
        writer.y = lineY + 14f
    }

    private fun drawSectionHeading(writer: VisualPdfWriter, title: String, subtitle: String) {
        val c = writer.canvas
        val barRect = RectF(MARGIN_X, writer.y + 2f, MARGIN_X + 4f, writer.y + 18f)
        c.drawRoundRect(barRect, 2f, 2f, fillPaint(EMERALD_MID))

        val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = writer.fonts.bold
            textSize = 12.5f
            color = EMERALD_DEEP
        }
        c.drawText(title, MARGIN_X + 11f, writer.y + 15f, tPaint)

        val sPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = writer.fonts.regular
            textSize = 8.2f
            color = INK_SECONDARY
        }
        c.drawText(subtitle, MARGIN_X + 11f, writer.y + 27f, sPaint)
        writer.y += 38f
    }

    private fun drawHeaderBanner(
        canvas: Canvas,
        fonts: FontSet,
        teacherName: String,
        generatedDate: String,
        report: QcmExamAnalysisReport,
        writer: VisualPdfWriter
    ) {
        val examLabels = report.selectedExamColumns.joinToString(" • ") { it.label }.take(52)
        val hasChapters = report.chaptersInput.isNotBlank()
        val bannerH = if (hasChapters) 120f else 104f
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + bannerH)

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                EMERALD_DEEP, EMERALD_MID, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, 14f, 14f, bgPaint)

        // Subtle decorative translucent circles on the right
        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(rect, 14f, 14f, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        val decoPaint = fillPaint(Color.argb(24, 255, 255, 255))
        canvas.drawCircle(rect.right - 22f, rect.top + 18f, 66f, decoPaint)
        canvas.drawCircle(rect.right - 72f, rect.bottom + 24f, 52f, decoPaint)
        canvas.restore()

        val x = rect.left + 20f
        // Eyebrow badge
        val badgeRect = RectF(x, rect.top + 14f, x + 90f, rect.top + 30f)
        canvas.drawRoundRect(badgeRect, 8f, 8f, fillPaint(Color.argb(46, 255, 255, 255)))
        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 7.8f
            color = WHITE
        }
        canvas.drawText("BIOTERRE SVT", x + 12f, rect.top + 25f, badgePaint)

        // Date on right
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 8.4f
            color = Color.argb(225, 255, 255, 255)
        }
        val dateText = "Édité le $generatedDate"
        canvas.drawText(dateText, rect.right - 20f - datePaint.measureText(dateText), rect.top + 25f, datePaint)

        // Main title
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 19.5f
            color = WHITE
        }
        canvas.drawText("Rapport d'analyse pédagogique", x, rect.top + 56f, titlePaint)

        // Subtitle
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 9.8f
            color = Color.argb(228, 232, 248, 240)
        }
        canvas.drawText("Suivi des QCM préparatoires et des résultats du contrôle continu", x, rect.top + 73f, subPaint)

        // Pure pedagogical metadata pills
        var pillX = x
        val pillY = rect.top + 84f
        val pills = listOf(
            "Prof. : $teacherName",
            "Périmètre : ${report.scopeLabel}",
            "Évaluation : $examLabels"
        )
        for (text in pills) {
            val clipped = ellipsizeText(text, fonts.bold, 7.6f, 200f)
            val w = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.6f
            }.measureText(clipped) + 16f
            if (pillX + w > rect.right - 16f) break
            val pRect = RectF(pillX, pillY, pillX + w, pillY + 18f)
            canvas.drawRoundRect(pRect, 9f, 9f, fillPaint(Color.argb(38, 255, 255, 255)))
            val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.6f
                color = WHITE
            }
            canvas.drawText(clipped, pillX + 8f, pillY + 12f, pText)
            pillX += w + 7f
        }

        if (hasChapters) {
            val chPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 8f
                color = Color.argb(235, 236, 253, 245)
            }
            val chText = ellipsizeText("Chapitres évalués : ${report.chaptersInput}", fonts.regular, 8f, rect.width() - 40f)
            canvas.drawText(chText, x, rect.top + 114f, chPaint)
        }

        writer.y = rect.bottom
    }

    private fun drawKpiRow(canvas: Canvas, fonts: FontSet, report: QcmExamAnalysisReport, topY: Float) {
        val gap = 10f
        val cardW = (CONTENT_W - 3f * gap) / 4f
        val cardH = 54f

        data class Kpi(val label: String, val value: String, val sub: String, val accent: Int)
        val avgExamColor = when {
            report.averageExamOutOf20 >= 14.0 -> CAT_MASTERED
            report.averageExamOutOf20 >= 10.0 -> CAT_IN_PROGRESS
            else -> CAT_NOT_MASTERED
        }
        val passColor = when {
            report.examPassRatePercent >= 70.0 -> CAT_MASTERED
            report.examPassRatePercent >= 50.0 -> CAT_IN_PROGRESS
            else -> CAT_NOT_MASTERED
        }
        val items = listOf(
            Kpi(
                label = "Élèves évalués",
                value = "${report.totalMatchedStudents}",
                sub = "${report.qcmParticipantCount} ont fait les QCM",
                accent = EMERALD_DEEP
            ),
            Kpi(
                label = "Participation QCM",
                value = "${report.qcmParticipationRatePercent.toInt()} %",
                sub = "${report.totalMatchedStudents - report.qcmParticipantCount} sans QCM",
                accent = BLUE_QCM
            ),
            Kpi(
                label = "Moyenne contrôle",
                value = "${fmt(report.averageExamOutOf20)}/20",
                sub = "QCM : ${report.averageQcmOutOf20?.let { "${fmt(it)}/20" } ?: "—"}",
                accent = avgExamColor
            ),
            Kpi(
                label = "Taux de réussite",
                value = "${report.examPassRatePercent.toInt()} %",
                sub = "Notes ≥ 10/20",
                accent = passColor
            )
        )

        items.forEachIndexed { idx, kpi ->
            val left = MARGIN_X + idx * (cardW + gap)
            val rect = RectF(left, topY, left + cardW, topY + cardH)
            canvas.drawRoundRect(rect, 10f, 10f, fillPaint(SURFACE_CARD))
            canvas.drawRoundRect(rect, 10f, 10f, strokePaint(BORDER_LIGHT, 0.9f))

            // Top accent strip
            val strip = RectF(left + 10f, topY, left + cardW - 10f, topY + 3f)
            canvas.drawRoundRect(strip, 1.5f, 1.5f, fillPaint(kpi.accent))

            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.4f
                color = INK_SECONDARY
            }
            val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 16.5f
                color = kpi.accent
            }
            val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.1f
                color = INK_MUTED
            }
            canvas.drawText(kpi.label, left + 10f, topY + 16f, lblPaint)
            canvas.drawText(kpi.value, left + 10f, topY + 36f, valPaint)
            canvas.drawText(kpi.sub, left + 10f, topY + 48f, subPaint)
        }
    }

    /**
     * CHART 1: Clean Donut / Ring Chart of the 3 Mastery Categories.
     */
    private fun drawMasteryDonutCard(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float
    ) {
        val cardH = 184f
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + cardH)
        drawCardShell(canvas, cardRect)

        drawChartCardHeader(
            canvas, fonts, cardRect,
            indexLabel = "1",
            title = "Répartition par niveau de maîtrise",
            subtitle = "Les élèves sans participation aux QCM sont classés en « Non maîtrisé »",
            accent = EMERALD_DEEP
        )

        val total = report.totalMatchedStudents.coerceAtLeast(1)
        val cx = cardRect.left + 102f
        val cy = cardRect.top + 108f
        val radius = 56f
        val ringStroke = 23f
        val arcRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = ringStroke
            color = SURFACE_TRACK
        }
        canvas.drawCircle(cx, cy, radius, trackPaint)

        val nonZero = report.categoryGroups.filter { it.count > 0 }
        var startAngle = -90f
        for (cg in nonZero) {
            val sweep = (cg.count.toFloat() / total.toFloat()) * 360f
            val color = categoryMainColor(cg.category)
            val gapDeg = if (nonZero.size > 1) 2.2f else 0f
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ringStroke
                strokeCap = Paint.Cap.BUTT
                this.color = color
            }
            if (sweep > gapDeg) {
                canvas.drawArc(arcRect, startAngle + gapDeg / 2f, sweep - gapDeg, false, arcPaint)
            }
            startAngle += sweep
        }

        // Center total readout
        val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 20f
            color = INK_PRIMARY
            textAlign = Paint.Align.CENTER
        }
        val smallPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 8f
            color = INK_SECONDARY
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${report.totalMatchedStudents}", cx, cy + 4f, bigPaint)
        canvas.drawText("élèves", cx, cy + 16f, smallPaint)

        // Side legend rows (crisp rounded pills)
        val legX = cardRect.left + 194f
        val legW = cardRect.right - 18f - legX
        var legY = cardRect.top + 54f
        for (cg in report.categoryGroups) {
            val fg = categoryMainColor(cg.category)
            val bg = categoryBgColor(cg.category)
            val boxRect = RectF(legX, legY, legX + legW, legY + 34f)
            canvas.drawRoundRect(boxRect, 8f, 8f, fillPaint(bg))
            canvas.drawRoundRect(boxRect, 8f, 8f, strokePaint(adjustAlpha(fg, 60), 0.9f))

            // Color dot
            canvas.drawCircle(legX + 13f, legY + 17f, 5f, fillPaint(fg))

            // Title & criterion
            val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.5f
                color = fg
            }
            val critP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.4f
                color = INK_SECONDARY
            }
            val extraNonPart = if (cg.category == StudentExamCategory.PRIORITY_SUPPORT) {
                val np = cg.students.count { it.qcmAverageOutOf20 == null }
                if (np > 0) " • dont $np sans QCM" else ""
            } else ""
            canvas.drawText(cg.category.labelFr, legX + 24f, legY + 14.5f, titleP)
            canvas.drawText("${cg.category.criteriaFr}$extraNonPart", legX + 24f, legY + 26f, critP)

            // Right count & percent
            val countP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 11.5f
                color = fg
                textAlign = Paint.Align.RIGHT
            }
            val pctP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8f
                color = INK_SECONDARY
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText("${cg.count} él.", boxRect.right - 10f, legY + 14.5f, countP)
            canvas.drawText("${fmt(cg.sharePercent, 0)} %", boxRect.right - 10f, legY + 26f, pctP)

            legY += 40f
        }
    }

    /**
     * CHART 2: Horizontal Bar Chart — Impact of Pre-Exam QCM Preparation.
     */
    private fun drawQcmImpactChartCard(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float
    ) {
        val cardH = 180f
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + cardH)
        drawCardShell(canvas, cardRect)

        drawChartCardHeader(
            canvas, fonts, cardRect,
            indexLabel = "2",
            title = "Moyenne au contrôle selon la préparation par QCM",
            subtitle = "Comparaison des résultats obtenus au contrôle selon l'engagement sur les QCM préparatoires",
            accent = BLUE_QCM
        )

        val labelColW = 128f
        val valueColW = 62f
        val barLeft = cardRect.left + 18f + labelColW
        val barRight = cardRect.right - 18f - valueColW
        val barMaxW = (barRight - barLeft).coerceAtLeast(80f)

        // Subtle dashed reference line at 10/20
        val passX = barLeft + barMaxW * 0.5f
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, 130, 142, 136)
            strokeWidth = 0.9f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        }
        val chartTop = cardRect.top + 52f
        val rowStep = 23f
        val chartBottom = chartTop + report.prepGroups.size * rowStep - 4f
        canvas.drawLine(passX, chartTop - 4f, passX, chartBottom, dashPaint)

        val refLblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 6.6f
            color = INK_MUTED
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Seuil 10/20", passX, chartTop - 6f, refLblPaint)

        var rowY = chartTop
        for (g in report.prepGroups) {
            val (r, gr, b) = g.colorRgb
            val barColor = Color.rgb(r, gr, b)

            val lblP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.4f
                color = INK_PRIMARY
            }
            val nP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.0f
                color = INK_MUTED
            }
            canvas.drawText(g.label, cardRect.left + 18f, rowY + 9f, lblP)
            canvas.drawText("${g.studentCount} élève(s)", cardRect.left + 18f, rowY + 18f, nP)

            val trackRect = RectF(barLeft, rowY + 3f, barRight, rowY + 16f)
            canvas.drawRoundRect(trackRect, 6.5f, 6.5f, fillPaint(SURFACE_TRACK))

            val avg = g.averageExamOutOf20
            if (avg != null && g.studentCount > 0) {
                val frac = (avg / 20.0).coerceIn(0.0, 1.0).toFloat()
                val fillW = max(10f, barMaxW * frac)
                val fillRect = RectF(barLeft, rowY + 3f, barLeft + fillW, rowY + 16f)
                canvas.drawRoundRect(fillRect, 6.5f, 6.5f, fillPaint(barColor))
            }

            val valP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.8f
                color = if (avg != null && g.studentCount > 0) barColor else INK_MUTED
                textAlign = Paint.Align.RIGHT
            }
            val valText = if (avg != null && g.studentCount > 0) "${fmt(avg)}/20" else "—"
            canvas.drawText(valText, cardRect.right - 18f, rowY + 13f, valP)

            rowY += rowStep
        }

        // Pedagogical takeaway strip
        val insightRect = RectF(cardRect.left + 16f, cardRect.bottom - 34f, cardRect.right - 16f, cardRect.bottom - 10f)
        canvas.drawRoundRect(insightRect, 7f, 7f, fillPaint(BLUE_SOFT))
        val insText = ellipsizeText(report.qcmImpactInsight, fonts.bold, 7.6f, insightRect.width() - 20f)
        val insPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 7.6f
            color = BLUE_QCM
        }
        canvas.drawText(insText, insightRect.left + 10f, insightRect.centerY() + 3f, insPaint)
    }

    /**
     * CHART 3: Clean Vertical Column Chart — Exam Score Distribution.
     */
    private fun drawDistributionChartCard(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float
    ) {
        val cardH = 176f
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + cardH)
        drawCardShell(canvas, cardRect)

        drawChartCardHeader(
            canvas, fonts, cardRect,
            indexLabel = "3",
            title = "Distribution des notes du contrôle",
            subtitle = "Nombre et pourcentage d'élèves par tranche de note sur 20",
            accent = EMERALD_MID
        )

        val buckets = report.distributionBuckets
        val maxCount = (buckets.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)
        val plotLeft = cardRect.left + 26f
        val plotRight = cardRect.right - 26f
        val plotTop = cardRect.top + 62f
        val plotBottom = cardRect.bottom - 32f
        val plotH = plotBottom - plotTop
        val plotW = plotRight - plotLeft

        // Soft horizontal grid lines
        val gridPaint = strokePaint(SURFACE_TRACK, 0.9f)
        for (step in 1..2) {
            val gy = plotBottom - plotH * (step / 2f)
            canvas.drawLine(plotLeft, gy, plotRight, gy, gridPaint)
        }
        // Baseline
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, strokePaint(BORDER_LIGHT, 1.2f))

        val slotW = plotW / buckets.size.coerceAtLeast(1)
        val colW = min(48f, slotW * 0.62f)

        buckets.forEachIndexed { idx, bucket ->
            val cx = plotLeft + idx * slotW + slotW / 2f
            val (r, g, b) = bucket.colorRgb
            val color = Color.rgb(r, g, b)
            val barH = if (bucket.count == 0) 3f else max(8f, (bucket.count.toFloat() / maxCount.toFloat()) * plotH)
            val bRect = RectF(cx - colW / 2f, plotBottom - barH, cx + colW / 2f, plotBottom)

            if (bucket.count > 0) {
                canvas.drawRoundRect(bRect, 6f, 6f, fillPaint(color))
                val cntPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 9.0f
                    this.color = color
                    textAlign = Paint.Align.CENTER
                }
                val pctPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 7.0f
                    this.color = INK_MUTED
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("${bucket.count}", cx, bRect.top - 11f, cntPaint)
                canvas.drawText("${fmt(bucket.sharePercent, 0)} %", cx, bRect.top - 2.5f, pctPaint)
            } else {
                canvas.drawRoundRect(bRect, 2f, 2f, fillPaint(SURFACE_TRACK))
                val zeroP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 7.5f
                    this.color = INK_MUTED
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("0", cx, bRect.top - 4f, zeroP)
            }

            val axisLabel = bucket.label.replace(" / 20", "").replace(" à ", "–")
            val lblPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.0f
                this.color = INK_SECONDARY
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(axisLabel, cx, plotBottom + 13f, lblPaint)
        }

        // Subtle footer axis note
        val axisNote = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 7.0f
            color = INK_MUTED
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Tranches de notes sur 20", cardRect.centerX(), cardRect.bottom - 7f, axisNote)
    }

    /**
     * Optional Chart: Inter-class comparison (clean paired horizontal bars, NO table!).
     */
    private fun drawClassComparisonChartCard(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float,
        cardH: Float
    ) {
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + cardH)
        drawCardShell(canvas, cardRect)

        drawChartCardHeader(
            canvas, fonts, cardRect,
            indexLabel = "C",
            title = "Comparaison entre les classes",
            subtitle = "Moyenne des QCM préparatoires (bleu) et moyenne du contrôle (vert)",
            accent = EMERALD_DEEP
        )

        val labelW = 112f
        val rightColW = 110f
        val barLeft = cardRect.left + 18f + labelW
        val barRight = cardRect.right - 18f - rightColW
        val barMaxW = (barRight - barLeft).coerceAtLeast(80f)

        var rowY = cardRect.top + 52f
        for (cs in report.classSummaries) {
            val nameP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.6f
                color = INK_PRIMARY
            }
            val metaP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 6.9f
                color = INK_MUTED
            }
            canvas.drawText(ellipsizeText(cs.className, fonts.bold, 8.6f, labelW - 8f), cardRect.left + 18f, rowY + 10f, nameP)
            canvas.drawText("${cs.matchedCount} él. • ${cs.qcmParticipationPercent.toInt()} % QCM", cardRect.left + 18f, rowY + 20f, metaP)

            // QCM bar
            val qcmTrack = RectF(barLeft, rowY + 2f, barRight, rowY + 10f)
            canvas.drawRoundRect(qcmTrack, 4f, 4f, fillPaint(SURFACE_TRACK))
            cs.averageQcmOutOf20?.let { qAvg ->
                val fw = max(8f, barMaxW * (qAvg / 20.0).coerceIn(0.0, 1.0).toFloat())
                canvas.drawRoundRect(RectF(barLeft, rowY + 2f, barLeft + fw, rowY + 10f), 4f, 4f, fillPaint(BLUE_QCM))
            }

            // Exam bar
            val exTrack = RectF(barLeft, rowY + 13f, barRight, rowY + 22f)
            canvas.drawRoundRect(exTrack, 4f, 4f, fillPaint(SURFACE_TRACK))
            val ew = max(8f, barMaxW * (cs.averageExamOutOf20 / 20.0).coerceIn(0.0, 1.0).toFloat())
            canvas.drawRoundRect(RectF(barLeft, rowY + 13f, barLeft + ew, rowY + 22f), 4f, 4f, fillPaint(CAT_MASTERED))

            // Right summary counts (M / E / N)
            val scoreP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.9f
                color = INK_PRIMARY
                textAlign = Paint.Align.RIGHT
            }
            val qcmTxt = cs.averageQcmOutOf20?.let { fmt(it) } ?: "—"
            canvas.drawText("QCM $qcmTxt  •  CC ${fmt(cs.averageExamOutOf20)}", cardRect.right - 18f, rowY + 10f, scoreP)

            val catP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 6.9f
                color = INK_SECONDARY
                textAlign = Paint.Align.RIGHT
            }
            canvas.drawText(
                "M:${cs.consolidationCount}  En:${cs.reinforcementCount}  NM:${cs.prioritySupportCount}",
                cardRect.right - 18f, rowY + 21f, catP
            )

            rowY += 34f
        }
    }

    /**
     * Optional Chart: Multi-exam average progression.
     */
    private fun drawExamProgressionChartCard(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float,
        cardH: Float
    ) {
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + cardH)
        drawCardShell(canvas, cardRect)

        drawChartCardHeader(
            canvas, fonts, cardRect,
            indexLabel = "P",
            title = "Évolution entre les contrôles",
            subtitle = "Moyenne de la classe sur 20 et taux de réussite pour chaque évaluation sélectionnée",
            accent = CAT_IN_PROGRESS
        )

        val stats = report.columnStats
        val plotLeft = cardRect.left + 30f
        val plotRight = cardRect.right - 30f
        val plotTop = cardRect.top + 66f
        val plotBottom = cardRect.bottom - 38f
        val plotH = plotBottom - plotTop
        val plotW = plotRight - plotLeft

        // 10/20 reference dashed line
        val midY = plotBottom - plotH * 0.5f
        val dashPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(130, 130, 142, 136)
            strokeWidth = 0.8f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        }
        canvas.drawLine(plotLeft, midY, plotRight, midY, dashPaint)
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, strokePaint(BORDER_LIGHT, 1.2f))

        val slotW = plotW / stats.size.coerceAtLeast(1)
        val colW = min(56f, slotW * 0.55f)
        stats.forEachIndexed { idx, cs ->
            val cx = plotLeft + idx * slotW + slotW / 2f
            val color = when {
                cs.mean >= 14.0 -> CAT_MASTERED
                cs.mean >= 10.0 -> CAT_IN_PROGRESS
                else -> CAT_NOT_MASTERED
            }
            val barH = max(10f, ((cs.mean / 20.0).coerceIn(0.0, 1.0).toFloat()) * plotH)
            val bRect = RectF(cx - colW / 2f, plotBottom - barH, cx + colW / 2f, plotBottom)
            canvas.drawRoundRect(bRect, 6f, 6f, fillPaint(color))

            val valP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.2f
                this.color = color
                textAlign = Paint.Align.CENTER
            }
            val passP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 6.9f
                this.color = INK_MUTED
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("${fmt(cs.mean)}/20", cx, bRect.top - 11f, valP)
            canvas.drawText("${fmt(cs.passRatePercent, 0)} % réussite", cx, bRect.top - 2.5f, passP)

            val lbl = ellipsizeText(cs.label, fonts.bold, 7.8f, slotW - 8f)
            val lblP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.8f
                this.color = INK_PRIMARY
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(lbl, cx, plotBottom + 13f, lblP)

            cs.deltaFromPrevious?.let { d ->
                val dTxt = if (d >= 0) "+${fmt(d)} pt" else "${fmt(d)} pt"
                val dP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.0f
                    this.color = if (d >= 0) CAT_MASTERED else CAT_NOT_MASTERED
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(dTxt, cx, plotBottom + 23f, dP)
            }
        }
    }

    /**
     * Compact 2-column visual student cards grouped by category (replaces heavy 8-column tables!).
     */
    private fun drawCategoryStudentList(
        writer: VisualPdfWriter,
        fonts: FontSet,
        group: CategoryGroupStats,
        showClassTag: Boolean
    ) {
        val fg = categoryMainColor(group.category)
        val bg = categoryBgColor(group.category)
        val students = group.students
        val gap = 8f
        val colW = (CONTENT_W - gap) / 2f
        val rowH = 30f
        val rowGap = 5f
        val headerH = 30f

        fun drawGroupHeader(continued: Boolean) {
            val c = writer.canvas
            val hRect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + headerH)
            c.drawRoundRect(hRect, 8f, 8f, fillPaint(fg))

            val title = if (continued) "${group.category.labelFr} (suite)" else group.category.labelFr
            val tP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 10.2f
                color = WHITE
            }
            c.drawText(title, hRect.left + 12f, hRect.top + 14.5f, tP)

            val critP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.1f
                color = Color.argb(230, 255, 255, 255)
            }
            c.drawText(group.category.criteriaFr, hRect.left + 12f, hRect.top + 24.5f, critP)

            val countText = "${group.count} élève(s) • ${fmt(group.sharePercent, 0)} %"
            val cP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.4f
                color = WHITE
                textAlign = Paint.Align.RIGHT
            }
            c.drawText(countText, hRect.right - 12f, hRect.centerY() + 3f, cP)
            writer.y += headerH + 6f
        }

        // Ensure header + at least 1 row fits
        writer.ensureSpace(headerH + 6f + rowH + 10f)
        drawGroupHeader(continued = false)

        val totalRows = ceil(students.size / 2.0).toInt()
        for (r in 0 until totalRows) {
            if (writer.y + rowH > PAGE_H - MARGIN_BOTTOM) {
                writer.startNewPage()
                drawCompactPageHeader(writer, "Répartition des élèves par niveau de maîtrise")
                drawGroupHeader(continued = true)
            }

            val c = writer.canvas
            for (col in 0..1) {
                val idx = r * 2 + col
                if (idx >= students.size) continue
                val s = students[idx]
                val left = MARGIN_X + col * (colW + gap)
                val rect = RectF(left, writer.y, left + colW, writer.y + rowH)

                c.drawRoundRect(rect, 7f, 7f, fillPaint(bg))
                c.drawRoundRect(rect, 7f, 7f, strokePaint(adjustAlpha(fg, 52), 0.7f))

                // Left accent indicator
                val dot = RectF(left, rect.top + 5f, left + 3f, rect.bottom - 5f)
                c.drawRoundRect(dot, 1.5f, 1.5f, fillPaint(fg))

                // Right-side score block width reservation
                val isNonPart = s.qcmAverageOutOf20 == null || s.quizCountTaken == 0
                val scoreReserve = if (isNonPart) 72f else 66f
                val nameMaxW = colW - scoreReserve - 16f

                val nameP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 8.1f
                    color = INK_PRIMARY
                }
                val displayName = ellipsizeText(s.studentName, fonts.bold, 8.1f, nameMaxW)
                c.drawText(displayName, left + 8f, rect.top + 12.5f, nameP)

                val metaParts = buildList {
                    if (s.massarCode.isNotBlank()) add(s.massarCode)
                    if (showClassTag && s.className.isNotBlank()) add(s.className)
                }
                val metaLine = if (metaParts.isNotEmpty()) metaParts.joinToString(" • ") else "—"
                val metaP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 6.6f
                    color = INK_MUTED
                }
                c.drawText(ellipsizeText(metaLine, fonts.regular, 6.6f, nameMaxW), left + 8f, rect.top + 22.5f, metaP)

                // Right scores
                val ccText = "CC ${fmt(s.examAverageOutOf20)}"
                val ccP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 8.2f
                    color = fg
                    textAlign = Paint.Align.RIGHT
                }
                c.drawText(ccText, rect.right - 8f, rect.top + 12.5f, ccP)

                if (isNonPart) {
                    val npTxt = "Aucun QCM"
                    val npW = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.bold
                        textSize = 6.2f
                    }.measureText(npTxt) + 8f
                    val pillR = RectF(rect.right - 8f - npW, rect.top + 16f, rect.right - 8f, rect.top + 25.5f)
                    c.drawRoundRect(pillR, 4f, 4f, fillPaint(Color.rgb(254, 226, 226)))
                    val npP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.bold
                        textSize = 6.2f
                        color = CAT_NOT_MASTERED
                        textAlign = Paint.Align.CENTER
                    }
                    c.drawText(npTxt, pillR.centerX(), pillR.top + 7f, npP)
                } else {
                    val qP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.regular
                        textSize = 6.8f
                        color = BLUE_QCM
                        textAlign = Paint.Align.RIGHT
                    }
                    c.drawText("QCM ${fmt(s.qcmAverageOutOf20!!)}", rect.right - 8f, rect.top + 22.5f, qP)
                }
            }
            writer.y += rowH + rowGap
        }
    }

    private fun drawActionCards(
        canvas: Canvas,
        fonts: FontSet,
        report: QcmExamAnalysisReport,
        topY: Float
    ) {
        val gap = 10f
        val cardW = (CONTENT_W - 2f * gap) / 3f
        val cardH = 114f

        report.categoryGroups.forEachIndexed { idx, cg ->
            val left = MARGIN_X + idx * (cardW + gap)
            val rect = RectF(left, topY, left + cardW, topY + cardH)
            val fg = categoryMainColor(cg.category)
            val bg = categoryBgColor(cg.category)

            canvas.drawRoundRect(rect, 10f, 10f, fillPaint(bg))
            canvas.drawRoundRect(rect, 10f, 10f, strokePaint(adjustAlpha(fg, 65), 0.9f))

            // Colored top bar
            canvas.drawRoundRect(RectF(left + 10f, topY, left + cardW - 10f, topY + 3.5f), 2f, 2f, fillPaint(fg))

            val tP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.5f
                color = fg
            }
            canvas.drawText(cg.category.labelFr, left + 10f, topY + 18f, tP)

            val subP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.4f
                color = INK_SECONDARY
            }
            canvas.drawText("${cg.count} élève(s) (${fmt(cg.sharePercent, 0)} %)", left + 10f, topY + 30f, subP)

            val actionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.6f
                color = INK_PRIMARY
            }
            drawWrappedText(
                canvas = canvas,
                text = cg.pedagogicalAction,
                paint = actionPaint,
                x = left + 10f,
                y = topY + 40f,
                width = (cardW - 20f).toInt(),
                lineSpacingMult = 1.25f
            )
        }
    }

    private fun hasRevisitTopics(report: QcmExamAnalysisReport): Boolean {
        val hasWeak = report.quizAlignments.any { it.attemptStudentCount > 0 && it.avgScoreOutOf20 < 11.5 }
        val hasMissed = report.quizAlignments.any { it.topMissedQuestions.isNotEmpty() }
        return hasWeak || hasMissed || report.chaptersInput.isNotBlank()
    }

    private fun drawRevisitTopicsCard(
        writer: VisualPdfWriter,
        fonts: FontSet,
        report: QcmExamAnalysisReport
    ) {
        val lines = mutableListOf<String>()
        val weakQuizzes = report.quizAlignments
            .filter { it.attemptStudentCount > 0 && it.avgScoreOutOf20 < 11.5 }
            .take(3)
        if (weakQuizzes.isNotEmpty()) {
            lines.add(
                "QCM à reprendre en priorité : " +
                    weakQuizzes.joinToString(" ; ") { "${it.quizTitle} (${fmt(it.avgScoreOutOf20)}/20)" }
            )
        }
        val topMissed = report.quizAlignments
            .flatMap { q -> q.topMissedQuestions.map { q.quizTitle to it } }
            .sortedByDescending { it.second.errorRatePercent }
            .take(3)
        if (topMissed.isNotEmpty()) {
            lines.add(
                "Questions les plus échouées : " +
                    topMissed.joinToString(" ; ") { (title, mq) ->
                        "$title (question ${mq.questionIndex + 1} : ${fmt(mq.errorRatePercent, 0)} % d'erreurs)"
                    }
            )
        }
        if (report.chaptersInput.isNotBlank()) {
            lines.add("Chapitres évalués : ${report.chaptersInput.trim()}")
        }
        if (lines.isEmpty()) return

        val bodyText = lines.joinToString("\n")
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 7.9f
            color = INK_PRIMARY
        }
        val textLayout = StaticLayout.Builder
            .obtain(bodyText, 0, bodyText.length, bodyPaint, (CONTENT_W - 28f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(2.2f, 1.15f)
            .build()

        val cardH = 30f + textLayout.height + 12f
        writer.ensureSpace(cardH)
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + cardH)
        writer.canvas.drawRoundRect(rect, 10f, 10f, fillPaint(EMERALD_SOFT))
        writer.canvas.drawRoundRect(rect, 10f, 10f, strokePaint(EMERALD_BORDER, 0.9f))

        val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 9.0f
            color = EMERALD_DEEP
        }
        writer.canvas.drawText("Notions et chapitres à retravailler", rect.left + 14f, rect.top + 17f, titleP)

        writer.canvas.save()
        writer.canvas.translate(rect.left + 14f, rect.top + 25f)
        textLayout.draw(writer.canvas)
        writer.canvas.restore()

        writer.y += cardH + 10f
    }

    private fun drawCardShell(canvas: Canvas, rect: RectF) {
        canvas.drawRoundRect(rect, 12f, 12f, fillPaint(WHITE))
        canvas.drawRoundRect(rect, 12f, 12f, strokePaint(BORDER_LIGHT, 1.0f))
    }

    private fun drawChartCardHeader(
        canvas: Canvas,
        fonts: FontSet,
        cardRect: RectF,
        indexLabel: String,
        title: String,
        subtitle: String,
        accent: Int
    ) {
        val badgeRect = RectF(cardRect.left + 14f, cardRect.top + 12f, cardRect.left + 32f, cardRect.top + 30f)
        canvas.drawRoundRect(badgeRect, 6f, 6f, fillPaint(adjustAlpha(accent, 30)))
        val idxP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 9.2f
            color = accent
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(indexLabel, badgeRect.centerX(), badgeRect.centerY() + 3.2f, idxP)

        val tP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 10.6f
            color = INK_PRIMARY
        }
        val sP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 7.5f
            color = INK_SECONDARY
        }
        canvas.drawText(title, badgeRect.right + 9f, cardRect.top + 20f, tP)
        canvas.drawText(subtitle, badgeRect.right + 9f, cardRect.top + 31f, sP)

        val lineY = cardRect.top + 38f
        canvas.drawLine(cardRect.left + 14f, lineY, cardRect.right - 14f, lineY, strokePaint(SURFACE_TRACK, 0.9f))
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        x: Float,
        y: Float,
        width: Int,
        lineSpacingMult: Float = 1.15f
    ) {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.coerceAtLeast(10))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, lineSpacingMult)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun ellipsizeText(text: String, typeface: Typeface, textSize: Float, maxWidth: Float): String {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.typeface = typeface
            this.textSize = textSize
        }
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 3 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end).trimEnd() + "…"
    }

    private fun categoryMainColor(cat: StudentExamCategory): Int = when (cat) {
        StudentExamCategory.CONSOLIDATION -> CAT_MASTERED
        StudentExamCategory.REINFORCEMENT -> CAT_IN_PROGRESS
        StudentExamCategory.PRIORITY_SUPPORT -> CAT_NOT_MASTERED
    }

    private fun categoryBgColor(cat: StudentExamCategory): Int = when (cat) {
        StudentExamCategory.CONSOLIDATION -> CAT_MASTERED_BG
        StudentExamCategory.REINFORCEMENT -> CAT_IN_PROGRESS_BG
        StudentExamCategory.PRIORITY_SUPPORT -> CAT_NOT_MASTERED_BG
    }

    private fun fillPaint(color: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = color
    }

    private fun strokePaint(color: Int, width: Float): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = width
        this.color = color
    }

    private fun adjustAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun fmt(v: Double, decimals: Int = 1): String =
        String.format(Locale.US, "%.${decimals}f", v).replace('.', ',')
}
