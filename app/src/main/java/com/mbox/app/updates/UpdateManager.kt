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

        btnUpdateNow.setOnClickListener {
            if (config.updateUrl.isBlank() || !InputValidator.isSafeWebUrl(config.updateUrl)) {
                Toast.makeText(activity, "Update link unavailable", Toast.LENGTH_SHORT).show()
                if (!config.forceUpdate) {
                    dialog.dismiss()
                    onLaterOrDone()
                }
            } else {
                dialog.dismiss()
                startApkDownloadAndInstall(activity, config.updateUrl, config.forceUpdate, scope, onLaterOrDone)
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

    private fun startApkDownloadAndInstall(
        activity: Activity,
        urlString: String,
        forceUpdate: Boolean,
        scope: CoroutineScope,
        onComplete: () -> Unit
    ) {
        if (!urlString.lowercase().endsWith(".apk") && !urlString.contains("apk", ignoreCase = true)) {
            // Safe browser fallback for hosted release page / Play Store links
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlString))
            activity.startActivity(intent)
            if (!forceUpdate) onComplete()
            return
        }

        val progressView = LayoutInflater.from(activity).inflate(R.layout.dialog_download_progress, null)
        val progressBar = progressView.findViewById<LinearProgressIndicator>(R.id.progressDownload)
        val tvPercent = progressView.findViewById<TextView>(R.id.tvDownloadStatus)

        val dialog: AlertDialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Downloading M BOX Update")
            .setView(progressView)
            .setCancelable(false)
            .show()

        scope.launch {
            val apkResult = withContext(Dispatchers.IO) {
                downloadApkToCache(activity, urlString) { percent ->
                    activity.runOnUiThread {
                        progressBar.isIndeterminate = percent < 0
                        if (percent >= 0) {
                            progressBar.progress = percent
                            tvPercent.text = "Downloading… $percent%"
                        }
                    }
                }
            }
            dialog.dismiss()
            apkResult.onSuccess { apkFile ->
                installApk(activity, apkFile)
                if (!forceUpdate) onComplete()
            }.onFailure { err ->
                Toast.makeText(
                    activity,
                    "Update download failed: ${err.localizedMessage}",
                    Toast.LENGTH_LONG
                ).show()
                if (!forceUpdate) onComplete()
            }
        }
    }

    private fun downloadApkToCache(
        context: Context,
        urlString: String,
        onProgress: (Int) -> Unit
    ): Result<File> {
        return try {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(dir, "mbox_update.apk")
            val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
            }
            conn.connect()
            if (conn.responseCode !in 200..299) {
                return Result.failure(IllegalStateException("HTTP ${conn.responseCode}"))
            }
            val total = conn.contentLengthLong
            conn.inputStream.use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(8192)
                    var read: Int
                    var downloaded = 0L
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            onProgress(((downloaded * 100L) / total).toInt().coerceIn(0, 100))
                        } else {
                            onProgress(-1)
                        }
                    }
                }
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
