# 许可证与借鉴声明

YUegChat 是本地重建的等价源码工程（jadx 近似 Java + smali 反编译后重建），
本轮「参考架构补齐」**只借鉴机制与协议思想，未复制任何参考项目的源码、资源或二进制**。

| 参考方向 | 代表项目 | 许可证 | 与本工程的关系 |
|---|---|---|---|
| IM 服务端 | OpenIM、野火IM、Rocket.Chat | 各自的开源协议 / 商用条款 | 只读架构，未并入代码 |
| 网络底座 | Tencent/mars | MIT | 只借鉴心跳与弱网策略，未引入 C++ 库 |
| E2EE | Signal / libsignal / OpenMLS | AGPL-3.0 / MIT | 只借鉴对称棘轮与 epoch 思想，未并入代码 |
| 加密库 | libsodium / Tink / rustls / wycheproof | 各自协议 | 只借鉴测试向量思路，未并入代码 |
| Root 生态 | Magisk / Shizuku / KernelSU / Vector | GPL 系为主 | 只借鉴能力边界，未并入代码；su 通道关闭 |
| 临时 root | DirtyFragX (GPL-3.0) / DirtyFrag (GPL-2.0-only) | 互不兼容 | 不合并、不链接、不翻译其代码 |
| 自组网 | Briar / libp2p / Reticulum / Meshtastic | 各自协议 | 只借鉴存储转发与地址可迁移，未并入代码 |

**GPL-2.0-only 不能吸收 GPL-3.0-only 代码**（见 DirtyFrag 上游 README 的明确声明），
AGPL 系代码也不适合并入本 App 的分发形态。因此本轮所有新增实现均为纯 Java / 纯 Rust
自写，依赖只有 Android SDK、ZXing 与工程内已有的 Rust 核心。
