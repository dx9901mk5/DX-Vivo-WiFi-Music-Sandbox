package com.dx.wifimusicsandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import org.json.JSONObject
import top.niunaijun.blackbox.BlackBoxCore
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Manages lightweight open-source microG Services Core (`com.google.android.gms`)
 * and microG Companion (`com.android.vending`) inside the Bcore virtual sandbox.
 *
 * Unlike stock 350 MB Android 16 Chimera GMS (which requires privileged system UID &
 * dynamic Chimera module loading), microG runs 100% cleanly in user-space with our
 * sandbox's built-in Google signature spoofing (`IPackageManagerProxy`), allowing
 * unpatched YouTube Music and Google Account OAuth sign-in without Root.
 */
object MicroGInstaller {

    const val GMS_PKG = "com.google.android.gms"
    const val VENDING_PKG = "com.android.vending"

    val LOGIN_COMPONENT = ComponentName(GMS_PKG, "org.microg.gms.auth.login.LoginActivity")

    private const val GITHUB_LATEST_API = "https://api.github.com/repos/microg/GmsCore/releases/latest"
    private const val FALLBACK_GMS_URL =
        "https://github.com/microg/GmsCore/releases/download/v0.3.18.252432/com.google.android.gms-252432036.apk"
    private const val FALLBACK_VENDING_URL =
        "https://github.com/microg/GmsCore/releases/download/v0.3.18.252432/com.android.vending-84022636.apk"

    private const val MIN_VALID_GMS_BYTES = 40_000_000L
    private const val MIN_VALID_VENDING_BYTES = 1_000_000L

    private val LEGACY_GOOGLE_PACKAGES = listOf(
        GMS_PKG,
        VENDING_PKG,
        "com.google.android.gsf",
        "com.google.android.gsf.login",
        "com.google.android.configupdater",
        "com.google.android.ext.services",
        "com.google.android.syncadapters.calendar",
        "com.google.android.syncadapters.contacts"
    )

    fun isMicroGInstalled(userId: Int = 0): Boolean {
        return runCatching {
            val core = BlackBoxCore.get()
            if (!core.isInstalled(GMS_PKG, userId)) return false
            BlackBoxCore.getBPackageManager().getActivityInfo(LOGIN_COMPONENT, 0, userId) != null
        }.getOrDefault(false)
    }

    fun uninstallSandboxGms(userId: Int = 0) {
        val core = BlackBoxCore.get()
        for (pkg in LEGACY_GOOGLE_PACKAGES) {
            runCatching { core.stopPackage(pkg, userId) }
            runCatching { core.uninstallPackageAsUser(pkg, userId) }
        }
    }

    fun ensureMicroGInstalled(
        context: Context,
        userId: Int = 0,
        onStatus: (String) -> Unit
    ): Result<Unit> {
        return runCatching {
            val core = BlackBoxCore.get()

            // 1. Clean up legacy cloned stock Chimera GMS if present from older builds
            if (core.isInstalled(GMS_PKG, userId) && !isMicroGInstalled(userId)) {
                onStatus(context.getString(R.string.microg_status_cleaning_legacy))
                uninstallSandboxGms(userId)
            }

            val cacheDir = File(context.filesDir, "microg").apply { mkdirs() }
            val gmsApk = File(cacheDir, "com.google.android.gms.apk")
            val vendingApk = File(cacheDir, "com.android.vending.apk")

            if (isMicroGInstalled(userId)) {
                if (!core.isInstalled(VENDING_PKG, userId) &&
                    vendingApk.exists() && vendingApk.length() >= MIN_VALID_VENDING_BYTES
                ) {
                    runCatching { core.installPackageAsUser(vendingApk, userId) }
                }
                return@runCatching
            }

            // 2. Resolve download URLs (only queried if local cache is missing)
            val needGmsDownload = !gmsApk.exists() || gmsApk.length() < MIN_VALID_GMS_BYTES
            val needVendingDownload = !vendingApk.exists() || vendingApk.length() < MIN_VALID_VENDING_BYTES

            var gmsUrl = FALLBACK_GMS_URL
            var vendingUrl = FALLBACK_VENDING_URL
            if (needGmsDownload || needVendingDownload) {
                runCatching {
                    val pair = resolveLatestMicroGUrls()
                    if (pair != null) {
                        gmsUrl = pair.first
                        vendingUrl = pair.second
                    }
                }
            }

            if (needGmsDownload) {
                downloadFileWithProgress(
                    context = context,
                    urlStr = gmsUrl,
                    destFile = gmsApk,
                    minBytes = MIN_VALID_GMS_BYTES
                ) { pct ->
                    onStatus(context.getString(R.string.microg_status_downloading_core, pct))
                }
            }

            if (needVendingDownload) {
                downloadFileWithProgress(
                    context = context,
                    urlStr = vendingUrl,
                    destFile = vendingApk,
                    minBytes = MIN_VALID_VENDING_BYTES
                ) { pct ->
                    onStatus(context.getString(R.string.microg_status_downloading_companion, pct))
                }
            }

            // 3. Install into Bcore sandbox
            onStatus(context.getString(R.string.microg_status_installing))
            val gmsRes = core.installPackageAsUser(gmsApk, userId)
            if (!gmsRes.success) {
                throw IllegalStateException(gmsRes.msg ?: context.getString(R.string.microg_error_install_failed))
            }
            if (vendingApk.exists() && vendingApk.length() >= MIN_VALID_VENDING_BYTES) {
                runCatching { core.installPackageAsUser(vendingApk, userId) }
            }

            if (!isMicroGInstalled(userId)) {
                throw IllegalStateException(context.getString(R.string.microg_error_login_not_registered))
            }
        }
    }

    fun launchLoginActivity(userId: Int = 0): Boolean {
        return runCatching {
            val intent = Intent("com.google.android.gms.auth.login.LOGIN").apply {
                setPackage(GMS_PKG)
                component = LOGIN_COMPONENT
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            BlackBoxCore.get().startActivity(intent, userId)
            true
        }.getOrDefault(false)
    }

    fun launchMicroGSettings(userId: Int = 0): Boolean {
        return runCatching {
            BlackBoxCore.get().launchApk(GMS_PKG, userId)
        }.getOrDefault(false)
    }

    private fun resolveLatestMicroGUrls(): Pair<String, String>? {
        val conn = (URL(GITHUB_LATEST_API).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "DX-Vivo-WiFi-Music-Sandbox/${BuildConfig.VERSION_NAME}")
        }
        if (conn.responseCode != 200) return null
        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        val assets = json.optJSONArray("assets") ?: return null
        var gms: String? = null
        var vending: String? = null
        for (i in 0 until assets.length()) {
            val obj = assets.getJSONObject(i)
            val name = obj.optString("name", "")
            val url = obj.optString("browser_download_url", "")
            if (!name.endsWith(".apk") || name.contains("-hw") || url.isBlank()) continue
            if (name.startsWith("com.google.android.gms-") && gms == null) {
                gms = url
            } else if (name.startsWith("com.android.vending-") && vending == null) {
                vending = url
            }
        }
        return if (gms != null && vending != null) Pair(gms, vending) else null
    }

    private fun downloadFileWithProgress(
        context: Context,
        urlStr: String,
        destFile: File,
        minBytes: Long,
        onPercent: (Int) -> Unit
    ) {
        val tmpFile = File(destFile.parentFile, "${destFile.name}.part")
        if (tmpFile.exists()) tmpFile.delete()
        onPercent(0)

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("User-Agent", "DX-Vivo-WiFi-Music-Sandbox/${BuildConfig.VERSION_NAME}")
        }
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("HTTP ${conn.responseCode}")
        }
        val total = conn.contentLengthLong
        var downloaded = 0L
        var lastPct = -1

        conn.inputStream.use { input ->
            FileOutputStream(tmpFile).use { output ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                    downloaded += read
                    if (total > 0) {
                        val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                        if (pct != lastPct) {
                            lastPct = pct
                            onPercent(pct)
                        }
                    }
                }
            }
        }

        if (tmpFile.length() < minBytes) {
            val bytes = tmpFile.length()
            tmpFile.delete()
            throw IllegalStateException(context.getString(R.string.microg_error_incomplete_download, bytes))
        }
        if (destFile.exists()) destFile.delete()
        if (!tmpFile.renameTo(destFile)) {
            tmpFile.copyTo(destFile, overwrite = true)
            tmpFile.delete()
        }
    }
}
