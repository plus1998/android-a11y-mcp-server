package com.droidmcp.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<MainViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsState()
            MainScreen(
                state = state,
                onRefresh = viewModel::refreshStaticData,
                onStart = viewModel::startServer,
                onStop = viewModel::stopServer,
                onOpenBatterySettings = viewModel::openBatterySettings,
                onOpenA11ySettings = viewModel::openAccessibilitySettings,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshStaticData()
    }
}

@Composable
private fun MainScreen(
    state: MainUiState,
    onRefresh: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenA11ySettings: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "Droid MCP Native", style = MaterialTheme.typography.headlineSmall)

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Server: ${if (state.serverState.running) "RUNNING" else "STOPPED"}",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(text = "Endpoint: ${state.endpointUrl}")
                Text(text = "A11y Permission: ${if (state.accessibilityEnabled) "ENABLED" else "DISABLED"}")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onRefresh) { Text("Refresh") }
                    Button(onClick = onStart) { Text("Start") }
                    Button(onClick = onStop) { Text("Stop") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(state.endpointUrl))
                    }) {
                        Text("Copy Endpoint")
                    }
                    TextButton(onClick = onOpenA11ySettings) {
                        Text("Open A11y Settings")
                    }
                }
                Text(if (state.batteryExempt) "电池优化白名单：已加入" else "电池优化白名单：未加入")
                TextButton(onClick = onOpenBatterySettings) {
                    Text("电池设置 · 将 Droid MCP 设为无限制或忽略优化")
                }
                state.serverState.lastError?.let { err ->
                    Text(text = "Error: $err", color = MaterialTheme.colorScheme.error)
                }
            }
        }

        Text(text = "Registered Tools", style = MaterialTheme.typography.titleMedium)

        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.tools) { tool ->
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(tool.name, style = MaterialTheme.typography.titleSmall)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(tool.description, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
