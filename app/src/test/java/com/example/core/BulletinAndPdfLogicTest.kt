package com.example.core

import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.QuizQuestion
import com.example.data.model.SvtClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BulletinAndPdfLogicTest {

    private val sampleClass = SvtClass(
        id = "class-1",
        teacherId = "teacher-1",
        teacherName = "Prof. Alami",
        name = "2BAC SVT-1",
        academicYear = "2025/2026",
        level = "2ème Bac SVT",
        establishmentName = "Lycée Ibn Sina"
    )

    private val q1 = Quiz(
        id = "quiz-1",
        classId = "class-1",
        title = "ATP et respiration",
        chapterSvt = "Métabolisme",
        questions = List(4) { QuizQuestion(questionText = "Q$it") }
    )

    private val q2 = Quiz(
        id = "quiz-2",
        classId = "class-1",
        title = "Contraction musculaire",
        chapterSvt = "Muscle",
        questions = List(2) { QuizQuestion(questionText = "M$it") }
    )

    private val q3 = Quiz(
        id = "quiz-3",
        classId = "class-1",
        title = "Génétique mendélienne",
        chapterSvt = "Génétique",
        questions = List(5) { QuizQuestion(questionText = "G$it") }
    )

    private val otherClassQuiz = Quiz(
        id = "quiz-other",
        classId = "class-99",
        title = "Autre classe",
        chapterSvt = "Géologie",
        questions = List(2) { QuizQuestion(questionText = "O$it") }
    )

    @Test
    fun computeBulletin_marksUnattemptedQuizzesAsFailedAndIncludesInAverage() {
        val attemptQ1 = QuizAttempt(
            id = "att-1",
            quizId = "quiz-1",
            classId = "class-1",
            studentId = "stu-1",
            studentName = "Salma Benali",
            score = 3.0,
            maxScore = 4.0 // 75%
        )
        val attemptQ2Low = QuizAttempt(
            id = "att-2a",
            quizId = "quiz-2",
            classId = "class-1",
            studentId = "stu-1",
            studentName = "Salma Benali",
            score = 0.0,
            maxScore = 2.0 // 0%
        )
        val attemptQ2Better = QuizAttempt(
            id = "att-2b",
            quizId = "quiz-2",
            classId = "class-1",
            studentId = "stu-1",
            studentName = "Salma Benali",
            score = 1.0,
            maxScore = 2.0 // 50% (best attempt kept)
        )

        val report = StudentBulletinLogic.computeBulletin(
            svtClass = sampleClass,
            studentName = "Salma Benali",
            studentIds = setOf("stu-1"),
            massarNumber = "G123456789",
            teacherName = "Prof. Alami",
            allQuizzes = listOf(q1, q2, q3, otherClassQuiz),
            allAttempts = listOf(attemptQ1, attemptQ2Low, attemptQ2Better)
        )

        assertEquals(3, report.totalQuizzesCount)
        assertEquals(2, report.attemptedCount)
        assertEquals(1, report.notTakenCount)
        assertEquals(2, report.passedCount)
        assertEquals(1, report.failedCount) // q3 not taken => counted as failed
        assertEquals(67, report.participationRatePct)

        // Overall pct = (75 + 50 + 0) / 3 = 41.66 -> 42%
        assertEquals(42, report.overallPercentage)
        assertEquals(8.4, report.gradeOutOf20, 0.01)

        val q3Row = report.rows.first { it.quizId == "quiz-3" }
        assertFalse(q3Row.attempted)
        assertEquals(0.0, q3Row.score, 0.001)
        assertEquals(5.0, q3Row.maxScore, 0.001)
        assertEquals(0, q3Row.percentage)
        assertEquals(BulletinQuizStatus.NOT_TAKEN_FAILED, q3Row.status)
    }

    @Test
    fun computeBulletin_handlesEmptyQuizzesAndFailedAttempt() {
        val emptyReport = StudentBulletinLogic.computeBulletin(
            svtClass = sampleClass,
            studentName = "Youssef",
            studentIds = setOf("stu-2"),
            massarNumber = "H111222333",
            teacherName = "Prof. Alami",
            allQuizzes = emptyList(),
            allAttempts = emptyList()
        )
        assertEquals(0, emptyReport.totalQuizzesCount)
        assertEquals(0, emptyReport.overallPercentage)
        assertEquals(0.0, emptyReport.gradeOutOf20, 0.001)
        assertEquals(0, emptyReport.failedCount)

        val failedReport = StudentBulletinLogic.computeBulletin(
            svtClass = sampleClass,
            studentName = "Youssef",
            studentIds = setOf("stu-2"),
            massarNumber = "H111222333",
            teacherName = "Prof. Alami",
            allQuizzes = listOf(q1, q2),
            allAttempts = listOf(
                QuizAttempt(
                    id = "att-fail",
                    quizId = "quiz-1",
                    classId = "class-1",
                    studentId = "stu-2",
                    studentName = "Youssef",
                    score = 1.0,
                    maxScore = 4.0 // 25% => FAILED
                )
            )
        )
        assertEquals(2, failedReport.totalQuizzesCount)
        assertEquals(0, failedReport.passedCount)
        assertEquals(2, failedReport.failedCount)
        assertEquals(1, failedReport.notTakenCount)
        assertEquals(13, failedReport.overallPercentage) // (25 + 0) / 2 = 12.5 -> 13%
    }

    @Test
    fun formatHelpers_formatScoresAndGradesCleanly() {
        assertEquals("4", StudentBulletinLogic.formatScore(4.0))
        assertEquals("3.5", StudentBulletinLogic.formatScore(3.5))
        assertEquals("14.5/20", StudentBulletinLogic.formatGrade20(14.5))
        assertEquals("0.0/20", StudentBulletinLogic.formatGrade20(0.0))
    }

    @Test
    fun parseMarkdownBlocks_parsesHeadingsBulletsParagraphsAndTables() {
        val markdown = """
            # Synthèse globale
            ## Points forts
            - Maîtrise correcte du chapitre **Métabolisme**
            * Bonne participation

            | Classe | Moyenne | Statut |
            | :--- | :---: | ---: |
            | 2BAC SVT-1 | 15/20 | Réussi |
            | 2BAC SVT-2 | 9/20 |
            Paragraphe de conclusion.
        """.trimIndent()

        val blocks = AiAnalysisPdfExporter.parseMarkdownBlocks(markdown)
        assertTrue(blocks[0] is AiMarkdownBlock.Heading)
        assertEquals(1, (blocks[0] as AiMarkdownBlock.Heading).level)
        assertEquals("Synthèse globale", (blocks[0] as AiMarkdownBlock.Heading).text)

        assertTrue(blocks[1] is AiMarkdownBlock.Heading)
        assertEquals(2, (blocks[1] as AiMarkdownBlock.Heading).level)

        assertTrue(blocks[2] is AiMarkdownBlock.Bullet)
        assertEquals("Maîtrise correcte du chapitre Métabolisme", (blocks[2] as AiMarkdownBlock.Bullet).text)

        assertTrue(blocks[3] is AiMarkdownBlock.Bullet)
        assertEquals("Bonne participation", (blocks[3] as AiMarkdownBlock.Bullet).text)

        val table = blocks[4] as AiMarkdownBlock.Table
        assertEquals(listOf("Classe", "Moyenne", "Statut"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("2BAC SVT-1", "15/20", "Réussi"), table.rows[0])
        assertEquals(listOf("2BAC SVT-2", "9/20", ""), table.rows[1])

        assertTrue(blocks[5] is AiMarkdownBlock.Paragraph)
        assertEquals("Paragraphe de conclusion.", (blocks[5] as AiMarkdownBlock.Paragraph).text)
    }

    @Test
    fun parseMarkdownBlocks_supportsPlainHeadingsTonesCalloutsAndSemicolonTables() {
        val text = """
            1. Synthèse générale de la classe
            Points forts :
            Bonne maîtrise globale des chapitres de métabolisme.
            Difficultés prioritaires :
            Confusion entre mitose et méiose chez plusieurs élèves.
            Remarque importante : Il faut reprendre le vocabulaire scientifique dès la prochaine séance.
            Classe ; Moyenne ; Statut
            2BAC SVT 1 ; 14 sur 20 ; Satisfaisant
            2BAC SVT 2 ; 9 sur 20 ; À renforcer
            📊 Conclusion : Un suivi régulier permettra de progresser rapidement.
        """.trimIndent()

        val blocks = AiAnalysisPdfExporter.parseMarkdownBlocks(text)

        val h1 = blocks[0] as AiMarkdownBlock.Heading
        assertEquals(1, h1.level)
        assertEquals(AiBlockTone.SUMMARY, h1.tone)

        val hPos = blocks[1] as AiMarkdownBlock.Heading
        assertEquals(2, hPos.level)
        assertEquals("Points forts", hPos.text)
        assertEquals(AiBlockTone.POSITIVE, hPos.tone)

        assertTrue(blocks[2] is AiMarkdownBlock.Paragraph)

        val hCrit = blocks[3] as AiMarkdownBlock.Heading
        assertEquals(2, hCrit.level)
        assertEquals(AiBlockTone.CRITICAL, hCrit.tone)

        assertTrue(blocks[4] is AiMarkdownBlock.Paragraph)

        val callout = blocks[5] as AiMarkdownBlock.Callout
        assertEquals("Remarque importante", callout.label)
        assertEquals(AiBlockTone.WARNING, callout.tone)

        val table = blocks[6] as AiMarkdownBlock.Table
        assertEquals(listOf("Classe", "Moyenne", "Statut"), table.headers)
        assertEquals(2, table.rows.size)
        assertEquals(listOf("2BAC SVT 1", "14 sur 20", "Satisfaisant"), table.rows[0])

        val concl = blocks[7] as AiMarkdownBlock.Callout
        assertEquals("Conclusion", concl.label)
        assertEquals(AiBlockTone.SUMMARY, concl.tone)
        assertFalse(concl.text.contains("📊"))
    }
}
