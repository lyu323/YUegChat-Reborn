# YUegChat 1.0.49 · 真机反馈修复（升级异常 / root 检测 / 回音 / 钱包丢单 / YEC·YU盾 加强）

同证书覆盖安装。版本 `1.0.49-ui` / `YEC/1.0.49` / `YUS/1.0.49`。

## 一、每次更新新版本都有显示异常（图一~三）

真机自检是 54/56，失败两项是「生产轻量自检」「YU盾 设备与环境防护系统」，并连锁污染
「YEC/1 自研加密系统」「YEC 全栈自检」「评审整改」等一批展示项。三个根因：

1. **版本字面量写进 selfTest**：`YuShield.selfTest()` 判 `json().contains("YUS/1.0.47")`，
   升到 1.0.48 后必然失败 → `YecRuntime.productionCheck()` 连带失败 → 一炸一片。
   改为取 `VERSION` 常量；`YuShieldReport.json()`、`SelfCheckActivity` 的版本判据同样改常量。
2. **跨版本累计指标当健康判据**：`installFailures() == 0`（累计），覆盖安装后旧版残留
   「安装失败 3 / 生产自检失败 12」一直显示。健康判据改看本次运行 `installFailuresThisRun()`。
3. **指标不区分构建版本**：`YecMetrics` 新增版本分区 `build_version`，检测到版本变化时把
   失败类累计留痕归零（业务量累计保留），`persisted()` 附当前版本便于观测。

附带把 `Yec.java` 的「运行时安装就绪」从指标判据改成 `failedComponents().isEmpty()`，
彻底去掉历史计数对当前结论的影响。

## 二、root 环境检不出来 + 高危红字（图四~六）

真机 A 是 iQOO Neo8 + KernelSU「工作中[越狱模式]」LKM、超级用户列表里 YUegChat 有 ROOT，
旧版 YU盾 却显示「安全 · 风险分 5/100」；另一台显示「注意 · 17/100」也没定性为 root。

**根因**：KernelSU LKM / APatch / SukiSU 这类方案不落 `/system/bin/su`，`/data/adb/ksu`
对 untrusted_app 也常不可 stat，旧版那几条路径探测全部落空。

`YecDeviceEnv.detectRootDeep()` 新增三层**纯被动**探测（不执行 su、不提权、不读用户数据）：
- 已安装包名关键字：kernelsu / ksunext / sukisu / resukisu / magisk / apatch / supicker /
  zygisk / lsposed 等，并补齐 KSU-Next、SukiSU Nova、自选管理器等固定包名
- `/proc/self/maps` 注入痕迹：libksud / ksud / zygisk / riru / shamiko / suhide …
- 扩展痕迹路径：`/data/adb/ksu/.version`、`/dev/ksu`、`/vendor/lib64/libksud.so` 等

命中即 `rooted=true` + `rootManager=true` + `RISK_HIGH`，并把方案明细写进 `rootDetail()` 与快照。

**显示**：YU盾 把 root 直接定为 `LEVEL_HIGH`（不再被提示项加权稀释成「注意」），
`levelName` = 「高危环境 root（设备环境异常）」；控制台用**红色粗体 0xFFFF3C4D** 显示
「高危环境 root」并列出命中明细，状态/报告同步标注。

## 三、通话回音嘈杂

平台 `AcousticEchoCanceler/NoiseSuppressor/AGC` 在该机型全部不可用（诊断「平台未提供」），
旧版只剩一阶高通 + 固定 0.3 静音门，且 `enhance()` 采集与播放**共用一套滤波器状态**，
互相串扰引入金属嘈杂声，播放侧还被静音门压掉对端语音。

`VoipAudioEngine` 重做前后处理：
- 新增 `SoftwareAec`：NLMS 自适应 FIR（320 taps / 20ms 回声尾），播放帧作参考信号，
  采集帧逐样本估回声并减去；平台 AEC 生效时做轻度兜底
- 噪声底跟踪 + 平滑谱减（替代固定静音门）、半双工回声兜底（对端大声播放时压本端发送）、
  软件 AGC 向目标 RMS 缓慢收敛、软限幅保留
- 采集/播放滤波器状态分离；播放侧只去直流 + 限幅，不再做静音门
- 诊断新增「软件NLMS / 软件抑制 / 软件自适应 / 回声抑制 N 帧」

## 四、钱包转账与收付款码

### 方向修正（用户口径）
- **收款码** = 我向别人收钱，别人把钱转给我 → 别人扫我的收款码，对方是付款方
- **付款码** = 我向别人付钱 → 我出示付款码，别人扫后向我收款

旧版 `QRIntent.payment()` 两边完全反了：扫收款码给自己记收入、扫付款码让自己转账给对方。
现在：扫收款码 → `WalletActivity.applyScanCode()` 走标准在途转账（扣款给出码方）；
扫付款码 → `askReceiveFrom()` 填金额发 `YECTR1` 收款请求，等对方确认扣款后到账。
钱包快捷入口「扫码收款」改为「扫码付款」。

### 离线丢单（钱扣了没收到）
真因：`submitControl()` 只发一条 UDP 广播，YECT1 到账通知**不持久化、不重试、不等 ACK**；
接收方不在线 / 后台被滑 / 在后台收不到广播，报文直接消失，付款方已扣款还 toast「已发出」。

新增 `TransferLedger` 在途台账：
- 扣款同时落一条 PENDING（含完整 YECT1 报文体），登记失败自动红冲，绝不「扣了钱没台账」
- `retry()` 在 **App 启动、任意页面回前台、进钱包、手动「立即补投」** 时重投，每条 30s 节流
- 接收侧 `applyTransferNotice` 按 `YECT-单号` 幂等入账，回 `YECTA1` ACK；
  付款方收到 ACK 才置 CONFIRMED，重复投递不会重复加钱
- 24h 未确认自动红冲返还（`-REV` 幂等）；钱包页「在途转账与收款请求」可查看/补投/撤回
- Toast 改为「已扣款（在途 · 等待对方接收）」，不再谎报成功

`YECTA1`/`YECTR1` 已登记进控制报文白名单与占位符归一化，不会落库成 base64 乱码。

## 五、YEC / YU盾 加强
- 自检新增 4 项密码学契约 + 5 项自检页检查（升级修复 / 深度 root / 软件 AEC / 台账 / 报告一致）
- YU盾 沿用 1.0.48 的「环境异常 vs 运行时状态提示」分离，root 单独走高危红字通道
- 静态审计 95 项、CI dex 断言同步 1.0.49

## 六、边界
- root/模拟器检测仍是启发式：有误报也可能被绕过，只提示留痕、不阻断业务、不提权
- 软件 NLMS 是 DSP 近似，无法替代厂商级 AEC；蓝牙 SCO 与外放回声尾长时仍可能有残余
- 仍是本机记账、端到端对称棘轮、无结算后端；在途台账只解决「通知可达与账务对称」，不产生真实资金
- 本版为 CI 编译 + 静态审计 + dex 断言验证，**未做真机双机联调**

## 七、装机重点验证
1. 覆盖安装后自检页不再出现「生产轻量自检 / YU盾」异常，指标附版本分区
2. KernelSU 越狱模式那台：YU盾 红色「高危环境 root」+ 命中明细
3. 通话连蓝牙/外放：回音与底噪明显下降，诊断显示软件NLMS/回声抑制计数
4. 对方在后台/被滑掉时转账 → 对方上线自动补收入账；付款方显示「在途」而非「成功」
5. 扫收款码 = 我付款，扫付款码 = 我发起收款，方向不再颠倒
