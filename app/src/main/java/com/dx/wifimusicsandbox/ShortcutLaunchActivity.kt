package com.dx.wifimusicsandbox

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import top.niunaijun.blackbox.BlackBoxCore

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
                BlackBoxCore.get().launchApk(pkg, userId)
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
