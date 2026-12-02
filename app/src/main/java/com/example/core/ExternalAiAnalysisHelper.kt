package com.example.core

import kotlin.math.roundToInt
import kotlin.math.sqrt

object ExternalAiAnalysisHelper {

    fun buildClassAnalysisPrompt(
        input: ClassAiAnalysisInput,
        language: AppLanguage
    ): String {
        val headerInstruction = when (language) {
            AppLanguage.FR -> """
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT).
                Analyse les résultats complets de la classe ci-dessous et rédige en français clair et structuré :
                1. Une synthèse globale du niveau et de la participation de la classe.
                2. Une étude statistique descriptive (moyenne, médiane, écart-type, notes min/max, taux de participation, taux de réussite >=50% et répartition par tranches de niveau).
                3. Une étude statistique nominative avec les noms des élèves (groupes de besoin/niveau en citant explicitement les élèves en réussite, ceux à consolider, les élèves en difficulté prioritaire et les élèves sans participation).
                4. Les points forts et les lacunes principales (chapitres, notions et questions les plus échouées).
                5. Des pistes de remédiation SVT concrètes et différenciées par groupe d'élèves à appliquer en classe.
                (Appuie-toi strictement sur les données chiffrées et les noms d'élèves fournis.)
            """.trimIndent()
            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT).
                حلّل النتائج الشاملة للقسم أدناه واكتب باللغة العربية الفصحى التربوية تقريراً منظماً يتضمن:
                1. ملخصاً عاماً لمستوى القسم ونسبة المشاركة.
                2. دراسة إحصائية وصفية (المعدل، الوسيط، الانحراف المعياري، أدنى وأعلى نقطة، نسبة المشاركة، ونسبة النجاح وتوزيع المستويات).
                3. دراسة إحصائية اسمية بأسماء التلاميذ (تصنيف التلاميذ حسب مجموعات الدعم والتمكن مع ذكر أسماء المتفوقين والمتعثرين والذين لم يشاركوا).
                4. نقاط القوة والثغرات الرئيسية (الدروس والأسئلة التي تكررت فيها الأخطاء).
                5. خطة معالجة تربوية عملية ومفصلة حسب مجموعات التلاميذ داخل الفصل.
                (اعتمد فقط على المعطيات الرقمية وأسماء التلاميذ المقدمة دون اختراع نتائج.)
            """.trimIndent()
            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Analyze the complete class performance data below and provide a clear, structured report in English with:
                1. An overall summary of class level and participation.
                2. A descriptive statistical study (mean, median, standard deviation, min/max scores, participation rate, pass rate >=50%, and performance band distribution).
                3. A nominative statistical breakdown using student names (grouping high achievers, mid-band learners, priority struggling students, and inactive students by name).
                4. Key strengths and learning gaps (most-missed chapters and questions).
                5. Concrete, differentiated SVT classroom remediation actions by student group.
                (Rely strictly on the provided metrics and student names.)
            """.trimIndent()
        }

        return buildString {
            appendLine(headerInstruction)
            appendLine()
            appendLine(formatSingleClassBlock(input))
        }.trim()
    }

    fun buildAllClassesAnalysisPrompt(
        inputs: List<ClassAiAnalysisInput>,
        language: AppLanguage
    ): String {
        if (inputs.size == 1) {
            return buildClassAnalysisPrompt(inputs.first(), language)
        }
        val headerInstruction = when (language) {
            AppLanguage.FR -> """
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT).
                Voici les résultats détaillés de l'ensemble de mes classes (${inputs.size} classes).
                Rédige en français clair et structuré :
                1. Une vue statistique comparative globale entre les classes (moyennes, médianes, écarts-types, participation et écarts de réussite).
                2. Pour chaque classe : une étude statistique nominative avec les noms des élèves (groupes de niveau, élèves en réussite, élèves en difficulté prioritaire et élèves sans copie), ses points forts et ses lacunes prioritaires.
                3. Un plan de remédiation SVT différencié et priorisé par classe et par groupe d'élèves.
                (Appuie-toi strictement sur les données chiffrées et les noms d'élèves fournis.)
            """.trimIndent()
            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT).
                إليك النتائج المفصلة لجميع أقسامي (${inputs.size} أقسام).
                اكتب باللغة العربية الفصحى التربوية تحليلاً منظماً يتضمن:
                1. مقارنة إحصائية شاملة بين الأقسام (المعدل، الوسيط، الانحراف المعياري، المشاركة، والفوارق).
                2. لكل قسم: دراسة إحصائية اسمية بأسماء التلاميذ (تصنيف التلاميذ حسب الأداء والتمكن، نقاط القوة، والثغرات ذات الأولوية).
                3. خطة معالجة تربوية عملية ومرتبة حسب الأولوية لكل قسم ولكل مجموعة من التلاميذ.
                (اعتمد حصرياً على المعطيات وأسماء التلاميذ المقدمة.)
            """.trimIndent()
            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Below are the detailed results for all of my classes (${inputs.size} classes).
                Provide a clear, structured analysis in English covering:
                1. A global statistical comparison across classes (means, medians, standard deviations, participation, and gaps).
                2. For each class: a nominative statistical breakdown with student names (performance tiers, priority struggling students, inactive students), specific strengths, and weak chapters/questions.
                3. A prioritized, differentiated SVT remediation plan tailored to each class and student group.
                (Rely strictly on the provided metrics and student names.)
            """.trimIndent()
        }

        val totalStudents = inputs.sumOf { it.totalStudentsCount }
        val activeStudents = inputs.sumOf { it.activeQcmStudentsCount }
        val totalOk = inputs.sumOf { it.totalSucceededQuestions }
        val totalKo = inputs.sumOf { it.totalFailedQuestions }
        val totalAns = totalOk + totalKo
        val globalQRate = if (totalAns > 0) ((totalOk.toDouble() / totalAns) * 100.0).roundToInt() else 0
        val avgAcrossClasses = if (inputs.isEmpty()) 0 else inputs.map { it.classAveragePct }.average().roundToInt()

        return buildString {
            appendLine(headerInstruction)
            appendLine()
            appendLine("=== RÉSUMÉ GLOBAL (${inputs.size} classes) ===")
            appendLine("- Élèves suivis : $totalStudents (Actifs QCM : $activeStudents)")
            appendLine("- Moyenne QCM inter-classes : $avgAcrossClasses%")
            appendLine("- Réponses aux questions : $totalOk réussies / $totalKo échouées ($globalQRate% réussite)")
            appendLine()
            inputs.forEachIndexed { idx, input ->
                appendLine("=== CLASSE ${idx + 1}/${inputs.size} ===")
                appendLine(formatSingleClassBlock(input))
                appendLine()
            }
        }.trim()
    }

    fun buildQuizFrequentErrorsPrompt(
        input: QuizErrorSummaryInput,
        language: AppLanguage
    ): String {
        val headerInstruction = when (language) {
            AppLanguage.FR -> """
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT).
                Analyse les résultats question par question et élève par élève de ce QCM et rédige en français une synthèse structurée comprenant :
                1. Une étude statistique des scores du QCM (moyenne, médiane, écart-type, notes min/max et taux de réussite >=50%).
                2. Une étude statistique nominative avec les noms des élèves (groupes de réussite, élèves maîtrisant le chapitre et élèves à accompagner en priorité).
                3. Les erreurs les plus fréquentes commises par les élèves (questions et mauvais choix récurrents) et leurs causes scientifiques.
                4. Des pistes de remédiation et d'explication différenciées pour le prochain cours.
                (Appuie-toi strictement sur les données et noms d'élèves fournis ci-dessous.)
            """.trimIndent()
            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT).
                حلّل نتائج هذا الاختبار سؤالاً بسؤال وتلميذاً بتلميذ واكتب باللغة العربية الفصحى التربوية ملخصاً منظماً يتضمن:
                1. دراسة إحصائية لنتائج الاختبار (المعدل، الوسيط، الانحراف المعياري، أدنى وأعلى نقطة، ونسبة النجاح).
                2. دراسة إحصائية اسمية بأسماء التلاميذ (تصنيف التلاميذ حسب التمكن وتحديد المتعثرين للدعم الموجه).
                3. الأخطاء الأكثر شيوعاً والأسباب العلمية أو الالتباسات المحتملة وراءها.
                4. سبل معالجة وشروحاً موجهة للحصة القادمة.
                (اعتمد حصرياً على المعطيات وأسماء التلاميذ المقدمة أدناه.)
            """.trimIndent()
            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Analyze the question-by-question and student-by-student results of this quiz and write a structured synthesis in English covering:
                1. A statistical summary of quiz scores (mean, median, standard deviation, min/max, and pass rate >=50%).
                2. A nominative statistical breakdown with student names (high-performing vs priority support students).
                3. The most frequent student errors (specific questions and recurring wrong choices) and likely misconceptions.
                4. Targeted remediation and differentiated review explanations for the next lesson.
                (Rely strictly on the metrics and student names provided below.)
            """.trimIndent()
        }

        val totalAnswers = input.totalSucceededAnswers + input.totalFailedAnswers
        val errorRatePct = if (totalAnswers > 0) {
            ((input.totalFailedAnswers.toDouble() / totalAnswers.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
        } else 0

        val scoreStats = computeDescriptiveStats(input.studentResults.map { it.percentage })

        return buildString {
            appendLine(headerInstruction)
            appendLine()
            appendLine("QCM : ${input.quizTitle}")
            appendLine("Classe : ${input.className.ifBlank { "Classe SVT" }} (${input.level.ifBlank { "SVT" }})")
            appendLine("Chapitre SVT : ${input.chapterSvt.ifBlank { "SVT général" }}")
            appendLine("Nombre de questions : ${input.totalQuestions}")
            appendLine("Copies enregistrées : ${input.attemptsCount}")
            appendLine("Moyenne du QCM : ${input.averagePct}% • Taux d'erreur global : $errorRatePct% (${input.totalSucceededAnswers} réussies / ${input.totalFailedAnswers} échouées)")
            appendLine("Durée moyenne : ${input.averageDurationSeconds}s")
            if (scoreStats != null) {
                appendLine(
                    "Statistiques des notes (${scoreStats.count} élèves) : Moyenne ${scoreStats.meanPct}% | Médiane ${scoreStats.medianPct}% | Min ${scoreStats.minPct}% | Max ${scoreStats.maxPct}% | Écart-type ${scoreStats.stdDevPct} pts | Taux >=50% : ${scoreStats.passRatePct}%"
                )
            }
            if (input.studentResults.isNotEmpty()) {
                appendLine()
                appendLine("Résultats nominatifs par élève :")
                input.studentResults.forEach { st ->
                    appendLine(
                        "- ${st.studentName} : ${st.percentage}% (${st.succeededAnswers}✓ / ${st.failedAnswers}✗, durée ${st.durationSeconds}s)"
                    )
                }
            }
            appendLine()
            appendLine("Détail par question (trié par taux d'erreur décroissant) :")
            if (input.questionErrorMetrics.isEmpty()) {
                appendLine("- Aucune donnée question par question disponible.")
            } else {
                input.questionErrorMetrics.forEach { q ->
                    val wrongSummary = if (q.commonWrongOptions.isEmpty()) {
                        "aucune erreur"
                    } else {
                        q.commonWrongOptions.take(3).joinToString("; ") { opt ->
                            "\"${opt.optionText}\" (${opt.count}x)"
                        }
                    }
                    appendLine(
                        "- Q${q.questionNumber} (${q.errorRatePct}% d'erreur : ${q.incorrectCount} fausses / ${q.totalResponses} réponses, temps moy. ${q.avgTimeSpentSeconds}s) : \"${q.questionText}\""
                    )
                    appendLine("  • Bonne réponse : \"${q.correctOptionText}\"")
                    appendLine("  • Choix erronés fréquents : $wrongSummary")
                    if (q.explanation.isNotBlank()) {
                        appendLine("  • Notion attendue : ${q.explanation}")
                    }
                }
            }
        }.trim()
    }

    private fun formatSingleClassBlock(input: ClassAiAnalysisInput): String = buildString {
        val yearLabel = input.academicYear.ifBlank { "-" }
        val levelLabel = input.level.ifBlank { "SVT" }
        val participationPct = if (input.totalStudentsCount > 0) {
            ((input.activeQcmStudentsCount.toDouble() / input.totalStudentsCount.toDouble()) * 100.0)
                .roundToInt()
                .coerceIn(0, 100)
        } else 0
        val activeStudentPcts = input.studentMetrics
            .filter { it.quizzesTakenCount > 0 }
            .map { it.overallPercentage }
        val stats = computeDescriptiveStats(activeStudentPcts)

        appendLine("Classe : ${input.className} | Niveau : $levelLabel | Année : $yearLabel")
        appendLine("Effectif suivi : ${input.totalStudentsCount} élève(s) (Actifs QCM : ${input.activeQcmStudentsCount}, Sans copie : ${input.inactiveStudentsCount}, Taux de participation : $participationPct%)")
        appendLine("Moyenne QCM de la classe : ${input.classAveragePct}%")
        if (stats != null) {
            appendLine(
                "Indicateurs statistiques (${stats.count} actifs) : Moyenne ${stats.meanPct}% | Médiane ${stats.medianPct}% | Min ${stats.minPct}% | Max ${stats.maxPct}% | Écart-type ${stats.stdDevPct} pts | Taux de réussite >=50% : ${stats.passRatePct}%"
            )
        }
        appendLine("Questions traitées : ${input.totalSucceededQuestions} réussies / ${input.totalFailedQuestions} échouées (${input.questionSuccessRatePct}% de réussite)")
        appendLine("Répartition des scores : >=70% : ${input.strongStudentsCount} | 50-69% : ${input.averageStudentsCount} | <50% : ${input.strugglingStudentsCount}")
        appendLine("Ressources de cours : ${input.totalResourcesCount} document(s)/vidéo(s) | Complétion vidéo : ${input.videoCompletionRatePct}%")

        if (input.studentMetrics.isNotEmpty()) {
            appendLine()
            appendLine("Étude statistique et résultats nominatifs des élèves (${input.studentMetrics.size} élèves) :")
            input.studentMetrics.forEach { st ->
                val idTag = if (st.massarNumber.isNotBlank()) " (${st.massarNumber})" else ""
                if (st.quizzesTakenCount > 0) {
                    val qRate = if (st.totalQuestionsAnswered > 0) {
                        ((st.succeededQuestions.toDouble() / st.totalQuestionsAnswered.toDouble()) * 100.0)
                            .roundToInt()
                            .coerceIn(0, 100)
                    } else 0
                    appendLine(
                        "- ${st.studentName}$idTag : ${st.overallPercentage}% | ${st.quizzesTakenCount}/${st.totalClassQuizzesCount} QCM | ${st.succeededQuestions}✓ / ${st.failedQuestions}✗ ($qRate% réussite questions)"
                    )
                } else {
                    appendLine(
                        "- ${st.studentName}$idTag : Aucune copie soumise (0/${st.totalClassQuizzesCount} QCM)"
                    )
                }
            }
        }

        appendLine()
        appendLine("Résultats par QCM et chapitre :")
        if (input.quizMetrics.isEmpty()) {
            appendLine("- Aucun QCM publié pour cette classe.")
        } else {
            input.quizMetrics.forEach { q ->
                val ch = q.chapterSvt.ifBlank { "SVT" }
                appendLine("- '${q.quizTitle}' [$ch] : ${q.attemptsCount} copie(s), moyenne ${q.averagePct}%, ${q.succeededQuestions} réussies / ${q.failedQuestions} échouées")
            }
        }
        appendLine()
        appendLine("Questions les mieux maîtrisées :")
        if (input.strongestQuestions.isEmpty()) {
            appendLine("- Aucune donnée enregistrée.")
        } else {
            input.strongestQuestions.forEach { q ->
                val ch = q.chapterSvt.ifBlank { q.quizTitle }
                appendLine("- [$ch] \"${q.questionText}\" -> ${q.successRatePct}% de réussite (${q.succeededCount}✓ / ${q.failedCount}✗)")
            }
        }
        appendLine()
        appendLine("Questions les plus échouées :")
        if (input.weakestQuestions.isEmpty()) {
            appendLine("- Aucune question échouée enregistrée.")
        } else {
            input.weakestQuestions.forEach { q ->
                val ch = q.chapterSvt.ifBlank { q.quizTitle }
                appendLine("- [$ch] \"${q.questionText}\" -> ${q.successRatePct}% de réussite (${q.succeededCount}✓ / ${q.failedCount}✗)")
            }
        }
    }.trim()

    private data class DescriptiveStats(
        val count: Int,
        val meanPct: Int,
        val medianPct: Int,
        val minPct: Int,
        val maxPct: Int,
        val stdDevPct: Int,
        val passRatePct: Int
    )

    private fun computeDescriptiveStats(scores: List<Int>): DescriptiveStats? {
        if (scores.isEmpty()) return null
        val sorted = scores.sorted()
        val count = sorted.size
        val mean = sorted.average()
        val median = if (count % 2 == 1) {
            sorted[count / 2].toDouble()
        } else {
            (sorted[count / 2 - 1] + sorted[count / 2]) / 2.0
        }
        val variance = sorted.sumOf { (it - mean) * (it - mean) } / count.toDouble()
        val stdDev = sqrt(variance)
        val passCount = sorted.count { it >= 50 }
        val passRate = ((passCount.toDouble() / count.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
        return DescriptiveStats(
            count = count,
            meanPct = mean.roundToInt().coerceIn(0, 100),
            medianPct = median.roundToInt().coerceIn(0, 100),
            minPct = sorted.first(),
            maxPct = sorted.last(),
            stdDevPct = stdDev.roundToInt(),
            passRatePct = passRate
        )
    }
}
