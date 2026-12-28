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
        labelFr = "Maîtrisé",
        shortLabelFr = "Maîtrisé",
        criteriaFr = "Note ≥ 14/20 et participation aux QCM",
        colorRgb = Triple(21, 128, 61)
    ),
    REINFORCEMENT(
        order = 2,
        labelFr = "En cours de maîtrise",
        shortLabelFr = "En cours",
        criteriaFr = "Note entre 10 et 14/20 et participation aux QCM",
        colorRgb = Triple(180, 108, 12)
    ),
    PRIORITY_SUPPORT(
        order = 3,
        labelFr = "Non maîtrisé",
        shortLabelFr = "Non maîtrisé",
        criteriaFr = "Note < 10/20 ou aucun QCM réalisé",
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
    val remediationActions: List<String>,
    val totalAppStudentsInScope: Int = 0,
    val excelSampleStudents: List<String> = emptyList(),
    val appSampleStudents: List<String> = emptyList(),
    val matchesInOtherClassesCount: Int = 0
)

object QcmVsExamAnalysisLogic {

    private val MASSAR_HEADER_COMPACT = listOf(
        "codemassar", "massar", "masar", "cne", "codeeleve", "codedeleve",
        "codeetudiant", "matricule", "identifiant", "codenational",
        "رمزمسار", "رقممصار", "رقممسار", "مسار", "مصار", "رقمتلميذ",
        "رقمالتمليذ", "رقمالتلميذ", "رمزالتلميذ", "الرمز", "رمز",
        "المعرف", "رقمتسجيل", "رقمالوطني", "الرقمالوطني"
    )
    private val FULL_NAME_HEADER_COMPACT = listOf(
        "nometprenom", "nomsetprenoms", "prenometnom", "prenomsetnoms",
        "nomprenom", "prenomnom", "nomcomplet", "fullname", "nomdeleve",
        "nomdetudiant", "nomapprenant", "eleve", "etudiant", "student", "name",
        "الاسمالكامل", "اسمالكامل", "الاسموالنسب", "النسبوالاسم",
        "الاسمواللقب", "اللقبوالاسم", "اسمالتلميذ", "اسمالطالب",
        "اسمالمتعلم", "التلميذ", "التلميذة", "التلميذه", "المتعلم", "المتعلمة"
    )
    private val LAST_NAME_HEADER_COMPACT = listOf(
        "nom", "lastname", "الاسمالعايلي", "النسب", "اللقب", "نسب"
    )
    private val FIRST_NAME_HEADER_COMPACT = listOf(
        "prenom", "firstname", "الاسمالشخصي", "الاسم", "اسم"
    )
    private val NON_GRADE_HEADER_COMPACT = listOf(
        "massar", "masar", "cne", "code", "nom", "prenom", "eleve", "etudiant",
        "date", "naissance", "genre", "sexe", "telephone", "tel", "email",
        "classe", "groupe", "observation", "remarque", "appreciation", "motif",
        "rang", "classement", "num", "numero", "ordre", "nordre", "ndordre", "id",
        "absence", "absent", "justif", "decision", "statut",
        "مسار", "مصار", "الاسم", "النسب", "تاريخ", "الازدياد", "النوع", "الجنس",
        "الهاتف", "القسم", "ملاحظ", "الترتيب", "الرقم", "رقمالتلميذ", "رمزالتلميذ",
        "غياب", "تغيب", "رت", "الرمز", "المعرف", "التوقيع"
    )
    private val GRADE_HEADER_KEYWORDS = listOf(
        "cc", "controle", "contrôle", "devoir", "note", "exam", "moyenne", "moy",
        "ds", "eval", "éval", "interro", "composition", "s1", "s2", "semestre",
        "activite", "activité", "integre", "intégré", "tp", "ecrit", "écrit",
        "الفرض", "فرض", "نقطة", "النقطة", "النقطه", "المراقبة", "المراقبه",
        "المعدل", "معدل", "اختبار", "امتحان", "الانشطة", "الأنشطة", "المندمجة",
        "الاشغال", "الأشغال", "التطبيقية"
    )
    private val SUB_HEADER_HINT_COMPACT = listOf(
        "النقطه", "نقطه", "النقطة", "نقطة", "ملاحظ", "غياب", "تغيب", "الغياب",
        "note", "score", "obs", "remarque", "abs", "absence", "sur20", "20"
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
            val primaryHeaderRow = rows[headerInfo.rowIndex]
            val nextRow = rows.getOrNull(headerInfo.rowIndex + 1)
            val hasSubHeaderRow = nextRow != null && isSubHeaderRow(nextRow)
            val headerRow = if (hasSubHeaderRow && nextRow != null) {
                mergeHeaderRows(primaryHeaderRow, nextRow)
            } else {
                primaryHeaderRow
            }
            val dataRows = rows.drop(headerInfo.rowIndex + if (hasSubHeaderRow) 2 else 1)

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

            val gradeColIndices = colIdxToId.keys
            for (row in dataRows) {
                // Massar code: read detected column first, then scan row for Massar pattern fallback
                val headerMassarRaw = headerInfo.massarCol?.let { row.getOrNull(it).orEmpty().trim() }.orEmpty()
                val massarRaw = if (headerMassarRaw.isNotBlank() && looksLikeMassarCode(headerMassarRaw)) {
                    headerMassarRaw
                } else {
                    row.firstOrNull { looksLikeMassarCode(it) }?.trim() ?: headerMassarRaw
                }

                val explicitNameRaw = resolveStudentName(row, headerInfo)
                val fullNameRaw = if (explicitNameRaw.isNotBlank()) {
                    explicitNameRaw
                } else {
                    inferStudentNameFromRow(row, gradeColIndices, massarRaw)
                }
                if (massarRaw.isBlank() && fullNameRaw.isBlank()) continue

                // Skip summary/footer/repeated header rows such as "Moyenne de la classe"
                val loweredName = normalizeText(fullNameRaw)
                if (isSummaryFooterRow(loweredName) || isRepeatedHeaderCell(loweredName)) continue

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
                        massarCode = cleanInvisibleChars(massarRaw).trim(),
                        fullName = cleanInvisibleChars(fullNameRaw).ifBlank { cleanInvisibleChars(massarRaw) }.trim(),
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

        // Build StudentQcmExamRow list while mapping studentIds safely (never by name)
        val studentByStudentId = mutableMapOf<String, StudentQcmExamRow>()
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
            val hasQcmParticipation = qcmAvg != null && studentQuizScores.isNotEmpty()
            val examAvg = matchedAcc.examScores.values.average()
            val delta = qcmAvg?.let { examAvg - it }
            val category = classifyStudentCategory(examAvg, hasQcmParticipation)
            val obs = buildStudentObservation(qcmAvg, examAvg, studentQuizScores.size, classQuizzes.size)

            val row = StudentQcmExamRow(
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
            dir.studentIds.forEach { sid -> studentByStudentId[sid] = row }
            row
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

        // Quiz alignment & top missed questions (studentByStudentId populated above by unique directory IDs)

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

        val matchesInOtherClassesCount = if (totalMatched == 0 && scope is QcmExamScope.SingleClass && classes.size > 1) {
            val otherDirectory = buildStudentDirectory(classes, roster, enrollments.filter { it.status == "approved" })
            workbook.studentRows.count { excelRow ->
                excelRow.scoresByColumnId.keys.any { it in activeColIds } &&
                    findBestDirectoryMatch(excelRow, otherDirectory) != null
            }
        } else 0

        val excelSampleStudents = workbook.studentRows.take(3).map { r ->
            listOf(r.massarCode, r.fullName).filter { it.isNotBlank() }.distinct().joinToString(" • ")
        }
        val appSampleStudents = directory.take(3).map { d ->
            listOf(d.massarCode, d.officialName).filter { it.isNotBlank() }.distinct().joinToString(" • ")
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
            remediationActions = remediationActions,
            totalAppStudentsInScope = directory.size,
            excelSampleStudents = excelSampleStudents,
            appSampleStudents = appSampleStudents,
            matchesInOtherClassesCount = matchesInOtherClassesCount
        )
    }

    internal fun classifyStudentCategory(
        examAverageOutOf20: Double,
        hasQcmParticipation: Boolean
    ): StudentExamCategory = when {
        !hasQcmParticipation -> StudentExamCategory.PRIORITY_SUPPORT
        examAverageOutOf20 >= 14.0 -> StudentExamCategory.CONSOLIDATION
        examAverageOutOf20 >= 10.0 -> StudentExamCategory.REINFORCEMENT
        else -> StudentExamCategory.PRIORITY_SUPPORT
    }

    private fun defaultActionForCategory(cat: StudentExamCategory): String = when (cat) {
        StudentExamCategory.CONSOLIDATION ->
            "Proposer des exercices d'approfondissement, des analyses documentaires et encourager l'entraide entre élèves."
        StudentExamCategory.REINFORCEMENT ->
            "Renforcer la méthode de travail (analyse, interprétation, rédaction) et poursuivre les révisions régulières par QCM."
        StudentExamCategory.PRIORITY_SUPPORT ->
            "Organiser un soutien prioritaire : reprise des notions essentielles, fiches de synthèse et participation aux QCM avant le prochain contrôle."
    }

    private fun buildStudentObservation(
        qcmAvg: Double?,
        examAvg: Double,
        quizTaken: Int,
        totalQuizzes: Int
    ): String {
        if (qcmAvg == null || quizTaken == 0) {
            return "Aucun QCM réalisé"
        }
        val delta = examAvg - qcmAvg
        return when {
            qcmAvg >= 14.0 && examAvg < 11.0 -> "Écart important au contrôle"
            qcmAvg < 10.0 && examAvg >= 13.0 -> "Forte progression au contrôle"
            delta >= 2.5 -> "Belle progression (+${formatDec(delta)})"
            delta <= -2.5 -> "Baisse au contrôle (${formatDec(delta)})"
            examAvg >= 14.0 && qcmAvg >= 14.0 -> "Acquis solides"
            examAvg < 10.0 && qcmAvg < 10.0 -> "Difficultés persistantes"
            totalQuizzes > 0 && quizTaken < totalQuizzes -> "Participation partielle ($quizTaken/$totalQuizzes)"
            else -> "Résultats réguliers"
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
            makeStat("high", "QCM ≥ 14/20", high, Triple(21, 128, 61)),
            makeStat("mid", "QCM 10 à 14/20", mid, Triple(29, 78, 216)),
            makeStat("low", "QCM < 10/20", low, Triple(180, 108, 12)),
            makeStat("none", "Aucun QCM réalisé", none, Triple(185, 28, 28))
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
            val nonPartInCat3 = cat3.students.count { it.qcmAverageOutOf20 == null }
            val extra = if (nonPartInCat3 > 0) " dont $nonPartInCat3 sans QCM" else ""
            actions.add(
                "Soutien prioritaire (${cat3.count} élève(s), ${formatDec(cat3.sharePercent)} %$extra) : " +
                    "reprendre les bases essentielles et accompagner les élèves vers les QCM préparatoires."
            )
        }

        val falseMastery = studentRows.filter {
            val q = it.qcmAverageOutOf20
            q != null && q >= 13.5 && it.examAverageOutOf20 < 11.0
        }
        if (falseMastery.isNotEmpty()) {
            val names = falseMastery.take(6).joinToString(", ") { it.studentName }
            actions.add(
                "Accompagnement méthodologique (${falseMastery.size} élève(s) avec de bons QCM mais une note plus faible au contrôle) : " +
                    "travailler la rédaction scientifique et l'exploitation des documents avec $names."
            )
        }

        if (nonParticipants.isNotEmpty()) {
            val gainText = if (qcmGain != null && qcmGain > 0.2) {
                " (les élèves ayant préparé par QCM obtiennent en moyenne +${formatDec(qcmGain)} pt/20 au contrôle)"
            } else ""
            actions.add(
                "Mobilisation avant le contrôle : ${nonParticipants.size} élève(s) n'ont réalisé aucun QCM$gainText. " +
                    "Demander au moins un QCM de révision avant la prochaine évaluation."
            )
        }

        val weakQuizzes = quizAlignments.filter { it.attemptStudentCount > 0 && it.avgScoreOutOf20 < 11.0 }.take(3)
        if (weakQuizzes.isNotEmpty()) {
            val list = weakQuizzes.joinToString(" ; ") { "${it.quizTitle} (${formatDec(it.avgScoreOutOf20)}/20)" }
            actions.add("Notions à reprendre en priorité : $list.")
        }

        val topQuestions = quizAlignments
            .flatMap { q -> q.topMissedQuestions.map { q.quizTitle to it } }
            .sortedByDescending { it.second.errorRatePercent }
            .take(3)
        if (topQuestions.isNotEmpty()) {
            val qText = topQuestions.joinToString(" ; ") { (title, mq) ->
                "$title (question ${mq.questionIndex + 1} : ${formatDec(mq.errorRatePercent)} % d'erreurs)"
            }
            actions.add("Correction collective conseillée sur : $qText.")
        }

        if (cat2 != null && cat2.count > 0) {
            actions.add(
                "En cours de maîtrise (${cat2.count} élève(s), ${formatDec(cat2.sharePercent)} %) : " +
                    "proposer des exercices progressifs et des corrigés guidés pour stabiliser les acquis."
            )
        }

        if (cat1 != null && cat1.count > 0) {
            actions.add(
                "Maîtrisé (${cat1.count} élève(s), ${formatDec(cat1.sharePercent)} %) : " +
                    "proposer des activités d'approfondissement ou du tutorat entre camarades."
            )
        }

        if (chaptersInput.isNotBlank()) {
            actions.add("Suivi des chapitres évalués : prévoir un court QCM de vérification sur « ${chaptersInput.trim()} » après la correction.")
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
                qcmGain >= 1.5 -> "La préparation par QCM avant le contrôle montre un effet nettement positif"
                qcmGain >= 0.3 -> "Les élèves ayant révisé avec les QCM obtiennent de meilleurs résultats"
                qcmGain <= -0.5 -> "Les notes restent proches ou supérieures chez les élèves sans QCM : vérifier la difficulté des exercices préparatoires"
                else -> "L'écart moyen entre participants et non-participants reste modéré"
            }
            parts.add("$trend ($sign${formatDec(qcmGain)} pt/20 au contrôle).")
        } else if (participantCount == 0) {
            parts.add("Aucun élève de ce groupe n'a encore réalisé de QCM préparatoire.")
        } else {
            parts.add("Tous les élèves évalués ont participé aux QCM préparatoires avant le contrôle.")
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
            val wrongCount = records.count { !DiagramExerciseLogic.isAnswerRecordCorrect(q, it) }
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
        // Real Massar spreadsheets often place 10..30+ metadata rows above the table header
        val maxScan = minOf(rows.size, 60)
        var best: HeaderInfo? = null
        var bestScore = 0
        for (i in 0 until maxScan) {
            val row = rows[i]
            val nonBlankCount = row.count { it.isNotBlank() }
            if (nonBlankCount < 2) continue
            if (looksLikeAdministrativeMetadataRow(row)) continue

            var massarCol: Int? = null
            var fullNameCol: Int? = null
            var firstNameCol: Int? = null
            var lastNameCol: Int? = null
            var gradeHints = 0

            row.forEachIndexed { colIdx, raw ->
                val compact = compactHeader(raw)
                if (compact.isBlank()) return@forEachIndexed
                if (isOrderOrRowNumberHeader(compact)) return@forEachIndexed

                val isMassar = MASSAR_HEADER_COMPACT.any { compact == it || (it.length >= 4 && compact.contains(it)) }
                val isDateOrMeta = compact.contains("date") || compact.contains("naissance") ||
                    compact.contains("تاريخ") || compact.contains("الازدياد") ||
                    compact.contains("sexe") || compact.contains("genre") || compact.contains("الجنس")
                val isFullName = !isMassar && !isDateOrMeta && FULL_NAME_HEADER_COMPACT.any {
                    compact == it || (it.length >= 5 && compact.contains(it))
                }
                val isLastName = !isMassar && !isDateOrMeta && !isFullName && LAST_NAME_HEADER_COMPACT.any {
                    compact == it || compact.contains("الاسمالعايلي")
                }
                val isFirstName = !isMassar && !isDateOrMeta && !isFullName && !isLastName && FIRST_NAME_HEADER_COMPACT.any {
                    compact == it || compact.contains("الاسمالشخصي")
                }
                val isGrade = !isMassar && !isDateOrMeta && GRADE_HEADER_KEYWORDS.any {
                    compact.contains(compactHeader(it))
                }

                when {
                    massarCol == null && isMassar -> massarCol = colIdx
                    fullNameCol == null && isFullName -> fullNameCol = colIdx
                    lastNameCol == null && isLastName -> lastNameCol = colIdx
                    firstNameCol == null && isFirstName -> firstNameCol = colIdx
                    isGrade -> gradeHints++
                }
            }

            var score = 0
            if (massarCol != null) score += 5
            if (fullNameCol != null) score += 5
            if (firstNameCol != null && lastNameCol != null) score += 5
            else if (firstNameCol != null || lastNameCol != null) score += 3
            score += gradeHints * 2
            if (nonBlankCount >= 4) score += 2

            // Prefer rows immediately followed by real student rows with Massar codes
            val nextRows = rows.drop(i + 1).take(4)
            if (nextRows.any { r -> r.any { looksLikeMassarCode(it) } }) {
                score += 4
            }

            if (score > bestScore && (massarCol != null || fullNameCol != null || lastNameCol != null || firstNameCol != null)) {
                bestScore = score
                best = HeaderInfo(i, massarCol, fullNameCol, firstNameCol, lastNameCol)
            }
        }
        return if (bestScore >= 5) best else null
    }

    private fun isOrderOrRowNumberHeader(compact: String): Boolean = compact in setOf(
        "n", "no", "num", "numero", "ordre", "nordre", "ndordre", "numordre", "noordre",
        "الرقم", "رقم", "رت", "ر.ت", "الترتيب"
    )

    private fun looksLikeAdministrativeMetadataRow(row: List<String>): Boolean {
        val nonBlank = row.map { cleanInvisibleChars(it).trim() }.filter { it.isNotBlank() }
        if (nonBlank.isEmpty()) return true
        val joined = compactHeader(nonBlank.joinToString(" "))
        val hasBannerWord = joined.contains("المملكةالمغربية") ||
            joined.contains("وزارةالتربية") ||
            joined.contains("الاكاديميةالجهوية") ||
            joined.contains("المديريةالاقليمية") ||
            joined.contains("royaumedumaroc") ||
            joined.contains("ministere") ||
            joined.contains("directionprovinciale")
        if (hasBannerWord) return true
        // Single wide key:value metadata row (e.g. "الأستاذ : أيمن بيروك" or "رمز المؤسسة : 12345")
        if (nonBlank.size <= 3 && nonBlank.any { it.contains(':') && it.length > 10 }) return true
        return false
    }

    private fun isSubHeaderRow(row: List<String>): Boolean {
        if (row.any { looksLikeMassarCode(it) }) return false
        if (row.count { parseGradeOutOf20(it) != null } >= 2) return false
        val hintCount = row.count { cell ->
            val c = compactHeader(cell)
            c.isNotBlank() && SUB_HEADER_HINT_COMPACT.any { c.contains(compactHeader(it)) }
        }
        return hintCount >= 1
    }

    private fun mergeHeaderRows(primary: List<String>, sub: List<String>): List<String> {
        val maxLen = maxOf(primary.size, sub.size)
        var lastNonBlankPrimary = ""
        return List(maxLen) { idx ->
            val p = cleanInvisibleChars(primary.getOrNull(idx).orEmpty()).trim()
            if (p.isNotBlank()) lastNonBlankPrimary = p
            val s = cleanInvisibleChars(sub.getOrNull(idx).orEmpty()).trim()
            when {
                p.isNotBlank() && s.isNotBlank() && compactHeader(p) != compactHeader(s) -> "$p — $s"
                p.isNotBlank() -> p
                s.isNotBlank() && lastNonBlankPrimary.isNotBlank() &&
                    SUB_HEADER_HINT_COMPACT.any { compactHeader(s).contains(compactHeader(it)) } -> "$lastNonBlankPrimary — $s"
                else -> s
            }
        }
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
            val rawLabel = cleanInvisibleChars(headerRow.getOrNull(colIdx).orEmpty()).trim()
            val compactLabel = compactHeader(rawLabel)

            // Skip obvious non-grade metadata columns (like observation, absence, row number, date of birth)
            val isExplicitGrade = GRADE_HEADER_KEYWORDS.any { compactLabel.contains(compactHeader(it)) }
            val isObservationOrAbsence = compactLabel.contains("ملاحظ") || compactLabel.contains("غياب") ||
                compactLabel.contains("تغيب") || compactLabel.contains("observation") ||
                compactLabel.contains("remarque") || compactLabel.contains("absence")
            if (isObservationOrAbsence) continue

            val isExcluded = !isExplicitGrade && (
                isOrderOrRowNumberHeader(compactLabel) ||
                    NON_GRADE_HEADER_COMPACT.any { tok ->
                        compactLabel == tok || (tok.length >= 4 && compactLabel.contains(tok))
                    }
                )
            if (isExcluded) continue

            // Check numeric density in 0..20 range
            var nonEmpty = 0
            var validGrades = 0
            for (row in dataRows) {
                val cell = cleanInvisibleChars(row.getOrNull(colIdx).orEmpty()).trim()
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
            return cleanInvisibleChars(row.getOrNull(info.fullNameCol).orEmpty()).trim()
        }
        val last = info.lastNameCol?.let { cleanInvisibleChars(row.getOrNull(it).orEmpty()).trim() }.orEmpty()
        val first = info.firstNameCol?.let { cleanInvisibleChars(row.getOrNull(it).orEmpty()).trim() }.orEmpty()
        return listOf(last, first).filter { it.isNotBlank() }.joinToString(" ")
    }

    private fun inferStudentNameFromRow(
        row: List<String>,
        gradeColIndices: Set<Int>,
        massarRaw: String
    ): String {
        val normMassar = normalizeMassar(massarRaw)
        return row.mapIndexedNotNull { idx, raw ->
            if (idx in gradeColIndices) return@mapIndexedNotNull null
            val clean = cleanInvisibleChars(raw).trim()
            if (clean.length < 3 || !clean.any { it.isLetter() }) return@mapIndexedNotNull null
            if (normMassar.isNotBlank() && normalizeMassar(clean) == normMassar) return@mapIndexedNotNull null
            if (looksLikeMassarCode(clean)) return@mapIndexedNotNull null
            if (clean.matches(Regex("^\\d{1,4}[/-]\\d{1,2}[/-]\\d{1,4}$"))) return@mapIndexedNotNull null
            if (clean.lowercase(Locale.ROOT) in ABSENCE_TOKENS) return@mapIndexedNotNull null
            clean
        }.maxByOrNull { it.length }.orEmpty()
    }

    private fun looksLikeMassarCode(raw: String): Boolean {
        val clean = convertArabicIndicDigits(cleanInvisibleChars(raw))
            .trim()
            .replace(Regex("\\s+"), "")
        return clean.matches(Regex("^[A-Za-z]\\d{7,12}$")) ||
            (clean.matches(Regex("^[A-Za-z0-9]{8,14}$")) && clean.any { it.isLetter() } && clean.count { it.isDigit() } >= 6)
    }

    private fun isRepeatedHeaderCell(normalizedName: String): Boolean {
        val c = compactHeader(normalizedName)
        return c in setOf(
            "nomcomplet", "nometprenom", "nomprenom", "prenometnom", "eleve", "etudiant",
            "الاسمالكامل", "الاسموالنسب", "النسبوالاسم", "التلميذ", "المتعلم"
        )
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
            val uniqueSuffix = when {
                normM.isNotBlank() -> "M|$normM"
                r.id.isNotBlank() -> "R|${r.id}"
                r.studentUid.isNotBlank() -> "U|${r.studentUid}"
                else -> "N|$normN"
            }
            val key = "${r.classId}|$uniqueSuffix"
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
            // Priority 1: Exact Massar match inside the same class
            var existingKey = if (normM.isNotBlank()) {
                byKey.entries.firstOrNull { (_, entry) ->
                    entry.classId == e.classId && entry.normalizedMassar.isNotBlank() && entry.normalizedMassar == normM
                }?.key
            } else null

            // Priority 2: Exact student UID match inside the same class ONLY when Massar codes do not conflict
            if (existingKey == null && e.studentId.isNotBlank()) {
                existingKey = byKey.entries.firstOrNull { (_, entry) ->
                    entry.classId == e.classId &&
                        e.studentId in entry.studentIds &&
                        !(normM.isNotBlank() && entry.normalizedMassar.isNotBlank() && entry.normalizedMassar != normM)
                }?.key
            }

            // Priority 3: Name match ONLY when at least one Massar is blank AND the match is unique
            if (existingKey == null && normN.isNotBlank()) {
                val candidates = byKey.entries.filter { (_, entry) ->
                    entry.classId == e.classId &&
                        entry.normalizedName == normN &&
                        (normM.isBlank() || entry.normalizedMassar.isBlank())
                }
                if (candidates.size == 1) {
                    existingKey = candidates.first().key
                }
            }

            if (existingKey != null) {
                val old = byKey[existingKey]!!
                val mergedIds = old.studentIds + setOfNotNull(e.studentId.takeIf { it.isNotBlank() })
                val mergedMassar = old.massarCode.ifBlank { e.massarNumber }
                byKey[existingKey] = old.copy(
                    studentIds = mergedIds,
                    officialName = old.officialName.ifBlank { e.studentName },
                    massarCode = mergedMassar,
                    normalizedMassar = old.normalizedMassar.ifBlank { normalizeMassar(mergedMassar) }
                )
            } else {
                val uniqueSuffix = when {
                    normM.isNotBlank() -> "M|$normM"
                    e.id.isNotBlank() -> "E|${e.id}"
                    e.studentId.isNotBlank() -> "U|${e.studentId}"
                    else -> "N|$normN"
                }
                val key = "${e.classId}|$uniqueSuffix"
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

            // Priority 1b: Unique numeric-only Massar suffix match (handles missing/changed leading letter, min 8 digits)
            val rowDigits = row.normalizedMassar.filter { it.isDigit() }
            if (rowDigits.length >= 8) {
                val digitMatches = directory.filter {
                    val entryDigits = it.normalizedMassar.filter { ch -> ch.isDigit() }
                    entryDigits.length >= 8 && entryDigits == rowDigits
                }
                if (digitMatches.size == 1) return digitMatches.first()
            }
        }

        // Prevent cross-student name confusion: when the row has a Massar code that didn't match,
        // only allow name fallback against directory entries that have NO Massar code.
        val namePool = if (row.normalizedMassar.isNotBlank()) {
            directory.filter { it.normalizedMassar.isBlank() }
        } else {
            directory
        }

        if (row.normalizedName.isNotBlank() && namePool.isNotEmpty()) {
            // Priority 2: Unique exact normalized full name
            val exactMatches = namePool.filter { it.normalizedName == row.normalizedName }
            if (exactMatches.size == 1) return exactMatches.first()
            if (exactMatches.size > 1) return null

            // Priority 2b: Unique space-free compact name
            val rowCompact = row.normalizedName.replace(" ", "")
            if (rowCompact.length >= 5) {
                val compactMatches = namePool.filter {
                    it.normalizedName.replace(" ", "") == rowCompact
                }
                if (compactMatches.size == 1) return compactMatches.first()
                if (compactMatches.size > 1) return null
            }

            // Priority 3: Unique same name tokens (handles "NOM Prénom" vs "Prénom NOM")
            val rowTokens = row.normalizedName.split(' ').filter { it.length >= 2 }.toSet()
            if (rowTokens.size >= 2) {
                val tokenMatches = namePool.filter { entry ->
                    entry.nameTokens.isNotEmpty() && entry.nameTokens == rowTokens
                }
                if (tokenMatches.size == 1) return tokenMatches.first()
                if (tokenMatches.size > 1) return null

                // Priority 4: Strong subset overlap (≥ 2 shared tokens covering ≥ 75%, must be unique best)
                val ranked = namePool.mapNotNull { entry ->
                    val common = entry.nameTokens.intersect(rowTokens).size
                    val minSize = minOf(entry.nameTokens.size, rowTokens.size)
                    if (common >= 2 && minSize > 0 && common.toDouble() / minSize >= 0.75) {
                        entry to common
                    } else null
                }.sortedByDescending { it.second }
                if (ranked.isNotEmpty() && (ranked.size == 1 || ranked[0].second > ranked[1].second)) {
                    return ranked.first().first
                }
            }
        }
        return null
    }

    private fun cleanInvisibleChars(raw: String): String =
        raw.replace(Regex("[\u200B-\u200F\u202A-\u202E\u2060-\u2069\uFEFF\u0640]"), "")
            .replace('\u00A0', ' ')

    private fun compactHeader(raw: String): String =
        normalizeText(raw).replace(Regex("[\\s_°'’\".,:/&()+\\-]+"), "")

    private fun normalizeHeaderKey(label: String): String =
        normalizeText(label).replace(Regex("[^a-z0-9\u0600-\u06FF]+"), "_").trim('_')

    internal fun normalizeMassar(raw: String): String =
        convertArabicIndicDigits(cleanInvisibleChars(raw))
            .trim()
            .uppercase(Locale.ROOT)
            .replace(Regex("[^A-Z0-9]"), "")

    internal fun normalizeText(raw: String): String {
        val cleaned = cleanInvisibleChars(raw)
        val noDiacritics = Normalizer.normalize(cleaned, Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
        return noDiacritics
            .lowercase(Locale.ROOT)
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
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
