package com.example.core

import com.example.data.model.Announcement
import com.example.data.model.CourseResource
import com.example.data.model.Enrollment
import com.example.data.model.PrivateMessage
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import com.example.data.model.VideoTracking
import kotlin.math.roundToInt

enum class QuestionAnswerFilter {
    ALL,
    CORRECT,
    INCORRECT
}

data class StudentClassQuestionStats(
    val studentId: String,
    val studentName: String,
    val massarNumber: String,
    val succeededQuestions: Int,
    val failedQuestions: Int,
    val totalQuestionsAnswered: Int,
    val successRatePct: Int
)

data class ClassGlobalQuestionStats(
    val classId: String,
    val className: String,
    val totalStudents: Int,
    val activeStudentsCount: Int,
    val totalSucceededQuestions: Int,
    val totalFailedQuestions: Int,
    val totalQuestionsAnswered: Int,
    val successRatePct: Int,
    val studentStats: List<StudentClassQuestionStats>
)

data class TeacherClassSummary(
    val svtClass: SvtClass,
    val approvedStudentsCount: Int,
    val pendingEnrollmentsCount: Int,
    val quizzesCount: Int,
    val attemptsCount: Int,
    val classAveragePct: Int,
    val resourcesCount: Int,
    val totalSucceededQuestions: Int = 0,
    val totalFailedQuestions: Int = 0,
    val questionSuccessRatePct: Int = 0,
    val studentQuestionStats: List<StudentClassQuestionStats> = emptyList()
)

data class TeacherDashboardOverview(
    val totalClasses: Int,
    val totalApprovedStudents: Int,
    val totalPendingEnrollments: Int,
    val totalQuizzes: Int,
    val totalAttempts: Int,
    val globalAverageQcmPct: Int,
    val totalResources: Int,
    val totalAnnouncements: Int,
    val unreadStudentMessages: Int,
    val videoCompletionRatePct: Int,
    val classSummaries: List<TeacherClassSummary>
)

data class StudentSingleQuizResult(
    val quiz: Quiz,
    val attempt: QuizAttempt?,
    val percentage: Int?,
    val succeededQuestionsCount: Int = 0,
    val failedQuestionsCount: Int = 0
)

data class StudentQcmResultSummary(
    val studentId: String,
    val studentName: String,
    val massarNumber: String,
    val classId: String,
    val className: String,
    val quizzesTakenCount: Int,
    val totalClassQuizzesCount: Int,
    val totalScore: Double,
    val totalMaxScore: Double,
    val overallPercentage: Int,
    val totalTimeSeconds: Long,
    val perQuizResults: List<StudentSingleQuizResult>,
    val succeededQuestionsCount: Int = 0,
    val failedQuestionsCount: Int = 0,
    val totalQuestionsAnsweredCount: Int = 0
)

data class QuizQuestionPerformanceMetric(
    val quizTitle: String,
    val chapterSvt: String,
    val questionText: String,
    val succeededCount: Int,
    val failedCount: Int,
    val successRatePct: Int
)

data class QuizClassPerformanceMetric(
    val quizTitle: String,
    val chapterSvt: String,
    val attemptsCount: Int,
    val averagePct: Int,
    val succeededQuestions: Int,
    val failedQuestions: Int
)

data class StudentAiAnalysisMetric(
    val studentName: String,
    val massarNumber: String = "",
    val overallPercentage: Int,
    val quizzesTakenCount: Int,
    val totalClassQuizzesCount: Int,
    val succeededQuestions: Int,
    val failedQuestions: Int,
    val totalQuestionsAnswered: Int
)

data class ClassAiAnalysisInput(
    val classId: String,
    val className: String,
    val level: String,
    val academicYear: String,
    val totalStudentsCount: Int,
    val activeQcmStudentsCount: Int,
    val classAveragePct: Int,
    val totalSucceededQuestions: Int,
    val totalFailedQuestions: Int,
    val questionSuccessRatePct: Int,
    val strongStudentsCount: Int,
    val averageStudentsCount: Int,
    val strugglingStudentsCount: Int,
    val inactiveStudentsCount: Int,
    val quizMetrics: List<QuizClassPerformanceMetric>,
    val strongestQuestions: List<QuizQuestionPerformanceMetric>,
    val weakestQuestions: List<QuizQuestionPerformanceMetric>,
    val totalResourcesCount: Int,
    val videoCompletionRatePct: Int,
    val studentMetrics: List<StudentAiAnalysisMetric> = emptyList()
)

data class TeacherQuizDashboardSummary(
    val quiz: Quiz,
    val className: String,
    val attemptsCount: Int,
    val averagePct: Int,
    val totalSucceededAnswers: Int,
    val totalFailedAnswers: Int,
    val errorRatePct: Int
)

data class QuizWrongOptionFrequency(
    val optionText: String,
    val count: Int
)

data class QuizFrequentErrorQuestionMetric(
    val questionNumber: Int,
    val questionText: String,
    val correctOptionText: String,
    val explanation: String,
    val totalResponses: Int,
    val correctCount: Int,
    val incorrectCount: Int,
    val errorRatePct: Int,
    val commonWrongOptions: List<QuizWrongOptionFrequency>,
    val avgTimeSpentSeconds: Int
)

data class QuizStudentStatEntry(
    val studentName: String,
    val percentage: Int,
    val succeededAnswers: Int,
    val failedAnswers: Int,
    val durationSeconds: Long
)

data class QuizErrorSummaryInput(
    val quizId: String,
    val quizTitle: String,
    val chapterSvt: String,
    val classId: String,
    val className: String,
    val level: String,
    val totalQuestions: Int,
    val attemptsCount: Int,
    val averagePct: Int,
    val totalSucceededAnswers: Int,
    val totalFailedAnswers: Int,
    val averageDurationSeconds: Int,
    val questionErrorMetrics: List<QuizFrequentErrorQuestionMetric>,
    val studentResults: List<QuizStudentStatEntry> = emptyList()
)

object TeacherAnalyticsLogic {

    /**
     * Resolves the student's official name from the teacher's QR/barcode PDF roster
     * ([RosterStudent.fullName]) whenever a match exists by UID or Massar number,
     * ensuring teachers always see the official PDF name even if the student changed their name.
     */
    fun resolveOfficialStudentName(
        studentId: String,
        massarNumber: String = "",
        classId: String? = null,
        fallbackName: String = "",
        roster: List<RosterStudent>,
        enrollments: List<Enrollment> = emptyList()
    ): String {
        val cleanStudentId = studentId.trim()
        val cleanClassId = classId?.trim().orEmpty()
        val scopedRoster = if (cleanClassId.isNotEmpty()) {
            roster.filter { it.classId == cleanClassId }
        } else {
            roster
        }

        val effectiveMassar = massarNumber.trim().ifBlank {
            if (cleanStudentId.isNotEmpty()) {
                enrollments.firstOrNull { enr ->
                    enr.studentId == cleanStudentId &&
                        (cleanClassId.isEmpty() || enr.classId == cleanClassId) &&
                        enr.massarNumber.isNotBlank()
                }?.massarNumber.orEmpty().trim()
            } else {
                ""
            }
        }

        fun findMatch(candidates: List<RosterStudent>): RosterStudent? {
            if (effectiveMassar.isNotEmpty()) {
                val byMassar = candidates.firstOrNull {
                    it.massarNumber.isNotBlank() &&
                        it.massarNumber.equals(effectiveMassar, ignoreCase = true) &&
                        it.fullName.isNotBlank()
                }
                if (byMassar != null) return byMassar
            }
            if (cleanStudentId.isNotEmpty()) {
                val byUid = candidates.firstOrNull {
                    it.studentUid.isNotBlank() &&
                        it.studentUid == cleanStudentId &&
                        it.fullName.isNotBlank() &&
                        (effectiveMassar.isEmpty() || it.massarNumber.isBlank() ||
                            it.massarNumber.equals(effectiveMassar, ignoreCase = true))
                }
                if (byUid != null) return byUid
            }
            return null
        }

        val match = findMatch(scopedRoster)
            ?: if (cleanClassId.isNotEmpty()) findMatch(roster) else null

        return match?.fullName?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackName.trim().ifBlank { "Élève" }
    }

    fun extractAttemptQuestionCounts(
        attempt: QuizAttempt,
        quiz: Quiz? = null
    ): Pair<Int, Int> {
        if (attempt.answers.isNotEmpty()) {
            val succeeded = attempt.answers.count { rec ->
                val q = quiz?.questions?.getOrNull(rec.questionIndex)
                DiagramExerciseLogic.isAnswerRecordCorrect(q, rec)
            }
            val failed = attempt.answers.size - succeeded
            return succeeded to failed
        }
        val totalQuestions = quiz?.questions?.size?.takeIf { it > 0 }
            ?: attempt.maxScore.roundToInt().coerceAtLeast(0)
        if (totalQuestions <= 0) return 0 to 0
        val succeeded = attempt.score.roundToInt().coerceIn(0, totalQuestions)
        val failed = (totalQuestions - succeeded).coerceAtLeast(0)
        return succeeded to failed
    }

    fun computeDashboardOverview(
        classes: List<SvtClass>,
        enrollments: List<Enrollment>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        resources: List<CourseResource>,
        videoTrackings: List<VideoTracking>,
        announcements: List<Announcement>,
        messages: List<PrivateMessage>,
        roster: List<RosterStudent> = emptyList()
    ): TeacherDashboardOverview {
        val approvedEnrollments = enrollments.filter { it.status == "approved" }
        val pendingEnrollments = enrollments.filter { it.status == "pending" }
        val unreadStudentMessages = messages.count { it.senderRole == "student" && !it.isRead }

        val validAttemptPcts = attempts.mapNotNull { att ->
            if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
        }
        val globalAvg = if (validAttemptPcts.isEmpty()) 0 else validAttemptPcts.average().roundToInt()

        val completedTrackings = videoTrackings.count { it.status == "completed" }
        val videoCompletionPct = if (videoTrackings.isEmpty()) {
            0
        } else {
            ((completedTrackings.toDouble() / videoTrackings.size.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        }

        val classQuestionStatsById = computeClassGlobalQuestionStats(
            classes = classes,
            enrollments = enrollments,
            roster = roster,
            quizzes = quizzes,
            attempts = attempts
        ).associateBy { it.classId }

        val summaries = classes.map { cls ->
            val clsApproved = approvedEnrollments.count { it.classId == cls.id }
            val clsPending = pendingEnrollments.count { it.classId == cls.id }
            val clsQuizzes = quizzes.count { it.classId == cls.id }
            val clsAttempts = attempts.filter { it.classId == cls.id }
            val clsPcts = clsAttempts.mapNotNull { att ->
                if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
            }
            val clsAvg = if (clsPcts.isEmpty()) 0 else clsPcts.average().roundToInt()
            val clsResources = resources.count { it.classId == cls.id }
            val clsQStats = classQuestionStatsById[cls.id]
            TeacherClassSummary(
                svtClass = cls,
                approvedStudentsCount = clsApproved,
                pendingEnrollmentsCount = clsPending,
                quizzesCount = clsQuizzes,
                attemptsCount = clsAttempts.size,
                classAveragePct = clsAvg,
                resourcesCount = clsResources,
                totalSucceededQuestions = clsQStats?.totalSucceededQuestions ?: 0,
                totalFailedQuestions = clsQStats?.totalFailedQuestions ?: 0,
                questionSuccessRatePct = clsQStats?.successRatePct ?: 0,
                studentQuestionStats = clsQStats?.studentStats ?: emptyList()
            )
        }

        return TeacherDashboardOverview(
            totalClasses = classes.size,
            totalApprovedStudents = approvedEnrollments.size,
            totalPendingEnrollments = pendingEnrollments.size,
            totalQuizzes = quizzes.size,
            totalAttempts = attempts.size,
            globalAverageQcmPct = globalAvg,
            totalResources = resources.size,
            totalAnnouncements = announcements.size,
            unreadStudentMessages = unreadStudentMessages,
            videoCompletionRatePct = videoCompletionPct,
            classSummaries = summaries
        )
    }

    fun computeClassGlobalQuestionStats(
        classes: List<SvtClass>,
        enrollments: List<Enrollment>,
        roster: List<RosterStudent>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        filterClassId: String? = null
    ): List<ClassGlobalQuestionStats> {
        val targetClasses = if (filterClassId.isNullOrBlank()) {
            classes
        } else {
            classes.filter { it.id == filterClassId }
        }
        val studentResultsByClass = computeStudentQcmResults(
            classes = targetClasses,
            enrollments = enrollments,
            roster = roster,
            quizzes = quizzes,
            attempts = attempts,
            filterClassId = filterClassId
        ).groupBy { it.classId }

        return targetClasses.map { cls ->
            val classStudents = studentResultsByClass[cls.id].orEmpty()
            val studentStats = classStudents.map { st ->
                val answered = st.totalQuestionsAnsweredCount
                val rate = if (answered > 0) {
                    ((st.succeededQuestionsCount.toDouble() / answered.toDouble()) * 100.0)
                        .roundToInt()
                        .coerceIn(0, 100)
                } else {
                    0
                }
                StudentClassQuestionStats(
                    studentId = st.studentId,
                    studentName = st.studentName,
                    massarNumber = st.massarNumber,
                    succeededQuestions = st.succeededQuestionsCount,
                    failedQuestions = st.failedQuestionsCount,
                    totalQuestionsAnswered = answered,
                    successRatePct = rate
                )
            }.sortedWith(
                compareByDescending<StudentClassQuestionStats> { it.succeededQuestions }
                    .thenBy { it.failedQuestions }
                    .thenBy { it.studentName.lowercase() }
            )

            val totalOk = studentStats.sumOf { it.succeededQuestions }
            val totalKo = studentStats.sumOf { it.failedQuestions }
            val totalAnswered = totalOk + totalKo
            val classRate = if (totalAnswered > 0) {
                ((totalOk.toDouble() / totalAnswered.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else {
                0
            }

            ClassGlobalQuestionStats(
                classId = cls.id,
                className = cls.name,
                totalStudents = studentStats.size,
                activeStudentsCount = studentStats.count { it.totalQuestionsAnswered > 0 },
                totalSucceededQuestions = totalOk,
                totalFailedQuestions = totalKo,
                totalQuestionsAnswered = totalAnswered,
                successRatePct = classRate,
                studentStats = studentStats
            )
        }
    }

    fun computeStudentQcmResults(
        classes: List<SvtClass>,
        enrollments: List<Enrollment>,
        roster: List<RosterStudent>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        filterClassId: String? = null
    ): List<StudentQcmResultSummary> {
        val targetClasses = if (filterClassId.isNullOrBlank()) {
            classes
        } else {
            classes.filter { it.id == filterClassId }
        }

        val results = mutableListOf<StudentQcmResultSummary>()

        for (cls in targetClasses) {
            val classQuizzes = quizzes.filter { it.classId == cls.id }
            val classQuizIds = classQuizzes.map { it.id }.toSet()
            val classEnrollments = enrollments.filter { it.classId == cls.id && it.status == "approved" }
            val classRoster = roster.filter { it.classId == cls.id }
            val classAttempts = attempts.filter { it.classId == cls.id && it.quizId in classQuizIds }

            val rosterByUid = classRoster.filter { it.studentUid.isNotBlank() }.associateBy { it.studentUid }

            // Collect all known student identities in this class
            data class StudentSeed(
                val studentId: String,
                val name: String,
                val massar: String
            )

            val seeds = linkedMapOf<String, StudentSeed>()

            classEnrollments.forEach { enr ->
                val massar = enr.massarNumber.ifBlank { rosterByUid[enr.studentId]?.massarNumber.orEmpty() }
                val officialName = resolveOfficialStudentName(
                    studentId = enr.studentId,
                    massarNumber = massar,
                    classId = cls.id,
                    fallbackName = enr.studentName,
                    roster = classRoster,
                    enrollments = classEnrollments
                )
                seeds[enr.studentId] = StudentSeed(
                    studentId = enr.studentId,
                    name = officialName,
                    massar = massar
                )
            }

            classAttempts.forEach { att ->
                if (!seeds.containsKey(att.studentId)) {
                    val rosterMatch = rosterByUid[att.studentId]
                    val officialName = resolveOfficialStudentName(
                        studentId = att.studentId,
                        massarNumber = rosterMatch?.massarNumber.orEmpty(),
                        classId = cls.id,
                        fallbackName = att.studentName,
                        roster = classRoster,
                        enrollments = classEnrollments
                    )
                    seeds[att.studentId] = StudentSeed(
                        studentId = att.studentId,
                        name = officialName,
                        massar = rosterMatch?.massarNumber.orEmpty()
                    )
                }
            }

            // Include roster students not yet claimed in enrollments under synthetic key so teacher sees whole list
            classRoster.forEach { r ->
                val uid = r.studentUid
                val alreadyExists = if (uid.isNotBlank()) {
                    seeds.containsKey(uid)
                } else {
                    seeds.values.any {
                        it.massar.isNotBlank() && it.massar.equals(r.massarNumber, ignoreCase = true)
                    }
                }
                if (!alreadyExists) {
                    val key = uid.ifBlank { "roster_${cls.id}_${r.massarNumber}" }
                    seeds[key] = StudentSeed(
                        studentId = key,
                        name = r.fullName,
                        massar = r.massarNumber
                    )
                }
            }

            for (seed in seeds.values) {
                val studentAttemptsByQuiz = classAttempts
                    .filter { it.studentId == seed.studentId }
                    .groupBy { it.quizId }
                    .mapValues { (_, list) ->
                        // Keep latest or best attempt per quiz
                        list.maxByOrNull { it.score / it.maxScore.coerceAtLeast(1.0) }
                    }

                val perQuiz = classQuizzes.map { q ->
                    val att = studentAttemptsByQuiz[q.id]
                    val pct = att?.let {
                        if (it.maxScore > 0.0) ((it.score / it.maxScore) * 100.0).roundToInt().coerceIn(0, 100)
                        else 0
                    }
                    val (qOk, qKo) = att?.let { extractAttemptQuestionCounts(it, q) } ?: (0 to 0)
                    StudentSingleQuizResult(
                        quiz = q,
                        attempt = att,
                        percentage = pct,
                        succeededQuestionsCount = qOk,
                        failedQuestionsCount = qKo
                    )
                }

                val completedAttempts = perQuiz.mapNotNull { it.attempt }
                val totalScore = completedAttempts.sumOf { it.score }
                val totalMax = completedAttempts.sumOf { it.maxScore }
                val totalTime = completedAttempts.sumOf { it.totalDurationSeconds }
                val overallPct = if (totalMax > 0.0) {
                    ((totalScore / totalMax) * 100.0).roundToInt().coerceIn(0, 100)
                } else {
                    0
                }
                val totalSucceededQuestions = perQuiz.sumOf { it.succeededQuestionsCount }
                val totalFailedQuestions = perQuiz.sumOf { it.failedQuestionsCount }

                results.add(
                    StudentQcmResultSummary(
                        studentId = seed.studentId,
                        studentName = seed.name,
                        massarNumber = seed.massar,
                        classId = cls.id,
                        className = cls.name,
                        quizzesTakenCount = completedAttempts.size,
                        totalClassQuizzesCount = classQuizzes.size,
                        totalScore = totalScore,
                        totalMaxScore = totalMax,
                        overallPercentage = overallPct,
                        totalTimeSeconds = totalTime,
                        perQuizResults = perQuiz,
                        succeededQuestionsCount = totalSucceededQuestions,
                        failedQuestionsCount = totalFailedQuestions,
                        totalQuestionsAnsweredCount = totalSucceededQuestions + totalFailedQuestions
                    )
                )
            }
        }

        return results.sortedWith(
            compareBy<StudentQcmResultSummary>(
                { it.className.lowercase() },
                { -it.overallPercentage },
                { it.studentName.lowercase() }
            )
        )
    }

    fun buildClassAiAnalysisInput(
        svtClass: SvtClass,
        enrollments: List<Enrollment>,
        roster: List<RosterStudent>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        resources: List<CourseResource>,
        videoTrackings: List<VideoTracking>
    ): ClassAiAnalysisInput {
        val classQuizzes = quizzes.filter { it.classId == svtClass.id }
        val classQuizIds = classQuizzes.map { it.id }.toSet()
        val classAttempts = attempts.filter { it.classId == svtClass.id && it.quizId in classQuizIds }

        val studentResults = computeStudentQcmResults(
            classes = listOf(svtClass),
            enrollments = enrollments,
            roster = roster,
            quizzes = quizzes,
            attempts = attempts,
            filterClassId = svtClass.id
        )

        val activeStudents = studentResults.filter { it.quizzesTakenCount > 0 }
        val strongStudentsCount = activeStudents.count { it.overallPercentage >= 70 }
        val averageStudentsCount = activeStudents.count { it.overallPercentage in 50..69 }
        val strugglingStudentsCount = activeStudents.count { it.overallPercentage < 50 }
        val inactiveStudentsCount = studentResults.count { it.quizzesTakenCount == 0 }

        val validAttemptPcts = classAttempts.mapNotNull { att ->
            if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
        }
        val classAveragePct = if (validAttemptPcts.isEmpty()) 0 else validAttemptPcts.average().roundToInt()

        val totalSucceeded = studentResults.sumOf { it.succeededQuestionsCount }
        val totalFailed = studentResults.sumOf { it.failedQuestionsCount }
        val totalAnswered = totalSucceeded + totalFailed
        val questionSuccessRatePct = if (totalAnswered > 0) {
            ((totalSucceeded.toDouble() / totalAnswered.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            0
        }

        val allQuestionMetrics = mutableListOf<QuizQuestionPerformanceMetric>()
        val quizMetrics = classQuizzes.map { quiz ->
            val qAttempts = classAttempts.filter { it.quizId == quiz.id }
            val qPcts = qAttempts.mapNotNull { att ->
                if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
            }
            val qAvg = if (qPcts.isEmpty()) 0 else qPcts.average().roundToInt()
            var qOkTotal = 0
            var qKoTotal = 0
            qAttempts.forEach { att ->
                val (ok, ko) = extractAttemptQuestionCounts(att, quiz)
                qOkTotal += ok
                qKoTotal += ko
            }

            quiz.questions.forEachIndexed { qIdx, question ->
                val records = qAttempts.mapNotNull { att ->
                    att.answers.firstOrNull { it.questionIndex == qIdx }
                }
                if (records.isNotEmpty()) {
                    val ok = records.count { DiagramExerciseLogic.isAnswerRecordCorrect(question, it) }
                    val ko = records.size - ok
                    val rate = ((ok.toDouble() / records.size.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
                    allQuestionMetrics.add(
                        QuizQuestionPerformanceMetric(
                            quizTitle = quiz.title,
                            chapterSvt = quiz.chapterSvt,
                            questionText = question.questionText,
                            succeededCount = ok,
                            failedCount = ko,
                            successRatePct = rate
                        )
                    )
                }
            }

            QuizClassPerformanceMetric(
                quizTitle = quiz.title,
                chapterSvt = quiz.chapterSvt,
                attemptsCount = qAttempts.size,
                averagePct = qAvg,
                succeededQuestions = qOkTotal,
                failedQuestions = qKoTotal
            )
        }

        val strongestQuestions = allQuestionMetrics
            .filter { it.successRatePct >= 60 }
            .sortedWith(compareByDescending<QuizQuestionPerformanceMetric> { it.successRatePct }.thenByDescending { it.succeededCount })
            .take(5)

        val weakestQuestions = allQuestionMetrics
            .filter { it.failedCount > 0 }
            .sortedWith(compareBy<QuizQuestionPerformanceMetric> { it.successRatePct }.thenByDescending { it.failedCount })
            .take(5)

        val classResources = resources.filter { it.classId == svtClass.id }
        val classTrackings = videoTrackings.filter { it.classId == svtClass.id }
        val completedVideos = classTrackings.count { it.status == "completed" }
        val videoCompletionPct = if (classTrackings.isEmpty()) {
            0
        } else {
            ((completedVideos.toDouble() / classTrackings.size.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        }

        val studentMetrics = studentResults
            .sortedWith(
                compareByDescending<StudentQcmResultSummary> { it.quizzesTakenCount > 0 }
                    .thenByDescending { it.overallPercentage }
                    .thenByDescending { it.succeededQuestionsCount }
                    .thenBy { it.studentName.lowercase() }
            )
            .map { st ->
                StudentAiAnalysisMetric(
                    studentName = st.studentName,
                    massarNumber = st.massarNumber,
                    overallPercentage = st.overallPercentage,
                    quizzesTakenCount = st.quizzesTakenCount,
                    totalClassQuizzesCount = st.totalClassQuizzesCount,
                    succeededQuestions = st.succeededQuestionsCount,
                    failedQuestions = st.failedQuestionsCount,
                    totalQuestionsAnswered = st.totalQuestionsAnsweredCount
                )
            }

        return ClassAiAnalysisInput(
            classId = svtClass.id,
            className = svtClass.name,
            level = svtClass.level,
            academicYear = svtClass.academicYear,
            totalStudentsCount = studentResults.size,
            activeQcmStudentsCount = activeStudents.size,
            classAveragePct = classAveragePct,
            totalSucceededQuestions = totalSucceeded,
            totalFailedQuestions = totalFailed,
            questionSuccessRatePct = questionSuccessRatePct,
            strongStudentsCount = strongStudentsCount,
            averageStudentsCount = averageStudentsCount,
            strugglingStudentsCount = strugglingStudentsCount,
            inactiveStudentsCount = inactiveStudentsCount,
            quizMetrics = quizMetrics,
            strongestQuestions = strongestQuestions,
            weakestQuestions = weakestQuestions,
            totalResourcesCount = classResources.size,
            videoCompletionRatePct = videoCompletionPct,
            studentMetrics = studentMetrics
        )
    }

    fun computeTeacherQuizDashboardSummaries(
        classes: List<SvtClass>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        filterClassId: String? = null
    ): List<TeacherQuizDashboardSummary> {
        val classNamesById = classes.associate { it.id to it.name }
        val scopedQuizzes = if (filterClassId.isNullOrBlank()) {
            quizzes
        } else {
            quizzes.filter { it.classId == filterClassId }
        }
        return scopedQuizzes.map { quiz ->
            val qAttempts = attempts.filter { it.quizId == quiz.id }
            val pcts = qAttempts.mapNotNull { att ->
                if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
            }
            val avgPct = if (pcts.isEmpty()) 0 else pcts.average().roundToInt()
            var totalOk = 0
            var totalKo = 0
            qAttempts.forEach { att ->
                val (ok, ko) = extractAttemptQuestionCounts(att, quiz)
                totalOk += ok
                totalKo += ko
            }
            val totalAnswers = totalOk + totalKo
            val errorRatePct = if (totalAnswers > 0) {
                ((totalKo.toDouble() / totalAnswers.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
            } else {
                0
            }
            TeacherQuizDashboardSummary(
                quiz = quiz,
                className = classNamesById[quiz.classId].orEmpty(),
                attemptsCount = qAttempts.size,
                averagePct = avgPct,
                totalSucceededAnswers = totalOk,
                totalFailedAnswers = totalKo,
                errorRatePct = errorRatePct
            )
        }.sortedWith(
            compareByDescending<TeacherQuizDashboardSummary> { it.totalFailedAnswers }
                .thenByDescending { it.attemptsCount }
                .thenBy { it.quiz.title.lowercase() }
        )
    }

    fun buildQuizFrequentErrorsInput(
        quiz: Quiz,
        svtClass: SvtClass?,
        attempts: List<QuizAttempt>,
        roster: List<RosterStudent> = emptyList(),
        enrollments: List<Enrollment> = emptyList()
    ): QuizErrorSummaryInput {
        val quizAttempts = attempts.filter { it.quizId == quiz.id }
        val pcts = quizAttempts.mapNotNull { att ->
            if (att.maxScore > 0.0) ((att.score / att.maxScore) * 100.0).coerceIn(0.0, 100.0) else null
        }
        val avgPct = if (pcts.isEmpty()) 0 else pcts.average().roundToInt()
        val avgDurationSeconds = if (quizAttempts.isEmpty()) {
            0
        } else {
            quizAttempts.map { it.totalDurationSeconds }.average().roundToInt()
        }

        var totalOk = 0
        var totalKo = 0
        quizAttempts.forEach { att ->
            val (ok, ko) = extractAttemptQuestionCounts(att, quiz)
            totalOk += ok
            totalKo += ko
        }

        val classRoster = roster.filter { it.classId == quiz.classId }
        val classEnrollments = enrollments.filter { it.classId == quiz.classId }
        val studentEntries = quizAttempts
            .groupBy { it.studentId.ifBlank { it.studentName } }
            .values
            .mapNotNull { list ->
                val bestAttempt = list.maxByOrNull { it.score / it.maxScore.coerceAtLeast(1.0) } ?: return@mapNotNull null
                val pct = if (bestAttempt.maxScore > 0.0) {
                    ((bestAttempt.score / bestAttempt.maxScore) * 100.0).roundToInt().coerceIn(0, 100)
                } else 0
                val (ok, ko) = extractAttemptQuestionCounts(bestAttempt, quiz)
                val officialName = resolveOfficialStudentName(
                    studentId = bestAttempt.studentId,
                    classId = quiz.classId,
                    fallbackName = bestAttempt.studentName,
                    roster = classRoster,
                    enrollments = classEnrollments
                ).ifBlank { "Élève" }
                QuizStudentStatEntry(
                    studentName = officialName,
                    percentage = pct,
                    succeededAnswers = ok,
                    failedAnswers = ko,
                    durationSeconds = bestAttempt.totalDurationSeconds
                )
            }
            .sortedWith(
                compareByDescending<QuizStudentStatEntry> { it.percentage }
                    .thenBy { it.studentName.lowercase() }
            )

        val questionMetrics = quiz.questions.mapIndexed { qIdx, question ->
            val records = quizAttempts.mapNotNull { att ->
                att.answers.firstOrNull { it.questionIndex == qIdx }
            }
            val totalResponses = records.size
            val correctCount = records.count { DiagramExerciseLogic.isAnswerRecordCorrect(question, it) }
            val incorrectCount = totalResponses - correctCount
            val errorRatePct = if (totalResponses > 0) {
                ((incorrectCount.toDouble() / totalResponses.toDouble()) * 100.0)
                    .roundToInt()
                    .coerceIn(0, 100)
            } else {
                0
            }
            val wrongOptions = if (question.isDiagramQuestion) {
                records
                    .filter { !DiagramExerciseLogic.isAnswerRecordCorrect(question, it) }
                    .flatMap { rec ->
                        val eval = DiagramExerciseLogic.evaluateDiagramQuestion(question, rec.zonePlacements)
                        eval.zoneResults.filter { !it.isCorrect }.map { zr ->
                            val got = zr.placedLabel.ifBlank { "?" }
                            "${zr.zone.label} ← $got"
                        }
                    }
                    .groupingBy { it }
                    .eachCount()
                    .map { (txt, cnt) -> QuizWrongOptionFrequency(optionText = txt, count = cnt) }
                    .sortedWith(
                        compareByDescending<QuizWrongOptionFrequency> { it.count }
                            .thenBy { it.optionText.lowercase() }
                    )
            } else {
                records
                    .filter { !it.isCorrect }
                    .groupBy { rec ->
                        if (rec.selectedIndex in question.options.indices) {
                            question.options[rec.selectedIndex]
                        } else {
                            "Aucune réponse"
                        }
                    }
                    .map { (optText, list) ->
                        QuizWrongOptionFrequency(optionText = optText, count = list.size)
                    }
                    .sortedWith(
                        compareByDescending<QuizWrongOptionFrequency> { it.count }
                            .thenBy { it.optionText.lowercase() }
                    )
            }

            val avgTime = if (records.isEmpty()) {
                0
            } else {
                records.map { it.timeSpentSeconds }.average().roundToInt()
            }

            QuizFrequentErrorQuestionMetric(
                questionNumber = qIdx + 1,
                questionText = question.questionText,
                correctOptionText = if (question.isDiagramQuestion) {
                    question.diagramZones.joinToString(", ") { it.label }
                } else {
                    question.options.getOrNull(question.correctIndex).orEmpty()
                },
                explanation = question.explanation,
                totalResponses = totalResponses,
                correctCount = correctCount,
                incorrectCount = incorrectCount,
                errorRatePct = errorRatePct,
                commonWrongOptions = wrongOptions,
                avgTimeSpentSeconds = avgTime
            )
        }.sortedWith(
            compareByDescending<QuizFrequentErrorQuestionMetric> { it.errorRatePct }
                .thenByDescending { it.incorrectCount }
                .thenBy { it.questionNumber }
        )

        return QuizErrorSummaryInput(
            quizId = quiz.id,
            quizTitle = quiz.title,
            chapterSvt = quiz.chapterSvt,
            classId = quiz.classId,
            className = svtClass?.name.orEmpty(),
            level = svtClass?.level.orEmpty(),
            totalQuestions = quiz.questions.size,
            attemptsCount = quizAttempts.size,
            averagePct = avgPct,
            totalSucceededAnswers = totalOk,
            totalFailedAnswers = totalKo,
            averageDurationSeconds = avgDurationSeconds,
            questionErrorMetrics = questionMetrics,
            studentResults = studentEntries
        )
    }

    const val UNASSIGNED_ESTABLISHMENT_FILTER = "__UNASSIGNED__"

    fun filterClassesByEstablishment(
        classes: List<SvtClass>,
        establishmentId: String?
    ): List<SvtClass> {
        return when {
            establishmentId.isNullOrBlank() -> classes
            establishmentId == UNASSIGNED_ESTABLISHMENT_FILTER ->
                classes.filter { it.establishmentId.isBlank() }
            else -> classes.filter { it.establishmentId == establishmentId }
        }
    }

    data class TeacherAttentionStudent(
        val studentId: String,
        val studentName: String,
        val massarNumber: String,
        val classId: String,
        val className: String,
        val overallPercentage: Int,
        val quizzesTakenCount: Int,
        val totalClassQuizzesCount: Int,
        val isInactive: Boolean
    )

    data class TeacherAdvancedMetrics(
        val participationRatePct: Int,
        val activeStudentsCount: Int,
        val totalTrackedStudents: Int,
        val averageQuizDurationSeconds: Int,
        val strugglingStudents: List<TeacherAttentionStudent>,
        val inactiveStudents: List<TeacherAttentionStudent>,
        val strongStudentsCount: Int
    )

    fun computeAdvancedMetrics(
        classes: List<SvtClass>,
        enrollments: List<Enrollment>,
        roster: List<RosterStudent>,
        quizzes: List<Quiz>,
        attempts: List<QuizAttempt>,
        filterClassId: String? = null
    ): TeacherAdvancedMetrics {
        val studentResults = computeStudentQcmResults(
            classes = classes,
            enrollments = enrollments,
            roster = roster,
            quizzes = quizzes,
            attempts = attempts,
            filterClassId = filterClassId
        )
        val totalStudents = studentResults.size
        val active = studentResults.filter { it.quizzesTakenCount > 0 }
        val participationPct = if (totalStudents > 0) {
            ((active.size.toDouble() / totalStudents.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        } else {
            0
        }

        val targetClassIds = if (filterClassId.isNullOrBlank()) {
            classes.map { it.id }.toSet()
        } else {
            setOf(filterClassId)
        }
        val scopedAttempts = attempts.filter { it.classId in targetClassIds && it.totalDurationSeconds > 0L }
        val avgDurationSec = if (scopedAttempts.isEmpty()) {
            0
        } else {
            scopedAttempts.map { it.totalDurationSeconds }.average().roundToInt()
        }

        val struggling = active
            .filter { it.overallPercentage < 50 }
            .sortedWith(compareBy<StudentQcmResultSummary> { it.overallPercentage }.thenBy { it.studentName.lowercase() })
            .map {
                TeacherAttentionStudent(
                    studentId = it.studentId,
                    studentName = it.studentName,
                    massarNumber = it.massarNumber,
                    classId = it.classId,
                    className = it.className,
                    overallPercentage = it.overallPercentage,
                    quizzesTakenCount = it.quizzesTakenCount,
                    totalClassQuizzesCount = it.totalClassQuizzesCount,
                    isInactive = false
                )
            }

        val inactive = studentResults
            .filter { it.quizzesTakenCount == 0 && it.totalClassQuizzesCount > 0 }
            .sortedWith(compareBy<StudentQcmResultSummary> { it.className.lowercase() }.thenBy { it.studentName.lowercase() })
            .map {
                TeacherAttentionStudent(
                    studentId = it.studentId,
                    studentName = it.studentName,
                    massarNumber = it.massarNumber,
                    classId = it.classId,
                    className = it.className,
                    overallPercentage = 0,
                    quizzesTakenCount = 0,
                    totalClassQuizzesCount = it.totalClassQuizzesCount,
                    isInactive = true
                )
            }

        val strongCount = active.count { it.overallPercentage >= 70 }

        return TeacherAdvancedMetrics(
            participationRatePct = participationPct,
            activeStudentsCount = active.size,
            totalTrackedStudents = totalStudents,
            averageQuizDurationSeconds = avgDurationSec,
            strugglingStudents = struggling,
            inactiveStudents = inactive,
            strongStudentsCount = strongCount
        )
    }
}
