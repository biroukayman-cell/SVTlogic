package com.example.core

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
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
import kotlin.math.roundToInt

/**
 * Generates clean, visual pedagogical PDF reports directly on-device
 * without any external AI service or copy/paste prompt workflow.
 *
 * Uses the bundled Plus Jakarta Sans font, vector charts, compact 2-column
 * student mastery cards (non-participants included in "Non maîtrisé"),
 * and integrated question-by-question error analysis.
 */
object LocalPedagogicalPdfExporter {

    private const val PAGE_W = 595
    private const val PAGE_H = 842
    private const val MARGIN_X = 32f
    private const val MARGIN_TOP = 28f
    private const val MARGIN_BOTTOM = 42f
    private const val CONTENT_W = PAGE_W - 2f * MARGIN_X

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

    private val BLUE_ACCENT = Color.rgb(29, 78, 216)
    private val BLUE_SOFT = Color.rgb(239, 246, 255)
    private val INK_PRIMARY = Color.rgb(20, 30, 26)
    private val INK_SECONDARY = Color.rgb(86, 98, 92)
    private val INK_MUTED = Color.rgb(130, 142, 136)
    private val SURFACE_CARD = Color.rgb(250, 252, 251)
    private val SURFACE_TRACK = Color.rgb(232, 238, 235)
    private val BORDER_LIGHT = Color.rgb(217, 226, 221)
    private val WHITE = Color.WHITE

    private enum class MasteryBand(
        val label: String,
        val criteria: String,
        val fg: Int,
        val bg: Int
    ) {
        MASTERED("Maîtrisé", "Score ≥ 70 % avec QCM réalisés", CAT_MASTERED, CAT_MASTERED_BG),
        IN_PROGRESS("En cours de maîtrise", "Score entre 50 et 69 % avec QCM réalisés", CAT_IN_PROGRESS, CAT_IN_PROGRESS_BG),
        NOT_MASTERED("Non maîtrisé", "Score < 50 % ou aucun QCM réalisé", CAT_NOT_MASTERED, CAT_NOT_MASTERED_BG)
    }

    private data class FontSet(val regular: Typeface, val bold: Typeface)

    private data class StudentDisplayRow(
        val name: String,
        val massar: String,
        val className: String,
        val scorePct: Int,
        val quizzesTaken: Int,
        val totalQuizzes: Int,
        val correctCount: Int,
        val wrongCount: Int,
        val band: MasteryBand
    )

    private data class BarRow(
        val label: String,
        val sublabel: String,
        val valuePct: Int,
        val valueText: String,
        val color: Int
    )

    private data class DistBucket(
        val label: String,
        val count: Int,
        val color: Int
    )

    // -------------------------------------------------------------------------
    // Public entry point 1: Unified Class(es) + QCM Frequent Errors PDF Report
    // -------------------------------------------------------------------------
    fun exportClassWithErrorsReport(
        context: Context,
        teacherName: String,
        scopeLabel: String,
        classInputs: List<ClassAiAnalysisInput>,
        quizErrorsByClass: Map<String, List<QuizErrorSummaryInput>>,
        targetUri: Uri? = null
    ): Result<AiPdfDownloadResult> {
        val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
            prefix = "Analyse_Classe_Erreurs",
            subjectName = scopeLabel
        )
        return savePdf(context, fileName, targetUri) { out ->
            val fonts = loadFonts(context)
            val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date())
            val safeTeacher = teacherName.ifBlank { "Enseignant SVT" }
            renderClassWithErrorsPdf(out, fonts, safeTeacher, scopeLabel, dateStr, classInputs, quizErrorsByClass)
        }
    }

    // -------------------------------------------------------------------------
    // Public entry point 2: Single QCM Frequent Errors PDF Report
    // -------------------------------------------------------------------------
    fun exportQuizErrorsReport(
        context: Context,
        teacherName: String,
        input: QuizErrorSummaryInput,
        targetUri: Uri? = null
    ): Result<AiPdfDownloadResult> {
        val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
            prefix = "Analyse_QCM_Erreurs",
            subjectName = input.quizTitle
        )
        return savePdf(context, fileName, targetUri) { out ->
            val fonts = loadFonts(context)
            val dateStr = SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(Date())
            val safeTeacher = teacherName.ifBlank { "Enseignant SVT" }
            renderSingleQuizErrorsPdf(out, fonts, safeTeacher, dateStr, input)
        }
    }

    private fun loadFonts(context: Context): FontSet {
        val base = runCatching {
            ResourcesCompat.getFont(context, R.font.plus_jakarta_sans)
        }.getOrNull() ?: Typeface.DEFAULT
        return FontSet(
            regular = Typeface.create(base, Typeface.NORMAL),
            bold = Typeface.create(base, Typeface.BOLD)
        )
    }

    private fun savePdf(
        context: Context,
        fileName: String,
        explicitTargetUri: Uri?,
        render: (OutputStream) -> Unit
    ): Result<AiPdfDownloadResult> {
        return try {
            if (explicitTargetUri != null) {
                context.contentResolver.openOutputStream(explicitTargetUri)?.use(render)
                    ?: throw IllegalStateException("Impossible d'ouvrir le fichier PDF")
                return Result.success(
                    AiPdfDownloadResult(
                        fileName = fileName,
                        uri = explicitTargetUri,
                        savedToDownloads = false
                    )
                )
            }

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
                val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (itemUri != null) {
                    try {
                        resolver.openOutputStream(itemUri)?.use(render)
                            ?: throw IllegalStateException("Impossible d'ouvrir le fichier PDF")
                        resolver.update(
                            itemUri,
                            ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                            null,
                            null
                        )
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
            FileOutputStream(pdfFile).use(render)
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

    // =========================================================================
    // RENDERER 1: Unified Class(es) + Errors per QCM
    // =========================================================================
    private fun renderClassWithErrorsPdf(
        outputStream: OutputStream,
        fonts: FontSet,
        teacherName: String,
        scopeLabel: String,
        dateStr: String,
        classInputs: List<ClassAiAnalysisInput>,
        quizErrorsByClass: Map<String, List<QuizErrorSummaryInput>>
    ) {
        val doc = PdfDocument()
        val writer = PdfWriter(doc, fonts, scopeLabel)

        try {
            val allStudents = classInputs.flatMap { inp ->
                inp.studentMetrics.map { st ->
                    val band = when {
                        st.quizzesTakenCount == 0 -> MasteryBand.NOT_MASTERED
                        st.overallPercentage >= 70 -> MasteryBand.MASTERED
                        st.overallPercentage >= 50 -> MasteryBand.IN_PROGRESS
                        else -> MasteryBand.NOT_MASTERED
                    }
                    StudentDisplayRow(
                        name = st.studentName,
                        massar = st.massarNumber,
                        className = inp.className,
                        scorePct = st.overallPercentage,
                        quizzesTaken = st.quizzesTakenCount,
                        totalQuizzes = st.totalClassQuizzesCount,
                        correctCount = st.succeededQuestions,
                        wrongCount = st.failedQuestions,
                        band = band
                    )
                }
            }.sortedWith(compareBy<StudentDisplayRow> { it.band.ordinal }.thenByDescending { it.scorePct })

            val totalStudents = allStudents.size.takeIf { it > 0 } ?: classInputs.sumOf { it.totalStudentsCount }
            val activeStudents = allStudents.count { it.quizzesTaken > 0 }
                .takeIf { allStudents.isNotEmpty() } ?: classInputs.sumOf { it.activeQcmStudentsCount }
            val inactiveStudents = (totalStudents - activeStudents).coerceAtLeast(0)
            val totalOk = classInputs.sumOf { it.totalSucceededQuestions }
            val totalKo = classInputs.sumOf { it.totalFailedQuestions }
            val totalAns = totalOk + totalKo
            val errorRatePct = if (totalAns > 0) ((totalKo * 100.0) / totalAns).roundToInt() else 0
            val avgPct = if (classInputs.isNotEmpty()) classInputs.map { it.classAveragePct }.average().roundToInt() else 0
            val partRatePct = if (totalStudents > 0) ((activeStudents * 100.0) / totalStudents).roundToInt() else 0

            val allQuizzesWithErrors = classInputs.flatMap { cls ->
                quizErrorsByClass[cls.classId].orEmpty()
            }
            val totalQuizCount = classInputs.sumOf { it.quizMetrics.size }
            val analyzedQuizCount = allQuizzesWithErrors.count { it.attemptsCount > 0 }

            // ---------------- PAGE 1: Header + KPIs + 3 Core Charts ----------------
            writer.startNewPage()
            drawHeaderBanner(
                canvas = writer.canvas,
                fonts = fonts,
                writer = writer,
                title = "Analyse pédagogique et erreurs QCM",
                subtitle = "Bilan complet des classes, maîtrise des élèves et questions les plus échouées",
                dateStr = dateStr,
                pills = buildList {
                    add("Prof. : $teacherName")
                    add("Périmètre : $scopeLabel")
                    add("$analyzedQuizCount/$totalQuizCount QCM évalués")
                }
            )
            writer.y += 14f

            drawKpiRow(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                items = listOf(
                    KpiCard("Élèves suivis", "$totalStudents", "$activeStudents actifs", EMERALD_DEEP),
                    KpiCard("Participation QCM", "$partRatePct %", "$inactiveStudents sans QCM", BLUE_ACCENT),
                    KpiCard(
                        "Moyenne QCM",
                        "$avgPct %",
                        "${classInputs.size} classe(s)",
                        if (avgPct >= 70) CAT_MASTERED else if (avgPct >= 50) CAT_IN_PROGRESS else CAT_NOT_MASTERED
                    ),
                    KpiCard(
                        "Taux d'erreur",
                        "$errorRatePct %",
                        "$totalKo erreurs / $totalAns rép.",
                        if (errorRatePct <= 30) CAT_MASTERED else if (errorRatePct <= 50) CAT_IN_PROGRESS else CAT_NOT_MASTERED
                    )
                )
            )
            writer.y += 66f

            // Chart 1: Donut mastery breakdown
            val bandCounts = MasteryBand.entries.associateWith { b -> allStudents.count { it.band == b } }
            val nonParticipantsInNm = allStudents.count { it.quizzesTaken == 0 }
            drawMasteryDonutCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                totalCount = totalStudents,
                bandCounts = bandCounts,
                nonParticipantsInNotMastered = nonParticipantsInNm,
                subtitle = "Les élèves n'ayant participé à aucun QCM sont classés en « Non maîtrisé »"
            )
            writer.y += 196f

            // Chart 2: Horizontal bars (Class comparison if > 1 class, else QCM averages)
            val chart2Rows = if (classInputs.size > 1) {
                classInputs.sortedByDescending { it.classAveragePct }.take(5).map { cls ->
                    BarRow(
                        label = cls.className,
                        sublabel = "${cls.activeQcmStudentsCount}/${cls.totalStudentsCount} actifs",
                        valuePct = cls.classAveragePct,
                        valueText = "${cls.classAveragePct} %",
                        color = scoreColor(cls.classAveragePct)
                    )
                }
            } else {
                classInputs.firstOrNull()?.quizMetrics
                    ?.sortedBy { it.averagePct }
                    ?.take(5)
                    ?.map { q ->
                        BarRow(
                            label = q.quizTitle,
                            sublabel = "${q.attemptsCount} copie(s)",
                            valuePct = q.averagePct,
                            valueText = if (q.attemptsCount > 0) "${q.averagePct} %" else "—",
                            color = if (q.attemptsCount == 0) INK_MUTED else scoreColor(q.averagePct)
                        )
                    }.orEmpty()
            }
            val chart2Title = if (classInputs.size > 1) {
                "Comparaison des moyennes entre classes"
            } else {
                "Moyenne obtenue par QCM"
            }
            val chart2Sub = if (classInputs.size > 1) {
                "Vue synthétique de la réussite moyenne pour chaque classe"
            } else {
                "Classés du QCM le plus difficile au mieux réussi"
            }
            val chart2Insight = buildClassOverviewInsight(classInputs, avgPct, errorRatePct, inactiveStudents)
            drawHorizontalBarsCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                indexLabel = "2",
                title = chart2Title,
                subtitle = chart2Sub,
                rows = chart2Rows,
                accent = BLUE_ACCENT,
                refThresholdPct = 50,
                refLabel = "Seuil 50 %",
                insightText = chart2Insight
            )
            writer.y += 192f

            // Chart 3: Distribution of participating student scores
            val activeScores = allStudents.filter { it.quizzesTaken > 0 }.map { it.scorePct }
            drawScoreDistributionCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                scoresPct = activeScores,
                indexLabel = "3",
                title = "Distribution des résultats des élèves actifs",
                subtitle = "Nombre et part d'élèves par tranche de réussite aux QCM"
            )
            writer.y += 186f

            // ---------------- SECTION: Integrated Errors Analysis per Class & per QCM ----------------
            val hasAnyQuizzes = classInputs.any { cls ->
                quizErrorsByClass[cls.classId].orEmpty().isNotEmpty() || cls.quizMetrics.isNotEmpty()
            }
            if (hasAnyQuizzes) {
                writer.startNewPage()
                drawCompactPageHeader(writer, "Analyse des erreurs par QCM")

                val multiClass = classInputs.size > 1
                for (cls in classInputs) {
                    val quizErrs = quizErrorsByClass[cls.classId].orEmpty()
                    if (quizErrs.isEmpty() && cls.quizMetrics.isEmpty()) continue

                    if (multiClass) {
                        writer.ensureSpace(78f)
                        drawClassBannerDivider(writer, fonts, cls)
                    }

                    if (quizErrs.isEmpty()) {
                        drawMutedEmptyCard(
                            writer,
                            fonts,
                            "Aucune copie d'élève enregistrée pour les QCM de ${cls.className}."
                        )
                        continue
                    }

                    for (qErr in quizErrs) {
                        if (qErr.attemptsCount == 0) {
                            writer.ensureSpace(40f)
                            drawUnattemptedQuizStrip(writer, fonts, qErr)
                            continue
                        }
                        drawQuizErrorsBlock(writer, fonts, qErr, maxQuestions = 6)
                        writer.y += 10f
                    }
                }
            }

            // ---------------- SECTION: Student Mastery Groups (Compact 2-Column Cards) ----------------
            if (allStudents.isNotEmpty()) {
                writer.ensureSpace(200f, startFreshIfUsed = true)
                if (writer.y <= MARGIN_TOP + 6f) {
                    drawCompactPageHeader(writer, "Répartition des élèves par niveau de maîtrise")
                } else {
                    drawSectionHeading(
                        writer,
                        "Répartition des élèves par niveau de maîtrise",
                        "Les élèves sans participation aux QCM sont classés dans « Non maîtrisé »."
                    )
                }
                val showClassTag = classInputs.size > 1
                for (band in MasteryBand.entries) {
                    val members = allStudents.filter { it.band == band }
                    if (members.isEmpty()) continue
                    drawStudentBandCards(writer, fonts, band, members, totalStudents, showClassTag)
                    writer.y += 10f
                }
            }

            // ---------------- SECTION: Action Plan ----------------
            val actionH = 172f
            val hasPriorityTopics = allQuizzesWithErrors.any { q -> q.questionErrorMetrics.any { it.errorRatePct >= 40 } }
            writer.ensureSpace(actionH + if (hasPriorityTopics) 96f else 0f)
            drawSectionHeading(
                writer,
                "Pistes d'accompagnement et de remédiation",
                "Plan d'action concret établi directement à partir des résultats et des erreurs relevées."
            )
            drawClassActionCards(writer.canvas, fonts, writer.y, bandCounts, totalStudents, errorRatePct, inactiveStudents)
            writer.y += 124f

            if (hasPriorityTopics) {
                drawPriorityErrorsSummaryCard(writer, fonts, allQuizzesWithErrors)
            }

            writer.finishCurrentPage()
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }

    // =========================================================================
    // RENDERER 2: Single QCM Frequent Errors PDF Report
    // =========================================================================
    private fun renderSingleQuizErrorsPdf(
        outputStream: OutputStream,
        fonts: FontSet,
        teacherName: String,
        dateStr: String,
        input: QuizErrorSummaryInput
    ) {
        val doc = PdfDocument()
        val scope = input.className.ifBlank { input.quizTitle }
        val writer = PdfWriter(doc, fonts, scope)

        try {
            val totalAns = input.totalSucceededAnswers + input.totalFailedAnswers
            val errorRatePct = if (totalAns > 0) ((input.totalFailedAnswers * 100.0) / totalAns).roundToInt() else 0

            val students = input.studentResults.sortedByDescending { it.percentage }.map { st ->
                val band = when {
                    st.percentage >= 70 -> MasteryBand.MASTERED
                    st.percentage >= 50 -> MasteryBand.IN_PROGRESS
                    else -> MasteryBand.NOT_MASTERED
                }
                StudentDisplayRow(
                    name = st.studentName,
                    massar = "",
                    className = input.className,
                    scorePct = st.percentage,
                    quizzesTaken = 1,
                    totalQuizzes = 1,
                    correctCount = st.succeededAnswers,
                    wrongCount = st.failedAnswers,
                    band = band
                )
            }
            val bandCounts = MasteryBand.entries.associateWith { b -> students.count { it.band == b } }

            // ---------------- PAGE 1: Header + KPIs + 3 Vector Charts ----------------
            writer.startNewPage()
            drawHeaderBanner(
                canvas = writer.canvas,
                fonts = fonts,
                writer = writer,
                title = "Analyse d'un QCM et de ses erreurs",
                subtitle = input.quizTitle,
                dateStr = dateStr,
                pills = buildList {
                    add("Prof. : $teacherName")
                    if (input.className.isNotBlank()) add("Classe : ${input.className}")
                    if (input.chapterSvt.isNotBlank()) add("Chapitre : ${input.chapterSvt}")
                    add("${input.totalQuestions} questions")
                }
            )
            writer.y += 14f

            drawKpiRow(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                items = listOf(
                    KpiCard("Copies évaluées", "${input.attemptsCount}", "${input.totalQuestions} questions", EMERALD_DEEP),
                    KpiCard(
                        "Moyenne QCM",
                        "${input.averagePct} %",
                        if (input.averagePct >= 70) "Niveau satisfaisant" else if (input.averagePct >= 50) "À consolider" else "À reprendre",
                        scoreColor(input.averagePct)
                    ),
                    KpiCard(
                        "Taux d'erreur",
                        "$errorRatePct %",
                        "${input.totalFailedAnswers} erreurs / $totalAns rép.",
                        if (errorRatePct <= 30) CAT_MASTERED else if (errorRatePct <= 50) CAT_IN_PROGRESS else CAT_NOT_MASTERED
                    ),
                    KpiCard("Durée moyenne", formatDuration(input.averageDurationSeconds), input.level.ifBlank { "SVT" }, BLUE_ACCENT)
                )
            )
            writer.y += 66f

            // Chart 1: Donut mastery breakdown
            drawMasteryDonutCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                totalCount = students.size.coerceAtLeast(input.attemptsCount),
                bandCounts = bandCounts,
                nonParticipantsInNotMastered = 0,
                subtitle = "Répartition des élèves ayant répondu à ce QCM"
            )
            writer.y += 196f

            // Chart 2: Top questions by error rate
            val topErrRows = input.questionErrorMetrics
                .sortedByDescending { it.errorRatePct }
                .take(5)
                .map { q ->
                    BarRow(
                        label = "Q${q.questionNumber}. ${q.questionText}",
                        sublabel = "${q.incorrectCount}/${q.totalResponses} erreurs",
                        valuePct = q.errorRatePct,
                        valueText = "${q.errorRatePct} %",
                        color = errorColor(q.errorRatePct)
                    )
                }
            val qcmInsight = buildSingleQuizInsight(input, errorRatePct)
            drawHorizontalBarsCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                indexLabel = "2",
                title = "Questions présentant le plus d'erreurs",
                subtitle = "Taux d'erreur constaté sur les questions les plus difficiles",
                rows = topErrRows,
                accent = CAT_NOT_MASTERED,
                refThresholdPct = 50,
                refLabel = "50 % err.",
                insightText = qcmInsight
            )
            writer.y += 192f

            // Chart 3: Distribution of scores
            drawScoreDistributionCard(
                canvas = writer.canvas,
                fonts = fonts,
                topY = writer.y,
                scoresPct = students.map { it.scorePct },
                indexLabel = "3",
                title = "Distribution des scores obtenus",
                subtitle = "Nombre et pourcentage de copies par tranche de réussite"
            )
            writer.y += 186f

            // ---------------- PAGE 2+: Detailed Question-by-Question Error Cards ----------------
            if (input.questionErrorMetrics.isNotEmpty()) {
                writer.startNewPage()
                drawCompactPageHeader(writer, "Détail des erreurs question par question")
                for (q in input.questionErrorMetrics.sortedByDescending { it.errorRatePct }) {
                    drawSingleQuestionErrorCard(writer, fonts, q)
                    writer.y += 8f
                }
            }

            // ---------------- Student Mastery Cards ----------------
            if (students.isNotEmpty()) {
                writer.ensureSpace(190f)
                drawSectionHeading(
                    writer,
                    "Répartition des élèves sur ce QCM",
                    "Classement direct pour organiser le retour en classe."
                )
                for (band in MasteryBand.entries) {
                    val members = students.filter { it.band == band }
                    if (members.isEmpty()) continue
                    drawStudentBandCards(writer, fonts, band, members, students.size, showClassTag = false)
                    writer.y += 10f
                }
            }

            // ---------------- Remediation Cards ----------------
            writer.ensureSpace(168f)
            drawSectionHeading(
                writer,
                "Pistes de remédiation ciblées",
                "Actions prioritaires pour corriger les erreurs fréquentes dès la prochaine séance."
            )
            drawClassActionCards(writer.canvas, fonts, writer.y, bandCounts, students.size, errorRatePct, 0)
            writer.y += 124f

            writer.finishCurrentPage()
            doc.writeTo(outputStream)
        } finally {
            doc.close()
        }
    }

    // =========================================================================
    // REUSABLE DRAWING COMPONENTS
    // =========================================================================
    private data class KpiCard(val label: String, val value: String, val sub: String, val accent: Int)

    private class PdfWriter(
        private val doc: PdfDocument,
        val fonts: FontSet,
        private val scopeLabel: String
    ) {
        private var currentPage: PdfDocument.Page? = null
        private var pageNumber: Int = 0
        var y: Float = MARGIN_TOP
        val canvas: Canvas
            get() = currentPage!!.canvas

        fun startNewPage() {
            finishCurrentPage()
            pageNumber++
            val info = PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()
            currentPage = doc.startPage(info)
            y = MARGIN_TOP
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
            val lineY = PAGE_H - 30f
            page.canvas.drawLine(MARGIN_X, lineY, PAGE_W - MARGIN_X, lineY, strokePaint(BORDER_LIGHT, 0.8f))
            val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.8f
                color = INK_MUTED
            }
            page.canvas.drawText("BioTerre SVT • Rapport pédagogique", MARGIN_X, lineY + 13f, tp)
            val sLabel = ellipsizeText(scopeLabel, fonts.regular, 7.8f, 220f)
            page.canvas.drawText(sLabel, (PAGE_W - tp.measureText(sLabel)) / 2f, lineY + 13f, tp)
            val pTxt = "Page $pageNumber"
            tp.typeface = fonts.bold
            tp.color = EMERALD_DEEP
            page.canvas.drawText(pTxt, PAGE_W - MARGIN_X - tp.measureText(pTxt), lineY + 13f, tp)
            doc.finishPage(page)
            currentPage = null
        }
    }

    private fun drawHeaderBanner(
        canvas: Canvas,
        fonts: FontSet,
        writer: PdfWriter,
        title: String,
        subtitle: String,
        dateStr: String,
        pills: List<String>
    ) {
        val bannerH = 108f
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + bannerH)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                EMERALD_DEEP, EMERALD_MID, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, 14f, 14f, bgPaint)

        canvas.save()
        val clip = Path().apply { addRoundRect(rect, 14f, 14f, Path.Direction.CW) }
        canvas.clipPath(clip)
        val deco = fillPaint(Color.argb(24, 255, 255, 255))
        canvas.drawCircle(rect.right - 22f, rect.top + 18f, 66f, deco)
        canvas.drawCircle(rect.right - 74f, rect.bottom + 24f, 52f, deco)
        canvas.restore()

        val x = rect.left + 20f
        canvas.drawRoundRect(RectF(x, rect.top + 14f, x + 90f, rect.top + 30f), 8f, 8f, fillPaint(Color.argb(46, 255, 255, 255)))
        canvas.drawText(
            "BIOTERRE SVT",
            x + 12f,
            rect.top + 25f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.8f
                color = WHITE
            }
        )

        val dPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 8.4f
            color = Color.argb(225, 255, 255, 255)
        }
        val dTxt = "Édité le $dateStr"
        canvas.drawText(dTxt, rect.right - 20f - dPaint.measureText(dTxt), rect.top + 25f, dPaint)

        canvas.drawText(
            ellipsizeText(title, fonts.bold, 18.5f, rect.width() - 40f),
            x,
            rect.top + 55f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 18.5f
                color = WHITE
            }
        )

        canvas.drawText(
            ellipsizeText(subtitle, fonts.regular, 9.5f, rect.width() - 40f),
            x,
            rect.top + 72f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 9.5f
                color = Color.argb(228, 232, 248, 240)
            }
        )

        var pillX = x
        val pillY = rect.top + 82f
        for (raw in pills) {
            val txt = ellipsizeText(raw, fonts.bold, 7.6f, 200f)
            val w = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.6f
            }.measureText(txt) + 16f
            if (pillX + w > rect.right - 16f) break
            canvas.drawRoundRect(RectF(pillX, pillY, pillX + w, pillY + 18f), 9f, 9f, fillPaint(Color.argb(38, 255, 255, 255)))
            canvas.drawText(
                txt,
                pillX + 8f,
                pillY + 12f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.6f
                    color = WHITE
                }
            )
            pillX += w + 7f
        }
        writer.y = rect.bottom
    }

    private fun drawKpiRow(canvas: Canvas, fonts: FontSet, topY: Float, items: List<KpiCard>) {
        val gap = 10f
        val cardW = (CONTENT_W - gap * (items.size - 1)) / items.size.coerceAtLeast(1)
        val cardH = 54f

        items.forEachIndexed { idx, kpi ->
            val left = MARGIN_X + idx * (cardW + gap)
            val rect = RectF(left, topY, left + cardW, topY + cardH)
            canvas.drawRoundRect(rect, 10f, 10f, fillPaint(SURFACE_CARD))
            canvas.drawRoundRect(rect, 10f, 10f, strokePaint(BORDER_LIGHT, 0.9f))
            canvas.drawRoundRect(RectF(left + 10f, topY, left + cardW - 10f, topY + 3f), 1.5f, 1.5f, fillPaint(kpi.accent))

            canvas.drawText(
                kpi.label,
                left + 10f,
                topY + 16f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.4f
                    color = INK_SECONDARY
                }
            )
            canvas.drawText(
                kpi.value,
                left + 10f,
                topY + 36f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 16.5f
                    color = kpi.accent
                }
            )
            canvas.drawText(
                ellipsizeText(kpi.sub, fonts.regular, 7.1f, cardW - 18f),
                left + 10f,
                topY + 48f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 7.1f
                    color = INK_MUTED
                }
            )
        }
    }

    private fun drawMasteryDonutCard(
        canvas: Canvas,
        fonts: FontSet,
        topY: Float,
        totalCount: Int,
        bandCounts: Map<MasteryBand, Int>,
        nonParticipantsInNotMastered: Int,
        subtitle: String
    ) {
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + 184f)
        drawCardShell(canvas, cardRect)
        drawChartHeader(canvas, fonts, cardRect, "1", "Répartition par niveau de maîtrise", subtitle, EMERALD_DEEP)

        val safeTotal = totalCount.coerceAtLeast(1)
        val cx = cardRect.left + 102f
        val cy = cardRect.top + 108f
        val radius = 56f
        val ringStroke = 23f
        val arcRect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)

        canvas.drawCircle(
            cx,
            cy,
            radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = ringStroke
                color = SURFACE_TRACK
            }
        )

        val nonZero = MasteryBand.entries.map { it to (bandCounts[it] ?: 0) }.filter { it.second > 0 }
        var startAngle = -90f
        for ((band, count) in nonZero) {
            val sweep = (count.toFloat() / safeTotal.toFloat()) * 360f
            val gapDeg = if (nonZero.size > 1) 2.2f else 0f
            if (sweep > gapDeg) {
                canvas.drawArc(
                    arcRect,
                    startAngle + gapDeg / 2f,
                    sweep - gapDeg,
                    false,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = ringStroke
                        strokeCap = Paint.Cap.BUTT
                        color = band.fg
                    }
                )
            }
            startAngle += sweep
        }

        canvas.drawText(
            "$totalCount",
            cx,
            cy + 4f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 20f
                color = INK_PRIMARY
                textAlign = Paint.Align.CENTER
            }
        )
        canvas.drawText(
            "élèves",
            cx,
            cy + 16f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 8f
                color = INK_SECONDARY
                textAlign = Paint.Align.CENTER
            }
        )

        val legX = cardRect.left + 194f
        val legW = cardRect.right - 18f - legX
        var legY = cardRect.top + 54f
        for (band in MasteryBand.entries) {
            val count = bandCounts[band] ?: 0
            val share = ((count * 100.0) / safeTotal).roundToInt()
            val boxRect = RectF(legX, legY, legX + legW, legY + 34f)
            canvas.drawRoundRect(boxRect, 8f, 8f, fillPaint(band.bg))
            canvas.drawRoundRect(boxRect, 8f, 8f, strokePaint(adjustAlpha(band.fg, 60), 0.9f))
            canvas.drawCircle(legX + 13f, legY + 17f, 5f, fillPaint(band.fg))

            canvas.drawText(
                band.label,
                legX + 24f,
                legY + 14.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 9.5f
                    color = band.fg
                }
            )
            val extra = if (band == MasteryBand.NOT_MASTERED && nonParticipantsInNotMastered > 0) {
                " • dont $nonParticipantsInNotMastered sans QCM"
            } else ""
            canvas.drawText(
                "${band.criteria}$extra",
                legX + 24f,
                legY + 26f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 7.2f
                    color = INK_SECONDARY
                }
            )

            canvas.drawText(
                "$count él.",
                boxRect.right - 10f,
                legY + 14.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 11.2f
                    color = band.fg
                    textAlign = Paint.Align.RIGHT
                }
            )
            canvas.drawText(
                "$share %",
                boxRect.right - 10f,
                legY + 26f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 8f
                    color = INK_SECONDARY
                    textAlign = Paint.Align.RIGHT
                }
            )
            legY += 40f
        }
    }

    private fun drawHorizontalBarsCard(
        canvas: Canvas,
        fonts: FontSet,
        topY: Float,
        indexLabel: String,
        title: String,
        subtitle: String,
        rows: List<BarRow>,
        accent: Int,
        refThresholdPct: Int,
        refLabel: String,
        insightText: String
    ) {
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + 180f)
        drawCardShell(canvas, cardRect)
        drawChartHeader(canvas, fonts, cardRect, indexLabel, title, subtitle, accent)

        if (rows.isEmpty()) {
            canvas.drawText(
                "Aucune donnée suffisante pour ce graphique.",
                cardRect.centerX(),
                cardRect.centerY() + 12f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 8.5f
                    color = INK_MUTED
                    textAlign = Paint.Align.CENTER
                }
            )
            return
        }

        val labelW = 148f
        val valueW = 46f
        val barLeft = cardRect.left + 16f + labelW
        val barRight = cardRect.right - 16f - valueW
        val barMaxW = (barRight - barLeft).coerceAtLeast(80f)

        val chartTop = cardRect.top + 50f
        val rowStep = min(23f, (92f / rows.size.coerceAtLeast(1)))
        val chartBottom = chartTop + rows.size * rowStep - 4f

        val refX = barLeft + barMaxW * (refThresholdPct / 100f).coerceIn(0f, 1f)
        val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(135, 130, 142, 136)
            strokeWidth = 0.85f
            style = Paint.Style.STROKE
            pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        }
        canvas.drawLine(refX, chartTop - 2f, refX, chartBottom, dash)
        canvas.drawText(
            refLabel,
            refX,
            chartTop - 4.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 6.5f
                color = INK_MUTED
                textAlign = Paint.Align.CENTER
            }
        )

        var ry = chartTop
        for (row in rows) {
            canvas.drawText(
                ellipsizeText(row.label, fonts.bold, 7.8f, labelW - 8f),
                cardRect.left + 16f,
                ry + 8.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.8f
                    color = INK_PRIMARY
                }
            )
            canvas.drawText(
                ellipsizeText(row.sublabel, fonts.regular, 6.7f, labelW - 8f),
                cardRect.left + 16f,
                ry + 17f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 6.7f
                    color = INK_MUTED
                }
            )
            canvas.drawRoundRect(RectF(barLeft, ry + 3f, barRight, ry + 14.5f), 5.75f, 5.75f, fillPaint(SURFACE_TRACK))
            if (row.valuePct > 0) {
                val fw = max(8f, barMaxW * (row.valuePct / 100f).coerceIn(0f, 1f))
                canvas.drawRoundRect(RectF(barLeft, ry + 3f, barLeft + fw, ry + 14.5f), 5.75f, 5.75f, fillPaint(row.color))
            }
            canvas.drawText(
                row.valueText,
                cardRect.right - 16f,
                ry + 12f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 8.4f
                    color = row.color
                    textAlign = Paint.Align.RIGHT
                }
            )
            ry += rowStep
        }

        val insightRect = RectF(cardRect.left + 14f, cardRect.bottom - 32f, cardRect.right - 14f, cardRect.bottom - 9f)
        canvas.drawRoundRect(insightRect, 7f, 7f, fillPaint(adjustAlpha(accent, 22)))
        canvas.drawText(
            ellipsizeText(insightText, fonts.bold, 7.4f, insightRect.width() - 18f),
            insightRect.left + 9f,
            insightRect.centerY() + 2.8f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 7.4f
                color = accent
            }
        )
    }

    private fun drawScoreDistributionCard(
        canvas: Canvas,
        fonts: FontSet,
        topY: Float,
        scoresPct: List<Int>,
        indexLabel: String,
        title: String,
        subtitle: String
    ) {
        val cardRect = RectF(MARGIN_X, topY, PAGE_W - MARGIN_X, topY + 174f)
        drawCardShell(canvas, cardRect)
        drawChartHeader(canvas, fonts, cardRect, indexLabel, title, subtitle, EMERALD_MID)

        val buckets = listOf(
            DistBucket("< 40 %", scoresPct.count { it < 40 }, CAT_NOT_MASTERED),
            DistBucket("40–50 %", scoresPct.count { it in 40..49 }, Color.rgb(217, 70, 56)),
            DistBucket("50–60 %", scoresPct.count { it in 50..59 }, CAT_IN_PROGRESS),
            DistBucket("60–70 %", scoresPct.count { it in 60..69 }, BLUE_ACCENT),
            DistBucket("70–85 %", scoresPct.count { it in 70..84 }, Color.rgb(16, 150, 105)),
            DistBucket("≥ 85 %", scoresPct.count { it >= 85 }, EMERALD_DEEP)
        )
        val total = scoresPct.size.coerceAtLeast(1)
        val maxCount = (buckets.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)

        val plotLeft = cardRect.left + 26f
        val plotRight = cardRect.right - 26f
        val plotTop = cardRect.top + 60f
        val plotBottom = cardRect.bottom - 30f
        val plotH = plotBottom - plotTop
        val plotW = plotRight - plotLeft

        canvas.drawLine(plotLeft, plotBottom - plotH * 0.5f, plotRight, plotBottom - plotH * 0.5f, strokePaint(SURFACE_TRACK, 0.9f))
        canvas.drawLine(plotLeft, plotBottom, plotRight, plotBottom, strokePaint(BORDER_LIGHT, 1.1f))

        val slotW = plotW / buckets.size
        val colW = min(46f, slotW * 0.62f)
        buckets.forEachIndexed { idx, b ->
            val cx = plotLeft + idx * slotW + slotW / 2f
            val barH = if (b.count == 0) 3f else max(8f, (b.count.toFloat() / maxCount.toFloat()) * plotH)
            val bRect = RectF(cx - colW / 2f, plotBottom - barH, cx + colW / 2f, plotBottom)
            if (b.count > 0) {
                canvas.drawRoundRect(bRect, 6f, 6f, fillPaint(b.color))
                val pct = ((b.count * 100.0) / total).roundToInt()
                canvas.drawText(
                    "${b.count}",
                    cx,
                    bRect.top - 11f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.bold
                        textSize = 9f
                        color = b.color
                        textAlign = Paint.Align.CENTER
                    }
                )
                canvas.drawText(
                    "$pct %",
                    cx,
                    bRect.top - 2.5f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.regular
                        textSize = 6.9f
                        color = INK_MUTED
                        textAlign = Paint.Align.CENTER
                    }
                )
            } else {
                canvas.drawRoundRect(bRect, 2f, 2f, fillPaint(SURFACE_TRACK))
                canvas.drawText(
                    "0",
                    cx,
                    bRect.top - 4f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.regular
                        textSize = 7.4f
                        color = INK_MUTED
                        textAlign = Paint.Align.CENTER
                    }
                )
            }
            canvas.drawText(
                b.label,
                cx,
                plotBottom + 13f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.8f
                    color = INK_SECONDARY
                    textAlign = Paint.Align.CENTER
                }
            )
        }
    }

    private fun drawClassBannerDivider(writer: PdfWriter, fonts: FontSet, cls: ClassAiAnalysisInput) {
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + 28f)
        writer.canvas.drawRoundRect(rect, 8f, 8f, fillPaint(EMERALD_DEEP))
        writer.canvas.drawText(
            "${cls.className}${if (cls.level.isNotBlank()) "  •  ${cls.level}" else ""}",
            rect.left + 12f,
            rect.centerY() + 3.2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.8f
                color = WHITE
            }
        )
        val rightTxt = "${cls.activeQcmStudentsCount}/${cls.totalStudentsCount} actifs  •  Moy. ${cls.classAveragePct} %"
        writer.canvas.drawText(
            rightTxt,
            rect.right - 12f,
            rect.centerY() + 3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.0f
                color = Color.argb(235, 226, 248, 236)
                textAlign = Paint.Align.RIGHT
            }
        )
        writer.y += 35f
    }

    private fun drawUnattemptedQuizStrip(writer: PdfWriter, fonts: FontSet, q: QuizErrorSummaryInput) {
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + 26f)
        writer.canvas.drawRoundRect(rect, 7f, 7f, fillPaint(SURFACE_CARD))
        writer.canvas.drawRoundRect(rect, 7f, 7f, strokePaint(BORDER_LIGHT, 0.7f))
        writer.canvas.drawText(
            ellipsizeText(q.quizTitle, fonts.bold, 8.3f, CONTENT_W - 140f),
            rect.left + 10f,
            rect.centerY() + 3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.3f
                color = INK_SECONDARY
            }
        )
        writer.canvas.drawText(
            "Aucune copie enregistrée",
            rect.right - 10f,
            rect.centerY() + 2.8f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.4f
                color = INK_MUTED
                textAlign = Paint.Align.RIGHT
            }
        )
        writer.y += 32f
    }

    private fun drawMutedEmptyCard(writer: PdfWriter, fonts: FontSet, text: String) {
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + 28f)
        writer.canvas.drawRoundRect(rect, 7f, 7f, fillPaint(SURFACE_CARD))
        writer.canvas.drawText(
            text,
            rect.left + 12f,
            rect.centerY() + 3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 8f
                color = INK_MUTED
            }
        )
        writer.y += 36f
    }

    private fun drawQuizErrorsBlock(
        writer: PdfWriter,
        fonts: FontSet,
        quizErr: QuizErrorSummaryInput,
        maxQuestions: Int
    ) {
        val totalAns = quizErr.totalSucceededAnswers + quizErr.totalFailedAnswers
        val errPct = if (totalAns > 0) ((quizErr.totalFailedAnswers * 100.0) / totalAns).roundToInt() else 0
        val headerH = 30f
        writer.ensureSpace(headerH + 62f)

        val hRect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + headerH)
        val headerAccent = if (quizErr.averagePct >= 70) CAT_MASTERED else if (quizErr.averagePct >= 50) CAT_IN_PROGRESS else CAT_NOT_MASTERED
        writer.canvas.drawRoundRect(hRect, 8f, 8f, fillPaint(adjustAlpha(headerAccent, 24)))
        writer.canvas.drawRoundRect(hRect, 8f, 8f, strokePaint(adjustAlpha(headerAccent, 80), 0.85f))
        writer.canvas.drawRoundRect(RectF(hRect.left, hRect.top + 5f, hRect.left + 3.5f, hRect.bottom - 5f), 2f, 2f, fillPaint(headerAccent))

        writer.canvas.drawText(
            ellipsizeText(quizErr.quizTitle, fonts.bold, 9.2f, CONTENT_W - 185f),
            hRect.left + 11f,
            hRect.top + 13.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.2f
                color = INK_PRIMARY
            }
        )
        val chapterMeta = buildList {
            if (quizErr.chapterSvt.isNotBlank()) add(quizErr.chapterSvt)
            add("${quizErr.attemptsCount} copie(s)")
            add("${quizErr.totalQuestions} questions")
        }.joinToString(" • ")
        writer.canvas.drawText(
            ellipsizeText(chapterMeta, fonts.regular, 7.0f, CONTENT_W - 185f),
            hRect.left + 11f,
            hRect.top + 23.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.0f
                color = INK_SECONDARY
            }
        )

        writer.canvas.drawText(
            "Moy. ${quizErr.averagePct} %  •  Erreurs $errPct %",
            hRect.right - 10f,
            hRect.centerY() + 3f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 8.2f
                color = headerAccent
                textAlign = Paint.Align.RIGHT
            }
        )
        writer.y += headerH + 6f

        val topQuestions = quizErr.questionErrorMetrics
            .sortedByDescending { it.errorRatePct }
            .filter { it.errorRatePct > 0 || it.incorrectCount > 0 }
            .take(maxQuestions)

        if (topQuestions.isEmpty()) {
            drawMutedEmptyCard(writer, fonts, "Toutes les questions de ce QCM ont été réussies par les élèves.")
            return
        }

        for (q in topQuestions) {
            drawSingleQuestionErrorCard(writer, fonts, q)
            writer.y += 5f
        }
    }

    private fun drawSingleQuestionErrorCard(
        writer: PdfWriter,
        fonts: FontSet,
        q: QuizFrequentErrorQuestionMetric
    ) {
        val accent = errorColor(q.errorRatePct)
        val textW = (CONTENT_W - 122f).toInt()
        val qPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.bold
            textSize = 8.1f
            color = INK_PRIMARY
        }
        val qTitle = "Q${q.questionNumber}. ${q.questionText}"
        val qLayout = StaticLayout.Builder
            .obtain(qTitle, 0, qTitle.length, qPaint, textW)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(1.5f, 1.08f)
            .build()

        val details = buildList {
            if (q.correctOptionText.isNotBlank()) {
                add("Bonne réponse : ${q.correctOptionText}" to CAT_MASTERED)
            }
            val wrongSummary = q.commonWrongOptions.take(2)
                .joinToString(" ; ") { "${it.optionText} (${it.count} él.)" }
            if (wrongSummary.isNotBlank()) {
                add("Erreur fréquente : $wrongSummary" to CAT_NOT_MASTERED)
            }
            if (q.explanation.isNotBlank()) {
                add("Repère : ${q.explanation.take(150)}" to INK_SECONDARY)
            }
        }

        val detailLayouts = details.map { (txt, clr) ->
            val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = if (clr == CAT_NOT_MASTERED || clr == CAT_MASTERED) fonts.bold else fonts.regular
                textSize = 7.1f
                color = clr
            }
            StaticLayout.Builder
                .obtain(txt, 0, txt.length, p, (CONTENT_W - 28f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(1.2f, 1.06f)
                .build()
        }

        val cardH = 12f + qLayout.height + 5f + detailLayouts.sumOf { it.height + 2 } + 7f
        if (writer.y + cardH > PAGE_H - MARGIN_BOTTOM) {
            writer.startNewPage()
            drawCompactPageHeader(writer, "Analyse des erreurs par QCM (suite)")
        }

        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + cardH)
        val c = writer.canvas
        c.drawRoundRect(rect, 7f, 7f, fillPaint(WHITE))
        c.drawRoundRect(rect, 7f, 7f, strokePaint(BORDER_LIGHT, 0.8f))
        c.drawRoundRect(RectF(rect.left, rect.top + 5f, rect.left + 3f, rect.bottom - 5f), 1.5f, 1.5f, fillPaint(accent))

        c.save()
        c.translate(rect.left + 10f, rect.top + 7f)
        qLayout.draw(c)
        c.restore()

        // Right-side mini error bar & percentage
        val barW = 68f
        val barRight = rect.right - 10f
        val barLeft = barRight - barW
        c.drawRoundRect(RectF(barLeft, rect.top + 9f, barRight, rect.top + 15f), 3f, 3f, fillPaint(SURFACE_TRACK))
        if (q.errorRatePct > 0) {
            val fw = max(6f, barW * (q.errorRatePct / 100f).coerceIn(0f, 1f))
            c.drawRoundRect(RectF(barLeft, rect.top + 9f, barLeft + fw, rect.top + 15f), 3f, 3f, fillPaint(accent))
        }
        c.drawText(
            "${q.errorRatePct} % err. (${q.incorrectCount}/${q.totalResponses})",
            barRight,
            rect.top + 24f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 6.6f
                color = accent
                textAlign = Paint.Align.RIGHT
            }
        )

        var dy = rect.top + 11f + qLayout.height
        for (dl in detailLayouts) {
            c.save()
            c.translate(rect.left + 10f, dy)
            dl.draw(c)
            c.restore()
            dy += dl.height + 2f
        }
        writer.y += cardH
    }

    private fun drawStudentBandCards(
        writer: PdfWriter,
        fonts: FontSet,
        band: MasteryBand,
        students: List<StudentDisplayRow>,
        totalCount: Int,
        showClassTag: Boolean
    ) {
        val gap = 8f
        val colW = (CONTENT_W - gap) / 2f
        val rowH = 30f
        val rowGap = 5f
        val headerH = 29f
        val share = if (totalCount > 0) ((students.size * 100.0) / totalCount).roundToInt() else 0

        fun drawHeader(continued: Boolean) {
            val c = writer.canvas
            val hRect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + headerH)
            c.drawRoundRect(hRect, 8f, 8f, fillPaint(band.fg))
            val lbl = if (continued) "${band.label} (suite)" else band.label
            c.drawText(
                lbl,
                hRect.left + 12f,
                hRect.top + 13.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 10f
                    color = WHITE
                }
            )
            c.drawText(
                band.criteria,
                hRect.left + 12f,
                hRect.top + 23.5f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.regular
                    textSize = 7.0f
                    color = Color.argb(230, 255, 255, 255)
                }
            )
            c.drawText(
                "${students.size} élève(s) • $share %",
                hRect.right - 12f,
                hRect.centerY() + 3f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 8.4f
                    color = WHITE
                    textAlign = Paint.Align.RIGHT
                }
            )
            writer.y += headerH + 6f
        }

        writer.ensureSpace(headerH + 6f + rowH + 8f)
        drawHeader(continued = false)

        val rowsCount = ceil(students.size / 2.0).toInt()
        for (r in 0 until rowsCount) {
            if (writer.y + rowH > PAGE_H - MARGIN_BOTTOM) {
                writer.startNewPage()
                drawCompactPageHeader(writer, "Répartition des élèves par niveau de maîtrise")
                drawHeader(continued = true)
            }
            val c = writer.canvas
            for (col in 0..1) {
                val idx = r * 2 + col
                if (idx >= students.size) continue
                val s = students[idx]
                val left = MARGIN_X + col * (colW + gap)
                val rect = RectF(left, writer.y, left + colW, writer.y + rowH)
                c.drawRoundRect(rect, 7f, 7f, fillPaint(band.bg))
                c.drawRoundRect(rect, 7f, 7f, strokePaint(adjustAlpha(band.fg, 52), 0.7f))
                c.drawRoundRect(RectF(left, rect.top + 5f, left + 3f, rect.bottom - 5f), 1.5f, 1.5f, fillPaint(band.fg))

                val isNonPart = s.quizzesTaken == 0
                val reserve = if (isNonPart) 68f else 62f
                val nameMaxW = colW - reserve - 14f

                c.drawText(
                    ellipsizeText(s.name, fonts.bold, 8.0f, nameMaxW),
                    left + 8f,
                    rect.top + 12.5f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.bold
                        textSize = 8.0f
                        color = INK_PRIMARY
                    }
                )
                val meta = buildList {
                    if (s.massar.isNotBlank()) add(s.massar)
                    if (showClassTag && s.className.isNotBlank()) add(s.className)
                }.joinToString(" • ").ifBlank {
                    if (isNonPart) "Non participant" else "${s.correctCount} justes / ${s.wrongCount} err."
                }
                c.drawText(
                    ellipsizeText(meta, fonts.regular, 6.6f, nameMaxW),
                    left + 8f,
                    rect.top + 22.5f,
                    Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.regular
                        textSize = 6.6f
                        color = INK_MUTED
                    }
                )

                if (isNonPart) {
                    val npTxt = "Aucun QCM"
                    val npW = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        typeface = fonts.bold
                        textSize = 6.3f
                    }.measureText(npTxt) + 8f
                    val pr = RectF(rect.right - 8f - npW, rect.top + 10f, rect.right - 8f, rect.top + 20f)
                    c.drawRoundRect(pr, 4f, 4f, fillPaint(Color.rgb(254, 226, 226)))
                    c.drawText(
                        npTxt,
                        pr.centerX(),
                        pr.top + 7.2f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = fonts.bold
                            textSize = 6.3f
                            color = CAT_NOT_MASTERED
                            textAlign = Paint.Align.CENTER
                        }
                    )
                } else {
                    c.drawText(
                        "${s.scorePct} %",
                        rect.right - 8f,
                        rect.top + 13f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = fonts.bold
                            textSize = 8.4f
                            color = band.fg
                            textAlign = Paint.Align.RIGHT
                        }
                    )
                    c.drawText(
                        "${s.quizzesTaken}/${s.totalQuizzes} QCM",
                        rect.right - 8f,
                        rect.top + 22.5f,
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            typeface = fonts.regular
                            textSize = 6.6f
                            color = BLUE_ACCENT
                            textAlign = Paint.Align.RIGHT
                        }
                    )
                }
            }
            writer.y += rowH + rowGap
        }
    }

    private fun drawClassActionCards(
        canvas: Canvas,
        fonts: FontSet,
        topY: Float,
        bandCounts: Map<MasteryBand, Int>,
        totalCount: Int,
        errorRatePct: Int,
        inactiveCount: Int
    ) {
        val gap = 10f
        val cardW = (CONTENT_W - 2f * gap) / 3f
        val cardH = 112f
        val safeTotal = totalCount.coerceAtLeast(1)

        val actions = mapOf(
            MasteryBand.MASTERED to "Proposer des exercices d'approfondissement, des analyses documentaires et encourager l'entraide entre camarades.",
            MasteryBand.IN_PROGRESS to "Consolider les notions encore fragiles (taux d'erreur global : $errorRatePct %) grâce à des exercices guidés et corrigés commentés.",
            MasteryBand.NOT_MASTERED to buildString {
                append("Reprendre les notions essentielles en petit groupe et planifier une courte séance de remédiation")
                if (inactiveCount > 0) append(" en mobilisant les $inactiveCount élève(s) sans QCM.")
                else append(" ciblée sur les erreurs les plus fréquentes.")
            }
        )

        MasteryBand.entries.forEachIndexed { idx, band ->
            val left = MARGIN_X + idx * (cardW + gap)
            val rect = RectF(left, topY, left + cardW, topY + cardH)
            canvas.drawRoundRect(rect, 10f, 10f, fillPaint(band.bg))
            canvas.drawRoundRect(rect, 10f, 10f, strokePaint(adjustAlpha(band.fg, 65), 0.9f))
            canvas.drawRoundRect(RectF(left + 10f, topY, left + cardW - 10f, topY + 3.5f), 2f, 2f, fillPaint(band.fg))

            val count = bandCounts[band] ?: 0
            val share = ((count * 100.0) / safeTotal).roundToInt()
            canvas.drawText(
                band.label,
                left + 10f,
                topY + 18f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 9.4f
                    color = band.fg
                }
            )
            canvas.drawText(
                "$count élève(s) ($share %)",
                left + 10f,
                topY + 30f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    typeface = fonts.bold
                    textSize = 7.4f
                    color = INK_SECONDARY
                }
            )

            val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.6f
                color = INK_PRIMARY
            }
            val layout = StaticLayout.Builder
                .obtain(actions[band].orEmpty(), 0, actions[band].orEmpty().length, bodyPaint, (cardW - 20f).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
                .setLineSpacing(0f, 1.25f)
                .build()
            canvas.save()
            canvas.translate(left + 10f, topY + 40f)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun drawPriorityErrorsSummaryCard(
        writer: PdfWriter,
        fonts: FontSet,
        quizzes: List<QuizErrorSummaryInput>
    ) {
        val topMissed = quizzes.flatMap { q ->
            q.questionErrorMetrics
                .filter { it.errorRatePct >= 40 }
                .map { m -> q.quizTitle to m }
        }.sortedByDescending { it.second.errorRatePct }.take(4)
        if (topMissed.isEmpty()) return

        val text = topMissed.joinToString("\n") { (title, m) ->
            "• $title (Q${m.questionNumber}, ${m.errorRatePct} % d'erreur) : ${m.questionText.take(90)}"
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = fonts.regular
            textSize = 7.6f
            color = INK_PRIMARY
        }
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, (CONTENT_W - 28f).toInt())
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(2f, 1.15f)
            .build()

        val cardH = 30f + layout.height + 12f
        writer.ensureSpace(cardH)
        val rect = RectF(MARGIN_X, writer.y, PAGE_W - MARGIN_X, writer.y + cardH)
        writer.canvas.drawRoundRect(rect, 10f, 10f, fillPaint(EMERALD_SOFT))
        writer.canvas.drawRoundRect(rect, 10f, 10f, strokePaint(EMERALD_BORDER, 0.9f))
        writer.canvas.drawText(
            "Questions prioritaires à corriger collectivement",
            rect.left + 14f,
            rect.top + 17f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9f
                color = EMERALD_DEEP
            }
        )
        writer.canvas.save()
        writer.canvas.translate(rect.left + 14f, rect.top + 25f)
        layout.draw(writer.canvas)
        writer.canvas.restore()
        writer.y += cardH + 10f
    }

    private fun drawCompactPageHeader(writer: PdfWriter, title: String) {
        val c = writer.canvas
        c.drawRoundRect(RectF(MARGIN_X, writer.y, MARGIN_X + 4f, writer.y + 21f), 2f, 2f, fillPaint(EMERALD_MID))
        c.drawText(
            title,
            MARGIN_X + 12f,
            writer.y + 15.5f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = writer.fonts.bold
                textSize = 14f
                color = EMERALD_DEEP
            }
        )
        val brand = "BioTerre SVT"
        val bp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = writer.fonts.bold
            textSize = 8.4f
            color = INK_MUTED
        }
        c.drawText(brand, PAGE_W - MARGIN_X - bp.measureText(brand), writer.y + 14.5f, bp)
        val ly = writer.y + 28f
        c.drawLine(MARGIN_X, ly, PAGE_W - MARGIN_X, ly, strokePaint(BORDER_LIGHT, 0.8f))
        writer.y = ly + 12f
    }

    private fun drawSectionHeading(writer: PdfWriter, title: String, subtitle: String) {
        val c = writer.canvas
        c.drawRoundRect(RectF(MARGIN_X, writer.y + 2f, MARGIN_X + 4f, writer.y + 18f), 2f, 2f, fillPaint(EMERALD_MID))
        c.drawText(
            title,
            MARGIN_X + 11f,
            writer.y + 15f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = writer.fonts.bold
                textSize = 12.2f
                color = EMERALD_DEEP
            }
        )
        c.drawText(
            subtitle,
            MARGIN_X + 11f,
            writer.y + 27f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = writer.fonts.regular
                textSize = 8.0f
                color = INK_SECONDARY
            }
        )
        writer.y += 38f
    }

    private fun drawChartHeader(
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
        canvas.drawText(
            indexLabel,
            badgeRect.centerX(),
            badgeRect.centerY() + 3.2f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 9.2f
                color = accent
                textAlign = Paint.Align.CENTER
            }
        )
        canvas.drawText(
            title,
            badgeRect.right + 9f,
            cardRect.top + 20f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.bold
                textSize = 10.6f
                color = INK_PRIMARY
            }
        )
        canvas.drawText(
            subtitle,
            badgeRect.right + 9f,
            cardRect.top + 31f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = fonts.regular
                textSize = 7.5f
                color = INK_SECONDARY
            }
        )
        val ly = cardRect.top + 38f
        canvas.drawLine(cardRect.left + 14f, ly, cardRect.right - 14f, ly, strokePaint(SURFACE_TRACK, 0.9f))
    }

    private fun drawCardShell(canvas: Canvas, rect: RectF) {
        canvas.drawRoundRect(rect, 12f, 12f, fillPaint(WHITE))
        canvas.drawRoundRect(rect, 12f, 12f, strokePaint(BORDER_LIGHT, 1f))
    }

    private fun buildClassOverviewInsight(
        classes: List<ClassAiAnalysisInput>,
        avgPct: Int,
        errorRatePct: Int,
        inactiveCount: Int
    ): String {
        val level = when {
            avgPct >= 70 -> "Bonne maîtrise globale ($avgPct %)"
            avgPct >= 50 -> "Niveau intermédiaire ($avgPct %)"
            else -> "Résultats fragiles ($avgPct %)"
        }
        val extra = if (inactiveCount > 0) {
            " • $inactiveCount élève(s) à mobiliser sur les QCM."
        } else if (errorRatePct >= 40) {
            " • Priorité aux questions les plus échouées ($errorRatePct % d'erreurs)."
        } else {
            " • Tous les élèves suivis ont participé."
        }
        return if (classes.size > 1) {
            "$level sur ${classes.size} classes$extra"
        } else {
            "$level$extra"
        }
    }

    private fun buildSingleQuizInsight(input: QuizErrorSummaryInput, errorRatePct: Int): String {
        val hardest = input.questionErrorMetrics.maxByOrNull { it.errorRatePct }
        return if (hardest != null && hardest.errorRatePct >= 40) {
            "Priorité de correction : Q${hardest.questionNumber} (${hardest.errorRatePct} % d'erreur) • Taux global : $errorRatePct %."
        } else if (input.averagePct >= 70) {
            "Notions globalement bien acquises (${input.averagePct} % de réussite moyenne)."
        } else {
            "Revoir les notions les plus délicates avant la prochaine évaluation (moyenne ${input.averagePct} %)."
        }
    }

    private fun formatDuration(seconds: Int): String {
        if (seconds <= 0) return "—"
        val m = seconds / 60
        val s = seconds % 60
        return if (m > 0) "${m}m ${s}s" else "${s}s"
    }

    private fun scoreColor(pct: Int): Int = when {
        pct >= 70 -> CAT_MASTERED
        pct >= 50 -> CAT_IN_PROGRESS
        else -> CAT_NOT_MASTERED
    }

    private fun errorColor(errPct: Int): Int = when {
        errPct >= 55 -> CAT_NOT_MASTERED
        errPct >= 30 -> CAT_IN_PROGRESS
        else -> CAT_MASTERED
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
}
