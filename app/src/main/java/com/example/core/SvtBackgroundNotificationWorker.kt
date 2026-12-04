package com.example.core

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.model.Enrollment
import com.example.data.model.PrivateMessage
import com.example.data.model.StudentNotification
import com.example.data.model.UserProfile
import com.example.data.offline.LocalSyncCacheStore
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

class SvtBackgroundNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!SupabaseClientProvider.isConfigured) {
            return Result.success()
        }
        val user = SupabaseClientProvider.currentUserOrNull() ?: return Result.success()
        val uid = user.id
        if (uid.isBlank()) return Result.success()

        return try {
            val postgrest = SupabaseClientProvider.client.postgrest
            val syncCache = LocalSyncCacheStore(context)
            val cachedRoleStatus = syncCache.getCachedUserRoleStatus(uid)
            val (role, teacherStatus) = if (cachedRoleStatus != null && cachedRoleStatus.first == "student") {
                cachedRoleStatus
            } else {
                val userProfile = postgrest.from("users")
                    .select(Columns.list("id", "role", "status")) {
                        filter {
                            eq("id", uid)
                        }
                        limit(1)
                    }
                    .decodeList<UserProfile>()
                    .firstOrNull() ?: return Result.success()
                syncCache.saveCachedUserRoleStatus(uid, userProfile.role, userProfile.teacherStatus)
                userProfile.role to userProfile.teacherStatus
            }
            val seenStore = SeenBackgroundNotifStore(context, uid)

            if (role == "student") {
                val unreadNotifs = postgrest.from("student_notifications")
                    .select(Columns.list("id", "title", "body")) {
                        filter {
                            eq("student_id", uid)
                            eq("is_read", false)
                        }
                        limit(WORKER_QUERY_LIMIT)
                    }
                    .decodeList<StudentNotification>()

                val unseen = unreadNotifs.filter { !seenStore.hasSeen("stu_${it.id}") }
                if (unseen.isNotEmpty()) {
                    unseen.take(3).forEachIndexed { index, notif ->
                        val title = notif.title.ifBlank { context.getString(R.string.app_name) }
                        val body = notif.body.ifBlank { context.getString(R.string.notifications_title) }
                        NotificationHelper.showBadgeOrAlertNotification(
                            context = context,
                            title = title,
                            body = body,
                            notificationId = ("stu_${notif.id}".hashCode() and 0x7FFFFFFF) + index
                        )
                    }
                    if (unseen.size > 3) {
                        NotificationHelper.showBadgeOrAlertNotification(
                            context = context,
                            title = context.getString(R.string.app_name),
                            body = context.getString(R.string.bg_notif_more_alerts, unseen.size - 3),
                            notificationId = 90041
                        )
                    }
                    seenStore.markSeen(unseen.map { "stu_${it.id}" })
                }
            } else if (role == "teacher") {
                val isVerifiedAdmin = user.email?.equals(OWNER_ADMIN_EMAIL, ignoreCase = true) == true &&
                    SupabaseClientProvider.isCurrentEmailVerified()
                if (teacherStatus == "approved" || isVerifiedAdmin) {
                    val unreadMsgs = postgrest.from("private_messages")
                        .select(Columns.list("id", "student_name", "sender_role", "content")) {
                            filter {
                                eq("teacher_id", uid)
                                eq("is_read", false)
                            }
                            limit(WORKER_QUERY_LIMIT)
                        }
                        .decodeList<PrivateMessage>()

                    val unseenStudentMsgs = unreadMsgs.filter { msg ->
                        msg.senderRole == "student" && !seenStore.hasSeen("msg_${msg.id}")
                    }
                    if (unseenStudentMsgs.isNotEmpty()) {
                        val latest = unseenStudentMsgs.last()
                        val studentName = latest.studentName.ifBlank { "Élève" }
                        val summary = if (unseenStudentMsgs.size == 1) {
                            latest.content
                        } else {
                            context.getString(R.string.bg_notif_teacher_messages_count, unseenStudentMsgs.size)
                        }
                        NotificationHelper.showBadgeOrAlertNotification(
                            context = context,
                            title = context.getString(R.string.bg_notif_teacher_message_title, studentName),
                            body = summary,
                            notificationId = 90101
                        )
                        seenStore.markSeen(unseenStudentMsgs.map { "msg_${it.id}" })
                    }

                    val pendingEnrolls = postgrest.from("enrollments")
                        .select(Columns.list("id")) {
                            filter {
                                eq("teacher_id", uid)
                                eq("status", "pending")
                            }
                            limit(WORKER_QUERY_LIMIT)
                        }
                        .decodeList<Enrollment>()

                    val unseenEnrolls = pendingEnrolls.filter { !seenStore.hasSeen("enr_${it.id}") }
                    if (unseenEnrolls.isNotEmpty()) {
                        NotificationHelper.showBadgeOrAlertNotification(
                            context = context,
                            title = context.getString(R.string.app_name),
                            body = context.getString(R.string.bg_notif_pending_enrollments, unseenEnrolls.size),
                            notificationId = 90102
                        )
                        seenStore.markSeen(unseenEnrolls.map { "enr_${it.id}" })
                    }
                }

                if (isVerifiedAdmin) {
                    val pendingTeachers = postgrest.from("users")
                        .select(Columns.list("id")) {
                            filter {
                                eq("role", "teacher")
                                eq("status", "pending")
                            }
                            limit(WORKER_QUERY_LIMIT)
                        }
                        .decodeList<UserProfile>()

                    val unseenTeachers = pendingTeachers.filter { !seenStore.hasSeen("tch_${it.id}") }
                    if (unseenTeachers.isNotEmpty()) {
                        NotificationHelper.showBadgeOrAlertNotification(
                            context = context,
                            title = context.getString(R.string.admin_teacher_approvals_title),
                            body = context.getString(R.string.bg_notif_pending_teachers, unseenTeachers.size),
                            notificationId = 90103
                        )
                        seenStore.markSeen(unseenTeachers.map { "tch_${it.id}" })
                    }
                }
            }

            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Background notification check skipped: ${e.message}")
            if (shouldRetryWorkerException(e, runAttemptCount)) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }

    companion object {
        private const val TAG = "SvtBgNotifWorker"
        private const val WORKER_QUERY_LIMIT = 15L
        const val OWNER_ADMIN_EMAIL = "biroukayman@gmail.com"

        internal fun shouldRetryWorkerException(error: Throwable, runAttemptCount: Int): Boolean {
            if (runAttemptCount >= 2) return false
            if (isQuotaExceededError(error)) return false
            return if (isPermissionDeniedError(error)) {
                false
            } else {
                error is java.io.IOException
            }
        }

        internal fun shouldRetryWorkerFirestoreCodeName(codeName: String?, runAttemptCount: Int): Boolean {
            if (runAttemptCount >= 2) return false
            return when (codeName) {
                "RESOURCE_EXHAUSTED",
                "PERMISSION_DENIED",
                "UNAUTHENTICATED",
                "FAILED_PRECONDITION",
                "INVALID_ARGUMENT",
                "NOT_FOUND",
                "ALREADY_EXISTS" -> false
                "UNAVAILABLE",
                "DEADLINE_EXCEEDED",
                "ABORTED" -> true
                else -> false
            }
        }
    }
}

internal class SeenBackgroundNotifStore(context: Context, uid: String) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "bioterre_bg_seen_$uid",
        Context.MODE_PRIVATE
    )

    fun hasSeen(key: String): Boolean {
        val current = prefs.getStringSet(KEY_IDS, emptySet()) ?: emptySet()
        return key in current
    }

    fun markSeen(keys: List<String>) {
        if (keys.isEmpty()) return
        val existing = prefs.getStringSet(KEY_IDS, emptySet())?.toMutableList() ?: mutableListOf()
        keys.forEach { k ->
            if (k !in existing) existing.add(k)
        }
        val trimmed = if (existing.size > 300) existing.takeLast(300) else existing
        prefs.edit().putStringSet(KEY_IDS, trimmed.toSet()).apply()
    }

    companion object {
        private const val KEY_IDS = "seen_ids"
    }
}

object NotificationSyncScheduler {
    private const val PERIODIC_WORK_NAME = "bioterre_bg_notifications_periodic"
    private const val ONESHOT_WORK_NAME = "bioterre_bg_notifications_immediate"
    private const val SYNC_META_PREFS = "bioterre_bg_sync_meta"
    private const val KEY_LAST_LEAVE_CHECK_MS = "last_leave_check_ms"
    internal const val LEAVE_CHECK_COOLDOWN_MS = 2L * 60L * 60L * 1000L

    internal fun shouldScheduleLeaveCheck(
        nowMs: Long,
        lastScheduledMs: Long,
        cooldownMs: Long = LEAVE_CHECK_COOLDOWN_MS
    ): Boolean {
        return lastScheduledMs <= 0L || (nowMs - lastScheduledMs) >= cooldownMs
    }

    fun schedulePeriodicSync(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<SvtBackgroundNotificationWorker>(
            240, TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun scheduleBackgroundCheckOnLeave(context: Context) {
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(SYNC_META_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastMs = prefs.getLong(KEY_LAST_LEAVE_CHECK_MS, 0L)
        if (!shouldScheduleLeaveCheck(now, lastMs)) {
            return
        }
        prefs.edit().putLong(KEY_LAST_LEAVE_CHECK_MS, now).apply()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = OneTimeWorkRequestBuilder<SvtBackgroundNotificationWorker>()
            .setConstraints(constraints)
            .setInitialDelay(45, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(appCtx).enqueueUniqueWork(
            ONESHOT_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelAll(context: Context) {
        val wm = WorkManager.getInstance(context.applicationContext)
        wm.cancelUniqueWork(PERIODIC_WORK_NAME)
        wm.cancelUniqueWork(ONESHOT_WORK_NAME)
    }
}
