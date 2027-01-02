package com.dx.wifimusicsandbox

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.StringRes

data class WhatsNewDecision(
    val shouldShow: Boolean,
    val shouldRecordCurrentVersionNow: Boolean
)

data class ReleaseNoteEntry(
    val versionName: String,
    val versionCode: Int,
    @StringRes val itemsRes: List<Int>
)

/**
 * Pure decision function for whether the What's New dialog should appear on startup.
 *
 * - Fresh install ([lastSeenVersionCode] < 0 && ![isUpgradeFromOlderApp]): never show, record now.
 * - Upgrade from older version without record ([lastSeenVersionCode] < 0 && [isUpgradeFromOlderApp]):
 *   show if [autoShowEnabled], otherwise record now without showing.
 * - Existing record ([lastSeenVersionCode] >= 0):
 *   show only when [currentVersionCode] > [lastSeenVersionCode] && [autoShowEnabled].
 *   When [autoShowEnabled] is false and a newer version is installed, record [currentVersionCode]
 *   immediately so re-enabling the toggle later only triggers on the next update.
 */
fun evaluateWhatsNew(
    currentVersionCode: Int,
    lastSeenVersionCode: Int,
    autoShowEnabled: Boolean,
    isUpgradeFromOlderApp: Boolean
): WhatsNewDecision {
    if (lastSeenVersionCode < 0) {
        if (!isUpgradeFromOlderApp) {
            return WhatsNewDecision(
                shouldShow = false,
                shouldRecordCurrentVersionNow = true
            )
        }
        return if (autoShowEnabled) {
            WhatsNewDecision(
                shouldShow = true,
                shouldRecordCurrentVersionNow = false
            )
        } else {
            WhatsNewDecision(
                shouldShow = false,
                shouldRecordCurrentVersionNow = true
            )
        }
    }

    if (currentVersionCode <= lastSeenVersionCode) {
        return WhatsNewDecision(
            shouldShow = false,
            shouldRecordCurrentVersionNow = false
        )
    }

    return if (autoShowEnabled) {
        WhatsNewDecision(
            shouldShow = true,
            shouldRecordCurrentVersionNow = false
        )
    } else {
        WhatsNewDecision(
            shouldShow = false,
            shouldRecordCurrentVersionNow = true
        )
    }
}

object WhatsNew {

    const val KEY_LAST_SEEN_CODE = "whats_new_last_seen_code"
    const val KEY_AUTO_SHOW = "whats_new_auto_show"

    val releases: List<ReleaseNoteEntry> = listOf(
        ReleaseNoteEntry(
            versionName = "1.1.15",
            versionCode = 130,
            itemsRes = listOf(
                R.string.whats_new_1_1_15_item_1,
                R.string.whats_new_1_1_15_item_2,
                R.string.whats_new_1_1_15_item_3
            )
        ),
        ReleaseNoteEntry(
            versionName = "1.1.14",
            versionCode = 129,
            itemsRes = listOf(
                R.string.whats_new_1_1_14_item_1,
                R.string.whats_new_1_1_14_item_2,
                R.string.whats_new_1_1_14_item_3,
                R.string.whats_new_1_1_14_item_4
            )
        )
    )

    fun isAutoShowEnabled(context: Context): Boolean {
        return context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getBoolean(KEY_AUTO_SHOW, true)
    }

    /**
     * Updates the auto-show toggle without clearing [KEY_LAST_SEEN_CODE], so turning it
     * back on only displays the dialog starting from the next version update.
     */
    fun setAutoShowEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTO_SHOW, enabled)
            .apply()
    }

    fun getLastSeenVersionCode(context: Context): Int {
        return context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .getInt(KEY_LAST_SEEN_CODE, -1)
    }

    fun recordVersionSeen(context: Context, versionCode: Int = BuildConfig.VERSION_CODE) {
        context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LAST_SEEN_CODE, versionCode)
            .apply()
    }

    /**
     * Evaluates on main screen startup and shows the What's New dialog if warranted.
     * Returns true when the dialog is shown in this launch.
     */
    fun maybeShowOnStartup(activity: Activity): Boolean {
        if (activity.isFinishing || activity.isDestroyed) return false

        val lastSeen = getLastSeenVersionCode(activity)
        val autoShow = isAutoShowEnabled(activity)
        val isUpgrade = if (lastSeen < 0) detectUpgradeFromOlderApp(activity) else false

        val decision = evaluateWhatsNew(
            currentVersionCode = BuildConfig.VERSION_CODE,
            lastSeenVersionCode = lastSeen,
            autoShowEnabled = autoShow,
            isUpgradeFromOlderApp = isUpgrade
        )

        if (decision.shouldRecordCurrentVersionNow) {
            recordVersionSeen(activity, BuildConfig.VERSION_CODE)
        }

        if (decision.shouldShow) {
            showDialog(activity, isManual = false, lastSeenVersionCode = lastSeen)
            return true
        }
        return false
    }

    fun showManual(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        showDialog(activity, isManual = true, lastSeenVersionCode = getLastSeenVersionCode(activity))
    }

    private fun detectUpgradeFromOlderApp(context: Context): Boolean {
        val pkgInfo = getOwnPackageInfo(context)
        if (pkgInfo != null && pkgInfo.lastUpdateTime > pkgInfo.firstInstallTime) {
            return true
        }
        val settingsPrefs = context.getSharedPreferences(SandboxApp.PREFS_SETTINGS, Context.MODE_PRIVATE)
        if (settingsPrefs.contains(AppLanguages.PREF_KEY) || settingsPrefs.contains("auto_check_update")) {
            return true
        }
        val audioPrefs = context.getSharedPreferences(SandboxApp.PREFS_AUDIO, Context.MODE_PRIVATE)
        return audioPrefs.getLong("timestamp", 0L) > 0L
    }

    @Suppress("DEPRECATION")
    private fun getOwnPackageInfo(context: Context): PackageInfo? {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
        }.getOrNull()
    }

    private fun showDialog(activity: Activity, isManual: Boolean, lastSeenVersionCode: Int) {
        if (activity.isFinishing || activity.isDestroyed) return

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            activity.resources.displayMetrics
        ).toInt()

        val scroll = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(22), dp(14), dp(22), dp(10))
        }
        scroll.addView(container)

        releases.forEachIndexed { index, entry ->
            if (index == 0) {
                // Current release: always expanded
                container.addView(TextView(activity).apply {
                    text = activity.getString(R.string.whats_new_version_header, entry.versionName)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    setPaddingRelative(0, dp(2), 0, dp(8))
                })
                container.addView(buildBulletList(activity, entry.itemsRes, ::dp, isSecondary = false))
            } else {
                // Previous release history: expandable secondary section
                val expandByDefault = !isManual && lastSeenVersionCode >= 0 && entry.versionCode > lastSeenVersionCode
                var expanded = expandByDefault

                val divider = View(activity).apply {
                    setBackgroundColor(Color.parseColor("#33FFFFFF"))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        dp(1)
                    ).apply {
                        topMargin = dp(12)
                        bottomMargin = dp(8)
                    }
                }
                container.addView(divider)

                val historyToggle = TextView(activity).apply {
                    text = activity.getString(
                        if (expanded) R.string.whats_new_history_expanded else R.string.whats_new_history_collapsed,
                        entry.versionName
                    )
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.DEFAULT_BOLD
                    alpha = 0.85f
                    textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                    setPaddingRelative(0, dp(4), 0, dp(6))
                }
                val historyList = buildBulletList(activity, entry.itemsRes, ::dp, isSecondary = true).apply {
                    visibility = if (expanded) View.VISIBLE else View.GONE
                }
                historyToggle.setOnClickListener {
                    expanded = !expanded
                    historyList.visibility = if (expanded) View.VISIBLE else View.GONE
                    historyToggle.text = activity.getString(
                        if (expanded) R.string.whats_new_history_expanded else R.string.whats_new_history_collapsed,
                        entry.versionName
                    )
                }
                container.addView(historyToggle)
                container.addView(historyList)
            }
        }

        var cbDontShowAgain: CheckBox? = null
        if (!isManual) {
            val cb = CheckBox(activity).apply {
                text = activity.getString(R.string.whats_new_dont_show_again)
                isChecked = false
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                setPaddingRelative(dp(6), dp(6), dp(4), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(14)
                    marginStart = 0
                    marginEnd = 0
                }
            }
            cbDontShowAgain = cb
            container.addView(cb)
        }

        val dlg = AlertDialog.Builder(activity)
            .setTitle(R.string.whats_new_title)
            .setView(scroll)
            .setCancelable(true)
            .setPositiveButton(R.string.whats_new_btn_close, null)
            .create()

        dlg.setOnDismissListener {
            if (!isManual) {
                recordVersionSeen(activity, BuildConfig.VERSION_CODE)
                if (cbDontShowAgain?.isChecked == true) {
                    setAutoShowEnabled(activity, false)
                }
            }
        }

        dlg.show()
    }

    private fun buildBulletList(
        activity: Activity,
        itemsRes: List<Int>,
        dp: (Int) -> Int,
        isSecondary: Boolean
    ): LinearLayout {
        val listLayout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            if (isSecondary) {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(10).toFloat()
                    setColor(Color.parseColor("#18FFFFFF"))
                }
                setPaddingRelative(dp(10), dp(8), dp(10), dp(6))
            }
        }

        itemsRes.forEachIndexed { idx, resId ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    if (idx > 0) topMargin = dp(6)
                }
            }
            val bullet = TextView(activity).apply {
                text = "•"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSecondary) 12.5f else 13.5f)
                if (isSecondary) alpha = 0.85f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8)
                }
            }
            val body = TextView(activity).apply {
                text = activity.getString(resId)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isSecondary) 12.5f else 13.5f)
                if (isSecondary) alpha = 0.85f
                setLineSpacing(0f, 1.2f)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    1f
                )
            }
            row.addView(bullet)
            row.addView(body)
            listLayout.addView(row)
        }
        return listLayout
    }
}
