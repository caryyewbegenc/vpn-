package com.begencvpn.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RssFeed
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.begencvpn.app.R
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.SubscriptionItem
import com.begencvpn.app.ui.MainUiState
import com.begencvpn.app.ui.components.AuraGlassCard
import com.begencvpn.app.ui.components.LatencyPill
import com.begencvpn.app.ui.components.ProtocolBadge
import com.begencvpn.app.ui.theme.BegencColors
import com.begencvpn.app.util.Formatters

@Composable
fun SubscriptionsScreen(
    uiState: MainUiState,
    onAddHappOrKeys: (String) -> Unit,
    onAddSubscription: (url: String, customName: String) -> Unit,
    onRefreshSubscription: (SubscriptionItem) -> Unit,
    onRefreshAll: () -> Unit,
    onPingAll: () -> Unit,
    onSelectNode: (ServerNode) -> Unit,
    onDeleteNode: (String) -> Unit,
    onDeleteSubscription: (String) -> Unit
) {
    var showAddKeyDialog by remember { mutableStateOf(false) }
    var showAddSubDialog by remember { mutableStateOf(false) }
    val expandedSubs = remember { mutableStateMapOf<String, Boolean>() }

    Column(modifier = Modifier.fillMaxSize()) {
        // Top Header + Action Buttons
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.nav_subscriptions),
                    style = MaterialTheme.typography.headlineMedium,
                    color = BegencColors.TextPrimary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = onPingAll, enabled = !uiState.isPinging) {
                        if (uiState.isPinging) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = BegencColors.CyanAccent
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = stringResource(R.string.ping_all),
                                tint = BegencColors.CyanAccent
                            )
                        }
                    }
                    IconButton(onClick = onRefreshAll, enabled = !uiState.isBusy) {
                        if (uiState.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = BegencColors.EmeraldConnected
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = stringResource(R.string.refresh_all),
                                tint = BegencColors.TextPrimary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { showAddKeyDialog = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BegencColors.CyanAccent,
                        contentColor = BegencColors.BgPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.add_happ_key),
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = { showAddSubDialog = true },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BegencColors.IndigoAccent)
                ) {
                    Icon(
                        Icons.Rounded.RssFeed,
                        contentDescription = null,
                        tint = BegencColors.IndigoAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.add_subscription),
                        color = BegencColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (uiState.subscriptions.isEmpty() && uiState.standaloneNodes.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.AddLink,
                        contentDescription = null,
                        tint = BegencColors.TextMuted,
                        modifier = Modifier.size(56.dp)
                    )
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.empty_subs_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = BegencColors.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.empty_subs_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = BegencColors.TextSecondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (uiState.subscriptions.isNotEmpty()) {
                    item {
                        Text(
                            text = stringResource(R.string.subscriptions_section),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = BegencColors.TextMuted,
                            letterSpacing = 0.8.sp
                        )
                    }
                    items(uiState.subscriptions, key = { it.id }) { sub ->
                        val isExpanded = expandedSubs[sub.id] ?: true
                        SubscriptionCard(
                            sub = sub,
                            expanded = isExpanded,
                            selectedNodeId = uiState.selectedNode?.id,
                            onToggleExpand = { expandedSubs[sub.id] = !isExpanded },
                            onRefresh = { onRefreshSubscription(sub) },
                            onDelete = { onDeleteSubscription(sub.id) },
                            onSelectNode = onSelectNode
                        )
                    }
                }

                if (uiState.standaloneNodes.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.happ_keys_section),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = BegencColors.TextMuted,
                            letterSpacing = 0.8.sp
                        )
                    }
                    items(uiState.standaloneNodes, key = { it.id }) { node ->
                        ServerRowCard(
                            node = node,
                            isSelected = node.id == uiState.selectedNode?.id,
                            onSelect = { onSelectNode(node) },
                            onDelete = { onDeleteNode(node.id) }
                        )
                    }
                }

                item { Spacer(modifier = Modifier.height(20.dp)) }
            }
        }
    }

    if (showAddKeyDialog) {
        AddKeyDialog(
            onDismiss = { showAddKeyDialog = false },
            onConfirm = { raw ->
                showAddKeyDialog = false
                onAddHappOrKeys(raw)
            }
        )
    }

    if (showAddSubDialog) {
        AddSubscriptionDialog(
            onDismiss = { showAddSubDialog = false },
            onConfirm = { url, name ->
                showAddSubDialog = false
                onAddSubscription(url, name)
            }
        )
    }
}

@Composable
private fun SubscriptionCard(
    sub: SubscriptionItem,
    expanded: Boolean,
    selectedNodeId: String?,
    onToggleExpand: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
    onSelectNode: (ServerNode) -> Unit
) {
    AuraGlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = sub.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = BegencColors.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${stringResource(R.string.nodes_count, sub.nodes.size)}  •  ${
                            stringResource(R.string.updated_at, Formatters.formatRelativeTime(sub.lastUpdatedEpochMs))
                        }",
                        fontSize = 12.sp,
                        color = BegencColors.TextSecondary
                    )
                }

                IconButton(onClick = onRefresh, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        tint = BegencColors.CyanAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.action_delete),
                        tint = BegencColors.TextMuted,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = BegencColors.TextSecondary
                )
            }

            // Traffic & Expiry Bar (from Subscription-Userinfo header)
            if (sub.totalBytes > 0L || sub.usedBytes > 0L || sub.expireTimestamp > 0L) {
                Spacer(modifier = Modifier.height(10.dp))
                val progress = if (sub.totalBytes > 0L) {
                    (sub.usedBytes.toFloat() / sub.totalBytes.toFloat()).coerceIn(0f, 1f)
                } else 0f

                if (sub.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(50)),
                        color = if (progress > 0.9f) BegencColors.RedError else BegencColors.CyanAccent,
                        trackColor = BegencColors.BgCard
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val trafficText = if (sub.totalBytes > 0L) {
                        stringResource(
                            R.string.traffic_used,
                            Formatters.formatBytes(sub.usedBytes),
                            Formatters.formatBytes(sub.totalBytes)
                        )
                    } else {
                        stringResource(R.string.unlimited_traffic, Formatters.formatBytes(sub.usedBytes))
                    }
                    Text(text = trafficText, fontSize = 11.sp, color = BegencColors.TextSecondary)
                    if (sub.expireTimestamp > 0L) {
                        Text(
                            text = stringResource(R.string.expires_on, Formatters.formatExpiryDate(sub.expireTimestamp)),
                            fontSize = 11.sp,
                            color = BegencColors.TextSecondary
                        )
                    }
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier.padding(top = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    sub.nodes.forEach { node ->
                        ServerRowCompact(
                            node = node,
                            isSelected = node.id == selectedNodeId,
                            onSelect = { onSelectNode(node) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerRowCompact(
    node: ServerNode,
    isSelected: Boolean,
    onSelect: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isSelected) BegencColors.CyanAccent.copy(alpha = 0.12f) else BegencColors.BgCard
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = BegencColors.CyanAccent,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = node.name,
                    color = BegencColors.TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                ProtocolBadge(protocol = node.protocol)
            }
            Text(
                text = "${node.host}:${node.port}",
                color = BegencColors.TextMuted,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LatencyPill(latencyMs = node.latencyMs)
    }
}

@Composable
private fun ServerRowCard(
    node: ServerNode,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit
) {
    AuraGlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onSelect,
        borderColor = if (isSelected) BegencColors.CyanAccent else BegencColors.BorderSubtle
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = BegencColors.CyanAccent,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = node.name,
                        color = BegencColors.TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    ProtocolBadge(protocol = node.protocol)
                }
                Text(
                    text = "${node.host}:${node.port}",
                    color = BegencColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            LatencyPill(latencyMs = node.latencyMs)
            IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = stringResource(R.string.action_delete),
                    tint = BegencColors.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun AddKeyDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BegencColors.BgElevated,
        title = { Text(stringResource(R.string.dialog_add_key_title), color = BegencColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    placeholder = { Text(stringResource(R.string.dialog_add_key_hint), fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        clipboard.getText()?.text?.let { text = it }
                    }
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_paste))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text) },
                enabled = text.isNotBlank()
            ) {
                Text(stringResource(R.string.action_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
private fun AddSubscriptionDialog(
    onDismiss: () -> Unit,
    onConfirm: (url: String, name: String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    var url by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = BegencColors.BgElevated,
        title = { Text(stringResource(R.string.dialog_add_sub_title), color = BegencColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.dialog_sub_name_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringResource(R.string.dialog_sub_url_hint)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        clipboard.getText()?.text?.let { url = it.trim() }
                    }
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_paste))
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(url, name) },
                enabled = url.isNotBlank()
            ) {
                Text(stringResource(R.string.action_import))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
