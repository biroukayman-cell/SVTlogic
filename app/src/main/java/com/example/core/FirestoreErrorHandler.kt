package com.example.core

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.R
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun isQuotaExceededError(error: Throwable?): Boolean {
    if (error == null) return false
    return generateSequence(error) { it.cause }.any { cause ->
        val msg = cause.message.orEmpty()
        msg.contains("RESOURCE_EXHAUSTED", ignoreCase = true) ||
            msg.contains("Quota exceeded", ignoreCase = true) ||
            msg.contains("free daily", ignoreCase = true) ||
            msg.contains("quota metric", ignoreCase = true) ||
            msg.contains("rate limit", ignoreCase = true) ||
            msg.contains("Too many requests", ignoreCase = true) ||
            msg.contains("Too many attempts", ignoreCase = true) ||
            msg.contains("HTTP 429", ignoreCase = true) ||
            msg.contains("429 Too Many Requests", ignoreCase = true) ||
            msg.contains("over_request_rate_limit", ignoreCase = true)
    }
}

fun isPermissionDeniedError(error: Throwable?): Boolean {
    if (error == null) return false
    return generateSequence(error) { it.cause }.any { cause ->
        if (cause is PostgrestRestException) {
            val code = cause.code.orEmpty()
            if (code == "42501" || cause.statusCode == 401 || cause.statusCode == 403) {
                return@any true
            }
        }
        val msg = cause.message.orEmpty()
        msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
            msg.contains("Missing or insufficient permissions", ignoreCase = true) ||
            msg.contains("row-level security", ignoreCase = true) ||
            msg.contains("42501", ignoreCase = true) ||
            msg.contains("permission denied", ignoreCase = true) ||
            msg.contains("JWT expired", ignoreCase = true) ||
            msg.contains("HTTP 401", ignoreCase = true) ||
            msg.contains("HTTP 403", ignoreCase = true)
    }
}

fun isAppCheckError(error: Throwable?): Boolean {
    if (error == null) return false
    return generateSequence(error) { it.cause }.any { cause ->
        val msg = cause.message.orEmpty()
        msg.contains("App Check", ignoreCase = true) ||
            msg.contains("app_check", ignoreCase = true) ||
            msg.contains("attestation", ignoreCase = true) ||
            msg.contains("recaptcha", ignoreCase = true)
    }
}

fun isSessionExpiredError(error: Throwable?): Boolean {
    if (error == null) return false
    return generateSequence(error) { it.cause }.any { cause ->
        if (cause is PostgrestRestException &&
            (cause.statusCode == 401 || cause.code.equals("PGRST301", ignoreCase = true))
        ) {
            return@any true
        }
        val msg = cause.message.orEmpty()
        msg.contains("JWT expired", ignoreCase = true) ||
            msg.contains("PGRST301", ignoreCase = true) ||
            msg.contains("invalid JWT", ignoreCase = true) ||
            msg.contains("HTTP 401", ignoreCase = true)
    }
}

fun isMissingSchemaTableError(error: Throwable?): Boolean {
    if (error == null) return false
    return generateSequence(error) { it.cause }.any { cause ->
        if (cause is PostgrestRestException &&
            (cause.code.equals("PGRST205", ignoreCase = true) ||
                cause.code.equals("42P01", ignoreCase = true))
        ) {
            return@any true
        }
        val msg = cause.message.orEmpty()
        msg.contains("PGRST205", ignoreCase = true) ||
            msg.contains("Could not find the table", ignoreCase = true) ||
            msg.contains("schema cache", ignoreCase = true) ||
            (msg.contains("relation ", ignoreCase = true) &&
                msg.contains("does not exist", ignoreCase = true))
    }
}

fun sanitizeSupabaseErrorMessage(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    var cleaned = raw
    cleaned = cleaned.replace(Regex("(?is)\\r?\\n?\\s*URL\\s*:.*$"), "")
    cleaned = cleaned.replace(Regex("(?is)\\r?\\n?\\s*Headers\\s*:.*$"), "")
    cleaned = cleaned.replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer [REDACTED]")
    cleaned = cleaned.replace(
        Regex("(?i)(apikey|token|access_token|refresh_token)=([^&\\s\\]]+)"),
        "$1=[REDACTED]"
    )
    cleaned = cleaned.replace(Regex("https?://[^\\s]+"), "[URL]")
    return cleaned.trim()
}

fun userFriendlyFirestoreErrorMessage(
    context: Context,
    error: Throwable,
    fallback: String,
    isSelfProfileRead: Boolean = false
): String {
    if (isQuotaExceededError(error)) {
        return context.getString(R.string.quota_exceeded_error)
    }
    if (isAppCheckError(error)) {
        resetCachedAppCheckToken(context)
        return context.getString(R.string.auth_error_app_check)
    }
    if (isMissingSchemaTableError(error)) {
        return context.getString(R.string.supabase_schema_missing_error)
    }
    if (isSessionExpiredError(error)) {
        return context.getString(R.string.auth_session_expired_error)
    }
    if (isPermissionDeniedError(error)) {
        return context.getString(
            if (isSelfProfileRead) R.string.profile_permission_denied_diagnostic
            else R.string.permission_denied_error
        )
    }
    val sanitizedMessage = sanitizeSupabaseErrorMessage(error.localizedMessage ?: error.message)
    if (sanitizedMessage.isNotBlank()) return sanitizedMessage
    val sanitizedFallback = sanitizeSupabaseErrorMessage(fallback)
    return sanitizedFallback.ifBlank { context.getString(R.string.permission_denied_error) }
}

internal fun resolveRoleErrorText(
    isStudent: Boolean,
    studentUnavailableMessage: String,
    teacherDetailedMessage: String
): String = if (isStudent) studentUnavailableMessage else teacherDetailedMessage

fun studentSafeErrorMessage(
    context: Context,
    isStudent: Boolean,
    detailedMessage: String
): String = resolveRoleErrorText(
    isStudent = isStudent,
    studentUnavailableMessage = context.getString(R.string.student_system_unavailable_error),
    teacherDetailedMessage = detailedMessage
)

fun userFriendlyErrorForRole(
    context: Context,
    error: Throwable,
    fallback: String,
    isStudent: Boolean,
    isSelfProfileRead: Boolean = false
): String {
    if (isStudent) {
        return context.getString(R.string.student_system_unavailable_error)
    }
    return userFriendlyFirestoreErrorMessage(
        context = context,
        error = error,
        fallback = fallback,
        isSelfProfileRead = isSelfProfileRead
    )
}

private fun maskEmailForLogs(email: String?): String? {
    val clean = email?.trim().orEmpty()
    if (clean.isEmpty()) return null
    val atIdx = clean.indexOf('@')
    if (atIdx <= 1) return "***"
    val prefix = clean.substring(0, 2)
    val domain = clean.substring(atIdx)
    return "$prefix***$domain"
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is PostgrestRestException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = SupabaseClientProvider.currentUserOrNull()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.id?.take(8)?.plus("…"))
        put("email", maskEmailForLogs(currentUser?.email))
        put("emailVerified", SupabaseClientProvider.isCurrentEmailVerified())
    }

    val safeErrorMessage = sanitizeSupabaseErrorMessage(rootError.message ?: rootError.toString())
        .ifBlank { rootError::class.java.simpleName }

    val errorInfoJson = JSONObject().apply {
        put("error", safeErrorMessage)
        put("operationType", operationType.value)
        put("path", path)
        if (BuildConfig.DEBUG) {
            put("authInfo", authInfoJson)
        }
    }

    val jsonString = errorInfoJson.toString()
    if (BuildConfig.DEBUG) {
        Log.e("SupabaseError", "Supabase Error: $jsonString")
    } else {
        Log.e("SupabaseError", "Supabase ${operationType.value} failed on ${path ?: "unknown"}")
    }
    return jsonString
}
