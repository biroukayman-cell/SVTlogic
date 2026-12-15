package com.example.data.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Announcement
import com.example.data.model.CourseResource
import com.example.data.model.CustomGlossaryEntry
import com.example.data.model.DiagramTargetZone
import com.example.data.model.QuestionAnswerRecord
import com.example.data.model.Quiz
import com.example.data.model.QuizQuestion
import com.example.data.model.SvtTimestamp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class OfflineStorageManagerCatalogTest {

    @Test
    fun offlineStorageManager_persistsAndReloadsCatalogCachesAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testUid = "test_student_${System.nanoTime()}"
        val manager1 = OfflineStorageManager(context, testUid)

        val quizzes = listOf(
            Quiz(
                id = "q1",
                classId = "c1",
                teacherId = "t1",
                title = "La mitose",
                chapterSvt = "Génétique",
                questions = listOf(
                    QuizQuestion("Phase de séparation ?", listOf("Prophase", "Anaphase"), 1, "Anaphase")
                ),
                isDownloadable = true,
                createdAt = SvtTimestamp.now()
            )
        )
        val resources = listOf(
            CourseResource(
                id = "r1",
                classId = "c1",
                teacherId = "t1",
                title = "Cours ATP PDF",
                type = "pdf",
                fileUrl = "https://example.supabase.co/storage/v1/object/public/course-resources/t1/atp.pdf",
                isDownloadable = true,
                createdAt = SvtTimestamp.now()
            )
        )
        val announcements = listOf(
            Announcement(
                id = "a1",
                classId = "c1",
                teacherId = "t1",
                title = "Devoir surveillé",
                content = "Vendredi à 10h",
                createdAt = SvtTimestamp.now()
            )
        )
        val glossary = listOf(
            CustomGlossaryEntry(
                id = "g1",
                teacherId = "t1",
                teacherName = "Prof. Nadia",
                domain = "CELLULAR_RESPIRATION",
                term = "Glycolyse",
                definition = "Dégradation du glucose en pyruvate dans le hyaloplasme.",
                createdAt = SvtTimestamp.now()
            )
        )

        manager1.saveCachedStudentQuizzes(quizzes)
        manager1.saveCachedStudentResources(resources)
        manager1.saveCachedStudentAnnouncements(announcements)
        manager1.saveCachedStudentGlossary(glossary)

        val manager2 = OfflineStorageManager(context, testUid)
        assertEquals(1, manager2.cachedStudentQuizzes.value.size)
        assertEquals("La mitose", manager2.cachedStudentQuizzes.value.first().title)
        assertEquals(1, manager2.cachedStudentResources.value.size)
        assertEquals("Cours ATP PDF", manager2.cachedStudentResources.value.first().title)
        assertEquals(1, manager2.cachedStudentAnnouncements.value.size)
        assertEquals("Devoir surveillé", manager2.cachedStudentAnnouncements.value.first().title)
        assertEquals(1, manager2.cachedStudentGlossary.value.size)
        assertEquals("Glycolyse", manager2.cachedStudentGlossary.value.first().term)
    }

    @Test
    fun offlineStorageManager_roundtripsDiagramQuizzesAndPendingAttempts() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val testUid = "test_diagram_${System.nanoTime()}"
        val manager1 = OfflineStorageManager(context, testUid)

        val diagramQuiz = Quiz(
            id = "q_diag_1",
            classId = "c1",
            teacherId = "t1",
            title = "Schéma synapse",
            chapterSvt = "Communication nerveuse",
            questions = listOf(
                QuizQuestion(
                    questionText = "Légender la synapse chimique",
                    options = listOf("Vésicule", "Fente synaptique"),
                    correctIndex = 0,
                    explanation = "Libération des neurotransmetteurs.",
                    imageUrl = "https://example.supabase.co/storage/v1/object/public/course-resources/t1/synapse.webp",
                    questionType = QuizQuestion.QUESTION_TYPE_DIAGRAM,
                    diagramZones = listOf(
                        DiagramTargetZone(id = "z1", label = "Vésicule", x = 0.25f, y = 0.35f),
                        DiagramTargetZone(id = "z2", label = "Fente synaptique", x = 0.65f, y = 0.72f)
                    )
                )
            ),
            isDownloadable = true,
            createdAt = SvtTimestamp.now()
        )
        val pendingAttempt = PendingQuizAttempt(
            attemptId = "att_diag_1",
            quizId = "q_diag_1",
            quizTitle = "Schéma synapse",
            classId = "c1",
            teacherId = "t1",
            studentId = testUid,
            studentName = "Salma",
            score = 1.0,
            maxScore = 2.0,
            totalDurationSeconds = 55L,
            answers = listOf(
                QuestionAnswerRecord(
                    questionIndex = 0,
                    selectedIndex = -1,
                    isCorrect = false,
                    timeSpentSeconds = 55L,
                    zonePlacements = mapOf("z1" to "Vésicule", "z2" to "Vésicule")
                )
            ),
            createdAtMillis = System.currentTimeMillis()
        )

        manager1.saveQuizOffline(diagramQuiz)
        manager1.enqueuePendingAttempt(pendingAttempt)

        val manager2 = OfflineStorageManager(context, testUid)
        val loadedQuiz = manager2.downloadedQuizzes.value["q_diag_1"]!!
        assertTrue(loadedQuiz.questions.first().isDiagramQuestion)
        assertEquals(2, loadedQuiz.questions.first().diagramZones.size)
        assertEquals(0.25f, loadedQuiz.questions.first().diagramZones[0].x, 0.001f)
        assertEquals("Fente synaptique", loadedQuiz.questions.first().diagramZones[1].label)

        val loadedAttempt = manager2.pendingAttempts.value.first { it.attemptId == "att_diag_1" }
        assertEquals(
            mapOf("z1" to "Vésicule", "z2" to "Vésicule"),
            loadedAttempt.answers.first().zonePlacements
        )
    }
}
