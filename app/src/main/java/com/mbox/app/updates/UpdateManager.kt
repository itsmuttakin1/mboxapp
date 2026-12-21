package com.mbox.app.updates

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.mbox.app.BuildConfig
import com.mbox.app.R
import com.mbox.app.models.AppConfig
import com.mbox.app.security.InputValidator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object UpdateManager {

    private var activeUpdateDialog: AlertDialog? = null

    fun isUpdateAvailable(config: AppConfig): Boolean {
        if (config.latestVersionCode > BuildConfig.VERSION_CODE) return true
        return compareSemVer(config.latestVersion, BuildConfig.VERSION_NAME) > 0
    }

    fun showUpdateDialog(
        activity: Activity,
        config: AppConfig,
        scope: CoroutineScope,
        onLaterOrDone: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        activeUpdateDialog?.dismiss()

        val view = LayoutInflater.from(activity).inflate(R.layout.dialog_app_update, null)
        val card = view.findViewById<View>(R.id.updateDialogCard)
        val ivIcon = view.findViewById<ImageView>(R.id.ivUpdateIcon)
        val tvBadge = view.findViewById<TextView>(R.id.tvUpdateVersionBadge)
        val tvMsg = view.findViewById<TextView>(R.id.tvUpdateMessage)
        val btnUpdateNow = view.findViewById<MaterialButton>(R.id.btnUpdateNow)
        val btnLater = view.findViewById<MaterialButton>(R.id.btnUpdateLater)
        val layoutProgress = view.findViewById<View>(R.id.layoutUpdateProgress)
        val progressBar = view.findViewById<LinearProgressIndicator>(R.id.progressUpdateDownload)
        val tvProgressSize = view.findViewById<TextView>(R.id.tvUpdateProgressSize)
        val tvProgressPercent = view.findViewById<TextView>(R.id.tvUpdateProgressPercent)
        val tvError = view.findViewById<TextView>(R.id.tvUpdateError)

        tvBadge.text = "v${config.latestVersion}"
        val msg = config.updateMessage.trim()
        if (msg.isNotEmpty()) {
            tvMsg.visibility = View.VISIBLE
            tvMsg.text = msg
        } else {
            tvMsg.visibility = View.GONE
        }

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(view)
            .setCancelable(!config.forceUpdate)
            .create()

        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        var downloadedApk: File? = null
        var downloading = false

        fun startDownload() {
            if (downloading) return
            if (config.updateUrl.isBlank() || !InputValidator.isSafeWebUrl(config.updateUrl)) {
                tvError.visibility = View.VISIBLE
                tvError.text = "Update link unavailable. Please try again later."
                return
            }
            if (!isApkUrl(config.updateUrl)) {
                // Safe browser fallback for hosted release page / Play Store links
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(config.updateUrl)))
                if (!config.forceUpdate) {
                    dialog.dismiss()
                    onLaterOrDone()
                }
                return
            }
            downloading = true
            downloadedApk = null
            tvError.visibility = View.GONE
            layoutProgress.visibility = View.VISIBLE
            progressBar.isIndeterminate = true
            progressBar.progress = 0
            tvProgressPercent.text = "0%"
            tvProgressSize.text = "Preparing download\u2026"
            btnUpdateNow.isEnabled = false
            btnUpdateNow.text = "Downloading\u2026"
            btnLater.visibility = View.GONE
            dialog.setCancelable(false)

            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    downloadApkToCache(activity, config.updateUrl) { downloaded, total ->
                        activity.runOnUiThread {
                            if (total > 0) {
                                val percent = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                if (progressBar.isIndeterminate) progressBar.isIndeterminate = false
                                progressBar.setProgressCompat(percent, true)
                                tvProgressPercent.text = "$percent%"
                                tvProgressSize.text = "${formatMb(downloaded)} / ${formatMb(total)}"
                            } else {
                                progressBar.isIndeterminate = true
                                tvProgressPercent.text = ""
                                tvProgressSize.text = "Downloaded ${formatMb(downloaded)}"
                            }
                        }
                    }
                }
                downloading = false
                if (activity.isFinishing || activity.isDestroyed) return@launch
                result.onSuccess { apkFile ->
                    downloadedApk = apkFile
                    progressBar.isIndeterminate = false
                    progressBar.setProgressCompat(100, true)
                    tvProgressPercent.text = "100%"
                    tvProgressSize.text = "Download complete \u2022 ${formatMb(apkFile.length())}"
                    btnUpdateNow.isEnabled = true
                    btnUpdateNow.text = "Install / Update"
                    if (!config.forceUpdate && config.optionalUpdate) {
                        btnLater.visibility = View.VISIBLE
                        dialog.setCancelable(true)
                    }
                }.onFailure { err ->
                    layoutProgress.visibility = View.GONE
                    tvError.visibility = View.VISIBLE
                    tvError.text = "Download failed: ${err.localizedMessage ?: "network error"}. Check your connection and try again."
                    btnUpdateNow.isEnabled = true
                    btnUpdateNow.text = "Retry Download"
                    if (!config.forceUpdate && config.optionalUpdate) {
                        btnLater.visibility = View.VISIBLE
                        dialog.setCancelable(true)
                    }
                }
            }
        }

        btnUpdateNow.setOnClickListener {
            val apk = downloadedApk
            if (apk != null && apk.exists()) {
                installApk(activity, apk)
            } else {
                startDownload()
            }
        }

        if (!config.forceUpdate && config.optionalUpdate) {
            btnLater.visibility = View.VISIBLE
            btnLater.setOnClickListener {
                dialog.dismiss()
                onLaterOrDone()
            }
            dialog.setOnCancelListener { onLaterOrDone() }
        } else {
            btnLater.visibility = View.GONE
        }

        activeUpdateDialog = dialog
        dialog.show()

        card.alpha = 0f
        card.scaleX = 0.84f
        card.scaleY = 0.84f
        card.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(320L)
            .setInterpolator(OvershootInterpolator(1.1f))
            .start()

        ivIcon.animate()
            .rotationBy(360f)
            .setDuration(700L)
            .start()
    }

    private fun isApkUrl(urlString: String): Boolean {
        val clean = urlString.substringBefore('?').substringBefore('#')
        return clean.lowercase().endsWith(".apk") || urlString.contains("apk", ignoreCase = true)
    }

    private fun formatMb(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))

    private fun downloadApkToCache(
        context: Context,
        urlString: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): Result<File> {
        return try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "mbox_update.apk")
            val partFile = File(dir, "mbox_update.apk.part")
            if (partFile.exists()) partFile.delete()
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("User-Agent", "MBOX-Android-Updater")
            }
            conn.connect()
            if (conn.responseCode !in 200..299) {
                conn.disconnect()
                return Result.failure(IllegalStateException("HTTP ${conn.responseCode}"))
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastUiUpdate = 0L
            var lastPercent = -1
            onProgress(0L, total)
            conn.inputStream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        val now = System.currentTimeMillis()
                        val percent = if (total > 0) ((downloaded * 100L) / total).toInt() else -1
                        if (percent != lastPercent || now - lastUiUpdate >= 150L) {
                            lastPercent = percent
                            lastUiUpdate = now
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, total)
            if (downloaded <= 0L || (total > 0 && downloaded < total)) {
                partFile.delete()
                return Result.failure(IllegalStateException("incomplete download"))
            }
            if (outFile.exists()) outFile.delete()
            if (!partFile.renameTo(outFile)) {
                partFile.copyTo(outFile, overwrite = true)
                partFile.delete()
            }
            Result.success(outFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun installApk(activity: Activity, apkFile: File) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(
                activity,
                "Please allow 'Install unknown apps' for M BOX to complete the update.",
                Toast.LENGTH_LONG
            ).show()
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}")
            )
            activity.startActivity(settingsIntent)
            return
        }

        val uri = FileProvider.getUriForFile(
            activity,
            "${activity.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        activity.startActivity(intent)
    }

    private fun compareSemVer(remote: String, local: String): Int {
        val rParts = remote.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val lParts = local.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(rParts.size, lParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val l = lParts.getOrElse(i) { 0 }
            if (r != l) return r.compareTo(l)
        }
        return 0
    }
}
