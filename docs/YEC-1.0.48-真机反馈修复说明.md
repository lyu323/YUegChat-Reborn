# YUegChat 1.0.48 · 真机反馈修复（通话 / 头像 / 自检链 / YEC·YU盾 加强）

同证书覆盖安装。版本 `1.0.48-ui` / `YEC/1.0.48` / `YUS/1.0.48`。

## 一、通话（图一）

| 现象 | 根因 | 修复 |
|---|---|---|
| 对面挂断仍停在「通话已结束」 | `onSignal(HANGUP)` → `end()` → `fire()` 只改状态文字，Activity 不 finish | `VoipManager` 记 `remoteEnded` + `consumeRemoteEnd()`；通话页 `onState(IDLE)` 收到后展示结果 900ms 自动返回上一页，防重入 |
| 连了蓝牙音箱还是手机扬声器 | 音频面只有 `setSpeakerphoneOn`，从不探测输出设备 | 新增 `detectDevices/applyRoute/cycleAudioRoute`：蓝牙 SCO/A2DP 音箱耳机优先，其次有线耳机/USB，再听筒/扬声器；`startBluetoothSco()` + `setBluetoothScoOn()`；按钮改「音频输出」循环切换并显示当前路由 |
| AEC 关 / NS 关 / AGC 关、最近异常「采集返回 0」 | 真机平台未暴露音效器（isAvailable=false）；`read()==0` 偶发空帧被当异常记录 | 诊断区分「平台内置 / 平台未提供」，不再误读为故障；`VOICE_COMMUNICATION` 采集源仍启用系统通话处理；`read()==0` 不计异常，仅负值才记；stop 清状态。抖动缓冲/PLC/去直流/软限幅沿用 1.0.47 |

## 二、头像别扭（图二/三/四）

真因不是头像同步失败，而是 **LayoutParams 被覆盖成 WRAP_CONTENT**：
`ChatActivity.addBubble` 与 `HomeActivity.makeContactItem` 在 `addView` 后又调
`setLayoutParams(new LinearLayout.LayoutParams(-2,-2))`，有头像时 ImageView 按
Bitmap 原始像素撑开（96px+），无头像的默认渐变球仍是 32dp —— 同一列表大小悬殊、
气泡贴边，双机看起来就像「头像显示反了」。

- 新增 `ProfileStore.avatarView(c, account, px)`：有头像/默认球统一尺寸、统一圆形裁切
- 聊天页两处、会话行固定 `dp(32)/dp(48)` 尺寸 + margin，不再覆盖成 wrap
- 抽屉/联系人等其它调用点一并收敛到统一视图

附带修掉历史控制报文乱码：旧版 `YECT1:/YECV1:` 曾被加密落库，解密还原后直接渲染成
base64。新增 `MessageCodec.controlPlaceholder()`，对所有解码结果归一化成
`[转账通知] / [资料同步] / [通话信令] / [YEC 认证报文]`。

## 三、自检页一片「异常」（图五~八）

**连锁根因**：`YecRuntime.ready=false`。`ready` 原判定为
`installed>=17 && installFailuresThisRun()==0`，而「运行时安装就绪」「生产轻量自检」
等 7 项自检又依赖它/依赖 `installedCount()>=17`，于是单点未就绪 → 一炸一片。

- `ready` 改由**成功组件数**严格决定（`ready = installed >= 17`），去掉易残留的指标计数条件
- `init()` 记录**失败组件名单**，`installDetail() / failedComponents()` 写进 coverage/status 与自检页，下次能直接定位
- `YecBackend`（接口预留）与 `YuShield`（防护检测）属增强层，自检异常只留痕，**不再阻断整个 YEC 就绪**
- 自检项判据解耦为基础骨架阈值 `>=15` + 新增「17 组件全量就绪与失败名单」专项；`productionCheck` 去掉指标残留条件
- 新增三项自检页检查：17 组件就绪 / 对端挂断与蓝牙路由 / 头像统一与占位符

## 四、YU盾 与 YEC 加强

- **误报修复**：旧版把「运行时未就绪」按 W_CRYPTO=30 计入环境风险，导致未 root 的普通设备
  也显示「异常 · 设备环境异常 · 47/100」。现在 `envAnomaly` 与 `runtimeNotice` 分离：
  root / 调试注入 / 篡改痕迹才叫「设备环境异常」；组件链状态降级为「运行时状态提示」(W_NOTICE)，
  `abnormal()` 只由环境异常或高危驱动，报告附 `installDetail()`
- **防截屏一致性**：开关文案改读窗口实际 FLAG_SECURE；应用锁开启时全局防截屏不允许被 YU盾 清掉
  （安全不降级），显示「应用锁强制开启」
- 组件/自检/审计（89 项）/CI 断言同步到 1.0.48

## 五、边界

- 蓝牙路由依赖系统 SCO 支持与已配对设备；AEC/NS/AGC 由平台提供，本机不给音效器时无法强行开启
- 仍是本机记账、端到端对称棘轮、无 DH 双棘轮、无外部密码审计；后端只有接口预留
- 本版为 CI 编译 + 静态审计 + dex 断言验证，**未做真机双机联调**

## 六、装机重点验证
1. 对方挂断 → 通话页约 1 秒自动返回，不再定格
2. 连蓝牙音箱/耳机，通话页「音频输出」显示蓝牙，声音从蓝牙出；可循环切换
3. 聊天页与会话列表所有头像同尺寸圆形，不再一大一小；历史 YECT1/YECV1 气泡变占位符
4. 自检页原先那批「异常」应变「通过」，并显示 `17/17 组件 · 无失败组件`
5. YU盾 控制台：普通设备不再误报「设备环境异常」；root 设备仍明确显示
