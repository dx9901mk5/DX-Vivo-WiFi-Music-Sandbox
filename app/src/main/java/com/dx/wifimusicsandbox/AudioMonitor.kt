package com.dx.wifimusicsandbox

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Process
import android.provider.Settings
import rikka.shizuku.Shizuku
import top.niunaijun.blackbox.BlackBoxCore
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.NetworkInterface
import java.util.Locale

enum class PlaybackOrigin {
    IDLE,
    SANDBOX,
    EXTERNAL
}

data class AudioStatusSnapshot(
    val wifiStateCode: Int, // 0=switch_off, 1=standby_bt, 2=active_route, 3=active_p2p
    val wifiDetail: String,
    val playbackOrigin: PlaybackOrigin,
    val originText: String,
    val activePkg: String,
    val activeAppName: String,
    val externalInstalledInSandbox: Boolean,
    val canIdentifyExternalName: Boolean,
    val sourceText: String,
    val outputText: String,
    val srcText: String,
    val srcBypassed: Boolean?,
    val shizukuActive: Boolean
)

object AudioMonitor {

    fun isShizukuAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (_: Throwable) {
            false
        }
    }

    fun isShizukuGranted(): Boolean {
        return try {
            Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun isNotificationListenerEnabled(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        return false
    }

    fun captureSnapshot(context: Context): AudioStatusSnapshot {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val cr = context.contentResolver
        val hostUid = Process.myUid()

        val wifiEnable = runCatching { Settings.Global.getInt(cr, "wifi_audio_enable", 0) }.getOrDefault(0)
        val wlanStatus = runCatching { Settings.Global.getInt(cr, "wlan_audio_status", 0) }.getOrDefault(0)
        val p2pIp = detectVivoP2pIp()
        val btDevice = findBluetoothOutputDevice(am)
        val devName = btDevice?.productName?.toString()?.takeIf { it.isNotBlank() } ?: ""

        val shizukuOn = isShizukuGranted()
        val notifOn = isNotificationListenerEnabled(context)
        val halInfo = if (shizukuOn) queryHalViaShizuku() else null

        val p2pUp = !p2pIp.isNullOrEmpty() || (halInfo?.p2pClients ?: 0) > 0
        val wifiCode = when {
            wifiEnable == 0 -> 0
            p2pUp && wlanStatus == 1 -> 3
            p2pUp || wlanStatus == 1 -> 2
            else -> 1
        }

        val baseWifiLabel = when (wifiCode) {
            3 -> context.getString(R.string.wifi_active_p2p)
            2 -> context.getString(R.string.wifi_active_route)
            1 -> context.getString(R.string.wifi_standby)
            else -> context.getString(R.string.wifi_switch_off)
        }
        val wifiExtra = buildList {
            if (devName.isNotEmpty()) add(devName)
            if (!p2pIp.isNullOrEmpty()) add("P2P $p2pIp")
            else if ((halInfo?.p2pClients ?: 0) > 0) add("5GHz xPlay (${halInfo?.p2pClients}ch)")
        }.joinToString(" · ")
        val wifiText = if (wifiExtra.isNotEmpty()) "$baseWifiLabel\n$wifiExtra" else baseWifiLabel

        // --- Active Playback Origin Detection (Sandbox vs Non-Sandbox External App) ---
        val playbackConfigs = runCatching { am.activePlaybackConfigurations }.getOrDefault(emptyList())
        val musicActive = am.isMusicActive || playbackConfigs.isNotEmpty() || (halInfo?.standby == false)

        val sp = context.getSharedPreferences(SandboxApp.PREFS_AUDIO, Context.MODE_PRIVATE)
        val hookTs = sp.getLong("timestamp", 0L)
        val hookAgeMs = System.currentTimeMillis() - hookTs
        val hookPkg = sp.getString("app_pkg", "") ?: ""

        val sandboxChildProcessAlive = isAnySandboxChildProcessRunning(context)
        val sessionPlayerPkg = if (notifOn) queryActiveExternalMediaSessionPkg(context) else null

        // Check if AudioPlaybackConfiguration or Shizuku exposes exact UID / package
        val configUids = extractClientUidsFromConfigs(playbackConfigs)
        val hasOurUidInConfig = configUids.contains(hostUid)
        val externalUidFromConfig = configUids.firstOrNull { it > 1000 && it != hostUid }
        val externalPkgFromUid = externalUidFromConfig?.let { resolvePkgForUid(context, it) }

        val halUid = halInfo?.activeClientUid ?: -1
        val halPid = halInfo?.activeClientPid ?: -1
        val halPkg = halInfo?.activeClientPkg?.takeIf { it.isNotBlank() && it != context.packageName }
            ?: (if (halUid > 1000 && halUid != hostUid) resolvePkgForUid(context, halUid) else null)

        var origin = PlaybackOrigin.IDLE
        var activePkg = ""
        var activeAppName = ""

        if (musicActive) {
            // Priority 1: Explicit UID evidence from HAL / AudioPlaybackConfiguration
            if (halUid == hostUid || hasOurUidInConfig) {
                origin = PlaybackOrigin.SANDBOX
                activePkg = resolveRunningSandboxMusicPkg(halPid).ifBlank { hookPkg.ifBlank { context.packageName } }
                activeAppName = resolveAppName(context, activePkg)
            } else if ((halUid > 1000 && halUid != hostUid) || externalUidFromConfig != null) {
                origin = PlaybackOrigin.EXTERNAL
                activePkg = halPkg ?: externalPkgFromUid ?: sessionPlayerPkg ?: ""
                activeAppName = resolveAppName(context, activePkg)
            } else if (!sessionPlayerPkg.isNullOrBlank() && sessionPlayerPkg != context.packageName) {
                origin = PlaybackOrigin.EXTERNAL
                activePkg = sessionPlayerPkg
                activeAppName = resolveAppName(context, activePkg)
            } else if (sandboxChildProcessAlive && (wlanStatus == 1 || (hookPkg.isNotBlank() && hookAgeMs < 6 * 3600 * 1000L))) {
                origin = PlaybackOrigin.SANDBOX
                activePkg = resolveRunningSandboxMusicPkg(halPid).ifBlank { hookPkg.ifBlank { context.packageName } }
                activeAppName = resolveAppName(context, activePkg)
            } else {
                // Music IS active on the phone right now, AND no sandbox virtual app process is playing!
                // Therefore, 100% certain a NON-SANDBOX external app is currently playing audio!
                origin = PlaybackOrigin.EXTERNAL
                activePkg = halPkg ?: sessionPlayerPkg ?: externalPkgFromUid ?: ""
                activeAppName = resolveAppName(context, activePkg)
            }
        }

        val externalInSandbox = if (origin == PlaybackOrigin.EXTERNAL && activePkg.isNotBlank()) {
            runCatching { BlackBoxCore.get().isInstalled(activePkg, 0) }.getOrDefault(false)
        } else {
            false
        }

        val originText = when (origin) {
            PlaybackOrigin.IDLE -> context.getString(R.string.origin_idle)
            PlaybackOrigin.SANDBOX -> context.getString(
                R.string.origin_sandbox,
                activeAppName.ifBlank { activePkg.ifBlank { context.getString(R.string.origin_sandbox_fallback) } }
            )
            PlaybackOrigin.EXTERNAL -> {
                if (activeAppName.isNotBlank()) {
                    context.getString(R.string.origin_external_named, activeAppName)
                } else {
                    context.getString(R.string.origin_external_unnamed)
                }
            }
        }

        // 1. Source stream (from in-sandbox AudioTrack/AAudio hook + Shizuku track fallback)
        val hookValidForSandbox = origin == PlaybackOrigin.SANDBOX && (hookAgeMs < 6 * 3600 * 1000L)
        var srcRate = if (hookValidForSandbox) sp.getInt("sample_rate", 0) else 0
        var srcBits = if (hookValidForSandbox) sp.getInt("bit_depth", 16) else 0
        var srcCh = if (hookValidForSandbox) sp.getInt("channels", 2) else 2

        if (srcRate <= 0 && halInfo != null && halInfo.trackRate > 0 && !halInfo.standby) {
            srcRate = halInfo.trackRate
            srcBits = halInfo.trackBits
            srcCh = 2
        }

        val sourceText = when {
            srcRate > 0 -> {
                val kbps = (srcRate.toLong() * srcBits * srcCh) / 1000L
                val tag = if (activeAppName.isNotBlank()) " ($activeAppName)" else ""
                "${formatKhz(srcRate)} / ${srcBits}-bit · ${kbps} kbps$tag"
            }
            origin == PlaybackOrigin.EXTERNAL -> context.getString(R.string.audio_external_unknown_rate)
            else -> context.getString(R.string.audio_idle)
        }

        // 2. Output stream (Shizuku exact HAL thread if granted, else vivo Wi-Fi/A2DP device profile)
        var outRate = 0
        var outBits = 0
        var spatializerMixer = false

        if (halInfo != null && halInfo.outRate > 0 && !halInfo.standby) {
            outRate = halInfo.outRate
            outBits = halInfo.outBits
            spatializerMixer = halInfo.isSpatializer
        } else if (musicActive) {
            val effectiveSrcRate = if (srcRate > 0) srcRate else (am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000)
            val noResample = readSystemProperty("persist.vivo.audio.feature.bluetooth.noresample.enable")
                .equals("true", ignoreCase = true) || wlanStatus == 1
            val supportedRates = btDevice?.sampleRates?.takeIf { it.isNotEmpty() }
                ?: intArrayOf(44100, 48000, 88200, 96000)

            outRate = if (btDevice != null && noResample && srcRate > 0) {
                when {
                    supportedRates.contains(effectiveSrcRate) -> effectiveSrcRate
                    effectiveSrcRate > 96000 && supportedRates.contains(96000) -> 96000
                    else -> am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
                }
            } else {
                am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
            }

            outBits = if (btDevice != null && (wlanStatus == 1 || supports24Bit(btDevice))) 24 else 16
        }

        val outputText = if (outRate > 0) {
            val outKbps = (outRate.toLong() * outBits * 2L) / 1000L
            val suffix = if (halInfo != null && halInfo.outRate > 0) " [HAL]" else ""
            "${formatKhz(outRate)} / ${outBits}-bit · ${outKbps} kbps$suffix"
        } else {
            context.getString(R.string.audio_idle)
        }

        // 3. SRC Bypass Verdict
        val (srcText, bypassed) = if (srcRate > 0 && outRate > 0) {
            if (srcRate == outRate) {
                val label = if (spatializerMixer) {
                    context.getString(R.string.src_bypassed_spatial)
                } else {
                    context.getString(R.string.src_bypassed)
                }
                label to true
            } else {
                context.getString(R.string.src_resampled, formatKhz(srcRate), formatKhz(outRate)) to false
            }
        } else {
            context.getString(R.string.src_waiting) to null
        }

        return AudioStatusSnapshot(
            wifiStateCode = wifiCode,
            wifiDetail = wifiText,
            playbackOrigin = origin,
            originText = originText,
            activePkg = activePkg,
            activeAppName = activeAppName,
            externalInstalledInSandbox = externalInSandbox,
            canIdentifyExternalName = shizukuOn || notifOn,
            sourceText = sourceText,
            outputText = outputText,
            srcText = srcText,
            srcBypassed = bypassed,
            shizukuActive = shizukuOn
        )
    }

    private fun resolveRunningSandboxMusicPkg(targetPid: Int): String {
        return try {
            val running = BlackBoxCore.getBActivityManager().getRunningAppProcesses(null, 0)
            val list = running?.mAppProcessInfoList ?: return ""
            if (targetPid > 0) {
                val exact = list.firstOrNull { it != null && it.pid == targetPid }
                val exactPkg = exact?.pkgList?.firstOrNull { !it.isNullOrBlank() }
                if (!exactPkg.isNullOrBlank()) return exactPkg
            }
            // Fallback: pick first running non-GMS sandbox app process
            for (pi in list) {
                val p = pi?.pkgList?.firstOrNull { !it.isNullOrBlank() } ?: continue
                if (p != "com.google.android.gms" && p != "com.android.vending" && !p.startsWith("com.google.android.gsf")) {
                    return p
                }
            }
            ""
        } catch (_: Throwable) {
            ""
        }
    }

    private fun isAnySandboxChildProcessRunning(context: Context): Boolean {
        return try {
            val actMgr = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            val prefix = "${context.packageName}:p"
            actMgr.runningAppProcesses?.any { proc ->
                proc.processName != null && proc.processName.startsWith(prefix)
            } ?: false
        } catch (_: Throwable) {
            false
        }
    }

    private fun extractClientUidsFromConfigs(configs: List<AudioPlaybackConfiguration>): Set<Int> {
        val uids = mutableSetOf<Int>()
        for (cfg in configs) {
            try {
                val stateMethod = cfg.javaClass.getMethod("getPlayerState")
                val state = stateMethod.invoke(cfg) as? Int ?: 2
                // PLAYER_STATE_STARTED == 2
                if (state != 2) continue
            } catch (_: Throwable) {}

            try {
                val uidMethod = cfg.javaClass.getMethod("getClientUid")
                val uid = uidMethod.invoke(cfg) as? Int ?: -1
                if (uid > 0) uids.add(uid)
            } catch (_: Throwable) {}
        }
        return uids
    }

    private fun queryActiveExternalMediaSessionPkg(@Suppress("UNUSED_PARAMETER") context: Context): String? {
        return null
    }

    private fun resolvePkgForUid(context: Context, uid: Int): String? {
        if (uid <= 1000) return null
        return try {
            context.packageManager.getPackagesForUid(uid)?.firstOrNull()
        } catch (_: Throwable) {
            null
        }
    }

    private fun formatKhz(hz: Int): String {
        return if (hz % 1000 == 0) {
            "${hz / 1000} kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", hz / 1000.0)
        }
    }

    fun resolveAppName(context: Context, pkg: String): String {
        if (pkg.isBlank()) return ""
        return try {
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString()
        } catch (_: Throwable) {
            try {
                val vApp = BlackBoxCore.getBPackageManager().getApplicationInfo(pkg, 0, 0)
                if (vApp != null) context.packageManager.getApplicationLabel(vApp).toString() else pkg
            } catch (_: Throwable) {
                pkg.substringAfterLast('.')
            }
        }
    }

    private fun findBluetoothOutputDevice(am: AudioManager): AudioDeviceInfo? {
        return try {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && it.type == AudioDeviceInfo.TYPE_BLE_BROADCAST)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun supports24Bit(dev: AudioDeviceInfo): Boolean {
        return try {
            dev.encodings.any {
                it == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                    it == AudioFormat.ENCODING_PCM_FLOAT ||
                    it == AudioFormat.ENCODING_PCM_32BIT
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun detectVivoP2pIp(): String? {
        return try {
            val ifaces = NetworkInterface.getNetworkInterfaces() ?: return null
            while (ifaces.hasMoreElements()) {
                val nif = ifaces.nextElement()
                if (!nif.isUp) continue
                val name = nif.name.lowercase(Locale.US)
                val addrs = nif.inetAddresses
                while (addrs.hasMoreElements()) {
                    val ip = addrs.nextElement().hostAddress ?: continue
                    if (ip.startsWith("192.168.49.") || (name.startsWith("p2p") && !ip.contains(":"))) {
                        return ip
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun readSystemProperty(key: String): String {
        return try {
            val cls = Class.forName("android.os.SystemProperties")
            val m = cls.getMethod("get", String::class.java, String::class.java)
            (m.invoke(null, key, "") as? String) ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    private data class HalSnapshot(
        val standby: Boolean,
        val outRate: Int,
        val outBits: Int,
        val trackRate: Int,
        val trackBits: Int,
        val isSpatializer: Boolean,
        val p2pClients: Int,
        val activeClientUid: Int,
        val activeClientPid: Int,
        val activeClientPkg: String
    )

    private fun queryHalViaShizuku(): HalSnapshot? {
        return try {
            val newProcMethod = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            ).apply { isAccessible = true }

            val cmd = arrayOf(
                "sh", "-c",
                "dumpsys media.audio_flinger | grep -B 3 -A 40 'Standby: no'; echo '===AUDIO==='; dumpsys audio | grep -E 'state:started|PLAYER_STATE_STARTED' | tail -n 5; echo '===NEIGH==='; ip neigh | grep -c '192.168.49'"
            )
            val proc = newProcMethod.invoke(null, cmd, null, null) as java.lang.Process
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            proc.waitFor()

            val flingerPart = out.substringBefore("===AUDIO===")
            val audioPart = out.substringAfter("===AUDIO===", "").substringBefore("===NEIGH===")
            val neighPart = out.substringAfter("===NEIGH===", "0").trim()

            var outRate = 0
            var outBits = 24
            var trackRate = 0
            var trackBits = 24
            var isSpatial = false
            var standby = true
            var clientUid = -1
            var clientPid = -1
            var clientPkg = ""

            if (flingerPart.contains("Standby: no")) {
                standby = false
                if (flingerPart.contains("SPATIALIZER")) isSpatial = true
                Regex("Sample rate:\\s*(\\d+)\\s*Hz").find(flingerPart)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                    outRate = it
                }
                Regex("HAL format:.*PCM_(\\d+)_BIT").find(flingerPart)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                    outBits = it
                }
                if (flingerPart.contains("PCM_FLOAT")) outBits = 32

                // Try extracting exact per-track sample rate from AudioFlinger active tracks table
                Regex("\\b(44100|48000|88200|96000|176400|192000)\\b").findAll(flingerPart).lastOrNull()?.value?.toIntOrNull()?.let {
                    trackRate = it
                }
                if (trackRate <= 0) trackRate = outRate
                trackBits = outBits
            }

            // Parse dumpsys audio active player line:
            // Android 14-16: "AudioPlaybackConfiguration piid:271 ... u/pid:10560/30654 state:started ... FormatInfo{..., sampleRate=48000}"
            // Older Android: "uid:10345 pkg:com.google.android.apps.youtube.music state:started"
            if (audioPart.isNotBlank()) {
                val startedLines = audioPart.lines().filter { it.isNotBlank() && it.contains("state:started") }
                val targetLine = startedLines.lastOrNull { it.contains("USAGE_MEDIA") || it.contains("CONTENT_TYPE_MUSIC") }
                    ?: startedLines.lastOrNull()
                    ?: audioPart.lines().lastOrNull { it.isNotBlank() }
                    ?: ""
                val upidMatch = Regex("u/pid:(\\d+)/(\\d+)").find(targetLine)
                if (upidMatch != null) {
                    upidMatch.groupValues.getOrNull(1)?.toIntOrNull()?.let { clientUid = it }
                    upidMatch.groupValues.getOrNull(2)?.toIntOrNull()?.let { clientPid = it }
                } else {
                    Regex("uid:(\\d+)").find(targetLine)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                        clientUid = it
                    }
                }
                Regex("pkg:([a-zA-Z0-9_.]+)").find(targetLine)?.groupValues?.getOrNull(1)?.let {
                    clientPkg = it
                }
                Regex("sampleRate=(\\d+)").find(targetLine)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { sr ->
                    if (sr > 0) {
                        trackRate = sr
                        if (sr <= 48000) trackBits = 16
                    }
                }
            }

            val p2pCount = neighPart.lines().firstOrNull()?.trim()?.toIntOrNull() ?: 0

            HalSnapshot(
                standby = standby,
                outRate = outRate,
                outBits = outBits,
                trackRate = trackRate,
                trackBits = trackBits,
                isSpatializer = isSpatial,
                p2pClients = p2pCount,
                activeClientUid = clientUid,
                activeClientPid = clientPid,
                activeClientPkg = clientPkg
            )
        } catch (_: Throwable) {
            null
        }
    }
}
