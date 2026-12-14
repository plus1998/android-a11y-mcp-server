package com.droidmcp.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.droidmcp.app.R
import kotlinx.coroutines.launch

private val Ink = Color(0xFF202120)
private val Lime = Color(0xFFBEF737)
private val PanelShape = RoundedCornerShape(22.dp)

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<MainViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by viewModel.uiState.collectAsState()
            val colors = if (isSystemInDarkTheme()) {
                darkColorScheme(primary = Lime, background = Color(0xFF101110), surface = Ink)
            } else {
                lightColorScheme(primary = Color(0xFF416300), background = Color(0xFFF3F5F0))
            }
            MaterialTheme(colorScheme = colors) {
                MainScreen(
                    state = state,
                    onRefresh = viewModel::refreshStaticData,
                    onStart = viewModel::startServer,
                    onStop = viewModel::stopServer,
                    onOpenA11ySettings = viewModel::openAccessibilitySettings,
                    onOpenBatterySettings = viewModel::openBatterySettings,
                )
            }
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
    onOpenA11ySettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(messages) },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.padding(insets).consumeWindowInsets(insets).fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Row(Modifier.panelWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(11.dp)).background(Ink)) {
                        Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.fillMaxSize().scale(1.5f))
                    }
                    Spacer(Modifier.width(12.dp))
                    Text("Droid MCP", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    TextButton(onClick = onRefresh) { Text("刷新") }
                }
            }
            item {
                ServerPanel(state, onStart, onStop) {
                    clipboard.setText(AnnotatedString(state.endpointUrl))
                    scope.launch { messages.showSnackbar("已复制连接地址") }
                }
            }
            item {
                SectionTitle("权限与保活")
                Surface(modifier = Modifier.panelWidth(), shape = PanelShape) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                        Setting("无障碍服务", if (state.accessibilityEnabled) "已开启" else "未开启 · 点击、输入和截图需要此权限", onOpenA11ySettings)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Setting("电池优化", if (state.batteryExempt) "已加入白名单" else "未加入白名单 · 建议设为无限制", onOpenBatterySettings)
                    }
                }
            }
            item { SectionTitle("MCP 工具 · ${state.tools.size}") }
            items(state.tools, key = { it.name }) { tool ->
                Surface(modifier = Modifier.panelWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tool.name, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                        Text(tool.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

private fun Modifier.panelWidth() = widthIn(max = 680.dp).fillMaxWidth()

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.panelWidth().padding(top = 8.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun ServerPanel(state: MainUiState, onStart: () -> Unit, onStop: () -> Unit, onCopy: () -> Unit) {
    val running = state.serverState.running
    Surface(modifier = Modifier.panelWidth(), shape = PanelShape, color = Ink, contentColor = Color.White) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(if (running) "●  服务运行中" else "○  服务已停止",
                color = if (running) Lime else Color.LightGray, style = MaterialTheme.typography.titleMedium)
            Text(state.endpointUrl, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodyLarge)
            state.serverState.lastError?.let { Text(it, color = Color(0xFFFFB4AB)) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = if (running) onStop else onStart,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Lime, contentColor = Ink),
                    contentPadding = PaddingValues(8.dp),
                ) { Text(if (running) "停止服务" else "启动服务") }
                OutlinedButton(
                    onClick = onCopy, modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    contentPadding = PaddingValues(8.dp),
                ) { Text("复制地址") }
            }
        }
    }
}

@Composable
private fun Setting(title: String, status: String, onOpen: () -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        TextButton(onClick = onOpen) { Text("设置") }
    }
}
