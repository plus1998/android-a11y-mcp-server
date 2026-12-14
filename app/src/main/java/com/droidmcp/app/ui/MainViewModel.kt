package com.droidmcp.app.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.droidmcp.app.a11y.DroidAccessibilityService
import com.droidmcp.app.mcp.McpToolRegistry
import com.droidmcp.app.service.McpForegroundService
import com.droidmcp.app.service.ServerRuntimeState
import com.droidmcp.app.service.ServerState
import com.droidmcp.app.util.NetworkUtils
import com.droidmcp.app.util.PermissionUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = getApplication<Application>()

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        refreshStaticData()
        viewModelScope.launch {
            ServerRuntimeState.state.collect { state ->
                _uiState.update { current ->
                    current.copy(serverState = state)
                }
            }
        }
    }

    fun refreshStaticData() {
        val accessibilityEnabled = PermissionUtils.isAccessibilityEnabled(
            context = app,
            serviceClassName = DroidAccessibilityService::class.java.name,
        )

        _uiState.update {
            it.copy(
                accessibilityEnabled = accessibilityEnabled,
                batteryExempt = app.getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(app.packageName),
                ipAddress = NetworkUtils.localIpv4Address(),
                tools = McpToolRegistry.listTools().map { tool ->
                    ToolUi(name = tool.name, description = tool.description)
                },
            )
        }
    }

    fun startServer() {
        McpForegroundService.start(app)
    }

    fun stopServer() {
        McpForegroundService.stop(app)
    }

    fun openBatterySettings() {
        try {
            app.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            app.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        app.startActivity(intent)
    }
}

data class ToolUi(
    val name: String,
    val description: String,
)

data class MainUiState(
    val serverState: ServerState = ServerState(),
    val ipAddress: String = "127.0.0.1",
    val batteryExempt: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val tools: List<ToolUi> = emptyList(),
) {
    val endpointUrl: String
        get() = "http://$ipAddress:${serverState.port}/mcp"
}
