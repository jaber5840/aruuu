package com.example.brain

import android.content.Context
import android.util.Log
import com.example.supabase.SupabaseAuthManager
import com.example.supabase.SupabaseConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class ZoyaBrainRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    fun observeMemories(): Flow<List<BrainMemory>> = channelFlow {
        suspend fun emitLatest() {
            val result = fetchMemoriesResult()
            result.fold(
                onSuccess = { send(it) },
                onFailure = { throw it }
            )
        }

        emitLatest()

        val refreshJob = launch {
            refreshSignal.collect {
                emitLatest()
            }
        }
        val authJob = launch {
            var lastUid: String? = SupabaseAuthManager.currentSession(appContext)?.userId
            SupabaseAuthManager.sessionFlow(appContext).collect { session ->
                val newUid = session?.userId
                if (newUid != lastUid) {
                    lastUid = newUid
                    emitLatest()
                }
            }
        }

        refreshJob.join()
        authJob.join()
    }.flowOn(Dispatchers.IO)

    suspend fun getMemoriesOnce(): List<BrainMemory> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) return@withContext emptyList()
        fetchMemoriesResult().getOrElse { emptyList() }
    }

    private suspend fun fetchMemoriesResult(): Result<List<BrainMemory>> = withContext(Dispatchers.IO) {
        if (!SupabaseConfig.isConfigured()) {
            return@withContext Result.failure(IllegalStateException(SupabaseConfig.NOT_CONFIGURED_MESSAGE))
        }
        val session = SupabaseAuthManager.ensureSession(appContext).getOrElse {
            return@withContext Result.failure(it)
        }

        val url = SupabaseConfig.buildRestUrl(
            table = TABLE_BRAIN_MEMORIES,
            queryParams = mapOf(
                "user_id" to "eq.${session.userId}",
                "order" to "updated_at.desc",
                "select" to "*"
            )
        ) ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

        return@withContext try {
            val req = Request.Builder()
                .url(url)
                .get()
                .header("apikey", SupabaseConfig.anonKey())
                .header("Authorization", "Bearer ${session.accessToken}")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val msg = SupabaseConfig.parseErrorMessage(body, "Failed to load Brain (${response.code})")
                    Log.w(TAG, "Fetch memories failed: HTTP ${response.code}")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
                val list = if (body.isNullOrBlank()) {
                    emptyList()
                } else {
                    SupabaseConfig.json.decodeFromString<List<BrainMemory>>(body)
                }
                Result.success(list)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Fetch memories error: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun addMemory(
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val session = SupabaseAuthManager.ensureSession(appContext).getOrElse {
                return@withContext Result.failure(it)
            }
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Please write something for Zoya to remember." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }

            val url = SupabaseConfig.buildRestUrl(TABLE_BRAIN_MEMORIES)
                ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

            val payload = buildJsonObject {
                put("user_id", session.userId)
                put("category", category.wireValue)
                put("content", trimmed)
                put("source", source.wireValue)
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
                    val msg = SupabaseConfig.parseErrorMessage(body, "Save kora jayni (${response.code})")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }
            notifyChanged()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Add memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun updateMemory(
        memoryId: String,
        category: BrainCategory,
        content: String,
        source: BrainSource = BrainSource.MANUAL
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val session = SupabaseAuthManager.ensureSession(appContext).getOrElse {
                return@withContext Result.failure(it)
            }
            require(SupabaseConfig.isValidUuid(memoryId)) { "Invalid memory ID." }
            val trimmed = content.trim()
            require(trimmed.isNotEmpty()) { "Memory content cannot be empty." }
            require(trimmed.length <= MAX_CONTENT_LENGTH) { "Keep memories under $MAX_CONTENT_LENGTH characters." }

            val url = SupabaseConfig.buildRestUrl(
                table = TABLE_BRAIN_MEMORIES,
                queryParams = mapOf(
                    "id" to "eq.${memoryId.trim()}",
                    "user_id" to "eq.${session.userId}"
                )
            ) ?: return@withContext Result.failure(IllegalStateException("Invalid Supabase URL."))

            val payload = buildJsonObject {
                put("category", category.wireValue)
                put("content", trimmed)
                put("source", source.wireValue)
                put("updated_at", isoNowUtc())
            }.toString()

            val req = Request.Builder()
                .url(url)
                .patch(payload.toRequestBody(SupabaseConfig.jsonMediaType))
                .header("apikey", SupabaseConfig.anonKey())
                .header("Authorization", "Bearer ${session.accessToken}")
                .header("Prefer", "return=minimal")
                .build()

            SupabaseConfig.httpClient.newCall(req).execute().use { response ->
                val body = response.body?.string()
                if (!response.isSuccessful) {
                    val msg = SupabaseConfig.parseErrorMessage(body, "Update kora jayni (${response.code})")
                    return@withContext Result.failure(IllegalStateException(msg))
                }
            }
            notifyChanged()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Update memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val session = SupabaseAuthManager.ensureSession(appContext).getOrElse {
                return@withContext Result.failure(it)
            }
            require(SupabaseConfig.isValidUuid(memoryId)) { "Invalid memory ID." }

            val url = SupabaseConfig.buildRestUrl(
                table = TABLE_BRAIN_MEMORIES,
                queryParams = mapOf(
                    "id" to "eq.${memoryId.trim()}",
                    "user_id" to "eq.${session.userId}"
                )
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
            Log.w(TAG, "Delete memory failed: ${e.message}")
            Result.failure(e)
        }
    }

    suspend fun saveOrUpdateVoiceMemory(
        category: BrainCategory,
        content: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val trimmed = content.trim().take(MAX_CONTENT_LENGTH)
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Memory content cannot be empty."))
        }

        val existing = fetchMemoriesResult().getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val normalizedNew = trimmed.lowercase()
        val match = existing.firstOrNull { item ->
            val normalizedExisting = item.content.trim().lowercase()
            normalizedExisting == normalizedNew ||
                (normalizedExisting.length >= 4 && normalizedNew.contains(normalizedExisting)) ||
                (normalizedNew.length >= 4 && normalizedExisting.contains(normalizedNew))
        }

        if (match != null && match.id.isNotBlank()) {
            updateMemory(
                memoryId = match.id,
                category = category,
                content = trimmed,
                source = BrainSource.VOICE
            ).map { "Updated ${category.badgeLabel}: $trimmed" }
        } else {
            addMemory(
                category = category,
                content = trimmed,
                source = BrainSource.VOICE
            ).map { "Saved ${category.badgeLabel}: $trimmed" }
        }
    }

    suspend fun removeVoiceMemory(queryText: String): Result<Int> = withContext(Dispatchers.IO) {
        val normalizedQuery = queryText.trim().lowercase()
        if (normalizedQuery.isEmpty()) return@withContext Result.success(0)

        val existing = fetchMemoriesResult().getOrElse { err ->
            return@withContext Result.failure(err)
        }

        val targets = existing.filter { item ->
            item.id.isNotBlank() && item.content.trim().lowercase().contains(normalizedQuery)
        }
        var deleted = 0
        for (target in targets) {
            if (deleteMemory(target.id).isSuccess) {
                deleted++
            }
        }
        Result.success(deleted)
    }

    fun triggerRefresh() {
        notifyChanged()
    }

    private fun isoNowUtc(): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date())
    }

    companion object {
        private const val TAG = "ZoyaBrainSupabase"
        const val TABLE_BRAIN_MEMORIES = "brain_memories"
        const val MAX_CONTENT_LENGTH = 240

        private val refreshSignal = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

        fun notifyChanged() {
            refreshSignal.tryEmit(Unit)
        }
    }
}
