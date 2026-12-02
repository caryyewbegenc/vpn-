package com.begencvpn.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.IpPrefix
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.begencvpn.app.MainActivity
import com.begencvpn.app.R
import com.begencvpn.app.core.GoCoreBridge
import com.begencvpn.app.data.VpnRepository
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.TrafficSnapshot
import com.begencvpn.app.data.model.TunnelConfig
import com.begencvpn.app.data.model.VpnStatus
import com.begencvpn.app.util.Formatters
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.net.InetAddress

class BegencVpnService : VpnService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    private var tunInterface: ParcelFileDescriptor? = null
    private var statsJob: Job? = null
    private var activeNode: ServerNode? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_DISCONNECT -> {
                stopVpnTunnel()
                return START_NOT_STICKY
            }

            ACTION_CONNECT -> {
                val nodeJson = intent.getStringExtra(EXTRA_NODE_JSON)
                val node = nodeJson?.let {
                    runCatching { json.decodeFromString<ServerNode>(it) }.getOrNull()
                }
                if (node == null) {
                    VpnStateHolder.setStatus(VpnStatus.ERROR, errorMessage = getString(R.string.error_no_server))
                    stopSelf()
                    return START_NOT_STICKY
                }
                startVpnTunnel(node)
                return START_REDELIVER_INTENT
            }

            else -> return START_NOT_STICKY
        }
    }

    private fun startVpnTunnel(node: ServerNode) {
        if (tunInterface != null) {
            tearDownTunOnly()
        }

        activeNode = node
        VpnStateHolder.setStatus(
            status = VpnStatus.CONNECTING,
            node = node,
            errorMessage = null,
            isGoCoreActive = GoCoreBridge.isNativeGoCoreLoaded
        )
        VpnStateHolder.appendLog("INFO", "Preparing TUN interface for ${node.name} (${node.protocol})")

        promoteToForeground(
            title = getString(R.string.notification_connecting_title, node.name),
            body = getString(R.string.notification_connecting_body)
        )

        serviceScope.launch {
            val settings = VpnRepository(applicationContext).settingsFlow.first()

            val builder = Builder()
                .setSession("Begenc VPN - ${node.name}")
                .setMtu(settings.mtu.coerceIn(1280, 1500))
                .addAddress("10.0.0.2", 30)
                .addDnsServer(settings.dnsServer)
                .addDnsServer(settings.fallbackDns)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                builder.setMetered(false)
            }

            // Exclude our own package so Go outbound sockets cannot loop back into the TUN.
            runCatching { builder.addDisallowedApplication(packageName) }

            builder.addRoute("0.0.0.0", 0)
            if (settings.bypassLan && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val privateCidrs = listOf(
                    "10.0.0.0" to 8,
                    "172.16.0.0" to 12,
                    "192.168.0.0" to 16,
                    "127.0.0.0" to 8
                )
                privateCidrs.forEach { (addr, prefix) ->
                    runCatching {
                        builder.excludeRoute(IpPrefix(InetAddress.getByName(addr), prefix))
                    }
                }
            }

            if (settings.enableIpv6) {
                builder.addAddress("fd00::2", 126)
                builder.addRoute("::", 0)
            }

            val pfd = runCatching { builder.establish() }.getOrNull()
            if (pfd == null) {
                VpnStateHolder.appendLog("ERROR", "Failed to establish VpnService TUN interface")
                VpnStateHolder.setStatus(
                    status = VpnStatus.ERROR,
                    node = node,
                    errorMessage = getString(R.string.error_tun_failed)
                )
                stopSelf()
                return@launch
            }

            tunInterface = pfd
            val configJson = json.encodeToString(
                TunnelConfig(
                    node = node,
                    dns = settings.dnsServer,
                    fallbackDns = settings.fallbackDns,
                    mtu = settings.mtu,
                    bypassLan = settings.bypassLan,
                    enableIpv6 = settings.enableIpv6,
                    allowInsecure = settings.allowInsecure
                )
            )

            val startResult = GoCoreBridge.startTunnel(
                tunFd = pfd.fd,
                configJson = configJson,
                protector = { fd -> protect(fd) },
                logger = { level, msg -> VpnStateHolder.appendLog(level, msg) }
            )

            if (startResult.isFailure) {
                val err = startResult.exceptionOrNull()?.localizedMessage ?: "Go core start failed"
                VpnStateHolder.appendLog("ERROR", err)
                tearDownTunOnly()
                VpnStateHolder.setStatus(VpnStatus.ERROR, node = node, errorMessage = err)
                stopSelf()
                return@launch
            }

            VpnStateHolder.setStatus(
                status = VpnStatus.CONNECTED,
                node = node,
                errorMessage = null,
                isGoCoreActive = GoCoreBridge.isNativeGoCoreLoaded
            )
            startStatsLoop(node)
        }
    }

    private fun startStatsLoop(node: ServerNode) {
        statsJob?.cancel()
        val connectedAt = System.currentTimeMillis()
        statsJob = serviceScope.launch {
            while (isActive) {
                val snapshot = GoCoreBridge.getTrafficStats() ?: TrafficSnapshot(
                    uptimeSec = (System.currentTimeMillis() - connectedAt) / 1000L
                )
                VpnStateHolder.updateStats(snapshot)

                val notificationManager = getSystemService(NotificationManager::class.java)
                val title = getString(R.string.notification_connected_title, node.name)
                val body = "↓ ${Formatters.formatSpeed(snapshot.rxSpeed)}  •  ↑ ${Formatters.formatSpeed(snapshot.txSpeed)}  •  ${Formatters.formatDuration(snapshot.uptimeSec)}"
                notificationManager.notify(NOTIFICATION_ID, buildNotification(title, body))

                delay(1000L)
            }
        }
    }

    private fun stopVpnTunnel() {
        VpnStateHolder.setStatus(VpnStatus.DISCONNECTING, activeNode)
        tearDownTunOnly()
        VpnStateHolder.resetDisconnected()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun tearDownTunOnly() {
        statsJob?.cancel()
        statsJob = null
        GoCoreBridge.stopTunnel()
        runCatching { tunInterface?.close() }
        tunInterface = null
    }

    override fun onRevoke() {
        VpnStateHolder.appendLog("WARN", "VPN permission revoked by system")
        stopVpnTunnel()
        super.onRevoke()
    }

    override fun onDestroy() {
        tearDownTunOnly()
        if (VpnStateHolder.state.value.status != VpnStatus.ERROR) {
            VpnStateHolder.resetDisconnected()
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun promoteToForeground(title: String, body: String) {
        val notification = buildNotification(title, body)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(title: String, body: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val disconnectIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, BegencVpnService::class.java).apply { action = ACTION_DISCONNECT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_vpn_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, getString(R.string.action_disconnect), disconnectIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_CONNECT = "com.begencvpn.app.action.CONNECT"
        const val ACTION_DISCONNECT = "com.begencvpn.app.action.DISCONNECT"
        const val EXTRA_NODE_JSON = "extra_node_json"
        private const val CHANNEL_ID = "begencvpn_tunnel_channel"
        private const val NOTIFICATION_ID = 4201
    }
}
