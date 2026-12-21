# YUegChat 1.0.47 · YEC 全面加强 + YU盾 新系统

本版按真机反馈逐项修复，并把「后端接口预留」「设备环境防护」做成体系化模块。
版本：`1.0.47-ui` / `YEC/1.0.47` / `YUS/1.0.47`；同证书覆盖安装。

## 一、真机问题根因与修复

| 现象 | 根因 | 修复 |
|---|---|---|
| 付款码报「金额无效」 | `parseYuan("0.0")` 要求 `fen>0`，而付款码是 0 元身份凭证 | 允许 0 元，仅拒负数/超额 |
| 收款码报「YEC 签名校验失败，可能被篡改」 | 旧版用**本机设备主密钥**验 HMAC，扫码方与出码方是两台设备，密钥必然不同 → 跨设备码 100% 失败 | 本机码仍完整验签；跨设备码改「字段/账号/时效/nonce/签名格式」校验，标 `crossDevice`，签名核验留给后端接口 |
| 无法付款收款 | 扫到码只弹提示、要重新粘贴 | 扫码结果直达钱包并自动执行 `applyScanCode`；付款码→预填转账，收款码→本机记账（不结算） |
| 扫码成功后定格 | `CameraScanActivity.success()` 里 `releaseCamera()` 且 `done` 永为 true | 改 `pauseScanning()` 冻结一帧；弹窗关闭/焦点回归经 `resumeScanning()` 重置 done、预览、扫描线，回到 QQ/微信式连续扫码 |
| 双向看不到头像 | 资料卡只挂在 `YecSend.submit` 一条路径，且 `commitQuiet` 不触发前台重绘 | 传输层统一附带（10 分钟节流）+ 收件侧应答/请求卡 `YECV1R:` + 60 秒应答限流 + `RefreshBus` 前台重绘 |
| 通话有声音但嘈杂/断续/回音 | 无 AEC/NS/AGC；严格 seq 递增把 UDP 乱序帧全丢；UDP 收包节奏直接决定 `AudioTrack.write`；无去直流/限幅 | 系统音效器三件套；64 帧滑动窗口重排；60ms 抖动缓冲 + 独立播放线程 + PLC 衰减重复；一阶高通去直流/静音门/软限幅；8 帧播放缓冲；默认听筒减少回声 |

## 二、YEC 全面加强（第 16、17 组件）

- **YecBackendApi / YecBackend（第 16 组件，接口预留）**：用户要求「暂时没有做后端功能，接口预留在 YEC」。
  定义 `enabled / verifyPayCode / settle / accountDirectory / offlineRelay / mediaRelay / pushRegister`
  七个契约与 7 个端点常量（`/api/message`、`/api/pay/verify` …）。预留实现 `enabled()` 恒 false，
  所有调用返回「后端接口预留，暂未启用」，**不发起任何网络请求、不假装成功**。
  未来接入：实现 `YecBackendApi` 并 `YecBackend.setHolder(api)`，YEC 加密域与帧调度契约不动。
- **YecDeviceEnv 加强**：PATH 下 su/magisk、KSU/APatch/Magisk 特征路径与模块目录、
  `/proc/self/mounts` 只读挂载表、root 管理应用包名；新增 `rooted() / rootManager() / anomaly() / riskLabel()`，
  命中即显示「设备有 Root」「设备环境异常」。全部只读判断，不执行 su、不提权、不利用。
- **YU盾（第 17 组件）**：见下节。
- 组件安装 15→17，`ready` 需 17 个全成功；生产轻量自检、coverage/status、自检页、CI 断言同步。
- 静态审计 84 项、自检页 3 项新增检查（YU盾 / 后端预留 / 头像与连续扫码）。

## 三、YU盾（YUegChat Shield）体系

定位：**YEC 管「加密 + 响应式架构」，YU盾 管「跑在什么环境里、环境是否可信」**。

- `YuShieldPolicy`：风险权重、四级等级（安全/注意/异常·设备环境异常/高危）、
  FLAG_SECURE 与自动检测开关、高价值动作风险提示（只提示不阻断）
- `YuShield`：门面单例，聚合 `YecDeviceEnv`（root/异常）、`YecKeyVault`、`YecRuntime`、
  `YecBackend` 状态 → 风险分 0-100、命中清单、`guard(Activity)`、`advice()`、`selfTest()`
- `YuShieldReport`：纯本地文本 + JSON 报告，不含账号/密钥/设备标识
- `YuShieldActivity`：控制台（等级、报告、重新检测、防截屏、自动检测开关、复制报告）
- 入口：安全与诊断 →「YU盾 控制台」；Nav 新增 `YU_SHIELD=28`，Rust 路由表同步 `YU盾` 等别名
- 扩展位：新增风险项只需在 `YuShield.scan()` 加一条 `YuShieldReport.Item`；
  后续新系统可照 `init("…")` 组件契约挂进 `YecRuntime`，不影响现有 17 个组件

## 四、边界（如实说）

- 后端功能**确实没做**：结算、账号恢复、服务端离线存储、推送、媒体对象存储都只是接口占位；
  收付款仍是**本机记账、不结算**，跨设备码签名「待后端核验」。
- 根检测是启发式：有误报也可能被绕过，只提示+留痕，不阻断业务、不提权、不清理。
- YEC 仍是对称棘轮体系，无 DH 双棘轮/X3DH；无外部密码学审计。
- 资料卡需任一方先发一条消息（或收到消息触发应答）；控制报文有节流。
- VoIP 仍是 16kHz PCM（约 69KB/s），无 Opus/系统级来电推送；AEC 效果依赖 ROM 实现。
- 本版为 CI 编译 + 静态审计 + dex 断言验证，**未做真机双机联调**。

## 五、装机重点验证

1. 自检页三项新增全过；YU盾 控制台显示等级/命中项/报告；root 设备显示「设备有 Root · 设备环境异常」
2. 扫付款码 → 弹「识别到付款码」→ 向 TA 转账；扫收款码 → 去扫码收款 → 直接记账
3. 扫码结果弹窗关闭后相机继续识别（不再定格）；连续扫两张不同码
4. 双方各发一条消息后，聊天页与会话列表出现对方头像
5. 加密通话：诊断里 AEC/NS/AGC 状态、发/收帧与 PLC 计数；听筒/免提切换无回声
