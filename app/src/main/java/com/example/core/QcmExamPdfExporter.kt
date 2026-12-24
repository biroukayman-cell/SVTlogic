package com.example.core

import android.content.Context
import java.util.Locale

object QcmExamPdfExporter {

    private val EMERALD_DARK = Triple(12, 92, 62)
    private val EMERALD_BRIGHT = Triple(21, 128, 61)
    private val OCEAN_BLUE = Triple(29, 78, 216)
    private val AMBER_GOLD = Triple(180, 108, 12)
    private val CORAL_RED = Triple(185, 28, 28)
    private val INDIGO_ACCENT = Triple(79, 70, 229)

    fun exportReport(
        context: Context,
        teacherName: String,
        report: QcmExamAnalysisReport
    ): Result<AiPdfDownloadResult> {
        val fileName = AiAnalysisPdfExporter.buildSuggestedFileName(
            prefix = "Analyse_QCM_CC",
            subjectName = when (report.scope) {
                is QcmExamScope.AllClasses -> "Toutes_Classes"
                is QcmExamScope.SingleClass -> report.scope.svtClass.name
            }
        )

        val examLabels = report.selectedExamColumns.joinToString(" • ") { it.label }
        val metaPills = buildList {
            add("Enseignant : ${teacherName.ifBlank { "Prof. SVT" }}")
            add("Périmètre : ${report.scopeLabel}")
            add("Contrôle(s) : ${examLabels.take(48)}")
            if (report.chaptersInput.isNotBlank()) {
                add("Chapitres : ${report.chaptersInput.take(42)}")
            }
            add("Source Excel : ${report.workbookFileName.take(36)}")
            add("100 % local • Quota Firebase préservé")
        }

        val sections = buildSections(report)

        return AiAnalysisPdfExporter.exportToDownloadsAndGetUri(
            context = context,
            fileName = fileName,
            documentTitle = "Analyse pédagogique QCM & Contrôles continus",
            subtitle = "BioTerre SVT — Étude d'impact des QCM préparatoires (réalisés avant le contrôle) et regroupement en 3 catégories",
            sections = sections,
            headerMetaPills = metaPills,
            footerNote = "Rapport local BioTerre SVT • ${report.scopeLabel} • 3 catégories d'élèves"
        )
    }

    private fun buildSections(report: QcmExamAnalysisReport): List<AiPdfSection> {
        val sections = mutableListOf<AiPdfSection>()

        // SECTION 1: Executive KPIs & Context
        val kpis = listOf(
            AiPdfKpiItem(
                label = "Élèves appariés",
                value = "${report.totalMatchedStudents}",
                colorRgb = EMERALD_DARK,
                subtitle = if (report.unmatchedExcelCount > 0) {
                    "${report.unmatchedExcelCount} non apparié(s)"
                } else {
                    "Correspondance complète"
                }
            ),
            AiPdfKpiItem(
                label = "Participation QCM",
                value = "${report.qcmParticipationRatePercent.toInt()}%",
                colorRgb = OCEAN_BLUE,
                subtitle = "${report.qcmParticipantCount}/${report.totalMatchedStudents} actifs avant CC"
            ),
            AiPdfKpiItem(
                label = "Moyenne QCM / CC",
                value = "${fmt(report.averageExamOutOf20)}/20",
                colorRgb = if (report.averageExamOutOf20 >= 12.0) EMERALD_BRIGHT else if (report.averageExamOutOf20 >= 10.0) AMBER_GOLD else CORAL_RED,
                subtitle = "QCM : ${report.averageQcmOutOf20?.let { "${fmt(it)}/20" } ?: "N/A"}"
            ),
            AiPdfKpiItem(
                label = "Taux de réussite CC",
                value = "${report.examPassRatePercent.toInt()}%",
                colorRgb = if (report.examPassRatePercent >= 70.0) EMERALD_BRIGHT else if (report.examPassRatePercent >= 50.0) AMBER_GOLD else CORAL_RED,
                subtitle = "Seuil ≥ 10/20"
            )
        )

        val secondaryKpis = listOf(
            AiPdfKpiItem(
                label = "Écart moyen (CC - QCM)",
                value = report.averageDeltaExamMinusQcm?.let { signedFmt(it) } ?: "N/A",
                colorRgb = INDIGO_ACCENT,
                subtitle = "pts / 20"
            ),
            AiPdfKpiItem(
                label = "Corrélation r",
                value = report.pearsonR?.let { fmt(it, 2) } ?: "N/A",
                colorRgb = OCEAN_BLUE,
                subtitle = report.pearsonInterpretation.take(24)
            ),
            AiPdfKpiItem(
                label = "Gain QCM avant CC",
                value = report.qcmGainPointsOutOf20?.let { "${signedFmt(it)} pt" } ?: "N/A",
                colorRgb = if ((report.qcmGainPointsOutOf20 ?: 0.0) >= 0.0) EMERALD_BRIGHT else CORAL_RED,
                subtitle = "Actifs vs non-actifs"
            ),
            AiPdfKpiItem(
                label = "Médiane / Écart-type",
                value = "${fmt(report.medianExamOutOf20)}/20",
                colorRgb = EMERALD_DARK,
                subtitle = "σ = ${fmt(report.stdDevExamOutOf20)}"
            )
        )

        val introLines = mutableListOf<String>()
        introLines.add(
            "Note méthodologique : dans BioTerre SVT, les QCM sont généralement réalisés AVANT le contrôle continu. " +
                "L'analyse mesure donc la préparation réelle des élèves, l'efficacité des révisions numériques et les écarts éventuels entre réussite en QCM et performance écrite au contrôle."
        )
        introLines.add("Synthèse d'impact : ${report.qcmImpactInsight}")
        if (report.chaptersInput.isNotBlank()) {
            val modeLabel = if (report.filterQuizzesByChapters) "filtrés sur ces chapitres" else "tous les QCM conservés (chapitres indiqués à titre de contexte)"
            introLines.add(
                "Chapitres du contrôle : ${report.chaptersInput} — ${report.matchedQuizCount}/${report.totalQuizCountInScope} QCM correspondent ($modeLabel)."
            )
        }
        introLines.add(
            "Confidentialité & quota : cette analyse complète a été exécutée à 100 % en local sur l'appareil, sans aucune lecture ni écriture supplémentaire sur la base Firebase."
        )

        sections.add(
            AiPdfSection(
                title = "1. Synthèse exécutive & indicateurs clés",
                subtitle = "Croisement des notes Excel (${report.selectedExamColumns.size} contrôle(s)) avec les QCM BioTerre SVT",
                accentColorRgb = EMERALD_DARK,
                kpis = kpis + secondaryKpis,
                bodyLines = introLines
            )
        )

        // SECTION 2: Impact of Pre-Exam QCM Preparation + Score Distribution
        val prepBarItems = report.prepGroups.map { group ->
            AiPdfBarItem(
                label = "${group.label} (n=${group.studentCount})",
                value = (group.averageExamOutOf20 ?: 0.0).toFloat(),
                valueText = group.averageExamOutOf20?.let { "${fmt(it)}/20" } ?: "—",
                colorRgb = group.colorRgb
            )
        }
        val distBarItems = report.distributionBuckets.map { b ->
            AiPdfBarItem(
                label = b.label,
                value = b.count.toFloat(),
                valueText = "${b.count} (${fmt(b.sharePercent, 0)}%)",
                colorRgb = b.colorRgb
            )
        }
        val maxDist = (report.distributionBuckets.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1).toFloat()

        val prepTableRows = report.prepGroups.map { g ->
            listOf(
                g.label,
                "${g.studentCount} (${fmt(g.sharePercent)}%)",
                g.averageExamOutOf20?.let { "${fmt(it)}/20" } ?: "—",
                g.passRatePercent?.let { "${fmt(it, 0)}%" } ?: "—"
            )
        }

        sections.add(
            AiPdfSection(
                title = "2. Impact des QCM préparatoires (avant le contrôle)",
                subtitle = "Comparaison de la moyenne au contrôle selon le niveau de préparation aux QCM",
                accentColorRgb = OCEAN_BLUE,
                barCharts = listOf(
                    AiPdfBarChart(
                        title = "Moyenne au contrôle (/20) par profil de préparation QCM",
                        subtitle = "Permet de visualiser l'effet positif des révisions QCM avant l'évaluation écrite",
                        maxValue = 20f,
                        items = prepBarItems
                    ),
                    AiPdfBarChart(
                        title = "Distribution des notes du contrôle continu",
                        subtitle = "Nombre et pourcentage d'élèves par tranche de note sur 20",
                        maxValue = maxDist,
                        items = distBarItems
                    )
                ),
                tables = listOf(
                    AiPdfTable(
                        title = "Tableau récapitulatif par groupe de préparation",
                        headers = listOf("Groupe de préparation", "Effectif (%)", "Moyenne CC", "Réussite ≥ 10"),
                        rows = prepTableRows,
                        columnWeights = listOf(2.4f, 1.1f, 1.0f, 1.0f),
                        headerColorRgb = OCEAN_BLUE
                    )
                )
            )
        )

        // SECTION 3: 3 Pedagogical Categories (Explicit User Request!)
        val catKpis = report.categoryGroups.map { cg ->
            AiPdfKpiItem(
                label = cg.category.shortLabelFr,
                value = "${cg.count} él.",
                colorRgb = cg.category.colorRgb,
                subtitle = "${fmt(cg.sharePercent)}% • CC ${fmt(cg.averageExamOutOf20)}/20"
            )
        }
        val catComparisonBars = report.categoryGroups.map { cg ->
            AiPdfBarItem(
                label = "${cg.category.shortLabelFr} (${fmt(cg.sharePercent, 0)}%)",
                value = (cg.averageQcmOutOf20 ?: 0.0).toFloat(),
                valueText = cg.averageQcmOutOf20?.let { "QCM ${fmt(it)}" } ?: "QCM —",
                colorRgb = OCEAN_BLUE,
                secondaryValue = cg.averageExamOutOf20.toFloat(),
                secondaryValueText = "CC ${fmt(cg.averageExamOutOf20)}",
                secondaryColorRgb = cg.category.colorRgb
            )
        }
        val catSummaryRows = report.categoryGroups.map { cg ->
            listOf(
                "${cg.category.labelFr}\n(${cg.category.criteriaFr})",
                "${cg.count} (${fmt(cg.sharePercent)}%)",
                cg.averageQcmOutOf20?.let { "${fmt(it)}/20" } ?: "—",
                "${fmt(cg.averageExamOutOf20)}/20",
                "${fmt(cg.qcmParticipationRatePercent, 0)}%",
                cg.pedagogicalAction
            )
        }
        val catTables = mutableListOf(
            AiPdfTable(
                title = "Synthèse des 3 catégories et stratégie pédagogique",
                headers = listOf("Catégorie & critère", "Effectif (%)", "Moy. QCM", "Moy. CC", "Actifs QCM", "Action pédagogique"),
                rows = catSummaryRows,
                columnWeights = listOf(1.9f, 0.9f, 0.8f, 0.8f, 0.75f, 2.3f),
                headerColorRgb = EMERALD_DARK,
                statusColumnIndex = 0
            )
        )

        // Add compact list table for each of the 3 categories so the teacher can immediately form groups
        for (cg in report.categoryGroups) {
            if (cg.students.isEmpty()) continue
            val rows = cg.students.mapIndexed { idx, s ->
                listOf(
                    "${idx + 1}",
                    s.studentName,
                    s.className.ifBlank { "—" },
                    s.qcmAverageOutOf20?.let { "${fmt(it)}/20" } ?: "Non fait",
                    "${fmt(s.examAverageOutOf20)}/20",
                    s.observationNote
                )
            }
            catTables.add(
                AiPdfTable(
                    title = "${cg.category.labelFr} — ${cg.count} élève(s) (${fmt(cg.sharePercent)}%)",
                    subtitle = "${cg.category.criteriaFr} • ${cg.pedagogicalAction}",
                    headers = listOf("N°", "Élève", "Classe", "QCM", "CC", "Observation"),
                    rows = rows,
                    columnWeights = listOf(0.4f, 1.9f, 1.0f, 0.8f, 0.75f, 1.8f),
                    headerColorRgb = cg.category.colorRgb
                )
            )
        }

        sections.add(
            AiPdfSection(
                title = "3. Regroupement des élèves en 3 catégories",
                subtitle = "Constitution directe des groupes de différenciation et de soutien (effectifs & pourcentages)",
                accentColorRgb = EMERALD_BRIGHT,
                kpis = catKpis,
                barCharts = listOf(
                    AiPdfBarChart(
                        title = "Comparaison Moyenne QCM vs Contrôle par catégorie",
                        subtitle = "Moyennes sur 20 pour chacune des 3 catégories pédagogiques",
                        maxValue = 20f,
                        primaryLegend = "Moyenne QCM (avant contrôle)",
                        primaryColorRgb = OCEAN_BLUE,
                        secondaryLegend = "Moyenne Contrôle continu",
                        secondaryColorRgb = EMERALD_BRIGHT,
                        items = catComparisonBars
                    )
                ),
                tables = catTables
            )
        )

        // SECTION 4: Inter-class Comparison (when scope is AllClasses and > 1 class)
        if (report.classSummaries.size > 1) {
            val classBars = report.classSummaries.map { cs ->
                AiPdfBarItem(
                    label = "${cs.className} (n=${cs.matchedCount})",
                    value = (cs.averageQcmOutOf20 ?: 0.0).toFloat(),
                    valueText = cs.averageQcmOutOf20?.let { "QCM ${fmt(it)}" } ?: "QCM —",
                    colorRgb = OCEAN_BLUE,
                    secondaryValue = cs.averageExamOutOf20.toFloat(),
                    secondaryValueText = "CC ${fmt(cs.averageExamOutOf20)}",
                    secondaryColorRgb = EMERALD_DARK
                )
            }
            val classRows = report.classSummaries.map { cs ->
                listOf(
                    cs.className,
                    "${cs.matchedCount}/${cs.totalRosterCount}",
                    "${fmt(cs.qcmParticipationPercent, 0)}%",
                    cs.averageQcmOutOf20?.let { "${fmt(it)}/20" } ?: "—",
                    "${fmt(cs.averageExamOutOf20)}/20",
                    "${fmt(cs.passRatePercent, 0)}%",
                    "${cs.consolidationCount} / ${cs.reinforcementCount} / ${cs.prioritySupportCount}"
                )
            }
            sections.add(
                AiPdfSection(
                    title = "4. Comparaison inter-classes",
                    subtitle = "Répartition comparative des moyennes et des 3 catégories (Cat.1 / Cat.2 / Cat.3)",
                    accentColorRgb = INDIGO_ACCENT,
                    barCharts = listOf(
                        AiPdfBarChart(
                            title = "Moyennes QCM vs Contrôle continu par classe",
                            maxValue = 20f,
                            primaryLegend = "Moyenne QCM /20",
                            primaryColorRgb = OCEAN_BLUE,
                            secondaryLegend = "Moyenne CC /20",
                            secondaryColorRgb = EMERALD_DARK,
                            items = classBars
                        )
                    ),
                    tables = listOf(
                        AiPdfTable(
                            title = "Tableau comparatif des classes",
                            headers = listOf("Classe", "Appariés", "Actifs QCM", "Moy. QCM", "Moy. CC", "Réussite", "Cat 1/2/3"),
                            rows = classRows,
                            columnWeights = listOf(1.6f, 0.8f, 0.85f, 0.85f, 0.85f, 0.8f, 0.95f),
                            headerColorRgb = INDIGO_ACCENT
                        )
                    )
                )
            )
        }

        // SECTION 5: Multi-Exam Progression (when >= 2 exams selected)
        if (report.columnStats.size >= 2) {
            val colBars = report.columnStats.map { cs ->
                AiPdfBarItem(
                    label = cs.label,
                    value = cs.mean.toFloat(),
                    valueText = "${fmt(cs.mean)}/20",
                    colorRgb = if (cs.mean >= 12.0) EMERALD_BRIGHT else if (cs.mean >= 10.0) AMBER_GOLD else CORAL_RED
                )
            }
            val colRows = report.columnStats.map { cs ->
                listOf(
                    cs.label,
                    "${cs.studentCount}",
                    "${fmt(cs.mean)}/20",
                    "${fmt(cs.median)}/20",
                    "${fmt(cs.min)} – ${fmt(cs.max)}",
                    "${fmt(cs.stdDev)}",
                    "${fmt(cs.passRatePercent, 0)}%",
                    cs.deltaFromPrevious?.let { signedFmt(it) } ?: "Réf."
                )
            }
            sections.add(
                AiPdfSection(
                    title = "5. Progression multi-contrôles",
                    subtitle = "Évolution des performances entre les différents contrôles sélectionnés",
                    accentColorRgb = AMBER_GOLD,
                    barCharts = listOf(
                        AiPdfBarChart(
                            title = "Moyenne générale par contrôle (/20)",
                            maxValue = 20f,
                            items = colBars
                        )
                    ),
                    tables = listOf(
                        AiPdfTable(
                            title = "Statistiques détaillées par contrôle",
                            headers = listOf("Contrôle", "n", "Moy.", "Méd.", "Min–Max", "σ", "Réussite", "Évol."),
                            rows = colRows,
                            columnWeights = listOf(1.6f, 0.45f, 0.8f, 0.8f, 1.0f, 0.55f, 0.8f, 0.75f),
                            headerColorRgb = AMBER_GOLD
                        )
                    )
                )
            )
        }

        // SECTION 6: Chapter Alignment & Weakest Questions
        if (report.quizAlignments.isNotEmpty()) {
            val quizRows = report.quizAlignments.map { qa ->
                val missedText = if (qa.topMissedQuestions.isEmpty()) {
                    "Aucune question critique"
                } else {
                    qa.topMissedQuestions.joinToString("\n") {
                        "Q${it.questionIndex + 1} (${fmt(it.errorRatePercent, 0)}% err.)"
                    }
                }
                listOf(
                    qa.quizTitle + if (qa.chapterSvt.isNotBlank()) "\n(${qa.chapterSvt})" else "",
                    "${qa.attemptStudentCount}/${qa.targetStudentCount}",
                    if (qa.attemptStudentCount > 0) "${fmt(qa.avgScoreOutOf20)}/20" else "—",
                    qa.avgExamScoreOfParticipants?.let { "${fmt(it)}/20" } ?: "—",
                    qa.deltaExamMinusQcm?.let { signedFmt(it) } ?: "—",
                    missedText
                )
            }
            sections.add(
                AiPdfSection(
                    title = "6. Alignement des chapitres & QCM les plus discriminants",
                    subtitle = if (report.chaptersInput.isNotBlank()) {
                        "Chapitres ciblés : ${report.chaptersInput}"
                    } else {
                        "Analyse de tous les QCM publiés dans le périmètre"
                    },
                    accentColorRgb = EMERALD_DARK,
                    tables = listOf(
                        AiPdfTable(
                            title = "Performance par QCM et questions à revoir",
                            headers = listOf("QCM & chapitre", "Élèves", "Moy. QCM", "CC actifs", "Écart", "Questions fragiles"),
                            rows = quizRows,
                            columnWeights = listOf(2.0f, 0.7f, 0.8f, 0.8f, 0.65f, 1.55f),
                            headerColorRgb = EMERALD_DARK
                        )
                    )
                )
            )
        }

        // SECTION 7: Complete Individual Roster Table
        if (report.studentRows.isNotEmpty()) {
            val stuRows = report.studentRows.map { s ->
                listOf(
                    s.studentName,
                    s.massarCode.ifBlank { "—" },
                    s.className.ifBlank { "—" },
                    "${s.quizCountTaken}/${s.totalPublishedQuizzes}",
                    s.qcmAverageOutOf20?.let { "${fmt(it)}/20" } ?: "—",
                    "${fmt(s.examAverageOutOf20)}/20",
                    s.deltaExamMinusQcm?.let { signedFmt(it) } ?: "—",
                    s.category.shortLabelFr
                )
            }
            sections.add(
                AiPdfSection(
                    title = "7. Bilan individuel complet des élèves appariés",
                    subtitle = "Classement par catégorie (Cat. 1 Consolidation, Cat. 2 Renforcement, Cat. 3 Soutien prioritaire)",
                    accentColorRgb = OCEAN_BLUE,
                    tables = listOf(
                        AiPdfTable(
                            title = "Tableau nominatif (${report.studentRows.size} élève(s))",
                            headers = listOf("Élève", "Massar", "Classe", "QCM", "Moy. QCM", "Moy. CC", "Écart", "Catégorie"),
                            rows = stuRows,
                            columnWeights = listOf(1.75f, 0.9f, 0.9f, 0.55f, 0.75f, 0.75f, 0.6f, 1.35f),
                            headerColorRgb = OCEAN_BLUE,
                            statusColumnIndex = 7
                        )
                    )
                )
            )
        }

        // SECTION 8: Actionable Remediation Plan
        if (report.remediationActions.isNotEmpty()) {
            sections.add(
                AiPdfSection(
                    title = "8. Plan de remédiation et recommandations",
                    subtitle = "Actions concrètes classées par priorité pour la suite de l'année scolaire",
                    accentColorRgb = CORAL_RED,
                    bodyLines = report.remediationActions.mapIndexed { idx, line ->
                        "${idx + 1}. $line"
                    }
                )
            )
        }

        return sections
    }

    private fun fmt(v: Double, decimals: Int = 1): String =
        String.format(Locale.US, "%.${decimals}f", v).replace('.', ',')

    private fun signedFmt(v: Double): String {
        val base = fmt(v)
        return if (v > 0.0 && !base.startsWith("+")) "+$base" else base
    }
}
