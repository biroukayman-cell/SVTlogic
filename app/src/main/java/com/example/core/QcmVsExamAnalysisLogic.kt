package com.example.core

import com.example.data.model.Enrollment
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

data class ExamColumnCandidate(
    val id: String,
    val label: String,
    val sheetNames: List<String>,
    val validScoreCount: Int,
    val minScore: Double,
    val maxScore: Double,
    val averageScore: Double
)

data class ParsedExamStudentRow(
    val sheetName: String,
    val massarCode: String,
    val fullName: String,
    val normalizedMassar: String,
    val normalizedName: String,
    val scoresByColumnId: Map<String, Double>
)

data class ExamGradesWorkbookSummary(
    val fileName: String,
    val sheetNames: List<String>,
    val examColumns: List<ExamColumnCandidate>,
    val studentRows: List<ParsedExamStudentRow>
)

sealed interface QcmExamScope {
    data object AllClasses : QcmExamScope
    data class SingleClass(val svtClass: SvtClass) : QcmExamScope
}

/**
 * The 3 pedagogical student categories used for class grouping & remediation planning.
 */
enum class StudentExamCategory(
    val order: Int,
    val labelFr: String,
    val shortLabelFr: String,
    val criteriaFr: String,
    val colorRgb: Triple<Int, Int, Int>
) {
    CONSOLIDATION(
        order = 1,
        labelFr = "Catégorie 1 — Consolidation & Approfondissement",
        shortLabelFr = "Cat. 1 : Consolidation",
        criteriaFr = "Moyenne CC ≥ 14/20",
        colorRgb = Triple(21, 128, 61)
    ),
    REINFORCEMENT(
        order = 2,
        labelFr = "Catégorie 2 — Renforcement ciblé",
        shortLabelFr = "Cat. 2 : Renforcement",
        criteriaFr = "10 ≤ Moyenne CC < 14/20",
        colorRgb = Triple(180, 108, 12)
    ),
    PRIORITY_SUPPORT(
        order = 3,
        labelFr = "Catégorie 3 — Soutien prioritaire",
        shortLabelFr = "Cat. 3 : Soutien prioritaire",
        criteriaFr = "Moyenne CC < 10/20",
        colorRgb = Triple(185, 28, 28)
    )
}

data class StudentQcmExamRow(
    val studentName: String,
    val massarCode: String,
    val classId: String,
    val className: String,
    val quizCountTaken: Int,
    val totalPublishedQuizzes: Int,
    val qcmAverageOutOf20: Double?,
    val examAverageOutOf20: Double,
    val examScoresByColumnId: Map<String, Double>,
    val deltaExamMinusQcm: Double?,
    val category: StudentExamCategory,
    val observationNote: String
)

data class CategoryGroupStats(
    val category: StudentExamCategory,
    val count: Int,
    val sharePercent: Double,
    val averageQcmOutOf20: Double?,
    val averageExamOutOf20: Double,
    val averageDelta: Double?,
    val qcmParticipationRatePercent: Double,
    val students: List<StudentQcmExamRow>,
    val pedagogicalAction: String
)

data class PrepGroupExamStats(
    val key: String,
    val label: String,
    val studentCount: Int,
    val sharePercent: Double,
    val averageExamOutOf20: Double?,
    val passRatePercent: Double?,
    val colorRgb: Triple<Int, Int, Int>
)

data class ExamDistributionBucket(
    val label: String,
    val count: Int,
    val sharePercent: Double,
    val colorRgb: Triple<Int, Int, Int>
)

data class ClassQcmExamSummary(
    val classId: String,
    val className: String,
    val level: String,
    val matchedCount: Int,
    val totalRosterCount: Int,
    val qcmParticipationPercent: Double,
    val averageQcmOutOf20: Double?,
    val averageExamOutOf20: Double,
    val averageDelta: Double?,
    val passRatePercent: Double,
    val pearsonR: Double?,
    val consolidationCount: Int,
    val reinforcementCount: Int,
    val prioritySupportCount: Int
)

data class ExamColumnStats(
    val columnId: String,
    val label: String,
    val studentCount: Int,
    val mean: Double,
    val median: Double,
    val min: Double,
    val max: Double,
    val stdDev: Double,
    val passRatePercent: Double,
    val deltaFromPrevious: Double?
)

data class QuizExamAlignmentMetric(
    val quizId: String,
    val quizTitle: String,
    val chapterSvt: String,
    val classId: String,
    val className: String,
    val matchesChapters: Boolean,
    val attemptStudentCount: Int,
    val targetStudentCount: Int,
    val avgScoreOutOf20: Double,
    val passRatePercent: Double,
    val avgExamScoreOfParticipants: Double?,
    val deltaExamMinusQcm: Double?,
    val topMissedQuestions: List<MissedQuestionNote>
)

data class MissedQuestionNote(
    val questionIndex: Int,
    val questionSnippet: String,
    val errorRatePercent: Double,
    val totalAnswers: Int
)

data class QcmExamAnalysisReport(
    val scope: QcmExamScope,
    val scopeLabel: String,
    val workbookFileName: String,
    val selectedExamColumns: List<ExamColumnCandidate>,
    val chaptersInput: String,
    val filterQuizzesByChapters: Boolean,
    val totalMatchedStudents: Int,
    val totalExcelStudentsInScope: Int,
    val unmatchedExcelCount: Int,
    val qcmParticipantCount: Int,
    val qcmParticipationRatePercent: Double,
    val averageQcmOutOf20: Double?,
    val averageExamOutOf20: Double,
    val medianExamOutOf20: Double,
    val stdDevExamOutOf20: Double,
    val averageDeltaExamMinusQcm: Double?,
    val examPassRatePercent: Double,
    val pearsonR: Double?,
    val pearsonInterpretation: String,
    val qcmGainPointsOutOf20: Double?,
    val qcmImpactInsight: String,
    val categoryGroups: List<CategoryGroupStats>,
    val prepGroups: List<PrepGroupExamStats>,
    val distributionBuckets: List<ExamDistributionBucket>,
    val classSummaries: List<ClassQcmExamSummary>,
    val columnStats: List<ExamColumnStats>,
    val quizAlignments: List<QuizExamAlignmentMetric>,
    val studentRows: List<StudentQcmExamRow>,
    val matchedQuizCount: Int,
    val totalQuizCountInScope: Int,
    val remediationActions: List<String>
)

object QcmVsExamAnalysisLogic {

    private val MASSAR_HEADER_TOKENS = listOf(
        "massar", "code massar", "cne", "code eleve", "code élève",
        "مسار", "رمز مسار", "رقم مسار", "الرمز"
    )
    private val FULL_NAME_HEADER_TOKENS = listOf(
        "nom et prenom", "nom prenom", "nom complet", "eleve", "élève", "etudiant", "étudiant",
        "الاسم الكامل", "الاسم و النسب", "الاسم والنسب", "التلميذ", "التلميذة", "اسم التلميذ"
    )
    private val LAST_NAME_HEADER_TOKENS = listOf("nom", "نسب", "النسب", "الاسم العائلي")
    private val FIRST_NAME_HEADER_TOKENS = listOf("prenom", "prénom", "اسم", "الاسم", "الاسم الشخصي")
    private val NON_GRADE_HEADER_TOKENS = listOf(
        "massar", "cne", "code", "nom", "prenom", "prénom", "eleve", "élève",
        "date", "naissance", "genre", "sexe", "telephone", "tél", "tel", "email",
        "classe", "groupe", "observation", "remarque", "appreciation", "appréciation",
        "rang", "classement", "n°", "num", "numero", "numéro", "ordre", "id",
        "مسار", "الاسم", "النسب", "تاريخ", "الازدياد", "النوع", "الجنس", "الهاتف",
        "القسم", "ملاحظ", "الترتيب", "الرقم", "ر.ت", "رت"
    )
    private val GRADE_HEADER_KEYWORDS = listOf(
        "cc", "controle", "contrôle", "devoir", "note", "exam", "moyenne", "moy",
        "ds", "eval", "éval", "interro", "composition", "s1", "s2", "semestre",
        "الفرض", "فرض", "نقطة", "النقطة", "المراقبة", "المعدل", "معدل", "اختبار", "امتحان"
    )
    private val ABSENCE_TOKENS = setOf(
        "", "-", "—", "–", "abs", "ab", "absent", "absente", "g", "nc", "n/c", "n.c",
        "disp", "dispense", "dispensé", "غ", "غائب", "غائبة", "معفى", "معفاة", "na", "n/a"
    )
    private val CHAPTER_STOP_WORDS = setOf(
        "les", "des", "une", "dans", "pour", "par", "sur", "avec", "sans", "aux", "est",
        "sont", "chapitre", "cours", "unite", "unité", "sequence", "séquence", "partie",
        "controle", "contrôle", "devoir", "cc1", "cc2", "cc3", "cc4", "svt", "et", "du",
        "de", "la", "le", "au", "en", "في", "من", "على", "إلى", "عن", "درس", "فصل", "وحدة"
    )

    /**
     * Parses multi-sheet workbooks into structured exam grade columns and student rows.
     * Supports French, Arabic, and Massar Excel exports (1 exam, several exams, or all exams).
     */
    fun extractGradeColumnsFromSheets(
        fileName: String,
        sheets: List<ParsedExcelSheet>
    ): ExamGradesWorkbookSummary {
        val validSheetNames = mutableListOf<String>()
        val columnAccumulator = linkedMapOf<String, ColumnAcc>()
        val parsedStudents = mutableListOf<ParsedExamStudentRow>()

        for (sheet in sheets) {
            val rows = sheet.rows.filter { row -> row.any { it.trim().isNotEmpty() } }
            if (rows.size < 2) continue

            val headerInfo = detectHeaderRow(rows) ?: continue
            val headerRow = rows[headerInfo.rowIndex]
            val dataRows = rows.drop(headerInfo.rowIndex + 1)

            val candidateGradeCols = detectGradeColumns(headerRow, headerInfo, dataRows)
            if (candidateGradeCols.isEmpty()) continue

            validSheetNames.add(sheet.name.ifBlank { "Feuille" })
            val sheetLabel = sheet.name.ifBlank { "Feuille" }

            // Map each sheet's column index to a stable workbook-level column ID (merging identical headers across sheets)
            val colIdxToId = mutableMapOf<Int, String>()
            for ((colIdx, colLabel) in candidateGradeCols) {
                val id = normalizeHeaderKey(colLabel).ifBlank { "col_$colIdx" }
                colIdxToId[colIdx] = id
                val acc = columnAccumulator.getOrPut(id) {
                    ColumnAcc(id = id, displayLabel = colLabel)
                }
                if (sheetLabel !in acc.sheetNames) {
                    acc.sheetNames.add(sheetLabel)
                }
            }

            for (row in dataRows) {
                val massarRaw = headerInfo.massarCol?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()
                val fullNameRaw = resolveStudentName(row, headerInfo)
                if (massarRaw.isBlank() && fullNameRaw.isBlank()) continue

                // Skip summary/footer rows such as "Moyenne de la classe"
                val loweredName = normalizeText(fullNameRaw)
                if (isSummaryFooterRow(loweredName)) continue

                val scores = linkedMapOf<String, Double>()
                for ((colIdx, colId) in colIdxToId) {
                    val parsed = parseGradeOutOf20(row.getOrNull(colIdx))
                    if (parsed != null) {
                        scores[colId] = parsed
                        columnAccumulator[colId]?.scores?.add(parsed)
                    }
                }
                if (scores.isEmpty()) continue

                parsedStudents.add(
                    ParsedExamStudentRow(
                        sheetName = sheetLabel,
                        massarCode = massarRaw,
                        fullName = fullNameRaw.ifBlank { massarRaw },
                        normalizedMassar = normalizeMassar(massarRaw),
                        normalizedName = normalizeText(fullNameRaw),
                        scoresByColumnId = scores
                    )
                )
            }
        }

        val examColumns = columnAccumulator.values
            .filter { it.scores.isNotEmpty() }
            .map { acc ->
                ExamColumnCandidate(
                    id = acc.id,
                    label = acc.displayLabel,
                    sheetNames = acc.sheetNames.toList(),
                    validScoreCount = acc.scores.size,
                    minScore = acc.scores.minOrNull() ?: 0.0,
                    maxScore = acc.scores.maxOrNull() ?: 0.0,
                    averageScore = acc.scores.average()
                )
            }

        return ExamGradesWorkbookSummary(
            fileName = fileName,
            sheetNames = validSheetNames.distinct(),
            examColumns = examColumns,
            studentRows = parsedStudents
        )
    }

    /**
     * Checks how many quizzes in the selected scope match the teacher's chapters text.
     */
    fun countMatchingQuizzes(
        chaptersInput: String,
        quizzes: List<Quiz>,
        scope: QcmExamScope
    ): Pair<Int, Int> {
        val scopedQuizzes = scopeQuizzes(quizzes, scope)
        val tokens = extractChapterTokens(chaptersInput)
        if (tokens.isEmpty()) return scopedQuizzes.size to scopedQuizzes.size
        val matched = scopedQuizzes.count { quizMatchesChapterTokens(it, tokens) }
        return matched to scopedQuizzes.size
    }

    /**
     * Runs the complete deterministic on-device pedagogical & statistical analysis
     * (0 Firestore reads/writes — respects Firebase quota).
     */
    fun analyze(
        scope: QcmExamScope,
        workbook: ExamGradesWorkbookSummary,
        selectedColumnIds: Set<String>,
        chaptersInput: String,
        filterQuizzesByChapters: Boolean,
        classes: List<SvtClass>,
        roster: List<RosterStudent>,
        enrollments: List<Enrollment>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>
    ): QcmExamAnalysisReport {
        val selectedCols = workbook.examColumns.filter {
            selectedColumnIds.isEmpty() || it.id in selectedColumnIds
        }
        val effectiveCols = selectedCols.ifEmpty { workbook.examColumns }
        val activeColIds = effectiveCols.map { it.id }.toSet()

        val targetClasses = when (scope) {
            is QcmExamScope.AllClasses -> classes
            is QcmExamScope.SingleClass -> listOf(scope.svtClass)
        }
        val targetClassIds = targetClasses.map { it.id }.toSet()
        val classById = targetClasses.associateBy { it.id }

        val scopedRoster = roster.filter { it.classId in targetClassIds }
        val scopedEnrollments = enrollments.filter {
            it.classId in targetClassIds && it.status == "approved"
        }
        val directory = buildStudentDirectory(targetClasses, scopedRoster, scopedEnrollments)

        val scopedQuizzesAll = scopeQuizzes(quizzes, scope)
        val chapterTokens = extractChapterTokens(chaptersInput)
        val quizMatchesMap = scopedQuizzesAll.associate { quiz ->
            quiz.id to (chapterTokens.isEmpty() || quizMatchesChapterTokens(quiz, chapterTokens))
        }
        val effectiveQuizzes = if (filterQuizzesByChapters && chapterTokens.isNotEmpty()) {
            scopedQuizzesAll.filter { quizMatchesMap[it.id] == true }.ifEmpty { scopedQuizzesAll }
        } else {
            scopedQuizzesAll
        }
        val effectiveQuizIds = effectiveQuizzes.map { it.id }.toSet()
        val matchedQuizCount = scopedQuizzesAll.count { quizMatchesMap[it.id] == true }

        // Best attempt per (studentId, quizId) normalized out of 20
        val bestAttemptByStudentQuiz = mutableMapOf<Pair<String, String>, Double>()
        for (attempt in attempts) {
            if (attempt.quizId !in effectiveQuizIds) continue
            if (attempt.maxScore <= 0.0) continue
            val score20 = (attempt.score / attempt.maxScore * 20.0).coerceIn(0.0, 20.0)
            val key = attempt.studentId to attempt.quizId
            val existing = bestAttemptByStudentQuiz[key]
            if (existing == null || score20 > existing) {
                bestAttemptByStudentQuiz[key] = score20
            }
        }

        // Deduplicate student matches from Excel (if a student appears across multiple sheets, merge exam scores)
        val mergedByDirectoryKey = linkedMapOf<String, MutableMatchedStudent>()
        var unmatchedExcelCount = 0

        for (excelRow in workbook.studentRows) {
            val activeScores = excelRow.scoresByColumnId.filterKeys { it in activeColIds }
            if (activeScores.isEmpty()) continue

            val matched = findBestDirectoryMatch(excelRow, directory)
            if (matched == null) {
                unmatchedExcelCount++
                continue
            }
            val acc = mergedByDirectoryKey.getOrPut(matched.key) {
                MutableMatchedStudent(matched)
            }
            for ((colId, score) in activeScores) {
                acc.examScores[colId] = score
            }
        }

        // Build StudentQcmExamRow list
        val studentRows = mergedByDirectoryKey.values.map { matchedAcc ->
            val dir = matchedAcc.entry
            val classQuizzes = effectiveQuizzes.filter { it.classId == dir.classId || it.classId.isBlank() }
            val studentQuizScores = mutableListOf<Double>()
            for (quiz in classQuizzes) {
                var bestForStudent: Double? = null
                for (sid in dir.studentIds) {
                    val s = bestAttemptByStudentQuiz[sid to quiz.id]
                    if (s != null && (bestForStudent == null || s > bestForStudent)) {
                        bestForStudent = s
                    }
                }
                if (bestForStudent != null) {
                    studentQuizScores.add(bestForStudent)
                }
            }

            val qcmAvg = if (studentQuizScores.isNotEmpty()) studentQuizScores.average() else null
            val examAvg = matchedAcc.examScores.values.average()
            val delta = qcmAvg?.let { examAvg - it }
            val category = classifyStudentCategory(examAvg)
            val obs = buildStudentObservation(qcmAvg, examAvg, studentQuizScores.size, classQuizzes.size)

            StudentQcmExamRow(
                studentName = dir.officialName,
                massarCode = dir.massarCode,
                classId = dir.classId,
                className = classById[dir.classId]?.name ?: dir.className,
                quizCountTaken = studentQuizScores.size,
                totalPublishedQuizzes = classQuizzes.size,
                qcmAverageOutOf20 = qcmAvg,
                examAverageOutOf20 = examAvg,
                examScoresByColumnId = matchedAcc.examScores.toMap(),
                deltaExamMinusQcm = delta,
                category = category,
                observationNote = obs
            )
        }.sortedWith(compareBy<StudentQcmExamRow> { it.category.order }.thenByDescending { it.examAverageOutOf20 })

        val totalMatched = studentRows.size
        val qcmParticipants = studentRows.filter { it.qcmAverageOutOf20 != null }
        val nonParticipants = studentRows.filter { it.qcmAverageOutOf20 == null }
        val qcmParticipationPct = percentOf(qcmParticipants.size, totalMatched)

        val avgQcm = if (qcmParticipants.isNotEmpty()) {
            qcmParticipants.mapNotNull { it.qcmAverageOutOf20 }.average()
        } else null
        val examScoresList = studentRows.map { it.examAverageOutOf20 }
        val avgExam = if (examScoresList.isNotEmpty()) examScoresList.average() else 0.0
        val medExam = computeMedian(examScoresList)
        val stdDevExam = computeStdDev(examScoresList, avgExam)
        val avgDelta = if (qcmParticipants.isNotEmpty()) {
            qcmParticipants.mapNotNull { it.deltaExamMinusQcm }.average()
        } else null
        val examPassRate = percentOf(studentRows.count { it.examAverageOutOf20 >= 10.0 }, totalMatched)

        // Pearson correlation r between QCM avg (done BEFORE exam) and CC avg
        val pairs = qcmParticipants.mapNotNull { row ->
            row.qcmAverageOutOf20?.let { it to row.examAverageOutOf20 }
        }
        val pearsonR = computePearsonR(pairs)
        val pearsonInterp = interpretPearsonR(pearsonR, pairs.size)

        // Impact of QCM preparation before exam
        val qcmGain = if (qcmParticipants.isNotEmpty() && nonParticipants.isNotEmpty()) {
            qcmParticipants.map { it.examAverageOutOf20 }.average() -
                nonParticipants.map { it.examAverageOutOf20 }.average()
        } else null
        val qcmImpactInsight = buildQcmImpactInsight(
            qcmGain = qcmGain,
            participantCount = qcmParticipants.size,
            nonParticipantCount = nonParticipants.size,
            pearsonR = pearsonR
        )

        // 3 Pedagogical Student Categories (requested explicitly by teacher)
        val categoryGroups = StudentExamCategory.entries.map { cat ->
            val members = studentRows.filter { it.category == cat }
            val membersWithQcm = members.filter { it.qcmAverageOutOf20 != null }
            CategoryGroupStats(
                category = cat,
                count = members.size,
                sharePercent = percentOf(members.size, totalMatched),
                averageQcmOutOf20 = if (membersWithQcm.isNotEmpty()) {
                    membersWithQcm.mapNotNull { it.qcmAverageOutOf20 }.average()
                } else null,
                averageExamOutOf20 = if (members.isNotEmpty()) {
                    members.map { it.examAverageOutOf20 }.average()
                } else 0.0,
                averageDelta = if (membersWithQcm.isNotEmpty()) {
                    membersWithQcm.mapNotNull { it.deltaExamMinusQcm }.average()
                } else null,
                qcmParticipationRatePercent = percentOf(membersWithQcm.size, members.size),
                students = members,
                pedagogicalAction = defaultActionForCategory(cat)
            )
        }

        // Preparation cohorts (QCM done before exam)
        val prepGroups = buildPrepGroups(studentRows, totalMatched)

        // Exam score distribution buckets
        val distributionBuckets = buildDistributionBuckets(examScoresList, totalMatched)

        // Inter-class summaries
        val classSummaries = targetClasses.map { cls ->
            val clsRows = studentRows.filter { it.classId == cls.id }
            val clsQcmRows = clsRows.filter { it.qcmAverageOutOf20 != null }
            val clsPairs = clsQcmRows.mapNotNull { r -> r.qcmAverageOutOf20?.let { it to r.examAverageOutOf20 } }
            val clsRosterCount = directory.count { it.classId == cls.id }
            ClassQcmExamSummary(
                classId = cls.id,
                className = cls.name,
                level = cls.level,
                matchedCount = clsRows.size,
                totalRosterCount = clsRosterCount,
                qcmParticipationPercent = percentOf(clsQcmRows.size, clsRows.size),
                averageQcmOutOf20 = if (clsQcmRows.isNotEmpty()) clsQcmRows.mapNotNull { it.qcmAverageOutOf20 }.average() else null,
                averageExamOutOf20 = if (clsRows.isNotEmpty()) clsRows.map { it.examAverageOutOf20 }.average() else 0.0,
                averageDelta = if (clsQcmRows.isNotEmpty()) clsQcmRows.mapNotNull { it.deltaExamMinusQcm }.average() else null,
                passRatePercent = percentOf(clsRows.count { it.examAverageOutOf20 >= 10.0 }, clsRows.size),
                pearsonR = computePearsonR(clsPairs),
                consolidationCount = clsRows.count { it.category == StudentExamCategory.CONSOLIDATION },
                reinforcementCount = clsRows.count { it.category == StudentExamCategory.REINFORCEMENT },
                prioritySupportCount = clsRows.count { it.category == StudentExamCategory.PRIORITY_SUPPORT }
            )
        }.filter { it.matchedCount > 0 }.sortedByDescending { it.averageExamOutOf20 }

        // Multi-exam progression stats
        var previousMean: Double? = null
        val columnStats = effectiveCols.mapNotNull { col ->
            val colScores = studentRows.mapNotNull { it.examScoresByColumnId[col.id] }
            if (colScores.isEmpty()) return@mapNotNull null
            val mean = colScores.average()
            val deltaPrev = previousMean?.let { mean - it }
            previousMean = mean
            ExamColumnStats(
                columnId = col.id,
                label = col.label,
                studentCount = colScores.size,
                mean = mean,
                median = computeMedian(colScores),
                min = colScores.minOrNull() ?: 0.0,
                max = colScores.maxOrNull() ?: 0.0,
                stdDev = computeStdDev(colScores, mean),
                passRatePercent = percentOf(colScores.count { it >= 10.0 }, colScores.size),
                deltaFromPrevious = deltaPrev
            )
        }

        // Quiz alignment & top missed questions
        val studentByStudentId = mutableMapOf<String, StudentQcmExamRow>()
        for (row in studentRows) {
            val matchingDir = mergedByDirectoryKey.values.find {
                it.entry.classId == row.classId && it.entry.officialName == row.studentName
            }
            matchingDir?.entry?.studentIds?.forEach { sid -> studentByStudentId[sid] = row }
        }

        val quizAlignments = effectiveQuizzes.map { quiz ->
            val clsName = classById[quiz.classId]?.name ?: ""
            val quizAttempts = attempts.filter { it.quizId == quiz.id && it.maxScore > 0.0 }
            val latestByStudent = quizAttempts.groupBy { it.studentId }
                .mapValues { (_, list) -> list.maxByOrNull { it.score / it.maxScore }!! }
            val scores20 = latestByStudent.values.map { (it.score / it.maxScore * 20.0).coerceIn(0.0, 20.0) }
            val targetCount = studentRows.count { it.classId == quiz.classId || quiz.classId.isBlank() }
            val avgQuizScore = if (scores20.isNotEmpty()) scores20.average() else 0.0
            val passPct = percentOf(scores20.count { it >= 10.0 }, scores20.size)
            val participantExamScores = latestByStudent.keys.mapNotNull { sid ->
                studentByStudentId[sid]?.examAverageOutOf20
            }
            val avgExamPart = if (participantExamScores.isNotEmpty()) participantExamScores.average() else null
            val delta = avgExamPart?.let { it - avgQuizScore }

            val topMissed = computeTopMissedQuestions(quiz, latestByStudent.values.toList())
            QuizExamAlignmentMetric(
                quizId = quiz.id,
                quizTitle = quiz.title,
                chapterSvt = quiz.chapterSvt,
                classId = quiz.classId,
                className = clsName,
                matchesChapters = quizMatchesMap[quiz.id] == true,
                attemptStudentCount = latestByStudent.size,
                targetStudentCount = targetCount,
                avgScoreOutOf20 = avgQuizScore,
                passRatePercent = passPct,
                avgExamScoreOfParticipants = avgExamPart,
                deltaExamMinusQcm = delta,
                topMissedQuestions = topMissed
            )
        }.sortedWith(compareByDescending<QuizExamAlignmentMetric> { it.attemptStudentCount }.thenBy { it.avgScoreOutOf20 })

        val remediationActions = buildRemediationActions(
            categoryGroups = categoryGroups,
            studentRows = studentRows,
            nonParticipants = nonParticipants,
            quizAlignments = quizAlignments,
            qcmGain = qcmGain,
            chaptersInput = chaptersInput
        )

        val scopeLabel = when (scope) {
            is QcmExamScope.AllClasses -> "Toutes les classes (${targetClasses.size})"
            is QcmExamScope.SingleClass -> scope.svtClass.name
        }

        return QcmExamAnalysisReport(
            scope = scope,
            scopeLabel = scopeLabel,
            workbookFileName = workbook.fileName,
            selectedExamColumns = effectiveCols,
            chaptersInput = chaptersInput.trim(),
            filterQuizzesByChapters = filterQuizzesByChapters,
            totalMatchedStudents = totalMatched,
            totalExcelStudentsInScope = totalMatched + unmatchedExcelCount,
            unmatchedExcelCount = unmatchedExcelCount,
            qcmParticipantCount = qcmParticipants.size,
            qcmParticipationRatePercent = qcmParticipationPct,
            averageQcmOutOf20 = avgQcm,
            averageExamOutOf20 = avgExam,
            medianExamOutOf20 = medExam,
            stdDevExamOutOf20 = stdDevExam,
            averageDeltaExamMinusQcm = avgDelta,
            examPassRatePercent = examPassRate,
            pearsonR = pearsonR,
            pearsonInterpretation = pearsonInterp,
            qcmGainPointsOutOf20 = qcmGain,
            qcmImpactInsight = qcmImpactInsight,
            categoryGroups = categoryGroups,
            prepGroups = prepGroups,
            distributionBuckets = distributionBuckets,
            classSummaries = classSummaries,
            columnStats = columnStats,
            quizAlignments = quizAlignments,
            studentRows = studentRows,
            matchedQuizCount = matchedQuizCount,
            totalQuizCountInScope = scopedQuizzesAll.size,
            remediationActions = remediationActions
        )
    }

    internal fun classifyStudentCategory(examAverageOutOf20: Double): StudentExamCategory = when {
        examAverageOutOf20 >= 14.0 -> StudentExamCategory.CONSOLIDATION
        examAverageOutOf20 >= 10.0 -> StudentExamCategory.REINFORCEMENT
        else -> StudentExamCategory.PRIORITY_SUPPORT
    }

    private fun defaultActionForCategory(cat: StudentExamCategory): String = when (cat) {
        StudentExamCategory.CONSOLIDATION ->
            "Proposer des exercices d'approfondissement, des analyses documentaires avancées et encourager le tutorat par les pairs."
        StudentExamCategory.REINFORCEMENT ->
            "Consolider la méthodologie (analyse, interprétation, rédaction), corriger les erreurs récurrentes et maintenir des QCM réguliers."
        StudentExamCategory.PRIORITY_SUPPORT ->
            "Mettre en place une remédiation prioritaire : reprise des notions de base, fiches synthèses et QCM préparatoires obligatoires avant chaque contrôle."
    }

    private fun buildStudentObservation(
        qcmAvg: Double?,
        examAvg: Double,
        quizTaken: Int,
        totalQuizzes: Int
    ): String {
        if (qcmAvg == null || quizTaken == 0) {
            return if (examAvg >= 14.0) "Bon acquis (sans QCM)" else "Sans QCM préparatoire"
        }
        val delta = examAvg - qcmAvg
        return when {
            qcmAvg >= 14.0 && examAvg < 11.0 -> "Écart QCM/CC (stress ou rédaction)"
            qcmAvg < 10.0 && examAvg >= 13.0 -> "Forte progression au contrôle"
            delta >= 2.5 -> "Progression nette (+${formatDec(delta)})"
            delta <= -2.5 -> "Baisse au contrôle (${formatDec(delta)})"
            examAvg >= 14.0 && qcmAvg >= 14.0 -> "Maîtrise confirmée"
            examAvg < 10.0 && qcmAvg < 10.0 -> "Difficulté persistante"
            totalQuizzes > 0 && quizTaken < totalQuizzes -> "Participation partielle ($quizTaken/$totalQuizzes)"
            else -> "Résultats cohérents"
        }
    }

    private fun buildPrepGroups(
        rows: List<StudentQcmExamRow>,
        total: Int
    ): List<PrepGroupExamStats> {
        val high = rows.filter { (it.qcmAverageOutOf20 ?: -1.0) >= 14.0 }
        val mid = rows.filter {
            val q = it.qcmAverageOutOf20
            q != null && q >= 10.0 && q < 14.0
        }
        val low = rows.filter {
            val q = it.qcmAverageOutOf20
            q != null && q < 10.0
        }
        val none = rows.filter { it.qcmAverageOutOf20 == null }

        fun makeStat(key: String, label: String, list: List<StudentQcmExamRow>, color: Triple<Int, Int, Int>) =
            PrepGroupExamStats(
                key = key,
                label = label,
                studentCount = list.size,
                sharePercent = percentOf(list.size, total),
                averageExamOutOf20 = if (list.isNotEmpty()) list.map { it.examAverageOutOf20 }.average() else null,
                passRatePercent = if (list.isNotEmpty()) percentOf(list.count { it.examAverageOutOf20 >= 10.0 }, list.size) else null,
                colorRgb = color
            )

        return listOf(
            makeStat("high", "Très bien préparés (QCM ≥ 14/20)", high, Triple(21, 128, 61)),
            makeStat("mid", "Préparation moyenne (10–14/20)", mid, Triple(29, 78, 216)),
            makeStat("low", "Préparation fragile (QCM < 10/20)", low, Triple(180, 108, 12)),
            makeStat("none", "Non-participants (0 QCM fait)", none, Triple(185, 28, 28))
        )
    }

    private fun buildDistributionBuckets(scores: List<Double>, total: Int): List<ExamDistributionBucket> {
        val definitions = listOf(
            Triple("< 8 / 20", { s: Double -> s < 8.0 }, Triple(185, 28, 28)),
            Triple("8 à 10 / 20", { s: Double -> s >= 8.0 && s < 10.0 }, Triple(217, 70, 56)),
            Triple("10 à 12 / 20", { s: Double -> s >= 10.0 && s < 12.0 }, Triple(180, 108, 12)),
            Triple("12 à 14 / 20", { s: Double -> s >= 12.0 && s < 14.0 }, Triple(29, 78, 216)),
            Triple("14 à 16 / 20", { s: Double -> s >= 14.0 && s < 16.0 }, Triple(16, 150, 105)),
            Triple("≥ 16 / 20", { s: Double -> s >= 16.0 }, Triple(12, 92, 62))
        )
        return definitions.map { (label, predicate, color) ->
            val count = scores.count(predicate)
            ExamDistributionBucket(
                label = label,
                count = count,
                sharePercent = percentOf(count, total),
                colorRgb = color
            )
        }
    }

    private fun buildRemediationActions(
        categoryGroups: List<CategoryGroupStats>,
        studentRows: List<StudentQcmExamRow>,
        nonParticipants: List<StudentQcmExamRow>,
        quizAlignments: List<QuizExamAlignmentMetric>,
        qcmGain: Double?,
        chaptersInput: String
    ): List<String> {
        val actions = mutableListOf<String>()
        val cat3 = categoryGroups.find { it.category == StudentExamCategory.PRIORITY_SUPPORT }
        val cat2 = categoryGroups.find { it.category == StudentExamCategory.REINFORCEMENT }
        val cat1 = categoryGroups.find { it.category == StudentExamCategory.CONSOLIDATION }

        if (cat3 != null && cat3.count > 0) {
            val names = cat3.students.take(8).joinToString(", ") { it.studentName }
            val suffix = if (cat3.count > 8) " et ${cat3.count - 8} autre(s)" else ""
            actions.add(
                "Soutien prioritaire (Catégorie 3 — ${cat3.count} élève(s), ${formatDec(cat3.sharePercent)} %) : " +
                    "organiser une séance de remédiation ciblée pour $names$suffix."
            )
        }

        val falseMastery = studentRows.filter {
            val q = it.qcmAverageOutOf20
            q != null && q >= 13.5 && it.examAverageOutOf20 < 11.0
        }
        if (falseMastery.isNotEmpty()) {
            val names = falseMastery.take(6).joinToString(", ") { it.studentName }
            actions.add(
                "Accompagnement méthodologique (${falseMastery.size} élève(s) avec bon QCM mais CC plus bas) : " +
                    "travailler la gestion du stress, la rédaction scientifique et l'exploitation des documents avec $names."
            )
        }

        if (nonParticipants.isNotEmpty()) {
            val gainText = if (qcmGain != null && qcmGain > 0.2) {
                " (les élèves ayant préparé via QCM gagnent en moyenne +${formatDec(qcmGain)} pt/20 au contrôle)"
            } else ""
            actions.add(
                "Mobilisation pré-contrôle : ${nonParticipants.size} élève(s) n'ont fait aucun QCM avant le contrôle$gainText. " +
                    "Rendre au moins 1 QCM de révision obligatoire avant la prochaine évaluation."
            )
        }

        val weakQuizzes = quizAlignments.filter { it.attemptStudentCount > 0 && it.avgScoreOutOf20 < 11.0 }.take(3)
        if (weakQuizzes.isNotEmpty()) {
            val list = weakQuizzes.joinToString(" ; ") { "${it.quizTitle} (${formatDec(it.avgScoreOutOf20)}/20)" }
            actions.add("Notions à retravailler en priorité d'après les QCM préparatoires : $list.")
        }

        val topQuestions = quizAlignments
            .flatMap { q -> q.topMissedQuestions.map { q.quizTitle to it } }
            .sortedByDescending { it.second.errorRatePercent }
            .take(3)
        if (topQuestions.isNotEmpty()) {
            val qText = topQuestions.joinToString(" ; ") { (title, mq) ->
                "$title (Q${mq.questionIndex + 1} : ${formatDec(mq.errorRatePercent)} % d'erreurs)"
            }
            actions.add("Correction collective recommandée sur les questions les plus échouées : $qText.")
        }

        if (cat2 != null && cat2.count > 0) {
            actions.add(
                "Renforcement ciblé (Catégorie 2 — ${cat2.count} élève(s), ${formatDec(cat2.sharePercent)} %) : " +
                    "proposer des exercices gradués et des corrigés commentés pour consolider les acquis."
            )
        }

        if (cat1 != null && cat1.count > 0) {
            actions.add(
                "Consolidation & valorisation (Catégorie 1 — ${cat1.count} élève(s), ${formatDec(cat1.sharePercent)} %) : " +
                    "confier des défis d'approfondissement ou du tutorat par les pairs."
            )
        }

        if (chaptersInput.isNotBlank()) {
            actions.add("Suivi des chapitres évalués : planifier un court QCM de vérification sur « ${chaptersInput.trim()} » après la séance de correction.")
        }

        return actions
    }

    private fun buildQcmImpactInsight(
        qcmGain: Double?,
        participantCount: Int,
        nonParticipantCount: Int,
        pearsonR: Double?
    ): String {
        val parts = mutableListOf<String>()
        if (qcmGain != null && participantCount > 0 && nonParticipantCount > 0) {
            val sign = if (qcmGain >= 0) "+" else ""
            val trend = when {
                qcmGain >= 1.5 -> "Impact nettement positif des QCM préparatoires"
                qcmGain >= 0.3 -> "Tendance favorable chez les élèves actifs sur les QCM"
                qcmGain <= -0.5 -> "Résultats des non-participants supérieurs : vérifier le niveau ou la durée des QCM"
                else -> "Écart faible entre participants et non-participants"
            }
            parts.add("$trend ($sign${formatDec(qcmGain)} pt/20 en moyenne au contrôle).")
        } else if (participantCount == 0) {
            parts.add("Aucun QCM n'a encore été réalisé par les élèves appariés.")
        } else {
            parts.add("Tous les élèves appariés ont participé aux QCM préparatoires avant le contrôle.")
        }
        if (pearsonR != null) {
            parts.add("Corrélation QCM/CC : r = ${formatDec(pearsonR)} (${interpretPearsonR(pearsonR, participantCount)}).")
        }
        return parts.joinToString(" ")
    }

    private fun interpretPearsonR(r: Double?, n: Int): String {
        if (r == null || n < 3) return "Échantillon insuffisant (n < 3)"
        return when {
            r >= 0.7 -> "Forte corrélation positive"
            r >= 0.4 -> "Corrélation positive modérée"
            r >= 0.15 -> "Corrélation positive faible"
            r > -0.15 -> "Lien linéaire très faible"
            else -> "Corrélation négative (écart de méthodologie)"
        }
    }

    internal fun computePearsonR(pairs: List<Pair<Double, Double>>): Double? {
        if (pairs.size < 3) return null
        val meanX = pairs.map { it.first }.average()
        val meanY = pairs.map { it.second }.average()
        var num = 0.0
        var denX = 0.0
        var denY = 0.0
        for ((x, y) in pairs) {
            val dx = x - meanX
            val dy = y - meanY
            num += dx * dy
            denX += dx * dx
            denY += dy * dy
        }
        val denom = sqrt(denX * denY)
        if (denom == 0.0) return null
        return (num / denom).coerceIn(-1.0, 1.0)
    }

    internal fun computeMedian(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    internal fun computeStdDev(values: List<Double>, mean: Double): Double {
        if (values.size < 2) return 0.0
        val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
        return sqrt(variance)
    }

    private fun computeTopMissedQuestions(
        quiz: Quiz,
        latestAttempts: List<QuizAttempt>
    ): List<MissedQuestionNote> {
        if (latestAttempts.isEmpty() || quiz.questions.isEmpty()) return emptyList()
        return quiz.questions.mapIndexedNotNull { idx, q ->
            val records = latestAttempts.mapNotNull { att -> att.answers.find { it.questionIndex == idx } }
            if (records.isEmpty()) return@mapIndexedNotNull null
            val wrongCount = records.count { !it.isCorrect }
            val errRate = percentOf(wrongCount, records.size)
            if (errRate < 25.0) return@mapIndexedNotNull null
            MissedQuestionNote(
                questionIndex = idx,
                questionSnippet = q.questionText.replace(Regex("\\s+"), " ").trim().take(80),
                errorRatePercent = errRate,
                totalAnswers = records.size
            )
        }.sortedByDescending { it.errorRatePercent }.take(3)
    }

    private fun scopeQuizzes(quizzes: List<Quiz>, scope: QcmExamScope): List<Quiz> = when (scope) {
        is QcmExamScope.AllClasses -> quizzes
        is QcmExamScope.SingleClass -> quizzes.filter { it.classId == scope.svtClass.id }
    }

    private fun extractChapterTokens(chaptersInput: String): Set<String> {
        val norm = normalizeText(chaptersInput)
        if (norm.isBlank()) return emptySet()
        return norm.split(Regex("[^a-z0-9\u0600-\u06FF]+"))
            .map { it.trim() }
            .filter { it.length >= 3 && it !in CHAPTER_STOP_WORDS }
            .toSet()
    }

    private fun quizMatchesChapterTokens(quiz: Quiz, tokens: Set<String>): Boolean {
        if (tokens.isEmpty()) return true
        val haystack = normalizeText("${quiz.chapterSvt} ${quiz.title} ${quiz.description}")
        if (haystack.isBlank()) return false
        return tokens.any { token -> haystack.contains(token) }
    }

    private data class ColumnAcc(
        val id: String,
        val displayLabel: String,
        val sheetNames: MutableList<String> = mutableListOf(),
        val scores: MutableList<Double> = mutableListOf()
    )

    private data class HeaderInfo(
        val rowIndex: Int,
        val massarCol: Int?,
        val fullNameCol: Int?,
        val firstNameCol: Int?,
        val lastNameCol: Int?
    )

    private fun detectHeaderRow(rows: List<List<String>>): HeaderInfo? {
        val maxScan = minOf(rows.size, 25)
        var best: HeaderInfo? = null
        var bestScore = 0
        for (i in 0 until maxScan) {
            val row = rows[i]
            var massarCol: Int? = null
            var fullNameCol: Int? = null
            var firstNameCol: Int? = null
            var lastNameCol: Int? = null
            var gradeHints = 0

            row.forEachIndexed { colIdx, raw ->
                val norm = normalizeText(raw)
                if (norm.isBlank()) return@forEachIndexed
                if (massarCol == null && MASSAR_HEADER_TOKENS.any { norm.contains(normalizeText(it)) }) {
                    massarCol = colIdx
                } else if (fullNameCol == null && FULL_NAME_HEADER_TOKENS.any { norm.contains(normalizeText(it)) }) {
                    fullNameCol = colIdx
                } else if (lastNameCol == null && LAST_NAME_HEADER_TOKENS.any { norm == normalizeText(it) || norm.startsWith(normalizeText(it)) }) {
                    lastNameCol = colIdx
                } else if (firstNameCol == null && FIRST_NAME_HEADER_TOKENS.any { norm == normalizeText(it) || norm.startsWith(normalizeText(it)) }) {
                    firstNameCol = colIdx
                } else if (GRADE_HEADER_KEYWORDS.any { norm.contains(normalizeText(it)) }) {
                    gradeHints++
                }
            }

            var score = 0
            if (massarCol != null) score += 4
            if (fullNameCol != null) score += 4
            if (firstNameCol != null && lastNameCol != null) score += 4
            if (firstNameCol != null || lastNameCol != null) score += 2
            score += gradeHints * 2

            if (score > bestScore) {
                bestScore = score
                best = HeaderInfo(i, massarCol, fullNameCol, firstNameCol, lastNameCol)
            }
        }
        return if (bestScore >= 4) best else null
    }

    private fun detectGradeColumns(
        headerRow: List<String>,
        headerInfo: HeaderInfo,
        dataRows: List<List<String>>
    ): List<Pair<Int, String>> {
        val reservedCols = listOfNotNull(
            headerInfo.massarCol,
            headerInfo.fullNameCol,
            headerInfo.firstNameCol,
            headerInfo.lastNameCol
        ).toSet()

        val result = mutableListOf<Pair<Int, String>>()
        val maxCol = maxOf(headerRow.size, dataRows.maxOfOrNull { it.size } ?: 0)
        for (colIdx in 0 until maxCol) {
            if (colIdx in reservedCols) continue
            val rawLabel = headerRow.getOrNull(colIdx).orEmpty().trim()
            val normLabel = normalizeText(rawLabel)

            // Skip obvious non-grade metadata columns
            val isExplicitGrade = GRADE_HEADER_KEYWORDS.any { normLabel.contains(normalizeText(it)) }
            val isExcluded = !isExplicitGrade && NON_GRADE_HEADER_TOKENS.any { tok ->
                val nTok = normalizeText(tok)
                normLabel == nTok || (nTok.length >= 4 && normLabel.contains(nTok))
            }
            if (isExcluded) continue

            // Check numeric density in 0..20 range
            var nonEmpty = 0
            var validGrades = 0
            for (row in dataRows) {
                val cell = row.getOrNull(colIdx)?.trim().orEmpty()
                if (cell.isEmpty() || cell.lowercase(Locale.ROOT) in ABSENCE_TOKENS) continue
                nonEmpty++
                if (parseGradeOutOf20(cell) != null) validGrades++
            }
            if (validGrades >= 1 && (isExplicitGrade || (nonEmpty > 0 && validGrades.toDouble() / nonEmpty >= 0.5))) {
                val label = rawLabel.ifBlank { "Contrôle ${result.size + 1}" }
                result.add(colIdx to label)
            }
        }
        return result
    }

    internal fun parseGradeOutOf20(raw: String?): Double? {
        if (raw == null) return null
        val cleaned = raw.trim()
            .replace("\u00A0", "")
            .replace(" ", "")
            .replace("/20", "", ignoreCase = true)
            .replace("٬", ".")
            .replace("٫", ".")
            .replace(",", ".")
            .let { convertArabicIndicDigits(it) }
        if (cleaned.isEmpty() || cleaned.lowercase(Locale.ROOT) in ABSENCE_TOKENS) return null
        val value = cleaned.toDoubleOrNull() ?: return null
        if (value.isNaN() || value.isInfinite()) return null
        return if (value in 0.0..20.0) value else null
    }

    private fun convertArabicIndicDigits(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                in '٠'..'٩' -> sb.append((ch - '٠' + '0'.code).toChar())
                in '۰'..'۹' -> sb.append((ch - '۰' + '0'.code).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun resolveStudentName(row: List<String>, info: HeaderInfo): String {
        if (info.fullNameCol != null) {
            return row.getOrNull(info.fullNameCol).orEmpty().trim()
        }
        val last = info.lastNameCol?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()
        val first = info.firstNameCol?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()
        return listOf(last, first).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun isSummaryFooterRow(normalizedName: String): Boolean {
        return normalizedName.startsWith("moyenne") ||
            normalizedName.startsWith("total") ||
            normalizedName.startsWith("nombre d") ||
            normalizedName.startsWith("effectif") ||
            normalizedName.startsWith("المعدل") ||
            normalizedName.startsWith("المجموع") ||
            normalizedName.startsWith("عدد التلاميذ")
    }

    private data class StudentDirectoryEntry(
        val key: String,
        val classId: String,
        val className: String,
        val officialName: String,
        val massarCode: String,
        val normalizedMassar: String,
        val normalizedName: String,
        val nameTokens: Set<String>,
        val studentIds: Set<String>
    )

    private data class MutableMatchedStudent(
        val entry: StudentDirectoryEntry,
        val examScores: LinkedHashMap<String, Double> = linkedMapOf()
    )

    private fun buildStudentDirectory(
        classes: List<SvtClass>,
        roster: List<RosterStudent>,
        enrollments: List<Enrollment>
    ): List<StudentDirectoryEntry> {
        val classById = classes.associateBy { it.id }
        val byKey = linkedMapOf<String, StudentDirectoryEntry>()

        for (r in roster) {
            val normM = normalizeMassar(r.massarNumber)
            val normN = normalizeText(r.fullName)
            val key = "${r.classId}|${normM.ifBlank { normN }}"
            val ids = linkedSetOf<String>()
            if (r.studentUid.isNotBlank()) ids.add(r.studentUid)
            if (r.id.isNotBlank()) ids.add(r.id)
            byKey[key] = StudentDirectoryEntry(
                key = key,
                classId = r.classId,
                className = classById[r.classId]?.name ?: r.className,
                officialName = r.fullName.ifBlank { r.massarNumber },
                massarCode = r.massarNumber,
                normalizedMassar = normM,
                normalizedName = normN,
                nameTokens = normN.split(' ').filter { it.length >= 2 }.toSet(),
                studentIds = ids
            )
        }

        for (e in enrollments) {
            val normM = normalizeMassar(e.massarNumber)
            val normN = normalizeText(e.studentName)
            val existingKey = byKey.entries.firstOrNull { (_, entry) ->
                entry.classId == e.classId && (
                    (normM.isNotBlank() && entry.normalizedMassar == normM) ||
                        (normN.isNotBlank() && entry.normalizedName == normN)
                    )
            }?.key
            if (existingKey != null) {
                val old = byKey[existingKey]!!
                val mergedIds = old.studentIds + setOfNotNull(e.studentId.takeIf { it.isNotBlank() })
                byKey[existingKey] = old.copy(
                    studentIds = mergedIds,
                    officialName = old.officialName.ifBlank { e.studentName },
                    massarCode = old.massarCode.ifBlank { e.massarNumber }
                )
            } else {
                val key = "${e.classId}|${normM.ifBlank { normN }}"
                byKey[key] = StudentDirectoryEntry(
                    key = key,
                    classId = e.classId,
                    className = classById[e.classId]?.name ?: e.className,
                    officialName = e.studentName.ifBlank { e.massarNumber },
                    massarCode = e.massarNumber,
                    normalizedMassar = normM,
                    normalizedName = normN,
                    nameTokens = normN.split(' ').filter { it.length >= 2 }.toSet(),
                    studentIds = setOfNotNull(e.studentId.takeIf { it.isNotBlank() })
                )
            }
        }
        return byKey.values.toList()
    }

    private fun findBestDirectoryMatch(
        row: ParsedExamStudentRow,
        directory: List<StudentDirectoryEntry>
    ): StudentDirectoryEntry? {
        // Priority 1: Exact normalized Massar code
        if (row.normalizedMassar.isNotBlank()) {
            val massarMatch = directory.firstOrNull {
                it.normalizedMassar.isNotBlank() && it.normalizedMassar == row.normalizedMassar
            }
            if (massarMatch != null) return massarMatch
        }
        // Priority 2: Exact normalized full name
        if (row.normalizedName.isNotBlank()) {
            val exactName = directory.firstOrNull { it.normalizedName == row.normalizedName }
            if (exactName != null) return exactName

            // Priority 3: Same name tokens (handles "NOM Prénom" vs "Prénom NOM")
            val rowTokens = row.normalizedName.split(' ').filter { it.length >= 2 }.toSet()
            if (rowTokens.size >= 2) {
                val tokenMatch = directory.firstOrNull { entry ->
                    entry.nameTokens.isNotEmpty() && entry.nameTokens == rowTokens
                }
                if (tokenMatch != null) return tokenMatch

                // Priority 4: Strong subset overlap (≥ 2 shared tokens covering ≥ 75%)
                val bestOverlap = directory.mapNotNull { entry ->
                    val common = entry.nameTokens.intersect(rowTokens).size
                    val minSize = minOf(entry.nameTokens.size, rowTokens.size)
                    if (common >= 2 && minSize > 0 && common.toDouble() / minSize >= 0.75) {
                        entry to common
                    } else null
                }.maxByOrNull { it.second }?.first
                if (bestOverlap != null) return bestOverlap
            }
        }
        return null
    }

    private fun normalizeHeaderKey(label: String): String =
        normalizeText(label).replace(Regex("[^a-z0-9\u0600-\u06FF]+"), "_").trim('_')

    internal fun normalizeMassar(raw: String): String =
        raw.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]"), "")

    internal fun normalizeText(raw: String): String {
        val noDiacritics = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noDiacritics
            .lowercase(Locale.ROOT)
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("[\u064B-\u065F\u0670]"), "") // Arabic harakat
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun percentOf(part: Int, total: Int): Double =
        if (total <= 0) 0.0 else (part * 100.0 / total)

    private fun formatDec(v: Double): String =
        String.format(Locale.US, "%.1f", abs(v)).let { if (v < 0 && it != "0.0") "-$it" else it }
}
