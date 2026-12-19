package com.mbox.app.utils

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.mbox.app.player.EncryptedFileDataSource
import com.mbox.app.security.CryptoPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Encrypted offline vault downloads stored inside private internal storage
 * (`filesDir/vault_downloads/<id>.mbx`). Invisible to gallery and unplayable
 * outside M BOX. Provides a realtime StateFlow for the Downloads tab.
 */
object DownloadsManager {

    const val STATUS_DOWNLOADING = "downloading"
    const val STATUS_COMPLETED = "completed"
    const val STATUS_FAILED = "failed"

    data class DownloadItem(
        val id: String,
        val title: String,
        val posterUrl: String,
        val filePath: String,
        val downloadedAt: Long,
        val status: String = STATUS_COMPLETED,
        val progress: Int = 100,
        val bytesDownloaded: Long = 0L,
        val totalBytes: Long = 0L,
        val errorMessage: String = ""
    )

    data class ReminderItem(
        val id: String,
        val title: String,
        val posterUrl: String,
        val type: String,
        val addedAt: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloadsFlow = MutableStateFlow<List<DownloadItem>>(emptyList())
    val downloadsFlow: StateFlow<List<DownloadItem>> = _downloadsFlow.asStateFlow()

    @Volatile
    private var loadedFromPrefs = false

    fun isEncryptedUri(url: String?): Boolean =
        url != null && url.startsWith("${EncryptedFileDataSource.SCHEME}://", ignoreCase = true)

    fun encryptedPlaybackUri(id: String): String = "${EncryptedFileDataSource.SCHEME}://$id"

    fun isDownloadableUrl(url: String): Boolean {
        val clean = url.lowercase().substringBefore('?')
        return (clean.startsWith("http://") || clean.startsWith("https://")) &&
            (clean.endsWith(".mp4") || clean.endsWith(".mkv") || clean.endsWith(".webm") ||
                clean.endsWith(".mov") || clean.endsWith(".m4v"))
    }

    fun getOrCreateMasterKey(cryptoPrefs: CryptoPrefs): ByteArray {
        val existing = cryptoPrefs.downloadMasterKeyB64
        if (existing.isNotBlank()) {
            try {
                val decoded = Base64.decode(existing, Base64.NO_WRAP)
                if (decoded.size == 32) return decoded
            } catch (_: Exception) {
            }
        }
        val key = ByteArray(32)
        SecureRandom().nextBytes(key)
        cryptoPrefs.downloadMasterKeyB64 = Base64.encodeToString(key, Base64.NO_WRAP)
        return key
    }

    private fun vaultDir(context: Context): File {
        val dir = File(context.applicationContext.filesDir, "vault_downloads")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        val nomedia = File(dir, ".nomedia")
        if (!nomedia.exists()) {
            try {
                nomedia.createNewFile()
            } catch (_: Exception) {
            }
        }
        return dir
    }

    private fun safeFileName(id: String): String =
        id.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "video" } + ".mbx"

    fun resolveEncryptedFile(context: Context, id: String): File? {
        val direct = File(vaultDir(context), safeFileName(id))
        return if (direct.exists()) direct else null
    }

    fun ensureLoaded(cryptoPrefs: CryptoPrefs) {
        if (!loadedFromPrefs) {
            loadedFromPrefs = true
            _downloadsFlow.value = readFromPrefs(cryptoPrefs)
        }
    }

    /** Starts an encrypted background download inside private app storage. */
    fun startDownload(
        context: Context,
        cryptoPrefs: CryptoPrefs,
        id: String,
        title: String,
        posterUrl: String,
        url: String
    ): String? {
        if (!isDownloadableUrl(url)) return null
        ensureLoaded(cryptoPrefs)

        activeJobs.remove(id)?.cancel()

        val dest = File(vaultDir(context), safeFileName(id))
        val initial = DownloadItem(
            id = id,
            title = title,
            posterUrl = posterUrl,
            filePath = dest.absolutePath,
            downloadedAt = System.currentTimeMillis(),
            status = STATUS_DOWNLOADING,
            progress = 0,
            bytesDownloaded = 0L,
            totalBytes = 0L
        )
        upsertItem(cryptoPrefs, initial)

        val job = scope.launch {
            var conn: HttpURLConnection? = null
            val tempFile = File(dest.parentFile, "${dest.name}.part")
            try {
                val key = getOrCreateMasterKey(cryptoPrefs)
                val iv = ByteArray(EncryptedFileDataSource.IV_SIZE)
                SecureRandom().nextBytes(iv)

                val cipher = Cipher.getInstance("AES/CTR/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))

                conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                }
                conn.connect()
                if (conn.responseCode !in 200..299) {
                    throw IllegalStateException("HTTP ${conn.responseCode}")
                }

                val total = conn.contentLengthLong.coerceAtLeast(0L)
                var downloaded = 0L
                var lastEmitTime = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { out ->
                        // Write 16-byte random IV header first
                        out.write(iv)
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            val enc = cipher.update(buf, 0, read)
                            if (enc != null && enc.isNotEmpty()) {
                                out.write(enc)
                            }
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitTime >= 350L) {
                                lastEmitTime = now
                                val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                                upsertItem(
                                    cryptoPrefs,
                                    initial.copy(
                                        status = STATUS_DOWNLOADING,
                                        progress = pct,
                                        bytesDownloaded = downloaded,
                                        totalBytes = total
                                    )
                                )
                            }
                        }
                        val tail = cipher.doFinal()
                        if (tail != null && tail.isNotEmpty()) {
                            out.write(tail)
                        }
                    }
                }

                if (dest.exists()) dest.delete()
                if (!tempFile.renameTo(dest)) {
                    tempFile.copyTo(dest, overwrite = true)
                    tempFile.delete()
                }

                upsertItem(
                    cryptoPrefs,
                    initial.copy(
                        status = STATUS_COMPLETED,
                        progress = 100,
                        bytesDownloaded = downloaded,
                        totalBytes = if (total > 0) total else downloaded
                    )
                )
            } catch (e: Exception) {
                try {
                    tempFile.delete()
                } catch (_: Exception) {
                }
                if (activeJobs.containsKey(id)) {
                    upsertItem(
                        cryptoPrefs,
                        initial.copy(
                            status = STATUS_FAILED,
                            errorMessage = e.localizedMessage ?: "Download failed"
                        )
                    )
                }
            } finally {
                activeJobs.remove(id)
                conn?.disconnect()
            }
        }
        activeJobs[id] = job
        return dest.absolutePath
    }

    fun listDownloads(cryptoPrefs: CryptoPrefs): List<DownloadItem> {
        ensureLoaded(cryptoPrefs)
        return _downloadsFlow.value
    }

    private fun readFromPrefs(cryptoPrefs: CryptoPrefs): List<DownloadItem> {
        return try {
            val arr = JSONArray(cryptoPrefs.downloadsJson)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val filePath = o.optString("filePath")
                    val rawStatus = o.optString("status", STATUS_COMPLETED)
                    val id = o.optString("id")
                    val exists = filePath.isNotBlank() && File(filePath).exists()
                    val status = if (rawStatus == STATUS_DOWNLOADING && !activeJobs.containsKey(id)) {
                        if (exists) STATUS_COMPLETED else STATUS_FAILED
                    } else {
                        rawStatus
                    }
                    add(
                        DownloadItem(
                            id = id,
                            title = o.optString("title"),
                            posterUrl = o.optString("posterUrl"),
                            filePath = filePath,
                            downloadedAt = o.optLong("downloadedAt"),
                            status = status,
                            progress = o.optInt("progress", if (status == STATUS_COMPLETED) 100 else 0),
                            bytesDownloaded = o.optLong("bytesDownloaded", 0L),
                            totalBytes = o.optLong("totalBytes", 0L),
                            errorMessage = o.optString("errorMessage", "")
                        )
                    )
                }
            }.sortedByDescending { it.downloadedAt }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun upsertItem(cryptoPrefs: CryptoPrefs, item: DownloadItem) {
        val current = _downloadsFlow.value.filter { it.id != item.id }
        val updated = (listOf(item) + current).sortedByDescending { it.downloadedAt }
        _downloadsFlow.value = updated
        persist(cryptoPrefs, updated)
    }

    fun deleteDownload(cryptoPrefs: CryptoPrefs, item: DownloadItem) {
        activeJobs.remove(item.id)?.cancel()
        try {
            val f = File(item.filePath)
            if (f.exists()) f.delete()
            val part = File("${item.filePath}.part")
            if (part.exists()) part.delete()
        } catch (_: Exception) {
        }
        val updated = _downloadsFlow.value.filter { it.id != item.id }
        _downloadsFlow.value = updated
        persist(cryptoPrefs, updated)
    }

    private fun persist(cryptoPrefs: CryptoPrefs, list: List<DownloadItem>) {
        val arr = JSONArray()
        list.forEach { d ->
            arr.put(JSONObject().apply {
                put("id", d.id)
                put("title", d.title)
                put("posterUrl", d.posterUrl)
                put("filePath", d.filePath)
                put("downloadedAt", d.downloadedAt)
                put("status", d.status)
                put("progress", d.progress)
                put("bytesDownloaded", d.bytesDownloaded)
                put("totalBytes", d.totalBytes)
                put("errorMessage", d.errorMessage)
            })
        }
        cryptoPrefs.downloadsJson = arr.toString()
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1024.0) String.format("%.2f GB", mb / 1024.0)
        else String.format("%.1f MB", mb)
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
