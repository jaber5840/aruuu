package com.example.supabase

import com.example.BuildConfig
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

object SupabaseConfig {

    private val UUID_REGEX = Regex("^[0-9a-fA-F\\-]{1,64}$")
    private val PRIVATE_HOST_PREFIXES = listOf(
        "localhost",
        "127.",
        "10.",
        "169.254.",
        "192.168.",
        "::1"
    )

    val json: Json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    fun rawUrl(): String = BuildConfig.SUPABASE_URL.trim().trimEnd('/')

    fun anonKey(): String = BuildConfig.SUPABASE_ANON_KEY.trim()

    fun isConfigured(): Boolean {
        val url = rawUrl()
        val key = anonKey()
        if (url.isEmpty() || key.isEmpty()) return false
        if (url.equals("MY_SUPABASE_URL", ignoreCase = true)) return false
        if (key.equals("MY_SUPABASE_ANON_KEY", ignoreCase = true)) return false
        return parseBaseUrl(url) != null
    }

    fun parseBaseUrl(raw: String = rawUrl()): HttpUrl? {
        val parsed = raw.toHttpUrlOrNull() ?: return null
        if (!parsed.scheme.equals("https", ignoreCase = true)) return null
        val host = parsed.host.lowercase()
        if (host.isBlank()) return null
        if (PRIVATE_HOST_PREFIXES.any { host == it || host.startsWith(it) }) return null
        if (host.matches(Regex("^172\\.(1[6-9]|2[0-9]|3[0-1])\\..*"))) return null
        return parsed
    }

    fun buildRestUrl(table: String, queryParams: Map<String, String> = emptyMap()): HttpUrl? {
        val base = parseBaseUrl() ?: return null
        val builder = base.newBuilder()
            .addPathSegment("rest")
            .addPathSegment("v1")
            .addPathSegment(table)
        queryParams.forEach { (k, v) ->
            builder.addQueryParameter(k, v)
        }
        return builder.build()
    }

    fun buildAuthUrl(pathSegments: List<String>, queryParams: Map<String, String> = emptyMap()): HttpUrl? {
        val base = parseBaseUrl() ?: return null
        val builder = base.newBuilder()
            .addPathSegment("auth")
            .addPathSegment("v1")
        pathSegments.forEach { seg ->
            if (seg.isNotBlank()) builder.addPathSegment(seg)
        }
        queryParams.forEach { (k, v) ->
            builder.addQueryParameter(k, v)
        }
        return builder.build()
    }

    fun isValidUuid(id: String): Boolean {
        return UUID_REGEX.matches(id.trim())
    }

    fun parseErrorMessage(body: String?, fallback: String): String {
        val raw = body?.trim().orEmpty()
        if (raw.isEmpty()) return fallback
        return try {
            val obj = json.parseToJsonElement(raw) as? JsonObject
            val msg = obj?.get("msg")?.jsonPrimitive?.content
                ?: obj?.get("message")?.jsonPrimitive?.content
                ?: obj?.get("error_description")?.jsonPrimitive?.content
                ?: obj?.get("error")?.jsonPrimitive?.content
            msg?.takeIf { it.isNotBlank() } ?: fallback
        } catch (_: Exception) {
            fallback
        }
    }

    fun isJwtToken(token: String?): Boolean {
        val t = token?.trim().orEmpty()
        return t.startsWith("eyJ") && t.count { it == '.' } == 2
    }

    fun okhttp3.Request.Builder.withSupabaseHeaders(accessToken: String? = null): okhttp3.Request.Builder {
        val key = anonKey()
        header("apikey", key)
        val bearer = when {
            !accessToken.isNullOrBlank() -> accessToken.trim()
            isJwtToken(key) -> key
            else -> null
        }
        if (bearer != null) {
            header("Authorization", "Bearer $bearer")
        }
        return this
    }

    const val NOT_CONFIGURED_MESSAGE =
        "Supabase configure kora nei. AI Studio Secrets panel-e SUPABASE_URL ar SUPABASE_ANON_KEY add koro."
}
