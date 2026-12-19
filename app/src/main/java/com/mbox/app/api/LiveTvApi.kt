package com.mbox.app.api

import com.mbox.app.models.Category
import com.mbox.app.models.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * M BOX API client for Live TV.
 *
 * Base: https://mbox.itsmuttakin.workers.dev
 * The API key is NOT hardcoded: the app reads it from Firebase RTDB
 * `settings/mboxApiKey` (set from the admin panel "M BOX App API Key" card)
 * and sends it as `x-api-key` together with `x-mbox-app: com.mbox.app`,
 * which marks this as the Android app key (no website domain lock).
 *
 * Channels carry a token `playUrl` only (raw stream URLs stay hidden);
 * playback appends `&key=<apiKey>` to the playUrl as the API requires.
 */
object LiveTvApi {

    const val BASE_URL = "https://mbox.itsmuttakin.workers.dev"
    const val APP_PACKAGE = "com.mbox.app"

    sealed class Result {
        data class Success(val channels: List<Channel>, val categories: List<Category>) : Result()
        data object NoKey : Result()
        data class Maintenance(val message: String) : Result()
        data class PausedOrExpired(val code: String) : Result()
        data class Error(val message: String) : Result()
    }

    suspend fun fetchLiveTv(apiKey: String): Result = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext Result.NoKey
        try {
            val channelsJson = getJson("$BASE_URL/api/channels", key)
                ?: return@withContext Result.Error("Live TV server did not respond. Please try again.")
            apiError(channelsJson)?.let { return@withContext it }
            val channels = parseChannels(channelsJson.optJSONArray("data"), key)

            // Categories are best-effort; channel category names also work.
            val categories = try {
                val catJson = getJson("$BASE_URL/api/categories", key)
                if (catJson != null && catJson.optBoolean("ok", false)) {
                    parseCategories(catJson.optJSONArray("data"))
                } else {
                    emptyList()
                }
            } catch (_: Exception) {
                emptyList()
            }
            Result.Success(channels, categories)
        } catch (e: Exception) {
            Result.Error("Could not load Live TV. Check your internet connection and try again.")
        }
    }

    /** Returns a terminal Result for ok:false payloads, or null when ok. */
    private fun apiError(json: JSONObject): Result? {
        if (json.optBoolean("ok", false)) return null
        val code = json.optString("code").trim().uppercase()
        val message = json.optString("error").trim().ifBlank { json.optString("message").trim() }
        return when (code) {
            "MAINTENANCE" -> Result.Maintenance(
                message.ifBlank { "M BOX Live TV is under maintenance. Please check back shortly." }
            )
            "PAUSED", "EXPIRED" -> Result.PausedOrExpired(code)
            "PERMISSION_DENIED" -> Result.Error("Live TV is not enabled for this API key.")
            "DOMAIN_LOCKED" -> Result.Error(
                message.ifBlank { "This API key is locked to another app/website. Contact itsmuttakinofficial.pages.dev" }
            )
            else -> Result.Error(message.ifBlank { "Live TV is unavailable right now." })
        }
    }

    private fun getJson(urlString: String, apiKey: String): JSONObject? {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("x-api-key", apiKey)
            setRequestProperty("x-mbox-app", APP_PACKAGE)
            setRequestProperty("Accept", "application/json")
        }
        try {
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (body.isBlank()) return null
            return try {
                JSONObject(body)
            } catch (_: Exception) {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun withKey(playUrl: String, apiKey: String): String {
        val url = playUrl.trim()
        if (url.isBlank()) return ""
        val absolute = if (url.startsWith("/")) BASE_URL + url else url
        val sep = if (absolute.contains("?")) "&" else "?"
        return absolute + sep + "key=" + URLEncoder.encode(apiKey, "UTF-8")
    }

    private fun parseChannels(data: JSONArray?, apiKey: String): List<Channel> {
        if (data == null) return emptyList()
        val out = mutableListOf<Channel>()
        for (i in 0 until data.length()) {
            val o = data.optJSONObject(i) ?: continue
            val name = o.optString("name").trim()
            val playUrl = o.optString("playUrl").trim()
            if (name.isBlank() || playUrl.isBlank()) continue
            val category = o.optString("category").trim()
                .ifBlank { o.optString("categoryName").trim() }
                .ifBlank { "Live TV" }
            val qualities = linkedMapOf<String, String>()
            val qArr = o.optJSONArray("qualities")
            if (qArr != null) {
                for (j in 0 until qArr.length()) {
                    val q = qArr.optJSONObject(j) ?: continue
                    val label = q.optString("label").trim().ifBlank { "Quality ${j + 1}" }
                    val qUrl = q.optString("playUrl").trim()
                    if (qUrl.isNotBlank()) qualities[label] = withKey(qUrl, apiKey)
                }
            }
            out += Channel(
                id = o.optString("id").trim().ifBlank { "api_$i" },
                name = name,
                categoryId = category,
                categoryName = category,
                logoUrl = o.optString("logoUrl").trim().ifBlank { o.optString("logo").trim() },
                streamUrl = withKey(playUrl, apiKey),
                qualityUrls = qualities,
                order = i,
                featured = o.optBoolean("featured", false),
                isNew = o.optBoolean("isNew", false),
                position = if (o.optBoolean("featured", false)) "top" else "normal",
                enabled = true,
                streamType = o.optString("streamType").trim(),
                speedMs = o.optLong("speedMs", 0L)
            )
        }
        // Keep API order: categories grouped, super-fast channels first.
        return out
    }

    private fun parseCategories(data: JSONArray?): List<Category> {
        if (data == null) return emptyList()
        val out = mutableListOf<Category>()
        for (i in 0 until data.length()) {
            val item = data.opt(i)
            val name = when (item) {
                is String -> item.trim()
                is JSONObject -> item.optString("name").trim()
                    .ifBlank { item.optString("category").trim() }
                    .ifBlank { item.optString("title").trim() }
                else -> ""
            }
            if (name.isNotBlank() && out.none { it.name.equals(name, ignoreCase = true) }) {
                out += Category(id = name, name = name, type = "live", order = i)
            }
        }
        return out
    }
}
