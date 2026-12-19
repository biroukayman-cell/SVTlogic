package com.example.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.R
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.SvtClass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToInt

enum class BulletinQuizStatus {
    PASSED,
    FAILED,
    NOT_TAKEN_FAILED
}

data class StudentBulletinQuizRow(
    val quizId: String,
    val quizTitle: String,
    val chapterSvt: String,
    val attempted: Boolean,
    val score: Double,
    val maxScore: Double,
    val percentage: Int,
    val durationSeconds: Long,
    val completedDateLabel: String,
    val status: BulletinQuizStatus
)

data class StudentBulletinReport(
    val studentName: String,
    val massarNumber: String,
    val className: String,
    val level: String,
    val academicYear: String,
    val establishmentName: String,
    val teacherName: String,
    val rows: List<StudentBulletinQuizRow>,
    val totalQuizzesCount: Int,
    val attemptedCount: Int,
    val notTakenCount: Int,
    val passedCount: Int,
    val failedCount: Int,
    val totalScore: Double,
    val totalMaxScore: Double,
    val overallPercentage: Int,
    val gradeOutOf20: Double,
    val participationRatePct: Int
)

object StudentBulletinLogic {

    /**
     * Computes a student's complete QCM report card ("Bulletin") for a class.
     * Any quiz published for the class that has NOT been attempted by the student
     * is counted as FAILED (0 / maxScore, 0%) and included in the overall average.
     */
    fun computeBulletin(
        svtClass: SvtClass,
        studentName: String,
        studentIds: Set<String>,
        massarNumber: String,
        teacherName: String,
        allQuizzes: List<Quiz>,
        allAttempts: List<QuizAttempt>,
        dateFormatter: (Long) -> String = { millis ->
            SimpleDateFormat("dd/MM/yyyy", Locale.FRANCE).format(java.util.Date(millis))
        }
    ): StudentBulletinReport {
        val classQuizzes = allQuizzes
            .filter { it.classId == svtClass.id }
            .sortedWith(compareBy<Quiz> { it.createdAt?.seconds ?: Long.MAX_VALUE }.thenBy { it.title.lowercase() })

        val studentAttemptsByQuiz = allAttempts
            .filter { att ->
                att.classId == svtClass.id && (
                    att.studentId in studentIds ||
                        (studentIds.isEmpty() && att.studentName.equals(studentName, ignoreCase = true))
                    )
            }
            .groupBy { it.quizId }

        val rows = classQuizzes.map { quiz ->
            val maxQuizScore = computeQuizMaxScore(quiz)
            val bestAttempt = studentAttemptsByQuiz[quiz.id]
                ?.maxByOrNull { att ->
                    val denom = att.maxScore.takeIf { it > 0.0 } ?: maxQuizScore
                    att.score / denom
                }

            if (bestAttempt == null) {
                StudentBulletinQuizRow(
                    quizId = quiz.id,
                    quizTitle = quiz.title,
                    chapterSvt = quiz.chapterSvt,
                    attempted = false,
                    score = 0.0,
                    maxScore = maxQuizScore,
                    percentage = 0,
                    durationSeconds = 0L,
                    completedDateLabel = "—",
                    status = BulletinQuizStatus.NOT_TAKEN_FAILED
                )
            } else {
                val denom = bestAttempt.maxScore.takeIf { it > 0.0 } ?: maxQuizScore
                val safeScore = bestAttempt.score.coerceIn(0.0, denom)
                val pct = ((safeScore / denom) * 100.0).roundToInt().coerceIn(0, 100)
                val completedMillis = bestAttempt.completedAt?.toDate()?.time
                    ?: bestAttempt.createdAt?.toDate()?.time
                val dateLabel = if (completedMillis != null && completedMillis > 0L) {
                    dateFormatter(completedMillis)
                } else "—"
                StudentBulletinQuizRow(
                    quizId = quiz.id,
                    quizTitle = quiz.title,
                    chapterSvt = quiz.chapterSvt,
                    attempted = true,
                    score = safeScore,
                    maxScore = denom,
                    percentage = pct,
                    durationSeconds = bestAttempt.totalDurationSeconds.coerceAtLeast(0L),
                    completedDateLabel = dateLabel,
                    status = if (pct >= 50) BulletinQuizStatus.PASSED else BulletinQuizStatus.FAILED
                )
            }
        }

        val totalQuizzes = rows.size
        val attemptedCount = rows.count { it.attempted }
        val notTakenCount = totalQuizzes - attemptedCount
        val passedCount = rows.count { it.status == BulletinQuizStatus.PASSED }
        // Unattempted quizzes are explicitly counted as failed
        val failedCount = rows.count { it.status != BulletinQuizStatus.PASSED }
        val totalScore = rows.sumOf { it.score }
        val totalMaxScore = rows.sumOf { it.maxScore }
        val overallPct = if (totalQuizzes > 0) {
            (rows.sumOf { it.percentage }.toDouble() / totalQuizzes.toDouble()).roundToInt().coerceIn(0, 100)
        } else 0
        val grade20 = ((overallPct / 100.0) * 20.0 * 10.0).roundToInt() / 10.0
        val participationPct = if (totalQuizzes > 0) {
            ((attemptedCount.toDouble() / totalQuizzes.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else 0

        return StudentBulletinReport(
            studentName = studentName.trim().ifBlank { "Élève" },
            massarNumber = massarNumber.trim(),
            className = svtClass.name,
            level = svtClass.level,
            academicYear = svtClass.academicYear,
            establishmentName = svtClass.establishmentName,
            teacherName = teacherName.ifBlank { svtClass.teacherName },
            rows = rows,
            totalQuizzesCount = totalQuizzes,
            attemptedCount = attemptedCount,
            notTakenCount = notTakenCount,
            passedCount = passedCount,
            failedCount = failedCount,
            totalScore = totalScore,
            totalMaxScore = totalMaxScore,
            overallPercentage = overallPct,
            gradeOutOf20 = grade20,
            participationRatePct = participationPct
        )
    }

    private fun computeQuizMaxScore(quiz: Quiz): Double {
        if (quiz.questions.isEmpty()) return 1.0
        val total = quiz.questions.sumOf { q ->
            if (q.isDiagramQuestion) q.diagramZones.size.coerceAtLeast(1).toDouble() else 1.0
        }
        return total.coerceAtLeast(1.0)
    }

    fun formatScore(value: Double): String {
        return if (value % 1.0 == 0.0) value.toInt().toString()
        else String.format(Locale.US, "%.1f", value)
    }

    fun formatGrade20(value: Double): String {
        return String.format(Locale.US, "%.1f/20", value)
    }
}

object StudentBulletinPdfExporter {

    suspend fun exportBulletinPdf(
        context: Context,
        report: StudentBulletinReport,
        avatarUrl: String?
    ): Result<AiPdfDownloadResult> = withContext(Dispatchers.IO) {
        val avatarBitmap = loadAvatarBitmapForPdf(avatarUrl)
        try {
            val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
                prefix = "Bulletin_SVT",
                subjectName = "${report.className}_${report.studentName}"
            )
            val docTitle = context.getString(R.string.bulletin_pdf_title, report.studentName)
            val subtitle = listOfNotNull(
                report.establishmentName.takeIf { it.isNotBlank() },
                report.className.takeIf { it.isNotBlank() },
                report.level.takeIf { it.isNotBlank() },
                report.academicYear.takeIf { it.isNotBlank() }
            ).joinToString(" • ")

            val metaPills = buildList {
                if (report.massarNumber.isNotBlank()) add("Massar : ${report.massarNumber}")
                add("${report.totalQuizzesCount} QCM")
                if (report.teacherName.isNotBlank()) add("Prof. ${report.teacherName}")
            }

            val avgColor = when {
                report.overallPercentage >= 65 -> Triple(21, 128, 61)
                report.overallPercentage >= 50 -> Triple(180, 108, 12)
                else -> Triple(185, 28, 28)
            }

            val kpis = listOf(
                AiPdfKpiItem(
                    label = context.getString(R.string.bulletin_kpi_average),
                    value = StudentBulletinLogic.formatGrade20(report.gradeOutOf20),
                    subtitle = "${report.overallPercentage}%",
                    colorRgb = avgColor
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.bulletin_kpi_passed),
                    value = "${report.passedCount}/${report.totalQuizzesCount}",
                    subtitle = context.getString(R.string.bulletin_kpi_passed_sub),
                    colorRgb = Triple(21, 128, 61)
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.bulletin_kpi_failed),
                    value = "${report.failedCount}/${report.totalQuizzesCount}",
                    subtitle = context.getString(R.string.bulletin_kpi_not_taken_sub, report.notTakenCount),
                    colorRgb = Triple(185, 28, 28)
                ),
                AiPdfKpiItem(
                    label = context.getString(R.string.bulletin_kpi_participation),
                    value = "${report.participationRatePct}%",
                    subtitle = "${report.attemptedCount}/${report.totalQuizzesCount} faits",
                    colorRgb = Triple(29, 78, 216)
                )
            )

            val tableRows = if (report.rows.isEmpty()) {
                listOf(
                    listOf("—", context.getString(R.string.bulletin_no_quizzes_msg), "—", "—", "—", "—", "—")
                )
            } else {
                report.rows.mapIndexed { idx, row ->
                    val statusLabel = when (row.status) {
                        BulletinQuizStatus.PASSED -> context.getString(R.string.bulletin_status_passed)
                        BulletinQuizStatus.FAILED -> context.getString(R.string.bulletin_status_failed)
                        BulletinQuizStatus.NOT_TAKEN_FAILED -> context.getString(R.string.bulletin_status_not_taken_failed)
                    }
                    listOf(
                        "${idx + 1}",
                        row.quizTitle,
                        row.chapterSvt.ifBlank { "—" },
                        "${StudentBulletinLogic.formatScore(row.score)}/${StudentBulletinLogic.formatScore(row.maxScore)}",
                        "${row.percentage}%",
                        row.completedDateLabel,
                        statusLabel
                    )
                }
            }

            val qcmTable = AiPdfTable(
                headers = listOf(
                    "#",
                    context.getString(R.string.bulletin_col_quiz),
                    context.getString(R.string.bulletin_col_chapter),
                    context.getString(R.string.bulletin_col_score),
                    "%",
                    context.getString(R.string.bulletin_col_date),
                    context.getString(R.string.bulletin_col_status)
                ),
                rows = tableRows,
                columnWeights = listOf(0.45f, 2.3f, 1.3f, 0.85f, 0.6f, 1.0f, 1.45f),
                headerColorRgb = Triple(15, 118, 110),
                statusColumnIndex = 6
            )

            val appreciation = when {
                report.totalQuizzesCount == 0 -> context.getString(R.string.bulletin_no_quizzes_msg)
                report.overallPercentage >= 80 -> context.getString(R.string.bulletin_appreciation_excellent)
                report.overallPercentage >= 65 -> context.getString(R.string.bulletin_appreciation_good)
                report.overallPercentage >= 50 -> context.getString(R.string.bulletin_appreciation_average)
                else -> context.getString(R.string.bulletin_appreciation_support)
            }

            val sections = listOf(
                AiPdfSection(
                    title = context.getString(R.string.bulletin_section_summary),
                    subtitle = context.getString(R.string.bulletin_section_summary_sub),
                    accentColorRgb = Triple(18, 92, 62),
                    kpis = kpis
                ),
                AiPdfSection(
                    title = context.getString(R.string.bulletin_section_results),
                    subtitle = context.getString(R.string.bulletin_section_results_sub),
                    accentColorRgb = Triple(15, 118, 110),
                    tables = listOf(qcmTable)
                ),
                AiPdfSection(
                    title = context.getString(R.string.bulletin_section_appreciation),
                    subtitle = context.getString(R.string.bulletin_section_appreciation_sub),
                    accentColorRgb = Triple(29, 78, 216),
                    bodyLines = buildList {
                        add(appreciation)
                        if (report.notTakenCount > 0) {
                            add("• " + context.getString(R.string.bulletin_not_taken_rule_note, report.notTakenCount))
                        }
                        add("• " + context.getString(R.string.bulletin_signature_line, report.teacherName.ifBlank { "—" }))
                    }
                )
            )

            AiAnalysisPdfExporter.exportToDownloadsAndGetUri(
                context = context,
                fileName = fileName,
                documentTitle = docTitle,
                subtitle = subtitle,
                sections = sections,
                headerMetaPills = metaPills,
                headerAvatarBitmap = avatarBitmap,
                footerNote = context.getString(R.string.bulletin_footer_note)
            )
        } finally {
            avatarBitmap?.recycle()
        }
    }

    private suspend fun loadAvatarBitmapForPdf(avatarUrl: String?): Bitmap? = withContext(Dispatchers.IO) {
        val clean = avatarUrl?.trim().orEmpty()
        if (clean.isEmpty()) return@withContext null
        if (AvatarStorageHelper.isDataUri(clean)) {
            return@withContext AvatarStorageHelper.decodeDataUriBitmap(clean)
        }
        if (AvatarStorageHelper.isRemoteHttpUrl(clean)) {
            return@withContext runCatching {
                val conn = (URL(clean).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    instanceFollowRedirects = true
                }
                conn.inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }.getOrNull()
        }
        null
    }
}
