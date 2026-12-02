package com.example.data.repository

import com.example.core.SupabaseClientProvider
import com.example.core.isMissingSchemaTableError
import com.example.core.isPermissionDeniedError
import com.example.core.isQuotaExceededError
import com.example.core.isSessionExpiredError
import com.example.core.sanitizeSupabaseErrorMessage
import com.example.data.model.SvtClass
import com.example.data.model.UserProfile
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SvtRepositoryRuleTest {

    @Test
    fun userProfile_serializesAndDeserializesSupabaseSnakeCaseColumns() {
        val rawJson = """
            {
              "user_id": "11111111-2222-3333-4444-555555555555",
              "full_name": "Youssef El Amrani",
              "phone_number": "+212600000002",
              "role": "student",
              "status": "approved",
              "massar_code": "D135792468",
              "birth_date": "15/09/2008",
              "email": "d135792468@taalim.ma",
              "establishment": "Lycée Ibn Sina",
              "streak_days": 5,
              "badges": ["first_quiz", "streak_3"],
              "device_id": "device_abc",
              "device_model": "Samsung A55",
              "accepted_terms": true,
              "created_at": "2026-11-30T10:15:30.123Z",
              "updated_at": "2026-11-30T12:00:00+00:00"
            }
        """.trimIndent()

        val decoded = SupabaseClientProvider.json.decodeFromString<UserProfile>(rawJson)
        assertEquals("11111111-2222-3333-4444-555555555555", decoded.userId)
        assertEquals("Youssef El Amrani", decoded.fullName)
        assertEquals("approved", decoded.teacherStatus)
        assertEquals("D135792468", decoded.massarNumber)
        assertEquals(5, decoded.loginStreak)
        assertEquals(listOf("first_quiz", "streak_3"), decoded.unlockedBadgeIds)
        assertEquals("device_abc", decoded.boundDeviceId)
        assertEquals("Samsung A55", decoded.boundDeviceModel)
        assertTrue(decoded.acceptedTerms)
        assertNotNull(decoded.createdAt)
        assertNotNull(decoded.updatedAt)

        val reEncoded = SupabaseClientProvider.json.encodeToString(decoded)
        assertTrue(reEncoded.contains("\"massar_code\":\"D135792468\""))
        assertTrue(reEncoded.contains("\"streak_days\":5"))
        assertTrue(reEncoded.contains("\"device_id\":\"device_abc\""))
    }

    @Test
    fun svtClass_mapsJoinCodeAndVisibleDomains() {
        val rawJson = """
            {
              "id": "cls_2bac_svt",
              "teacher_id": "t_1",
              "teacher_name": "Prof. Nadia",
              "name": "2Bac SVT",
              "level": "Terminale",
              "academic_year": "2026-2027",
              "join_code": "SVT92K",
              "visible_domains": ["IMMUNITY", "REPRODUCTION", "NERVOUS_MUSCULAR"]
            }
        """.trimIndent()

        val decoded = SupabaseClientProvider.json.decodeFromString<SvtClass>(rawJson)
        assertEquals("SVT92K", decoded.qrToken)
        assertEquals(listOf("IMMUNITY", "REPRODUCTION", "NERVOUS_MUSCULAR"), decoded.visibleLabDomains)
    }

    @Test
    fun errorHandlers_detectSupabaseRlsAndRateLimitExceptions() {
        val rlsException = IllegalStateException(
            "new row violates row-level security policy for table \"quizzes\" (42501)"
        )
        assertTrue(isPermissionDeniedError(rlsException))
        assertFalse(isQuotaExceededError(rlsException))

        val httpForbiddenException = IllegalStateException("HTTP 403 Forbidden: permission denied")
        assertTrue(isPermissionDeniedError(httpForbiddenException))
        assertFalse(isQuotaExceededError(httpForbiddenException))

        val rateLimitException = IllegalStateException("HTTP 429 over_request_rate_limit")
        assertTrue(isQuotaExceededError(rateLimitException))
        assertFalse(isPermissionDeniedError(rateLimitException))
    }

    @Test
    fun errorHandlers_detectMissingSchemaAndRedactBearerTokens() {
        val rawSupabaseError = """
            Could not find the table 'public.users' in the schema cache
            URL: https://example.supabase.co/rest/v1/users?id=eq.1234&select=%2A
            Headers: [Authorization=[Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.fake.payload], apikey=[sb_publishable_123]]
        """.trimIndent()
        val missingTableEx = IllegalStateException(rawSupabaseError)
        assertTrue(isMissingSchemaTableError(missingTableEx))
        assertFalse(isPermissionDeniedError(missingTableEx))

        assertTrue(isMissingSchemaTableError(RuntimeException("relation \"public.users\" does not exist")))
        assertFalse(isMissingSchemaTableError(RuntimeException("HTTP 403 Forbidden")))

        val sanitized = sanitizeSupabaseErrorMessage(rawSupabaseError)
        assertEquals("Could not find the table 'public.users' in the schema cache", sanitized)
        assertFalse(sanitized.contains("Bearer", ignoreCase = true))
        assertFalse(sanitized.contains("eyJhbGci"))
        assertFalse(sanitized.contains("Headers:", ignoreCase = true))
        assertFalse(sanitized.contains("supabase.co"))

        val inlineTokenSanitized = sanitizeSupabaseErrorMessage(
            "Request failed with Authorization=Bearer secret.jwt.token and apikey=abc123"
        )
        assertFalse(inlineTokenSanitized.contains("secret.jwt.token"))
        assertFalse(inlineTokenSanitized.contains("abc123"))
        assertTrue(inlineTokenSanitized.contains("Bearer [REDACTED]"))
        assertTrue(inlineTokenSanitized.contains("apikey=[REDACTED]"))

        assertTrue(isSessionExpiredError(RuntimeException("JWT expired (PGRST301)")))
        assertTrue(isSessionExpiredError(RuntimeException("HTTP 401 Unauthorized")))
        assertFalse(isSessionExpiredError(RuntimeException("new row violates row-level security policy")))
    }

    @Test
    fun repositoryValidationHelpers_enforceSafeIdsAndResourceUrls() {
        assertTrue(SvtRepository.isValidResourceUrlForRules("https://example.supabase.co/storage/v1/object/public/course-resources/a.pdf"))
        assertFalse(SvtRepository.isValidResourceUrlForRules("file:///data/local/tmp/secret.pdf"))
        assertEquals("cls_2bac_svt", SvtRepository.sanitizeId("cls 2bac/svt"))

        val metrics = SvtRepository.computeVideoTrackingMetrics(
            positionSeconds = 95L,
            totalDurationSeconds = 100L,
            resourceDurationSeconds = 100L,
            prevPositionSeconds = 10L,
            prevPercentage = 10.0,
            watchedPercentOverride = null
        )
        assertEquals(95.0, metrics.watchedPercentage, 0.01)
        assertEquals("completed", metrics.status)
    }

    @Test
    fun observeOnDemandFlow_emitsInitialAndRefreshedValuesWithoutFlowInvariantError() = runTest {
        val invalidations = MutableSharedFlow<Set<String>>(extraBufferCapacity = 8)
        var version = 0
        val collected = mutableListOf<String>()

        val job = launch {
            SvtRepository.observeOnDemandFlow("users", invalidations) {
                version += 1
                "snapshot_$version"
            }.take(3).toList(collected)
        }

        testScheduler.advanceUntilIdle()
        invalidations.emit(setOf("classes"))
        testScheduler.advanceUntilIdle()
        invalidations.emit(setOf("users"))
        testScheduler.advanceUntilIdle()
        invalidations.emit(setOf("users"))
        testScheduler.advanceUntilIdle()

        job.join()
        assertEquals(listOf("snapshot_1", "snapshot_2", "snapshot_3"), collected)
    }
}
