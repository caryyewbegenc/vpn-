package com.begencvpn.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.begencvpn.app.core.GoCoreBridge
import com.begencvpn.app.data.model.AppSettings
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.SubscriptionItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.vpnDataStore: DataStore<Preferences> by preferencesDataStore(name = "begencvpn_prefs")

class VpnRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val SUBSCRIPTIONS = stringPreferencesKey("subscriptions_json")
        val STANDALONE_NODES = stringPreferencesKey("standalone_nodes_json")
        val SELECTED_NODE_ID = stringPreferencesKey("selected_node_id")
        val SETTINGS = stringPreferencesKey("app_settings_json")
    }

    val subscriptionsFlow: Flow<List<SubscriptionItem>> = context.vpnDataStore.data.map { prefs ->
        val raw = prefs[Keys.SUBSCRIPTIONS] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<SubscriptionItem>>(raw) }.getOrDefault(emptyList())
    }

    val standaloneNodesFlow: Flow<List<ServerNode>> = context.vpnDataStore.data.map { prefs ->
        val raw = prefs[Keys.STANDALONE_NODES] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<ServerNode>>(raw) }.getOrDefault(emptyList())
    }

    val selectedNodeIdFlow: Flow<String?> = context.vpnDataStore.data.map { prefs ->
        prefs[Keys.SELECTED_NODE_ID]
    }

    val settingsFlow: Flow<AppSettings> = context.vpnDataStore.data.map { prefs ->
        val raw = prefs[Keys.SETTINGS] ?: return@map AppSettings()
        runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    suspend fun getSelectedNode(): ServerNode? {
        val selectedId = selectedNodeIdFlow.first()
        val standalone = standaloneNodesFlow.first()
        val subs = subscriptionsFlow.first()
        val allNodes = standalone + subs.flatMap { it.nodes }
        return allNodes.firstOrNull { it.id == selectedId } ?: allNodes.firstOrNull()
    }

    suspend fun selectNode(nodeId: String) {
        context.vpnDataStore.edit { prefs ->
            prefs[Keys.SELECTED_NODE_ID] = nodeId
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.vpnDataStore.edit { prefs ->
            val current = prefs[Keys.SETTINGS]?.let {
                runCatching { json.decodeFromString<AppSettings>(it) }.getOrNull()
            } ?: AppSettings()
            prefs[Keys.SETTINGS] = json.encodeToString(transform(current))
        }
    }

    suspend fun addHappOrShareLinks(rawInput: String): Result<List<ServerNode>> {
        val lines = rawInput.replace("\r\n", "\n")
            .split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) {
            return Result.failure(IllegalArgumentException("Input is empty"))
        }

        val addedNodes = mutableListOf<ServerNode>()
        var lastError: Throwable? = null

        for (line in lines) {
            val parsed = GoCoreBridge.parseShareLink(line)
            if (parsed.isSuccess) {
                addedNodes += parsed.getOrThrow()
            } else {
                lastError = parsed.exceptionOrNull()
            }
        }

        if (addedNodes.isEmpty()) {
            return Result.failure(lastError ?: IllegalArgumentException("Could not parse any valid key"))
        }

        context.vpnDataStore.edit { prefs ->
            val current = prefs[Keys.STANDALONE_NODES]?.let {
                runCatching { json.decodeFromString<List<ServerNode>>(it) }.getOrNull()
            }.orEmpty()

            val merged = (addedNodes + current).distinctBy { it.id }
            prefs[Keys.STANDALONE_NODES] = json.encodeToString(merged)
            if (prefs[Keys.SELECTED_NODE_ID].isNullOrBlank()) {
                prefs[Keys.SELECTED_NODE_ID] = addedNodes.first().id
            }
        }

        return Result.success(addedNodes)
    }

    suspend fun addOrRefreshSubscription(
        url: String,
        customName: String = "",
        existingId: String? = null
    ): Result<SubscriptionItem> {
        val cleanUrl = normalizeSubscriptionUrl(url)
        val fetched = GoCoreBridge.fetchSubscription(cleanUrl, customName)
        if (fetched.isFailure) {
            return Result.failure(fetched.exceptionOrNull() ?: IllegalStateException("Fetch failed"))
        }

        val payload = fetched.getOrThrow()
        val item = SubscriptionItem(
            id = existingId ?: UUID.randomUUID().toString(),
            url = payload.url,
            name = payload.name,
            uploadBytes = payload.uploadBytes,
            downloadBytes = payload.downloadBytes,
            totalBytes = payload.totalBytes,
            expireTimestamp = payload.expireTimestamp,
            updateIntervalHours = payload.updateIntervalHours,
            supportUrl = payload.supportUrl,
            lastUpdatedEpochMs = System.currentTimeMillis(),
            nodes = payload.nodes
        )

        context.vpnDataStore.edit { prefs ->
            val current = prefs[Keys.SUBSCRIPTIONS]?.let {
                runCatching { json.decodeFromString<List<SubscriptionItem>>(it) }.getOrNull()
            }.orEmpty()

            val updated = if (existingId != null) {
                current.map { if (it.id == existingId) item else it }
            } else {
                listOf(item) + current.filterNot { it.url == item.url }
            }
            prefs[Keys.SUBSCRIPTIONS] = json.encodeToString(updated)

            if (prefs[Keys.SELECTED_NODE_ID].isNullOrBlank() && item.nodes.isNotEmpty()) {
                prefs[Keys.SELECTED_NODE_ID] = item.nodes.first().id
            }
        }

        return Result.success(item)
    }

    suspend fun removeStandaloneNode(nodeId: String) {
        context.vpnDataStore.edit { prefs ->
            val current = prefs[Keys.STANDALONE_NODES]?.let {
                runCatching { json.decodeFromString<List<ServerNode>>(it) }.getOrNull()
            }.orEmpty()
            val updated = current.filterNot { it.id == nodeId }
            prefs[Keys.STANDALONE_NODES] = json.encodeToString(updated)
            if (prefs[Keys.SELECTED_NODE_ID] == nodeId) {
                prefs.remove(Keys.SELECTED_NODE_ID)
            }
        }
    }

    suspend fun removeSubscription(subId: String) {
        context.vpnDataStore.edit { prefs ->
            val current = prefs[Keys.SUBSCRIPTIONS]?.let {
                runCatching { json.decodeFromString<List<SubscriptionItem>>(it) }.getOrNull()
            }.orEmpty()
            val removedIds = current.firstOrNull { it.id == subId }?.nodes?.map { it.id }.orEmpty().toSet()
            val updated = current.filterNot { it.id == subId }
            prefs[Keys.SUBSCRIPTIONS] = json.encodeToString(updated)
            if (prefs[Keys.SELECTED_NODE_ID] in removedIds) {
                prefs.remove(Keys.SELECTED_NODE_ID)
            }
        }
    }

    suspend fun updateNodeLatencies(latencies: Map<String, Long>) {
        if (latencies.isEmpty()) return
        context.vpnDataStore.edit { prefs ->
            val currentNodes = prefs[Keys.STANDALONE_NODES]?.let {
                runCatching { json.decodeFromString<List<ServerNode>>(it) }.getOrNull()
            }.orEmpty()
            val updatedNodes = currentNodes.map { node ->
                latencies[node.id]?.let { ms -> node.copy(latencyMs = ms) } ?: node
            }
            prefs[Keys.STANDALONE_NODES] = json.encodeToString(updatedNodes)

            val currentSubs = prefs[Keys.SUBSCRIPTIONS]?.let {
                runCatching { json.decodeFromString<List<SubscriptionItem>>(it) }.getOrNull()
            }.orEmpty()
            val updatedSubs = currentSubs.map { sub ->
                sub.copy(nodes = sub.nodes.map { node ->
                    latencies[node.id]?.let { ms -> node.copy(latencyMs = ms) } ?: node
                })
            }
            prefs[Keys.SUBSCRIPTIONS] = json.encodeToString(updatedSubs)
        }
    }

    private fun normalizeSubscriptionUrl(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("happ://add/", ignoreCase = true) -> trimmed.substring("happ://add/".length)
            trimmed.startsWith("happ://http", ignoreCase = true) -> trimmed.substring("happ://".length)
            else -> trimmed
        }
    }
}
