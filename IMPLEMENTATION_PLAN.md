# Droid-MCP-Native 实施计划

## 1. 目标
在 Android 端实现本地运行的 MCP Server（HTTP SSE + JSON-RPC），通过 AccessibilityService 提供 UI 检视与操控能力。

## 2. 分层与包结构
- `com.droidmcp.app.ui`: `MainActivity`, `MainViewModel`, UI 状态管理
- `com.droidmcp.app.service`: `McpForegroundService`, 前台通知, 服务生命周期
- `com.droidmcp.app.a11y`: `DroidAccessibilityService`, UI 树提取, 手势执行
- `com.droidmcp.app.dispatch`: `ActionDispatcher`, 命令下发与结果回传
- `com.droidmcp.app.mcp`: MCP Tools 注册与 HTTP SSE/消息路由
- `com.droidmcp.app.model`: `UiTree`, `UiNode`, `ToolResult`, Action 命令模型

## 3. 功能里程碑

### M1: A11y 最小闭环
- 实现无障碍服务注册与启用检测
- 实现 `get_ui_tree` 数据抓取（剪枝 + node_id）
- 实现节点点击、文本输入、滑动、系统动作执行

### M2: 服务与网络最小闭环
- 实现前台服务与常驻通知
- 启动 Ktor 服务器监听 `0.0.0.0:8080`
- 提供 `GET /sse` 与 `POST /messages?sessionId=...`

### M3: MCP Tools 完整可调用
- 注册并实现 5 个工具：
  - `get_ui_tree`
  - `click_node`
  - `input_text`
  - `swipe`
  - `system_action`
- 工具参数校验与统一返回结构

### M4: 可视化面板
- 显示服务状态、局域网地址、工具列表
- 权限状态检查与跳转设置页
- 地址复制与服务启停按钮

### M5: 稳定性
- 线程调度（Main/IO）
- A11y 节点缓存回收与内存防泄漏
- 超时控制与异常恢复

## 4. 关键约束
- 严格避免跨线程直接触发需要主线程的 A11y 操作
- 在窗口变化时及时清理节点缓存并执行 `recycle()`
- Manifest 必须包含：`INTERNET`, `ACCESS_WIFI_STATE`, `FOREGROUND_SERVICE`

## 5. 验收标准
- 局域网客户端可访问 `http://<ip>:8080/sse`
- `get_ui_tree` 返回 node_id 可用于后续 `click_node`
- 5 个工具均可成功返回结果
- App 退后台后服务持续运行
