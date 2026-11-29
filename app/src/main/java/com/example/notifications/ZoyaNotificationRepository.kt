package com.example.notifications

import android.content.Context
import android.util.Log
import com.example.supabase.SupabaseAuthManager
import com.example.supabase.SupabaseConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class ZoyaNotificationRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    /**
     * Reactive stream of broadcast announcements from Supabase.
     * Works for all users immediately with zero sign-in required.
     */
    fun observeAnnouncements(): Flow<List<ZoyaAnnouncement>> = channelFlow {
        if (!SupabaseConfig.isConfigured()) {
            send(emptyList())
            return@channelFlow
        }

        suspend fun fetchAndEmit(throwOnError: Boolean) {
            val result = fetchAnnouncementsResult()
            result.fold(
                onSuccess = { send(it) },
                onFailure = { err ->
                    if (throwOnError) throw err
                    Log.w(TAG, "Background poll skipped: ${err.message}")
                }
            )
        }

        fetchAndEmit(throwOnError = true)

        val refreshJob = launch {
            refreshSignal.collect {
                fetchAndEmit(throwOnError = false)
            }
        }

        val pollJob = launch {
            while (isActive) {
                delay(POLL_INTERVAL_MS)
                fetchAndEmit(throwOnError = false)
            }
        }

        refreshJob.join()
        pollJob.join()
    }.flowOn(Dispatchers.IO)

    suspend fun fetchLatestAnnouncementsOnce(): List<ZoyaAnnouncement> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) return@withContext emptyList()
        fetchAnnouncementsResult().getOrElse { emptyList() }
    }

    private suspend fun fetchAnnouncementsResult(): Result<List<ZoyaAnnouncement>> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) {
            return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
        }

        val url = SupabaseConfig.buildRestUrl(
            table = TABLE_ANNOUNCEMENTS,
            queryParams = mapOf(
                "order" to "created_at.desc",
                "limit" to MAX_FETCH_LIMIT.toString(),
                "select" to "*"
            )
        ) ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

        val bearerToken = SupabaseAuthManager.currentSession(appContext)
            ?.takeIf { !it.isExpired() }
            ?.accessToken
            ?: SupabaseConfig.anonKey()

        return@withContext try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("apikey", SupabaseConfig.anonKey())
                .header("Authorization", "Bearer $bearerToken")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val msg = SupabaseConfig.parseErrorMessage(body, "Updates load kora jayni (${response.code})")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val items = if (body.isNullOrBlank()) {
                    emptyList()
                } else {
                    SupabaseConfig.json.decodeFromString<List<ZoyaAnnouncement>>(body)
                }
                Result.success(items)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Fetch announcements error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun publishAnnouncement(
        title: String,
        message: String,
        category: AnnouncementCategory
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!SupabaseConfig.isConfigured()) {
                return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
            }
            val session = SupabaseAuthManager.getValidEmailSession(appContext)
                ?: return@withContext Result.failure(IllegalStateException("Admin email diye login koro."))
            val email = session.email?.trim()?.lowercase().orEmpty()
            require(isAdminEmail(email)) { "Only Jaber Sir (Admin) can broadcast updates." }

            val cleanTitle = title.trim()
            val cleanMessage = message.trim()
            require(cleanTitle.isNotEmpty() && cleanTitle.length <= MAX_TITLE_LENGTH) {
                "Title 1 to $MAX_TITLE_LENGTH characters er moddhe dao."
            }
            require(cleanMessage.isNotEmpty() && cleanMessage.length <= MAX_MESSAGE_LENGTH) {
                "Message 1 to $MAX_MESSAGE_LENGTH characters er moddhe dao."
            }

            val url = SupabaseConfig.buildRestUrl(TABLE_ANNOUNCEMENTS)
                ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

            val payload = buildJsonObject {
                put("title", cleanTitle)
                put("message", cleanMessage)
                put("category", category.wireValue)
                put("author_uid", session.userId)
                put("author_email", email)
            }.toString()

            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody(SupabaseConfig.jsonMediaType))
                .header("apikey", SupabaseConfig.anonKey())
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Prefer", "return=minimal")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val msg = SupabaseConfig.parseErrorMessage(body, "Send kora jayni (${response.code})")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }

            notifyChanged()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Publish announcement failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteAnnouncement(announcementId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            if (!SupabaseConfig.isConfigured()) {
                return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
            }
            val session = SupabaseAuthManager.getValidEmailSession(appContext)
                ?: return@withContext Result.failure(IllegalStateException("Admin email diye login koro."))
            require(isAdminEmail(session.email)) { "Only admin can delete announcements." }
            require(SupabaseConfig.isValidUuid(announcementId)) { "Invalid announcement ID." }

            val url = SupabaseConfig.buildRestUrl(
                table = TABLE_ANNOUNCEMENTS,
                queryParams = mapOf("id" to "eq.${announcementId.trim()}")
            ) ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

            val req = Request.Builder()
                .url(url)
                .delete()
                .header("apikey", SupabaseConfig.anonKey())
                .header("Authorization", "Bearer ${session.accessToken}")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val msg = SupabaseConfig.parseErrorMessage(body, "Delete kora jayni (${response.code})")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }

            notifyChanged()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Delete announcement failed: ${e.message}")
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "ZoyaNotifySupabase"
        const val TABLE_ANNOUNCEMENTS = "announcements"
        const val ADMIN_EMAIL = "jabervai1013@gmail.com"
        val ADMIN_EMAILS = setOf(
            "jabervai1013@gmail.com",
            "freefirejaber076@gmail.com"
        )
        const val MAX_TITLE_LENGTH = 100
        const val MAX_MESSAGE_LENGTH = 500
        private const val MAX_FETCH_LIMIT = 30
        private const val POLL_INTERVAL_MS = 25_000L

        private val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun notifyChanged() {
            refreshSignal.tryEmit(Unit)
        }

        fun isAdminEmail(email: String?): Boolean {
            val normalized = email?.trim()?.lowercase() ?: return false
            return normalized in ADMIN_EMAILS
        }
    }
}
