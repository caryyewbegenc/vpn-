package com.begencvpn.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.core.content.ContextCompat
import com.begencvpn.app.data.VpnRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val repo = VpnRepository(context.applicationContext)
                val settings = repo.settingsFlow.first()
                if (!settings.autoConnectOnBoot) return@launch
                if (VpnService.prepare(context) != null) return@launch

                val node = repo.getSelectedNode() ?: return@launch
                val vpnIntent = Intent(context, BegencVpnService::class.java).apply {
                    action = BegencVpnService.ACTION_CONNECT
                    putExtra(BegencVpnService.EXTRA_NODE_JSON, Json.encodeToString(node))
                }
                ContextCompat.startForegroundService(context, vpnIntent)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
