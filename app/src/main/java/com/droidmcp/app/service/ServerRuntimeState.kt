package com.droidmcp.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ServerState(
    val running: Boolean = false,
    val host: String = "0.0.0.0",
    val port: Int = 3000,
    val lastError: String? = null,
)

object ServerRuntimeState {
    private val mutable = MutableStateFlow(ServerState())
    val state: StateFlow<ServerState> = mutable.asStateFlow()

    fun markRunning() {
        mutable.value = ServerState(running = true)
    }

    fun markStopped() {
        mutable.value = ServerState(running = false)
    }

    fun markError(message: String) {
        mutable.value = ServerState(running = false, lastError = message)
    }
}
