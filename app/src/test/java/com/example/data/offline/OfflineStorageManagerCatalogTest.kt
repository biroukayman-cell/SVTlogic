package com.example.data.offline

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.Announcement
import com.example.data.model.CourseResource
import com.example.data.model.CustomGlossaryEntry
import com.example.data.model.Quiz
import com.example.data.model.QuizQuestion
import com.example.data.model.SvtTimestamp
import org.junit.Assert.assertEquals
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
}
