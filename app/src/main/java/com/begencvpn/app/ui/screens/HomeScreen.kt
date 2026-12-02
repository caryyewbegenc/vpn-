package com.begencvpn.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.begencvpn.app.R
import com.begencvpn.app.data.model.VpnStatus
import com.begencvpn.app.ui.MainUiState
import com.begencvpn.app.ui.components.AuraGlassCard
import com.begencvpn.app.ui.components.LatencyPill
import com.begencvpn.app.ui.components.ProtocolBadge
import com.begencvpn.app.ui.theme.BegencColors
import com.begencvpn.app.util.Formatters

@Composable
fun HomeScreen(
    uiState: MainUiState,
    onToggleConnection: () -> Unit,
    onOpenServers: () -> Unit,
    onQuickPaste: (String) -> Unit,
    onEmptyClipboard: () -> Unit,
    onToggleLanguage: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    val vpn = uiState.vpn

    val accentColor by animateColorAsState(
        targetValue = when (vpn.status) {
            VpnStatus.CONNECTED -> BegencColors.EmeraldConnected
            VpnStatus.CONNECTING, VpnStatus.DISCONNECTING -> BegencColors.AmberConnecting
            VpnStatus.ERROR -> BegencColors.RedError
            VpnStatus.DISCONNECTED -> BegencColors.CyanAccent
        },
        label = "accentColor"
    )

    val statusText = when (vpn.status) {
        VpnStatus.CONNECTED -> stringResource(R.string.status_connected)
        VpnStatus.CONNECTING -> stringResource(R.string.status_connecting)
        VpnStatus.DISCONNECTING -> stringResource(R.string.status_disconnecting)
        VpnStatus.ERROR -> stringResource(R.string.status_error)
        VpnStatus.DISCONNECTED -> stringResource(R.string.status_disconnected)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(BegencColors.CyanAccent, BegencColors.IndigoAccent)
                            )
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = BegencColors.TextPrimary
                    )
                    Text(
                        text = if (uiState.isGoCoreLoaded) {
                            stringResource(R.string.go_core_active)
                        } else {
                            stringResource(R.string.go_core_standby)
                        },
                        fontSize = 11.sp,
                        color = if (uiState.isGoCoreLoaded) BegencColors.EmeraldConnected else BegencColors.TextSecondary
                    )
                }
            }

            // Quick EN / RU Language Switcher Pill
            Surface(
                onClick = onToggleLanguage,
                shape = RoundedCornerShape(50),
                color = BegencColors.BgCard,
                border = BorderStroke(1.dp, BegencColors.BorderSubtle)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Language,
                        contentDescription = null,
                        tint = BegencColors.CyanAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (uiState.settings.languageCode == "ru") "RU" else "EN",
                        color = BegencColors.TextPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(28.dp))

        // Animated Connection Orb
        ConnectionOrb(
            status = vpn.status,
            accentColor = accentColor,
            onClick = onToggleConnection
        )

        Spacer(modifier = Modifier.height(18.dp))

        Text(
            text = statusText,
            style = MaterialTheme.typography.headlineMedium,
            color = accentColor
        )

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = when {
                vpn.status == VpnStatus.CONNECTED -> Formatters.formatDuration(vpn.uptimeSec)
                vpn.status == VpnStatus.ERROR && !vpn.errorMessage.isNullOrBlank() -> vpn.errorMessage
                vpn.status == VpnStatus.DISCONNECTED -> stringResource(R.string.tap_to_connect)
                else -> stringResource(R.string.tap_to_disconnect)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (vpn.status == VpnStatus.ERROR) BegencColors.RedError else BegencColors.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(26.dp))

        // Active Server Card
        AuraGlassCard(
            modifier = Modifier.fillMaxWidth(),
            onClick = onOpenServers,
            borderColor = if (vpn.status == VpnStatus.CONNECTED) {
                BegencColors.EmeraldConnected.copy(alpha = 0.5f)
            } else {
                BegencColors.BorderSubtle
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(BegencColors.BgCard),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = BegencColors.CyanAccent,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(modifier = Modifier.width(14.dp))

                val node = uiState.selectedNode
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.selected_server),
                        fontSize = 11.sp,
                        color = BegencColors.TextMuted
                    )
                    if (node != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = node.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = BegencColors.TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            ProtocolBadge(protocol = node.protocol)
                        }
                        Text(
                            text = "${node.host}:${node.port}",
                            fontSize = 12.sp,
                            color = BegencColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else {
                        Text(
                            text = stringResource(R.string.no_server_selected),
                            style = MaterialTheme.typography.titleMedium,
                            color = BegencColors.TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.no_server_hint),
                            fontSize = 12.sp,
                            color = BegencColors.TextSecondary
                        )
                    }
                }

                if (node != null && node.latencyMs >= 0L) {
                    LatencyPill(latencyMs = node.latencyMs)
                    Spacer(modifier = Modifier.width(4.dp))
                }
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = BegencColors.TextMuted
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Live Speed & Traffic Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TelemetryCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.download_label),
                speed = Formatters.formatSpeed(vpn.rxSpeed),
                total = "${stringResource(R.string.total_label)}: ${Formatters.formatBytes(vpn.rxBytes)}",
                icon = Icons.Rounded.ArrowDownward,
                accent = BegencColors.EmeraldConnected
            )
            TelemetryCard(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.upload_label),
                speed = Formatters.formatSpeed(vpn.txSpeed),
                total = "${stringResource(R.string.total_label)}: ${Formatters.formatBytes(vpn.txBytes)}",
                icon = Icons.Rounded.ArrowUpward,
                accent = BegencColors.CyanAccent
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Quick Happ / Subscription Clipboard Paste Banner
        AuraGlassCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = BegencColors.BgCard,
            onClick = {
                val clip = clipboardManager.getText()?.text?.trim().orEmpty()
                if (clip.isNotEmpty()) {
                    onQuickPaste(clip)
                } else {
                    onEmptyClipboard()
                }
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.ContentPaste,
                    contentDescription = null,
                    tint = BegencColors.CyanAccent,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.paste_from_clipboard),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = BegencColors.TextPrimary
                )
            }
        }
    }
}

@Composable
private fun ConnectionOrb(
    status: VpnStatus,
    accentColor: Color,
    onClick: () -> Unit
) {
    val isActive = status == VpnStatus.CONNECTED || status == VpnStatus.CONNECTING
    val infiniteTransition = rememberInfiniteTransition(label = "orbPulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = if (isActive) 1.18f else 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (status == VpnStatus.CONNECTING) 900 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulseScale"
    )

    Box(
        modifier = Modifier.size(210.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer diffused glow ring
        Box(
            modifier = Modifier
                .size(196.dp)
                .scale(pulseScale)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isActive) 0.28f else 0.12f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Middle border ring
        Surface(
            modifier = Modifier.size(156.dp),
            shape = CircleShape,
            color = BegencColors.BgElevated,
            border = BorderStroke(2.dp, accentColor.copy(alpha = if (isActive) 0.8f else 0.35f))
        ) {}

        // Inner interactive power button
        Box(
            modifier = Modifier
                .size(128.dp)
                .clip(CircleShape)
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (isActive) 0.32f else 0.16f),
                            BegencColors.BgCard
                        )
                    )
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.PowerSettingsNew,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(54.dp)
            )
        }
    }
}

@Composable
private fun TelemetryCard(
    modifier: Modifier = Modifier,
    title: String,
    speed: String,
    total: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color
) {
    AuraGlassCard(modifier = modifier) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = title,
                    fontSize = 12.sp,
                    color = BegencColors.TextSecondary
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = speed,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = BegencColors.TextPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = total,
                fontSize = 11.sp,
                color = BegencColors.TextMuted
            )
        }
    }
}
