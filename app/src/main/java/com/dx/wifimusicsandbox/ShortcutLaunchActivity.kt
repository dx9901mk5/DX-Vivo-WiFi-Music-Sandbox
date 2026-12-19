package com.dx.wifimusicsandbox

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.widget.Toast
import top.niunaijun.blackbox.BlackBoxCore
import java.io.File

object SandboxLaunchHelper {
    private val STANDALONE_SANDBOX_PKGS = setOf(
        "com.google.android.gms",
        "com.android.vending",
        "com.google.android.gsf"
    )

    /**
     * Launches a sandboxed app and automatically heals its APK path if Play Store / system
     * updated the outer host app while the sandbox daemon was kept alive in memory.
     */
    fun launchWithAutoHeal(context: Context, pkg: String, userId: Int = 0): Boolean {
        val core = BlackBoxCore.get()
        if (!STANDALONE_SANDBOX_PKGS.contains(pkg)) {
            val needSync = try {
                val hostSource = context.packageManager.getApplicationInfo(pkg, 0).sourceDir
                val sandboxInfo = BlackBoxCore.getBPackageManager().getApplicationInfo(pkg, 0, userId)
                val sandboxSource = sandboxInfo?.sourceDir
                !hostSource.isNullOrBlank() && (
                    sandboxSource.isNullOrBlank() ||
                        !File(sandboxSource).exists() ||
                        (sandboxSource.startsWith("/data/app/") && sandboxSource != hostSource)
                    )
            } catch (_: Throwable) {
                false
            }
            if (needSync) {
                try {
                    core.stopPackage(pkg, userId)
                    core.installPackageAsUser(pkg, userId)
                } catch (_: Throwable) {
                }
            }
        }

        val firstTry = runCatching { core.launchApk(pkg, userId) }.getOrDefault(false)
        if (firstTry) return true

        // Fallback: force re-sync once from host if launchApk returned false
        if (!STANDALONE_SANDBOX_PKGS.contains(pkg)) {
            val hostExists = runCatching {
                context.packageManager.getApplicationInfo(pkg, 0) != null
            }.getOrDefault(false)
            if (hostExists) {
                runCatching {
                    core.stopPackage(pkg, userId)
                    core.installPackageAsUser(pkg, userId)
                }
                return runCatching { core.launchApk(pkg, userId) }.getOrDefault(false)
            }
        }
        return false
    }
}

class ShortcutLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent?.getStringExtra("pkg")
        val userId = intent?.getIntExtra("userId", 0) ?: 0

        if (pkg.isNullOrBlank()) {
            finish()
            return
        }

        Thread {
            val ok = try {
                SandboxLaunchHelper.launchWithAutoHeal(this, pkg, userId)
            } catch (t: Throwable) {
                false
            }
            runOnUiThread {
                if (!ok) {
                    Toast.makeText(
                        this,
                        getString(R.string.launch_failed, pkg),
                        Toast.LENGTH_SHORT
                    ).show()
                }
                finish()
            }
        }.start()
    }
}
