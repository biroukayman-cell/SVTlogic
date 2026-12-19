package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val TOKEN_STORE_PREFIX = "com.google.firebase.appcheck.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val HARNESS_DEBUG_TOKEN_KEY = "aistudio_harness_debug_token_configured"
private const val LAST_MODE_PREFS_NAME = "bioterre_appcheck_meta"
private const val LAST_MODE_KEY = "last_appcheck_mode_"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

internal enum class AppCheckProviderMode {
    DEBUG_HARNESS,
    RECAPTCHA,
    DEBUG_FALLBACK,
    NONE
}

@Volatile
internal var activeAppCheckMode: AppCheckProviderMode = AppCheckProviderMode.NONE
    private set

internal fun appCheckDiagnosticTag(): String {
    return "mode=${activeAppCheckMode.name}, v=${BuildConfig.VERSION_CODE}"
}

internal fun isProbablyEmulator(): Boolean {
    val fingerprint = Build.FINGERPRINT.orEmpty()
    val model = Build.MODEL.orEmpty()
    val manufacturer = Build.MANUFACTURER.orEmpty()
    val brand = Build.BRAND.orEmpty()
    val device = Build.DEVICE.orEmpty()
    val product = Build.PRODUCT.orEmpty()
    val hardware = Build.HARDWARE.orEmpty()
    return (brand.startsWith("generic") && device.startsWith("generic")) ||
        fingerprint.startsWith("generic") ||
        fingerprint.startsWith("unknown") ||
        fingerprint.contains("emulator", ignoreCase = true) ||
        hardware.contains("goldfish", ignoreCase = true) ||
        hardware.contains("ranchu", ignoreCase = true) ||
        hardware.contains("cutf", ignoreCase = true) ||
        model.contains("google_sdk", ignoreCase = true) ||
        model.contains("Emulator", ignoreCase = true) ||
        model.contains("Android SDK built for", ignoreCase = true) ||
        manufacturer.contains("Genymotion", ignoreCase = true) ||
        product.contains("sdk_gphone", ignoreCase = true) ||
        product.contains("google_sdk", ignoreCase = true) ||
        product.contains("sdk_x86", ignoreCase = true) ||
        product.contains("emulator", ignoreCase = true) ||
        product.contains("simulator", ignoreCase = true)
}

internal fun clearAppCheckTokenStore(context: Context, persistenceKey: String) {
    runCatching {
        context.getSharedPreferences("$TOKEN_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }
}

internal fun resolveAppCheckMode(
    isDebugBuild: Boolean,
    intentDebugToken: String?,
    hasPersistedHarnessToken: Boolean,
    recaptchaSiteKey: String,
    isEmulator: Boolean = false
): AppCheckProviderMode {
    if (isDebugBuild && (!intentDebugToken.isNullOrEmpty() || hasPersistedHarnessToken)) {
        return AppCheckProviderMode.DEBUG_HARNESS
    }
    if (isDebugBuild && isEmulator) {
        return AppCheckProviderMode.DEBUG_FALLBACK
    }
    if (recaptchaSiteKey.isNotBlank()) {
        return AppCheckProviderMode.RECAPTCHA
    }
    return if (isDebugBuild) AppCheckProviderMode.DEBUG_FALLBACK else AppCheckProviderMode.NONE
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }

        val persistenceKey = FirebaseApp.getInstance().persistenceKey
        val prefs = context.getSharedPreferences(
            "$DEBUG_STORE_PREFIX$persistenceKey",
            Context.MODE_PRIVATE
        )

        val debugToken = if (BuildConfig.DEBUG) intent?.getStringExtra(DEBUG_TOKEN_EXTRA) else null
        if (BuildConfig.DEBUG && !debugToken.isNullOrEmpty()) {
            // Synchronous commit() is required before DebugAppCheckProviderFactory reads it.
            prefs.edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .putBoolean(HARNESS_DEBUG_TOKEN_KEY, true)
                .commit()
            Log.d(TAG, "App Check debug secret configured successfully.")
        }

        val hasPersistedHarnessToken = BuildConfig.DEBUG &&
            prefs.getBoolean(HARNESS_DEBUG_TOKEN_KEY, false) &&
            !prefs.getString(DEBUG_SECRET_KEY, null).isNullOrBlank()

        val resId = context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            context.packageName
        )
        val siteKey = if (resId != 0) context.getString(resId).trim() else ""

        val resolvedMode = resolveAppCheckMode(
            isDebugBuild = BuildConfig.DEBUG,
            intentDebugToken = debugToken,
            hasPersistedHarnessToken = hasPersistedHarnessToken,
            recaptchaSiteKey = siteKey,
            isEmulator = isProbablyEmulator()
        )
        activeAppCheckMode = resolvedMode

        val metaPrefs = context.getSharedPreferences(LAST_MODE_PREFS_NAME, Context.MODE_PRIVATE)
        val metaKey = "$LAST_MODE_KEY$persistenceKey"
        val previousModeName = metaPrefs.getString(metaKey, null)
        if (previousModeName != resolvedMode.name) {
            clearAppCheckTokenStore(context, persistenceKey)
            if (resolvedMode == AppCheckProviderMode.RECAPTCHA && !hasPersistedHarnessToken) {
                prefs.edit().clear().commit()
            }
            metaPrefs.edit().putString(metaKey, resolvedMode.name).commit()
        }

        when (resolvedMode) {
            AppCheckProviderMode.DEBUG_HARNESS -> {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
                Log.d(TAG, "DebugAppCheckProviderFactory installed.")
            }
            AppCheckProviderMode.RECAPTCHA -> {
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                )
                Log.d(TAG, "RecaptchaAppCheckProviderFactory installed (debug=${BuildConfig.DEBUG}).")
            }
            AppCheckProviderMode.DEBUG_FALLBACK -> {
                Log.d(TAG, "Using DebugAppCheckProviderFactory (debug fallback / emulator).")
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                    DebugAppCheckProviderFactory.getInstance()
                )
            }
            AppCheckProviderMode.NONE -> {
                Log.e(TAG, "recaptcha_site_key string resource not found or blank in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}

fun resetCachedAppCheckToken(context: Context) {
    runCatching {
        val app = if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        } else {
            FirebaseApp.getInstance()
        } ?: return
        clearAppCheckTokenStore(context.applicationContext, app.persistenceKey)
        FirebaseAppCheck.getInstance(app).getAppCheckToken(true)
    }
}

fun installAppCheckForSecondaryApp(context: Context, secondaryApp: FirebaseApp) {
    runCatching {
        val appContext = context.applicationContext
        val persistenceKey = runCatching { FirebaseApp.getInstance().persistenceKey }.getOrDefault("")
        val prefs = if (persistenceKey.isNotEmpty()) {
            appContext.getSharedPreferences("$DEBUG_STORE_PREFIX$persistenceKey", Context.MODE_PRIVATE)
        } else {
            null
        }
        val hasPersistedHarnessToken = BuildConfig.DEBUG &&
            prefs?.getBoolean(HARNESS_DEBUG_TOKEN_KEY, false) == true &&
            !prefs.getString(DEBUG_SECRET_KEY, null).isNullOrBlank()

        if (hasPersistedHarnessToken) {
            val secret = prefs?.getString(DEBUG_SECRET_KEY, null).orEmpty()
            if (secret.isNotBlank()) {
                appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX${secondaryApp.persistenceKey}",
                    Context.MODE_PRIVATE
                ).edit().putString(DEBUG_SECRET_KEY, secret).commit()
            }
            FirebaseAppCheck.getInstance(secondaryApp).installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            return
        }

        if (BuildConfig.DEBUG && isProbablyEmulator()) {
            FirebaseAppCheck.getInstance(secondaryApp).installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            return
        }

        val resId = appContext.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            appContext.packageName
        )
        val siteKey = if (resId != 0) appContext.getString(resId).trim() else ""
        if (siteKey.isNotBlank()) {
            FirebaseAppCheck.getInstance(secondaryApp).installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
            )
        } else if (BuildConfig.DEBUG) {
            FirebaseAppCheck.getInstance(secondaryApp).installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
        }
    }
}
