# YUegChat 自研系统架构总览（截至 2.0.8）

> 本文把工程里**全部自研系统、组件、契约、版本演进**一次列全，作为后续迭代的对照底稿。
> 口径来自 `app/src/main/java` 实际代码与 `tools/yec_audit.py` 的 180 项静态审计判据。

---

## 0. 全景分层

```
┌─ 应用/UI 层 ──────────────────────────────────────────────┐
│ Activities(50+) · UiKit/XmlUi/UiEngine · MediaPanel        │
│ ChatMenuPanel · ScreenShareActivity · YuShieldActivity      │
├─ 业务与会话层 ────────────────────────────────────────────┤
│ DataHub · ChatStore · TransferLedger · WalletStore         │
│ MessageCodec · SecureSession · YuegKeyExchange             │
├─ YEC 自研加密/架构系统（30 个安装组件）──────────────────┤
│ YecCipher/YecCrypto/YecKeyVault · YecTopic/YecStore/       │
│ YecBus/YecDispatcher/YecArch/YecIm/YecDiscovery           │
│ YecSend/YecMedia/YecDbGuard/YecDbChain · YecScreenShare    │
├─ YU盾 防护系统（环境结论层）──────────────────────────────┤
│ YuShield / YuShieldPolicy / YuShieldReport / Activity      │
├─ 传输与网络层 ────────────────────────────────────────────┤
│ Envelope · TransportHub · LanHub/LocalNetworkServer/      │
│ BtHub · MessageReliability/OfflineQueue/MessageReceiptLog │
│ YecTransfer · PeerDirectory · ProtocolPolicy · RelayRouter│
├─ 稳定性/完整性/护栏层 ────────────────────────────────────┤
│ YecExitContract · YecExitGuard · YecGuard · MainLooperGuard│
│ StartupGuard · BitmapGuard · FrameGuard · CrashLog         │
│ YecLifecycleContract · YecStartupScheduler ·              │
│ YecFirstLaunchGate · YecMetrics · YecUiContract           │
├─ 数据层 ──────────────────────────────────────────────────┤
│ SQLite(yuegchat.db, 20+ 表) · shared_prefs(20+ 份)        │
│ 私有锚目录 yec_guard · 加密媒体库/快照                     │
└─ Rust 原生内核 ───────────────────────────────────────────┘
  RustCore(JNI) · libyuegchat_core.so · 4 ABI
```

---

## 1. 自研系统总表

| 系统 | 命名空间 | 定位 | 版本 |
| --- | --- | --- | --- |
| **YEC 自研加密/架构系统** | `com.yuegchat.app.yec` | 密码学、架构总线、可靠投递、完整性、启动分期、屏幕共享 | `YEC/2.0.8` |
| **YU盾 防护系统** | `com.yuegchat.app.yushield` | 设备环境/root 结论、风险分级、报告与两系统背书 | `YUS/2.0.8` |
| **退出硬契约体系** | `core/YecExitContract`、`YecExitGuard`、`YecGuard` | 禁止杀进程/清任务栈，绘制异常静默隔离 | `exit-contract/2.0.0` |
| **首启分期体系** | `YecStartupScheduler`、`YecFirstLaunchGate` | 版本变更首启识别、门控放行、串行调度（2.0.8） | `startup-scheduler/2.0.1` / `first-launch-gate/2.0.2` |
| **生命周期回归护栏** | `YecLifecycleContract` | 高频路径禁重活、静态审计逐方法体扫描 | `yec-lifecycle/2.0.8` |
| **本地库完整性** | `YecDbGuard`、`YecDbChain` | 全库摘要双锚 + 逐行 HMAC 链防篡改 | `dbguard/1.0.57-critical` / `yec-dbchain/2.0.6` |
| **加密通话体系** | `com.yuegchat.app.voip` | 信令/密钥/音频/视频/H264/质量协商 | `voip-call-key/2.0.5` 等 |
| **真屏幕共享** | `yec/YecScreenShare` + `screenshare/` | MediaProjection 采集整屏、逐帧加密、独立端口 | `yec-screenshare/2.0.7` |
| **Rust 原生内核** | `rust/` + `core/RustCore` | AES-GCM/HKDF/X25519/常量时间比较/canonical | JNI 桥，4 ABI |
| **传输与可靠投递** | `com.yuegchat.app.net` | 信封、LAN/TCP/蓝牙、ACK、去重、补投、媒体分块 | — |
| **UI 契约** | `YecUiContract` + `MediaPanel` + `ChatMenuPanel` | 动作色 12 类、异常红与 YU盾 同源、QQ/微信式面板 | `YEC UI 契约 · 动作色 12 类` |
| **指标与自检** | `YecMetrics`、`Yec`、`SelfCheckActivity` | 持久化指标、112 项自检口径、120 张自检卡片 | `YUegChat 架构自检 · 2.0.8` |

---

## 2. YEC 30 个安装组件（按 YecRuntime 装载顺序）

**立即安装 19 项**（Application 启动期）：

| # | 组件 | 职责 |
| --- | --- | --- |
| 1 | `YecStartupScheduler` | 版本变更首启识别、分期延迟常量、2.0.8 串行执行器 |
| 2 | `YecFirstLaunchGate` | 连续前台 20s + 交互 + 无异常才放行；2s 探测×15 |
| 3 | `YecH264Codec` | H264 分片/重组/Reassembler（`yec-h264/2.0.4`） |
| 4 | `VoipCallKey` | 通话密钥三级同源兜底（`voip-call-key/2.0.5`） |
| 5 | `YecLifecycleContract` | 高频路径重活护栏 + 串行投递观测 |
| 6 | `YecMetrics` | 18 类指标持久化、按版本分区、完整性违规独立计数 |
| 7 | `YecGuard` | 安全回退/恢复、退出意图留痕 |
| 8 | `YecStore` | 类型化 Topic 版本总线、commit/重基线联动 |
| 9 | `YecBus` | 宿主事件总线（BaseActivity 实现 Host） |
| 10 | `YecDispatcher` | 帧预算（3 任务/16ms）与输入态冻结 |
| 11 | `YecReplayWindow` | 64 位滑动防重放窗口、持久化 |
| 12 | `YecArch` | 架构流水线版本号、Topic 登记 |
| 13 | `YecIm` | IM 强制信封、信封识别与收发 |
| 14 | `YecDiscovery` | 近场发现/身份解析，不降级账号指纹 |
| 15 | `YecCrypto` | 近场序号持久化、棘轮、域分离派生 |
| 16 | `YecMedia` | 媒体信封、64KB 分块、限额与篡改拒绝 |
| 17 | `YecSend` | 统一发送状态机 + ACK 回写 |
| 18 | `YecKeyVault` | Android Keystore RSA-2048 主密钥、明文迁移后删除 |
| 19 | `YecProfileCard` | 资料卡节流附带、头像同步 |

**延后补装 11 项**（门控放行后，2.0.8 起按 2 个一组分批投单线程串行队列）：

| # | 组件 | 职责 |
| --- | --- | --- |
| 20 | `YecDeviceEnv` | 设备/环境/root 扫描、指纹、风险三级 |
| 21 | `YecBackend` | 后端接口预留（未启用） |
| 22 | `YecRootProbe` | 深度 root / LKM / 越狱模式探测（`root-probe/1.0.58`） |
| 23 | `YecDbChain` | 6 表逐行 HMAC 链 + 8 份 SP 行链防篡改 |
| 24 | `YecScreenShare` | 真屏幕共享信令与帧密钥 |
| 25 | `YecDbGuard` | 14 表 + 6 份 SP + 媒体索引全库摘要双锚 |
| 26 | `YecDeviceShare` | 对端设备环境共享与高危提醒 |
| 27 | `YecPlatformCompat` | Android 15+/17 兼容、退出原因诊断 |
| 28 | `YuShield` | YU盾 报告与两系统联动 |
| 29 | `YecStartupReport` | 首启分期结论收口 |
| 30 | `YecProductionCheck` | 生产轻量自检（不跑 192 例模糊测试） |

`ready` 由 `installed >= TOTAL_COMPONENTS - 6` 判定；`TOTAL_COMPONENTS = 30` 为**唯一口径常量**（2.0.6 起取代字符串猜数）。

---

## 3. YEC 子系统详解

### 3.1 密码学与密钥
`YecCipher`（`YEC/1.0.36`）、`YecCrypto`、`YecKeyVault`、`YecReplayWindow`、`YecH264Codec`、`RustCore`。
- KAT：HKDF-SHA256 固定向量、棘轮一步向量、初始棘轮链向量
- 信封：`YEC1:` / `YEC1V:` / `YEC1I:` / `YEC1N:` / `SECURE2:` / `SECURE3:` / `YG2:`
- 域分离：用途 / epoch / canonical(from,to) · 会话、视频、屏幕共享各自独立
- 防重放：64 位滑动窗口、同方向重放拦截、乱序窗口、信封面模糊测试 192 例全拒绝
- 主密钥：Android Keystore RSA-2048，不可用时**拒绝降级**，不发明文

### 3.2 架构总线
`YecTopic`（24 个唯一 key）、`YecStore`、`YecBus`、`YecDispatcher`、`YecArch`、`YecIm`、`YecDiscovery`、`YecConstants`。
- 类型化 Topic 登记 ≥20，帧预算 3 任务/16ms
- `commit / commitCritical / commitQuiet` 写后异步重基线
- 输入保护：EditText 跳过图标标准化/字号缩放、输入态暂停全树重扫、点击立即解冻（`UNFREEZE_TAP_MS = 0`）

### 3.3 可靠投递
`YecSend`、`MessageReliability`、`MessageReceiptLog`、`OfflineQueue`、`TransportHub`、`YecTransfer`、`DeliveryTracker`、`Handshake`、`RelayRouter`。
- 统一发送状态机（发送中/已送达/失败）+ ACK 多通道回执 + 待重发台账
- 跨重启收件去重（按 msgId 水位）、重复投递也回 ACK
- 上线同步握手与定向补投、好友请求可靠投递
- 媒体分块 MAC 域分离 + 序号绑定、二进制端点与分块校验

### 3.4 媒体与卡片
`YecMedia`、`YecChatCard`、`YecClaimReceipt`、`YecLocation`、`YecProfileCard`、`YecDisplayName`。
- 媒体信封 64KB 分块、限额 20/200/100MB、`MEDIA_CHUNK` 常量
- 会话内红包/转账卡片 canonical 校验、收款码方向修正、真实位置 GPS/网络 + geo 回退
- 拍摄 `EXTRA_OUTPUT + FileProvider`、图片/视频/文件三入口

### 3.5 完整性防篡改（YEC × YU盾 双系统背书）
`YecDbGuard` + `YecDbChain` + `YecMetrics`：
- **YecDbGuard**：14 张关键表逐行摘要 + 6 份 SP + 媒体索引 + db 文件 SHA256；Keystore 主密钥 HMAC-SHA256 签名，prefs + 私有锚双份；VOLATILE 高频作用域自动登记、不误报不误复原；可信快照 `snapshot.vault` / 追溯历史 / 用户重基线
- **YecDbChain**（2.0.6 补缺口）：`messages/users/friends/wallet_accounts/wallet_bills/message_meta` 逐行 HMAC 链，只容忍合法追加；撤回/删除/清空由 `noteWrite()` 开 4s 窗口；root 静默改库必检出并写明作用域
- 完整性违规走**独立指标** `integrityViolation()`（2.0.7 起不再污染 `installFailures`）

### 3.6 设备与环境
`YecDeviceEnv`、`YecRootProbe`、`YecKernelProbe`（`kernel-probe/1.0.58`）、`YecDeviceShare`、`YecPlatformCompat`、`YecUiContract`。
- 风险三级 `RISK_NONE/NOTICE/HIGH`，黄色预警（可能有 root 环境）、高危红字
- 内核驱动面/瞬时 root 识别、root 管理器强证据分级、组合证据越狱模式
- **2.0.8**：`contractTest()` 契约与扫描状态解耦，扫描未完成不再判异常

### 3.7 启动分期与退出防护
`YecStartupScheduler`、`YecFirstLaunchGate`、`YecProductionCheck`、`YecExitContract`、`YecExitGuard`、`YecGuard`、`MainLooperGuard`、`StartupGuard`、`CrashLog`、`App.uncaughtException`。
- 禁止 `Process.killProcess` / `System.exit` / `FLAG_ACTIVITY_CLEAR_TASK` 实际调用（全源码扫描）
- 绘制崩溃静默隔离、嵌套 Looper 自动重武装、60s 内 3 次崩溃循环不自动重启
- **2.0.8**：`defer()` 真正延迟 `delayMs()`（首启 6s / 常规 1.8s）后投 `newSingleThreadExecutor` 串行队列；`installDeferred()` 按 2 个一组、组间 `PHASE_TWO_DELAY_MS=2.5s` 分批；任一时刻最多一个重活

### 3.8 生命周期回归护栏
`YecLifecycleContract`（`yec-lifecycle/2.0.8`）：
- `HIGH_FREQUENCY`：`onTick`、`renderDiag`、`onState`、`loadMessages`、`refresh`、`surfaceCreated`、`onResume`、`onDraw`
- `HEAVY`：`configure(`、`.start(`、`release(`、`MediaCodec`、`getWritableDatabase()`、`getReadableDatabase()`、`rebaseline(`、`new Thread(`、`createDecoderByType`、`createByCodecName`、`decodeForChat`、`new SimpleDateFormat`
- 静态审计逐方法体扫描，违反即编译前失败；运行时 `note()/noteBurst()` 只留痕不杀进程

### 3.9 通话体系
`VoipSignaling`、`VoipManager`、`VoipCallKey`、`VoipAudioEngine`、`VoipVideoEngine`、`VoipVideoPreview`、`VoipControl`、`VoipCallActivity`。
- 端口：音频 47836 / 视频 47837 / **屏幕共享 47838**
- 密钥三级同源兜底：X25519 / 已导入会话密钥 / 信令协商
- 音视频帧始终 AES-256-GCM，不发明文降级；自发自收地址过滤、对端地址自学习
- 四档降噪、软件 NLMS 回声消除、残余回声 NLP、自适应抖动缓冲、播放节奏去双重等待
- 画质 4 档、H264/JPEG 能力协商、MediaCodec 硬件 AVC、NV21→NV12、NAL 分片、解码面绑定幂等

### 3.10 真屏幕共享（2.0.7）
`YecScreenShare`（`yec-screenshare/2.0.7`）+ `screenshare/ScreenShareService` + `ScreenShareActivity`：
- `MediaProjection` 授权 → 前台服务（`foregroundServiceType=mediaProjection`）→ `VirtualDisplay + ImageReader` 采集**整屏**（不开摄像头）
- 720p 内、8fps → JPEG → AES-256-GCM 逐帧认证（域分离 `yec-screen-share`、序号 AAD、64 位窗口）
- `YECSS:START / ACCEPT / STOP` 控制报文不落消息库/不进离线补投
- 观看端 inBitmap 双缓冲，杜绝 recycled bitmap 崩溃
- **与视频通话完全分离**，不拉起 `VoipCallActivity`

### 3.11 UI 契约
`YecUiContract`（动作色 12 类、异常红与 YU盾 同源）、`MediaPanel`（4×4 16 格 + 分页点）、`ChatMenuPanel`（3×4 长按网格：转发/收藏/引用/删除/多选/复制/撤回/表情回应/提醒/连续朗读/截图/取消）、`UiKit`/`XmlUi`/`UiEngine`/`IconStamp`/`Icons`/`FrameGuard`/`BitmapGuard`。

---

## 4. YU盾 防护系统

| 类 | 职责 |
| --- | --- |
| `YuShield` | 报告生成（31 个 Item）、版本一致性、自检、报告版本解析 |
| `YuShieldPolicy` | 风险等级/颜色/权重/`W_BACKEND`，与 `YecUiContract` 同源色 |
| `YuShieldReport` | 报告项结构与序列化 |
| `YuShieldActivity` | 报告展示页 |

报告含：本地数据库行链完整性（root 越权篡改显式告警）、生命周期护栏状态、屏幕共享与完整性联动（2.0.7）、**首启分期与退出防护联动**（2.0.8）、设备环境/root 结论、完整性违规累计等。

---

## 5. 传输与网络层

`Envelope`（`YEC1:` 信封）、`TransportHub`（统一收件入口、控制报文分流、ACK）、`LanHub`（UDP 广播）、`LocalNetworkServer`（HTTP/TCP）、`LocalNetworkClient`、`BtHub`、`PeerDirectory`（账号↔地址解耦）、`ProtocolPolicy`（序号水位/心跳）、`YecTransfer`（端点记忆/二进制传输）、`CloudSync`、`RelayRouter`、`OfflineQueue`、`MessageReceiptLog`、`DeliveryTracker`、`Handshake`。

控制报文前缀一律不落聊天库：`YECT1:` / `YECTA1:` / `YECFR1:` / `YECTR1:` / `YECV1:` / `YECV1R:` / `YECF1:` / `YUEGVOIP1:` / `YEC1I:` / `YEC1N:` / `YECD1:` / `YECSS:` / `YecClaimReceipt.PREFIX`。

---

## 6. 数据层

- **SQLite**：`yuegchat.db`，表含 `messages / users / friends / moments / verify_codes / moment_comments / moment_likes / chat_groups / group_members / group_messages / topics / file_records / wallet_accounts / wallet_bills / member_state / member_orders / message_meta / message_status / chat_settings / cloud_sync_state`
- **shared_prefs（纳入校验）**：`yec_transfer_ledger_v1`、`yueg_offline_queue`、`yec_msg_receipt_v1`、`yec_keyvault_v1`、`yuegchat_chat_info`、`yec_media_index_v1`、`yuegchat_favs`、`yec_db_guard`、`yec_db_chain`、`yec_metrics_v1`、`yec_startup_v1`、`yec_first_launch_gate`、`yueg_transport`…
- **私有锚**：`files/yec_guard/anchor`、`chain.anchor`、`snapshot.vault`
- **媒体**：加密分块 + 媒体索引

---

## 7. 自检与工程护栏

- `Yec.selfTest()`：密码学 + 架构 + IM + 发现 + 不退出契约，图文口径 **112 项**（含独立随机域幂等复跑）
- `SelfCheckActivity`：**120 张检查卡片**，通过绿/异常红（与 YU盾 同源）
- `tools/yec_audit.py`：**180 项静态审计**，含高频路径逐方法体重活扫描、禁止杀进程/清栈全源码扫描、组件/自检/版本同步
- `.github/workflows/build.yml`：编译 → dex 断言（字符串/类条目/中文文案）→ 提交产物；审计失败即失败日志回写

---

## 8. 版本演进（自研主线）

| 阶段 | 关键内容 |
| --- | --- |
| 1.0.36~1.0.40 | YecCipher 密码学底座、KAT、类型化 Topic、近场持久化、生产轻量自检 |
| 1.0.45~1.0.48 | 媒体自检确定性用例、KeyVault Keystore 化、可靠投递、YU盾 落地 |
| 1.0.49~1.0.53 | 深度 root 检测、ACK 台账、上线握手、QQ/微信 媒体网格、真 VoIP、会话能力闭环、两系统契约 |
| 1.0.54 | 真实加密视频面、对端环境共享、本地库与其它存储纳入校验、16KB 对齐 |
| 1.0.55~1.0.58 | 快照复原/拦截/追溯、深度 root（LKM/越狱）、音频 NLMS、位图生命周期守卫、内核驱动面瞬时 root |
| 2.0.0 | 退出硬契约、绘制崩溃静默隔离、禁止强制退出动作 |
| 2.0.1 | 版本首启分期、主线程大事务剥离 |
| 2.0.2 | 系统包更新收尾识别、首启零负载门控、时间线留痕 |
| 2.0.3 | 自检异常根治、版本去硬编码、画质分档/音频四档降噪 |
| 2.0.4 | 双端画质协商与 H264 编码面、音频抖动根治、聊天多选 |
| 2.0.5 | 通话密钥三级兜底、无声根治、时间线白名单与长时运行防护 |
| 2.0.6 | 组件总数契约统一、生命周期回归护栏、数据库行链防篡改、QQ 式长按菜单 |
| 2.0.7 | 异常收敛、聊天页 3 秒轮询 IO 解耦、MediaProjection 真屏幕共享 |
| **2.0.8** | **首启分期串行化（放行风暴根治）、自检判据与运行时时序解耦、两系统联动加强** |

---

## 9. 边界与未实现

- 行链/全库摘要是**启发式完整性**：让 root 改库可见，进程注入能力的 root 仍可运行时绕过
- 屏幕共享/通话为 LAN 直连 UDP，无中转、无跨网穿透、无 TURN
- MediaProjection 每次会话需用户显式授权，不做静默提权
- H264 编码面为硬件 AVC + 加密分片，非完整编码器实现
- `YecBackend` 仅接口预留，未启用；无云服务/账号体系
- 未做真机双机联调；验证依赖 CI 编译、180 项静态审计、dex 断言与用户真机截图反馈

---

## 附：2.0.9 增补（微信式屏幕共享 / 低分配闪退根治 / 全新 UI 架构）

### 新增 UI 架构层（第 8 层，置于应用/UI 层之下、贯穿全部页面）
`com.yuegchat.app.design`：
- **`DesignTokens`**（`yuegchat-design/2.0.9`）：语义色 12 类、间距 7 级、圆角 5 级、
  字号 6 级、动效 3 档；`syncFromSystems()` 从 `YecUiContract` 动作色与
  `YuShieldPolicy.levelColor` 刷新 ACCENT/SUCCESS/DANGER/WARNING/INFO
- **`DesignSystem`**（`yuegchat-ui-arch/2.0.9`）：主题引擎 + 语义组件工厂
  （`screen` / `card` / `statusPill` / `primaryButton` / `row`），
  每次 `screen()` 记 `YecUiContract.noteAction("ui.screen")` 进 YEC 架构总线
- `YecUiContract` 新增 `designVersion()` / `semantic(String)` 作为两个系统在 UI 层的映射入口
- 已全量接入：`ScreenShareActivity`、`SelfCheckActivity`；其余页面经 `UiKit` 渐进接管
- 分层：`DesignTokens → DesignSystem → YecUiContract → YuShieldPolicy → 页面`

### 屏幕共享子系统升级（`yec-screenshare/2.0.9`）
| 项 | 2.0.7 | 2.0.9 |
| --- | --- | --- |
| FGS 启动 | ACCEPT 信令（网络线程）拉起，后台受限 → 0 帧 | 前台 Activity 授权回调里 `prepare()`，`startForeground` 先就绪 |
| 会话建立 | 启动服务同时采集 | `startService(ACTION_SESSION)` 送对端地址后开采集 |
| 帧传输 | 整帧单包 UDP（MTU 分片 / 64000 上限）→ 黑屏 | 1100B 分片 + 按帧号重组 + GCM 认证 |
| 语音 | 无 | `ScreenShareAudio` 双向伴随语音 UDP 47839（16kHz/20ms/GCM 域分离），可静音 |
| 诊断 | 无 | `diagnosis()`：服务/会话/帧/分片/语音/失败原因，UI 实时显示 |
| 分配 | 每帧 new SecureRandom / BAOS / DatagramPacket | 全局熵源 + 复用缓冲，inBitmap 双缓冲 |

端口：语音通话 47836 / 视频通话 47837 / 屏幕帧 47838 / 屏幕伴随语音 47839。

### 闪退治理（30~60s）
`ChatActivity`：3s 且后台不停 → **5s + onResume/onPause 可见性门控**；全量
`StringBuilder sig` → **滚动摘要 `mix/mixStr`（long）**，签名仅 `Long.toHexString`；
`YecLifecycleContract` 升级 `yec-lifecycle/2.0.9`（低分配轮询/复用缓冲护栏）。

### 数字口径更新
- YU盾 报告项 **33**（+「YEC UI 架构与设计系统联动」「YEC 屏幕共享与伴随语音」）
- 自检页卡片 **123**（+3 张 2.0.9）；`Yec.selfTest` ok 项 **84**（+2）
- 静态审计 **184 项**（32 个分组，新增 2.0.9 组 4 项）
- 版本：`YEC/2.0.9` / `YUS/2.0.9` / `yec-lifecycle/2.0.9`；
  `yec-screenshare/2.0.9`；`yuegchat-design/2.0.9`；`yuegchat-ui-arch/2.0.9`

### 版本演进补充
**2.0.9**：微信式屏幕共享（前台启动 FGS/分片/伴随语音/诊断）、低分配轮询根治 30~60s 闪退、
全新 UI 架构设计系统接入两系统。

---

## 附：2.0.10 增补（完整实时屏幕共享 / 自动检测 / 全新完整 UI）

### 组件数 30 → 31
新增 **第 31 组件 `YecAutoDetect`**（`yec-autodetect/2.0.10`，延后串行补装）：
- 检测 Wi-Fi、本机全部 IPv4、蓝牙适配器/开关/`BLUETOOTH_CONNECT`/已配对数
- 自动拉起 `LanHub`(47831)、`LocalNetworkServer`(47832/47833)、`BtHub`
- 由 `YecStartupScheduler` 串行队列在门控放行后自动执行一次；复检幂等
- 结论进 YEC status / 自检 / YU盾 报告「YEC 局域网蓝牙自动检测联动」

### 屏幕共享子系统（`yec-screenshare/2.0.10`）
| 项 | 2.0.9 | 2.0.10 |
| --- | --- | --- |
| VirtualDisplay | 720p 缩放尺寸（ROM 一次性快照） | **真实屏幕尺寸**，ImageReader surface 降采样 |
| 画面冻结 | 无检测，帧涨画面不动 | `frameHash` 连续 24 帧相同 → 自动重建（含重取 MediaProjection），12 次上限 |
| 无帧 | 无 | 采集线程 4s 看门狗重建 |
| 帧率 / 画面 | 8fps / 420dp 容器 | **12fps** / 屏高 62% +「全屏观看」FIT_CENTER 完整不裁剪 |
| 观看端 | 每帧 post 主线程 + 拼 3 个诊断串 | 渲染去抖 + 诊断 1s 降频 + 位图归还池（5s 闪退根治） |

### 完整 UI 架构（第 8 层补充）
`design/UiV2.java`（`yuegchat-ui-v2/2.0.10`）：
主题模式（深色/浅色/跟随系统）+ **10 类组件**（topBar / bottomNav /
conversationRow / chatBubble / inputBar / statusPill / sectionCard /
emptyState / dialog / shell）。`DesignShowcaseActivity` 为可视化验收页；
`HomeActivity`、`ChatActivity` 经 `UiV2.applyGlobal()` 全局接入。
语义色始终由 `YecUiContract` 动作色与 `YuShieldPolicy.levelColor` 覆盖。

### 数字口径更新
- YU盾 报告项 **35**；自检页卡片 **126**；`Yec.selfTest` ok 项 **87**
- 静态审计 **189 项**（33 组）；组件 **31**
- 版本：`YEC/2.0.10` / `YUS/2.0.10` / `yec-lifecycle/2.0.10` /
  `yec-screenshare/2.0.10` / `yec-autodetect/2.0.10` / `yuegchat-ui-v2/2.0.10`

### 版本演进补充
**2.0.10**：完整实时屏幕共享（真实尺寸 + 冻结重建 + 看门狗）、观看端渲染去抖根治
5 秒闪退、局域网蓝牙自动检测组件、全新完整 UI 体系 UiV2 接入两系统。

---

## 附：2.0.11 增补（画质悬浮窗 / 全新 UI V3 / 开源参考落地）

### 组件数 31 → 33
- **第 32 组件 `YecIntegrityV3`**（`yec-integrity-v3/2.0.11`）：借鉴 SQLCipher v5
  （AES-256-GCM / 8192B 页）、libsodium（域分离）、TianshangGuard（fail-closed、
  API34+ MediaProjection 信号）、AESJniEncrypt（拒绝降级）。8192B 块对齐摘要链、
  10 类用途域契约、failClosed() 关闸留痕、projectionSignal()
- **第 33 组件 `YecSocialHub`**（`yec-social-hub/2.0.11`）：QQ/微信式 5 组功能矩阵，
  复用既有 27 条路由与 ChatStore 置顶/免打扰/未读/搜索能力

### 屏幕共享（`yec-screenshare/2.0.11`）
- 画质档 Q_SMOOTH/Q_HD/Q_ULTRA（720/960/1080p，q62/82/88，12/12/10fps），
  默认高清；`YECSS:QUALITY` 信令同步
- 自适应降质（420 片预算）+ 陈旧帧丢弃，借鉴 Lumen「丢弃陈旧帧而非堆积延迟」
- `YecScreenShareOverlay`（`yec-overlay/2.0.11`）：TYPE_APPLICATION_OVERLAY 悬浮小窗，
  点击回共享界面、可拖动；未授权时通知栏 contentIntent 降级；attach/detach 幂等

### 全新 UI V3（第 8 层补充）
`design/UiV3.java`（`yuegchat-ui-v3/2.0.11`）：借鉴 M3 Expressive / FormaUI /
Compose-Settings / ComposeCookBook / fluentui-android / EzChat 等。
**覆写 UiKit 可变静态色板**让旧 50+ 页面整体焕新；新增 segmentedList /
expressiveCard / displayText / shapeBadge（5 档形状、默认 8dp）。
`SocialHubActivity`、`DesignShowcaseActivity` 全量使用；Home/Chat 经 applyGlobal 接入。

### 数字口径
YU盾 报告 **37** 项、自检页 **130** 卡片、YEC 自检 **90** 项、审计 **195 项**（34 组）、
组件 **33**。YEC/YU盾 2.0.11，`yec-lifecycle/2.0.11`。

### 版本演进补充
**2.0.11**：画质档/悬浮小窗、GitHub 开源参考落地两系统、全新 UI V3 全局焕新、
QQ/微信式功能中枢；保持 2.0.10 无闪退契约不回退。

---

## 附：2.0.12 增补（异常根治 / 闪退 / 远端结束 / 悬浮窗 / 全新 UI V4）

### 组件数 33 → 35
- **第 34 组件 `YecStabilityGuard`**（`yec-stability-v2/2.0.12`）：明细上限 480 字、
  文本 900 字、诊断 ≥2s；治疗 122 项明细巨型 TextView 造成的 3~10s 主线程布局风暴
- **第 35 组件 `YecStreamHealth`**（`yec-stream-health/2.0.12`）：IDLE/LIVE/STALE/ENDED
  四态机 + 心跳/帧/码率记账 + `healthCard()` + 超时收敛，借鉴 Echoshare/DroidLink/
  LocalCast/PartyScreen/MyCast/ScreenLiveStream

### 屏幕共享（`yec-screenshare/2.0.12`）
`S_BEAT` 4s 心跳、`REMOTE_TIMEOUT_MS=12s`、`remoteStopped` 远端结束标记；
STOP 或超时后观看端自动 `finish()` 并收起悬浮窗；`YecStreamHealth` 提供健康卡。

### 悬浮窗（`yec-overlay/2.0.12`）
`ensure()` 四处重试（onStartCommand / 看门狗 / Activity onResume / 诊断 tick），
`detachIfIdle()` 会话收口，host/viewer 双目标，拖动贴边（FloatWindow 形态）。

### 全新 UI V4（第 8 层补充）
`UiV3.overlay()` 挂到 `DesignTokens.syncFromSystems` 与 `UiKit.applyTheme` 末尾 →
色板不再被打回；`UiKit.primaryButton` 青→紫 8dp、卡片 8dp+描边。
`UiTemplateActivity` + `activity_ui_template.xml` + `colors_v4.xml` 直接套用
material-components-android Catalog 的 View 模板（工程已依赖 material 1.11.0）。

### 数字口径
YU盾 报告 **39** 项、自检页 **135** 卡片、YEC 自检 **93** 项、审计 **201 项**（35 组）、
组件 **35**。YEC/YU盾 2.0.12，`yec-lifecycle/2.0.12`。

### 版本演进补充
**2.0.12**：图一异常根治、3~10s 闪退根治、远端结束自动收尾、悬浮窗授权后必现、
全新 UI V4 权威色板与现成模板套用、心跳与健康卡状态机。

---

## 附：2.0.13 增补（黑屏根治 / 开源共享能力 / 全新 UI V5）

### 组件数 35 → 38
- **第 36 组件 `YecCodecProfile`**：LocalCast 预设 / MyCast 动态码率 /
  PartyScreen PLI 限速与丢片自适应 / H.264 能力探测
- **第 37 组件 `YecShareRelay`**：`_yecshare._tcp.` NsdManager mDNS 发现、
  地址兜底、自动重连统计（LocalCast/MyCast/DroidLink/ScrcpyForAndroid）
- **第 38 组件 `YecShareMetrics`**：ScreenLiveStream 收发合一 FPS/码率/RTT 健康卡

### 屏幕共享链路（`yec-screenshare/2.0.13`）
`onSignal` 完整 extra 解析（修复自报 IP 丢失）、`pump()` 4s 幂等重发泵、
`noteCaptureStarted/Stopped` 真实采集就绪、`S_PLI` 关键帧请求、`noteWaiting`
等待态；`remoteStopped` 仅由明确 S_STOP 置位。`YecH264Bridge` 提供 MediaCodec
video/avc Surface 硬编桥（可选编码档，默认 JPEG）。

### 全新 UI V5（第 8 层补充）
`design/UiV5.java`：深墨蓝 `#0B1020` + 极光青绿 `#5EF2C8` + 暖珊瑚 `#FF8A65`，
20dp 卡片 / 12dp 控件 / 32sp 负字距标题 / heroCard·segmented·pill 工厂；
`UiV3.overlay()` 委托 `UiV5.palette()` 为唯一权威重贴入口。
`UiV5Activity` + `activity_ui_v5.xml` + `colors_v5.xml` 模板页。

### 数字口径
YU盾 报告 **40** 项、自检页 **138** 卡片、YEC 自检 **95** 项、审计 **208 项**（36 组）、
组件 **38**。YEC/YU盾 2.0.13，`yec-lifecycle/2.0.13`。

### 版本演进补充
**2.0.13**：黑屏与误报结束根治、用户点名开源屏幕共享项目能力全量落地、
图五异常（硬编码组件数）根治、15~30s 闪退护栏 V3、从头重设计全新 UI V5。
