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
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT) au Maroc.
                Analyse de façon rigoureuse et bienveillante les résultats complets de la classe ci-dessous et rédige un rapport en français clair, structuré, concret et prêt à être intégré dans un document PDF professionnel.

                Consignes strictes de présentation et de rédaction :
                N'utilise aucun symbole décoratif ni code de mise en forme : aucun dièse, aucun astérisque, aucun trait de soulignement répété, aucune flèche, aucune coche, aucune croix, aucun émoji et aucune barre verticale.
                Remplace chaque abréviation ou symbole mathématique par des termes pédagogiques concrets et complets (par exemple écrire supérieur ou égal à 50 pour cent, inférieur à 50 pour cent, bonnes réponses, réponses erronées, points d'écart, secondes, moyenne de la classe).
                Sépare clairement chaque partie par un titre numéroté court sur une ligne dédiée, puis des sous-titres thématiques terminés par deux points (par exemple Points forts :, Difficultés prioritaires :, Recommandations concrètes :, Remarque importante :, Objectif cible :, Conclusion :).
                Présente les synthèses chiffrées comparatives sous forme de tableaux propres séparés par des points-virgules sur une ligne par entrée, ou en paragraphes courts et aérés de deux à quatre phrases maximum.

                Structure obligatoire du rapport :
                1. Synthèse générale et niveau global de la classe
                Résume la situation de la classe, la dynamique de participation et la relation éventuelle entre la consultation des vidéos de cours et la réussite aux évaluations.
                2. Analyse statistique descriptive
                Commente la moyenne, la médiane, l'écart-type (en précisant si la classe est homogène ou hétérogène), la note la plus basse, la note la plus élevée, le taux de participation, le taux de réussite à partir de 50 pour cent et la répartition exacte par tranches de maîtrise.
                3. Étude nominative par groupe de niveau
                Classe explicitement les élèves en utilisant leurs noms exacts fournis dans les données :
                Groupe de maîtrise satisfaisante (70 pour cent et plus) :
                Groupe intermédiaire à consolider (de 50 à 69 pour cent) :
                Groupe prioritaire à accompagner (moins de 50 pour cent) :
                Élèves sans copie enregistrée :
                4. Points forts et notions bien acquises
                Identifie les chapitres et les questions maîtrisés et explique comment valoriser ces acquis.
                5. Difficultés majeures et lacunes prioritaires
                Identifie les notions et questions les plus échouées, analyse les causes probables (vocabulaire scientifique, raisonnement, lecture de schéma, méthode de réponse) et hiérarchise les priorités.
                6. Plan de remédiation différencié sur deux semaines
                Propose des actions concrètes et adaptées à chaque groupe d'élèves (type d'exercice SVT, schéma à légender, travail en binôme, révision ciblée, durée recommandée en séance).
                7. Objectifs mesurables et suivi pédagogique
                Fixe deux ou trois objectifs chiffrés réalistes pour la prochaine évaluation et précise comment suivre les progrès des élèves en difficulté et des élèves inactifs.
                8. Conclusion pédagogique et message d'encouragement
                Termine par un bilan court et constructif soulignant les leviers d'amélioration.

                Appuie-toi strictement sur les données chiffrées et les noms d'élèves fournis ci-dessous, sans jamais inventer de résultat ni de nom.
            """.trimIndent()

            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT) بالمغرب.
                حلّل النتائج الشاملة للقسم أدناه بدقة وبأسلوب تربوي واضح ومنظم باللغة العربية الفصحى، جاهز للإدراج المباشر في تقرير PDF احترافي.

                تعليمات صارمة للعرض والصياغة:
                لا تستخدم أي رموز تزيينية أو علامات تنسيق مثل الرموز التعبيرية أو النجوم أو علامات المربع أو الأسهم أو علامات الصح والخطأ أو الخطوط العمودية.
                استبدل كل رمز أو اختصار بمصطلحات تربوية واضحة وكاملة مثل: 50 بالمائة أو أكثر، أقل من 50 بالمائة، إجابات صحيحة، إجابات خاطئة، معدل القسم، نقطة انحراف، ثوانٍ.
                افصل بين الفقرات بعناوين مرقمة واضحة في سطر مستقل، وعناوين فرعية تنتهي بنقطتين مثل: نقاط القوة:، الصعوبات ذات الأولوية:، توصيات عملية:، ملاحظة مهمة:، الهدف المنتظر:، الخلاصة:.
                اجعل الفقرات قصيرة ومريحة للقراءة (من جملتين إلى أربع جمل).

                الهيكلة المطلوبة للتقرير:
                1. ملخص عام لمستوى القسم ونسبة المشاركة
                2. دراسة إحصائية وصفية تشمل المعدل والوسيط والانحراف المعياري ومدى تجانس القسم وأدنى وأعلى نقطة ونسبة المشاركة ونسبة النجاح وتوزيع مستويات التمكن
                3. دراسة إحصائية اسمية بأسماء التلاميذ المصنفين ضمن مجموعات الأداء (مجموعة التمكن الجيد، المجموعة المتوسطة، مجموعة الدعم الأولوي، التلاميذ الذين لم يشاركوا)
                4. نقاط القوة والمفاهيم المكتسبة بشكل جيد
                5. الثغرات الرئيسية والأسئلة الأكثر تعثراً مع تحليل الأسباب المحتملة
                6. خطة معالجة تربوية مفصلة ومفرقة لمدة أسبوعين حسب كل مجموعة من التلاميذ
                7. أهداف قابلة للقياس وتوصيات لتتبع التقدم في التقويم القادم
                8. خلاصة تربوية ختامية محفزة

                اعتمد حصرياً على المعطيات الرقمية وأسماء التلاميذ المقدمة أدناه دون اختراع أي نتيجة.
            """.trimIndent()

            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Carefully analyze the complete class performance data below and write a clear, concrete, well-structured report in English ready to be placed inside a professional PDF report.

                Strict formatting and wording rules:
                Do not use decorative symbols or formatting codes: no hashtags, no asterisks, no repeated underscores, no arrows, no checkmarks, no crosses, no emojis, and no vertical pipe characters.
                Replace every abbreviation or mathematical symbol with concrete, full pedagogical words (for example write 50 percent or higher, below 50 percent, correct answers, incorrect answers, deviation points, seconds, class average).
                Separate every part with a clear numbered heading on its own line, followed by thematic subheadings ending with a colon (for example Strengths:, Priority gaps:, Actionable recommendations:, Important note:, Target objective:, Conclusion:).
                Keep paragraphs short and readable (two to four sentences each), or format compact comparison tables using semicolons with one entry per line.

                Required report structure:
                1. Overall summary and class participation
                2. Descriptive statistical analysis (mean, median, standard deviation and class homogeneity, lowest and highest scores, participation rate, pass rate at 50 percent or higher, and exact mastery bands)
                3. Nominative breakdown with exact student names across groups:
                High mastery group (70 percent or higher):
                Consolidation group (50 to 69 percent):
                Priority support group (below 50 percent):
                Students with no submitted attempt:
                4. Strengths and solidly acquired concepts
                5. Major difficulties and priority learning gaps with likely root causes
                6. Two-week differentiated remediation plan tailored to each student group
                7. Measurable goals and monitoring plan for the next assessment
                8. Encouraging pedagogical conclusion

                Rely strictly on the provided metrics and student names below, without inventing any scores or names.
            """.trimIndent()
        }

        return buildString {
            appendLine(headerInstruction)
            appendLine()
            appendLine(formatSingleClassBlock(input, language))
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
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT) au Maroc.
                Voici les résultats complets de l'ensemble de mes classes (${inputs.size} classes).
                Rédige une analyse comparative et opérationnelle en français clair, structuré, concret et prêt à être inséré dans un rapport PDF lisible et attractif.

                Consignes strictes de présentation et de rédaction :
                N'utilise aucun symbole décoratif ni code de mise en forme : aucun dièse, aucun astérisque, aucun trait de soulignement répété, aucune flèche, aucune coche, aucune croix, aucun émoji et aucune barre verticale.
                Remplace chaque abréviation ou symbole mathématique par des termes pédagogiques concrets et complets (par exemple écrire supérieur ou égal à 50 pour cent, inférieur à 50 pour cent, bonnes réponses, réponses erronées, points d'écart, moyenne générale).
                Utilise des titres numérotés clairs sur une ligne dédiée, puis des sous-titres thématiques terminés par deux points (par exemple Points forts :, Difficultés prioritaires :, Comparaison des classes :, Remédiation recommandée :, Remarque importante :, Objectif cible :, Conclusion :).
                Rédige des paragraphes courts, aérés et bien différenciés. Si tu proposes un tableau comparatif, utilise des colonnes séparées par des points-virgules sur une ligne par classe ou par notion.

                Structure obligatoire du rapport :
                1. Bilan global inter-classes et vue d'ensemble
                Résume la performance générale, l'engagement des élèves, les écarts entre classes et le lien avec l'utilisation des ressources de cours.
                2. Étude comparative des classes
                Compare les moyennes, médianes, écarts-types, taux de participation et taux de réussite de chaque classe, puis classe les priorités d'intervention.
                3. Analyse détaillée et nominative pour chaque classe
                Pour chaque classe, présente une étude statistique nominative avec les noms des élèves (groupe de maîtrise satisfaisante, groupe intermédiaire à consolider, groupe prioritaire en difficulté et élèves sans copie), ses points forts et ses lacunes prioritaires.
                4. Notions et compétences transversales à retravailler
                Regroupe les chapitres et les questions qui posent problème dans plusieurs classes afin d'adapter la progression annuelle.
                5. Plan de remédiation différencié et priorisé sur deux semaines
                Propose un programme concret de soutien par classe et par groupe de besoin (objectifs, type d'exercice SVT, schéma interactif ou travail guidé, durée en séance).
                6. Objectifs chiffrés et indicateurs de suivi
                Fixe des objectifs réalistes de progression pour le prochain cycle de QCM et précise les actions pour réengager les élèves inactifs.
                7. Conclusion pédagogique globale
                Termine par une synthèse positive et motivante.

                Appuie-toi strictement sur les données chiffrées et les noms d'élèves fournis ci-dessous, sans jamais inventer de résultat ni de nom.
            """.trimIndent()

            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT) بالمغرب.
                إليك النتائج المفصلة لجميع أقسامي (${inputs.size} أقسام).
                اكتب باللغة العربية الفصحى التربوية تحليلاً مقارناً وعملياً منظماً وجاهزاً للإدراج في تقرير PDF واضح ومقروء.

                تعليمات صارمة للعرض والصياغة:
                لا تستخدم أي رموز تزيينية أو علامات تنسيق مثل الرموز التعبيرية أو النجوم أو علامات المربع أو الأسهم أو علامات الصح والخطأ أو الخطوط العمودية.
                استبدل كل رمز أو اختصار بمصطلحات تربوية كاملة وواضحة مثل: 50 بالمائة أو أكثر، أقل من 50 بالمائة، إجابات صحيحة، إجابات خاطئة، المعدل العام، نقطة انحراف.
                استخدم عناوين مرقمة واضحة في سطر مستقل وعناوين فرعية تنتهي بنقطتين مثل: نقاط القوة:، الصعوبات ذات الأولوية:، مقارنة الأقسام:، توصيات المعالجة:، ملاحظة مهمة:، الخلاصة:.

                الهيكلة المطلوبة للتقرير:
                1. ملخص شامل للأقسام ونسبة المشاركة العامة
                2. مقارنة إحصائية بين الأقسام تشمل المعدل والوسيط والانحراف المعياري والمشاركة والفوارق وترتيب الأولويات
                3. تحليل مفصل واسمي لكل قسم بأسماء التلاميذ حسب مجموعات الأداء ونقاط القوة والثغرات ذات الأولوية
                4. المفاهيم المشتركة التي تحتاج إلى تعزيز عبر أكثر من قسم
                5. خطة معالجة تربوية مفصلة لمدة أسبوعين مرتبة حسب الأولوية لكل قسم ولكل مجموعة
                6. أهداف قابلة للقياس وتوصيات لإعادة إشراك التلاميذ غير المشاركين
                7. خلاصة تربوية ختامية

                اعتمد حصرياً على المعطيات الرقمية وأسماء التلاميذ المقدمة أدناه.
            """.trimIndent()

            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Below are the complete results for all of my classes (${inputs.size} classes).
                Write a comparative, actionable analysis in English that is concrete, well-structured, and ready for a readable professional PDF report.

                Strict formatting and wording rules:
                Do not use decorative symbols or formatting codes: no hashtags, no asterisks, no repeated underscores, no arrows, no checkmarks, no crosses, no emojis, and no vertical pipe characters.
                Replace every abbreviation or mathematical symbol with concrete, full pedagogical words (such as 50 percent or higher, below 50 percent, correct answers, incorrect answers, deviation points, overall average).
                Use clear numbered headings on separate lines, followed by thematic subheadings ending with a colon (such as Strengths:, Priority gaps:, Class comparison:, Remediation plan:, Important note:, Target objective:, Conclusion:).
                Write short, distinct paragraphs. For comparison tables, separate columns with semicolons on one line per row.

                Required report structure:
                1. Global summary across all classes and overall engagement
                2. Comparative statistical study across classes (mean, median, standard deviation, participation, and intervention priorities)
                3. Detailed nominative analysis for each class with exact student names (high mastery, consolidation, priority support, and inactive students), strengths, and key gaps
                4. Cross-class topics and skills requiring reinforcement
                5. Prioritized two-week differentiated remediation plan per class and student group
                6. Measurable targets and follow-up indicators for the next assessment cycle
                7. Encouraging overall pedagogical conclusion

                Rely strictly on the provided metrics and student names below.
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
            when (language) {
                AppLanguage.FR -> {
                    appendLine("RÉSUMÉ GLOBAL (${inputs.size} classes) :")
                    appendLine("Effectif total suivi : $totalStudents élèves, dont $activeStudents élèves actifs sur les QCM.")
                    appendLine("Moyenne QCM inter-classes : $avgAcrossClasses pour cent.")
                    appendLine("Bilan des réponses aux questions : $totalOk bonnes réponses et $totalKo réponses erronées, soit $globalQRate pour cent de réussite.")
                }
                AppLanguage.AR -> {
                    appendLine("الملخص العام (${inputs.size} أقسام):")
                    appendLine("مجموع التلاميذ المتابعين: $totalStudents تلميذاً، منهم $activeStudents مشاركاً في الروائز.")
                    appendLine("المعدل العام بين الأقسام: $avgAcrossClasses بالمائة.")
                    appendLine("حصيلة الإجابات: $totalOk إجابات صحيحة و$totalKo إجابات خاطئة، بنسبة نجاح $globalQRate بالمائة.")
                }
                AppLanguage.EN -> {
                    appendLine("GLOBAL SUMMARY (${inputs.size} classes):")
                    appendLine("Total tracked students: $totalStudents students, including $activeStudents active on quizzes.")
                    appendLine("Cross-class quiz average: $avgAcrossClasses percent.")
                    appendLine("Question answer totals: $totalOk correct answers and $totalKo incorrect answers, representing $globalQRate percent accuracy.")
                }
            }
            appendLine()
            inputs.forEachIndexed { idx, input ->
                when (language) {
                    AppLanguage.FR -> appendLine("CLASSE ${idx + 1} SUR ${inputs.size} :")
                    AppLanguage.AR -> appendLine("القسم ${idx + 1} من ${inputs.size}:")
                    AppLanguage.EN -> appendLine("CLASS ${idx + 1} OF ${inputs.size}:")
                }
                appendLine(formatSingleClassBlock(input, language))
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
                Tu es un conseiller pédagogique expert en Sciences de la Vie et de la Terre (SVT) au Maroc.
                Analyse les résultats question par question et élève par élève de ce QCM et rédige en français une synthèse claire, structurée et sans symboles décoratifs comprenant :
                N'utilise aucun dièse, aucun astérisque, aucune flèche, aucune coche, aucune croix, aucun émoji ni barre verticale. Emploie des termes pédagogiques concrets et complets.
                1. Étude statistique des scores du QCM (moyenne, médiane, écart-type, score minimal, score maximal et taux de réussite supérieur ou égal à 50 pour cent).
                2. Étude statistique nominative avec les noms des élèves (élèves maîtrisant le chapitre, élèves à consolider et élèves à accompagner en priorité).
                3. Analyse des erreurs les plus fréquentes (questions et mauvais choix récurrents) avec explication scientifique des confusions probables.
                4. Pistes de remédiation et d'explication différenciées pour la prochaine séance en classe.
                5. Objectif concret pour la prochaine évaluation et conclusion pédagogique.
                Appuie-toi strictement sur les données et noms d'élèves fournis ci-dessous.
            """.trimIndent()

            AppLanguage.AR -> """
                أنت مستشار تربوي خبير في علوم الحياة والأرض (SVT) بالمغرب.
                حلّل نتائج هذا الاختبار سؤالاً بسؤال وتلميذاً بتلميذ واكتب باللغة العربية الفصحى التربوية ملخصاً منظماً بدون رموز تزيينية يتضمن:
                1. دراسة إحصائية لنتائج الاختبار (المعدل، الوسيط، الانحراف المعياري، أدنى وأعلى نقطة، ونسبة النجاح).
                2. دراسة إحصائية اسمية بأسماء التلاميذ (تصنيف التلاميذ حسب التمكن وتحديد المتعثرين للدعم الموجه).
                3. الأخطاء الأكثر شيوعاً والأسباب العلمية أو الالتباسات المحتملة وراءها.
                4. سبل معالجة وشروحاً موجهة للحصة القادمة.
                5. هدفاً عملياً للتقويم القادم وخلاصة تربوية.
                اعتمد حصرياً على المعطيات وأسماء التلاميذ المقدمة أدناه.
            """.trimIndent()

            AppLanguage.EN -> """
                You are an expert Life and Earth Sciences (SVT) pedagogical advisor.
                Analyze the question-by-question and student-by-student results of this quiz and write a structured synthesis in English without decorative symbols or formatting codes:
                Do not use hashtags, asterisks, arrows, checkmarks, crosses, emojis, or vertical pipe characters. Use concrete, full pedagogical terms.
                1. Statistical summary of quiz scores (mean, median, standard deviation, lowest and highest scores, and pass rate at 50 percent or higher).
                2. Nominative statistical breakdown with student names (mastery, consolidation, and priority support groups).
                3. Most frequent student errors (specific questions and recurring wrong choices) with likely scientific misconceptions.
                4. Targeted remediation and differentiated review explanations for the next lesson.
                5. Concrete goal for the next assessment and pedagogical conclusion.
                Rely strictly on the metrics and student names provided below.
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
            appendLine("QCM analysé : ${input.quizTitle}")
            appendLine("Classe : ${input.className.ifBlank { "Classe SVT" }}, niveau ${input.level.ifBlank { "SVT" }}")
            appendLine("Chapitre SVT : ${input.chapterSvt.ifBlank { "SVT général" }}")
            appendLine("Nombre de questions : ${input.totalQuestions}")
            appendLine("Nombre de copies enregistrées : ${input.attemptsCount}")
            appendLine("Moyenne du QCM : ${input.averagePct} pour cent. Taux d'erreur global : $errorRatePct pour cent (${input.totalSucceededAnswers} bonnes réponses et ${input.totalFailedAnswers} réponses erronées).")
            appendLine("Durée moyenne de passation : ${input.averageDurationSeconds} secondes.")
            if (scoreStats != null) {
                appendLine(
                    "Statistiques des notes (${scoreStats.count} élèves) : moyenne ${scoreStats.meanPct} pour cent, médiane ${scoreStats.medianPct} pour cent, score minimal ${scoreStats.minPct} pour cent, score maximal ${scoreStats.maxPct} pour cent, écart-type ${scoreStats.stdDevPct} points, taux de réussite à partir de 50 pour cent égal à ${scoreStats.passRatePct} pour cent."
                )
            }
            if (input.studentResults.isNotEmpty()) {
                appendLine()
                appendLine("Résultats nominatifs par élève :")
                input.studentResults.forEach { st ->
                    appendLine(
                        "${st.studentName} : score de ${st.percentage} pour cent, ${st.succeededAnswers} bonnes réponses et ${st.failedAnswers} réponses erronées, durée ${st.durationSeconds} secondes."
                    )
                }
            }
            appendLine()
            appendLine("Détail par question, trié de la plus difficile à la mieux réussie :")
            if (input.questionErrorMetrics.isEmpty()) {
                appendLine("Aucune donnée question par question disponible.")
            } else {
                input.questionErrorMetrics.forEach { q ->
                    val wrongSummary = if (q.commonWrongOptions.isEmpty()) {
                        "aucune erreur signalée"
                    } else {
                        q.commonWrongOptions.take(3).joinToString(", ") { opt ->
                            "${opt.optionText} (choisie ${opt.count} fois)"
                        }
                    }
                    appendLine(
                        "Question ${q.questionNumber} : taux d'erreur de ${q.errorRatePct} pour cent (${q.incorrectCount} réponses fausses sur ${q.totalResponses} réponses, temps moyen ${q.avgTimeSpentSeconds} secondes). Énoncé : ${q.questionText}"
                    )
                    appendLine("Réponse attendue : ${q.correctOptionText}")
                    appendLine("Choix erronés les plus fréquents : $wrongSummary")
                    if (q.explanation.isNotBlank()) {
                        appendLine("Notion scientifique attendue : ${q.explanation}")
                    }
                }
            }
        }.trim()
    }

    private fun formatSingleClassBlock(
        input: ClassAiAnalysisInput,
        language: AppLanguage = AppLanguage.FR
    ): String = buildString {
        val yearLabel = input.academicYear.ifBlank { "non précisée" }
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

        appendLine("Nom de la classe : ${input.className}. Niveau : $levelLabel. Année scolaire : $yearLabel.")
        appendLine("Effectif suivi : ${input.totalStudentsCount} élèves (${input.activeQcmStudentsCount} élèves actifs sur les QCM, ${input.inactiveStudentsCount} élèves sans copie enregistrée, taux de participation de $participationPct pour cent).")
        appendLine("Moyenne générale QCM de la classe : ${input.classAveragePct} pour cent.")
        if (stats != null) {
            appendLine(
                "Indicateurs statistiques (${stats.count} élèves actifs) : moyenne ${stats.meanPct} pour cent, médiane ${stats.medianPct} pour cent, note minimale ${stats.minPct} pour cent, note maximale ${stats.maxPct} pour cent, écart-type ${stats.stdDevPct} points, taux de réussite à partir de 50 pour cent égal à ${stats.passRatePct} pour cent."
            )
        }
        appendLine("Bilan des questions traitées : ${input.totalSucceededQuestions} bonnes réponses et ${input.totalFailedQuestions} réponses erronées, soit ${input.questionSuccessRatePct} pour cent de réussite.")
        appendLine("Répartition par tranche de maîtrise : maîtrise satisfaisante (70 pour cent et plus) : ${input.strongStudentsCount} élèves, maîtrise intermédiaire (de 50 à 69 pour cent) : ${input.averageStudentsCount} élèves, besoin de renforcement (moins de 50 pour cent) : ${input.strugglingStudentsCount} élèves.")
        appendLine("Ressources pédagogiques publiées : ${input.totalResourcesCount} documents ou vidéos. Taux moyen de visionnage des vidéos : ${input.videoCompletionRatePct} pour cent.")

        if (input.studentMetrics.isNotEmpty()) {
            appendLine()
            appendLine("Résultats nominatifs des élèves (${input.studentMetrics.size} élèves) :")
            input.studentMetrics.forEach { st ->
                val idTag = if (st.massarNumber.isNotBlank()) " (code Massar ${st.massarNumber})" else ""
                if (st.quizzesTakenCount > 0) {
                    val qRate = if (st.totalQuestionsAnswered > 0) {
                        ((st.succeededQuestions.toDouble() / st.totalQuestionsAnswered.toDouble()) * 100.0)
                            .roundToInt()
                            .coerceIn(0, 100)
                    } else 0
                    val tier = when {
                        st.overallPercentage >= 70 -> "maîtrise satisfaisante"
                        st.overallPercentage >= 50 -> "maîtrise intermédiaire"
                        else -> "renforcement prioritaire"
                    }
                    appendLine(
                        "${st.studentName}$idTag : moyenne ${st.overallPercentage} pour cent ($tier), ${st.quizzesTakenCount} QCM réalisés sur ${st.totalClassQuizzesCount}, ${st.succeededQuestions} bonnes réponses et ${st.failedQuestions} réponses erronées ($qRate pour cent de réussite aux questions)."
                    )
                } else {
                    appendLine(
                        "${st.studentName}$idTag : aucune copie soumise (0 QCM réalisé sur ${st.totalClassQuizzesCount})."
                    )
                }
            }
        }

        appendLine()
        appendLine("Résultats par QCM et par chapitre :")
        if (input.quizMetrics.isEmpty()) {
            appendLine("Aucun QCM publié pour cette classe.")
        } else {
            input.quizMetrics.forEach { q ->
                val ch = q.chapterSvt.ifBlank { "SVT général" }
                appendLine("QCM ${q.quizTitle} (chapitre $ch) : ${q.attemptsCount} copies, moyenne ${q.averagePct} pour cent, ${q.succeededQuestions} bonnes réponses et ${q.failedQuestions} réponses erronées.")
            }
        }
        appendLine()
        appendLine("Questions les mieux maîtrisées :")
        if (input.strongestQuestions.isEmpty()) {
            appendLine("Aucune donnée enregistrée.")
        } else {
            input.strongestQuestions.forEach { q ->
                val ch = q.chapterSvt.ifBlank { q.quizTitle }
                appendLine("Chapitre $ch : ${q.questionText}. Taux de réussite de ${q.successRatePct} pour cent (${q.succeededCount} bonnes réponses et ${q.failedCount} réponses erronées).")
            }
        }
        appendLine()
        appendLine("Questions les plus échouées :")
        if (input.weakestQuestions.isEmpty()) {
            appendLine("Aucune question échouée enregistrée.")
        } else {
            input.weakestQuestions.forEach { q ->
                val ch = q.chapterSvt.ifBlank { q.quizTitle }
                appendLine("Chapitre $ch : ${q.questionText}. Taux de réussite de ${q.successRatePct} pour cent (${q.succeededCount} bonnes réponses et ${q.failedCount} réponses erronées).")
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
