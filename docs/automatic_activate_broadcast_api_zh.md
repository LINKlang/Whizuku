# Whizuku 外部联动 API 文档

本文档旨在指导第三方开发者如何通过 Whizuku 的“一键激活”功能，自动化启动 Whizuku 服务。

---

## 1. 概述

Whizuku 提供了一个通用的广播接口，允许任何已安装的应用触发 Whizuku 服务端。
- **通用性**：无需调用者签名验证，无需白名单。
- **Root 自动配置**：在已 Root 的设备上，会自动开启 ADB 调试并静默启动服务端。
- **无线 ADB 自动重连**：在非 Root（Android 11+）设备上，会自动搜索已配对的无线 ADB 端口并尝试启动。

---

## 2. API 规范

### 一键激活 (ACTIVATE)

通过发送**隐式广播**来触发。

- **Action**: `moe.shizuku.manager.action.ACTIVATE`
- **目标包名 (Target Package)**: `moe.shizuku.privileged.api`

#### Intent 参数 (Extras)

| 键名 | 类型 | 开启要求 | 说明 |
| :--- | :--- | :--- | :--- |
| `callerPackage` | String | 推荐 | 调用者的包名，用于日志审计。 |

#### 代码示例 (Kotlin)

```kotlin
val intent = Intent("moe.shizuku.manager.action.ACTIVATE").apply {
    setPackage("moe.shizuku.privileged.api")
    putExtra("callerPackage", context.packageName)
}
context.sendBroadcast(intent)
```

#### ADB 命令行触发

```bash
am broadcast -a moe.shizuku.manager.action.ACTIVATE -p moe.shizuku.privileged.api
```

---

## 3. 激活流程详解

### A. 已 Root 设备
1. 接收器自动执行：`settings put global adb_enabled 1`。
2. 接收器自动执行：`settings put global adb_wifi_enabled 1`。
3. 立即以 Root 权限启动 Whizuku 服务端进程。

### B. 非 Root 设备 (Android 11+)
1. 接收器检查 5555 端口是否已开启。
2. 如果未开启，将启动 mDNS 发现服务（持续 10 秒）。
3. 一旦发现本地无线 ADB 端口，将通过内置的 ADB 逻辑启动服务端。

> [!WARNING]
> 对于非 Root 设备，用户必须在此之前已经在 Whizuku 管理器中手动完成过一次“配对”操作。

---

## 4. 开发者建议

1. **状态检查**：发送广播后，建议通过 `Shizuku.pingBinder()` 或 `Shizuku.OnBinderReceivedListener` 来确认服务是否成功启动。
2. **用户引导**：如果一键激活失败（例如 mDNS 探测超时），应引导用户手动打开 Whizuku 管理器进行配对。
3. **安全提醒**：一键激活仅负责**启动服务端**。你的应用仍然需要获得用户的**手动授权**（在管理器 UI 中点击）才能调用 `ShizukuService`。

---

## 5. 安全说明

Whizuku 核心安全模型仍然有效：
- 即使通过此 API 启动了服务，应用只有在被用户授权后才能访问 Binder。
- 此接口仅用于优化“环境搭建”流程，不代表权限的自动获取。
