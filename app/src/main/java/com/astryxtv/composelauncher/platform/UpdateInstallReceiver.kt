package com.astryxtv.composelauncher.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File

class UpdateInstallReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_INSTALL_STATUS = "com.astryxtv.composelauncher.action.UPDATE_INSTALL_STATUS"

        @Volatile
        var onInstallOutcome: ((Int, String) -> Unit)? = null
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_INSTALL_STATUS) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(confirmIntent)
                    } catch (_: Throwable) {
                        onInstallOutcome?.invoke(PackageInstaller.STATUS_FAILURE, "Could not open install prompt")
                    }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                runCatching { File(context.cacheDir, "astryx_update.apk").delete() }
                onInstallOutcome?.invoke(status, "Update installed")
            }
            else -> {
                runCatching { File(context.cacheDir, "astryx_update.apk").delete() }
                onInstallOutcome?.invoke(status, message.ifBlank { "Install failed ($status)" })
            }
        }
    }
}
