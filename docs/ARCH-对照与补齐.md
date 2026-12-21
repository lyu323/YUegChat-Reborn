# YUegChat 1.0.25 · GitHub 参考架构对照与补齐

本轮把「聊天/IM 架构、加密/E2EE、Root/系统能力、自组网/离线通信」四组热门项目
与当前工程逐项对照。**不是移植这些项目的代码**，而是把能落地、可验证的机制补进
现有 Java + XML + Rust 核心分层，其余写成明确的边界与后续路线。

许可证边界见 `LICENSE-NOTICE.md`。

## 一、聊天 / IM 架构（Rocket.Chat / OpenIM / 野火IM / Tencent mars / cim）
| 参考机制 | 当前工程补齐 | 落地位置 |
|---|---|---|
| 微信 STN 长连 + 前后台/弱网自适应 | 前台 15s / 后台 45s 心跳、指数退避重连 4 次 | `core/ProtocolPolicy`、`net/LocalNetworkClient` |
| 微信 Sequence/ACK 与缺失区间 | 每发件单调递增 seq、每对端水位、缺失告警 | `ProtocolPolicy.observe`、`Envelope.seq`、`TransportHub.onRaw` |
| OpenIM / 野火离线队列与上线补发 | 投递失败入队、通道恢复或 peer 上线补发，100 条封顶 / 3 次重试 / 24h TTL | `net/OfflineQueue`、`TransportHub.deliver/flushOffline` |
| 服务端为事实源、多端水位 | **未引入**：本 App 仍以本机 SQLite 为事实源（设计边界，非代码落后） | 需要公网后端时接 `backend/server.py` |
| Mars Xlog / SDT 诊断 | 沿用既有 `AppLog` + 架构自检页，未引入 C++ 底座 | `core/AppLog`、`ui/SelfCheckActivity` |

## 二、加密 / E2EE（Signal / libsignal / OpenMLS / libsodium / wycheproof）
| 参考机制 | 当前工程补齐 | 落地位置 |
|---|---|---|
| libsignal 双棘轮的对称棘轮 | 每消息独立 mk(n)、链密钥单向前进、有限乱序跳过密钥 | `rust/.../ratchet.rs`、`utils/RatchetSession`、`SecureSession.ratchetStep` |
| MLS / OpenMLS 群组 epoch | (gid,epoch,seed) HKDF 派生组密钥，成员变更推进 epoch | `ratchet.rs::group_epoch_key`、`utils/GroupEpoch` |
| wycheproof 固定向量回归 | 棘轮/群组 epoch 固定向量 + 4 项新自检（Rust 自检 28→32） | `ratchet.rs::vectors_ok`、`lib.rs::self_check` |
| X3DH 初始握手 / DH 棘轮 / TreeKEM | **未实现**：初始密钥仍靠 X25519 协商页 + 扫码导入 + 人工核对指纹 | `ui/KeyExchangeActivity`、`utils/YuegKeyExchange` |
| libsodium / Tink / rustls 直接集成 | **未引入**（体积与 JNI 链成本），现有 AES-256-GCM + HKDF + X25519 均由 Rust 核心自持 | `rust/.../crypto.rs`、`x25519.rs` |

诚实结论：现在是「**有棘轮原语与群组 epoch 的认证加密通道**」，不是完整 Signal Protocol，也不是 MLS 实现。

## 三、Root / 系统能力（Magisk / Shizuku / KernelSU / APatch / Vector / DirtyFragX）
**用户已明确删除终端、Shizuku、插件功能，本轮不恢复任何相关代码。** 只把参考项目的边界规则固定下来：
- Shizuku 官方原理（app_process 起 Java 服务 + binder 送给应用进程）解释了旧版「反复 su 触发管理器软重启」的根因 → `cap/CapabilityPolicy` 保持 su 通道默认关闭
- KernelSU App Profile 的按应用细粒度授权 → 本 App 不申请任何 root 授权
- 危险命令黑名单（reboot / setprop / stop adbd / insmod / su -c 等 11 条）作为未来任何 shell 入口的前置守卫，当前**无调用方**
- DirtyFragX（GPL-3.0）与 DirtyFrag 上游（GPL-2.0-only）不可互相吸收代码 → 见 `LICENSE-NOTICE.md`
- 自检页新增「系统能力边界」项，运行时校验 su 关闭与黑名单生效

## 四、自组网 / 离线通信（Briar / bitchat / libp2p / Reticulum / Meshtastic / netbird）
| 参考机制 | 当前工程补齐 | 落地位置 |
|---|---|---|
| libp2p 多地址/漫游、Reticulum 地址可迁移 | 自描述 peer 公告（account/uid/name/caps/ip/ts），uid↔account↔ip 解耦，换 Wi-Fi 只更新 ip | `net/PeerDirectory`、`Envelope.peerAnnounce`、`TransportHub.init/onRaw`、`LanHub.persist` |
| Briar / bitchat 存储后转发 | 蓝牙/局域网断连时消息进离线队列，重连补发，不依赖页面存活 | `net/OfflineQueue` |
| libp2p relay / Meshtastic mesh 泛洪 | 有限一跳中继 + 去重环路拦截 + TTL 预算，绝不放开无限泛洪 | `net/RelayRouter`、`ProtocolPolicy.MAX_RELAY_HOPS` |
| Reticulum 默认不允许未加密包 | **接口预留，未强制**：现有明文近场通道为兼容旧数据仍可用 | 报告而非代码，避免破坏既有通信 |
| NAT 打洞 / AutoNAT / DHT / WireGuard 覆盖网 | **未实现**：跨网段目前仍靠手动端口映射或可选中继后端 | 后续接 `backend/` |

## 五、仍然存在的短板（按优先级）
1. 公网可达性：无打洞/中继服务，两台设备不同网络仍基本不可用
2. 完整 E2EE 协议：无 DH 棘轮、无 MLS TreeKEM、无多端设备列表与签名密钥
3. 服务端层：账号恢复、离线消息中转、全局时序、推送、媒体对象存储、治理审计
4. 真机双机联调：本轮所有补齐仍是 CI 静态验证，未实机跑跨设备流程
