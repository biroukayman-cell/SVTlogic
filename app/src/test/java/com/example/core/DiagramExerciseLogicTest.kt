package com.example.core

import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.QuizQuestion
import com.example.data.model.SvtClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagramExerciseLogicTest {

    @Test
    fun `clampCoord handles out-of-range and non-finite coordinates`() {
        assertEquals(DiagramExerciseLogic.MIN_NORM_COORD, DiagramExerciseLogic.clampCoord(-0.5f), 0.0001f)
        assertEquals(DiagramExerciseLogic.MAX_NORM_COORD, DiagramExerciseLogic.clampCoord(1.8f), 0.0001f)
        assertEquals(0.45f, DiagramExerciseLogic.clampCoord(0.45f), 0.0001f)
        assertEquals(0.5f, DiagramExerciseLogic.clampCoord(Float.NaN), 0.0001f)
        assertEquals(0.5f, DiagramExerciseLogic.clampCoord(Float.POSITIVE_INFINITY), 0.0001f)
    }

    @Test
    fun `sanitizeZones drops blank labels, deduplicates IDs, clamps coords, and enforces max count`() {
        val raw = listOf(
            DiagramTargetZone(id = "z1", label = "  Noyau  ", x = -0.2f, y = 1.5f),
            DiagramTargetZone(id = "  ", label = "", x = 0.5f, y = 0.5f),
            DiagramTargetZone(id = "z1", label = "Mitochondrie", x = 0.6f, y = 0.4f),
            DiagramTargetZone(id = "", label = "Cytoplasme", x = 0.25f, y = 0.75f)
        )

        val cleaned = DiagramExerciseLogic.sanitizeZones(raw, maxZones = 3)
        assertEquals(3, cleaned.size)
        assertEquals("z1", cleaned[0].id)
        assertEquals("Noyau", cleaned[0].label)
        assertEquals(DiagramExerciseLogic.MIN_NORM_COORD, cleaned[0].x, 0.0001f)
        assertEquals(DiagramExerciseLogic.MAX_NORM_COORD, cleaned[0].y, 0.0001f)

        assertEquals("z1_2", cleaned[1].id)
        assertEquals("Mitochondrie", cleaned[1].label)

        assertEquals("z3", cleaned[2].id)
        assertEquals("Cytoplasme", cleaned[2].label)

        val capped = DiagramExerciseLogic.sanitizeZones(
            (1..20).map { DiagramTargetZone(id = "p$it", label = "Zone $it", x = 0.5f, y = 0.5f) }
        )
        assertEquals(DiagramExerciseLogic.MAX_ZONES_PER_DIAGRAM, capped.size)
    }

    @Test
    fun `sanitizeQuestion normalizes diagram questions and falls back to mcq when zones empty`() {
        val validDiagram = QuizQuestion(
            questionText = "  Légender la cellule animale  ",
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            imageUrl = " https://example.com/cell.webp ",
            diagramZones = listOf(
                DiagramTargetZone(id = "z1", label = " Noyau ", x = 0.3f, y = 0.4f),
                DiagramTargetZone(id = "z2", label = " Membrane ", x = 0.8f, y = 0.7f)
            )
        )
        val sanitizedDiagram = DiagramExerciseLogic.sanitizeQuestion(validDiagram)
        assertTrue(sanitizedDiagram.isDiagramQuestion)
        assertEquals(listOf("Noyau", "Membrane"), sanitizedDiagram.options)
        assertEquals(2, sanitizedDiagram.diagramZones.size)

        val emptyZonesDiagram = QuizQuestion(
            questionText = "Schéma vide",
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            options = listOf("A", "B"),
            correctIndex = 5,
            diagramZones = listOf(DiagramTargetZone(id = "z1", label = "   ", x = 0.5f, y = 0.5f))
        )
        val sanitizedFallback = DiagramExerciseLogic.sanitizeQuestion(emptyZonesDiagram)
        assertFalse(sanitizedFallback.isDiagramQuestion)
        assertEquals(QuizQuestion.QUESTION_TYPE_MCQ, sanitizedFallback.questionType)
        assertTrue(sanitizedFallback.diagramZones.isEmpty())
        assertEquals(1, sanitizedFallback.correctIndex)
    }

    @Test
    fun `evaluateDiagramQuestion scores case-insensitively and reports missing zones`() {
        val question = QuizQuestion(
            questionText = "Zone de subduction",
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            diagramZones = listOf(
                DiagramTargetZone(id = "z1", label = "Fosse océanique", x = 0.3f, y = 0.5f),
                DiagramTargetZone(id = "z2", label = "Croûte continentale", x = 0.7f, y = 0.3f),
                DiagramTargetZone(id = "z3", label = "Prisme d'accrétion", x = 0.4f, y = 0.4f)
            )
        )

        val partial = DiagramExerciseLogic.evaluateDiagramQuestion(
            question = question,
            placements = mapOf(
                "z1" to "  fosse océanique ",
                "z2" to "Fosse océanique"
            )
        )
        assertEquals(1, partial.correctCount)
        assertEquals(3, partial.totalCount)
        assertFalse(partial.isFullyCorrect)
        assertTrue(partial.zoneResults[0].isCorrect)
        assertFalse(partial.zoneResults[1].isCorrect)
        assertEquals("Fosse océanique", partial.zoneResults[1].placedLabel)
        assertFalse(partial.zoneResults[2].isCorrect)
        assertEquals("", partial.zoneResults[2].placedLabel)
    }

    @Test
    fun `isQuestionCompleteForNavigation requires all diagram zones filled or an mcq option selected`() {
        val diagramQ = QuizQuestion(
            questionText = "Schéma",
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            diagramZones = listOf(
                DiagramTargetZone(id = "z1", label = "A", x = 0.2f, y = 0.2f),
                DiagramTargetZone(id = "z2", label = "B", x = 0.8f, y = 0.8f)
            )
        )
        assertFalse(
            DiagramExerciseLogic.isQuestionCompleteForNavigation(
                question = diagramQ,
                selectedOptionIndex = -1,
                diagramPlacements = mapOf("z1" to "A")
            )
        )
        assertTrue(
            DiagramExerciseLogic.isQuestionCompleteForNavigation(
                question = diagramQ,
                selectedOptionIndex = -1,
                diagramPlacements = mapOf("z1" to "A", "z2" to "B")
            )
        )

        val mcqQ = QuizQuestion(
            questionText = "QCM",
            options = listOf("A", "B"),
            correctIndex = 0
        )
        assertFalse(DiagramExerciseLogic.isQuestionCompleteForNavigation(mcqQ, -1, emptyMap()))
        assertTrue(DiagramExerciseLogic.isQuestionCompleteForNavigation(mcqQ, 1, emptyMap()))
    }

    @Test
    fun `findNearestZone snaps within radius and returns null outside radius`() {
        val zones = listOf(
            DiagramTargetZone(id = "z1", label = "Noyau", x = 0.25f, y = 0.25f),
            DiagramTargetZone(id = "z2", label = "Membrane", x = 0.75f, y = 0.75f)
        )

        val nearZ1 = DiagramExerciseLogic.findNearestZone(zones, 0.30f, 0.29f)
        assertNotNull(nearZ1)
        assertEquals("z1", nearZ1?.id)

        val farAway = DiagramExerciseLogic.findNearestZone(zones, 0.50f, 0.50f)
        assertNull(farAway)
    }

    @Test
    fun `buildShuffledLabelBank is deterministic for a given seed and preserves duplicate labels`() {
        val zones = listOf(
            DiagramTargetZone(id = "z1", label = "ATP", x = 0.2f, y = 0.2f),
            DiagramTargetZone(id = "z2", label = "Mitochondrie", x = 0.5f, y = 0.5f),
            DiagramTargetZone(id = "z3", label = "Pyruvate", x = 0.8f, y = 0.8f),
            DiagramTargetZone(id = "z4", label = "ATP", x = 0.3f, y = 0.7f)
        )

        val first = DiagramExerciseLogic.buildShuffledLabelBank(zones, seed = "quiz1_0")
        val second = DiagramExerciseLogic.buildShuffledLabelBank(zones, seed = "quiz1_0")
        assertEquals(first, second)
        assertEquals(setOf("ATP", "Mitochondrie", "Pyruvate"), first.toSet())
        assertEquals(4, first.size)
        assertEquals(2, first.count { it == "ATP" })
    }

    @Test
    fun `computeAttemptScoring computes weighted scores for mixed mcq and diagram exercises`() {
        val questions = listOf(
            QuizQuestion(
                questionText = "Où se déroule la glycolyse ?",
                options = listOf("Hyaloplasme", "Mitochondrie"),
                correctIndex = 0
            ),
            QuizQuestion(
                questionText = "Légender la mitochondrie",
                questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                diagramZones = listOf(
                    DiagramTargetZone(id = "z1", label = "Crête", x = 0.3f, y = 0.4f),
                    DiagramTargetZone(id = "z2", label = "Matrice", x = 0.6f, y = 0.5f),
                    DiagramTargetZone(id = "z3", label = "Membrane externe", x = 0.8f, y = 0.2f)
                )
            )
        )

        val result = DiagramExerciseLogic.computeAttemptScoring(
            questions = questions,
            selectedAnswers = listOf(0, -1),
            perQuestionSeconds = listOf(12L, 35L),
            diagramAnswers = mapOf(
                1 to mapOf(
                    "z1" to "Crête",
                    "z2" to "Crête",
                    "z3" to "Membrane externe"
                )
            )
        )

        // 1 MCQ point + 2/3 diagram points = 3.0 / 4.0
        assertEquals(3.0, result.score, 0.001)
        assertEquals(4.0, result.maxScore, 0.001)
        assertEquals(2, result.answers.size)
        assertTrue(result.answers[0].isCorrect)
        assertFalse(result.answers[1].isCorrect)
        assertEquals("Crête", result.answers[1].zonePlacements["z1"])

        val breakdown = DiagramExerciseLogic.analyzeQuizTypes(questions)
        assertEquals(1, breakdown.mcqCount)
        assertEquals(1, breakdown.diagramCount)
        assertEquals(3, breakdown.totalDiagramZones)
    }

    @Test
    fun `buildQuizFrequentErrorsInput reports missed diagram zone mistakes`() {
        val diagramQuiz = Quiz(
            id = "qz_diag",
            classId = "c1",
            teacherId = "t1",
            title = "Coupe géologique",
            chapterSvt = "Géologie",
            questions = listOf(
                QuizQuestion(
                    questionText = "Identifier les structures",
                    questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                    diagramZones = listOf(
                        DiagramTargetZone(id = "z1", label = "Faille inverse", x = 0.3f, y = 0.4f),
                        DiagramTargetZone(id = "z2", label = "Pli", x = 0.7f, y = 0.6f)
                    )
                )
            )
        )
        val attempts = listOf(
            QuizAttempt(
                id = "att1",
                quizId = "qz_diag",
                classId = "c1",
                studentId = "s1",
                studentName = "Salma",
                score = 1.0,
                maxScore = 2.0,
                totalDurationSeconds = 40L,
                answers = listOf(
                    QuestionAnswerRecord(
                        questionIndex = 0,
                        selectedIndex = -1,
                        isCorrect = false,
                        timeSpentSeconds = 40L,
                        zonePlacements = mapOf("z1" to "Pli", "z2" to "Pli")
                    )
                )
            )
        )

        val summary = TeacherAnalyticsLogic.buildQuizFrequentErrorsInput(
            quiz = diagramQuiz,
            svtClass = SvtClass(id = "c1", teacherId = "t1", name = "2BAC SVT 1", level = "2BAC"),
            attempts = attempts
        )

        assertEquals(1, summary.questionErrorMetrics.size)
        val metric = summary.questionErrorMetrics.first()
        assertEquals("Faille inverse, Pli", metric.correctOptionText)
        assertEquals(1, metric.incorrectCount)
        assertEquals(100, metric.errorRatePct)
        assertTrue(metric.commonWrongOptions.any { it.optionText == "Faille inverse ← Pli" && it.count == 1 })
    }

    @Test
    fun `json serialization preserves diagram zones and remains backward compatible with legacy mcq json`() {
        val diagramQuestion = QuizQuestion(
            questionText = "Annoter la synapse",
            options = listOf("Vésicule", "Récepteur"),
            correctIndex = 0,
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            diagramZones = listOf(
                DiagramTargetZone(id = "z1", label = "Vésicule", x = 0.25f, y = 0.35f),
                DiagramTargetZone(id = "z2", label = "Récepteur", x = 0.75f, y = 0.65f)
            )
        )
        val encodedQuestion = SupabaseClientProvider.json.encodeToString(QuizQuestion.serializer(), diagramQuestion)
        val decodedQuestion = SupabaseClientProvider.json.decodeFromString(QuizQuestion.serializer(), encodedQuestion)
        assertTrue(decodedQuestion.isDiagramQuestion)
        assertEquals(diagramQuestion.diagramZones, decodedQuestion.diagramZones)

        val legacyMcqJson = """{"questionText":"Question classique","options":["A","B"],"correctIndex":1,"explanation":"B"}"""
        val decodedLegacy = SupabaseClientProvider.json.decodeFromString(QuizQuestion.serializer(), legacyMcqJson)
        assertFalse(decodedLegacy.isDiagramQuestion)
        assertEquals(QuizQuestion.QUESTION_TYPE_MCQ, decodedLegacy.questionType)
        assertTrue(decodedLegacy.diagramZones.isEmpty())

        val answerRecord = QuestionAnswerRecord(
            questionIndex = 0,
            selectedIndex = -1,
            isCorrect = true,
            timeSpentSeconds = 22L,
            zonePlacements = mapOf("z1" to "Vésicule", "z2" to "Récepteur")
        )
        val encodedAnswer = SupabaseClientProvider.json.encodeToString(QuestionAnswerRecord.serializer(), answerRecord)
        val decodedAnswer = SupabaseClientProvider.json.decodeFromString(QuestionAnswerRecord.serializer(), encodedAnswer)
        assertEquals(answerRecord.zonePlacements, decodedAnswer.zonePlacements)

        val legacyAnswerJson = """{"questionIndex":0,"selectedIndex":1,"isCorrect":true,"timeSpentSeconds":10}"""
        val decodedLegacyAnswer = SupabaseClientProvider.json.decodeFromString(QuestionAnswerRecord.serializer(), legacyAnswerJson)
        assertTrue(decodedLegacyAnswer.zonePlacements.isEmpty())
    }

    @Test
    fun `labelsMatch handles NFD vs NFC accents, NBSP, extra spaces, curly apostrophes, and Arabic normalization`() {
        val nfc = "Récepteur d'acétylcholine"
        val nfd = "Re\u0301cepteur\u00A0 d\u2019ace\u0301tylcholine"
        assertTrue(DiagramExerciseLogic.labelsMatch(nfc, nfd))

        val arabicExpected = "الإستجابة المناعية"
        val arabicPlaced = "\u200Fالاستجابة\u200B  المناعِيَّة\u200E"
        assertTrue(DiagramExerciseLogic.labelsMatch(arabicExpected, arabicPlaced))

        assertFalse(DiagramExerciseLogic.labelsMatch("Mitose", "Méiose"))
    }

    @Test
    fun `assignLabelWithMove moves unique labels without duplicating and allows legitimate duplicates`() {
        val uniqueZones = listOf(
            DiagramTargetZone(id = "z1", label = "Noyau", x = 0.2f, y = 0.2f),
            DiagramTargetZone(id = "z2", label = "Membrane", x = 0.8f, y = 0.8f)
        )
        val moved = DiagramExerciseLogic.assignLabelWithMove(
            zones = uniqueZones,
            currentPlacements = mapOf("z1" to "Noyau"),
            targetZoneId = "z2",
            label = "Noyau"
        )
        assertNull(moved["z1"])
        assertEquals("Noyau", moved["z2"])

        val dupZones = listOf(
            DiagramTargetZone(id = "z1", label = "ATP", x = 0.2f, y = 0.2f),
            DiagramTargetZone(id = "z2", label = "ATP", x = 0.8f, y = 0.8f)
        )
        val keptBoth = DiagramExerciseLogic.assignLabelWithMove(
            zones = dupZones,
            currentPlacements = mapOf("z1" to "ATP"),
            targetZoneId = "z2",
            label = "ATP"
        )
        assertEquals("ATP", keptBoth["z1"])
        assertEquals("ATP", keptBoth["z2"])
    }

    @Test
    fun `evaluateDiagramQuestion supports legacy index keys and isAnswerRecordCorrect overrides stale flags`() {
        val q = QuizQuestion(
            questionText = "Cellule",
            questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
            diagramZones = listOf(
                DiagramTargetZone(id = "z1", label = "Noyau", x = 0.2f, y = 0.2f),
                DiagramTargetZone(id = "z2", label = "Cytoplasme", x = 0.8f, y = 0.8f)
            )
        )
        val legacyEval = DiagramExerciseLogic.evaluateDiagramQuestion(
            question = q,
            placements = mapOf("0" to "Noyau", "1" to "Cytoplasme")
        )
        assertTrue(legacyEval.isFullyCorrect)

        val staleRecord = QuestionAnswerRecord(
            questionIndex = 0,
            selectedIndex = -1,
            isCorrect = false,
            zonePlacements = mapOf("z1" to "noyau", "Z2" to "cytoplasme")
        )
        assertTrue(DiagramExerciseLogic.isAnswerRecordCorrect(q, staleRecord))

        val (effectiveScore, effectiveMax) = DiagramExerciseLogic.resolveEffectiveScore(
            questions = listOf(q),
            answers = listOf(staleRecord),
            fallbackScore = 0.0,
            fallbackMaxScore = 2.0
        )
        assertEquals(2.0, effectiveScore, 0.001)
        assertEquals(2.0, effectiveMax, 0.001)
    }
}
