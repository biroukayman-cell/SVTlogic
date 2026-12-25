package com.example

import com.example.core.ParsedExcelSheet
import com.example.core.QcmExamScope
import com.example.core.QcmVsExamAnalysisLogic
import com.example.core.StudentExamCategory
import com.example.data.model.Enrollment
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.Quiz
import com.example.data.model.QuizAttempt
import com.example.data.model.QuizQuestion
import com.example.data.model.RosterStudent
import com.example.data.model.SvtClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QcmVsExamAnalysisLogicTest {

    private val classA = SvtClass(id = "c1", name = "2BAC SVT 1", level = "2BAC")
    private val classB = SvtClass(id = "c2", name = "2BAC SVT 2", level = "2BAC")

    private val roster = listOf(
        RosterStudent(id = "r1", classId = "c1", className = "2BAC SVT 1", fullName = "Amina El Idrissi", massarNumber = "M1001", studentUid = "u1"),
        RosterStudent(id = "r2", classId = "c1", className = "2BAC SVT 1", fullName = "Youssef Benali", massarNumber = "M1002", studentUid = "u2"),
        RosterStudent(id = "r3", classId = "c1", className = "2BAC SVT 1", fullName = "Salma Chraibi", massarNumber = "M1003", studentUid = "u3"),
        RosterStudent(id = "r4", classId = "c2", className = "2BAC SVT 2", fullName = "Karim Tazi", massarNumber = "M2001", studentUid = "u4")
    )

    private val enrollments = listOf(
        Enrollment(id = "e1", studentId = "u1", classId = "c1", status = "approved", studentName = "Amina El Idrissi", massarNumber = "M1001"),
        Enrollment(id = "e2", studentId = "u2", classId = "c1", status = "approved", studentName = "Youssef Benali", massarNumber = "M1002")
    )

    private val quizzes = listOf(
        Quiz(
            id = "q1",
            classId = "c1",
            title = "QCM Mitose et Cycle cellulaire",
            chapterSvt = "Nature de l'information génétique",
            questions = listOf(
                QuizQuestion(questionText = "Phase d'alignement équatorial ?", correctIndex = 1),
                QuizQuestion(questionText = "Rôle de l'ADN polymérase ?", correctIndex = 0)
            )
        ),
        Quiz(
            id = "q2",
            classId = "c1",
            title = "QCM Géologie interne",
            chapterSvt = "Tectonique des plaques",
            questions = listOf(QuizQuestion(questionText = "Subduction ?", correctIndex = 0))
        ),
        Quiz(
            id = "q3",
            classId = "c2",
            title = "QCM Réplication ADN",
            chapterSvt = "Information génétique",
            questions = listOf(QuizQuestion(questionText = "Mode semi-conservatif ?", correctIndex = 2))
        )
    )

    private val attempts = listOf(
        QuizAttempt(
            id = "a1", quizId = "q1", classId = "c1", studentId = "u1",
            score = 18.0, maxScore = 20.0,
            answers = listOf(
                QuestionAnswerRecord(questionIndex = 0, isCorrect = true),
                QuestionAnswerRecord(questionIndex = 1, isCorrect = true)
            )
        ),
        QuizAttempt(
            id = "a2", quizId = "q1", classId = "c1", studentId = "u2",
            score = 12.0, maxScore = 20.0,
            answers = listOf(
                QuestionAnswerRecord(questionIndex = 0, isCorrect = true),
                QuestionAnswerRecord(questionIndex = 1, isCorrect = false)
            )
        ),
        QuizAttempt(
            id = "a3", quizId = "q3", classId = "c2", studentId = "u4",
            score = 16.0, maxScore = 20.0
        )
    )

    @Test
    fun extractGradeColumnsFromSheets_parsesFrenchCommaArabicDigitsAndSkipsAbsAndFooter() {
        val sheets = listOf(
            ParsedExcelSheet(
                name = "2BAC SVT 1",
                rows = listOf(
                    listOf("Code Massar", "Nom et prénom", "CC1", "CC2"),
                    listOf("m 1001", "Amina El Idrissi", "16,5", "18"),
                    listOf("M1002", "Benali Youssef", "11.5", "١٢,٥"),
                    listOf("M1003", "Salma Chraibi", "ABS", "8,0"),
                    listOf("", "Moyenne de la classe", "14,0", "12,8")
                )
            ),
            ParsedExcelSheet(
                name = "2BAC SVT 2",
                rows = listOf(
                    listOf("رمز مسار", "الاسم الكامل", "CC1", "CC2"),
                    listOf("M2001", "Karim Tazi", "15,0", "16,0")
                )
            )
        )

        val summary = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("notes.xlsx", sheets)
        assertEquals(2, summary.examColumns.size)
        assertEquals(4, summary.studentRows.size) // footer skipped
        val salma = summary.studentRows.first { it.normalizedMassar == "M1003" }
        assertNull(salma.scoresByColumnId["cc1"]) // ABS ignored
        assertEquals(8.0, salma.scoresByColumnId["cc2"]!!, 0.01)
        val youssef = summary.studentRows.first { it.normalizedMassar == "M1002" }
        assertEquals(12.5, youssef.scoresByColumnId["cc2"]!!, 0.01) // Arabic-Indic digits
    }

    @Test
    fun analyze_groupsStudentsInto3CategoriesAndComputesImpactAndProgression() {
        val sheets = listOf(
            ParsedExcelSheet(
                name = "Feuille1",
                rows = listOf(
                    listOf("Massar", "Nom et prénom", "Contrôle 1", "Contrôle 2"),
                    listOf("M1001", "Amina El Idrissi", "15,0", "17,0"), // avg 16.0 -> Cat 1
                    listOf("M1002", "Benali Youssef", "11,0", "13,0"),   // avg 12.0 -> Cat 2 (reversed name)
                    listOf("M1003", "Salma Chraibi", "7,0", "9,0"),      // avg 8.0  -> Cat 3 (no QCM)
                    listOf("M2001", "Karim Tazi", "14,0", "16,0")        // avg 15.0 -> Cat 1 (class B)
                )
            )
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("notes.xlsx", sheets)

        val report = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.AllClasses,
            workbook = workbook,
            selectedColumnIds = emptySet(),
            chaptersInput = "mitose replication",
            filterQuizzesByChapters = true,
            classes = listOf(classA, classB),
            roster = roster,
            enrollments = enrollments,
            quizzes = quizzes,
            attempts = attempts
        )

        assertEquals(4, report.totalMatchedStudents)
        assertEquals(0, report.unmatchedExcelCount)
        assertEquals(3, report.qcmParticipantCount)
        assertEquals(2, report.matchedQuizCount) // q1 (mitose) + q3 (replication), not q2 (geologie)
        assertEquals(3, report.categoryGroups.size)

        val cat1 = report.categoryGroups.first { it.category == StudentExamCategory.CONSOLIDATION }
        val cat2 = report.categoryGroups.first { it.category == StudentExamCategory.REINFORCEMENT }
        val cat3 = report.categoryGroups.first { it.category == StudentExamCategory.PRIORITY_SUPPORT }
        assertEquals(2, cat1.count) // Amina, Karim
        assertEquals(1, cat2.count) // Youssef
        assertEquals(1, cat3.count) // Salma
        assertEquals(100.0, cat1.sharePercent + cat2.sharePercent + cat3.sharePercent, 0.01)

        assertNotNull(report.pearsonR)
        assertTrue(report.pearsonR!! > 0.9)
        assertNotNull(report.qcmGainPointsOutOf20)
        assertTrue(report.qcmGainPointsOutOf20!! > 5.0)
        assertEquals(2, report.classSummaries.size)
        assertEquals(2, report.columnStats.size)
        assertEquals(2.0, report.columnStats[1].deltaFromPrevious!!, 0.01)
    }

    @Test
    fun analyze_singleClassScopeFiltersProperlyAndHandlesNoQcmAttempts() {
        val sheets = listOf(
            ParsedExcelSheet(
                name = "2BAC SVT 1",
                rows = listOf(
                    listOf("Massar", "Nom complet", "CC1"),
                    listOf("M1003", "Salma Chraibi", "9,5"),
                    listOf("M9999", "Élève Inconnu", "14,0")
                )
            )
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("cc1.xlsx", sheets)

        val report = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.SingleClass(classA),
            workbook = workbook,
            selectedColumnIds = setOf("cc1"),
            chaptersInput = "",
            filterQuizzesByChapters = false,
            classes = listOf(classA, classB),
            roster = roster,
            enrollments = enrollments,
            quizzes = quizzes,
            attempts = emptyList()
        )

        assertEquals(1, report.totalMatchedStudents)
        assertEquals(1, report.unmatchedExcelCount)
        assertEquals(0, report.qcmParticipantCount)
        assertNull(report.averageQcmOutOf20)
        assertNull(report.pearsonR)
        assertEquals(StudentExamCategory.PRIORITY_SUPPORT, report.studentRows.first().category)
    }

    @Test
    fun extractAndAnalyze_handlesRealMassarExportWithDeepMetadataTwoRowHeadersAndInvisibleChars() {
        val metadataRows = (1..28).map { i ->
            when (i) {
                2 -> listOf("المملكة المغربية - وزارة التربية الوطنية")
                5 -> listOf("الأستاذ : أيمن بيروك", "", "المادة : علوم الحياة والأرض")
                8 -> listOf("القسم : 2BAC SVT 1", "", "الدورة : الأولى")
                else -> listOf("معلومة إدارية $i")
            }
        }
        val massarRows = metadataRows + listOf(
            // Real 2-row merged Massar header
            listOf("ر.ت", "رقم التلميذ", "الإسم  و النسب", "تاريخ الازدياد", "الفرض الأول", "", "الفرض الثاني", ""),
            listOf("", "", "", "", "النقطة", "ملاحظات", "النقطة", "ملاحظات"),
            // Students with BiDi RTL mark (\u200F) and Arabic-Indic digits
            listOf("1", "\u200FM1001", "الإدريسي أمينة", "12/05/2008", "16,5", "حسن", "17,5", "ممتاز"),
            listOf("2", "M1002\u200E", "بنعلي يوسف", "03/11/2008", "12,0", "متوسط", "١٣,٠", "حسن")
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets(
            "ExportNotesMassar.xlsx",
            listOf(ParsedExcelSheet(name = "Notes", rows = massarRows))
        )

        assertEquals(2, workbook.examColumns.size) // excludes ملاحظات and تاريخ الازدياد and ر.ت
        assertEquals(2, workbook.studentRows.size)
        assertTrue(workbook.studentRows.any { it.normalizedMassar == "M1001" })

        val report = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.SingleClass(classA),
            workbook = workbook,
            selectedColumnIds = emptySet(),
            chaptersInput = "",
            filterQuizzesByChapters = false,
            classes = listOf(classA, classB),
            roster = roster,
            enrollments = enrollments,
            quizzes = quizzes,
            attempts = attempts
        )
        assertEquals(2, report.totalMatchedStudents)
        assertEquals(17.0, report.studentRows.first { it.massarCode == "M1001" }.examAverageOutOf20, 0.01)
    }

    @Test
    fun analyze_reportsOtherClassMatchesAndMassarRowScanFallbackWhenHeaderMissing() {
        val sheetsExact = listOf(
            ParsedExcelSheet(
                name = "Export",
                rows = listOf(
                    listOf("Col1", "الاسم الكامل", "الفرض الأول"),
                    listOf("\u200FM20010000", "كريم التازي", "15,5")
                )
            )
        )
        val rosterWithFullMassar = listOf(
            RosterStudent(id = "r4", classId = "c2", className = "2BAC SVT 2", fullName = "Karim Tazi", massarNumber = "M20010000", studentUid = "u4")
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("massar.xlsx", sheetsExact)
        assertEquals(1, workbook.studentRows.size)
        assertEquals("M20010000", workbook.studentRows.first().normalizedMassar)

        val reportWrongClass = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.SingleClass(classA),
            workbook = workbook,
            selectedColumnIds = emptySet(),
            chaptersInput = "",
            filterQuizzesByChapters = false,
            classes = listOf(classA, classB),
            roster = rosterWithFullMassar,
            enrollments = emptyList(),
            quizzes = emptyList(),
            attempts = emptyList()
        )
        assertEquals(0, reportWrongClass.totalMatchedStudents)
        assertEquals(0, reportWrongClass.totalAppStudentsInScope)
        assertEquals(1, reportWrongClass.matchesInOtherClassesCount)
    }

    @Test
    fun analyze_putsHighScoringNonParticipantInNotMasteredCategory() {
        val sheets = listOf(
            ParsedExcelSheet(
                name = "2BAC SVT 1",
                rows = listOf(
                    listOf("Massar", "Nom complet", "CC1"),
                    listOf("M1001", "Amina El Idrissi", "16,0"), // QCM done + >=14 -> Maîtrisé
                    listOf("M1002", "Youssef Benali", "12,0"),   // QCM done + 10..14 -> En cours
                    listOf("M1003", "Salma Chraibi", "17,5")     // NO QCM -> Non maîtrisé (3rd category!)
                )
            )
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("cc1.xlsx", sheets)
        val report = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.SingleClass(classA),
            workbook = workbook,
            selectedColumnIds = setOf("cc1"),
            chaptersInput = "",
            filterQuizzesByChapters = false,
            classes = listOf(classA),
            roster = roster.filter { it.classId == "c1" },
            enrollments = enrollments,
            quizzes = quizzes,
            attempts = attempts
        )
        val salma = report.studentRows.first { it.massarCode == "M1003" }
        assertEquals(StudentExamCategory.PRIORITY_SUPPORT, salma.category)
        assertEquals("Non maîtrisé", salma.category.labelFr)
        assertEquals("Aucun QCM réalisé", salma.observationNote)

        val amina = report.studentRows.first { it.massarCode == "M1001" }
        assertEquals(StudentExamCategory.CONSOLIDATION, amina.category)
        assertEquals("Maîtrisé", amina.category.labelFr)

        val youssef = report.studentRows.first { it.massarCode == "M1002" }
        assertEquals(StudentExamCategory.REINFORCEMENT, youssef.category)
        assertEquals("En cours de maîtrise", youssef.category.labelFr)
    }

    @Test
    fun analyze_keepsHomonymStudentsWithDifferentMassarCodesCompletelySeparate() {
        val homonymRoster = listOf(
            RosterStudent(id = "r1", classId = "c1", className = "2BAC SVT 1", fullName = "Ahmed Benali", massarNumber = "M10010001", studentUid = "u1"),
            RosterStudent(id = "r2", classId = "c1", className = "2BAC SVT 1", fullName = "Ahmed Benali", massarNumber = "M10020002", studentUid = "u2")
        )
        val homonymEnrollments = listOf(
            Enrollment(id = "e1", studentId = "u1", classId = "c1", status = "approved", studentName = "Ahmed Benali", massarNumber = "M10010001"),
            Enrollment(id = "e2", studentId = "u2", classId = "c1", status = "approved", studentName = "Ahmed Benali", massarNumber = "M10020002")
        )
        val sheets = listOf(
            ParsedExcelSheet(
                name = "2BAC SVT 1",
                rows = listOf(
                    listOf("Massar", "Nom complet", "CC1"),
                    listOf("M10010001", "Ahmed Benali", "17,0"),
                    listOf("M10020002", "Ahmed Benali", "8,5")
                )
            )
        )
        val workbook = QcmVsExamAnalysisLogic.extractGradeColumnsFromSheets("cc1.xlsx", sheets)
        val report = QcmVsExamAnalysisLogic.analyze(
            scope = QcmExamScope.SingleClass(classA),
            workbook = workbook,
            selectedColumnIds = setOf("cc1"),
            chaptersInput = "",
            filterQuizzesByChapters = false,
            classes = listOf(classA),
            roster = homonymRoster,
            enrollments = homonymEnrollments,
            quizzes = quizzes.filter { it.classId == "c1" },
            attempts = attempts // u1 scored 18/20, u2 scored 12/20
        )

        assertEquals(2, report.totalMatchedStudents)
        val first = report.studentRows.first { it.massarCode == "M10010001" }
        val second = report.studentRows.first { it.massarCode == "M10020002" }
        assertEquals(17.0, first.examAverageOutOf20, 0.01)
        assertEquals(18.0, first.qcmAverageOutOf20!!, 0.01)
        assertEquals(StudentExamCategory.CONSOLIDATION, first.category)

        assertEquals(8.5, second.examAverageOutOf20, 0.01)
        assertEquals(12.0, second.qcmAverageOutOf20!!, 0.01)
        assertEquals(StudentExamCategory.PRIORITY_SUPPORT, second.category)
    }
}
