package com.dx.wifimusicsandbox

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.app.configuration.ClientConfiguration
import top.niunaijun.blackbox.utils.AudioStreamTracker
import java.io.File

class SandboxApp : Application() {

    companion object {
        private const val TAG = "DXMusicSandbox"
        const val PREFS_SETTINGS = "dx_sandbox_settings"
        const val PREFS_AUDIO = "dx_live_audio"

        @Volatile
        private lateinit var instance: Context

        fun appContext(): Context = instance
    }

    private val audioStreamReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioStreamTracker.ACTION_AUDIO_STREAM_UPDATE) return
            val pkg = intent.getStringExtra("app_pkg") ?: ""
            val rate = intent.getIntExtra("sample_rate", 0)
            val bits = intent.getIntExtra("bit_depth", 16)
            val ch = intent.getIntExtra("channels", 2)
            val kbps = intent.getIntExtra("bitrate_kbps", 0)
            val engine = intent.getStringExtra("engine") ?: "AudioTrack"
            val ts = intent.getLongExtra("timestamp", System.currentTimeMillis())

            if (rate > 0) {
                getSharedPreferences(PREFS_AUDIO, Context.MODE_PRIVATE).edit()
                    .putString("app_pkg", pkg)
                    .putInt("sample_rate", rate)
                    .putInt("bit_depth", bits)
                    .putInt("channels", ch)
                    .putInt("bitrate_kbps", kbps)
                    .putString("engine", engine)
                    .putLong("timestamp", ts)
                    .apply()
            }
        }
    }

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)
        if (base == null) return
        instance = base

        try {
            BlackBoxCore.get().closeCodeInit()
        } catch (t: Throwable) {
            Log.w(TAG, "closeCodeInit: ${t.message}")
        }

        try {
            BlackBoxCore.get().onBeforeMainApplicationAttach(this, base)
        } catch (t: Throwable) {
            Log.w(TAG, "onBeforeMainApplicationAttach: ${t.message}")
        }

        try {
            BlackBoxCore.get().doAttachBaseContext(base, object : ClientConfiguration() {
                override fun getHostPackageName(): String = base.packageName
                override fun isHideRoot(): Boolean = false
                override fun isEnableDaemonService(): Boolean = true
                override fun isUseVpnNetwork(): Boolean = false
                override fun isDisableFlagSecure(): Boolean = false
                override fun requestInstallPackage(file: File?, userId: Int): Boolean = false
            })
        } catch (t: Throwable) {
            Log.e(TAG, "doAttachBaseContext error: ${t.message}")
        }

        try {
            BlackBoxCore.get().onAfterMainApplicationAttach(this, base)
        } catch (t: Throwable) {
            Log.w(TAG, "onAfterMainApplicationAttach: ${t.message}")
        }
    }

    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)

        try {
            BlackBoxCore.get().doCreate()
        } catch (t: Throwable) {
            Log.e(TAG, "BlackBoxCore.doCreate error: ${t.message}")
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            (BlackBoxCore.get().isMainProcess() || BlackBoxCore.get().isServerProcess())
        ) {
            try {
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? android.app.NotificationManager
                if (nm != null && nm.getNotificationChannel("dx_wifi_sandbox_media_player") == null) {
                    val ch = android.app.NotificationChannel(
                        "dx_wifi_sandbox_media_player",
                        "Wi-Fi 音樂播放控制列",
                        android.app.NotificationManager.IMPORTANCE_DEFAULT
                    ).apply {
                        setShowBadge(false)
                        setSound(null, null)
                        enableVibration(false)
                        lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
                    }
                    nm.createNotificationChannel(ch)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "create media channel failed: ${t.message}")
            }
        }

        if (BlackBoxCore.get().isMainProcess) {
            applySavedLocale(this)
            registerAudioReceiver()
        }
    }

    private fun registerAudioReceiver() {
        try {
            val filter = IntentFilter(AudioStreamTracker.ACTION_AUDIO_STREAM_UPDATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(audioStreamReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(audioStreamReceiver, filter)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "registerAudioReceiver: ${t.message}")
        }
    }

    private fun applySavedLocale(ctx: Context) {
        try {
            val lang = ctx.getSharedPreferences(PREFS_SETTINGS, Context.MODE_PRIVATE)
                .getString("app_lang", "system") ?: "system"
            val locales = when (lang) {
                "zh-TW" -> LocaleListCompat.forLanguageTags("zh-TW")
                "en" -> LocaleListCompat.forLanguageTags("en")
                else -> LocaleListCompat.getEmptyLocaleList()
            }
            AppCompatDelegate.setApplicationLocales(locales)
        } catch (t: Throwable) {
            Log.w(TAG, "applySavedLocale: ${t.message}")
        }
    }
}
