package com.begencvpn.app.ui

import android.app.Application
import android.content.Intent
import android.net.VpnService
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.begencvpn.app.R
import com.begencvpn.app.core.GoCoreBridge
import com.begencvpn.app.data.VpnRepository
import com.begencvpn.app.data.model.AppSettings
import com.begencvpn.app.data.model.LogEntry
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.SubscriptionItem
import com.begencvpn.app.data.model.VpnRuntimeState
import com.begencvpn.app.data.model.VpnStatus
import com.begencvpn.app.service.BegencVpnService
import com.begencvpn.app.service.VpnStateHolder
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

data class MainUiState(
    val vpn: VpnRuntimeState = VpnRuntimeState(),
    val subscriptions: List<SubscriptionItem> = emptyList(),
    val standaloneNodes: List<ServerNode> = emptyList(),
    val selectedNode: ServerNode? = null,
    val settings: AppSettings = AppSettings(),
    val logs: List<LogEntry> = emptyList(),
    val isBusy: Boolean = false,
    val isPinging: Boolean = false,
    val isGoCoreLoaded: Boolean = GoCoreBridge.isNativeGoCoreLoaded
) {
    val allNodes: List<ServerNode>
        get() = standaloneNodes + subscriptions.flatMap { it.nodes }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = VpnRepository(application)
    private val json = Json { encodeDefaults = true }

    private val isBusyFlow = MutableStateFlow(false)
    private val isPingingFlow = MutableStateFlow(false)

    private val _toastEvents = MutableSharedFlow<String>()
    val toastEvents = _toastEvents.asSharedFlow()

    val uiState: StateFlow<MainUiState> = combine(
        VpnStateHolder.state,
        repo.subscriptionsFlow,
        repo.standaloneNodesFlow,
        repo.selectedNodeIdFlow,
        repo.settingsFlow,
        VpnStateHolder.logs,
        isBusyFlow,
        isPingingFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val vpn = values[0] as VpnRuntimeState
        @Suppress("UNCHECKED_CAST")
        val subs = values[1] as List<SubscriptionItem>
        @Suppress("UNCHECKED_CAST")
        val standalone = values[2] as List<ServerNode>
        val selectedId = values[3] as String?
        val settings = values[4] as AppSettings
        @Suppress("UNCHECKED_CAST")
        val logs = values[5] as List<LogEntry>
        val busy = values[6] as Boolean
        val pinging = values[7] as Boolean

        val allNodes = standalone + subs.flatMap { it.nodes }
        val selected = allNodes.firstOrNull { it.id == selectedId } ?: allNodes.firstOrNull()

        MainUiState(
            vpn = vpn,
            subscriptions = subs,
            standaloneNodes = standalone,
            selectedNode = selected,
            settings = settings,
            logs = logs,
            isBusy = busy,
            isPinging = pinging,
            isGoCoreLoaded = GoCoreBridge.isNativeGoCoreLoaded
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = MainUiState()
    )

    fun toggleConnection(onRequestVpnPermission: (Intent) -> Unit) {
        val currentStatus = uiState.value.vpn.status
        if (currentStatus == VpnStatus.CONNECTED || currentStatus == VpnStatus.CONNECTING) {
            disconnectVpn()
            return
        }

        val node = uiState.value.selectedNode
        if (node == null) {
            emitMessage(getApplication<Application>().getString(R.string.msg_add_server_first))
            return
        }

        val prepareIntent = VpnService.prepare(getApplication())
        if (prepareIntent != null) {
            onRequestVpnPermission(prepareIntent)
        } else {
            connectVpn(node)
        }
    }

    fun onVpnPermissionGranted() {
        val node = uiState.value.selectedNode ?: return
        connectVpn(node)
    }

    private fun connectVpn(node: ServerNode) {
        val intent = Intent(getApplication(), BegencVpnService::class.java).apply {
            action = BegencVpnService.ACTION_CONNECT
            putExtra(BegencVpnService.EXTRA_NODE_JSON, json.encodeToString(node))
        }
        ContextCompat.startForegroundService(getApplication(), intent)
    }

    fun disconnectVpn() {
        val intent = Intent(getApplication(), BegencVpnService::class.java).apply {
            action = BegencVpnService.ACTION_DISCONNECT
        }
        getApplication<Application>().startService(intent)
    }

    fun selectNode(node: ServerNode) {
        viewModelScope.launch {
            repo.selectNode(node.id)
            if (uiState.value.vpn.status == VpnStatus.CONNECTED) {
                connectVpn(node)
            }
        }
    }

    fun importSmartInput(raw: String, customSubName: String = "") {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return

        val lower = trimmed.lowercase()
        val looksLikeSubUrl = lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("happ://add/http") ||
            lower.startsWith("happ://http")

        if (looksLikeSubUrl && !trimmed.contains("\n")) {
            addSubscription(trimmed, customSubName)
        } else {
            importHappOrKeys(trimmed)
        }
    }

    fun importHappOrKeys(raw: String) {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = repo.addHappOrShareLinks(raw)
            isBusyFlow.value = false
            result.onSuccess { nodes ->
                emitMessage(
                    getApplication<Application>().getString(R.string.msg_keys_imported, nodes.size)
                )
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: getApplication<Application>().getString(R.string.msg_import_failed))
            }
        }
    }

    fun addSubscription(url: String, customName: String = "") {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = repo.addOrRefreshSubscription(url = url, customName = customName)
            isBusyFlow.value = false
            result.onSuccess { sub ->
                emitMessage(
                    getApplication<Application>().getString(
                        R.string.msg_sub_added,
                        sub.name,
                        sub.nodes.size
                    )
                )
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: getApplication<Application>().getString(R.string.msg_sub_failed))
            }
        }
    }

    fun refreshSubscription(sub: SubscriptionItem) {
        viewModelScope.launch {
            isBusyFlow.value = true
            val result = repo.addOrRefreshSubscription(
                url = sub.url,
                customName = sub.name,
                existingId = sub.id
            )
            isBusyFlow.value = false
            result.onSuccess { updated ->
                emitMessage(
                    getApplication<Application>().getString(R.string.msg_sub_updated, updated.name)
                )
            }.onFailure { err ->
                emitMessage(err.localizedMessage ?: getApplication<Application>().getString(R.string.msg_sub_failed))
            }
        }
    }

    fun refreshAllSubscriptions() {
        val subs = uiState.value.subscriptions
        if (subs.isEmpty()) return
        viewModelScope.launch {
            isBusyFlow.value = true
            subs.forEach { sub ->
                repo.addOrRefreshSubscription(sub.url, sub.name, existingId = sub.id)
            }
            isBusyFlow.value = false
            emitMessage(getApplication<Application>().getString(R.string.msg_all_subs_updated))
        }
    }

    fun pingAllNodes() {
        val nodes = uiState.value.allNodes
        if (nodes.isEmpty()) return
        viewModelScope.launch {
            isPingingFlow.value = true
            val results = nodes.map { node ->
                async {
                    node.id to GoCoreBridge.measureLatency(node.host, node.port)
                }
            }.awaitAll().toMap()
            repo.updateNodeLatencies(results)
            isPingingFlow.value = false
        }
    }

    fun removeStandaloneNode(nodeId: String) {
        viewModelScope.launch {
            repo.removeStandaloneNode(nodeId)
        }
    }

    fun removeSubscription(subId: String) {
        viewModelScope.launch {
            repo.removeSubscription(subId)
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            repo.updateSettings(transform)
        }
    }

    fun setLanguage(languageCode: String) {
        viewModelScope.launch {
            repo.updateSettings { it.copy(languageCode = languageCode) }
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languageCode))
        }
    }

    fun clearLogs() {
        VpnStateHolder.clearLogs()
    }

    private fun emitMessage(message: String) {
        viewModelScope.launch {
            _toastEvents.emit(message)
        }
    }
}
