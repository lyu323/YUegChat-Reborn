# YUegChat 自研架构逐项详解（2.0.8）

> 配套 `YUegChat-自研系统架构总览.md`。那份是清单，这份回答**「分别是哪些、是什么、干什么用、哪个是核心、谁依赖谁」**。
> 全部口径取自 `app/src/main/java` 实际代码、`tools/yec_audit.py` 的 180 项静态审计判据、
> `.github/workflows/build.yml` 的 dex 断言，未做推测性扩展。

**核心度标记**：★★★ = 心脏（拿掉整个 App 不成立或立即退出）；★★ = 骨架（决定正确性/稳定性）；★ = 能力/门面（功能层）。

---

## 0. 先回答「哪个是核心」

一句话：**密码学是心脏，运行时与启动分期是血管，退出契约是免疫系统，其余都是长在这三者之上的器官。**

| 排名 | 核心 | 为什么是它 |
| --- | --- | --- |
| 1 | `YecCipher` + `RustCore` | 所有"加密"二字的真正来源：AES-GCM、HKDF、棘轮、X25519、canonical、去重、msgId。没有它 YEC 只剩名字 |
| 2 | `YecRuntime` | 30 个组件的唯一装载器与 `ready` 判定者；所有系统的出生点 |
| 3 | `YecStartupScheduler` + `YecFirstLaunchGate` | 2.0.8 后升级为心脏级：**决定进程活不活**。放行瞬间的投递方式直接决定 30~60s 是否被系统回收 |
| 4 | `YecExitContract` + `MainLooperGuard` + `YecGuard` | 禁止杀进程/清栈、绘制异常静默隔离、主线程消息循环兜底；决定"异常了会不会退出 App" |
| 5 | `Envelope` + `TransportHub` | 所有数据（消息/信令/控制报文/ACK）的唯一出入口 |
| 6 | `YecKeyVault` | 设备主密钥（Android Keystore RSA-2048），不可用时**拒绝降级**，是完整性与存储加密的根 |
| 7 | `YecTopic`/`YecStore`/`YecBus`/`YecDispatcher` | 架构总线：类型化 Topic、版本提交、事件宿主、帧预算 |
| 8 | `YecLifecycleContract` + `YecMetrics` | 回归护栏与可观测性：让"修过又复发"在编译前被发现 |

**依赖方向（谁调用谁）**：

```
RustCore(JNI) ← YecCipher ← YecCrypto / YecKeyVault / YecReplayWindow
                         ↑
YecRuntime 装载 → YecTopic/YecStore/YecBus/YecDispatcher/YecArch/YecIm
                → YecSend/MessageReliability/TransportHub/Envelope
                → YecMedia/YecTransfer/YecChatCard/YecScreenShare
                → YecDbGuard/YecDbChain/YecMetrics/YecLifecycleContract
YecStartupScheduler + YecFirstLaunchGate 控制「以上延后组件何时、以何种并发度装载」
YecExitContract / MainLooperGuard / YecGuard / StartupGuard 保护「以上全部不退出」
YuShield 只读以上结论，生成报告（不下命令、不改策略）
SelfCheckActivity / Yec.selfTest / yec_audit.py 只读以上状态做校验
```

**两条最能说明"谁干什么"的链路**：

- 发一条消息：`ChatActivity` → `YecSend.submit`（统一状态机）→ `Envelope.routed`（`YEC1:` 信封）→ `TransportHub.deliver`（入 `OfflineQueue` 在途台账）→ LAN/TCP/蓝牙通道 → 对端 `TransportHub.onRaw` → `Envelope.parse` → `MessageReliability.sendAck` → 发送方 `ackDone` 结束在途台账。全程 `YecIm` 强制信封、`YecReplayWindow` 防重放、`YecCrypto` 序号/域分离。
- 一次版本变更首启：`App` → `YecRuntime.init`（19 立即组件）→ `YecFirstLaunchGate`（20s 稳定期，11 延后组件挂起）→ 2s×15 探测 → `release()` → `installDeferred()` 按 2 个一组投 `YecStartupScheduler.SERIAL` 单线程队列（组间 2.5s）→ 环境扫描/行链/全库摘要/生产自检逐个完成 → `YU盾` 生成报告 → 自检页用 `contractTest()` 契约判据保持全绿。

---

## 1. 全景 7 层逐层详解

### 第 1 层 · 应用/UI 层
**是什么**：用户看得见摸得着的部分。
**有什么**：50+ Activity（登录/注册/主页/聊天/聊天信息/好友/朋友圈/钱包/收付款码/扫码/设置/安全中心/架构自检/YU盾/通话/屏幕共享等）、`UiKit`、`XmlUi`、`UiEngine`、`Icons`、`IconStamp`、`MediaPanel`、`ChatMenuPanel`、`ScreenShareActivity`、`YuShieldActivity`。
**干什么**：渲染界面、接收输入、把用户动作翻译成业务调用。
**为什么需要**：所有底层系统的价值最终要在这一层兑现。
**关键约束**：`UiKit.applyTextScale`/`IconStamp` 必须跳过 `EditText`，`UiEngine` 输入态暂停全树重扫，`YecUiContract` 统一动作色 —— 这三条是 1.0.40 打字/光标修复的核心，也是审计必查项。

### 第 2 层 · 业务与会话层
**是什么**：不带密码学、只管业务状态的一层。
**有什么**：`DataHub`、`ChatStore`、`TransferLedger`、`WalletStore`、`MessageCodec`、`SecureSession`、`YuegKeyExchange`、`SessionManager`、`ProfileStore`、`AppLock`、`WalletSecurity`、`ChatMenuPanel` 的动作逻辑。
**干什么**：消息读写、会话态、转账在途台账、钱包账单、显示名/备注、会话密钥导入、X25519 公私钥交换。
**为什么需要**：把"加密系统"和"聊天软件"解耦，密码学组件不关心业务表名。

### 第 3 层 · YEC 自研加密/架构系统
**是什么**：本工程的主体，`com.yuegchat.app.yec` 包（41 个类）+ 30 个装载组件。
**干什么**：见 §2、§3、§4。
**为什么需要**：这就是"自研"二字的落点 —— 从密码学原语到可靠投递到完整性防篡改到启动调度全部自己实现。

### 第 4 层 · YU盾 防护系统
**是什么**：`com.yuegchat.app.yushield` 4 个类，环境结论层。
**干什么**：读 YEC 的探测结论 → 加权评分 → 分 4 级 → 出 31 项报告 → 页面展示 → 给出建议。
**为什么需要**：YEC 负责"检测"，YU盾 负责"下结论并给人看"，两者分离（2.0.3 后版本联动、2.0.6 后双系统背书）。

### 第 5 层 · 传输与网络层
**是什么**：`com.yuegchat.app.net` 13 个类 + `nearby` 下的 `LanHub`/`BtHub`。
**干什么**：信封编码、统一收件、LAN/UDP/TCP/蓝牙通道、ACK/去重/离线补投、媒体二进制分块、账号↔地址解耦、心跳与水位。
**为什么需要**：无云服务、无中心服务器，全部靠点对点直连，这一层就是"网络"。

### 第 6 层 · 稳定性/完整性/护栏层
**是什么**：`core` 包里的契约类 + `yec` 包里的调度/指标/护栏类。
**干什么**：禁止强制退出、绘制异常静默隔离、首启分期串行化、高频路径禁重活、全库防篡改、指标留痕。
**为什么需要**：这一层是 2.0.x 主线的全部战场 —— 用户反复反馈的"闪退/异常飘红"都在这里修。

### 第 7 层 · 数据层 + Rust 原生内核
**是什么**：SQLite `yuegchat.db`（20+ 表）、20+ 份 `shared_prefs`、私有锚目录、加密媒体库；`libyuegchat_core.so` 4 个 ABI（arm64-v8a / armeabi-v7a / x86 / x86_64）。
**干什么**：持久化 + 密码学原语的 native 实现。
**为什么需要**：Java 层只调 `RustCore` 包装方法，不直接碰 JNI，so 加载失败时显式上报而不闪退。

---

## 2. 12 个自研系统总表逐项展开

| # | 系统 | 是什么 / 干什么 | 为什么存在 | 核心度 |
| --- | --- | --- | --- | --- |
| 1 | **YEC 自研加密/架构系统** | `yec` 包 41 类，30 个装载组件；密码学、总线、投递、完整性、启动分期、屏幕共享 | 工程主体，`YEC/2.0.8` | ★★★ |
| 2 | **YU盾 防护系统** | 4 类；设备环境/root 结论、风险 4 级、31 项报告、FLAG_SECURE/自动扫描偏好 | 把检测结果变成人能读的结论，`YUS/2.0.8` | ★★ |
| 3 | **退出硬契约体系** | `YecExitContract`/`YecExitGuard`/`YecGuard` + `App.uncaughtException`；`exit-contract/2.0.0` | 禁止 `killProcess`/`System.exit`/`CLEAR_TASK`，绘制崩溃静默隔离 | ★★★ |
| 4 | **首启分期体系** | `YecStartupScheduler`（`startup-scheduler/2.0.1`）+ `YecFirstLaunchGate`（`first-launch-gate/2.0.2`） | 版本变更首启识别、门控放行、2.0.8 串行调度 | ★★★ |
| 5 | **生命周期回归护栏** | `YecLifecycleContract`（`yec-lifecycle/2.0.8`）；HIGH_FREQUENCY 8 项 / HEAVY 12 项 | 静态审计逐方法体扫描高频路径重活，防"修好又回归" | ★★ |
| 6 | **本地库完整性** | `YecDbGuard`（`dbguard/1.0.57-critical`）+ `YecDbChain`（`yec-dbchain/2.0.6`） | 全库摘要双锚 + 逐行 HMAC 链，让 root 改库可见 | ★★ |
| 7 | **加密通话体系** | `voip` 8 类；信令/密钥/音频/视频/H264/质量协商 | 语音视频通话，端口 47836/47837 | ★★ |
| 8 | **真屏幕共享** | `YecScreenShare` + `screenshare` 2 类；`yec-screenshare/2.0.7` | 纠正"屏幕分享=视频通话"的语义错误，UDP 47838 | ★ |
| 9 | **Rust 原生内核** | `rust/` + `core/RustCore`；28 个包装方法 | 密码学原语、canonical、去重、路由、QR 解析、缓存 | ★★★ |
| 10 | **传输与可靠投递** | `net` 13 类；信封/通道/ACK/补投/媒体分块 | 无中心服务器的点对点通信 | ★★★ |
| 11 | **UI 契约** | `YecUiContract` + `MediaPanel` + `ChatMenuPanel` | 动作色 12 类、异常红同源、QQ/微信式面板 | ★ |
| 12 | **指标与自检** | `YecMetrics`/`Yec.selfTest`/`SelfCheckActivity`/`yec_audit.py` | 持久化指标、112 项自检口径、120 张卡片、180 项审计 | ★★ |

---

## 3. 30 个安装组件逐项详解

`YecRuntime.TOTAL_COMPONENTS = 30` 是唯一口径。`init()` 立即执行（前 19），`initDeferred()` 挂起到门控放行（后 11）。2.0.8 起后 11 项按 **2 个一组、组间 2.5s** 投 `SERIAL` 单线程队列。

### 3.1 立即安装 19 项（Application 启动期）

| # | 组件 | 是什么 | 干什么用 | 和谁配合 | 核心度 |
| --- | --- | --- | --- | --- | --- |
| 1 | `YecStartupScheduler` | 首启分期调度器 + 单线程串行执行器 | 识别版本变更首启；提供 `delayMs()`（6s/1.8s）、`phaseTwoDelayMs()`（2.5s）、`deferSerial()`/`serial()`；`SERIAL` 保证任一时刻最多一个重活 | 门控、`YecDbGuard`、`YecDbChain`、`YecRuntime.installDeferred` | ★★★ |
| 2 | `YecFirstLaunchGate` | 首启零负载门控 | 连续前台 ≥20s + 有过交互 + 无异常才 `allowBackgroundWork()`；2s 探测×15；`release()` 触发补装 | 调度器、平台兼容、崩溃日志 | ★★★ |
| 3 | `YecH264Codec` | H264 分片/重组器（`yec-h264/2.0.4`） | 把编码后的 NAL 分片加序号封装、对端 `Reassembler` 重组，配合硬件 AVC | `VoipVideoEngine` | ★★ |
| 4 | `VoipCallKey` | 通话密钥三级兜底（`voip-call-key/2.0.5`） | X25519 协商 → 已导入会话密钥 → 信令携带，保证两端同源；无密钥绝不发明文 | `VoipManager`、`SecureSession` | ★★ |
| 5 | `YecLifecycleContract` | 高频路径重活护栏 | 定义 HIGH_FREQUENCY/HEAVY 名单、`note()`/`noteBurst()` 留痕、`isHighFrequency()`；审计据此逐方法体扫描 | 聊天页、通话页、调度器 | ★★ |
| 6 | `YecMetrics` | 持久化指标中心（`yec_metrics_v1`） | 18+ 类计数：事件/异常隔离/守卫拦截/阻止意外退出/安装失败/静默兜底/生产自检/媒体/传输/发送/密钥库/Rust/环境/完整性违规；按 `Yec.VERSION` 分区，升级清零失败类 | 所有组件调用它留痕 | ★★ |
| 7 | `YecGuard` | 安全回退/恢复与退出意图留痕 | `safeBack`、`recoverIfForeground`、`noteExitAttempt`；不杀进程 | `MainLooperGuard`、`Router` | ★★★ |
| 8 | `YecStore` | 类型化 Topic 版本总线 | `commit`/`commitCritical`/`commitQuiet` 写后异步触发 `YecDbGuard` 重基线 | `YecTopic`、`YecDbGuard` | ★★ |
| 9 | `YecBus` | 宿主事件总线 | `BaseActivity` 实现 `YecBus.Host`，页面间事件解耦 | 全部 Activity | ★★ |
| 10 | `YecDispatcher` | 帧预算调度器 | 3 任务/16ms 预算，输入态冻结，滑动松手 260ms 解冻、纯点击 0ms 解冻 | `UiEngine`、`YecIm` | ★★ |
| 11 | `YecReplayWindow` | 64 位滑动防重放窗口 | 同方向重放拦截、乱序窗口接受、窗口外序号拒绝、持久化 | `YecCipher`、`Envelope` | ★★★ |
| 12 | `YecArch` | 架构流水线版本号 | 登记架构版本与 Topic 清单，供自检/报告引用 | `YecTopic` | ★ |
| 13 | `YecIm` | IM 强制信封层 | `YEC1:` 信封识别、IM 强制加密默认开启、身份解析失败不降级账号指纹 | `Envelope`、`YecDiscovery` | ★★★ |
| 14 | `YecDiscovery` | 近场发现与身份解析 | 账号↔地址发现、近场序号、不可信隔离不派生报文 | `PeerDirectory`、`YecCrypto` | ★★ |
| 15 | `YecCrypto` | 密码学状态机 | 近场序号持久化、棘轮链、用途/epoch 域分离派生、身份水位 | `YecCipher`、`RustCore` | ★★★ |
| 16 | `YecMedia` | 媒体管线 | 媒体信封（64KB 分块）、图片 20MB/视频 200MB/文件 100MB 限额、加密索引（上限 500）、canonical 篡改拒绝 | `YecTransfer`、`FileProvider` | ★★ |
| 17 | `YecSend` | 统一发送状态机 | 提交/送达/失败三态、ACK 回写、不再"落库即假标已发送" | `MessageReliability`、`DeliveryTracker` | ★★★ |
| 18 | `YecKeyVault` | 设备主密钥库 | Android Keystore RSA-2048 生成、明文 SP 迁移后删除、`vaultSeal`/`vaultOpen`；不可用拒绝降级 | `YecCipher`、`YecDbGuard` 快照 | ★★★ |
| 19 | `YecProfileCard` | 资料卡与头像同步 | 10 分钟节流附带到出站信封、头像跨设备同步、控制报文占位 | `TransportHub.deliver` | ★ |

### 3.2 延后补装 11 项（门控放行后串行分批）

| # | 组件 | 是什么 | 干什么用 | 和谁配合 | 核心度 |
| --- | --- | --- | --- | --- | --- |
| 20 | `YecDeviceEnv` | 设备与环境探测 | 采集 brand/model/abi/sdk/内存/密度；`detectEnvironment` 扫 root 痕迹/挂载表/进程映射；生成设备指纹；风险三级；2.0.8 分出 `contractTest()` | `YecRootProbe`、`YecKernelProbe`、`YuShield` | ★★ |
| 21 | `YecBackend` | 后端接口预留（`YEC-BACKEND-RESERVED/1`） | 只定义接口与自检，**未启用**；无云服务 | `YecBackendApi` | ★ |
| 22 | `YecRootProbe` | 深度 root 探测（`root-probe/1.0.58`） | 已提权/已注入强证据、root 管理器黄色预警、组合证据越狱模式、规则版本 | `YecDeviceEnv`、`YuShieldPolicy` | ★★ |
| 23 | `YecDbChain` | 逐行 HMAC 行链（`yec-dbchain/2.0.6`） | 6 表逐行链 + 8 份 SP 行链；只容忍合法追加；撤回/删除/清空由 `noteWrite()` 开 4s 窗口；违规记 `integrityViolation()` | `YecMetrics`、`YecDbGuard` | ★★ |
| 24 | `YecScreenShare` | 屏幕共享第 30 组件 | `YECSS:START/ACCEPT/STOP` 信令、帧密钥派生、逐帧 `sealFrame/openFrame`、端口 47838、状态计数 | `ScreenShareService`、`TransportHub` | ★ |
| 25 | `YecDbGuard` | 全库完整性守卫 | 14 表逐行摘要 + 6 份 SP + 媒体索引 + db 文件 SHA256；Keystore 主密钥 HMAC 签名，prefs+私有锚双份；VOLATILE 高频作用域登记、可信快照复原/拦截/追溯历史、用户重基线 | `YecKeyVault`、`YecStore`、`YuShield` | ★★ |
| 26 | `YecDeviceShare` | 对端设备环境共享 | 全自动发出/接收对端环境结论（`YECD1:`），高危提醒；不落气泡不弹通知 | `TransportHub`、`YuShield` | ★ |
| 27 | `YecPlatformCompat` | 高版本平台兼容 | Android 15+/17 兼容、退出原因诊断（`REASON_PACKAGE_UPDATED=16`、`REASON_PACKAGE_STATE_CHANGE=15`）、16KB ELF 对齐双保险 | 门控、`YecExitContract` | ★★ |
| 28 | `YuShield` | YU盾 报告生成 | 评分、31 项报告、版本一致性、自检 | `YuShieldPolicy`、`YuShieldReport` | ★★ |
| 29 | `YecStartupReport` | 首启分期结论收口 | 检查 `YecStartupScheduler.status()` 含 `startup-scheduler`，异常则 `guarded()` 留痕 | 调度器 | ★ |
| 30 | `YecProductionCheck` | 生产轻量自检 | 只验常量/组件/持久化状态（含 `YecDeviceEnv.contractTest()`），**不跑 192 例模糊测试**，结果记 `YecMetrics.productionResult` | 全部组件 | ★★ |

---

## 4. 11 个 YEC 子系统逐项详解

### ① 密码学与密钥 ★★★
**包含**：`YecCipher`（`YEC/1.0.36`）、`YecCrypto`、`YecKeyVault`、`YecReplayWindow`、`YecH264Codec`、`RustCore`、`SecureSession`、`YuegKeyExchange`。
**干什么**：
- KAT 三项：HKDF-SHA256 固定向量、棘轮一步向量、初始棘轮链向量
- 信封前缀：`YEC1:`、`YEC1V:`（保险库）、`YEC1I:`（身份）、`YEC1N:`（近场）、`SECURE2:`/`SECURE3:`/`YG2:`
- 常量：HEAD_LEN 55 / AAD_HEAD 51 / SALT 16 / IV 12 / TAG 16 / 重放宽度 64 / WINDOW_MS 300000 / NEAR_WINDOW_MS 30000 / EXPIRE 90000
- 域分离：用途（PURPOSE_MSG、PURPOSE_RATCHET 等）/ epoch / canonical(from,to)；消息、视频、屏幕共享各自独立
- 主密钥不可用时**拒绝降级**（不发明文）
**为什么需要**：这是"加密系统"四个字的全部实质内容，其他 10 个子系统都是在保护或使用它。

### ② 架构总线 ★★
**包含**：`YecTopic`（24 个唯一 key，`SECURE_LOCAL` 独立）、`YecStore`、`YecBus`、`YecDispatcher`、`YecArch`、`YecIm`、`YecDiscovery`、`YecConstants`。
**干什么**：类型化 Topic 登记 ≥20；帧预算 3 任务/16ms；`MAX_NODES=1600`、`SCAN_THROTTLE_MS=220`；写操作走 `commit` 系列并联动重基线；输入保护三条（EditText 跳过标准化/缩放、输入态暂停全树重扫、点击立即解冻）。
**为什么需要**：让 30 个组件不互相直接调用，靠总线与 Topic 解耦；也是自检能"数出"组件健康状态的基础。

### ③ 可靠投递 ★★★
**包含**：`YecSend`、`MessageReliability`、`MessageReceiptLog`、`OfflineQueue`、`TransportHub`、`YecTransfer`、`DeliveryTracker`、`Handshake`、`RelayRouter`、`PeerDirectory`、`ProtocolPolicy`。
**干什么**：统一发送状态机 + ACK 多通道回执 + 待重发台账；跨重启收件去重、收到重复投递也回 ACK；上线同步握手与定向补投；好友请求可靠投递；媒体分块 MAC 域分离与序号绑定；`HEARTBEAT_BACKGROUND_MS=45000`。
**为什么需要**：UDP 广播"写成功"不等于送达，无中心服务器时这一层就是消息不丢的唯一保障。

### ④ 媒体与卡片 ★
**包含**：`YecMedia`、`YecChatCard`、`YecClaimReceipt`、`YecLocation`、`YecProfileCard`、`YecDisplayName`。
**干什么**：媒体信封 64KB 分块、限额、加密索引；会话内红包/转账卡片 canonical 校验、收款码方向修正（收款码=我收钱 / 付款码=我付钱）；真实位置 GPS/网络/被动最近定位 + 无定位如实回退近场地址并标注非 GPS、geo 打开系统地图；拍摄 `EXTRA_OUTPUT + FileProvider`；全局显示名与备注闭环。
**为什么需要**：把聊天里的"非文字内容"全部收敛到同一套加密与台账契约。

### ⑤ 完整性防篡改 ★★
**包含**：`YecDbGuard`、`YecDbChain`、`YecMetrics.integrityViolation()`。
**干什么**：YecDbGuard 管"整库摘要"（双锚 + 快照复原 + 追溯历史），YecDbChain 管"逐行链"（6 表 + 8 份 SP，能定位到具体作用域）；两者结果都进 YU盾 报告；违规独立计数，不冒充安装失败。
**为什么需要**：root 环境下本地库可被静默改写，这是 1.0.54 / 2.0.6 两轮补的缺口，也是 YU盾「本地库完整性」报告项的数据源。

### ⑥ 设备与环境 ★★
**包含**：`YecDeviceEnv`、`YecRootProbe`、`YecKernelProbe`（`kernel-probe/1.0.58`）、`YecDeviceShare`、`YecPlatformCompat`。
**干什么**：风险三级 `RISK_NONE/NOTICE/HIGH`；黄色预警（管理器/残留痕迹≠已提权）；内核驱动面与瞬时 root 识别；对端环境共享；退出原因诊断。2.0.8 新增 `contractTest()` 把契约与扫描时序解耦。
**为什么需要**：YU盾 的 31 项结论全部来自这里；也是你截图里「黄色预警 · 可能有 root 环境」的来源。

### ⑦ 启动分期与退出防护 ★★★
**包含**：`YecStartupScheduler`、`YecFirstLaunchGate`、`YecProductionCheck`、`YecExitContract`、`YecExitGuard`、`YecGuard`、`MainLooperGuard`、`StartupGuard`、`CrashLog`、`BitmapGuard`、`FrameGuard`、`App.uncaughtException`。
**干什么**：
- 禁止 `Process.killProcess` / `System.exit` / `finishAffinity` / `FLAG_ACTIVITY_CLEAR_TASK` 实际调用（全源码扫描）
- 绘制/渲染期异常静默隔离、嵌套 Looper 自动重武装、60s 内 3 次崩溃循环不自动重启
- 启动看门狗 1.5s 心跳 / 4s 阻塞判定 / 安全模式
- 2.0.8：延迟投递 + 单线程串行队列，根治放行瞬间无界 IO 池风暴
**为什么需要**：**2.0.x 整条主线的战场**，你连续几轮反馈的"闪退/退出 App"都在这一子系统修复。

### ⑧ 生命周期回归护栏 ★★
**包含**：`YecLifecycleContract` + `tools/yec_audit.py` 的方法体扫描。
**干什么**：`HIGH_FREQUENCY` 8 项（onTick、renderDiag、onState、loadMessages、refresh、surfaceCreated、onResume、onDraw）；`HEAVY` 12 项（configure、start、release、MediaCodec、getWritableDatabase、getReadableDatabase、rebaseline、new Thread、createDecoderByType、createByCodecName、decodeForChat、new SimpleDateFormat）；`noteBurst` 记录串行投递数。
**为什么需要**：每一版"修过了又复发"都是因为重活悄悄回到高频路径；现在编译前就拦。

### ⑨ 通话体系 ★★
**包含**：`VoipSignaling`、`VoipManager`、`VoipCallKey`、`VoipAudioEngine`、`VoipVideoEngine`、`VoipVideoPreview`、`VoipControl`、`VoipCallActivity`。
**干什么**：信令 INVITE/ACCEPT/… 走 `YUEGVOIP1:`；端口 47836 音频 / 47837 视频；密钥三级同源兜底；音视频帧始终 AES-256-GCM；四档降噪、软件 NLMS 回声消除 + 残余 NLP、自适应抖动、播放节奏去双重等待；画质 4 档、H264/JPEG 能力协商、硬件 AVC、NV21→NV12、NAL 分片；`RING_TIMEOUT_MS=30000`。
**为什么需要**：真 VoIP 通话，与屏幕共享彻底分离（2.0.7 纠正语义）。

### ⑩ 真屏幕共享 ★
**包含**：`YecScreenShare`、`ScreenShareService`、`ScreenShareActivity`。
**干什么**：`MediaProjection` 授权 → `foregroundServiceType=mediaProjection` 前台服务 → `VirtualDisplay + ImageReader` 采集整屏（不开摄像头）→ 720p/8fps → JPEG → AES-256-GCM 逐帧认证（域分离 `yec-screen-share`、magic+seq AAD、64 位序号窗口）→ UDP 47838；`YECSS:` 控制报文不落库；观看端 inBitmap 双缓冲。
**为什么需要**：回答你那句「屏幕分享是共享屏幕，不是视频通话」。

### ⑪ UI 契约 ★
**包含**：`YecUiContract`、`MediaPanel`、`ChatMenuPanel`、`UiKit`/`XmlUi`/`UiEngine`/`IconStamp`/`Icons`。
**干什么**：动作色 12 类；异常红 `0xFFFF3C4D` 与 YU盾 高危色同源；加号面板 4×4 16 格 + 分页点；长按网格 3×4 12 项（转发/收藏/引用/删除/多选/复制/撤回/表情回应/提醒/连续朗读/截图/取消）。
**为什么需要**：统一视觉语义，让"通过绿/异常红"在自检页、YU盾、面板上一致。

---

## 5. YU盾 4 类逐项详解

| 类 | 是什么 | 干什么用 | 核心度 |
| --- | --- | --- | --- |
| `YuShield` | 单例扫描/评分/报告引擎，`YUS/2.0.8` | `scan()`（触发 `YecRootProbe.rescan`）与 `scanCached()`（只重算不重探测，杜绝递归）；汇总 31 个 `Item` 加权得 `score()`/`level()`；`refreshReport()`、`guard(Activity)`、`status()`、`selfTest()`、`versionConsistent()`；输出 `report()`/`json()` | ★★ |
| `YuShieldPolicy` | 纯策略常量与判定 | 权重 `W_ROOT=40 / W_CRYPTO=30 / W_TAMPER=25 / W_DEBUG=12 / W_WARN=10 / W_NOTICE=5 / W_BACKEND=0`；4 级 `LEVEL_SAFE/NOTICE/ABNORMAL/HIGH`；`levelOf(score)` 阈值 15/40/70；`levelColor` 与 `YecUiContract` 同源；黄色预警固定文案与 `WARN_COLOR=0xFFFFD54F`；`FLAG_SECURE`、自动扫描偏好、`advice(action, level)` | ★★ |
| `YuShieldReport` | 报告数据结构与序列化 | 内部 `Item{name, detail, weight, abnormal}`；`text(score, level, items, yecStatus)` 生成可读报告、`json(...)` 生成结构化报告 | ★ |
| `YuShieldActivity` | 报告展示页 | 展示评分/等级/31 项明细、手动检测、FLAG_SECURE/自动扫描开关、建议文案 | ★ |

**评分口径的关键修正**（1.0.56）：装了 root 管理器 ≠ 已提权，只给黄色预警（权重 10，不计入异常）；只有"已提权/已注入"强证据才判高危并加 `W_ROOT + W_TAMPER`，避免提示项把高危稀释成"注意"。

---

## 6. Rust 原生内核逐项

**是什么**：`rust/` 编译出 `libyuegchat_core.so`，4 个 ABI 入包（16KB ELF 对齐 + `useLegacyPackaging` 双保险）；`core/RustCore` 是唯一 Java 包装门面。
**干什么**：`available()`/`coreCheck()`/`version()`（加载态）+ `sha256Hex`、`hmacHex`、`pbkdf2Hex`、`hkdfHex`、`ctEq`（常量时间比较）、`ratchet`、`canonical(a,b)`、`x25519Public`/`x25519Shared`、`newMsgId`/`dedupe`、`sealCheck`/`sealRejected`、`routeId`、`score`/`cachePut`/`cacheGet`/`cacheSize`、`recordDelivery`/`deliverySummary`、`qrParse`、`accent`。
**为什么需要**：把密码学原语、去重、canonical 这些"不能写错"的部分放 native 层；Java 只调包装方法，so 加载/ABI 异常时 `rustLoadFailure()` 显式上报，不闪退、不静默降级发明文。
**核心度**：★★★。

---

## 7. 传输/网络层逐类

| 类 | 干什么用 |
| --- | --- |
| `Envelope` | `YEC1:` 信封编码/解析、`routed`、`peerAnnounce`、msgId、seq、目标过滤 |
| `TransportHub` | **统一收件入口** `onRaw`；VoIP 信令 / `YECSS:` / `YECD1:` / 领取回执等控制报文分流，不落聊天库；`deliver` 出站统一入在途台账；`isControl()` 13 类前缀白名单 |
| `LocalNetworkServer` | 本机 HTTP / TCP 服务（`HTTP_PORT` / `TCP_PORT`） |
| `LocalNetworkClient` | 出站 HTTP/TCP 客户端 |
| `LanHub` | LAN UDP 广播、自描述 peer 公告、地址快照 |
| `BtHub` | 蓝牙通道服务端 |
| `PeerDirectory` | 账号↔地址解耦、地址迁移后触发离线补发 |
| `ProtocolPolicy` | 序号水位 gap 观测、后台心跳 45s、前后台标记 |
| `OfflineQueue` | 密文存储待投递信封、上线补投 |
| `MessageReceiptLog` | 跨重启收件去重、待重发 ACK 台账、独立随机域自检幂等 |
| `MessageReliability` | 位于 `yec` 包但是投递门面：`sendAck`、`replayAcks`、`sync`（上线握手）、`retry` |
| `YecTransfer` | 媒体二进制端点、`hostFor` 地址解析、分块推送/拉取/去重、端点记忆 |
| `DeliveryTracker` | 投递结果与延迟观测 |
| `Handshake` | 握手/SAS 绑定交换公钥指纹 |
| `CloudSync` / `RelayRouter` | 云同步状态与中继路由 |
| `MediaViewerActivity` 等 | 不在本层，属 UI |

---

## 8. 数据层逐项

**SQLite `yuegchat.db` 20+ 表**：`messages`、`users`、`friends`、`moments`、`verify_codes`、`moment_comments`、`moment_likes`、`chat_groups`、`group_members`、`group_messages`、`topics`、`file_records`、`wallet_accounts`、`wallet_bills`、`member_state`、`member_orders`、`message_meta`、`message_status`、`chat_settings`、`cloud_sync_state`。
- 其中纳入 `YecDbGuard` 全库摘要的 14 张关键表，纳入 `YecDbChain` 逐行链的 6 张：`messages / users / friends / wallet_accounts / wallet_bills / message_meta`。

**shared_prefs（20+ 份，纳入校验的 8 份）**：`yec_transfer_ledger_v1`、`yueg_offline_queue`、`yec_msg_receipt_v1`、`yec_keyvault_v1`、`yuegchat_chat_info`、`yec_media_index_v1`、`yuegchat_favs`，加上 `yec_db_guard`、`yec_db_chain` 两份基线自身；其他还有 `yec_metrics_v1`、`yec_startup_v1`、`yec_first_launch_gate`、`yueg_transport`、`yushield_v1`、`yuegchat_startup`、`yuegchat_crash`、`yec_near_seq_v1` 等。
**私有锚与快照**：`files/yec_guard/anchor`、`chain.anchor`、`snapshot.vault`（`YecKeyVault.master` 加密）。
**媒体库**：加密分块 + `MEDIA_INDEX_MAX=500` 的媒体索引。
**核心度**：★★（不是心脏，但 `YecKeyVault` 是它的信任根）。

---

## 9. 自检与 180 项审计逐项

### 9.1 三层校验
- `Yec.selfTest()`：**112 项口径**（`ok(r, ...)` 82 处 + 独立随机域幂等复跑等），密码学 KAT + 192 例信封面模糊测试 + 架构/IM/发现/组件联动 + 不退出契约
- `SelfCheckActivity`：**120 张检查卡片**，通过绿/异常红与 YU盾 同源；2.0.8 起首启即用 `contractTest()` 契约判据保持全绿
- `tools/yec_audit.py`：**180 项静态审计**，31 个分组

### 9.2 审计 31 个分组（按编号）
1 强制退出调用；2 YecTopic Holder 初始化顺序；3 topic key 唯一（24/24）；4 输入框保护；5 关键修复判据；6 1.0.41 静态主题/退出/聊天输入；7 1.0.42 媒体管线与 YEC 契约；8 1.0.43 发送系统；9 1.0.44 加密系统加固（P0 静态扫描）；10 1.0.45 真机异常修复；11 1.0.46/1.0.47 真机反馈 + 后端预留/YU盾/收付款码/头像/音质；12 1.0.48 通话收尾/蓝牙/就绪可观测；13 1.0.49 升级异常/深度 root/在途台账/软件回声消除；14 1.0.50 JSON 转义/ACK 台账/三系统门面；15 1.0.51 上线握手/ACK 多通道/网格面板/聊天信息页；16 1.0.52 自检幂等/状态色/UI 契约/真 VoIP；17 1.0.53 通话形态/备注/卡片/位置/拍摄；18 1.0.54 真实视频面/环境共享/本地库校验/高版本兼容；19 1.0.55 崩溃修复/自动共享/深度 root/复原拦截/心跳；20 1.0.56 黄色预警/退出防护/两系统契约；21 1.0.57 自检异常/组合证据/音频降噪/领取回执/沉浸式通话；22 1.0.58 位图守卫/内核驱动面；23 2.0.0 退出硬契约/绘制静默隔离/永不裸奔；24 2.0.1 版本首启分期；25 2.0.2 更新收尾/零负载门控/时间线；26 2.0.3 自检异常根治/画质分档/音频前处理；27 2.0.4 画质协商/H264/音频根治/恢复启动/聊天多选；28 2.0.5 通话密钥/自发自收防护/时间线白名单/长时运行防护；29 2.0.6 组件契约统一/生命周期护栏/行链防篡改/聊天 UI；30 2.0.7 异常收敛/闪退根治/真屏幕共享/两系统加强；**31 2.0.8 首启分期串行化/判据解耦/30~60s 退出根治（5 项）**。

### 9.3 CI 层
`.github/workflows/build.yml` 编译后做 dex 断言：版本字符串、类条目数（954）、中文文案、4 ABI so、FileProvider、包可见性、外发常量残留 0；失败则回写失败日志到仓库。

---

## 10. 版本演进：每一阶段解决什么现象

| 阶段 | 干了什么 | 解决的现象 |
| --- | --- | --- |
| 1.0.36~1.0.40 | 密码学底座、KAT、类型化 Topic、近场持久化、生产轻量自检 | 从"能聊"到"有自研底座" |
| 1.0.41~1.0.48 | 打字/光标修复、媒体管线、发送状态机、Keystore 主密钥、可靠投递、YU盾 落地 | 输入框吞字、落库假标已发送、明文主密钥 |
| 1.0.49~1.0.53 | 深度 root、ACK 台账、上线握手、QQ/微信 网格、真 VoIP、会话能力闭环 | 升级显示异常、消息丢失、通话是假页面 |
| 1.0.54 | 真实加密视频面、对端环境共享、本地库纳入校验、16KB 对齐 | 假视频面、高版本安装失败 |
| 1.0.55~1.0.58 | 快照复原/拦截/追溯、LKM/越狱探测、NLMS 回声、位图生命周期守卫、瞬时 root | recycled bitmap 绘制崩溃、回声、root 漏检 |
| 2.0.0 | 退出硬契约、绘制崩溃静默隔离、禁止强制退出 | "点某个功能突然退出" |
| 2.0.1 | 版本首启分期、主线程大事务剥离 | "装新版打开过一会退出、再开就好" |
| 2.0.2 | 系统包更新收尾识别、零负载门控、时间线留痕 | 更新收尾窗口被系统杀 |
| 2.0.3 | 自检异常根治、版本去硬编码、画质分档/四档降噪 | 升级后自检项误报异常 |
| 2.0.4 | H264 编码面、抖动根治、恢复启动、聊天多选 | 无声/卡顿/画质、更新收尾恢复启动 |
| 2.0.5 | 通话密钥三级兜底、自发自收防护、长时运行防护 | 通话无声、时间线膨胀 |
| 2.0.6 | 组件总数契约统一、生命周期护栏、行链防篡改、QQ 式长按菜单 | 每秒重建 MediaCodec 回归、root 静默改库 |
| 2.0.7 | 面板契约常量化、完整性违规独立指标、聊天页 3 秒轮询 IO 解耦、真屏幕共享 | 图一~图四 6 项异常、久挂退出、"屏幕分享变视频通话" |
| **2.0.8** | **首启分期真正生效 + 单线程串行队列、判据与扫描时序解耦、两系统联动** | **30~60s 闪退、首启自检飘红、重开才全绿** |

**演进规律**：1.0.x 在加能力与修单点 bug；2.0.x 全部在治**"进程会不会活下来"**——从禁止杀进程、剥离大事务、门控、护栏，到最终的**投递并发度治理**。

---

## 11. 边界（明确没做什么）

- 完整性行链/全库摘要是**启发式防篡改**：让 root 改库可见，进程注入能力的 root 仍可运行时绕过
- 屏幕共享/通话为 LAN 直连 UDP，**无中转、无跨网穿透、无 TURN**；观看端需同局域网且能派生同一帧密钥
- MediaProjection 每次会话需用户显式授权，**不做静默提权、不利用漏洞**
- H264 编码面是硬件 AVC + 加密分片，非完整编码器实现
- `YecBackend` 仅接口预留，未启用；**无云服务、无中心账号体系**
- 串行化把延后补装拉长到首启后约 20~40 秒逐步完成，是**有意的削峰**，期间功能逐步可用但不以退出进程为代价
- 未做真机双机联调；验证依赖 CI 编译、180 项静态审计、dex 断言与真机截图反馈

---

## 附：2.0.9 逐项增补

### 新增 2 类（design 包）逐项
| 类 | 是什么 | 干什么用 | 和谁配合 | 核心度 |
| --- | --- | --- | --- | --- |
| `DesignTokens` | 语义令牌表（`yuegchat-design/2.0.9`） | 把 60+ 裸色值收口成 BG/SURFACE/TEXT/ACCENT/SUCCESS/WARNING/DANGER 等 12 类语义色 + 间距/圆角/字号/动效；`syncFromSystems()` 从两系统权威色源刷新 | `YecUiContract`、`YuShieldPolicy`、`UiKit` 主题 | ★★ |
| `DesignSystem` | 主题引擎 + 语义组件工厂（`yuegchat-ui-arch/2.0.9`） | `apply()` 统一沉浸/主题/字号；`screen()` 建带 `statusLine` 的语义屏幕；`card`/`statusPill`/`primaryButton`/`row` 统一圆角内距；创建时 `noteAction("ui.screen")` 留痕 | `DesignTokens`、`YecUiContract`、`ScreenShareActivity`、`SelfCheckActivity` | ★★ |

### 屏幕共享 3 类升级（原 ★ → ★★）
- `YecScreenShare`（`yec-screenshare/2.0.9`）：新增 `fragment`/`onFragment` 分片协议、
  `diagnosis()` 全链路诊断、`noteService/noteError/noteAudio` 状态回写、全局熵源、
  `VOICE_PORT=47839`、`FRAG_PAYLOAD=1100`、`MAX_FRAME=512000`
- `ScreenShareService`：`ACTION_PREPARE`（前台 Activity 启动 FGS）→
  `ACTION_SESSION`（送对端地址后采集）两段式；复用 `jpegOut`/`reusablePacket`；
  宽高取偶与 0 值兜底；`running` 先置位避免丢首帧
- **`ScreenShareAudio`（新增第 4 类）**：独立双向伴随语音，16kHz/PCM20ms/GCM 域分离
  `screen-voice`，端口 47839，`toggleMute()`；共享方与观看方都启动，实现"看屏幕+说话"
- `ScreenShareActivity`：接入 `DesignSystem`，观看端 `onFragment` 重组、实时显示
  `diagnosis()` + `ScreenShareAudio.status()`，静音按钮

### 闪退治理落到哪几个组件
`ChatActivity`（`POLL_MS=5000`、`startPolling/stopPolling`、`mix/mixStr` 滚动摘要、
零 `sig.append`）、`YecLifecycleContract`（`yec-lifecycle/2.0.9`）、
`ScreenShareService`（复用缓冲/熵源）、`ScreenShareActivity`（inBitmap 双缓冲）。

### 两系统联动新增
`YU盾` 报告 33 项，新增「YEC UI 架构与设计系统联动」「YEC 屏幕共享与伴随语音」；
`YecUiContract` 新增 `designVersion()`/`semantic()`；`Yec` 自检 84 项（+2）、
自检页 123 张卡片（+3）、审计 184 项（+4，第 32 组）。

### 边界补充
分片不重传（丢片即丢帧，下一帧 8fps 补上，无 FEC/ARQ）；伴随语音无 AEC/NLMS 前处理；
UI 架构为渐进接管（核心页面已切换，其余仍走 `UiKit` 但语义色已由令牌统一）。

---

## 附：2.0.10 逐项增补

### 第 31 组件 `YecAutoDetect` ★★
**是什么**：局域网/蓝牙通信自动检测与自动拉起（`yec-autodetect/2.0.10`）。
**干什么**：门控放行后由串行队列自动执行一次，检测 Wi-Fi/IPv4/蓝牙开关与授权，
按结果拉起 `LanHub`(47831)、`LocalNetworkServer`(47832/47833)、`BtHub`；
`detect()` 可重复复检且幂等，`snapshot()` 输出结构化结论。
**和谁配合**：`YecStartupScheduler`（串行）、`YecRuntime`（延后安装）、
`YecMetrics`（留痕）、`YuShield`（报告项）、`SelfCheckActivity`/`DesignShowcaseActivity`（复检入口）。
**为什么需要**：用户要求「打开 app 自动检测运行」，旧行为靠页面手动点。

### 新增 2 类（design 包）逐项
| 类 | 是什么 | 干什么用 | 核心度 |
| --- | --- | --- | --- |
| `UiV2` | 完整 UI 体系（`yuegchat-ui-v2/2.0.10`） | 主题三态 + 10 类语义组件 + `shell()` 页面外壳 + `applyGlobal()` 全局接入；色源由两系统覆盖 | ★★ |
| `DesignShowcaseActivity` | 全新 UI 可视化验收页 | 用全套组件搭出完整界面，含主题切换、自动检测复检、进入架构自检 | ★ |

### 屏幕共享 3 类升级要点
- `YecScreenShare`：`MAX_FPS=12`、`STALE_LIMIT=24`、`frameHash()`、
  `noteChanged()`/`noteStaleRebuild()`、诊断含「画面变化/冻结重建」
- `ScreenShareService`：`createDisplay()` 真实屏幕尺寸、`rebuildDisplay(boolean)`、
  `startWatchdog()`（2s 检查 4s 无帧）、`captureHandler` 复用采集线程；限 12 次重建
- `ScreenShareActivity`：`AtomicBoolean renderPending` 去抖、`pendingBitmap` 最新帧、
  `startDiagTick()` 1s 降频且文本变化才 setText、位图 `free` 归还池、
  屏高 62% 画面区 + 全屏切换

### 版本与数字
`YEC/2.0.10`、`YUS/2.0.10`、`yec-lifecycle/2.0.10`、
`yec-screenshare/2.0.10`、`yec-autodetect/2.0.10`、`yuegchat-ui-v2/2.0.10`；
组件 31、YU盾 报告 35 项、自检页 126 卡片、YEC 自检 87 项、审计 189 项（33 组）。

### 边界补充
冻结重建为检测式自愈（ROM 停投屏后约 2s 内重建，期间可能短重复上一帧）；
自动检测不申请新权限（缺 `BLUETOOTH_CONNECT` 只如实显示）；UI 架构渐进接管。

---

## 附：2.0.11 逐项增补

### 第 32/33 组件
| 组件 | 是什么 / 干什么 | 配合 | 核心度 |
| --- | --- | --- | --- |
| `YecIntegrityV3` | 8192B 块对齐 SHA-256 摘要链、10 类用途域契约、failClosed()（Keystore/行链/Rust 内核任一不可用即关闸）、projectionSignal() 读投影会话态 | `YecKeyVault`、`YecDbChain`、`YecMetrics`、`YuShield` 报告 | ★★ |
| `YecSocialHub` | 5 组功能矩阵（消息/通讯录/发现/支付/系统），只返回 `Router.route` 真实存在的入口；封装 ChatStore 置顶/免打扰、未读汇总、会话搜索 | `Router`、`ChatStore`、`SocialHubActivity` | ★★ |

### 新增类逐项
| 类 | 是什么 | 干什么用 | 核心度 |
| --- | --- | --- | --- |
| `YecScreenShareOverlay` | 悬浮小窗（`yec-overlay/2.0.11`） | TYPE_APPLICATION_OVERLAY 胶囊，点击回共享界面/可拖动；canDraw/openSettings/backIntent/attach/detach；未授权通知栏降级 | ★★ |
| `UiV3` | 全新设计语言 V3 | 覆写 UiKit 可变色板全局焕新 + 分段列表/8dp 卡片/编辑式排版/5 档形状；6 个 GitHub 开源参考 | ★★ |
| `SocialHubActivity` | 功能中枢页 | V3 分段列表渲染全部真实路由 + 画质切换/悬浮窗授权/自检入口 | ★ |

### 开源参考与借鉴点（不引入依赖、不复制代码）
Material 3 Expressive（35 形状/情感化动效）、FormaUI（8dp 圆角/编辑式排版）、
Compose-Settings（分段列表）、ComposeCookBook（组件分类）、fluentui-android（高对比）、
EzChat/HTQ_QQ/EasyChat/SHChatMessageUI（QQ 微信式 IM 界面）、
SQLCipher v5（AES-256-GCM/8192B 页）、libsodium（域分离）、
TianshangGuard（fail-closed/API34+ 投影信号）、AESJniEncrypt（拒绝降级）、
Lumen（丢弃陈旧帧/硬编）、LAN-Meeting（悬浮小窗/按需观看）、Echoshare（心跳恢复）、
OpenCSS/Piik（LAN 直连信令）。

### 保持无闪退的边界
新增组件走 `initDeferred` 串行队列、init 只读契约；悬浮窗静态文案零逐帧刷新；
画质档只改 volatile 参数；采集宽度下次会话生效以避免运行中重建链路。
不动首启门控/低分配轮询/观看端渲染去抖/退出硬契约。

### 数字
YEC/YU盾 2.0.11、`yec-screenshare/2.0.11`、`yec-overlay/2.0.11`、
`yec-integrity-v3/2.0.11`、`yec-social-hub/2.0.11`、`yuegchat-ui-v3/2.0.11`；
组件 33、YU盾 报告 37 项、自检页 130 卡片、YEC 自检 90 项、审计 195 项（34 组）。

---

## 附：2.0.12 逐项增补

### 第 34/35 组件
| 组件 | 是什么 / 干什么 | 配合 | 核心度 |
| --- | --- | --- | --- |
| `YecStabilityGuard` | 明细限长/文本限长/诊断间隔护栏，clipDetail 失败项优先 | `SelfCheckActivity`、`ScreenShareActivity`、YU盾 报告 | ★★ |
| `YecStreamHealth` | IDLE/LIVE/STALE/ENDED 状态机、心跳/FPS/码率/冻结/丢弃记账、healthCard()、evaluate()/markEnded() | `YecScreenShare`、`ScreenShareService`、`UiTemplateActivity` | ★★ |

### 新增/重写类
| 类 | 是什么 | 干什么用 | 核心度 |
| --- | --- | --- | --- |
| `YecScreenShareOverlay`（重写） | `yec-overlay/2.0.12` | ensure 四处重试、host/viewer 双目标、拖动贴边、detachIfIdle、状态可定位 | ★★ |
| `UiTemplateActivity` | `yuegchat-ui-template/2.0.12` | 直接 inflate material Catalog 形态的 XML 模板页 | ★ |
| `activity_ui_template.xml` / `colors_v4.xml` / `template_nav.xml` | 现成 View 模板资源 | MaterialToolbar/CardView/Button/BottomNavigationView + V4 语义色 | ★ |

### 开源参考与借鉴点（本轮新增，不引入依赖、不复制代码）
Echoshare（心跳/自动恢复）、DroidLink（4s 心跳/重连）、LocalCast（广播健康卡/
画质预设/自动重连）、PartyScreen（最新帧/丢陈旧帧/PLI 限速）、MyCast（MediaCodec
硬编/动态码率/mDNS 发现/零依赖）、ScreenLiveStream（收发合一/实时 FPS 码率 RTT）、
FloatWindow（拖动贴边/指定界面显示/权限监听）、material-components-android Catalog
（View 模板）、TUIKit（原生 View IM 组件）、aurora-imui（Java/MIT 消息列表）、
iTopicChat（Java 仿微信整套 UI）、JuggleChat（Java + Material Components）、
ScrcpyForAndroid（mDNS 发现，后续方向）。

### 屏幕共享开源项目适配度排序
LocalCast ≈ MyCast > ScreenLiveStream ≈ PartyScreen > Lumen/LAN-Meeting/Echoshare/
OpenCSS/Piik > Dorisoy.Mediasoup/WebRTC（需重型依赖与服务端）。
下一步最高收益：JPEG 逐帧 → MediaCodec 硬编 H.264（本版未落地，如实说明）。

### 数字
YEC/YU盾 2.0.12、`yec-screenshare/2.0.12`、`yec-overlay/2.0.12`、
`yec-stability-v2/2.0.12`、`yec-stream-health/2.0.12`、`yuegchat-ui-v3/2.0.12`、
`yuegchat-ui-template/2.0.12`；组件 35、YU盾 报告 39 项、自检页 135 卡片、
YEC 自检 93 项、审计 201 项（35 组）。

---

## 附：2.0.13 逐项增补

### 第 36/37/38 组件
| 组件 | 是什么 / 干什么 | 配合 | 核心度 |
| --- | --- | --- | --- |
| `YecCodecProfile` | 预设/动态质量/PLI 限速/丢片自适应/H.264 能力 | Service 采集、观看页 PLI、YU盾 报告 | ★★ |
| `YecShareRelay` | mDNS 发现、地址兜底、自动重连统计 | `YecTransfer.hostFor`、观看页静默重连 | ★★ |
| `YecShareMetrics` | 收发合一 FPS/码率/RTT 健康卡 | 采集/观看计数、诊断、V5 模板页 | ★★ |

### 新增类
| 类 | 是什么 | 干什么用 | 核心度 |
| --- | --- | --- | --- |
| `YecH264Bridge` | MediaCodec video/avc Surface 硬编桥 | 能力探测/建编码器/取 NAL/关键帧/动态码率，零第三方依赖 | ★★ |
| `UiV5` | 全新设计语言 | 从头重定色/形/字/间距令牌与组件工厂，权威色板防重入 | ★★ |
| `UiV5Activity` + `activity_ui_v5.xml` + `colors_v5.xml` | V5 模板页与资源 | 直接套用的整套 View 模板 | ★ |

### 关键修复
`onSignal` extra 只取 f[2] → 取第 2 个 `|` 之后全部；`pump()` 重发泵；
START/ACCEPT 幂等；`sessionReady` 由 Service 真实采集回调；
观看端静默不再 `noteRemoteStopped`；`linkStats` 心跳显示修正；
图五两项判据 `== 33/31` → `>=` 下界；诊断 600 字上限、ensure 2s 限频、色板防重入。

### 数字
YEC/YU盾 2.0.13、`yec-screenshare/2.0.13`、`yec-overlay/2.0.13`、
`yec-stability-v3/2.0.13`、`yec-codec-profile/2.0.13`、`yec-share-relay/2.0.13`、
`yec-share-metrics/2.0.13`、`yec-h264-bridge/2.0.13`、`yuegchat-ui-v5/2.0.13`；
组件 38、YU盾 报告 40 项、自检页 138 卡片、YEC 自检 95 项、审计 208 项（36 组）。
