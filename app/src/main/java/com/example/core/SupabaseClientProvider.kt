package com.example.core

import com.example.BuildConfig
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.MemorySessionManager
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.serializer.KotlinXSerializer
import io.github.jan.supabase.storage.Storage
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

object SupabaseClientProvider {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    val supabaseUrl: String
        get() = runCatching { BuildConfig.SUPABASE_URL.trim() }.getOrDefault("")

    val supabaseAnonKey: String
        get() = runCatching { BuildConfig.SUPABASE_ANON_KEY.trim() }.getOrDefault("")

    val isConfigured: Boolean
        get() {
            val url = supabaseUrl
            val key = supabaseAnonKey
            return url.startsWith("https://", ignoreCase = true) &&
                url.contains(".supabase.") &&
                !url.contains("YOUR_PROJECT", ignoreCase = true) &&
                key.length >= 20 &&
                !key.contains("YOUR_SUPABASE", ignoreCase = true)
        }

    val client: SupabaseClient by lazy {
        check(isConfigured) {
            "Supabase is not configured. Set SUPABASE_URL and SUPABASE_ANON_KEY in AI Studio Secrets."
        }
        createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabaseAnonKey
        ) {
            defaultSerializer = KotlinXSerializer(json)
            install(Auth) {
                alwaysAutoRefresh = true
                autoLoadFromStorage = true
                autoSaveToStorage = true
            }
            install(Postgrest)
            install(Storage)
            install(Realtime)
        }
    }

    fun createEphemeralProvisionerClient(): SupabaseClient {
        check(isConfigured) {
            "Supabase is not configured. Set SUPABASE_URL and SUPABASE_ANON_KEY in AI Studio Secrets."
        }
        return createSupabaseClient(
            supabaseUrl = supabaseUrl,
            supabaseKey = supabaseAnonKey
        ) {
            defaultSerializer = KotlinXSerializer(json)
            install(Auth) {
                alwaysAutoRefresh = false
                autoLoadFromStorage = false
                autoSaveToStorage = false
                sessionManager = MemorySessionManager()
            }
            install(Postgrest)
        }
    }

    sealed interface AuthSessionState {
        data object Initializing : AuthSessionState
        data object SignedOut : AuthSessionState
        data class SignedIn(val user: UserInfo) : AuthSessionState
    }

    fun authSessionStateFlow(): Flow<AuthSessionState> {
        return client.auth.sessionStatus
            .map { status ->
                when (status) {
                    is SessionStatus.Authenticated -> {
                        val u = status.session.user ?: client.auth.currentUserOrNull()
                        if (u != null) AuthSessionState.SignedIn(u) else AuthSessionState.SignedOut
                    }
                    is SessionStatus.NotAuthenticated -> AuthSessionState.SignedOut
                    is SessionStatus.RefreshFailure -> {
                        val u = client.auth.currentUserOrNull()
                        if (u != null) AuthSessionState.SignedIn(u) else AuthSessionState.SignedOut
                    }
                    is SessionStatus.Initializing -> {
                        val u = client.auth.currentUserOrNull()
                        if (u != null) AuthSessionState.SignedIn(u) else AuthSessionState.Initializing
                    }
                }
            }
            .distinctUntilChanged { old, new ->
                when {
                    old is AuthSessionState.SignedIn && new is AuthSessionState.SignedIn ->
                        old.user.id == new.user.id && old.user.email == new.user.email
                    else -> old::class == new::class
                }
            }
    }

    fun authStateFlow(): Flow<UserInfo?> {
        return client.auth.sessionStatus
            .map { status ->
                when (status) {
                    is SessionStatus.Authenticated -> status.session.user ?: client.auth.currentUserOrNull()
                    is SessionStatus.NotAuthenticated -> null
                    is SessionStatus.RefreshFailure -> client.auth.currentUserOrNull()
                    is SessionStatus.Initializing -> client.auth.currentUserOrNull()
                }
            }
            .distinctUntilChanged { old, new -> old?.id == new?.id && old?.email == new?.email }
    }

    fun currentUserOrNull(): UserInfo? {
        if (!isConfigured) return null
        return runCatching {
            client.auth.currentSessionOrNull()?.user ?: client.auth.currentUserOrNull()
        }.getOrNull()
    }

    fun currentUserIdOrNull(): String? = currentUserOrNull()?.id

    fun currentUserEmailOrNull(): String? = currentUserOrNull()?.email

    fun isCurrentEmailVerified(): Boolean {
        val user = currentUserOrNull() ?: return false
        return user.emailConfirmedAt != null || user.confirmedAt != null
    }

    fun displayNameForUser(user: UserInfo?): String {
        if (user == null) return ""
        val meta = user.userMetadata
        val raw = meta?.get("full_name")?.toString()?.trim('"')
            ?: meta?.get("name")?.toString()?.trim('"')
            ?: ""
        return raw.trim()
    }

    suspend fun signInWithEmail(email: String, password: String): UserInfo? {
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        return client.auth.currentSessionOrNull()?.user ?: client.auth.currentUserOrNull()
    }

    suspend fun signUpWithEmail(
        email: String,
        password: String,
        fullName: String? = null
    ): UserInfo? {
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            if (!fullName.isNullOrBlank()) {
                data = buildJsonObject {
                    put("full_name", fullName.trim())
                }
            }
        }
        return client.auth.currentSessionOrNull()?.user ?: client.auth.currentUserOrNull()
    }

    suspend fun signOut() {
        if (!isConfigured) return
        runCatching { client.auth.signOut() }
    }

    suspend fun refreshSession() {
        runCatching { client.auth.refreshCurrentSession() }
        runCatching { client.auth.retrieveUserForCurrentSession(updateSession = true) }
    }

    suspend fun updatePassword(newPassword: String) {
        client.auth.updateUser {
            password = newPassword
        }
    }

    suspend fun updateEmail(newEmail: String) {
        client.auth.updateUser {
            email = newEmail.trim()
        }
    }

    suspend fun sendPasswordReset(email: String) {
        client.auth.resetPasswordForEmail(email.trim())
    }

    suspend fun resendVerificationEmail(email: String) {
        client.auth.resendEmail(OtpType.Email.SIGNUP, email.trim())
    }

    suspend fun verifyCurrentPassword(email: String, currentPassword: String) {
        val tempClient = createEphemeralProvisionerClient()
        try {
            tempClient.auth.signInWith(Email) {
                this.email = email.trim()
                this.password = currentPassword
            }
        } finally {
            withContext(NonCancellable) {
                runCatching { tempClient.auth.signOut() }
                runCatching { tempClient.close() }
            }
        }
    }
}
