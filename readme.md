<p align="center">
  <img src="docs/logo.svg" width="104" height="104" alt="Droid MCP 图标">
</p>

<h1 align="center">Droid MCP</h1>

<p align="center">
  在 Android 手机上运行 MCP 服务，让 AI 客户端读取界面、截屏并操作应用。
</p>

<p align="center">
  <a href="#快速开始">快速开始</a> ·
  <a href="#连接示例">连接示例</a> ·
  <a href="#工具参考">工具参考</a> ·
  <a href="#常见问题">常见问题</a> ·
  <a href="#开发与测试">开发与测试</a>
</p>

Droid MCP 通过 Android 无障碍服务执行操作，使用 Ktor 在手机上提供 MCP Streamable HTTP 端点。客户端可以通过局域网或 Tailscale 直接连接手机。日常使用无需 Root、USB 调试或电脑端代理。

例如，你可以让支持 MCP 的客户端执行下面的任务：

> 唤醒手机并检查锁屏状态。如果已解锁，打开系统设置，读取当前界面，告诉我有哪些网络选项。不要修改设置。

> [!WARNING]
> 服务监听 `0.0.0.0:3000`，没有内置身份验证或 HTTPS。能访问此端口的设备可能读取屏幕并操作手机。只在可信网络启动，勿将端口暴露到公网。使用 Tailscale 时，局域网入口仍然存在。

## 快速开始

### 1. 安装应用

需要 Android 9（API 28）或更高版本。截图需要 Android 11（API 30）或更高版本。

已有 APK 时，直接在手机上安装。也可以使用 JDK 17 和 Android SDK Platform 34 从源码构建。首次构建前，在 Android Studio 中打开项目配置 SDK，或设置 `ANDROID_HOME`。

```sh
git clone https://github.com/plus1998/android-a11y-mcp-server.git
cd android-a11y-mcp-server
./gradlew :app:assembleDebug
```

构建完成后，可以把 `app/build/outputs/apk/debug/app-debug.apk` 复制到手机，或在已连接调试设备的电脑上运行 `./gradlew :app:installDebug`。Windows 下使用 `gradlew.bat`。

### 2. 启动手机端服务

1. 打开 **Droid MCP**，在「权限与保活」中点击「无障碍服务」旁的「设置」，找到并启用 Droid MCP。只有 `wake_screen` 可以独立于无障碍服务使用。
2. 需要长时间息屏访问时，点击「电池优化」旁的「设置」，在系统列表中找到 Droid MCP，设为「不优化」或「无限制」。返回应用后查看白名单状态。使用 Tailscale 时也要单独检查它的电池策略。
3. 点击「启动服务」，确认显示「服务运行中」。点击「复制地址」获取手机检测到的连接地址。

### 3. 连接 MCP 客户端

在支持 **Streamable HTTP** 的客户端中添加远程服务器，名称可填 `droid-mcp`。根据客户端所在网络选择地址，替换示例中的 IP。

| 连接方式 | 示例 URL | 如何找到手机地址 |
| --- | --- | --- |
| 同一局域网 | `http://192.168.1.23:3000/mcp` | 手机 Wi-Fi 网络详情 |
| Tailscale | `http://100.101.102.103:3000/mcp` | Tailscale 中该手机的 IPv4 地址 |

首页显示检测到的第一个可用 IPv4，不一定是希望使用的网卡地址。若显示 `127.0.0.1`，其他设备无法通过这个地址访问手机。切换网络后点击「刷新」。

连接后查看工具列表，应有 **10 个工具**。先调用 `wake_screen` 并传入 `{}`，可同时验证连接和屏幕状态。该操作会点亮已熄灭的屏幕。

## 连接示例

下面是一次「打开系统设置并读取页面」的调用顺序。JSON 均为工具参数，客户端负责 MCP 会话和协议封装。

| 步骤 | 工具 | 参数 | 如何判断下一步 |
| --- | --- | --- | --- |
| 1 | `wake_screen` | `{}` | 查看 `data.screen_on` 和 `data.is_locked`。需要凭据时，请机主解锁 |
| 2 | `launch_app` | `{"package_name":"com.android.settings"}` | 成功表示已提交启动请求，等待页面出现 |
| 3 | `get_ui_tree` | `{}` | 核对 `data.current_package`，从 `data.nodes` 读取可操作节点 |
| 4 | `take_screenshot` | `{}` | 树中缺少图形内容时，可让支持图片的客户端查看 PNG |

`wake_screen` 成功后可能仍处于锁屏状态。以下是亮屏但尚未解锁的返回示例。

```json
{
  "success": true,
  "message": "Display awakened",
  "data": {
    "screen_on": true,
    "is_locked": true
  }
}
```

屏幕已亮时仅查询状态。息屏时短暂申请亮屏锁，最多等待 2 秒确认设备进入交互状态。仅需滑动解锁的设备可尝试 `swipe` 并传入 `{"direction":"up"}`，然后再次检查锁屏状态。

## 工具参考

| 工具 | 参数示例 | 行为 |
| --- | --- | --- |
| `wake_screen` | `{}` | 唤醒屏幕并返回交互状态和锁屏状态，不会自动解锁 |
| `launch_app` | `{"app_name":"设置"}` 或 `{"package_name":"com.android.settings"}` | 按完整桌面名称或包名启动应用，二选一。同名时返回候选包名 |
| `get_ui_tree` | `{}` | 返回屏幕分辨率、当前包名、精简节点列表及中心坐标 |
| `take_screenshot` | `{}` | 返回 MCP 图片内容 `image/png`，不写入相册。受保护内容可能为空白 |
| `click_node` | `{"node_id":"n_003"}` | 点击节点中心 |
| `long_press` | `{"node_id":"n_003","duration_ms":1200}` | 长按节点中心。时长可省略，指定时为 500–10000 毫秒的整数 |
| `input_text` | `{"node_id":"n_005","text":"Wi-Fi"}` | 聚焦可编辑节点并设置文本 |
| `swipe` | `{"direction":"up"}` | 滑动方向支持 `up`、`down`、`left`、`right` |
| `system_action` | `{"action":"back"}` | 系统导航支持 `home`、`back`、`recents` |
| `debug_windows` | `{}` | 检查无障碍窗口和根节点，排查界面树缺失 |

**长按示例**　先调用 `get_ui_tree`，优先选择 `long_clickable` 为 `true` 的节点。用实际 ID 调用 `long_press`，如 `{"node_id":"n_003"}`。默认时长取 800 毫秒和系统长按阈值加 150 毫秒中的较大值。自定义时长若低于系统阈值，可能被识别为点击。成功表示手势已完成，请重新读取界面确认菜单或选中状态。

**节点 ID 只适用于最近一次读取的界面。** 示例中的 `n_003` 和 `n_005` 是占位值。跳转、滚动或弹出对话框后，重新调用 `get_ui_tree`，再使用新返回的 ID。多个客户端共用同一份节点缓存。

## 常见问题

### 息屏一段时间后出现 `fetch failed`

先确认手机端服务通知仍在，再核对客户端使用的 IP、端口和 `/mcp` 路径。使用 Tailscale 时，检查两端是否在线以及访问规则是否允许连接手机的 TCP 3000 端口。

前台服务运行期间持有 CPU 部分唤醒锁和 Wi-Fi 锁。系统深度休眠、厂商后台限制或 VPN 断连仍可能中断连接。请求必须先到达手机，`wake_screen` 才能生效。保活会增加耗电，使用结束后点击「停止服务」释放锁。

### 能亮屏，但其他工具返回 `AccessibilityService unavailable`

检查系统无障碍设置中 Droid MCP 是否开启。若显示已开启但服务未连接，关闭再重新开启，返回首页刷新。亮屏工具直接访问系统电源服务，因此它可以单独运行。

### 页面内容为空，或点击位置不对

检查锁屏状态并等待页面稳定，再读取界面树。用 `debug_windows` 查看当前窗口。对于自绘界面，可通过截图查看可见内容。若出现 `Unknown node_id`，使用新界面树里的 ID 重试。

## 开发与测试

```sh
./gradlew :app:test             # Debug 和 Release 单元测试
./gradlew :app:assembleDebug    # 生成调试 APK
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`。单元测试覆盖工具参数、结果编码和唤醒状态分支。验证系统权限、手势、截图和息屏网络时，需要在 Android 设备上实际运行。

| 模块 | 职责 |
| --- | --- |
| [ui](app/src/main/java/com/droidmcp/app/ui) | Compose 首页、权限状态和服务控制 |
| [service](app/src/main/java/com/droidmcp/app/service) | 前台服务、保活锁、屏幕唤醒 |
| [mcp](app/src/main/java/com/droidmcp/app/mcp) | Ktor 路由、工具注册、参数解析和 MCP 响应 |
| [a11y](app/src/main/java/com/droidmcp/app/a11y) | 界面树、应用启动、手势、输入和截图 |
| [test](app/src/test/java/com/droidmcp/app/mcp) | MCP 工具单元测试 |

提交问题时，请附上 Android 版本、设备型号、连接方式、复现步骤和脱敏后的工具返回值。请移除截图、界面树和日志中的个人信息。
