package com.example.core

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth

private const val TAG = "AppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"

enum class FirebaseInitStatus {
    READY,
    MISSING_CONFIG,
    INIT_FAILED
}

data class FirebaseState(
    val status: FirebaseInitStatus,
    val detail: String = "",
    val missingKeys: List<String> = emptyList()
) {
    val isReady: Boolean get() = status == FirebaseInitStatus.READY
}

internal data class FirebaseResourceSnapshot(
    val appId: String = "",
    val apiKey: String = "",
    val projectId: String = "",
    val gcmSenderId: String = "",
    val storageBucket: String = "",
    val webClientId: String = ""
) {
    fun missingRequiredKeys(): List<String> = buildList {
        if (appId.isBlank()) add("google_app_id")
        if (apiKey.isBlank()) add("google_api_key")
        if (projectId.isBlank()) add("project_id")
    }

    val hasRequiredKeys: Boolean get() = missingRequiredKeys().isEmpty()

    fun hasValidWebClientId(): Boolean =
        webClientId.isNotBlank() && webClientId != "placeholder-configure-in-firebase"
}

internal fun readFirebaseResourceSnapshot(context: Context): FirebaseResourceSnapshot {
    val res = context.resources
    val pkg = context.packageName
    fun readString(name: String): String {
        val id = res.getIdentifier(name, "string", pkg)
        if (id == 0) return ""
        return runCatching { res.getString(id).trim() }.getOrDefault("")
    }
    return FirebaseResourceSnapshot(
        appId = readString("google_app_id"),
        apiKey = readString("google_api_key"),
        projectId = readString("project_id"),
        gcmSenderId = readString("gcm_defaultSenderId"),
        storageBucket = readString("google_storage_bucket"),
        webClientId = readString("default_web_client_id")
    )
}

internal fun hasGoogleServicesResources(context: Context): Boolean =
    readFirebaseResourceSnapshot(context).hasRequiredKeys

/**
 * Pure evaluator to keep Firebase availability logic easy to unit-test without mocking static APIs.
 */
internal fun evaluateFirebaseState(
    configFlag: Boolean,
    hasResources: Boolean,
    missingKeys: List<String> = emptyList(),
    ensureDefaultApp: () -> Result<Unit>
): FirebaseState {
    if (!configFlag && !hasResources) {
        val missingDetail = if (missingKeys.isNotEmpty()) {
            "Resource hilang: ${missingKeys.joinToString(", ")}. Cek secret GOOGLE_SERVICES_JSON saat build APK."
        } else {
            "Konfigurasi google-services.json tidak ditemukan di build ini."
        }
        return FirebaseState(
            status = FirebaseInitStatus.MISSING_CONFIG,
            detail = missingDetail,
            missingKeys = missingKeys
        )
    }
    val initResult = ensureDefaultApp()
    return if (initResult.isSuccess) {
        FirebaseState(status = FirebaseInitStatus.READY)
    } else {
        val reason = initResult.exceptionOrNull()?.message?.take(160).orEmpty()
        FirebaseState(
            status = FirebaseInitStatus.INIT_FAILED,
            detail = if (reason.isNotBlank()) reason else "FirebaseApp gagal diinisialisasi.",
            missingKeys = missingKeys
        )
    }
}

/**
 * Verifies that the DEFAULT FirebaseApp instance is initialized and usable.
 * Never relies solely on FirebaseApp.getApps(context).isNotEmpty(), because a non-default
 * app can leave FirebaseApp.getInstance() throwing IllegalStateException.
 * Falls back to explicit FirebaseOptions.Builder from generated string resources if
 * default resource discovery returns null on certain OEM ROMs or release builds.
 */
fun resolveFirebaseState(context: Context): FirebaseState {
    val appContext = context.applicationContext ?: context
    val snapshot = readFirebaseResourceSnapshot(appContext)
    val missingKeys = snapshot.missingRequiredKeys()
    return evaluateFirebaseState(
        configFlag = BuildConfig.FIREBASE_CONFIGURED,
        hasResources = snapshot.hasRequiredKeys,
        missingKeys = missingKeys,
        ensureDefaultApp = {
            runCatching {
                val defaultReady = runCatching { FirebaseApp.getInstance() }.isSuccess
                if (!defaultReady) {
                    val initialized = FirebaseApp.initializeApp(appContext) ?: run {
                        if (!snapshot.hasRequiredKeys) {
                            throw IllegalStateException(
                                "FirebaseApp.initializeApp null (resource hilang: ${missingKeys.joinToString(", ")})."
                            )
                        }
                        val optionsBuilder = FirebaseOptions.Builder()
                            .setApplicationId(snapshot.appId)
                            .setApiKey(snapshot.apiKey)
                            .setProjectId(snapshot.projectId)
                        if (snapshot.gcmSenderId.isNotBlank()) {
                            optionsBuilder.setGcmSenderId(snapshot.gcmSenderId)
                        }
                        if (snapshot.storageBucket.isNotBlank()) {
                            optionsBuilder.setStorageBucket(snapshot.storageBucket)
                        }
                        FirebaseApp.initializeApp(appContext, optionsBuilder.build())
                    }
                    // Explicitly confirm the default instance exists before reporting READY.
                    val activeDefault = FirebaseApp.getInstance()
                    if (activeDefault.name != initialized.name && initialized.name == FirebaseApp.DEFAULT_APP_NAME) {
                        throw IllegalStateException("Instance default FirebaseApp tidak cocok.")
                    }
                }
            }
        }
    )
}

/**
 * Returns true when the default FirebaseApp instance is initialized and ready.
 * Safe to call on CI APKs built without Firebase secrets.
 */
fun isFirebaseInitialized(context: Context): Boolean = resolveFirebaseState(context).isReady

/**
 * Safe single-entry accessor for FirebaseAuth. Returns null instead of crashing
 * when the default FirebaseApp is missing or failed to initialize.
 */
fun getFirebaseAuthOrNull(context: Context): FirebaseAuth? {
    val state = resolveFirebaseState(context)
    if (!state.isReady) {
        Log.w(TAG, "FirebaseAuth skipped (${state.status}): ${state.detail}")
        return null
    }
    return try {
        FirebaseAuth.getInstance()
    } catch (e: Exception) {
        Log.w(TAG, "FirebaseAuth.getInstance failed: ${e.message}", e)
        null
    }
}

/**
 * Configures Firebase App Check before any UI rendering, ViewModel creation,
 * or Firebase AI Logic / Firestore calls.
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        val state = resolveFirebaseState(context)
        if (!state.isReady) {
            Log.w(TAG, "Skipping App Check setup (${state.status}): ${state.detail}")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)
            if (!debugToken.isNullOrEmpty()) {
                val persistenceKey = FirebaseApp.getInstance().persistenceKey
                val prefs = context.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                )
                // Synchronous commit() avoids racing DebugAppCheckProviderFactory initialization.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else {
                Log.w(TAG, "No debug token found in Intent extra.")
            }

            FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                DebugAppCheckProviderFactory.getInstance()
            )
            Log.d(TAG, "DebugAppCheckProviderFactory installed.")
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId)
                if (siteKey.isNotBlank()) {
                    FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                        RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                    )
                    Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                } else {
                    Log.e(TAG, "recaptcha_site_key resource string is blank.")
                }
            } else {
                Log.e(TAG, "recaptcha_site_key string resource not found in package.")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check", e)
    }
}
