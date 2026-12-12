package com.dx.wifimusicsandbox

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.Settings
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat

object IconBadgeUtil {

    fun defaultShortcutName(originalName: String): String {
        val trimmed = originalName.trim()
        return if (trimmed.endsWith("(V)", ignoreCase = true)) trimmed else "$trimmed(V)"
    }

    /**
     * Renders the original app icon with a crisp bottom-right "V" badge.
     */
    fun createVBadgedBitmap(icon: Drawable?, sizePx: Int = 256): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        if (icon != null) {
            val pad = (sizePx * 0.04f).toInt()
            icon.setBounds(pad, pad, sizePx - pad, sizePx - pad)
            icon.draw(canvas)
        } else {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1E293B") }
            canvas.drawCircle(sizePx / 2f, sizePx / 2f, sizePx * 0.45f, bgPaint)
        }

        // Bottom-right circular badge with bold "V"
        val radius = sizePx * 0.21f
        val cx = sizePx - radius - sizePx * 0.04f
        val cy = sizePx - radius - sizePx * 0.04f

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#88000000")
        }
        canvas.drawCircle(cx, cy + sizePx * 0.015f, radius * 1.06f, shadowPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FBBF24") // Warm Gold rim
        }
        canvas.drawCircle(cx, cy, radius, borderPaint)

        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A") // Deep Navy fill
        }
        canvas.drawCircle(cx, cy, radius * 0.84f, fillPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8") // Bright Sky/Cyan-Gold "V"
            textSize = radius * 1.25f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val fm = textPaint.fontMetrics
        val textBaseline = cy - (fm.ascent + fm.descent) / 2f
        canvas.drawText("V", cx, textBaseline, textPaint)

        return bmp
    }

    fun showCreateShortcutDialog(
        context: Context,
        packageName: String,
        originalName: String,
        originalIcon: Drawable?,
        userId: Int = 0
    ) {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(context)) {
            Toast.makeText(context, R.string.shortcut_not_supported, Toast.LENGTH_SHORT).show()
            return
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 32, 56, 16)
        }

        val edit = EditText(context).apply {
            hint = context.getString(R.string.shortcut_dialog_hint)
            setText(defaultShortcutName(originalName))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setSingleLine(true)
            setSelection(text.length)
        }
        container.addView(edit)

        val desc = TextView(context).apply {
            text = context.getString(R.string.shortcut_dialog_desc)
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 12.5f
            setPadding(0, 24, 0, 0)
        }
        container.addView(desc)

        AlertDialog.Builder(context)
            .setTitle(R.string.shortcut_dialog_title)
            .setView(container)
            .setPositiveButton(R.string.action_confirm) { _, _ ->
                val finalLabel = edit.text?.toString()?.trim().takeUnless { it.isNullOrEmpty() }
                    ?: defaultShortcutName(originalName)
                pinShortcut(context, packageName, finalLabel, originalIcon, userId)
            }
            .setNeutralButton(R.string.action_open_settings) { _, _ ->
                openAppPermissionSettings(context)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun pinShortcut(
        context: Context,
        packageName: String,
        shortcutLabel: String,
        originalIcon: Drawable?,
        userId: Int
    ) {
        val badgedBitmap = createVBadgedBitmap(originalIcon, 256)
        val launchIntent = Intent(context, ShortcutLaunchActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            putExtra("pkg", packageName)
            putExtra("userId", userId)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        val shortcutId = "dx_v_${packageName}_$userId"
        val info = ShortcutInfoCompat.Builder(context, shortcutId)
            .setIntent(launchIntent)
            .setShortLabel(shortcutLabel)
            .setLongLabel(shortcutLabel)
            .setIcon(IconCompat.createWithBitmap(badgedBitmap))
            .build()

        ShortcutManagerCompat.requestPinShortcut(context, info, null)
        Toast.makeText(
            context,
            context.getString(R.string.shortcut_created_toast, shortcutLabel),
            Toast.LENGTH_LONG
        ).show()
    }

    fun openAppPermissionSettings(context: Context) {
        try {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Throwable) {}
    }
}
