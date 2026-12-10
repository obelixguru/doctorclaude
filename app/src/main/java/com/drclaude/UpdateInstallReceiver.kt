package com.drclaude

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drclaude.data.AppUpdater

/** Android's answer to an in-app update (PackageInstaller session): ask for the confirmation, or say
 *  why it failed. Only reachable through the PendingIntent [AppUpdater] gives the installer. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == AppUpdater.ACTION_INSTALL_STATUS) AppUpdater.onInstallStatus(context, intent)
    }
}
