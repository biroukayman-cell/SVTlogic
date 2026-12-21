package com.example.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalAiAnalysisHelperTest {

    private fun sampleClassInput(
        classId: String = "c1",
        className: String = "2 Bac sciences physiques 3",
        averagePct: Int = 64
    ): ClassAiAnalysisInput = ClassAiAnalysisInput(
        classId = classId,
        className = className,
        level = "2ème Bac",
        academicYear = "2026-2027",
        totalStudentsCount = 12,
        activeQcmStudentsCount = 10,
        classAveragePct = averagePct,
        totalSucceededQuestions = 42,
        totalFailedQuestions = 18,
        questionSuccessRatePct = 70,
        strongStudentsCount = 5,
        averageStudentsCount = 4,
        strugglingStudentsCount = 1,
        inactiveStudentsCount = 2,
        quizMetrics = listOf(
            QuizClassPerformanceMetric(
                quizTitle = "QCM Respiration cellulaire",
                chapterSvt = "Consommation de la matière organique",
                attemptsCount = 10,
                averagePct = averagePct,
                succeededQuestions = 42,
                failedQuestions = 18
            )
        ),
        strongestQuestions = listOf(
            QuizQuestionPerformanceMetric(
                quizTitle = "QCM Respiration cellulaire",
                chapterSvt = "Respiration",
                questionText = "Où se déroule la glycolyse ?",
                succeededCount = 9,
                failedCount = 1,
                successRatePct = 90
            )
        ),
        weakestQuestions = listOf(
            QuizQuestionPerformanceMetric(
                quizTitle = "QCM Respiration cellulaire",
                chapterSvt = "Cycle de Krebs",
                questionText = "Quel est le bilan net en ATP de la glycolyse ?",
                succeededCount = 3,
                failedCount = 7,
                successRatePct = 30
            )
        ),
        totalResourcesCount = 4,
        videoCompletionRatePct = 75,
        studentMetrics = listOf(
            StudentAiAnalysisMetric(
                studentName = "Salma El Amrani",
                massarNumber = "K135792468",
                overallPercentage = 88,
                quizzesTakenCount = 1,
                totalClassQuizzesCount = 1,
                succeededQuestions = 9,
                failedQuestions = 1,
                totalQuestionsAnswered = 10
            ),
            StudentAiAnalysisMetric(
                studentName = "Youssef Benali",
                massarNumber = "D987654321",
                overallPercentage = 40,
                quizzesTakenCount = 1,
                totalClassQuizzesCount = 1,
                succeededQuestions = 4,
                failedQuestions = 6,
                totalQuestionsAnswered = 10
            ),
            StudentAiAnalysisMetric(
                studentName = "Hajar Chraibi",
                massarNumber = "J555666777",
                overallPercentage = 0,
                quizzesTakenCount = 0,
                totalClassQuizzesCount = 1,
                succeededQuestions = 0,
                failedQuestions = 0,
                totalQuestionsAnswered = 0
            )
        )
    )

    @Test
    fun `buildClassAnalysisPrompt includes statistical study, student names, and respects language instructions`() {
        val input = sampleClassInput()

        val frPrompt = ExternalAiAnalysisHelper.buildClassAnalysisPrompt(input, AppLanguage.FR)
        assertTrue(frPrompt.contains("2 Bac sciences physiques 3"))
        assertTrue(frPrompt.contains("64 pour cent"))
        assertTrue(frPrompt.contains("42 bonnes réponses et 18 réponses erronées"))
        assertTrue(frPrompt.contains("Où se déroule la glycolyse ?"))
        assertTrue(frPrompt.contains("Quel est le bilan net en ATP de la glycolyse ?"))
        assertTrue(frPrompt.contains("Analyse statistique"))
        assertTrue(frPrompt.contains("médiane"))
        assertTrue(frPrompt.contains("écart-type"))
        assertTrue(frPrompt.contains("Salma El Amrani"))
        assertTrue(frPrompt.contains("Youssef Benali"))
        assertTrue(frPrompt.contains("Hajar Chraibi"))
        assertTrue(frPrompt.contains("français"))
        assertFalse(frPrompt.contains("Ne mentionne aucun nom"))
        listOf("✓", "✗", "->", ">=", "<", "•", "===", "|", "#", "*").forEach { sym ->
            assertFalse("Unexpected symbol '$sym' in FR class prompt", frPrompt.contains(sym))
        }

        val arPrompt = ExternalAiAnalysisHelper.buildClassAnalysisPrompt(input, AppLanguage.AR)
        assertTrue(arPrompt.contains("العربية"))
        assertTrue(arPrompt.contains("بأسماء التلاميذ"))
        assertTrue(arPrompt.contains("2 Bac sciences physiques 3"))
        assertTrue(arPrompt.contains("Salma El Amrani"))

        val enPrompt = ExternalAiAnalysisHelper.buildClassAnalysisPrompt(input, AppLanguage.EN)
        assertTrue(enPrompt.contains("in English"))
        assertTrue(enPrompt.contains("student names"))
        assertTrue(enPrompt.contains("2 Bac sciences physiques 3"))
        assertTrue(enPrompt.contains("Salma El Amrani"))
    }

    @Test
    fun `buildAllClassesAnalysisPrompt aggregates multiple classes and delegates single class`() {
        val first = sampleClassInput(classId = "c1", className = "2 Bac SP 1", averagePct = 80)
        val second = sampleClassInput(classId = "c2", className = "2 Bac SP 2", averagePct = 50)

        val singlePrompt = ExternalAiAnalysisHelper.buildAllClassesAnalysisPrompt(listOf(first), AppLanguage.FR)
        assertFalse(singlePrompt.contains("RÉSUMÉ GLOBAL"))
        assertTrue(singlePrompt.contains("2 Bac SP 1"))
        assertTrue(singlePrompt.contains("Salma El Amrani"))

        val multiPrompt = ExternalAiAnalysisHelper.buildAllClassesAnalysisPrompt(listOf(first, second), AppLanguage.FR)
        assertTrue(multiPrompt.contains("RÉSUMÉ GLOBAL (2 classes)"))
        assertTrue(multiPrompt.contains("CLASSE 1 SUR 2"))
        assertTrue(multiPrompt.contains("CLASSE 2 SUR 2"))
        assertTrue(multiPrompt.contains("2 Bac SP 1"))
        assertTrue(multiPrompt.contains("2 Bac SP 2"))
        assertTrue(multiPrompt.contains("Moyenne QCM inter-classes : 65 pour cent"))
        assertTrue(multiPrompt.contains("84 bonnes réponses et 36 réponses erronées"))
        assertTrue(multiPrompt.contains("avec les noms des élèves"))
        assertTrue(multiPrompt.contains("Salma El Amrani"))
        listOf("✓", "✗", "->", ">=", "<", "•", "===", "|", "#", "*").forEach { sym ->
            assertFalse("Unexpected symbol '$sym' in FR all-classes prompt", multiPrompt.contains(sym))
        }
    }

    @Test
    fun `buildQuizFrequentErrorsPrompt formats error breakdown, statistics, and student names`() {
        val quizInput = QuizErrorSummaryInput(
            quizId = "q1",
            quizTitle = "QCM Génétique humaine",
            chapterSvt = "Hérédité humaine",
            classId = "c1",
            className = "2 Bac SVT 1",
            level = "2ème Bac",
            totalQuestions = 5,
            attemptsCount = 15,
            averagePct = 58,
            totalSucceededAnswers = 43,
            totalFailedAnswers = 32,
            averageDurationSeconds = 110,
            questionErrorMetrics = listOf(
                QuizFrequentErrorQuestionMetric(
                    questionNumber = 3,
                    questionText = "Comment reconnaît-on un allèle récessif sur un arbre généalogique ?",
                    correctOptionText = "Des parents sains ont un enfant atteint",
                    explanation = "Un enfant malade né de deux parents sains prouve la récessivité.",
                    totalResponses = 15,
                    correctCount = 4,
                    incorrectCount = 11,
                    errorRatePct = 73,
                    commonWrongOptions = listOf(
                        QuizWrongOptionFrequency("Tout individu atteint a un parent atteint", 8),
                        QuizWrongOptionFrequency("Seuls les garçons sont touchés", 3)
                    ),
                    avgTimeSpentSeconds = 26
                )
            ),
            studentResults = listOf(
                QuizStudentStatEntry(
                    studentName = "Nizar Berrada",
                    percentage = 80,
                    succeededAnswers = 4,
                    failedAnswers = 1,
                    durationSeconds = 95
                ),
                QuizStudentStatEntry(
                    studentName = "Amina Tazi",
                    percentage = 40,
                    succeededAnswers = 2,
                    failedAnswers = 3,
                    durationSeconds = 125
                )
            )
        )

        val prompt = ExternalAiAnalysisHelper.buildQuizFrequentErrorsPrompt(quizInput, AppLanguage.FR)
        assertTrue(prompt.contains("QCM Génétique humaine"))
        assertTrue(prompt.contains("Hérédité humaine"))
        assertTrue(prompt.contains("2 Bac SVT 1"))
        assertTrue(prompt.contains("Statistiques des notes (2 élèves)"))
        assertTrue(prompt.contains("Nizar Berrada : score de 80 pour cent"))
        assertTrue(prompt.contains("Amina Tazi : score de 40 pour cent"))
        assertTrue(prompt.contains("Question 3 : taux d'erreur de 73 pour cent"))
        assertTrue(prompt.contains("Des parents sains ont un enfant atteint"))
        assertTrue(prompt.contains("Tout individu atteint a un parent atteint (choisie 8 fois)"))
        assertTrue(prompt.contains("Un enfant malade né de deux parents sains"))
        listOf("✓", "✗", "->", ">=", "<", "•", "===", "|", "#", "*").forEach { sym ->
            assertFalse("Unexpected symbol '$sym' in quiz errors prompt", prompt.contains(sym))
        }
    }
}
