package com.example.core

import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.QuizQuestion
import kotlin.math.hypot

data class DiagramZoneEvaluation(
    val zone: DiagramTargetZone,
    val placedLabel: String,
    val isCorrect: Boolean
)

data class DiagramQuestionEvaluation(
    val correctCount: Int,
    val totalCount: Int,
    val isFullyCorrect: Boolean,
    val zoneResults: List<DiagramZoneEvaluation>
)

data class QuizAttemptComputation(
    val answers: List<QuestionAnswerRecord>,
    val score: Double,
    val maxScore: Double
)

data class QuizTypeBreakdown(
    val mcqCount: Int,
    val diagramCount: Int,
    val totalDiagramZones: Int
)

object DiagramExerciseLogic {
    const val MIN_NORM_COORD = 0.04f
    const val MAX_NORM_COORD = 0.96f
    const val MAX_ZONES_PER_DIAGRAM = 12
    const val MAX_LABEL_LENGTH = 80
    const val DEFAULT_SNAP_RADIUS = 0.14f

    fun clampCoord(value: Float): Float {
        if (!value.isFinite()) return 0.5f
        return value.coerceIn(MIN_NORM_COORD, MAX_NORM_COORD)
    }

    fun sanitizeZones(
        zones: List<DiagramTargetZone>,
        maxZones: Int = MAX_ZONES_PER_DIAGRAM
    ): List<DiagramTargetZone> {
        val seenIds = mutableSetOf<String>()
        return zones
            .asSequence()
            .filter { it.label.trim().isNotEmpty() }
            .take(maxZones)
            .mapIndexed { idx, zone ->
                val rawId = zone.id.trim().ifBlank { "z${idx + 1}" }
                var candidateId = rawId
                var suffix = 2
                while (!seenIds.add(candidateId)) {
                    candidateId = "${rawId}_$suffix"
                    suffix++
                }
                DiagramTargetZone(
                    id = candidateId,
                    label = zone.label.trim().take(MAX_LABEL_LENGTH),
                    x = clampCoord(zone.x),
                    y = clampCoord(zone.y)
                )
            }
            .toList()
    }

    fun sanitizeQuestion(question: QuizQuestion): QuizQuestion {
        val cleanZones = sanitizeZones(question.diagramZones)
        val isDiagram = question.questionType == QuizQuestion.QUESTION_TYPE_DIAGRAM && cleanZones.isNotEmpty()
        return if (isDiagram) {
            question.copy(
                questionText = question.questionText.trim(),
                options = cleanZones.map { it.label },
                correctIndex = 0,
                explanation = question.explanation.trim(),
                imageUrl = question.imageUrl.trim(),
                questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                diagramZones = cleanZones
            )
        } else {
            val cleanOpts = question.options.map { it.trim() }
            question.copy(
                questionText = question.questionText.trim(),
                options = cleanOpts,
                correctIndex = if (cleanOpts.isEmpty()) 0 else question.correctIndex.coerceIn(0, cleanOpts.lastIndex),
                explanation = question.explanation.trim(),
                imageUrl = question.imageUrl.trim(),
                questionType = QuizQuestion.QUESTION_TYPE_MCQ,
                diagramZones = emptyList()
            )
        }
    }

    fun labelsMatch(expected: String, placed: String?): Boolean {
        val cleanExpected = expected.trim()
        val cleanPlaced = placed?.trim().orEmpty()
        if (cleanExpected.isEmpty() || cleanPlaced.isEmpty()) return false
        return cleanExpected.equals(cleanPlaced, ignoreCase = true)
    }

    fun evaluateDiagramQuestion(
        question: QuizQuestion,
        placements: Map<String, String>
    ): DiagramQuestionEvaluation {
        val zones = question.diagramZones
        if (zones.isEmpty()) {
            return DiagramQuestionEvaluation(
                correctCount = 0,
                totalCount = 0,
                isFullyCorrect = false,
                zoneResults = emptyList()
            )
        }
        val zoneResults = zones.map { zone ->
            val placed = placements[zone.id]?.trim().orEmpty()
            val ok = labelsMatch(zone.label, placed)
            DiagramZoneEvaluation(
                zone = zone,
                placedLabel = placed,
                isCorrect = ok
            )
        }
        val correctCount = zoneResults.count { it.isCorrect }
        return DiagramQuestionEvaluation(
            correctCount = correctCount,
            totalCount = zones.size,
            isFullyCorrect = correctCount == zones.size,
            zoneResults = zoneResults
        )
    }

    fun isQuestionCompleteForNavigation(
        question: QuizQuestion,
        selectedOptionIndex: Int,
        diagramPlacements: Map<String, String>
    ): Boolean {
        return if (question.isDiagramQuestion) {
            question.diagramZones.all { zone ->
                !diagramPlacements[zone.id].isNullOrBlank()
            }
        } else {
            selectedOptionIndex != -1
        }
    }

    fun buildShuffledLabelBank(
        zones: List<DiagramTargetZone>,
        seed: String
    ): List<String> {
        val labels = zones.map { it.label.trim() }.filter { it.isNotEmpty() }.distinct()
        if (labels.size <= 1) return labels
        val rnd = java.util.Random(seed.hashCode().toLong())
        return labels.shuffled(rnd)
    }

    fun findNearestZone(
        zones: List<DiagramTargetZone>,
        normX: Float,
        normY: Float,
        maxDistance: Float = DEFAULT_SNAP_RADIUS
    ): DiagramTargetZone? {
        if (zones.isEmpty() || !normX.isFinite() || !normY.isFinite()) return null
        var bestZone: DiagramTargetZone? = null
        var bestDist = maxDistance
        for (zone in zones) {
            val d = hypot(zone.x - normX, zone.y - normY)
            if (d <= bestDist) {
                bestDist = d
                bestZone = zone
            }
        }
        return bestZone
    }

    fun computeAttemptScoring(
        questions: List<QuizQuestion>,
        selectedAnswers: List<Int>,
        perQuestionSeconds: List<Long>,
        diagramAnswers: Map<Int, Map<String, String>> = emptyMap()
    ): QuizAttemptComputation {
        val limitedQuestions = questions.take(20)
        var totalScore = 0.0
        var totalMaxScore = 0.0

        val records = limitedQuestions.mapIndexed { index, q ->
            val timeSpent = perQuestionSeconds.getOrElse(index) { 0L }.coerceAtLeast(0L)
            if (q.isDiagramQuestion) {
                val rawPlacements = diagramAnswers[index].orEmpty()
                val sanitizedPlacements = buildMap {
                    for (zone in q.diagramZones) {
                        val placed = rawPlacements[zone.id]?.trim().orEmpty()
                        if (placed.isNotEmpty()) {
                            put(zone.id, placed.take(MAX_LABEL_LENGTH))
                        }
                    }
                }
                val eval = evaluateDiagramQuestion(q, sanitizedPlacements)
                totalScore += eval.correctCount.toDouble()
                totalMaxScore += eval.totalCount.coerceAtLeast(1).toDouble()
                QuestionAnswerRecord(
                    questionIndex = index,
                    selectedIndex = -1,
                    isCorrect = eval.isFullyCorrect,
                    timeSpentSeconds = timeSpent,
                    zonePlacements = sanitizedPlacements
                )
            } else {
                val selected = selectedAnswers.getOrElse(index) { -1 }
                val isCorrect = selected == q.correctIndex
                if (isCorrect) totalScore += 1.0
                totalMaxScore += 1.0
                QuestionAnswerRecord(
                    questionIndex = index,
                    selectedIndex = selected,
                    isCorrect = isCorrect,
                    timeSpentSeconds = timeSpent
                )
            }
        }

        val safeMax = totalMaxScore.coerceIn(1.0, 1000.0)
        val safeScore = totalScore.coerceIn(0.0, safeMax)
        return QuizAttemptComputation(
            answers = records,
            score = safeScore,
            maxScore = safeMax
        )
    }

    fun analyzeQuizTypes(questions: List<QuizQuestion>): QuizTypeBreakdown {
        val diagramQuestions = questions.filter { it.isDiagramQuestion }
        val mcqCount = questions.size - diagramQuestions.size
        val totalZones = diagramQuestions.sumOf { it.diagramZones.size }
        return QuizTypeBreakdown(
            mcqCount = mcqCount,
            diagramCount = diagramQuestions.size,
            totalDiagramZones = totalZones
        )
    }
}
