package com.dx.wifimusicsandbox

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

object AutoUpdater {

    data class ReleaseInfo(
        val versionName: String,
        val tagName: String,
        val changelog: String,
        val apkUrl: String
    )

    fun isAutoCheckEnabled(context: Context): Boolean {
        return context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean("auto_check_update", true)
    }

    fun setAutoCheckEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit().putBoolean("auto_check_update", enabled).apply()
    }

    fun checkForUpdates(activity: Activity, scope: CoroutineScope, silentIfLatest: Boolean) {
        if (!silentIfLatest) {
            Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show()
        }

        scope.launch {
            val result = withContext(Dispatchers.IO) { fetchLatestRelease() }
            result.onSuccess { rel ->
                if (isNewerVersion(rel.versionName, BuildConfig.VERSION_NAME)) {
                    showUpdateAvailableDialog(activity, scope, rel)
                } else if (!silentIfLatest) {
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.update_latest_toast, BuildConfig.VERSION_NAME),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                if (!silentIfLatest) {
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.update_error, err.message ?: "Network error"),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun fetchLatestRelease(): Result<ReleaseInfo> {
        return runCatching {
            val apiUrl = "https://api.github.com/repos/${BuildConfig.GITHUB_REPO}/releases/latest"
            val conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 12000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "DX-Vivo-WiFi-Music-Sandbox/${BuildConfig.VERSION_NAME}")
            }
            if (conn.responseCode != 200) {
                throw IllegalStateException("HTTP ${conn.responseCode}")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "")
            val cleanVer = tag.removePrefix("v").removePrefix("V").trim()
            val notes = json.optString("body", "").ifBlank { "Bug fixes and stability improvements." }

            val assets = json.optJSONArray("assets")
            var apkDownloadUrl = ""
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name", "")
                    if (name.endsWith(".apk", ignoreCase = true)) {
                        apkDownloadUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
            }
            if (cleanVer.isEmpty() || apkDownloadUrl.isEmpty()) {
                throw IllegalStateException("No APK asset in latest release")
            }
            ReleaseInfo(cleanVer, tag, notes, apkDownloadUrl)
        }
    }

    private fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.split(".", "-").mapNotNull { it.toIntOrNull() }
        val cParts = current.split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun showUpdateAvailableDialog(activity: Activity, scope: CoroutineScope, rel: ReleaseInfo) {
        if (activity.isFinishing) return
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(R.string.update_found_title, "v${rel.versionName}"))
            .setMessage(rel.changelog)
            .setPositiveButton(R.string.update_btn_download) { _, _ ->
                downloadAndInstallApk(activity, scope, rel)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun downloadAndInstallApk(activity: Activity, scope: CoroutineScope, rel: ReleaseInfo) {
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 48, 56, 32)
        }
        val label = TextView(activity).apply {
            text = activity.getString(R.string.update_downloading, 0)
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            setPadding(0, 24, 0, 0)
        }
        container.addView(label)
        container.addView(bar)

        val dlg = AlertDialog.Builder(activity)
            .setCancelable(false)
            .setView(container)
            .create()
        dlg.show()

        scope.launch {
            val fileResult = withContext(Dispatchers.IO) {
                runCatching {
                    val dir = File(activity.cacheDir, "updates").apply { mkdirs() }
                    val outFile = File(dir, "DX-Vivo-WiFi-Music-Sandbox-${rel.versionName}.apk")
                    val conn = (URL(rel.apkUrl).openConnection() as HttpURLConnection).apply {
                        instanceFollowRedirects = true
                        connectTimeout = 15000
                        readTimeout = 30000
                        setRequestProperty("User-Agent", "DX-Vivo-WiFi-Music-Sandbox")
                    }
                    val total = conn.contentLengthLong
                    var downloaded = 0L
                    conn.inputStream.use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buf = ByteArray(16384)
                            var read: Int
                            while (input.read(buf).also { read = it } != -1) {
                                output.write(buf, 0, read)
                                downloaded += read
                                if (total > 0) {
                                    val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                    withContext(Dispatchers.Main) {
                                        bar.progress = pct
                                        label.text = activity.getString(R.string.update_downloading, pct)
                                    }
                                }
                            }
                        }
                    }
                    outFile
                }
            }

            if (!activity.isFinishing && dlg.isShowing) dlg.dismiss()

            fileResult.onSuccess { apkFile ->
                promptInstallApk(activity, apkFile)
            }.onFailure { err ->
                Toast.makeText(
                    activity,
                    activity.getString(R.string.update_error, err.message ?: "Download failed"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun promptInstallApk(activity: Activity, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            try {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${activity.packageName}")
                )
                activity.startActivity(permIntent)
            } catch (_: Throwable) {}
        }

        try {
            val uri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.dxfileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(installIntent)
        } catch (t: Throwable) {
            Toast.makeText(
                activity,
                activity.getString(R.string.update_error, t.message ?: "Install intent error"),
                Toast.LENGTH_LONG
            ).show()
        }
    }
}
