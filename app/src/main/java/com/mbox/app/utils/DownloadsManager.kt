package com.mbox.app.utils

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import com.mbox.app.security.CryptoPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Offline downloads (direct media files only) + release reminders, stored locally. */
object DownloadsManager {

    data class DownloadItem(
        val id: String,
        val title: String,
        val posterUrl: String,
        val filePath: String,
        val downloadedAt: Long
    )

    data class ReminderItem(
        val id: String,
        val title: String,
        val posterUrl: String,
        val type: String,
        val addedAt: Long
    )

    fun isDownloadableUrl(url: String): Boolean {
        val clean = url.lowercase().substringBefore('?')
        return (clean.startsWith("http://") || clean.startsWith("https://")) &&
            (clean.endsWith(".mp4") || clean.endsWith(".mkv") || clean.endsWith(".webm") ||
                clean.endsWith(".mov") || clean.endsWith(".m4v"))
    }

    /** Starts a system download into the app's external Movies folder. Returns file path or null. */
    fun startDownload(
        context: Context,
        cryptoPrefs: CryptoPrefs,
        id: String,
        title: String,
        posterUrl: String,
        url: String
    ): String? {
        if (!isDownloadableUrl(url)) return null
        val safeTitle = title.replace(Regex("[^A-Za-z0-9 _-]"), "").trim().ifBlank { "M BOX Video" }
        val ext = url.lowercase().substringBefore('?').substringAfterLast('.', "mp4")
        val fileName = "$safeTitle.$ext"
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: return null
        if (!dir.exists()) dir.mkdirs()
        val dest = File(dir, fileName)
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(title)
            .setDescription("M BOX offline download")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(dest))
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(true)
        val dm = context.getSystemService(DownloadManager::class.java) ?: return null
        dm.enqueue(request)
        saveDownload(cryptoPrefs, DownloadItem(id, title, posterUrl, dest.absolutePath, System.currentTimeMillis()))
        return dest.absolutePath
    }

    fun listDownloads(cryptoPrefs: CryptoPrefs): List<DownloadItem> {
        return try {
            val arr = JSONArray(cryptoPrefs.downloadsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        DownloadItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            posterUrl = o.optString("posterUrl"),
                            filePath = o.optString("filePath"),
                            downloadedAt = o.optLong("downloadedAt")
                        )
                    )
                }
            }.sortedByDescending { it.downloadedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveDownload(cryptoPrefs: CryptoPrefs, item: DownloadItem) {
        val current = listDownloads(cryptoPrefs).filter { it.id != item.id }
        val arr = JSONArray()
        (listOf(item) + current).forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("title", d.title); put("posterUrl", d.posterUrl)
                put("filePath", d.filePath); put("downloadedAt", d.downloadedAt)
            })
        }
        cryptoPrefs.downloadsJson = arr.toString()
    }

    fun deleteDownload(cryptoPrefs: CryptoPrefs, item: DownloadItem) {
        try {
            File(item.filePath).delete()
        } catch (_: Exception) {
        }
        val arr = JSONArray()
        listDownloads(cryptoPrefs).filter { it.id != item.id }.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id); put("title", d.title); put("posterUrl", d.posterUrl)
                put("filePath", d.filePath); put("downloadedAt", d.downloadedAt)
            })
        }
        cryptoPrefs.downloadsJson = arr.toString()
    }

    fun listReminders(cryptoPrefs: CryptoPrefs): List<ReminderItem> {
        return try {
            val arr = JSONArray(cryptoPrefs.remindersJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ReminderItem(
                            id = o.optString("id"),
                            title = o.optString("title"),
                            posterUrl = o.optString("posterUrl"),
                            type = o.optString("type", "Movie"),
                            addedAt = o.optLong("addedAt")
                        )
                    )
                }
            }.sortedByDescending { it.addedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun isReminderSet(cryptoPrefs: CryptoPrefs, id: String): Boolean =
        listReminders(cryptoPrefs).any { it.id == id }

    /** Toggles a reminder; returns true if it is now set. */
    fun toggleReminder(cryptoPrefs: CryptoPrefs, item: ReminderItem): Boolean {
        val current = listReminders(cryptoPrefs)
        val exists = current.any { it.id == item.id }
        val updated = if (exists) current.filter { it.id != item.id } else listOf(item) + current
        val arr = JSONArray()
        updated.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id); put("title", r.title); put("posterUrl", r.posterUrl)
                put("type", r.type); put("addedAt", r.addedAt)
            })
        }
        cryptoPrefs.remindersJson = arr.toString()
        return !exists
    }
}
