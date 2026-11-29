package com.example.supabase

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class SupabaseSession(
    val userId: String,
    val email: String?,
    val isAnonymous: Boolean,
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochSec: Long
) {
    fun isExpired(leewaySec: Long = 60L): Boolean {
        val nowSec = System.currentTimeMillis() / 1000L
        return expiresAtEpochSec <= nowSec + leewaySec
    }
}

@Serializable
private data class SupabaseAuthUserDto(
    val id: String = "",
    val email: String? = null,
    @SerialName("is_anonymous") val isAnonymous: Boolean = false
)

@Serializable
private data class SupabaseAuthResponseDto(
    @SerialName("access_token") val accessToken: String = "",
    @SerialName("refresh_token") val refreshToken: String = "",
    @SerialName("expires_in") val expiresIn: Long = 3600L,
    @SerialName("expires_at") val expiresAt: Long = 0L,
    val user: SupabaseAuthUserDto? = null
)

object SupabaseAuthManager {

    private const val TAG = "SupabaseAuth"
    private const val PREFS_NAME = "ZoyaSupabaseAuth"
    private const val KEY_USER_ID = "user_id"
    private const val KEY_EMAIL = "email"
    private const val KEY_IS_ANON = "is_anonymous"
    private const val KEY_ACCESS_TOKEN = "access_token"
    private const val KEY_REFRESH_TOKEN = "refresh_token"
    private const val KEY_EXPIRES_AT = "expires_at"

    private val authMutex = Mutex()
    private val _sessionFlow = MutableStateFlow<SupabaseSession?>(null)
    @Volatile
    private var loadedFromPrefs = false

    fun sessionFlow(context: Context): StateFlow<SupabaseSession?> {
        ensureLoaded(context.applicationContext)
        return _sessionFlow.asStateFlow()
    }

    fun currentSession(context: Context): SupabaseSession? {
        ensureLoaded(context.applicationContext)
        return _sessionFlow.value
    }

    private fun ensureLoaded(appContext: Context) {
        if (loadedFromPrefs) return
        synchronized(this) {
            if (loadedFromPrefs) return
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val userId = prefs.getString(KEY_USER_ID, "")?.trim().orEmpty()
            val accessToken = prefs.getString(KEY_ACCESS_TOKEN, "")?.trim().orEmpty()
            val refreshToken = prefs.getString(KEY_REFRESH_TOKEN, "")?.trim().orEmpty()
            val email = prefs.getString(KEY_EMAIL, null)?.trim()?.takeIf { it.isNotEmpty() }
            val isAnon = prefs.getBoolean(KEY_IS_ANON, email == null)
            val expiresAt = prefs.getLong(KEY_EXPIRES_AT, 0L)

            if (userId.isNotEmpty() && accessToken.isNotEmpty()) {
                _sessionFlow.value = SupabaseSession(
                    userId = userId,
                    email = email,
                    isAnonymous = isAnon,
                    accessToken = accessToken,
                    refreshToken = refreshToken,
                    expiresAtEpochSec = expiresAt
                )
            }
            loadedFromPrefs = true
        }
    }

    private fun saveSession(appContext: Context, session: SupabaseSession?) {
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (session == null) {
            prefs.edit().clear().apply()
        } else {
            prefs.edit()
                .putString(KEY_USER_ID, session.userId)
                .putString(KEY_EMAIL, session.email)
                .putBoolean(KEY_IS_ANON, session.isAnonymous)
                .putString(KEY_ACCESS_TOKEN, session.accessToken)
                .putString(KEY_REFRESH_TOKEN, session.refreshToken)
                .putLong(KEY_EXPIRES_AT, session.expiresAtEpochSec)
                .apply()
        }
        _sessionFlow.value = session
    }

    /**
     * Ensures there is a valid, non-expired Supabase JWT session.
     * - Reuses existing valid session.
     * - Refreshes expired session via refresh_token.
     * - If none exists, silently starts a Supabase Anonymous Auth session so Zoya Brain
     *   works immediately with server-side RLS and zero sign-in screen friction.
     */
    suspend fun ensureSession(context: Context): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) {
            return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
        }
        val appContext = context.applicationContext
        ensureLoaded(appContext)

        authMutex.withLock {
            val existing = _sessionFlow.value
            if (existing != null && !existing.isExpired()) {
                return@withLock Result.success(existing)
            }

            if (existing != null && existing.refreshToken.isNotBlank()) {
                val refreshed = refreshSessionInternal(appContext, existing.refreshToken)
                if (refreshed.isSuccess) {
                    return@withLock refreshed
                }
                // Refresh token revoked/expired: fall back to clean anonymous bootstrap
                saveSession(appContext, null)
            }

            createAnonymousSessionInternal(appContext)
        }
    }

    /**
     * Returns a valid authenticated (non-anonymous) session if currently signed in with email,
     * refreshing it if expired. Returns null if not signed in with an email account.
     */
    suspend fun getValidEmailSession(context: Context): SupabaseSession? = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) return@withContext null
        val appContext = context.applicationContext
        ensureLoaded(appContext)

        authMutex.withLock {
            val existing = _sessionFlow.value ?: return@withLock null
            if (existing.isAnonymous || existing.email.isNullOrBlank()) return@withLock null
            if (!existing.isExpired()) return@withLock existing
            if (existing.refreshToken.isBlank()) return@withLock null
            refreshSessionInternal(appContext, existing.refreshToken).getOrNull()
        }
    }

    suspend fun signInWithEmail(
        context: Context,
        email: String,
        password: String
    ): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) {
            return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
        }
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
            return@withContext Result.failure(IllegalArgumentException("Valid email address dao."))
        }
        if (password.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Password kompokkhe 6 character hote hobe."))
        }

        val appContext = context.applicationContext
        ensureLoaded(appContext)

        authMutex.withLock {
            val url = SupabaseConfig.buildAuthUrl(
                pathSegments = listOf("token"),
                queryParams = mapOf("grant_type" to "password")
            ) ?: return@withLock Result.failure(IllegalStateException("Invalid Supabase URL."))

            val payload = buildJsonObject {
                put("email", cleanEmail)
                put("password", password)
            }.toString()

            executeAuthRequest(appContext, url.toString(), payload, fallbackError = "Email or password wrong.")
        }
    }

    suspend fun signUpWithEmail(
        context: Context,
        email: String,
        password: String
    ): Result<SupabaseSession> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) {
            return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
        }
        val cleanEmail = email.trim().lowercase()
        if (cleanEmail.isEmpty() || !cleanEmail.contains("@")) {
            return@withContext Result.failure(IllegalArgumentException("Valid email address dao."))
        }
        if (password.length < 6) {
            return@withContext Result.failure(IllegalArgumentException("Password kompokkhe 6 character hote hobe."))
        }

        val appContext = context.applicationContext
        ensureLoaded(appContext)

        authMutex.withLock {
            val url = SupabaseConfig.buildAuthUrl(pathSegments = listOf("signup"))
                ?: return@withLock Result.failure(IllegalStateException("Invalid Supabase URL."))

            val payload = buildJsonObject {
                put("email", cleanEmail)
                put("password", password)
            }.toString()

            val res = executeAuthRequest(
                appContext,
                url.toString(),
                payload,
                fallbackError = "Account create kora jayni."
            )
            res
        }
    }

    suspend fun signOut(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        ensureLoaded(appContext)
        authMutex.withLock {
            val current = _sessionFlow.value
            if (current != null && SupabaseConfig.isConfigured()) {
                try {
                    val url = SupabaseConfig.buildAuthUrl(pathSegments = listOf("logout"))
                    if (url != null) {
                        val req = Request.Builder()
                            .url(url)
                            .post("{}".toRequestBody(SupabaseConfig.jsonMediaType))
                            .header("apikey", SupabaseConfig.anonKey())
                            .header("Authorization", "Bearer ${current.accessToken}")
                            .build()
                        SupabaseConfig.httpClient.newCall(req).execute().close()
                    }
                } catch (_: Exception) {
                    // Best-effort remote revoke
                }
            }
            saveSession(appContext, null)
        }
    }

    private fun refreshSessionInternal(appContext: Context, refreshToken: String): Result<SupabaseSession> {
        val url = SupabaseConfig.buildAuthUrl(
            pathSegments = listOf("token"),
            queryParams = mapOf("grant_type" to "refresh_token")
        ) ?: return Result.failure(IllegalStateException("Invalid Supabase URL."))

        val payload = buildJsonObject {
            put("refresh_token", refreshToken)
        }.toString()

        return executeAuthRequest(appContext, url.toString(), payload, fallbackError = "Session refresh failed.")
    }

    private fun createAnonymousSessionInternal(appContext: Context): Result<SupabaseSession> {
        val url = SupabaseConfig.buildAuthUrl(pathSegments = listOf("signup"))
            ?: return Result.failure(IllegalStateException("Invalid Supabase URL."))

        val result = executeAuthRequest(
            appContext = appContext,
            url = url.toString(),
            jsonBody = "{}",
            fallbackError = "Supabase anonymous session start kora jayni."
        )
        return result.recoverCatching { err ->
            val msg = err.message.orEmpty()
            if (msg.contains("anonymous", ignoreCase = true) || msg.contains("disabled", ignoreCase = true)) {
                throw IllegalStateException(
                    "Supabase Dashboard -> Authentication -> Providers-e 'Allow anonymous sign-ins' ON koro, ba upore Email diye login koro."
                )
            }
            throw err
        }
    }

    private fun executeAuthRequest(
        appContext: Context,
        url: String,
        jsonBody: String,
        fallbackError: String
    ): Result<SupabaseSession> {
        return try {
            val req = Request.Builder()
                .url(url)
                .post(jsonBody.toRequestBody(SupabaseConfig.jsonMediaType))
                .header("apikey", SupabaseConfig.anonKey())
                .header("Content-Type", "application/json")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val errMsg = SupabaseConfig.parseErrorMessage(body, "$fallbackError (${response.code})")
                    Log.w(TAG, "Auth request failed with HTTP ${response.code}")
                    return Result.failure(IllegalStateException(errMsg))
                }
                if (body.isNullOrBlank()) {
                    return Result.failure(IllegalStateException(fallbackError))
                }

                val parsed = SupabaseConfig.json.decodeFromString<SupabaseAuthResponseDto>(body)
                val uid = parsed.user?.id?.trim().orEmpty()
                if (parsed.accessToken.isBlank() || uid.isBlank()) {
                    // Email confirmation enabled on Supabase project
                    return Result.failure(
                        IllegalStateException("Account created! Email inbox check kore verify korar por Sign In koro.")
                    )
                }

                val nowSec = System.currentTimeMillis() / 1000L
                val expiresAt = if (parsed.expiresAt > 0L) parsed.expiresAt else nowSec + parsed.expiresIn
                val email = parsed.user?.email?.trim()?.takeIf { it.isNotEmpty() }
                val isAnon = parsed.user?.isAnonymous == true || email == null

                val session = SupabaseSession(
                    userId = uid,
                    email = email,
                    isAnonymous = isAnon,
                    accessToken = parsed.accessToken,
                    refreshToken = parsed.refreshToken,
                    expiresAtEpochSec = expiresAt
                )
                saveSession(appContext, session)
                Result.success(session)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Auth request error: ${e.message}")
            Result.failure(IllegalStateException(e.message ?: fallbackError))
        }
    }
}
