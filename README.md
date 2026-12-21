# YUegChat · 2.0.13 全新主线

> 新仓库 `lyu323/YUegChat-Reborn`，基于 1.0.58 全部核心资产重建：Java/XML 全功能源码、
> Rust 原生加密内核（4 ABI · 16KB 页对齐）、YEC 加密内核与 YU盾 环境防护两套系统、
> MVC/MVP/MVVM、IM/近场/VoIP/钱包/媒体管线、后端与控制台，App 名称仍为 **YUegChat**，
> 签名证书 `c18636817da084cc` 不变（可直接覆盖安装）。

## 2.0.13 本版重点：黑屏根治 / 误报结束 / 开源共享能力 / 图五异常 / 全新 UI V5

- 黑屏真因：ACCEPT 解析只取 f[2] 丢了自报 IP；控制信令不进台账且只发一次 → 会话永不就绪
- 修复：完整 extra 解析、`pump()` 4s 幂等重发 START/ACCEPT、双向心跳、真实采集就绪回调
- 图三误报根治：无帧≠对端结束，只有明确 S_STOP 收尾；静默时自动重连 + PLI 限速
- 用户点名开源项目全量落地：LocalCast 预设/自动重连、MyCast MediaCodec H.264 桥与 mDNS、
  ScreenLiveStream 收发健康卡、PartyScreen PLI/自适应、Echoshare/OpenCSS/Piik 心跳直连
- 图五异常：判据硬编码旧组件数改 >= 下界；15~30s 闪退：诊断限长 600 字/限频 2s/色板防重入
- 从头重设计全新 UI V5：深墨蓝+极光青绿+暖珊瑚、20dp 大圆角、32sp 负字距标题、V5 模板页
- 新增 YEC 第 36/37/38 组件；组件 38、审计 208 项
详见 `docs/2.0.13-黑屏根治与开源共享能力全量落地.md`。

## 2.0.12 基础：图一异常根治 / 3~10s 闪退根治 / 远端结束 / 悬浮窗必现 / 全新 UI V4

- 自检 121/122 飘红：判据与运行时色板/诊断串解耦；明细限长防巨型 TextView
- 3~10s 闪退：稳定性护栏 V2（明细 480 字 / 文本 900 字 / 诊断 ≥2s），不动既有去抖与轮询
- 对面结束共享：`S_BEAT` 4s 心跳 + 四态机 + 12s 超时收敛，自动返回并收起悬浮窗
- 悬浮窗授权后必现：`ensure()` 四处重试 + host/viewer 双目标，借鉴 FloatWindow
- 全新 UI V4：权威色板重贴（根治 2.0.11 看不见变化）+ 青紫 8dp 按钮/描边卡片 +
  直接套用 material-components-android Catalog 模板页
- 新增 YEC 第 34/35 组件 `YecStabilityGuard`、`YecStreamHealth`；组件 35、审计 201 项
详见 `docs/2.0.12-异常根治闪退与全新UIV4.md`。

## 2.0.11 基础：画质悬浮窗 / 全新 UI V3 / 开源参考落地

- 屏幕共享画质 3 档（默认高清 960p q82、超清 1080p q88）+ 自适应降质/陈旧帧丢弃
- 悬浮小窗：退出/切换 App 点击即回共享界面；未授权时通知栏降级
- 借鉴 GitHub 开源项目（M3 Expressive / FormaUI / Compose-Settings / Lumen / LAN-Meeting /
  SQLCipher v5 / libsodium / TianshangGuard / EzChat 等），**不引入依赖、不复制代码**
- 全新 UI V3：覆写全局色板让旧页面整体焕新 + 分段列表/8dp 圆角/编辑式排版
- 新增 YEC 第 32/33 组件 `YecIntegrityV3`、`YecSocialHub`；功能中枢页渲染全部真实路由
- 保持 2.0.10 无闪退成果不动，新增组件走串行队列与纯契约
详见 `docs/2.0.11-画质悬浮窗与全新UIV3.md`。

## 2.0.10 基础：完整实时屏幕共享 / 5 秒闪退根治 / 自动检测 / 全新完整 UI

- 屏幕共享「切应用看不见」根治：VirtualDisplay 真实屏幕尺寸 + 帧内容冻结检测
  自动重建 + 4s 无帧看门狗；12fps、完整比例、全屏观看
- 「5 秒左右闪退」根因在观看端每帧拼诊断串触发布局风暴：渲染去抖 + 诊断降频
  + 位图归还池
- 新增 YEC 第 31 组件 `YecAutoDetect`：打开 App 自动检测局域网/蓝牙并自动拉起
- 新增完整 UI 体系 `UiV2`（10 类组件 + 主题模式 + shell 外壳）与全新 UI 展示页；
  HomeActivity / ChatActivity 全局接入
- YEC/YU盾 2.0.10，审计 189 项全过
详见 `docs/2.0.10-完整实时屏幕共享与全新UI体系.md`。

## 2.0.9 基础：微信式屏幕共享 / 低分配根治闪退 / 全新 UI 架构

- 屏幕共享 0 帧/黑屏根治：前台 Activity 直接启动 FGS 绕开后台启动限制、
  加密帧分片规避 MTU 丢失；新增伴随语音 47839，两端都能说话，UI 显示全链路诊断
- 30~60s 闪退：聊天页改 5s 可见性门控 + 滚动摘要签名（零全量字符串），
  采集侧复用缓冲/熵源，消除持续分配导致的 GC/LMK
- **全新 UI 架构**：`design` 包 DesignTokens + DesignSystem 主题引擎与语义组件工厂，
  接入 YEC 动作色与 YU盾 等级色；屏幕共享页与自检页已全量切换
- YEC/YU盾 2.0.9，审计 184 项全过
详见 `docs/2.0.9-微信式屏幕共享与全新UI架构.md`。

## 2.0.8 基础：首启分期串行化 / 30~60s 退出根治

- 定位到 `YecStartupScheduler` 的延迟常量**定义了却从未使用**、放行瞬间 11 个延后组件
  及其内部任务一次性投无界 IO 池 → 30s~1min 被系统回收 → 重开才全绿
- 新增单线程串行执行器 + 延迟投递 + 2 个一组分批补装，任一时刻最多一个重活
- 环境检测 `contractTest()` 契约与扫描状态解耦，首启打开自检页不再飘红
- YU盾 报告新增首启分期与退出防护联动；审计 180 项
- **`docs/YUegChat-自研系统架构总览.md`**：YEC / YU盾 / 全部自研系统架构完整清单
详见 `docs/2.0.8-首启分期串行化与退出根治.md`。

## 2.0.7 基础：异常收敛 / 闪退根治 / 真屏幕共享

- 面板契约改 `GRID_ROWS*GRID_COLS` 常量、完整性违规独立指标，收敛图一~图四 6 项异常
- 聊天页 3 秒轮询的读库/解密/指纹移到 IO 线程，主线程只绘制；静态审计逐方法体扫描同类回归
- `YecScreenShare`（第 30 组件）：MediaProjection + VirtualDisplay 采集整屏 → JPEG →
  AES-256-GCM 逐帧认证 → 独立 UDP 47838；**屏幕分享不再复用视频通话**
- YEC 30 个安装项、+2 项契约自检；YU盾 报告新增屏幕共享与完整性联动
详见 `docs/2.0.7-异常收敛闪退根治与真屏幕共享.md`。

## 2.0.6 基础：闪退回归护栏 / 数据库行链防篡改 / 聊天 UI 对齐

- 组件总数统一为 `YecRuntime.TOTAL_COMPONENTS` 契约常量，自检改用 `installedCount()`，
  根治图一图二「27/26组件」字符串漂移带出的一片红
- 新增 `YecLifecycleContract`：高频路径禁止重活，静态审计逐方法体扫描，
  从机制上回答并阻断「2.0.2 修好后、2.0.3 起每版回归」的闪退问题
- 新增 `YecDbChain`：6 张 SQLite 关键表逐行 HMAC 链 + 8 份其它本地存储，
  Keystore 主密钥签名的双锚，只容忍合法追加，root 静默改库必检出（YU盾 联动告警）
- `ChatMenuPanel` 3×4 长按网格菜单（提醒/连续朗读/截图）、加号面板 4×4 含屏幕分享、
  顶部「请勿打扰」状态
详见 `docs/2.0.6-回归护栏数据库行链与聊天UI.md`。

## 2.0.5 基础：通话无声根治 / 自检异常收敛 / 长时运行防护

- `VoipCallKey`（第 27 组件）：X25519 / 已导入会话密钥 / 信令协商三级同源兜底，
  接通与接听都重试派生，音视频帧始终 AES-256-GCM，不发明文降级
- 自发自收地址过滤 + 对端地址自学习 + PLC 不作 AEC 参考，根治「只听到自己的声音」
- 静音按钮改明确状态「麦克风 开 / 已静音」，通话 UI 加加密状态胶囊与等待态优化
- 时间线改严格关键节点白名单，selfTest 统一纯契约，消除一片红连锁误报
- H264 解码面绑定幂等 + 诊断刷新降频，修复长时间通话后退出 App
详见 `docs/2.0.5-通话无声根治与长时运行防护.md`。

## 2.0.4 基础：画质双端协商 / H.264 / 音频根治 / 更新收尾恢复启动

- `VoipControl` 控制面：切档同时请求对端按同档发送，解决「别人看我高清、我看别人模糊」
- 音频播放线程去掉 `AudioTrack.write` 后的双重 sleep（PLC 294 / 没有声音的确定性根因），
  自适应抖动 + 256KB 接收缓冲
- `YecH264Codec`（第 25 组件）：MediaCodec 硬件 AVC + NAL 分片 AES-256-GCM + 控制面能力协商
- 首启 9 项重组件延后补装；`recoveryLaunch` 让更新收尾被杀后的下一次启动直达全功能
- 聊天页补齐转发/收藏菜单响应，新增 QQ/微信式多选（合并转发/批量收藏/批量删除）
详见 `docs/2.0.4-画质协商H264与更新收尾恢复.md`。

## 2.0.3 基础：自检异常根治 + 通话画质/音质加强

用户已确认「目前没有见到闪退的问题」，2.0.2 首启零负载门控保持不动。
本版修掉截图里 5 处红色异常（时间线关键节点被交互日志挤出、版本号硬编码、
异步复原旧文案），新增 4 档画质 + NV21 域内单次压缩 + ARGB_8888，
音频默认强降噪、新增深度抑噪、残余回声 NLP 与双讲检测，两系统报告与自检联动加强。
详见 `docs/2.0.3-自检异常根治与通话质量加强.md`。

## 2.0.2 基础：更新后打开约 10 秒退出，从头深度排查

确定性结论：系统以 `ApplicationExitInfo.REASON_PACKAGE_UPDATED(16)` /
`REASON_PACKAGE_STATE_CHANGE(15)` 在应用更新后主动终止进程做收尾，
而首启进程此前在 2.5s/6s/8.5s 拉起长连接与永久轮询，正好撞进该窗口。
2.0.1 只是把负载推到 6~10s，所以没修好。
本版 `YecFirstLaunchGate`（第 23 组件）让首启进程**零后台负载**：
有限次稳定探测（20s 前台 + 用户交互 + 无异常）、放行才投 IO 线程，
并留 48 条时间线 + 系统退出原因码供下次精确定位。详见 `docs/2.0.2-更新后10秒退出深度排查报告.md`。

## 2.0.1 基础：装完新版本打开、过一会退出（再开就好）

确定性根因是**版本变更后首次冷启动**特有路径：旧版本签的本地库基线遇新版本初始化改动
→ `YecDbGuard.verify` 判「被篡改」→ 主线程同步删表回填 + 全局刷新 → 启动超时被系统杀；
复原完重建基线后第二次启动全部走快路径，所以「后面继续打开基本不会」。
本版新增 `YecStartupScheduler`（第 22 组件）：首启识别、6s 宽限、两批 IO 分期、
首启按合法变更异步重基线、复原大事务投 IO 线程、看门狗前置、Keystore 后台预热。

## 2.0.0 基础：X100s Pro 莫名闪退 / 退出彻底根治

新增 `YecExitContract` 退出硬契约，把此前散在五处的判断收口：

| 残留路径 | 2.0.0 处理 |
| --- | --- |
| 绘制期异常逐帧抛出，兜底层 toast 创建 View、尝试恢复页面 → 绘制风暴/ANR | 渲染管线异常一律**静默隔离**：不 toast、不恢复、不重建，只节流留痕 + 位图自愈 + 守卫再武装 |
| 兜底层在主线程同步写 crash 日志 → 主线程 IO 堆积 | 落盘改走 IO 线程，`SafeBitmapDrawable` 在 draw 前校验位图状态 |
| 嵌套 Looper 守卫高版本快速失败后**永久退役** → 之后任意异常直达系统杀进程 | 降级也必须 `scheduleRearm()` 自动重武装，`installed` 恒 true，CrashHandler 绝不交回系统 |
| `killProcess` / `System.exit` / `CLEAR_TASK` / `finishAffinity` | 硬契约禁止 + 静态审计全源码扫描拦截 |

自检页新增「退出硬契约与绘制崩溃静默隔离（X100 根治）」「上次退出原因（系统记录）与平台兼容」
「2.0.0 新主线版本与两系统齐备」三项；YEC 契约自检新增 2 项，静态审计 149 项全过。

## 两系统分工

- **YEC**（`app/src/main/java/com/yuegchat/app/yec/`）：加密内核 + 架构流水线 + 可靠投递，
  管「数据怎么安全地流动」。含 21 组件、AES-GCM 信封、HKDF 域分离、棘轮链、防重放窗口、
  Keystore 主密钥、内核驱动面检测、本地库完整性校验。
- **YU盾**（`app/src/main/java/com/yuegchat/app/yushield/`）：设备与环境防护，
  管「这台设备值不值得让它流动」。只检测不提权、不阻断、不上传，输出风险分与
  「安全/注意/黄色预警/高危环境 root（红色）」。

## 构建

GitHub Actions `build-new-app` 自动完成 Rust 4 ABI 交叉编译 + cargo test + Gradle assembleRelease
+ YEC 静态审计 + dex 自查，产物 `YUegChat-全新版.apk` 回推仓库。

---

# 附：原主线架构文档（1.0.x 全量）

# YUegChat 全新源码工程

**不是重打包，不是 dex 补丁**：用反编译取回的 37 个自有 Java 源码（核心 + UI 全部）
重新搭建的 Gradle 工程，从源码编译出全新 APK。

## 组成
- `app/src/main/java/`：37 个业务源码（IM / 朋友圈 / 插件 / Shizuku 终端 / 数据库 / 工具）
  - `activities/HomeActivity.java` 63KB 是全部 UI 构建代码，界面由 Java 代码绘制
- `app/src/main/res/`：从原包取回的自有资源（主题、颜色、图标、动画、菜单、插件列表布局）
- 依赖由 Gradle 引入 AndroidX / Material，不再携带 1275 个第三方反编译文件

## 与旧版的关系
- 包名 `com.yuegchat.app`、签名密钥与历版一致 → 可直接覆盖安装
- 功能与界面与原版一致；邮箱注册/验证码/远程后端/域名注册关闭，本地访客身份
- 启动异常改为显示堆栈而非静默退出

## 构建
`gradle assembleRelease`（AGP 8.1.4 / Gradle 8.2 / JDK17 / compileSdk 34）
CI 自动编译并提交 `YUegChat-全新版.apk`。


## 1.0.2-ui（UI 全面优化版）
- 新增统一设计系统 `ui/UiKit.java` 与中文设置中心 `ui/SettingsActivity.java`
- 字号四档、动效/沉浸式开关、通知权限申请、诊断页与崩溃日志查看
- 主界面/聊天页视觉精修、渐变强调线、选中态、双击返回、回车发送
- `App` 全局崩溃捕获写 `yueg_crash.txt`
- 底线不变：不联网、本地免注册、同证书覆盖安装
- 详见 `docs/UI优化说明.md`（交付包内）

## 1.0.3-ui 优化（从源码重建后的全面优化）
- **UI**：45 色统一色板（255 处硬编码色收敛到 UiKit）、三套主题强调色、字号四档、
  沉浸式状态栏、按压反馈、统一顶栏/卡片/按钮/空状态、崩溃留栈与中文错误页
- **内置无线调试**：SPAKE2 + TLS + ADB 协议纯 Java 实现（Spake2 / AdbKey / AdbPairingClient /
  AdbClient / WirelessAdb / WirelessAdbService），mDNS 端口发现、通知栏 RemoteInput 输 6 位配对码、
  App 内直接输码、shell 验证、命令复制与系统设置页跳转，不依赖电脑/其他 App
- **Shizuku 增强**：`API_V23` 权限 + 自有 `.shizuku` provider 接收 server binder、
  手工 AIDL transact（requestPermission 14 / checkSelfPermission 15 / newProcess 7）、
  官方授权弹窗、真实 shell 通道、rish 部署与中文诊断
- **ShellHub 通道中枢**：已有 root → Shizuku shell → 内置无线调试 ADB shell 三级优先
- 设置中心新增：主题色、无线调试、Shizuku 增强、通道诊断入口

## 1.0.4-ui 精修（启动 3D、抽屉重构、导航栏修复）
- **修复底部导航栏消失**：此前把 MATCH_PARENT 宽的渐变细线加进水平 tab 行，先占满整行宽度，
  把 6 个 weight=1 的 tab 全部挤出屏幕；改为竖直外层 + 独立水平 tab 行
- **抽屉重构贴近原版设计稿**：发光圆角边框、渐变玻璃背景、图标化菜单 + 分割线 + 按压反馈、
  头像光环、徽章/VIP、名字/账号单行省略号（不再出现 teg00000000 竖排换行）、抽屉宽度 300dp、
  本地访客显示「本地访客」友好名，全部功能入口保留
- **启动页 3D 动画**：`android.graphics.Camera` 透视旋转三层线框 logo、俯仰网格地面、
  z 景深粒子、光晕脉冲、逐字 3D 翻转品牌名；纯 Canvas 零 3D 库，遵守「界面动效」开关，
  onDestroy / onDetachedFromWindow 彻底清理 animator 与 Handler
- **全代码排查**：45 色板最后一处字面量收敛、顶栏与选中态跟随主题色、
  空状态提亮、顶栏按压反馈；修复 Shizuku 终端页 1.5s 无限轮询的 Handler 泄漏与
  后端关闭后的无效 HTTP 同步请求；三个 Handler 均有生命周期清理

## 1.0.5-ui 工具箱整合与核心修复
- **终端工具箱页整合设置中心全部功能**（`ui/Toolbox.java`）：快捷工具 4 卡（图形终端 /
  Shizuku 工具箱 / 插件市场 / 运维脚本库）全部接上真实功能；外观、功能入口、通道与权限、
  诊断、关于分组；统一主题色与按压反馈
- **内置无线调试根因修复**：`AdbKey.exportKeyingMaterial` 改为优先 Android 11+ 公开 API
  `android.net.ssl.SSLSockets`（旧版只反射 hidden API `com.android.org.conscrypt.Conscrypt`，
  被非 SDK 接口限制挡住 → 日志 "TLS exporter 不可用"）；`AdbClient` 补上 A_STLS 之后的
  A_AUTH 挑战处理（旧版 TLS 分支直接要 CNXN，配对成功也拿不到 shell）；
  `hostCandidates` 只保留本机真实地址，去掉公网/隧道地址无效尝试；真实异常原因替代
  从提权项目误搬的兜底文案
- **Shizuku 增强**：新增「一键启动 Shizuku 服务」经当前 shell 通道执行 start.sh
  （`ShellHub.startShizuku`），启动命令去掉 `adb shell` 前缀并做多路径探测
- **二维码**：新增 `utils/QRCode.java` 真正的 QR Model 2 编码器（byte 模式、纠错 H、
  自动版本、RS 纠错、8 掩码选优、格式/版本信息、定位/校正/时序图案）；
  `QRCodeGenerator` 重写绘制（4 模块静区、logo 缩至 1/8）；扫码结果支持
  `YUEGCHAT_ADD:` / `yuegchat://add?account=` / `YUEGCHAT:` 协议与 teg 账号格式校验
- **插件**：市场扩到 14 个内置插件，每个生成独立 plugin.json 与 main.js；
  `YuegPluginBridge.execShell` 改为经 ShellHub 真执行（保留危险命令黑名单）；
  `PluginManager.startPlugin` 读脚本并输出中文状态
- **其他 UI**：添加好友页 / 扫码登录页补返回按钮；运维脚本库 10 组命令可实际执行；
  清理死代码与无效轮询

- **QR 实证验证**：用等价实现生成矩阵后由 OpenCV QRCodeDetector 解码，
  `YUEGCHAT_ADD:` / `YUEGCHAT:` / `yuegchat://add?account=` 三种内容在无 logo 与中心 logo 遮挡下均 100% 解出；
  过程中发现并修掉 `placeData` 的 `idx < cw.length * 8` 越界（会让编码器异常回落到占位图）

## 1.0.6-ui 重点修复（Shizuku 官方机制 / 软重启 / 全局二维码 / 近场通信）
- **查证 Shizuku 官方资料**（shizuku.rikka.app、RikkaApps/Shizuku、Shizuku-API、
  AOSP packages/modules/adb）后修复：
  - `IShizukuService` transaction code 在两套 aidl 口径间**运行时自适应**
    （用 getVersion/getUid 返回值判定，不再硬编码魔数）
  - provider 补上官方要求的 `android.permission.INTERACT_ACROSS_USERS_FULL`
  - 启动 server 改用官方现行 `nativeLibraryDir/libshizuku.so` starter（v13+ 已无 start.sh）
  - adb pairing 的 HKDF salt 按 AOSP 用 nullptr（等价 32 字节 0 盐），
    修掉 `PeerInfo 加密失败` 的真正根因；hostCandidates 只保留回环与 mDNS 本机地址
- **软重启根因与修复**：旧版每次 exec / 页面渲染 / 诊断都跑 `su -c id`，
  在临时 root / 自动授权管理器设备上会反复拉起 su 触发管理器重启逻辑；
  另有 `setprop sys.usb.config adb` + `stop/start adbd` 等写系统状态命令。
  现 su 通道默认关闭且 30s 缓存、所有 shell 走只读白名单、终端危险命令黑名单，
  并按要求**删除全部「测试 shell」入口**
- **设置中心画圈功能整体迁移到终端工具箱**；设置中心只留外观 / 诊断 / 关于
- **编辑资料真保存**：本地访客账号在 users 表无行，旧版只 UPDATE 影响 0 行；
  改为缺行自动 INSERT，头像复制进 files/avatars 私有目录，抽屉/我的页同步刷新
- **清除全部「开发中」假提示**：已开发功能接真实页面，未收录模块给诚实说明
- **全局二维码中心** `QRCenterActivity`：加好友码 / 扫码登录码 / 付款码（离线信息码，
  明确不结算）/ 自定义文本码 / 扫一扫，抽屉、我的页、加好友页、加号菜单、工具箱均可进入
- **插件**：`PluginChannels` 标记 Shizuku / ADB / 内置无线调试依赖，
  市场与管理页显示标签，安装后弹「怎么用」，管理页加「使用」按钮与说明
- **近场通信** `NearbyActivity` + `LanHub`（UDP 47831 广播发现/单播文本）
  + `BtHub`（已配对设备 RFCOMM）：局域网与蓝牙发消息，纯本地不经过服务器

## 1.0.7-ui 修复（扫码 / 滚动 / 资料同步 / 联网服务 / 插件 / 主题）
- **内置相机扫码**：接入 ZXing core 3.5.3，Camera1 预览 + MultiFormatReader 解码，
  ScanQRActivity 不再依赖外部 ZXing App（修「没有应用可执行此操作」），保留手动输入兜底。
- **滚动根因修复**：build*Page() 把字段指向 ScrollView 内容容器，onCreate 又用返回值覆盖成
  外层容器，refresh*() 把内容加在 ScrollView 之后 → 消息/联系人/社区/动态/终端/我的 6 个页面
  全部不能上下滑。改为用局部数组持有外层页面，字段保持内容容器。
- **资料全局同步**：抽屉头像改为随 loadUserInfo 重建、UserProfileActivity 头像/名字/签名
  读 ProfileStore 且 onResume 刷新；本地访客缺行自动 INSERT 逻辑保留。
- **联网服务（重做）**：LocalNetworkServer 把本机做成服务器，47832 HTTP API
  （/、/api/status、/api/peers、/api/messages、/api/message、/api/friend）+ 47833 TCP
  JSON 行协议（hello/msg/ping）；LocalNetworkClient 连接远端；NetworkActivity 提供开关、
  复制地址、连接远端、TCP/HTTP 发送。收到的消息写入 messages 表并自动建好友，
  「消息」页能直接看到并回聊。局域网/端口映射后公网皆可用，无外部云服务器。
- **会员中心**：新增 MemberCenterActivity，修「点会员中心却跳二维码中心」；
  钱包/装扮/会员统一到会员中心，文件/联网统一到联网服务。
- **主题外观**：6 套强调色（赛博青蓝/霓虹紫/荧光绿/樱花粉/琥珀橙/冰川蓝）
  + 4 档卡片圆角（紧凑/标准/圆润/胶囊），全 App 卡片与按钮统一生效。
- **插件**：市场扩到 32 个，按「终端/聊天/我的/动态/二维码联网」场景标记；
  新增 PluginActions 动作引擎与 PluginHubActivity，聊天页 🧩、我的页、动态页、抽屉、
  工具箱都能直接执行插件（插入文本/统计/切主题/发动态/生成码/只读 shell 等），
  不再全挤在终端用。
- **Shizuku/无线调试继续优化**：配对 transcript 末尾按 AOSP 改用原始 password
  （6 位码 + 64B exporter）而非 SHA512(password)；删除 ShizukuBridge 残留的 su 通道与
  「跑 echo 探通道」的测试 shell；状态说明补官方 binder 注入机制与只读安全策略；
  刷新频率 2s→3s，新增刷新状态/联网服务入口。
- **软重启再加固**：su 通道默认关闭 + 30s 缓存、只读白名单逐段校验、危险命令黑名单，
  全工程已无自动触发的 su / reboot / adbd 重启命令。

## 1.0.8-ui 稳定性与功能完善（闪退排查专项）
- **闪退根因 1**：`LanHub.peers` 是普通 LinkedHashMap，UDP 接收线程 put/remove
  与 UI 线程遍历并发 → ConcurrentModificationException。改 synchronizedMap +
  `snapshot()` 返回副本，清理过期设备也在同步块内迭代。
- **闪退根因 2**：`ChatActivity` 每 3 秒轮询、收发、返回都会调 `loadMessages()`，
  单条坏数据/解密异常直接抛主线程。改为整体 try/finally 关 Cursor + isFinishing/
  isDestroyed 守卫；`HomeActivity.onResume` 由大 try 改成 `safe()` 逐页独立兜底。
- **闪退恢复**：`App.CrashHandler` 旧版落栈后直接交回系统 → 进程被杀（用户看到闪退）。
  现在自动恢复到主页并弹「已自动恢复」说明（含异常原因、查看日志入口）；
  60 秒内 3 次以上视为崩溃循环，交回系统默认处理避免重启死循环。
  崩溃日志对话框支持清空、可选中复制，工具箱/设置中心/恢复弹窗三处可打开。
- **联网消息看不到的 bug**：上一版服务端把消息**明文**写进 messages 表，
  聊天页对每条都 decrypt → 全显示「🔒 加密消息」。新增 `MessageCodec` 统一
  encode/decode：落库统一加密，展示时兼容历史明文（不像 Base64 就按原文显示），
  聊天页、消息列表、发送消息、图片/文件消息全部走同一编解码。
- **好友名字修正**：`addFriendRequest` 增加双向名字重载，反向行不再复用对方名字；
  服务端只在好友关系不存在时建关系，避免每条消息重复 insert。
- **UI/功能**：`UiKit.row`/`primaryButton` 统一按压反馈；联网服务页补齐真实在线连接
  列表、消息通知开关（`NotifyHelper`，Android 13+ 权限自适应，点击通知回消息页），
  近场消息也发本地通知；聊天页头栏新增 ⋮ 会话管理（清空当前会话 / 查看资料）；
  NetworkActivity/NearbyActivity/WirelessActivity/ShizukuActivity 补生命周期守卫
  与 Handler 清理；工具箱关于卡片显示版本号。

## 1.0.9-ui ＋菜单专项：真实功能落地与加密通话
- **根因：硬编码资源 ID 错位**。旧版 `m81x1f01f504` 沿用反编译的十进制 ID
  （如 2131230859），与当前工程重新生成的 `R.id` 完全对不上（实测 create_group 为
  0x7f080079，旧值 0x7f08008b），除「设置中心」外 9 项点击都落到 silent return →
  「点了没效果」。全部改为符号 ID / 统一动作分发，并用暗色主题自定义弹窗替换系统白底
  PopupMenu，每项带功能说明。
- **错跳收口**：创建社区话题不再跳「发布动态」→ CommunityTopicActivity；收付款不再跳
  二维码中心 → PayCodeActivity；传文件不再跳联网服务 → FileTransferActivity；
  加密通话不再弹「不可用」→ SecureCallActivity；分享邀请不再只弹 chooser → InviteActivity；
  创建群聊不再只弹说明 → GroupCenterActivity；文件中心/相册/收藏不再空壳 → 独立页面。
- **本地群聊**：DB v3 新增 chat_groups / group_members / group_messages / topics /
  file_records 表；创建群（勾选好友）、按群号加入、群会话收发、成员查看，消息统一加密落库。
- **社区话题**：创建/浏览本地话题，社区页加 # 话题入口；与个人动态彻底分开。
- **二维码**：扫一扫打开即自动启动内置相机；新增「从相册识别二维码」（ZXing
  RGBLuminanceSource）、保存二维码到相册、邀请码类型、超长内容截断提示、
  加密会话密钥二维码（YUEGSEC:对端:密钥）扫码导入。
- **加密通话/加密信息加强**：SecureSession 按对端保存 32 字节会话密钥 + SHA-256 指纹；
  CryptoUtils.encryptMessage/decryptMessage 做 AES-256-CBC 端到端加密；密文以
  `SECURE1:` 前缀落 messages 表，MessageCodec.decode(stored, peer) 解密，聊天页、
  消息列表以 🔐 显示；可经联网服务只投递密文（服务端不保存密钥）；
  聊天页 📞/📹 统一打开加密会话，不再是「本地版不可用」空壳。
- **Shizuku 再优化**：新增用户主动触发的「只读通道自检」（执行一次 id，默认不自动 fork）、
  打开 Shizuku App、复制完整诊断、终端入口；状态区补只读自检说明；
  Shizuku 终端支持 new_session 清屏新建会话；仍无 su 通道 / 测试 shell / 系统状态改写命令。
- **其他**：本地相册与收藏页（图片缩略图、文字收藏增删）、工具箱/我的页/抽屉补新入口、
  版本号 1.0.9-ui / versionCode 11。

## 1.0.10-ui 通信专项：局域网/蓝牙/群聊/返回键
- **局域网通信无效的真根因**：本地免注册版所有设备默认账号都是 `teg00000000`，
  `LanHub.receiveLoop` 用 `id.equals(account)` 自过滤，两台设备互相把对方广播当"自己"忽略
  → 发现/消息全废。改为每次启动生成随机实例 `uid`，报文带 uid，只过滤本机实例；
  `DatagramSocket` 改为先 `setReuseAddress` 再 `bind`（旧版顺序反了，端口占用会启动失败）；
  新增 15 秒周期广播，对方晚开机也能被发现。
- **"一返回就关闭"**：15 个二级页的顶栏返回与系统返回键统一走 `UiKit.back()`；
  当页面是 task 根（通知 / NEW_TASK 启动）时显式把 HomeActivity 拉回栈顶再 finish，
  不再直接退桌面。主页仍是"再按一次返回键退出"。
- **返回后通信静默丢失**：旧版近场消息只回调 listener，页面销毁后 `setListener(null)`，
  收到的消息既不落库也不通知。LanHub / BtHub 现在收到消息就落本机聊天库
  （占位用户 + 好友关系 + MessageCodec 统一加密）并发本地通知，返回主页即可看到。
- **蓝牙**：BtHub 增加 `BLUETOOTH_CONNECT` 检查（Android 12+ 无权限时旧版异常被吞，表现为用不了）；
  NearbyActivity 新增 `onRequestPermissionsResult`，授权后自动补启动服务；
  状态栏明确提示缺权限；断开可点击设备重连。
- **无法加入群聊**：`joinGroup` 旧版只查本机 chat_groups，群号由别的设备创建时永远返回
  "未找到该群号"。现在合法群号不存在时创建同名镜像群，保证总能加入并进入会话；
  新增群邀请码 `yuegchat://group?gid=`（扫一扫直接加入 / 群中心长按生成二维码）、
  复制群号、删除本机群记录；消息页顶部加"本地群聊"入口（显示群数）。
- **加密实质修复**：`CryptoUtils.encryptMessage/decryptMessage` 旧版临时改全局静态
  `masterKey`，并发调用会互相覆盖密钥导致解密失败。改为密钥参数化的 `encryptWith/decryptWith`，
  不再改全局状态；`decrypt` 增加短密文长度校验避免 `NegativeArraySizeException`。
  服务端对 `SECURE1:` 密文原样落库、原样转发（保证对端能解密），日志/通知/UI 只显示
  "[加密通话消息]"；加密会话新增"经近场通信发送密文"（局域网/蓝牙投递密文）。
- **其他功能**：新增"通信中心"页（局域网/蓝牙/联网服务/加密会话/本地群/通知状态每 2 秒刷新，
  6 个通道统一入口），工具箱/抽屉/我的页补入口；群聊页改左右气泡 UI（与单聊一致）。
- 版本号 1.0.10-ui / versionCode 12。

## 1.0.11-ui 身份专项：唯一账号 + 加密通话免好友
- **"本地运行账号基本上都一样"根因**：SessionManager 默认 `teg00000000`，
  AccountGenerator 又按各自本机 `MAX(account_id)+1` 生成 `teg00000001`，每台设备算出来
  完全相同；近场/联网/加密会话无法区分对端。现在 App 启动时生成安装级唯一账号
  `yg` + 12 位随机 hex（14 字符，可复制/口述/二维码），持久化到 session prefs，
  logout 不再退回共享默认值。
- **旧数据不丢**：新增 `DatabaseHelper.migrateAccount(old,new)`，一次性把 users / friends /
  messages / moments / moment_comments / moment_likes / chat_groups / group_members /
  group_messages / topics 共 12 处账号引用迁到新账号，逐表独立 try（旧库缺表/缺列只跳过
  该列），并补建本机 users 资料行；用 sqlite3 模拟验证旧账号残留 0。
- AccountGenerator 改为返回该唯一账号；注册页用幂等 `ensureUser`，不再造第二个共享账号。
- **加密通话需要加好友才能用 → 彻底解除**：SecureCallActivity 会话对象四来源
  （最近会话 / 局域网发现的真实账号 / 已建密钥对端 / 好友），并新增"直接输入账号发起会话"
  与"我的账号复制"，全程不查好友表、不要求本机通讯录有该账号；只补 users 资料行，
  不写 friends 表。消息列表 `getLastMessages` 是 messages + LEFT JOIN users，不需要好友关系。
- **扫码导入密钥自动选定对端**：`SecureSession.importKeyEx` 从 `YUEGSEC:对端:密钥`
  解析对端账号并记录 lastPeer；扫码后直接"去加密通话"带 peer 参数，无需手动选人、无需加好友。
- **按唯一账号归属通信**：LanHub 新增 `peerAccounts()` / `ipOf()`，收到 hello/msg 记录对端
  真实账号；LanHub / BtHub / 服务端收到消息用对端账号落库（`ensureUser` 占位），
  只有普通消息自动建好友关系，加密通话密文（SECURE1:）保持"无需加好友"；
  加密会话"经近场通信发送密文"可按账号定点投递。
- 加好友不再拦"该账号不存在"：本地版无用户目录服务，自动建占位资料行，跨设备扫码邀请可用。
- ProfileStore 对非本机未知账号显示账号短码，不再都叫"本地访客"；通信中心/我的页/加密会话
  加"复制我的账号"入口与说明。版本号 1.0.11-ui / versionCode 13。

## 1.0.12-ui 底层架构重构（core / data / UI 设计系统）
本轮不是修补单点功能，而是把散落在 39 个页面里的重复实现收进统一底座：

### core 层（新建 7 个类）
- **BaseActivity**：38 个页面统一基类。原来每页各自 `applyImmersive/applyTheme`、各自写返回键、
  各自 new Handler；现在 `super.onCreate()` 自动获得沉浸式、主题色板、RefreshBus 注册、
  统一 `UiKit.back`、`alive()` 生命周期守卫、`safe()` 异常兜底、`go()` 便捷跳转。
  同时删除 15 个页面里重复的 onBackPressed / toast / safe / alive 私有实现。
- **Icons**：统一矢量图标层。31 个语义图标在 64×64 网格上用同一线宽/圆角/抗锯齿自绘，
  按主题色着色并带 LRU 缓存；`Icons.of(title)` 按标题推断图标。
  彻底替换散落各页的 emoji / Unicode 符号（不同 ROM 渲染不一致、大小颜色乱）。
- **UiKit 设计系统升级**：`iconRow()` 带矢量图标徽标 + 94 处调用批量接入；
  card/row/header 统一 1px 描边与 16/18dp 圆角、标题加粗、右侧箭头、按压反馈；
  section 统一色条；empty 用矢量图标；新增 `Screen` 页面骨架（ScrollView+统一顶栏）。
- **Router**：31 条路由集中登记，跳转统一带动效偏好/异常兜底/Bundle 参数与 home 清栈顶；
  20 处裸 startActivity 收口。
- **Actions**：快捷菜单 10 个动作从 HomeActivity 的 switch 搬进动作表，
  快捷菜单/通信中心/工具箱/插件共用；菜单图标由 Icons 提供。
- **AppExecutors**：统一命名线程池 + 主线程 Handler，任务带异常兜底。
- **AppLog**：统一日志入口，13 处散落 Log.e 收口。
- **RefreshBus**：跨页刷新总线（弱引用+注销），数据写入后 emit 局部刷新，
  HomeActivity / ChatActivity 覆写 onRefresh 做增量刷新，不再只靠 onResume 全量重建 + 3 秒轮询。

### data 层（新建 DataHub）
所有功能代码只经 DataHub 读写：账号/好友、单聊收发与编解码、统一收件入口 `incoming()`、
群聊、话题、文件、加密会话密钥。收口了 20+ 处 DatabaseHelper 直调、Cursor 泄漏、
编解码口径不一致、占位用户/好友策略散落的问题；写入后统一 emit 刷新事件。
局域网 / 蓝牙 / 联网服务三大通道的收件全部改为一行 `DataHub.incoming()`；
ChatActivity、HomeActivity、群聊/话题/文件/收藏/加密会话页均改走仓储层。

### UI / 图标可视化
底部导航 6 个 tab 改用主题色矢量图标（选中态按主题色重绘 + 缩放/高亮背景）；
快捷菜单 10 项、工具箱、抽屉、我的页、通信中心、二维码中心等 94 处功能行统一图标行；
顶栏加渐变描边与右侧语义图标、卡片/按钮/分割线/空状态口径统一。
版本号 1.0.12-ui / versionCode 14。

## 1.0.13-ui · XML 架构版（按缺陷清单重构）
- **UI 形态改为 Java + XML**：新建 12 个 res/layout 布局（主界面 DrawerLayout 骨架、顶栏、底栏、tab、功能行、卡片、顶栏头、空状态、页面骨架、快捷弹窗、弹窗条目、气泡）与 8 个 drawable；`XmlUi` 负责 inflate，`UiKit` 的 card/row/iconRow/header/empty/screen 全部改为 XML 布局 + Java 绑定，94 处图标行、快捷菜单、底部导航、主界面骨架随之 XML 化。
- **稳定身份**：`Identity` 按 ANDROID_ID + 包名确定性派生账号，卸载重装/清数据不换号，旧账号数据自动迁移（修复安装级账号断层）。
- **协议层**：`Envelope`(YGE1 版本化信封：msgId/ttl/payloadType/crypto/size) + `DeliveryTracker`(去重、ACK 状态、可解释失败原因)。
- **密钥协商**：`Handshake` 提供 key_offer / key_ack 协商信封，可扫码、可复制、可经现有通道投递，不再只能手动导入。
- **动作信任域**：`ActionPolicy` 白名单 32 个动作、风险分级、来源校验（远程来源不得触发高权限动作）、二次确认标记与本地审计日志，接入 `PluginActions` 入口。
- **运行时自检**：`SelfCheckActivity` 逐项校验 XML 布局、core 类、inflate、图标、路由、稳定身份、信封往返、去重、协商、信任域、刷新总线、组件注册、通知权限、崩溃日志，可一键复制报告。
- 版本 1.0.13-ui / versionCode 15；仓库附 `docs/QQ微信架构与YUegChat对比分析.md`。

## 1.0.14-ui · 图标体系版（结合微信 / QQ 优化）
- **65 个矢量图标**：在原 31 个基础上补齐编辑、相册、装扮、云端、会员、备份、退出、chevron、菜单、关闭、图片、附件、视频、邮件、清空、名片、删除、导入导出、指南、商店、勾选、圆形、地球、皇冠、闪光、盾、统计、钻石、六边形、徽章、好友、相机等 34 个语义图标，统一 64×64 网格 / 线宽 4.2 / 圆角端点 / 主题色着色。
- **IconStamp 全局标准化器**：布局稳定后遍历视图树，把 TextView 前缀的 emoji / Unicode 几何符号剥离，改用矢量 compoundDrawable 左图标（不破坏 weight、gravity、点击事件与 XML 行结构）；动态列表由 GlobalLayoutListener 持续覆盖；`matchStrict` 严格语义匹配，避免误伤用户消息正文。
- **微信 / QQ 式行结构**：「我」页改分组列表（账号与资料 / 通信与联网 / 服务与设置），固定图标槽 + 统一 chevron；抽屉 Unicode 图标改矢量、行尾 › 改矢量 chevron、彩色 emoji 徽章改色板分色矢量徽章；个人资料页四宫格与 2 列网格改「图标在上、文字在下」矢量九宫格。
- 主题切换同步清空图标着色缓存与标准化记录；底部导航图标 24dp 统一网格、图文间距 3dp。
- 自检页新增图标体系、中文语义映射、标准化器 3 项运行时检查。

## 1.0.15-ui · 通信与二维码修复版
- **通信全链路修复**：新增 `TransportHub` 统一传输层。旧版 `DataHub.send / sendSecure / sendGroup` 只写本机库，聊天页/群聊页/加密会话页从不调用任何网络通道 —— 这是「联网/局域网/蓝牙/加密通话都没效果」的根因。现在落库后自动经局域网 UDP、蓝牙、TCP 客户端、HTTP 远端投递版本化信封；App 启动即自动拉起局域网监听、本机 TCP/HTTP 服务与蓝牙服务，无需手动点「启动」。
- **协议层落地**：`Envelope` 扩展 to/gid/msgId，`DeliveryTracker` 去重与可解释失败，`TransportHub.onRaw` 统一收件（目标过滤、群消息路由、ACK 回执、通知）；`DataHub.incomingGroup` 自动建镜像群并落群消息；四个收件侧全部接入；UDP 报文上限 1400→12000 以容纳信封 JSON 转义。
- **二维码全链路修复**：`QRIntent` 统一解析与执行，修掉旧 `teg[0-9]{8,}` 校验（现账号 `yg…`）与 `accountExists` 拦截导致的「扫了没效果」；内容改「中文可读说明 + 机读行」混合码，微信/浏览器扫出显示文本、本 App 扫一扫直接加好友/入群/导入密钥；`QRCodeGenerator` 改纯黑模块、logo 缩到 1/10、可切纯净码、整数倍缩放；保存改 PNG 无损（旧版 insertImage 写 JPEG）。
- **UI 继续优化**：微信/QQ 式气泡层级（我方主题渐变 + 白字、对方 XML 描边卡片）、群聊工具行改矢量图标 chip、群聊气泡统一、气泡宽度与可选中文本。
- 自检页新增统一传输层、路由信封、二维码链路 3 项运行时检查。

## 1.0.16-ui · 二维码标准编码器 + 功能精简版
- **二维码彻底换核**：弃用自研 `QRCode.java`（仅覆盖 v1–10、手写 RS/掩码，高版本与中文混合内容在 vivo 系统扫码器、微信、ZXing 相册识别上全部解不出），改用依赖中已有的 **ZXing `QRCodeWriter`** 工业级编码器：UTF-8、M 级纠错（容量大→版本低→模块更大更好扫）、4 模块静区、纯黑白整数倍模块、无中心 logo 遮挡。
- **生成即校验**：`QRCodeGenerator.decode()` 用 ZXing 标准解码器做往返验证（TRY_HARDER / PURE_BARCODE / 旋转兜底），二维码中心直接显示「标准解码器校验通过」；自检页新增真实解码往返检查，把「能不能扫」变成可验证结论。相册识别复用同一增强解码器。
- **可读码精简**：`QRIntent.readableAdd/readableGroup` 压到 40 字节内的短中文可读码，微信/浏览器扫出显示中文说明与账号，本 App「扫一扫」用正则提取账号/群号直接执行加好友、入群等动作；`parse` 支持任意行内嵌账号串。
- **PNG 无损保存**、二维码尺寸/版本信息展示、内容与校验结论同屏。
- **删除终端 / Shizuku / 插件功能**：移除 33 个相关源码文件（wireless 包、plugins 包、Toolbox、ShizukuTerminalActivity、Wireless/Shizuku 页、ShizukuManager/ApiHelper 等）、7 个 Activity 注册、WirelessAdbService、ShizukuClientProvider 与相关权限；Router 路由、Actions 动作表、抽屉/我页/动态页/聊天页入口、设置中心诊断全部清理；底部导航从 6 tab 收敛为微信式 5 tab（消息/联系人/社区/动态/我的）。
- 设置中心的「通道诊断」改为统一传输层状态 + 失败归因；崩溃日志改为就地查看，不再依赖工具箱。

## 1.0.17-ui · 统一弹窗 / 霓虹抽屉 / Rust 核心架构
- **统一弹窗 UI**：`Theme.YUegChat.Dialog.Alert` 让全部 `AlertDialog.Builder` 一次继承霓虹暗色卡片（`dialog_bg.xml`：#141A26 圆角 20dp + 青色描边 + 顶部渐变细线 + 青色按钮），修掉图一白底方块/灰开关/emoji 标题；新增 `CyberDialog` 统一组件（矢量图标槽、17sp 标题、✕ 关闭、可选中正文、渐变主按钮 / 描边次按钮），迁移扫码结果、群邀请、密钥、隐私设置、异常登录、通道诊断、崩溃日志、群成员、头像、搜索无结果等典型弹窗；隐私设置开关改主题色 tint。
- **抽屉改参考图风格**：霓虹外框（右侧圆角 + 描边 + 右缘发光带）、96dp 发光头像环、24sp 名字 + 渐变「专属」胶囊、「YuegChat账号」副标、20sp 大字签名 + 渐变编辑资料、6 枚发光徽章轮播 + 分页点 + 金框 VIP会员 + 红点、青色进度条；列表行改 34dp 发光图标槽 + 17sp 粗体 + 渐变分隔线 + chevron；退出登录红框 2dp 霓虹按钮。
- **Rust 架构落地**：新增 `rust/yuegchat-core`（cdylib + rlib，零业务逻辑依赖，仅 `jni-sys` 类型定义），纯 Rust 模块 `qr / identity / dedupe / palette`；`jni_bridge.rs` 导出 9 个 JNI 函数；Java 侧 `core/RustCore.java` 做安全包装（so 缺失自动 Java 兜底）。真实链路接入：`QRIntent.parse` 主路径走 Rust、`readableAdd/readableGroup` 由 Rust 生成、`DeliveryTracker.firstSeen` 去重下沉 Rust、`Envelope.newMsgId` 由 Rust 生成、`CyberDialog` 与抽屉发光色取自 Rust palette；自检页新增「Rust 核心层」10 项检查。
- CI 增加 `cargo test --release`（宿主机验证纯 Rust 逻辑）+ 4 个 Android ABI 交叉编译并产出 `libyuegchat_core.so` 到 jniLibs；自查断言 4 个 .so 与 JNI 类均存在。

## 1.0.18-ui · 流畅度 / 稳定性 / 精确路由 / 算法与加密升级
- **精确语义路由**：`rust/route.rs` 编译期字符串跳转表 + `core/Nav.java` 唯一权威映射，替换各页面 `label.contains("钱包")||contains("会员")||contains("装扮")` 的模糊匹配；「钱包→收付款」「会员中心→会员中心」「相册/收藏→相册与收藏」各自归位，未知入口明确提示而非猜页。so 未加载时 `RustCore.fallbackRoute` 提供等价精确表。
- **跳转安全**：39+ 处裸 `startActivity` 收敛到 `Router.start`（异常兜底），`Router` 补齐 9 条别名；`Actions.subs()` 与 labels/icons 同源，消除快捷菜单数组错位隐患；`CyberDialog.list` 逐项 Runnable 回调替代系统 `setItems`。
- **流畅度**：`core/FrameGuard` 节流 + 数据指纹，`onResume` 从无条件重建 5 页改为只刷当前可见页，RefreshBus 事件按类型精准失效；`ProfileStore` 加 12MB LRU 头像缓存（带 lastModified 键），避免每次刷新重复 decodeFile；12 处游标循环补 null 守卫。
- **加密系统**：`CryptoUtils` 升级 AES-256-GCM 认证加密（随机 12B IV + 16B salt + 128bit tag + AAD 版本域，包格式 `YG2:`），密钥经 Rust HKDF-SHA256 派生；设备主密钥由 SecureRandom 生成并存本机 prefs，废弃硬编码常量；兼容旧 AES-CBC 密文（含旧主密钥）与明文。端到端密文升级 `SECURE2:`（GCM）并兼容 `SECURE1:`，全通道识别同步；`SecureSession` 会话密钥落盘前用主密钥加密，不再裸存；指纹扩为 128bit 8 组。
- **算法算力**：Rust 核心新增 `crypto`（手写 SHA-256 / HMAC / PBKDF2 / HKDF / 常量时间比较）、`route`（精确跳转表）、`cache`（O(1) 读 / O(log n) 淘汰 LRU）、`index`（bigram 倒排检索与相关性打分）；JNI 导出 10 → 20 个；纯 Rust 自检 10 → 22 项（含 NIST/RFC 向量），自检页新增「加密系统」（GCM 往返 / 篡改拒绝 / 向量）与「精确语义路由」检查。

## 1.0.19-ui · 资料页入口修复 / 近场通道加固 / 后端服务代码
- **修复资料页「不见了」**：1.0.17 重写霓虹抽屉时漏挂头像行点击，导致 `UserProfileActivity` 唯一入口断开；现在头像行恢复点击（关抽屉 → 资料页），「我」页新增「我的资料」双入口。资料页账号信息 4 个迷你按钮、8 个网格按钮、3 个底栏按钮全部接入 `Nav` 精确路由（Rust `route.rs` + `fallbackRoute` 补齐「我的相册 / 我的收藏 / 个性装扮 / 云端装扮 / 文件中心 / 我的二维码 / 会员中心 / 系统设置 / 装扮 / 二维码 / 会员 / 开通会员 / 云端数据」别名）；资料页头像发光环、顶栏矢量图标与霓虹主题对齐。
- **局域网**：`LanHub` 接收缓冲 2048→65535（对齐 12000B 发件上限，修复长信封被截断成非法 JSON 收不到）；接收循环在 socket 关闭后退出避免空转烧 CPU；周期广播改 1 秒粒度、daemon 线程，stop 后不再留 15 秒僵尸。
- **蓝牙**：`BtHub` 保存 `BluetoothServerSocket` 引用，`stop()` 先关监听口 + `accept(2000)` 带超时退出；同一设备重复连接先踢旧 socket；发送改快照后在锁外做 IO，写阻塞不再卡住 UI 的连接数查询。
- **TCP 客户端**：`LocalNetworkClient` 增加 20s 心跳、keepAlive、断线有限次数（3 次、间隔 3s）自动重连（不递归无限重连）、日志脱敏（长文本只打长度摘要）。
- **算法/UI**：好友搜索命中按 Rust `index.score` bigram 相关性排序；`GroupCenter` 三处系统弹窗统一为 `CyberDialog`（列表 / 自定义 / 确认）。
- **后端代码**：新增 `backend/`（Python 零依赖主服务 + Rust 单文件版 + 自检脚本 + 对接文档），完全兼容 App 内置 HTTP 47832 / TCP 47833 协议与 `YGE1` 信封，密文 `YG2:`/`SECURE2:` 原样透传不解密。

## 1.0.20-ui · 弹窗统一 / 传输统计 / 带网站的后端
- **UI 细节**：新增 `ui/CyberBuilder`（AlertDialog.Builder 链式签名兼容层），把 31 处系统白底弹窗全部收敛到 `CyberDialog` 霓虹组件，页面业务代码零重写；`CyberDialog` 增加生命周期守卫（防 BadTokenException 闪退）、三按钮/表单消息组合、条目 emoji 智能前缀；表单里的 EditText 自动套暗色圆角输入框；`CyberAlert` 兼容旧 `create().getButton(-1)` 写法。
- **代码优化**：`DeliveryTracker` 状态表独立封顶（Rust 去重生效时 STATE 曾无限增长）；`CyberDialog` 按钮引用用 WeakHashMap 不泄漏 Activity。
- **算法算力**：Rust 核心新增 `metrics.rs`（64 槽环形滑动窗口 + EWMA 投递延迟，O(1) 记录）；JNI 导出 20→22，`TransportHub.deliver` 记录每次投递结果/耗时，「通信中心」状态矩阵展示统计；纯 Rust 自检 22→24 项。
- **后端带网站**：`backend/` 升级为「局域网消息中心」——`web/index.html|style.css|app.js` 霓虹暗色管理站点（概览卡片、canvas 实时速率图、在线设备、消息流、发送控制台、日志、TTL 配置，2 秒轮询，移动端自适应）；`server.py` 增加静态站点服务与 `/api/stats|/api/log|/api/send|/api/config|/api/clear`，原 HTTP/TCP 协议全兼容；`server.rs` 用 `include_str!` 把网站编进单文件二进制并对齐扩展接口；`test_backend.py` 19 项自检（含网站 3 项）本地与 CI 全通过。密文依旧原样透传不解密。

## 1.0.21-ui · 钱包 / 会员 / 聊天增强 / 云端数据后端
- **钱包系统**：数据库 v4 新增 `wallet_accounts` / `wallet_bills`；`WalletStore`（long 分存储、事务流水、余额不为负、单号幂等、充值/转账/消费/收款/奖励、积分、账单、`YUEGPAY` 码严格解析）；`WalletActivity` 钱包中心（余额大卡、4 宫格、账单明细、累计收支），`PayCodeActivity` 保留为收款码子页。
- **会员系统**：`member_state` / `member_orders`；`MemberStore`（8 级经验、每日签到双倍、积分兑换 3 档套餐、惰性过期、权益矩阵、开通记录）；`MemberCenterActivity` 重写为 VIP 卡 + 经验条 + 签到 + 套餐 + 权益 + 记录 + 装扮 + 数据入口。全程无真实扣费。
- **聊天系统（QQ/微信式）**：`ChatStore` + `message_meta`/`chat_settings` —— 草稿、置顶、免打扰、未读数、消息状态（发送中/已发送/已送达/已读）、2 分钟内撤回、引用回复、表情回应、长按消息菜单；`ChatActivity` 接入全部交互，`DataHub.incoming` 联动未读。不改 `messages` 表，历史数据零迁移。
- **云端数据后端**：`CloudSync` 客户端 + `backend/cloud_server.py`（47834，带网站 `cloud_web/`）+ `test_cloud.py` 16 项自检；快照含钱包/会员/装扮/会话设置，默认不含聊天明文，服务端原样存储不解密；App「云端数据」页可配置地址、上传、按快照恢复。「云端数据」路由从会员中心改为独立 `CLOUD`(25)。

## 1.0.22-ui · 根治「点功能就退出 App」 + 加密系统升级
- **崩溃根因**：主线程任何点击/生命周期/绘制回调抛未捕获异常，会冲出 `Looper.loop()` 触发系统默认处理器杀进程；旧 CrashHandler 还会 `killProcess` 重启，体感都是「莫名其妙退出」。后台线程崩溃同样由默认处理器杀掉整个进程。
- **根治**：新增 `core/MainLooperGuard`（主线程嵌套消息循环守卫，仅公开 API、无反射）——异常从内层 loop 抛出即被捕获、留痕、节流提示后继续 loop，主线程与 Activity 栈不死；生命周期类异常额外尝试回主页但绝不结束进程。`App.CrashHandler` 改为：非主线程异常只隔离记录 + toast、进程存活；不再 `killProcess` / `System.exit`。
- **统一留痕**：`core/CrashLog` 提供追加写（96KB 滚动截断）/读/清空/摘要/计数，设置页与「安全与诊断」页可查看、复制、清空。
- **加密系统**：Rust 核心新增 `seal.rs`（256 槽防重放窗口 + 5 分钟时间窗、FNV-1a 键压缩、HKDF 密钥链 ratchet、规范化会话 AAD），JNI 导出 22→26；`utils/MessageCipher` 实现 **SECURE3** 端到端认证加密（AAD 绑定双方账号字典序 + 时间戳、每条消息 HKDF 独立派生密钥、5 分钟窗口内去重）；`SecureCallActivity` 默认发 SECURE3，`MessageCodec`/`DataHub`/`Envelope`/`LocalNetworkServer`/`TransportHub`/Python·Rust 后端全链路兼容 SECURE3/SECURE2/SECURE1；`SecureSession.rotate` 支持双方各自轮换一次得到同一新密钥。纯 Rust 自检 24→26 项。
- **其他系统**：新增「安全与诊断」页（加密状态、主密钥指纹、会话密钥轮换、防重放拦截数、崩溃拦截数、日志查看/复制/清空、自检/通道/加密通话入口），路由 `SECURITY`(26)；消息免打扰联动通知（仍落库计未读、不弹通知）；后端自检扩到 20 项（含 SECURE3 透传）。

## 1.0.23-ui · 启动闪退根治 + X25519 密钥协商 + 钱包安全体系
- **启动卡顿后退回桌面**：`core/StartupGuard` —— 主线程阻塞看门狗（1.5s 心跳 / 4s 阈值）、启动阶段标记、连续 3 次启动失败自动进入安全模式（跳过局域网/蓝牙自动拉起、图标水印、启动动画）；`App.onCreate` 重排为「必需同步 → 可选延迟 1.8s」；`SplashActivity` 动画 3s→1.8s、点击跳过、降级时 700ms 且粒子 46→18、网格步长加大；`goHome` 幂等防重复 startActivity；`MainLooperGuard` 在 Looper 正常返回时退役，杜绝空转忙循环打满 CPU；`HomeActivity.onResume` 调 `markReady()` 清零计数。
- **更厉害的加密**：Rust 核心新增 `x25519.rs`（RFC 7748 纯 Rust 零依赖，51-bit limbs + Montgomery ladder，RFC 官方向量 + Alice/Bob 一致性 + 3 组附加向量 + 迭代向量共 8 组验证）；JNI 26→28 导出，自检 26→28 分。`YuegKeyExchange`：本机 X25519 身份密钥对（私钥 YG2 加密落盘）、`YUEGXPK:` 公钥码二维码/复制、ECDH → HKDF(规范化上下文) → 32 字节会话密钥（与 SECURE3 认证密文共用）、6 位 SAS 防中间人比对、密钥链轮换；新增「密钥协商」页（路由 27）。`AppLock`：PBKDF2-HMAC-SHA256 口令（4~12 位、5 次错误锁 60s）保护钱包/密钥/备份等敏感页，启用后 FLAG_SECURE 防截屏。
- **更完善钱包**：`WalletSecurity`（6 位支付口令 PBKDF2、单笔/日累计限额、错误冷却、统一授权 `authorize`）；`WalletStore` 增加 `YUEGPAY2` 签名收款码（HMAC-SHA256 由主密钥 HKDF 派生、10 分钟有效、nonce 防重放、常数时间验签）、红冲（反向流水+幂等）、账单类型/时间筛选、200 笔 JSON 导出、统计文本；`WalletActivity` 接入授权、筛选 5 类、导出、红冲、安全设置；`PayCodeActivity` 默认发签名码，旧 YUEGPAY 仍兼容。
- **其他修复**：通知点击直达对应会话；会话菜单新增「搜索本会话消息」（只过滤渲染不改库）；安全与诊断页展示 X25519 就绪、启动守卫状态、应用锁开关与日志管理。

## 1.0.24-ui · 快捷功能弹窗复原 + 退出路径收口 + 启动界面优化
- **UI 复原**：新建 `ui/QuickMenuDialog`，按原版截图 1:1 复刻「快捷功能」弹窗（dialog_bg 顶部缩进青紫渐变线、公文包图标 + ✕ 标题行、圆角内卡片列表、圆角描边「取消」），不再复用通用 CyberBuilder 路径，避免通用组件迭代把版式带偏；HomeActivity 删掉 35 行重复弹窗构造代码。
- **退出问题再收口**：崩溃主线程兜底移除 `FLAG_ACTIVITY_CLEAR_TASK`（清栈后新页没起来就会掉回桌面），统一走 `Router.home`（CLEAR_TOP|SINGLE_TOP）；`Router.home` 改为返回 boolean，`UiKit.back` 只在主页启动成功后才 finish 当前 task root；QRIntent 3 处裸 `startActivity` 全部收敛到 `Router.start`，至此全 App startActivity 只经 Router/Nav；`App` 增加前台 Activity 跟踪，`MainLooperGuard` 仅当前台无页面时才回主页，普通点击异常绝不碰 Activity 栈；`Actions.run` 350ms 防连点；路由键未命中由静默 return 改为明确提示。
- **全代码排查**：路由目标 38 个 Activity 全部在 Manifest 注册；清理 25 个文件的反编译残留注释（`loaded from` / `JADX WARN/INFO` / `decompiled incorrectly`，约 7KB）；Router 重复 ROUTES.put 去重（26 键）；`MessageCodec.decodeSecure` 冗余三元与无用参数删除；空 catch / 重复行 / 大文件审计完成，钱包表名列名与 `WalletSecurity` 一致。
- **启动界面优化**：Theme.Splash 首帧改用渐变 `splash_bg` 消除黑屏闪一下；Splash 总时长 1.8s→1.2s（降级 600ms）、点击跳过 +「轻触跳过」提示、看门狗降级后 300ms 自动放行；3D 绘制 30fps 节流、粒子 46→32（降级 14）、网格步长 56/72dp、六边形 Path 复用、光晕 RadialGradient 缓存，显著降低冷启动 GC 与绘制抖动。

## 1.0.25-ui · 参考架构补齐 + QQ 式快捷菜单
- **UI**：快捷功能弹窗从全屏霓虹 Dialog 改为锚定右上角 ＋ 的**白底圆角下拉卡片**（黑色矢量图标 + 16sp 黑字、无标题/副标题/取消按钮），对齐 QQ 图二版式；9 项动作不减，PopupWindow 随页面销毁收掉。
- **聊天/IM 架构**：`ProtocolPolicy`（前后台心跳 15/45s、指数退避重连、seq 与每对端水位）、`OfflineQueue`（失败入队 / 上线补发 / 100 条封顶）、Envelope 增加 `seq`/`hop` 与 `T_PEER` 公告。
- **加密/E2EE**：Rust 新增 `ratchet.rs`（对称棘轮、跳过密钥、MLS 风格群组 epoch、固定向量回归），JNI 28→31，Rust 自检 28→32；Java 侧 `RatchetSession` / `GroupEpoch` / `SecureSession.ratchetStep`。
- **Root/系统能力**：按用户要求**不恢复**终端/Shizuku/插件；`cap/CapabilityPolicy` 固定 su 关闭、系统状态写入禁止、危险命令黑名单与许可证边界。
- **自组网/离线通信**：`PeerDirectory`（账号↔地址解耦、地址可迁移）、`RelayRouter`（有限一跳中继 + 去重环路拦截）、离线存储转发接入 TransportHub/LanHub。
- 逐项对照与未做部分见 `docs/ARCH-对照与补齐.md`、`LICENSE-NOTICE.md`。

## 1.0.26-ui · 霓虹玻璃主题 + 3D 启动深度优化 + 稳定性加固
- **快捷菜单**：QQ 式锚定下拉改回图二霓虹配色——暗色圆角卡片、青紫渐变顶线、青色矢量图标、亮字+灰副标题+青 chevron、行间分割线与按压反馈；9 项动作不减。
- **深度 UI/图标/导航**：新增 `ui/GlassKit` 自绘玻璃叠层接入卡片、顶栏、底栏、抽屉与页面底层；`Icons` 补 GLASS/LIQUID/EFFECT；设置中心可循环「经典霓虹 / 毛玻璃 / 液态动态玻璃 / 动态特效」。
- **玻璃与动态特效**：纯 Canvas（半透明渐变 + 顶部高光 + 细描边 + 流动光斑 + 光带/扫描线），30fps 节流、遵守界面动效开关、启动降级自动静态化、页面暂停/销毁统一 pause/release。
- **3D 启动界面**：曲面渐隐网格、三层 Camera 旋转椭圆光环、液态光斑、近景粒子拖尾，保持 30fps 节流与生命周期清理。
- **莫名退出**：快捷菜单由「单个静态 PopupWindow」改为按 Activity 弱引用绑定，显示前校验 window token / isAttachedToWindow，销毁只收自己那一个；玻璃 animator 生命周期收口，clipPath 不支持的 ROM 降级矩形裁剪。

## 1.0.27-ui · 玻璃主题真正全局生效 + 外观引擎收口
**上一版为什么「优化和没优化一样」**：`GlassKit` 只装饰了 `UiKit.card/header/screen` 与 Home 少数容器，
而 44 个页面里上百处卡片是各 Activity 直接 `setBackgroundColor` / `GradientDrawable` 画的，
切换主题后绝大多数界面没有任何变化。这版推倒重来：

- 新增 `core/UiEngine`——全 App **唯一**外观入口：注册 `OnGlobalLayout` 监听 + 首帧 post，
  遍历 decorView 整棵视图树，对卡片型 View 用 `LayerDrawable` **保留原背景再叠玻璃层**，
  动态新增的列表项/气泡/弹窗内容也持续覆盖；同一次遍历完成图标标准化、字号与按压反馈。
- `GlassKit.overlay()` 用 tag 防重复叠加；`reconfigureAll()` 切主题即时重着色，无需 recreate；
  删掉散落在 UiKit/Home 的 6 处 `decorate`，规则只剩一套；PopupWindow 卡片单独手动装饰。
- 三档效果强度分级（0.75 / 1.15 / 1.45），液态光斑幅度、雾化浓度、光带速度与时长差异化，
  不再「三档看起来一个样」；修正 `LayerDrawable` 手动 setBounds 用父坐标导致玻璃层偏移的 bug。
- `IconStamp` 补全角 ＋ / 🔍 / ⌕ 与技术符号识别；`Icons.matchStrict` 补液态/特效语义；
  UiEngine 每次扫描都 apply，动态列表图标不再漏网。
- 移除了 scan 里的 `applyTheme`（每 220ms 清图标缓存会闪烁并触发 RefreshBus 递归）；
  预算 1600 节点 + 220ms 节流 + 弱引用表，避免全树遍历拖慢启动。
- 设置中心新增「重绘全部外观」入口并显示实际叠层数；切换主题即时全局生效且 toast 报出叠层数量；
  自检页改为校验 `overlayCount() > 4`，能直接看到「全局生效」而非只改了几个容器。

## 1.0.28-ui · 全局玻璃真透明 + 字号爆炸修复 + 主题扩容
**修复「大/特大字号点几下就把屏幕占满、调回标准也清不掉」**：
`applyTextScale` 旧实现是 `getTextSize() * s` 累乘，UiEngine 每 220ms 布局回调再乘一次，
且 s==1.0 直接 return 不恢复。改为用 `R.id.uiengine_tag` 保存「原始字号 + 上次应用值」，
基于原始值算目标、只在偏差 >0.5px 时才 setTextSize（幂等、不触发多余 layout 正反馈），
外部代码主动改字号时自动重设基准；标准档自动恢复原值，无需重开 App。

**玻璃真透明**：`overlay` 旧版把不透明原背景原样放进 LayerDrawable 第一层，下层被实色挡死
（图一资料页/抽屉不透）；现在先 `fadeCopy` 淡化原背景成半透明副本再叠玻璃，玻璃底色由
0xE2/0xD6 降到 0x92/0x84，背后内容真正透出。液态光斑混入冷白，消除琥珀橙主题下的棕黄浑浊块。

**色源统一**：`RustCore.accent()` 旧版返回 Rust 写死的青色，导致抽屉/CyberDialog/账户设置
在换配色后仍画青色，与其余页面混色不美观；改为跟随 `UiKit.accent()`，Rust 色板仅作兜底。

**弹窗瘦身**：宽度 0.78屏/310dp → 0.64屏/252dp，行 padding 11→7dp、字号 15→14sp、
图标 24→20dp，minWidth 260→216dp；顶线渐变改为跟随主题色。

**主题扩容**：强调色 6 → 10 套（+青柠黄/玫瑰金/深空紫/烈焰红），色板规则数据化；
玻璃档 4 → 5（+极光流光：HSV 多色光斑 + 斜向流光带，强度 1.75）。

**代码排查**：扫描期不再为整树 TextView 反复创建 tag 数组；修正 LayerDrawable 底层随主题
重新淡化；UI/图标/字号/玻璃规则继续单点收口在 UiEngine。

## 1.0.29-ui · 退出路径深度排查 + 毛玻璃模糊感 + QQ 式联系人导航
**莫名退出 App 全面排查（本轮重点）**，找到 4 类真实退出路径并全部收口：
1. **抽屉「退出登录」与账户设置两处 `268468224` = NEW_TASK|CLEAR_TASK**：先清空任务栈，
   目标页稍慢/失败就直接掉回桌面；`Nav.logout` 同样用 CLEAR_TASK + 裸 startActivity + 无条件 finish。
   全部改为 `CLEAR_TOP|SINGLE_TOP` + Router 安全启动，只有确认成功才收尾，统一走 `Nav.logout`。
2. **`CrashHandler` 把异常交回系统默认处理器**（唯一会杀进程的路径）：只要 60 秒崩溃计数 >3、
   home 恢复失败或 allowHomeRecovery 达上限就触发。现在守卫已安装时一律不交回，改为
   重新武装主线程守卫 + 留痕提示；`crashLoop` 落盘由 commit() 改 apply()，避免崩溃路径同步写盘 ANR。
3. **`MainLooperGuard` 内层 loop 退役后永久失去兜底**：新增 `rearm()` 与计数，异常/恢复路径重新武装。
4. **26 处裸 `finish()` 作为返回按钮**：二级页从通知/快捷菜单以 NEW_TASK 启动时是 task root，
   finish 即回桌面。批量收敛到 `UiKit.back`（前台页精确取、home 失败再降级普通启动、绝不「失败还 finish」）。

**玻璃模糊感**：纯 Canvas 拿不到下层像素做真高斯模糊，改用 3 层大半径低对比冷灰白径向渐变
把背景色块均匀化、边界柔化，加极淡磨砂细线；锐利描边/顶部高光 alpha 大幅下调，接近系统毛玻璃观感。
**动态特效不晃眼**：24fps 节流、动画时长 3.6~4.4s → 9~11s、光斑幅度/漂移速度减半、
光斑 alpha 46→22、光带 26→6、扫描线 18→5，极光流光同步降幅。

**头像与名字**：资料页名字 26→22sp 单行省略、账号 12sp 单行、签名 2 行省略、头像环跟随主题色；
文字区加局部柔和底衬，解决玻璃透明后下层文字透上来重叠；抽屉名字 24→21sp、品牌单行省略、
签名 20sp 单行 → 16sp 两行省略。

**联系人页仿 QQ**：页内标题 + 可交互搜索（即时过滤本地好友）、可关闭推荐条、新朋友/群通知入口、
分组/好友/群聊/频道/机器人/设备 六 tab、特别关心与我的好友可折叠分组并带真实计数，
群聊 tab 读 DataHub 真实群数。

**自检**：新增「退出路径守护」项，显示守卫安装状态、拦截与重新武装次数。
