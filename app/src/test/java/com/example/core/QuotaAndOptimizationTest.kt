package com.example.core

import com.example.data.ai.SvtAiRepository
import com.example.data.model.SvtTimestamp
import com.example.data.model.VideoTracking
import com.example.data.repository.SvtRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class QuotaAndOptimizationTest {

    @Test
    fun isQuotaExceededError_detectsResourceExhaustedAndRateLimitMessages() {
        assertTrue(isQuotaExceededError(RuntimeException("RESOURCE_EXHAUSTED: limit reached")))
        assertTrue(
            isQuotaExceededError(
                IllegalStateException("Wrapper", RuntimeException("Quota exceeded for project"))
            )
        )
        assertTrue(isQuotaExceededError(RuntimeException("Free daily quota reached")))
        assertTrue(isQuotaExceededError(RuntimeException("HTTP 429 Too Many Requests")))
        assertTrue(isQuotaExceededError(RuntimeException("Too many attempts, please wait")))
        assertTrue(isQuotaExceededError(RuntimeException("API rate limit exceeded")))

        assertFalse(isQuotaExceededError(RuntimeException("PERMISSION_DENIED: Missing permissions")))
        assertFalse(isQuotaExceededError(IOException("Network unavailable")))
        assertFalse(isQuotaExceededError(null))
    }

    @Test
    fun isPermissionDeniedError_detectsPermissionDeniedMessages() {
        assertTrue(isPermissionDeniedError(RuntimeException("PERMISSION_DENIED")))
        assertTrue(
            isPermissionDeniedError(
                IllegalStateException(
                    "Operation failed",
                    RuntimeException("Missing or insufficient permissions.")
                )
            )
        )
        assertFalse(isPermissionDeniedError(RuntimeException("RESOURCE_EXHAUSTED")))
        assertFalse(isPermissionDeniedError(IOException("Network reset")))
        assertFalse(isPermissionDeniedError(null))
    }

    @Test
    fun isAppCheckOrTokenError_doesNotMisclassifyQuotaErrorsAsAppCheck() {
        val rateLimitedRecaptcha = IllegalStateException("App Check failed: Too many attempts")
        assertFalse(SvtAiRepository.isAppCheckOrTokenError(rateLimitedRecaptcha))

        val quotaWrapped = IllegalStateException(
            "reCAPTCHA error",
            RuntimeException("RESOURCE_EXHAUSTED: Quota exceeded")
        )
        assertFalse(SvtAiRepository.isAppCheckOrTokenError(quotaWrapped))

        assertTrue(isAppCheckError(RuntimeException("An internal error has occurred. [ Firebase App Check token is invalid. ]")))
        assertFalse(isAppCheckError(RuntimeException("ERROR_INVALID_CREDENTIAL")))
    }

    @Test
    fun buildDefinitionCacheKey_normalizesCaseWhitespaceAndLanguage() {
        val fr1 = SvtAiRepository.buildDefinitionCacheKey("  Mitose  ", AppLanguage.FR)
        val fr2 = SvtAiRepository.buildDefinitionCacheKey("mitose", AppLanguage.FR)
        val en = SvtAiRepository.buildDefinitionCacheKey("mitose", AppLanguage.EN)

        assertEquals(fr1, fr2)
        assertNotEquals(fr1, en)
    }

    @Test
    fun shouldRetryWorkerFirestoreCodeName_stopsOnQuotaAndPermissionErrorsAndRetriesTransient() {
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("RESOURCE_EXHAUSTED", 0))
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("PERMISSION_DENIED", 0))
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("UNAUTHENTICATED", 0))
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("INVALID_ARGUMENT", 0))

        assertTrue(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("UNAVAILABLE", 0))
        assertTrue(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("DEADLINE_EXCEEDED", 1))
        assertTrue(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("ABORTED", 0))

        // Exhausted max retry attempts
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("UNAVAILABLE", 2))
        assertFalse(SvtBackgroundNotificationWorker.shouldRetryWorkerFirestoreCodeName("DEADLINE_EXCEEDED", 2))
    }

    @Test
    fun shouldRetryWorkerException_stopsOnQuotaAndPermissionAndRetriesIo() {
        assertFalse(
            SvtBackgroundNotificationWorker.shouldRetryWorkerException(
                RuntimeException("HTTP 429 Too Many Requests"),
                0
            )
        )
        assertFalse(
            SvtBackgroundNotificationWorker.shouldRetryWorkerException(
                RuntimeException("Missing or insufficient permissions"),
                0
            )
        )
        assertTrue(
            SvtBackgroundNotificationWorker.shouldRetryWorkerException(
                IOException("Connection reset"),
                0
            )
        )
        assertFalse(
            SvtBackgroundNotificationWorker.shouldRetryWorkerException(
                IOException("Connection reset"),
                2
            )
        )
    }

    @Test
    fun shouldScheduleLeaveCheck_enforcesCooldownWindow() {
        val cooldown = NotificationSyncScheduler.LEAVE_CHECK_COOLDOWN_MS
        assertTrue(NotificationSyncScheduler.shouldScheduleLeaveCheck(nowMs = 1_000L, lastScheduledMs = 0L))
        assertFalse(
            NotificationSyncScheduler.shouldScheduleLeaveCheck(
                nowMs = 1_000_000L + cooldown - 1L,
                lastScheduledMs = 1_000_000L
            )
        )
        assertTrue(
            NotificationSyncScheduler.shouldScheduleLeaveCheck(
                nowMs = 1_000_000L + cooldown,
                lastScheduledMs = 1_000_000L
            )
        )
    }

    @Test
    fun repositoryValidationHelpers_enforceRuleConstraints() {
        assertEquals("stu_123_abc", SvtRepository.sanitizeId("stu@123/abc"))
        assertEquals(10, SvtRepository.sanitizeId("a".repeat(25), maxLen = 10).length)

        assertEquals("Anonyme", SvtRepository.clampMinMax("   ", fallback = "Anonyme", minLen = 2, maxLen = 20))
        assertEquals("A_", SvtRepository.clampMinMax("A", fallback = "Anonyme", minLen = 2, maxLen = 20))
        assertEquals("12345", SvtRepository.clampMinMax("12345678", fallback = "x", minLen = 1, maxLen = 5))

        assertTrue(SvtRepository.isValidResourceUrlForRules("https://example.com/course.pdf"))
        assertTrue(SvtRepository.isValidResourceUrlForRules("firestore://resource_chunks/res_123?ext=pdf"))
        assertFalse(SvtRepository.isValidResourceUrlForRules("http://insecure.example.com/a.pdf"))
        assertFalse(SvtRepository.isValidResourceUrlForRules("bioterre-chunk://firestore/res_123"))
        assertFalse(SvtRepository.isValidResourceUrlForRules("file:///data/local/tmp/a.pdf"))
    }

    @Test
    fun shouldSkipVideoTrackingSync_skipsRedundantUpdatesAndAllowsMeaningfulProgress() {
        val existingPartial = VideoTracking(
            id = "res1_stu1",
            resourceId = "res1",
            maxPositionSeconds = 20L,
            durationSeconds = 100L,
            watchedPercentage = 20.0,
            status = "partial"
        )
        val tinyAdvance = SvtRepository.VideoTrackingMetrics(
            durationSeconds = 100L,
            maxPositionSeconds = 22L,
            watchedPercentage = 22.0,
            status = "partial"
        )
        val meaningfulAdvance = SvtRepository.VideoTrackingMetrics(
            durationSeconds = 100L,
            maxPositionSeconds = 30L,
            watchedPercentage = 30.0,
            status = "partial"
        )
        val newlyCompleted = SvtRepository.VideoTrackingMetrics(
            durationSeconds = 100L,
            maxPositionSeconds = 90L,
            watchedPercentage = 90.0,
            status = "completed"
        )

        assertFalse(SvtRepository.shouldSkipVideoTrackingSync(null, tinyAdvance))
        assertTrue(SvtRepository.shouldSkipVideoTrackingSync(existingPartial, tinyAdvance))
        assertFalse(SvtRepository.shouldSkipVideoTrackingSync(existingPartial, meaningfulAdvance))
        assertFalse(SvtRepository.shouldSkipVideoTrackingSync(existingPartial, newlyCompleted))

        val alreadyFull = existingPartial.copy(
            maxPositionSeconds = 100L,
            watchedPercentage = 100.0,
            status = "completed"
        )
        assertTrue(
            SvtRepository.shouldSkipVideoTrackingSync(
                alreadyFull,
                newlyCompleted.copy(maxPositionSeconds = 100L, watchedPercentage = 100.0)
            )
        )
    }

    @Test
    fun rowVersionHeader_normalizesPostgresAndKotlinTimestampTokens() {
        val parsed = SvtTimestamp.parseOrNull("2026-12-04T10:15:30.123Z")
        val header = RowVersionHeader(
            id = "row_1",
            updatedAt = "2026-12-04T10:15:30.123456+00:00"
        )
        assertEquals(
            RowVersionHeader.buildItemToken(updatedAt = parsed),
            header.versionToken()
        )

        val msgHeader = RowVersionHeader(
            id = "msg_1",
            createdAt = "2026-12-04T10:15:30.500+00:00",
            isRead = true
        )
        assertEquals(
            RowVersionHeader.buildItemToken(
                createdAt = SvtTimestamp.parseOrNull("2026-12-04T10:15:30.500Z"),
                isRead = true
            ),
            msgHeader.versionToken()
        )
    }

    @Test
    fun deltaSyncPlanner_plansOnlyChangedAddedAndDeletedRows() {
        val ts1 = SvtTimestamp.parseOrNull("2026-12-01T08:00:00.000Z")
        val ts2 = SvtTimestamp.parseOrNull("2026-12-01T09:00:00.000Z")
        val ts3 = SvtTimestamp.parseOrNull("2026-12-01T10:00:00.000Z")

        val cached = mapOf(
            "a" to RowVersionHeader.buildItemToken(updatedAt = ts1),
            "b" to RowVersionHeader.buildItemToken(updatedAt = ts2),
            "c" to RowVersionHeader.buildItemToken(updatedAt = ts3)
        )
        val headersUnchanged = listOf(
            RowVersionHeader(id = "a", updatedAt = "2026-12-01T08:00:00.000+00:00"),
            RowVersionHeader(id = "b", updatedAt = "2026-12-01T09:00:00.000+00:00"),
            RowVersionHeader(id = "c", updatedAt = "2026-12-01T10:00:00.000+00:00")
        )
        val noChangesPlan = DeltaSyncPlanner.plan(cached, headersUnchanged)
        assertFalse(noChangesPlan.hasRemoteChanges)
        assertTrue(noChangesPlan.idsToFetch.isEmpty())
        assertTrue(noChangesPlan.deletedIds.isEmpty())

        val headersChanged = listOf(
            RowVersionHeader(id = "a", updatedAt = "2026-12-01T08:00:00.000+00:00"),
            RowVersionHeader(id = "b", updatedAt = "2026-12-01T11:30:00.000+00:00"),
            RowVersionHeader(id = "d", updatedAt = "2026-12-01T12:00:00.000+00:00")
        )
        val changedPlan = DeltaSyncPlanner.plan(cached, headersChanged)
        assertTrue(changedPlan.hasRemoteChanges)
        assertEquals(listOf("b", "d"), changedPlan.idsToFetch)
        assertEquals(setOf("c"), changedPlan.deletedIds)

        val merged = DeltaSyncPlanner.mergeDelta(
            cachedItems = listOf("a" to 1, "b" to 2, "c" to 3),
            fetchedItems = listOf("b" to 20, "d" to 40),
            deletedIds = changedPlan.deletedIds,
            idSelector = { it.first }
        )
        assertEquals(listOf("a" to 1, "b" to 20, "d" to 40), merged)
    }

    @Test
    fun cacheTtlPolicy_enforcesFreshnessInvalidationAndManualForce() {
        val t0 = 1_000_000L
        assertTrue(CacheTtlPolicy.isFresh(t0, t0 + 1_000L, CacheTtlPolicy.TTL_STUDENT_STATIC_CATALOG_MS))
        assertFalse(CacheTtlPolicy.isFresh(t0, t0 + CacheTtlPolicy.TTL_STUDENT_STATIC_CATALOG_MS, CacheTtlPolicy.TTL_STUDENT_STATIC_CATALOG_MS))
        assertFalse(CacheTtlPolicy.isFresh(t0, t0 + 1_000L, CacheTtlPolicy.TTL_PENDING_STATE_MS))
        assertFalse(CacheTtlPolicy.isFresh(t0, t0 + 1_000L, CacheTtlPolicy.TTL_STUDENT_USER_DATA_MS, lastInvalidatedAtMs = t0 + 500L))
        assertFalse(CacheTtlPolicy.isFresh(t0, t0 + 1_000L, CacheTtlPolicy.TTL_STUDENT_USER_DATA_MS, forceRefresh = true))
    }

    @Test
    fun quotaBackoffGuard_blocksDuringCooldownAndResetsCleanly() {
        val guard = QuotaBackoffGuard(defaultCooldownMs = 90_000L)
        assertFalse(guard.isBlocked(nowMs = 1_000L))
        guard.tripCooldown(nowMs = 1_000L)
        assertTrue(guard.isBlocked(nowMs = 1_000L))
        assertTrue(guard.isBlocked(nowMs = 90_999L))
        assertFalse(guard.isBlocked(nowMs = 91_000L))

        guard.tripCooldown(nowMs = 100_000L)
        assertTrue(guard.isBlocked(nowMs = 101_000L))
        guard.reset()
        assertFalse(guard.isBlocked(nowMs = 101_000L))
    }

    @Test
    fun authSessionDraft_identifiesSyntheticAndDefaultTaalimEmails() {
        assertTrue(AuthSessionDraft.isSyntheticOrDefaultStudentEmail(null, "K123456"))
        assertTrue(AuthSessionDraft.isSyntheticOrDefaultStudentEmail("", "K123456"))
        assertTrue(AuthSessionDraft.isSyntheticOrDefaultStudentEmail("massar.k123456@student.bioterre.svt", "K123456"))
        assertTrue(AuthSessionDraft.isSyntheticOrDefaultStudentEmail("k123456@taalim.ma", "K123456"))
        assertFalse(AuthSessionDraft.isSyntheticOrDefaultStudentEmail("eleve.svt@gmail.com", "K123456"))
    }
}
