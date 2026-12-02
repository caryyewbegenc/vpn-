package com.begencvpn.app.service

import com.begencvpn.app.data.model.LogEntry
import com.begencvpn.app.data.model.ServerNode
import com.begencvpn.app.data.model.TrafficSnapshot
import com.begencvpn.app.data.model.VpnRuntimeState
import com.begencvpn.app.data.model.VpnStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object VpnStateHolder {
    private val _state = MutableStateFlow(VpnRuntimeState())
    val state: StateFlow<VpnRuntimeState> = _state.asStateFlow()

    private val _logs = MutableStateFlow<List<LogEntry>>(emptyList())
    val logs: StateFlow<List<LogEntry>> = _logs.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun setStatus(
        status: VpnStatus,
        node: ServerNode? = _state.value.activeNode,
        errorMessage: String? = null,
        isGoCoreActive: Boolean = _state.value.isGoCoreActive
    ) {
        _state.update {
            it.copy(
                status = status,
                activeNode = node,
                errorMessage = errorMessage,
                isGoCoreActive = isGoCoreActive
            )
        }
    }

    fun updateStats(snapshot: TrafficSnapshot) {
        _state.update {
            it.copy(
                txBytes = snapshot.txBytes,
                rxBytes = snapshot.rxBytes,
                txSpeed = snapshot.txSpeed,
                rxSpeed = snapshot.rxSpeed,
                activeConns = snapshot.activeConns,
                uptimeSec = snapshot.uptimeSec
            )
        }
    }

    fun resetDisconnected() {
        _state.update {
            VpnRuntimeState(
                status = VpnStatus.DISCONNECTED,
                activeNode = it.activeNode,
                isGoCoreActive = false
            )
        }
    }

    fun appendLog(level: String, message: String) {
        val entry = LogEntry(
            timestamp = timeFormat.format(Date()),
            level = level,
            message = message
        )
        _logs.update { current -> (current + entry).takeLast(200) }
    }

    fun clearLogs() {
        _logs.value = emptyList()
    }
}
