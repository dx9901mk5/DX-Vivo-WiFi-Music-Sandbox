package com.dx.wifimusicsandbox

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.provider.Settings
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.NetworkInterface
import java.util.Locale

data class AudioStatusSnapshot(
    val wifiStateCode: Int, // 0=switch_off, 1=standby_bt, 2=active_route, 3=active_p2p
    val wifiDetail: String,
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

    fun captureSnapshot(context: Context): AudioStatusSnapshot {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val cr = context.contentResolver

        val wifiEnable = runCatching { Settings.Global.getInt(cr, "wifi_audio_enable", 0) }.getOrDefault(0)
        val wlanStatus = runCatching { Settings.Global.getInt(cr, "wlan_audio_status", 0) }.getOrDefault(0)
        val p2pIp = detectVivoP2pIp()
        val btDevice = findBluetoothOutputDevice(am)
        val devName = btDevice?.productName?.toString()?.takeIf { it.isNotBlank() } ?: ""

        val shizukuOn = isShizukuGranted()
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

        // 1. Source stream (from in-sandbox AudioTrack/AAudio hook + Shizuku track fallback)
        val musicActive = am.isMusicActive || (halInfo?.standby == false)
        val sp = context.getSharedPreferences(SandboxApp.PREFS_AUDIO, Context.MODE_PRIVATE)
        val hookTs = sp.getLong("timestamp", 0L)
        val hookRecent = (System.currentTimeMillis() - hookTs) < 6 * 3600 * 1000L
        var srcRate = if (musicActive && hookRecent) sp.getInt("sample_rate", 0) else 0
        var srcBits = if (musicActive && hookRecent) sp.getInt("bit_depth", 16) else 0
        var srcCh = if (musicActive && hookRecent) sp.getInt("channels", 2) else 2
        val srcPkg = if (musicActive && hookRecent) sp.getString("app_pkg", "") ?: "" else ""

        if (srcRate <= 0 && halInfo != null && halInfo.trackRate > 0 && !halInfo.standby) {
            srcRate = halInfo.trackRate
            srcBits = halInfo.trackBits
            srcCh = 2
        }

        val sourceText = if (srcRate > 0) {
            val kbps = (srcRate.toLong() * srcBits * srcCh) / 1000L
            val appLabel = resolveAppName(context, srcPkg)
            val tag = if (appLabel.isNotEmpty()) " ($appLabel)" else ""
            "${formatKhz(srcRate)} / ${srcBits}-bit · ${kbps} kbps$tag"
        } else {
            context.getString(R.string.audio_idle)
        }

        // 2. Output stream (Shizuku exact HAL thread if granted, else vivo Wi-Fi/A2DP device profile)
        var outRate = 0
        var outBits = 0
        var spatializerMixer = false

        if (halInfo != null && halInfo.outRate > 0 && !halInfo.standby) {
            outRate = halInfo.outRate
            outBits = halInfo.outBits
            spatializerMixer = halInfo.isSpatializer
        } else if (musicActive && srcRate > 0) {
            val noResample = readSystemProperty("persist.vivo.audio.feature.bluetooth.noresample.enable")
                .equals("true", ignoreCase = true) || wlanStatus == 1
            val supportedRates = btDevice?.sampleRates?.takeIf { it.isNotEmpty() }
                ?: intArrayOf(44100, 48000, 88200, 96000)

            outRate = if (btDevice != null && noResample) {
                when {
                    supportedRates.contains(srcRate) -> srcRate
                    srcRate > 96000 && supportedRates.contains(96000) -> 96000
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
            sourceText = sourceText,
            outputText = outputText,
            srcText = srcText,
            srcBypassed = bypassed,
            shizukuActive = shizukuOn
        )
    }

    private fun formatKhz(hz: Int): String {
        return if (hz % 1000 == 0) {
            "${hz / 1000} kHz"
        } else {
            String.format(Locale.US, "%.1f kHz", hz / 1000.0)
        }
    }

    private fun resolveAppName(context: Context, pkg: String): String {
        if (pkg.isBlank()) return ""
        return try {
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(ai).toString()
        } catch (_: Throwable) {
            try {
                val vApp = top.niunaijun.blackbox.BlackBoxCore.getBPackageManager().getApplicationInfo(pkg, 0, 0)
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
                    it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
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
        val p2pClients: Int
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
                "dumpsys media.audio_flinger | grep -B 3 -A 35 'Standby: no'; echo '===NEIGH==='; ip neigh | grep -c '192.168.49'"
            )
            val proc = newProcMethod.invoke(null, cmd, null, null) as Process
            val out = BufferedReader(InputStreamReader(proc.inputStream)).use { it.readText() }
            proc.waitFor()

            var outRate = 0
            var outBits = 24
            var trackRate = 0
            var trackBits = 24
            var isSpatial = false
            var standby = true

            if (out.contains("Standby: no")) {
                standby = false
                if (out.contains("SPATIALIZER")) isSpatial = true
                Regex("Sample rate:\\s*(\\d+)\\s*Hz").find(out)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                    outRate = it
                }
                Regex("HAL format:.*PCM_(\\d+)_BIT").find(out)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
                    outBits = it
                }
                if (out.contains("PCM_FLOAT")) outBits = 32
                trackRate = outRate
                trackBits = outBits
            }

            val neighPart = out.substringAfter("===NEIGH===", "0").trim()
            val p2pCount = neighPart.lines().firstOrNull()?.trim()?.toIntOrNull() ?: 0

            HalSnapshot(standby, outRate, outBits, trackRate, trackBits, isSpatial, p2pCount)
        } catch (_: Throwable) {
            null
        }
    }
}
