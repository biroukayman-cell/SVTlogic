package com.example.core

import org.junit.Assert.assertEquals
import org.junit.Test

class RoleErrorHandlerTest {

    @Test
    fun resolveRoleErrorText_masksTechnicalDetailsForStudents() {
        val unavailable = "Le système est indisponible pour le moment"
        val detailed = "PostgrestRestException: permission denied for table quizzes"

        val studentText = resolveRoleErrorText(
            isStudent = true,
            studentUnavailableMessage = unavailable,
            teacherDetailedMessage = detailed
        )
        val teacherText = resolveRoleErrorText(
            isStudent = false,
            studentUnavailableMessage = unavailable,
            teacherDetailedMessage = detailed
        )

        assertEquals(unavailable, studentText)
        assertEquals(detailed, teacherText)
    }
}
