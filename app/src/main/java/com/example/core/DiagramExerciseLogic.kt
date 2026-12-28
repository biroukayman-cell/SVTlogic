package com.example.core

import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.QuizQuestion
import java.text.Normalizer
import java.util.Locale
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

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val ARABIC_TASHKEEL_REGEX = Regex("[\\u064B-\\u065F\\u0670\\u0640]")
    private val INVISIBLE_FORMAT_REGEX = Regex("[\\u200B-\\u200F\\u202A-\\u202E\\u2060-\\u2069\\uFEFF]")

    fun clampCoord(value: Float): Float {
        if (!value.isFinite()) return 0.5f
        return value.coerceIn(MIN_NORM_COORD, MAX_NORM_COORD)
    }

    fun normalizeLabel(raw: String): String {
        if (raw.isEmpty()) return ""
        val nfc = Normalizer.normalize(raw, Normalizer.Form.NFC)
        val cleaned = nfc
            .replace(INVISIBLE_FORMAT_REGEX, "")
            .replace('\u00A0', ' ')
            .replace('\u202F', ' ')
            .replace('\u2007', ' ')
            .replace('\u2019', '\'')
            .replace('\u2018', '\'')
            .replace('\u02BC', '\'')
            .replace(ARABIC_TASHKEEL_REGEX, "")
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ٱ', 'ا')
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
        return cleaned.lowercase(Locale.ROOT)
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
        val cleanExpected = normalizeLabel(expected)
        val cleanPlaced = normalizeLabel(placed.orEmpty())
        if (cleanExpected.isEmpty() || cleanPlaced.isEmpty()) return false
        return cleanExpected == cleanPlaced
    }

    private fun resolvePlacedLabel(
        zones: List<DiagramTargetZone>,
        zoneIndex: Int,
        zoneId: String,
        placements: Map<String, String>
    ): String {
        if (placements.isEmpty()) return ""
        val exact = placements[zoneId]?.trim()
        if (!exact.isNullOrEmpty()) return exact

        val trimmedId = zoneId.trim()
        val caseInsensitive = placements.entries.firstOrNull { (k, v) ->
            k.trim().equals(trimmedId, ignoreCase = true) && v.isNotBlank()
        }?.value?.trim()
        if (!caseInsensitive.isNullOrEmpty()) return caseInsensitive

        // Legacy fallback ONLY if placements uses numeric index keys and zero real zone IDs match
        val hasAnyRealZoneId = zones.any { z ->
            placements.keys.any { k -> k.trim().equals(z.id.trim(), ignoreCase = true) }
        }
        if (!hasAnyRealZoneId) {
            return placements[zoneIndex.toString()]?.trim().orEmpty()
        }
        return ""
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
        val zoneResults = zones.mapIndexed { idx, zone ->
            val placed = resolvePlacedLabel(zones, idx, zone.id, placements)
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

    fun isAnswerRecordCorrect(
        question: QuizQuestion?,
        record: QuestionAnswerRecord
    ): Boolean {
        return if (question != null && question.isDiagramQuestion) {
            evaluateDiagramQuestion(question, record.zonePlacements).isFullyCorrect
        } else {
            record.isCorrect
        }
    }

    /**
     * Recomputes an attempt's score/maxScore live when the quiz includes diagram questions,
     * ensuring older stored attempts evaluated under stricter rules display the corrected score.
     */
    fun resolveEffectiveScore(
        questions: List<QuizQuestion>?,
        answers: List<QuestionAnswerRecord>,
        fallbackScore: Double,
        fallbackMaxScore: Double
    ): Pair<Double, Double> {
        if (questions.isNullOrEmpty() || answers.isEmpty() || questions.none { it.isDiagramQuestion }) {
            return fallbackScore to fallbackMaxScore
        }
        var totalScore = 0.0
        var totalMaxScore = 0.0
        answers.forEach { rec ->
            val q = questions.getOrNull(rec.questionIndex)
            if (q != null && q.isDiagramQuestion) {
                val eval = evaluateDiagramQuestion(q, rec.zonePlacements)
                totalScore += eval.correctCount.toDouble()
                totalMaxScore += eval.totalCount.coerceAtLeast(1).toDouble()
            } else {
                if (rec.isCorrect) totalScore += 1.0
                totalMaxScore += 1.0
            }
        }
        val safeMax = totalMaxScore.coerceIn(1.0, 1000.0)
        val safeScore = totalScore.coerceIn(0.0, safeMax)
        return safeScore to safeMax
    }

    fun assignLabelWithMove(
        zones: List<DiagramTargetZone>,
        currentPlacements: Map<String, String>,
        targetZoneId: String,
        label: String?
    ): Map<String, String> {
        val updated = currentPlacements.toMutableMap()
        if (label.isNullOrBlank()) {
            updated.remove(targetZoneId)
            return updated
        }
        val targetNorm = normalizeLabel(label)
        val allowedCopies = zones.count { normalizeLabel(it.label) == targetNorm }.coerceAtLeast(1)
        val existingOtherZoneIds = zones
            .map { it.id }
            .filter { zId ->
                zId != targetZoneId && labelsMatch(updated[zId].orEmpty(), label)
            }
        val currentTargetAlreadyMatches = labelsMatch(updated[targetZoneId].orEmpty(), label)
        if (!currentTargetAlreadyMatches && existingOtherZoneIds.size >= allowedCopies) {
            val toFree = existingOtherZoneIds.size - allowedCopies + 1
            existingOtherZoneIds.take(toFree).forEach { updated.remove(it) }
        }
        updated[targetZoneId] = label.trim().take(MAX_LABEL_LENGTH)
        return updated
    }

    fun isQuestionCompleteForNavigation(
        question: QuizQuestion,
        selectedOptionIndex: Int,
        diagramPlacements: Map<String, String>
    ): Boolean {
        return if (question.isDiagramQuestion) {
            question.diagramZones.mapIndexed { idx, zone ->
                resolvePlacedLabel(question.diagramZones, idx, zone.id, diagramPlacements).isNotBlank()
            }.all { it }
        } else {
            selectedOptionIndex != -1
        }
    }

    fun buildShuffledLabelBank(
        zones: List<DiagramTargetZone>,
        seed: String
    ): List<String> {
        val labels = zones.map { it.label.trim() }.filter { it.isNotEmpty() }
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
                    q.diagramZones.forEachIndexed { zIdx, zone ->
                        val placed = resolvePlacedLabel(q.diagramZones, zIdx, zone.id, rawPlacements)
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
