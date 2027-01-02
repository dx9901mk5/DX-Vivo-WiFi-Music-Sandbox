package com.dx.wifimusicsandbox

import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import top.niunaijun.blackbox.BlackBoxCore
import top.niunaijun.blackbox.fake.frameworks.BAccountManager
import top.niunaijun.blackbox.utils.AbiUtils
import top.niunaijun.blackbox.utils.AudioStreamTracker
import java.io.File

class MainActivity : AppCompatActivity() {

    data class SandboxAppItem(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val sandboxVersionName: String,
        val sandboxVersionCode: Long,
        val hostVersionName: String?,
        val hostVersionCode: Long,
        val isSystemOrGmsComponent: Boolean,
        val isExtraCleanableGms: Boolean,
        val hasLaunchIntent: Boolean
    ) {
        val hasHostUpdate: Boolean
            get() = hostVersionName != null && hostVersionCode > sandboxVersionCode
    }

    data class HostAppCandidate(
        val packageName: String,
        val label: String,
        val icon: Drawable?,
        val versionName: String,
        val isSystem: Boolean,
        val isMusicLikely: Boolean,
        val alreadyImported: Boolean
    )

    private lateinit var tvWifiValue: TextView
    private lateinit var tvOriginValue: TextView
    private lateinit var tvSourceValue: TextView
    private lateinit var tvOutputValue: TextView
    private lateinit var tvSrcValue: TextView
    private lateinit var tvShizukuChip: TextView

    // Non-sandbox external playback alert banner
    private lateinit var externalWarnCard: LinearLayout
    private lateinit var tvExternalWarnTitle: TextView
    private lateinit var tvExternalWarnDesc: TextView
    private lateinit var btnExternalAction: TextView

    // Music Apps section
    private lateinit var tvSectionCount: TextView
    private lateinit var tvEmptyHint: TextView
    private lateinit var appsContainer: LinearLayout

    // Dedicated System & Google (GMS) section
    private lateinit var systemSectionWrapper: LinearLayout
    private lateinit var tvSystemHeader: TextView
    private lateinit var tvGoogleAccountStatus: TextView
    private lateinit var btnGoogleSignIn: TextView
    private lateinit var btnCleanExtraGms: TextView
    private lateinit var systemAppsListContainer: LinearLayout
    private var isSystemSectionExpanded = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private var hasCheckedStartupUpdate = false
    private var lastSnapshot: AudioStatusSnapshot? = null

    private val apkFilePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            importLocalApkUri(uri)
        }
    }

    private val shizukuPermListener = Shizuku.OnRequestPermissionResultListener { _, grantResult ->
        if (grantResult == PackageManager.PERMISSION_GRANTED) {
            refreshAudioMonitor()
        }
    }

    private val liveStreamReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshAudioMonitor()
        }
    }

    private val monitorRunnable = object : Runnable {
        override fun run() {
            refreshAudioMonitor()
            uiHandler.postDelayed(this, 1800L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableBorderlessEdgeToEdge()
        try {
            Shizuku.addRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Throwable) {}

        setContentView(buildRootLayout())

        BlackBoxCore.get().addServiceAvailableCallback {
            runOnUiThread { loadSandboxedApps() }
        }

        loadSandboxedApps()

        val showedWhatsNew = WhatsNew.maybeShowOnStartup(this)
        if (!showedWhatsNew && !hasCheckedStartupUpdate && AutoUpdater.isAutoCheckEnabled(this)) {
            hasCheckedStartupUpdate = true
            AutoUpdater.checkForUpdates(this, lifecycleScope, silentIfLatest = true)
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val filter = IntentFilter(AudioStreamTracker.ACTION_AUDIO_STREAM_UPDATE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(liveStreamReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(liveStreamReceiver, filter)
            }
        } catch (_: Throwable) {}
        uiHandler.removeCallbacks(monitorRunnable)
        uiHandler.post(monitorRunnable)
        loadSandboxedApps()
    }

    override fun onPause() {
        uiHandler.removeCallbacks(monitorRunnable)
        try {
            unregisterReceiver(liveStreamReceiver)
        } catch (_: Throwable) {}
        super.onPause()
    }

    override fun onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(shizukuPermListener)
        } catch (_: Throwable) {}
        super.onDestroy()
    }

    private fun enableBorderlessEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
    }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun cardBg(fillHex: String, @Suppress("UNUSED_PARAMETER") strokeHex: String = "", radiusDp: Int = 18): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
        }
    }

    private fun pillBg(fillHex: String, radiusDp: Int = 20): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(Color.parseColor(fillHex))
        }
    }

    private fun buildRootLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B111E"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // Top Bar
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(10))
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = Typeface.DEFAULT_BOLD
        })
        titleCol.addView(TextView(this).apply {
            text = getString(R.string.subtitle_host_pkg)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
        })
        topBar.addView(titleCol)

        val btnGuide = TextView(this).apply {
            text = getString(R.string.btn_guide)
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = cardBg("#162235", "#283A57", 18)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener { showQuickGuideDialog() }
        }
        topBar.addView(btnGuide)

        val btnSettings = TextView(this).apply {
            text = getString(R.string.btn_settings)
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            background = cardBg("#162235", "#283A57", 18)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(8) }
            setOnClickListener { showSettingsAndAboutDialog() }
        }
        topBar.addView(btnSettings)
        root.addView(topBar)

        // Scrollable Body
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            isFillViewport = true
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(6), dp(16), dp(16))
        }

        // 1. Live Wi-Fi Audio / Active Source / Bitrate / SRC Monitor Card
        val monitorCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#121C2E", "#233554", 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        val monHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        monHeader.addView(TextView(this).apply {
            text = getString(R.string.monitor_title)
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })

        tvShizukuChip = TextView(this).apply {
            text = getString(R.string.monitor_shizuku_enable)
            setTextColor(Color.parseColor("#FBBF24"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            background = cardBg("#1E293B", "#475569", 14)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { requestShizukuIfAvailable() }
        }
        monHeader.addView(tvShizukuChip)
        monitorCard.addView(monHeader)

        tvWifiValue = addMetricRow(monitorCard, getString(R.string.label_wifi_status), "...")
        tvOriginValue = addMetricRow(monitorCard, getString(R.string.label_playing_app), "...").apply {
            setOnClickListener {
                val snap = lastSnapshot ?: return@setOnClickListener
                if (snap.playbackOrigin == PlaybackOrigin.EXTERNAL && !snap.canIdentifyExternalName) {
                    requestShizukuIfAvailable()
                }
            }
        }
        tvSourceValue = addMetricRow(monitorCard, getString(R.string.label_source_rate), "...")
        tvOutputValue = addMetricRow(monitorCard, getString(R.string.label_output_rate), "...")
        tvSrcValue = addMetricRow(monitorCard, getString(R.string.label_src_status), "...")

        body.addView(monitorCard)

        // 1b. Non-Sandbox External Playback Alert Banner (Auto-shown only when non-sandbox app is playing)
        externalWarnCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#2A1810", "", 16)
            setPadding(dp(15), dp(12), dp(15), dp(12))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        tvExternalWarnTitle = TextView(this).apply {
            setTextColor(Color.parseColor("#FBBF24"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        externalWarnCard.addView(tvExternalWarnTitle)

        tvExternalWarnDesc = TextView(this).apply {
            text = getString(R.string.external_warn_desc)
            setTextColor(Color.parseColor("#FDE68A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(10))
        }
        externalWarnCard.addView(tvExternalWarnDesc)

        btnExternalAction = TextView(this).apply {
            setTextColor(Color.parseColor("#1C1008"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg("#FBBF24", 14)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.END }
        }
        externalWarnCard.addView(btnExternalAction)
        body.addView(externalWarnCard)

        // 2. Sandboxed Music Apps Section (Pure User Music Apps ONLY)
        tvSectionCount = TextView(this).apply {
            text = getString(R.string.section_sandbox_apps, 0)
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(18), dp(4), dp(8))
        }
        body.addView(tvSectionCount)

        tvEmptyHint = TextView(this).apply {
            text = getString(R.string.empty_sandbox_hint)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.CENTER
            background = cardBg("#111827", "#1E293B", 16)
            setPadding(dp(20), dp(26), dp(20), dp(26))
        }
        body.addView(tvEmptyHint)

        appsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        body.addView(appsContainer)

        // 3. Dedicated System & Google Services (GMS) Zone (Separated from Music Apps!)
        systemSectionWrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg("#101827", "", 16)
            setPadding(dp(15), dp(13), dp(15), dp(13))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }

        tvSystemHeader = TextView(this).apply {
            text = getString(R.string.section_system_gms_collapsed, 0)
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
        }
        systemSectionWrapper.addView(tvSystemHeader)

        systemSectionWrapper.addView(TextView(this).apply {
            text = getString(R.string.system_gms_card_desc)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setPadding(0, dp(4), 0, dp(8))
        })

        tvGoogleAccountStatus = TextView(this).apply {
            text = getString(R.string.google_accounts_none)
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, 0, 0, dp(10))
        }
        systemSectionWrapper.addView(tvGoogleAccountStatus)

        // Prominent Google Account Sign-In Button right on the main screen!
        btnGoogleSignIn = TextView(this).apply {
            text = getString(R.string.btn_google_login)
            setTextColor(Color.parseColor("#08101D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg("#60A5FA", 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnClickListener { handleSandboxGoogleSignIn() }
        }
        systemSectionWrapper.addView(btnGoogleSignIn)

        btnCleanExtraGms = TextView(this).apply {
            setTextColor(Color.parseColor("#FBBF24"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            background = cardBg("#1E293B", "", 12)
            setPadding(dp(12), dp(8), dp(12), dp(8))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        systemSectionWrapper.addView(btnCleanExtraGms)

        systemAppsListContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        systemSectionWrapper.addView(systemAppsListContainer)

        body.addView(systemSectionWrapper)

        scroll.addView(body)
        root.addView(scroll)

        // 4. Bottom Primary Button (+ Import Music App from System)
        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(16))
            setBackgroundColor(Color.parseColor("#0B111E"))
        }
        val btnImport = TextView(this).apply {
            text = getString(R.string.btn_import_app)
            setTextColor(Color.parseColor("#08101D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg("#38BDF8", 16)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showSystemAppPickerDialog() }
        }
        bottomBar.addView(btnImport)
        root.addView(bottomBar)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            topBar.setPadding(dp(18) + bars.left, dp(14) + bars.top, dp(18) + bars.right, dp(10))
            bottomBar.setPadding(dp(16) + bars.left, dp(10), dp(16) + bars.right, dp(16) + bars.bottom)
            insets
        }

        return root
    }

    private fun addMetricRow(parent: LinearLayout, label: String, initialValue: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setPadding(0, dp(9), 0, 0)
        }
        row.addView(TextView(this).apply {
            text = label
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPaddingRelative(0, 0, dp(8), 0)
            layoutParams = LinearLayout.LayoutParams(dp(96), ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val valView = TextView(this).apply {
            text = initialValue
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(valView)
        parent.addView(row)
        return valView
    }

    private fun openNotificationListenerSettings() {
        runCatching {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun requestShizukuIfAvailable() {
        try {
            if (!AudioMonitor.isShizukuAvailable()) {
                val shizukuLaunch = packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")
                Toast.makeText(this, R.string.shizuku_not_running_toast, Toast.LENGTH_LONG).show()
                if (shizukuLaunch != null) {
                    runCatching { startActivity(shizukuLaunch) }
                }
                return
            }
            if (AudioMonitor.isShizukuGranted()) {
                Toast.makeText(this, R.string.shizuku_granted_toast, Toast.LENGTH_SHORT).show()
                refreshAudioMonitor()
            } else {
                Shizuku.requestPermission(1001)
            }
        } catch (_: Throwable) {}
    }

    private fun refreshAudioMonitor() {
        lifecycleScope.launch {
            val snap = withContext(Dispatchers.IO) { AudioMonitor.captureSnapshot(this@MainActivity) }
            lastSnapshot = snap

            tvWifiValue.text = snap.wifiDetail
            tvWifiValue.setTextColor(
                when (snap.wifiStateCode) {
                    3, 2 -> Color.parseColor("#34D399")
                    1 -> Color.parseColor("#FBBF24")
                    else -> Color.parseColor("#F87171")
                }
            )

            tvOriginValue.text = snap.originText
            tvOriginValue.setTextColor(
                when (snap.playbackOrigin) {
                    PlaybackOrigin.SANDBOX -> Color.parseColor("#34D399")
                    PlaybackOrigin.EXTERNAL -> Color.parseColor("#FBBF24")
                    PlaybackOrigin.IDLE -> Color.parseColor("#94A3B8")
                }
            )

            // Non-sandbox external playback banner logic
            if (snap.playbackOrigin == PlaybackOrigin.EXTERNAL) {
                externalWarnCard.visibility = View.VISIBLE
                val dispName = snap.activeAppName.ifBlank { getString(R.string.external_warn_unnamed) }
                tvExternalWarnTitle.text = getString(R.string.external_warn_title, dispName)

                if (snap.activePkg.isNotBlank() && snap.externalInstalledInSandbox) {
                    btnExternalAction.visibility = View.VISIBLE
                    btnExternalAction.text = "▶ ${getString(R.string.external_btn_switch_sandbox)} ($dispName)"
                    btnExternalAction.setOnClickListener {
                        launchPackageByName(snap.activePkg, dispName)
                    }
                } else {
                    btnExternalAction.visibility = View.GONE
                }
            } else {
                externalWarnCard.visibility = View.GONE
            }

            tvSourceValue.text = snap.sourceText
            tvSourceValue.setTextColor(Color.parseColor("#38BDF8"))

            tvOutputValue.text = snap.outputText
            tvOutputValue.setTextColor(Color.parseColor("#C084FC"))

            tvSrcValue.text = snap.srcText
            tvSrcValue.setTextColor(
                when (snap.srcBypassed) {
                    true -> Color.parseColor("#34D399")
                    false -> Color.parseColor("#FBBF24")
                    null -> Color.parseColor("#94A3B8")
                }
            )

            if (snap.shizukuActive) {
                tvShizukuChip.text = getString(R.string.monitor_shizuku_active)
                tvShizukuChip.setTextColor(Color.parseColor("#34D399"))
                tvShizukuChip.visibility = View.VISIBLE
            } else if (AudioMonitor.isShizukuAvailable()) {
                tvShizukuChip.text = getString(R.string.monitor_shizuku_enable)
                tvShizukuChip.setTextColor(Color.parseColor("#FBBF24"))
                tvShizukuChip.visibility = View.VISIBLE
            } else {
                tvShizukuChip.text = getString(R.string.monitor_shizuku_enable)
                tvShizukuChip.setTextColor(Color.parseColor("#94A3B8"))
                tvShizukuChip.visibility = View.VISIBLE
            }
        }
    }

    /**
     * Classifies whether a sandboxed package belongs to the dedicated "System & Google Services"
     * zone instead of the user's "Sandboxed Music Apps" list.
     */
    private fun isSystemOrGmsSupportPackage(pkg: String): Boolean {
        if (pkg == "com.android.vending" ||
            pkg == "com.google.android.gms" ||
            pkg == "com.google.android.gsf" ||
            pkg == "com.google.android.gsf.login" ||
            pkg == "com.google.android.configupdater" ||
            pkg == "com.google.android.ext.services" ||
            pkg == "com.google.android.backuptransport" ||
            pkg == "com.google.android.backup" ||
            pkg == "com.google.android.feedback" ||
            pkg == "com.google.android.onetimeinitializer" ||
            pkg == "com.google.android.partnersetup" ||
            pkg == "com.google.android.setupwizard" ||
            pkg == "com.google.android.play.games" ||
            pkg.startsWith("com.google.android.syncadapters.") ||
            pkg.startsWith("com.google.android.wearable.app") ||
            pkg.contains("microg") ||
            pkg == "app.revanced.android.gms" ||
            pkg == "com.mgoogle.android.gms"
        ) {
            return true
        }
        return false
    }

    /**
     * Legacy non-essential packages that old GmsCore.installGApps() pulled in (Wear OS, Calendar Sync, etc.)
     * which can be safely cleaned up with 1 tap.
     */
    private fun isCleanableExtraGmsPackage(pkg: String): Boolean {
        return pkg.startsWith("com.google.android.wearable.app") ||
            pkg.startsWith("com.google.android.syncadapters.") ||
            pkg == "com.google.android.play.games" ||
            pkg == "com.google.android.backuptransport" ||
            pkg == "com.google.android.backup" ||
            pkg == "com.google.android.feedback" ||
            pkg == "com.google.android.onetimeinitializer" ||
            pkg == "com.google.android.partnersetup" ||
            pkg == "com.google.android.setupwizard"
    }

    private fun loadSandboxedApps() {
        lifecycleScope.launch {
            data class LoadedState(
                val musicItems: List<SandboxAppItem>,
                val systemItems: List<SandboxAppItem>,
                val gmsInstalled: Boolean,
                val googleAccounts: List<String>
            )

            val state = withContext(Dispatchers.IO) {
                val musicList = mutableListOf<SandboxAppItem>()
                val sysList = mutableListOf<SandboxAppItem>()
                val core = BlackBoxCore.get()
                val hostPm = packageManager
                val apps = runCatching { core.getInstalledApplications(0, 0) }.getOrNull() ?: emptyList()

                for (ai in apps) {
                    val pkg = ai?.packageName ?: continue
                    if (pkg == packageName) continue

                    val vPkgInfo = runCatching { BlackBoxCore.getBPackageManager().getPackageInfo(pkg, 0, 0) }.getOrNull()
                    val sVerName = vPkgInfo?.versionName ?: "1.0"
                    val sVerCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        vPkgInfo?.longVersionCode ?: 0L
                    } else {
                        @Suppress("DEPRECATION")
                        (vPkgInfo?.versionCode ?: 0).toLong()
                    }

                    val hostPkgInfo = runCatching { hostPm.getPackageInfo(pkg, 0) }.getOrNull()
                    val hVerName = hostPkgInfo?.versionName
                    val hVerCode = if (hostPkgInfo != null) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) hostPkgInfo.longVersionCode
                        else @Suppress("DEPRECATION") hostPkgInfo.versionCode.toLong()
                    } else 0L

                    val label = runCatching {
                        hostPkgInfo?.applicationInfo?.let { hostPm.getApplicationLabel(it).toString() }
                            ?: hostPm.getApplicationLabel(ai).toString()
                    }.getOrDefault(pkg)

                    val icon = runCatching {
                        hostPkgInfo?.applicationInfo?.let { hostPm.getApplicationIcon(it) }
                            ?: hostPm.getApplicationIcon(ai)
                    }.getOrNull()

                    val hasLauncher = runCatching {
                        BlackBoxCore.getBPackageManager().getLaunchIntentForPackage(pkg, 0) != null
                    }.getOrDefault(false)

                    val isSysGms = isSystemOrGmsSupportPackage(pkg) ||
                        (!hasLauncher && !isMusicAppCandidate(ai, label))

                    val item = SandboxAppItem(
                        packageName = pkg,
                        label = label,
                        icon = icon,
                        sandboxVersionName = sVerName,
                        sandboxVersionCode = sVerCode,
                        hostVersionName = hVerName,
                        hostVersionCode = hVerCode,
                        isSystemOrGmsComponent = isSysGms,
                        isExtraCleanableGms = isCleanableExtraGmsPackage(pkg),
                        hasLaunchIntent = hasLauncher
                    )

                    if (isSysGms) sysList.add(item) else musicList.add(item)
                }

                val gmsOn = MicroGInstaller.isMicroGInstalled(0)
                val accounts = runCatching {
                    BAccountManager.get().getAccountsAsUser("com.google")
                        ?.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() && !n.startsWith("mock") && !n.startsWith("virtual.user") } }
                        ?: emptyList()
                }.getOrDefault(emptyList())

                LoadedState(
                    musicItems = musicList.sortedBy { it.label.lowercase() },
                    systemItems = sysList.sortedBy { it.label.lowercase() },
                    gmsInstalled = gmsOn,
                    googleAccounts = accounts
                )
            }

            renderSandboxedMusicApps(state.musicItems)
            renderSystemAndGmsSection(state.systemItems, state.gmsInstalled, state.googleAccounts)
        }
    }

    private fun renderSandboxedMusicApps(items: List<SandboxAppItem>) {
        tvSectionCount.text = getString(R.string.section_sandbox_apps, items.size)
        tvEmptyHint.visibility = if (items.isEmpty()) View.VISIBLE else View.GONE
        appsContainer.removeAllViews()

        for (item in items) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = cardBg("#141F33", "#243552", 16)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(10) }
            }

            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val iconView = ImageView(this).apply {
                setImageBitmap(IconBadgeUtil.createVBadgedBitmap(item.icon, 144))
                layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            }
            topRow.addView(iconView)

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(12), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            infoCol.addView(TextView(this).apply {
                text = item.label
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            infoCol.addView(TextView(this).apply {
                text = "${item.packageName} · ${getString(R.string.ver_format, item.sandboxVersionName)}"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            if (item.hasHostUpdate) {
                infoCol.addView(TextView(this).apply {
                    text = getString(
                        R.string.badge_update_available,
                        item.sandboxVersionName,
                        item.hostVersionName ?: ""
                    )
                    setTextColor(Color.parseColor("#FBBF24"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    setPadding(0, dp(3), 0, 0)
                    setOnClickListener { importOrUpdatePackage(item.packageName, item.label) }
                })
            }
            topRow.addView(infoCol)
            card.addView(topRow)

            val btnRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(10), 0, 0)
            }

            val btnLaunch = TextView(this).apply {
                text = "▶ ${getString(R.string.btn_play)}"
                setTextColor(Color.parseColor("#08101D"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.DEFAULT_BOLD
                background = pillBg("#34D399", 14)
                setPadding(dp(14), dp(7), dp(14), dp(7))
                setOnClickListener { launchSandboxApp(item) }
            }
            btnRow.addView(btnLaunch)

            val btnShortcut = TextView(this).apply {
                text = "📌 ${getString(R.string.btn_shortcut_v)}"
                setTextColor(Color.parseColor("#FBBF24"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.DEFAULT_BOLD
                background = cardBg("#1E293B", "#FBBF24", 14)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
                setOnClickListener {
                    IconBadgeUtil.showCreateShortcutDialog(
                        this@MainActivity,
                        item.packageName,
                        item.label,
                        item.icon,
                        0
                    )
                }
            }
            btnRow.addView(btnShortcut)

            val btnMore = TextView(this).apply {
                text = "⋮ ${getString(R.string.btn_more)}"
                setTextColor(Color.parseColor("#CBD5E1"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                background = cardBg("#1E293B", "#334155", 14)
                setPadding(dp(12), dp(7), dp(12), dp(7))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = dp(8) }
                setOnClickListener { v -> showAppItemMenu(v, item) }
            }
            btnRow.addView(btnMore)

            card.addView(btnRow)
            appsContainer.addView(card)
        }
    }

    private fun renderSystemAndGmsSection(
        sysItems: List<SandboxAppItem>,
        gmsInstalled: Boolean,
        googleAccounts: List<String>
    ) {
        fun updateHeaderLabel() {
            tvSystemHeader.text = getString(
                if (isSystemSectionExpanded) R.string.section_system_gms_expanded else R.string.section_system_gms_collapsed,
                sysItems.size
            )
            systemAppsListContainer.visibility = if (isSystemSectionExpanded && sysItems.isNotEmpty()) View.VISIBLE else View.GONE
        }

        updateHeaderLabel()
        tvSystemHeader.setOnClickListener {
            isSystemSectionExpanded = !isSystemSectionExpanded
            updateHeaderLabel()
        }

        if (googleAccounts.isNotEmpty()) {
            tvGoogleAccountStatus.text = getString(R.string.google_accounts_logged_in, googleAccounts.joinToString(", "))
            tvGoogleAccountStatus.setTextColor(Color.parseColor("#34D399"))
        } else {
            tvGoogleAccountStatus.text = getString(R.string.google_accounts_none)
            tvGoogleAccountStatus.setTextColor(Color.parseColor("#94A3B8"))
        }

        btnGoogleSignIn.text = if (gmsInstalled) {
            getString(R.string.btn_google_login)
        } else {
            getString(R.string.btn_enable_gms_first)
        }

        val cleanable = sysItems.filter { it.isExtraCleanableGms }
        if (cleanable.isNotEmpty()) {
            btnCleanExtraGms.visibility = View.VISIBLE
            btnCleanExtraGms.text = getString(R.string.btn_clean_extra_gms, cleanable.size)
            btnCleanExtraGms.setOnClickListener {
                lifecycleScope.launch {
                    withContext(Dispatchers.IO) {
                        for (c in cleanable) {
                            runCatching { BlackBoxCore.get().uninstallPackageAsUser(c.packageName, 0) }
                        }
                    }
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.clean_extra_gms_done, cleanable.size),
                        Toast.LENGTH_SHORT
                    ).show()
                    loadSandboxedApps()
                }
            }
        } else {
            btnCleanExtraGms.visibility = View.GONE
        }

        systemAppsListContainer.removeAllViews()
        for (item in sysItems) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = cardBg("#162033", "", 12)
                setPadding(dp(10), dp(8), dp(10), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
            }

            row.addView(ImageView(this).apply {
                setImageDrawable(item.icon)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            })

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(10), 0, dp(8), 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(TextView(this).apply {
                text = item.label
                setTextColor(Color.parseColor("#E2E8F0"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this).apply {
                text = "${item.packageName} · ${getString(R.string.ver_format, item.sandboxVersionName)}"
                setTextColor(Color.parseColor("#64748B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col)

            if (item.hasLaunchIntent) {
                row.addView(TextView(this).apply {
                    text = getString(R.string.btn_open_tool)
                    setTextColor(Color.parseColor("#38BDF8"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    background = cardBg("#1E293B", "", 10)
                    setPadding(dp(10), dp(5), dp(10), dp(5))
                    setOnClickListener { launchSandboxApp(item) }
                })
            }

            row.addView(TextView(this).apply {
                text = "⋮"
                setTextColor(Color.parseColor("#94A3B8"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPaddingRelative(dp(10), dp(4), dp(6), dp(4))
                setOnClickListener { v -> showAppItemMenu(v, item) }
            })

            systemAppsListContainer.addView(row)
        }
    }

    /**
     * Ensures lightweight Sandbox microG Services Core (`com.google.android.gms`) is installed
     * and launches the Google Account OAuth Sign-In flow inside the sandbox.
     */
    private fun handleSandboxGoogleSignIn() {
        val alreadyReady = MicroGInstaller.isMicroGInstalled(0)
        var progressDlg: AlertDialog? = null
        var statusTv: TextView? = null

        if (!alreadyReady) {
            val wrap = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(18))
            }
            val bar = ProgressBar(this)
            val tv = TextView(this).apply {
                text = getString(R.string.microg_status_preparing)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setPaddingRelative(dp(14), 0, 0, 0)
            }
            statusTv = tv
            wrap.addView(bar)
            wrap.addView(tv)
            progressDlg = AlertDialog.Builder(this)
                .setTitle(R.string.microg_dialog_title)
                .setView(wrap)
                .setCancelable(false)
                .create()
            progressDlg.show()
        }

        lifecycleScope.launch {
            val setupResult = withContext(Dispatchers.IO) {
                MicroGInstaller.ensureMicroGInstalled(this@MainActivity, 0) { msg ->
                    runOnUiThread {
                        statusTv?.text = msg
                    }
                }
            }

            if (!isFinishing && progressDlg?.isShowing == true) {
                progressDlg.dismiss()
            }
            loadSandboxedApps()

            setupResult.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.google_login_fail, err.message ?: getString(R.string.error_microg_setup)),
                    Toast.LENGTH_LONG
                ).show()
                return@launch
            }

            val existingAccounts = withContext(Dispatchers.IO) {
                runCatching {
                    BAccountManager.get().getAccountsAsUser("com.google")
                        ?.mapNotNull {
                            it.name?.takeIf { n ->
                                n.isNotBlank() && !n.startsWith("mock") && !n.startsWith("virtual.user")
                            }
                        }
                        ?: emptyList()
                }.getOrDefault(emptyList())
            }

            if (existingAccounts.isEmpty()) {
                Toast.makeText(this@MainActivity, R.string.google_login_launching, Toast.LENGTH_SHORT).show()
                val ok = withContext(Dispatchers.IO) { MicroGInstaller.launchLoginActivity(0) }
                if (!ok) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.google_login_fail, getString(R.string.error_microg_login_ui)),
                        Toast.LENGTH_LONG
                    ).show()
                }
            } else {
                val options = arrayOf(
                    getString(R.string.microg_opt_add_account),
                    getString(R.string.microg_opt_open_settings)
                )
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(R.string.microg_manage_title)
                    .setItems(options) { _, which ->
                        lifecycleScope.launch {
                            Toast.makeText(this@MainActivity, R.string.google_login_launching, Toast.LENGTH_SHORT).show()
                            val ok = withContext(Dispatchers.IO) {
                                if (which == 0) MicroGInstaller.launchLoginActivity(0)
                                else MicroGInstaller.launchMicroGSettings(0)
                            }
                            if (!ok) {
                                Toast.makeText(
                                    this@MainActivity,
                                    getString(R.string.google_login_fail, getString(R.string.error_microg_ui)),
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                    .setNegativeButton(R.string.action_cancel, null)
                    .show()
            }
        }
    }

    private fun launchSandboxApp(item: SandboxAppItem) {
        launchPackageByName(item.packageName, item.label)
    }

    private fun launchPackageByName(pkg: String, label: String) {
        Toast.makeText(this, getString(R.string.launching_app, label), Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                SandboxLaunchHelper.launchWithAutoHeal(this@MainActivity, pkg, 0)
            }
            if (!ok) {
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.launch_failed, label),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showAppItemMenu(anchor: View, item: SandboxAppItem) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, 1, 0, R.string.menu_sync_update)
        popup.menu.add(0, 2, 1, R.string.menu_stop_app)
        popup.menu.add(0, 3, 2, R.string.menu_clear_data)
        popup.menu.add(0, 4, 3, R.string.menu_remove_app)
        popup.setOnMenuItemClickListener { mi ->
            when (mi.itemId) {
                1 -> importOrUpdatePackage(item.packageName, item.label)
                2 -> {
                    lifecycleScope.launch(Dispatchers.IO) {
                        runCatching { BlackBoxCore.get().stopPackage(item.packageName, 0) }
                    }
                }
                3 -> {
                    AlertDialog.Builder(this)
                        .setMessage(getString(R.string.clear_confirm_msg, item.label))
                        .setPositiveButton(R.string.action_confirm) { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { BlackBoxCore.get().clearPackage(item.packageName, 0) }
                                }
                                loadSandboxedApps()
                            }
                        }
                        .setNegativeButton(R.string.action_cancel, null)
                        .show()
                }
                4 -> {
                    AlertDialog.Builder(this)
                        .setMessage(getString(R.string.remove_confirm_msg, item.label))
                        .setPositiveButton(R.string.action_confirm) { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { BlackBoxCore.get().uninstallPackageAsUser(item.packageName, 0) }
                                }
                                loadSandboxedApps()
                            }
                        }
                        .setNegativeButton(R.string.action_cancel, null)
                        .show()
                }
            }
            true
        }
        popup.show()
    }

    private fun importLocalApkUri(uri: Uri) {
        val progressDlg = AlertDialog.Builder(this)
            .setCancelable(false)
            .setMessage(getString(R.string.picker_importing, "APK"))
            .create()
        progressDlg.show()

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { BlackBoxCore.get().installPackageAsUser(uri, 0) }
            }
            if (!isFinishing && progressDlg.isShowing) progressDlg.dismiss()

            res.onSuccess { ir ->
                if (ir.success) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.picker_import_ok, ir.packageName ?: "APK"),
                        Toast.LENGTH_SHORT
                    ).show()
                    loadSandboxedApps()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.picker_import_fail, ir.msg ?: getString(R.string.error_unknown)),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.picker_import_fail, err.message ?: getString(R.string.error_generic)),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun importOrUpdatePackage(packageName: String, label: String) {
        val progressDlg = AlertDialog.Builder(this)
            .setCancelable(false)
            .setMessage(getString(R.string.picker_importing, label))
            .create()
        progressDlg.show()

        lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { BlackBoxCore.get().installPackageAsUser(packageName, 0) }
            }
            if (!isFinishing && progressDlg.isShowing) progressDlg.dismiss()

            res.onSuccess { ir ->
                if (ir.success) {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.picker_import_ok, label),
                        Toast.LENGTH_SHORT
                    ).show()
                    loadSandboxedApps()
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.picker_import_fail, ir.msg ?: getString(R.string.error_unknown)),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }.onFailure { err ->
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.picker_import_fail, err.message ?: getString(R.string.error_generic)),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun isMusicAppCandidate(ai: ApplicationInfo, label: String): Boolean {
        if (isSystemOrGmsSupportPackage(ai.packageName ?: "")) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ai.category == ApplicationInfo.CATEGORY_AUDIO) {
            return true
        }
        val combined = "${ai.packageName} $label".lowercase()
        val keywords = listOf(
            "music", "audio", "spotify", "kkbox", "tidal", "qobuz", "deezer",
            "soundcloud", "poweramp", "foobar", "aimp", "hiby", "fiio",
            "netease", "qqmusic", "kugou", "kuwo", "bodian", "luna", "apple",
            "音樂", "音乐", "聽歌"
        )
        return keywords.any { combined.contains(it) }
    }

    private fun showSystemAppPickerDialog() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(8))
        }

        val btnLocalApk = TextView(this).apply {
            text = getString(R.string.picker_btn_apk_file)
            setTextColor(Color.parseColor("#38BDF8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardBg("#162235", "", 12)
            setPadding(dp(12), dp(9), dp(12), dp(9))
        }
        root.addView(btnLocalApk)

        val searchInput = EditText(this).apply {
            hint = getString(R.string.picker_search_hint)
            setSingleLine(true)
        }
        root.addView(searchInput)

        val cbSystem = CheckBox(this).apply {
            text = getString(R.string.picker_show_system)
            isChecked = false
        }
        root.addView(cbSystem)

        val loadingBar = ProgressBar(this).apply {
            setPadding(0, dp(24), 0, dp(24))
        }
        root.addView(loadingBar)

        val rv = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(390)
            )
            visibility = View.GONE
        }
        root.addView(rv)

        val dlg = AlertDialog.Builder(this)
            .setTitle(R.string.picker_title)
            .setView(root)
            .setNegativeButton(R.string.action_cancel, null)
            .create()
        dlg.show()

        btnLocalApk.setOnClickListener {
            dlg.dismiss()
            runCatching {
                apkFilePicker.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*"))
            }
        }

        var allCandidates: List<HostAppCandidate> = emptyList()
        val adapter = CandidateAdapter { chosen ->
            dlg.dismiss()
            importOrUpdatePackage(chosen.packageName, chosen.label)
        }
        rv.adapter = adapter

        fun applyFilter() {
            val q = searchInput.text?.toString()?.trim()?.lowercase() ?: ""
            val showSys = cbSystem.isChecked
            val filtered = allCandidates.filter { c ->
                (showSys || !c.isSystem) &&
                    (q.isEmpty() || c.label.lowercase().contains(q) || c.packageName.lowercase().contains(q))
            }
            adapter.submit(filtered)
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { applyFilter() }
            override fun afterTextChanged(s: Editable?) {}
        })
        cbSystem.setOnCheckedChangeListener { _, _ -> applyFilter() }

        lifecycleScope.launch {
            allCandidates = withContext(Dispatchers.IO) {
                val pm = packageManager
                val core = BlackBoxCore.get()
                val installed = pm.getInstalledApplications(0)
                val list = mutableListOf<HostAppCandidate>()

                for (ai in installed) {
                    val pkg = ai.packageName ?: continue
                    if (pkg == packageName) continue
                    val srcFile = File(ai.sourceDir ?: continue)
                    if (!srcFile.exists() || !AbiUtils.isSupport(srcFile)) continue

                    val isSysFlag = (ai.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (ai.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    val isSys = isSysFlag || isSystemOrGmsSupportPackage(pkg)
                    val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
                    val icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull()
                    val ver = runCatching { pm.getPackageInfo(pkg, 0).versionName ?: "" }.getOrDefault("")
                    val music = isMusicAppCandidate(ai, label)
                    val imported = runCatching { core.isInstalled(pkg, 0) }.getOrDefault(false)

                    list.add(HostAppCandidate(pkg, label, icon, ver, isSys, music, imported))
                }

                list.sortedWith(
                    compareByDescending<HostAppCandidate> { it.isMusicLikely }
                        .thenByDescending { it.alreadyImported }
                        .thenBy { it.label.lowercase() }
                )
            }
            loadingBar.visibility = View.GONE
            rv.visibility = View.VISIBLE
            applyFilter()
        }
    }

    private inner class CandidateAdapter(
        private val onClick: (HostAppCandidate) -> Unit
    ) : RecyclerView.Adapter<CandidateAdapter.VH>() {

        private var items: List<HostAppCandidate> = emptyList()

        fun submit(newItems: List<HostAppCandidate>) {
            items = newItems
            notifyDataSetChanged()
        }

        inner class VH(
            val root: LinearLayout,
            val icon: ImageView,
            val title: TextView,
            val sub: TextView
        ) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val row = LinearLayout(parent.context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(10), dp(8), dp(10))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            val iv = ImageView(parent.context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            }
            val col = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                setPaddingRelative(dp(12), 0, 0, 0)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val t1 = TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val t2 = TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                setTextColor(Color.GRAY)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(t1)
            col.addView(t2)
            row.addView(iv)
            row.addView(col)
            return VH(row, iv, t1, t2)
        }

        override fun getItemCount(): Int = items.size

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.icon.setImageDrawable(item.icon)
            holder.title.text = if (item.isMusicLikely) "🎵 ${item.label}" else item.label
            val status = if (item.alreadyImported) " · ${getString(R.string.picker_tag_imported)}" else ""
            holder.sub.text = "${item.packageName} (${getString(R.string.ver_format, item.versionName)})$status"
            holder.root.setOnClickListener { onClick(item) }
        }
    }

    private fun showQuickGuideDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.guide_title)
            .setMessage(R.string.guide_body)
            .setPositiveButton(R.string.action_done, null)
            .show()
    }

    private fun showSettingsAndAboutDialog() {
        val scroll = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(16), dp(22), dp(12))
        }
        scroll.addView(container)

        // 1. Language selector (collapsed single row, opens picker on tap)
        val curLang = AppLanguages.getSavedTag(this)
        val langLabel = AppLanguages.getDisplayLabel(this, curLang)
        val btnLang = TextView(this).apply {
            text = "${getString(R.string.pref_language)}: $langLabel  ▾"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(8), 0, dp(14))
        }
        container.addView(btnLang)

        // 2. Sandbox Google Services (microG) Switch + Direct Google Login Button
        val swGms = Switch(this).apply {
            text = getString(R.string.pref_gms_title)
            isChecked = MicroGInstaller.isMicroGInstalled(0)
            setPadding(0, dp(8), 0, dp(4))
        }
        container.addView(swGms)
        container.addView(TextView(this).apply {
            text = getString(R.string.pref_gms_desc)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.GRAY)
            setPadding(0, 0, 0, dp(10))
        })

        val btnDlgGoogleLogin = TextView(this).apply {
            text = getString(R.string.btn_google_login)
            setTextColor(Color.parseColor("#08101D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg("#60A5FA", 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        container.addView(btnDlgGoogleLogin)

        swGms.setOnCheckedChangeListener { buttonView, checked ->
            buttonView.isEnabled = false
            Toast.makeText(this, R.string.gms_installing, Toast.LENGTH_SHORT).show()
            lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    if (checked) {
                        MicroGInstaller.ensureMicroGInstalled(this@MainActivity, 0) {}.isSuccess
                    } else {
                        runCatching {
                            MicroGInstaller.uninstallSandboxGms(0)
                            true
                        }.getOrDefault(false)
                    }
                }
                buttonView.isEnabled = true
                if (checked && !ok) {
                    buttonView.isChecked = false
                }
                loadSandboxedApps()
                val toastMsg = when {
                    checked && ok -> getString(R.string.gms_enabled_toast)
                    !checked -> getString(R.string.gms_disabled_toast)
                    else -> getString(R.string.google_login_fail, "microG")
                }
                Toast.makeText(this@MainActivity, toastMsg, Toast.LENGTH_SHORT).show()
            }
        }

        // 3. Shizuku HAL Permission Button
        val shizukuGranted = AudioMonitor.isShizukuGranted()
        val shizukuAvail = AudioMonitor.isShizukuAvailable()
        val btnShizukuSettings = TextView(this).apply {
            text = when {
                shizukuGranted -> getString(R.string.pref_shizuku_granted)
                shizukuAvail -> getString(R.string.pref_shizuku_request)
                else -> getString(R.string.pref_shizuku_start_app)
            }
            setTextColor(if (shizukuGranted) Color.parseColor("#34D399") else Color.parseColor("#08101D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = if (shizukuGranted) cardBg("#162033", "#34D399", 14) else pillBg("#FBBF24", 14)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        container.addView(btnShizukuSettings)

        // 4. Auto-Update & What's New Switches / Buttons
        val swAutoUpdate = Switch(this).apply {
            text = getString(R.string.pref_auto_update_switch)
            isChecked = AutoUpdater.isAutoCheckEnabled(this@MainActivity)
            setPaddingRelative(0, dp(6), 0, dp(10))
            setOnCheckedChangeListener { _, isChecked ->
                AutoUpdater.setAutoCheckEnabled(this@MainActivity, isChecked)
            }
        }
        container.addView(swAutoUpdate)

        val swWhatsNewAutoShow = Switch(this).apply {
            text = getString(R.string.pref_whats_new_auto_show)
            isChecked = WhatsNew.isAutoShowEnabled(this@MainActivity)
            setPaddingRelative(0, dp(4), 0, dp(12))
            setOnCheckedChangeListener { _, isChecked ->
                WhatsNew.setAutoShowEnabled(this@MainActivity, isChecked)
            }
        }
        container.addView(swWhatsNewAutoShow)

        val btnCheckNow = TextView(this).apply {
            text = "🔄 ${getString(R.string.pref_check_update_now)}"
            setTextColor(Color.parseColor("#08101D"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillBg("#38BDF8", 14)
            setPaddingRelative(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        container.addView(btnCheckNow)

        val btnViewWhatsNew = TextView(this).apply {
            text = getString(R.string.pref_view_whats_new)
            setTextColor(Color.parseColor("#E2E8F0"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = cardBg("#1E293B", "", 14)
            setPaddingRelative(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(btnViewWhatsNew)

        // 5. About Developer (關於我)
        container.addView(TextView(this).apply {
            text = getString(R.string.about_title)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(20), 0, dp(6))
        })
        container.addView(TextView(this).apply {
            text = "${getString(R.string.about_body)}\n\n" +
                "${getString(R.string.about_version_line, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)}\n" +
                getString(R.string.about_cert_sha256_line, BuildConfig.CERT_SHA256.take(23))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setLineSpacing(0f, 1.2f)
        })

        val dlg = AlertDialog.Builder(this)
            .setTitle(R.string.settings_title)
            .setView(scroll)
            .setNeutralButton(R.string.btn_open_github) { _, _ ->
                runCatching {
                    startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://github.com/${BuildConfig.GITHUB_REPO}")
                        )
                    )
                }
            }
            .setPositiveButton(R.string.action_done, null)
            .create()

        btnDlgGoogleLogin.setOnClickListener {
            dlg.dismiss()
            handleSandboxGoogleSignIn()
        }

        btnShizukuSettings.setOnClickListener {
            dlg.dismiss()
            requestShizukuIfAvailable()
        }

        btnCheckNow.setOnClickListener {
            dlg.dismiss()
            AutoUpdater.checkForUpdates(this, lifecycleScope, silentIfLatest = false)
        }

        btnViewWhatsNew.setOnClickListener {
            dlg.dismiss()
            WhatsNew.showManual(this)
        }

        btnLang.setOnClickListener {
            val (options, codes) = AppLanguages.getPickerEntries(this)
            val checkedIndex = codes.indexOf(AppLanguages.getSavedTag(this)).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle(R.string.pref_language)
                .setSingleChoiceItems(options, checkedIndex) { langDlg, which ->
                    val chosen = codes[which]
                    langDlg.dismiss()
                    dlg.dismiss()
                    AppLanguages.saveAndApply(this, chosen)
                }
                .setNegativeButton(R.string.action_cancel, null)
                .show()
        }

        dlg.show()
    }
}
