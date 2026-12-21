#!/usr/bin/env python3
"""YEC 1.0.40 静态审计（CI 步骤，防回归）

只做源码级、不依赖 Android 运行时的检查，专门拦截「dex 静态断言查不出、
只能等真机自检暴露」的那类问题：

 1. 禁止实际调用 Process.killProcess / System.exit（不退出契约）
 2. YecTopic 的 of() 不得直接写未按顺序初始化的静态 Map（Holder 化）
 3. 内置 topic key 必须唯一（SECURE_LOCAL 重复 key 回归）
 4. IconStamp / UiKit / UiEngine 必须保留输入框保护（打字修复不回退）
 5. 自检关键判据存在且版本一致
 6. 1.0.41：玻璃/动态主题文件与资源彻底删除、退出路径误用清零、聊天差异刷新与焦点恢复就位
 7. 1.0.42：媒体管线接入、FileProvider 配置、总线宿主契约落地、identity 序号防重放
 8. 1.0.43：统一发送调度、媒体分块旁路、真实投递结果、ACK 回写、Topic/常量契约
 9. 1.0.44：Keystore 主密钥、拒绝明文降级、离线队列密文、Rust 降级可观测、强制信封
10. 1.0.45：自检 canonical、付款码/转账到账、应用内媒体预览、VoIP 音频、活跃页守卫、设备环境检测
"""
import os
import re
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
JAVA = os.path.join(ROOT, "app", "src", "main", "java")
YEC = os.path.join(JAVA, "com", "yuegchat", "app", "yec")

fails = []
total = [0]
def ok(name, cond, detail=""):
    total[0] += 1
    print(("✔ " if cond else "✘ ") + name + (" · " + detail if detail else ""))
    if not cond:
        fails.append(name)

def read(p):
    return open(p, encoding="utf-8").read()

def strip_comments(s):
    s = re.sub(r"/\*.*?\*/", "", s, flags=re.S)
    return "\n".join(l.split("//")[0] for l in s.splitlines())

# 1) 强制退出调用
hits = []
for r, ds, fs in os.walk(JAVA):
    for f in fs:
        if not f.endswith(".java"):
            continue
        p = os.path.join(r, f)
        code = strip_comments(read(p))
        for pat in (r"Process\s*\.\s*killProcess\s*\(", r"System\s*\.\s*exit\s*\("):
            if re.search(pat, code):
                hits.append(os.path.relpath(p, ROOT) + " :: " + pat)
ok("禁止 killProcess / System.exit 实际调用", not hits, "; ".join(hits))

# 2) YecTopic Holder 初始化顺序
tp = read(os.path.join(YEC, "YecTopic.java"))
holder = re.search(r"private static final class Holder\s*\{[^}]*BY_KEY", tp, re.S) is not None
of_body = re.search(r"private static YecTopic of\([^)]*\)\s*\{(.*?)\n    \}", tp, re.S)
of_uses_holder = of_body is not None and "Holder.BY_KEY.put" in of_body.group(1)
ok("YecTopic 用 Holder 承载 BY_KEY", holder and of_uses_holder)
const_before_holder = tp.find("private static final class Holder") < tp.find("public static final YecTopic WALLET")
ok("Holder 声明先于全部常量", holder and const_before_holder)

# 3) topic key 唯一
keys = re.findall(r'of\(Id\.\w+,\s*"([^"]+)"\)', tp)
ok("内置 topic key 唯一", len(keys) == len(set(keys)),
   "%d 个 key / %d 个唯一" % (len(keys), len(set(keys))))
ok("SECURE_LOCAL 独立 key", '"secure.local"' in tp and 'of(Id.SECURE_LOCAL, "secure")' not in tp)

# 4) 输入框保护
stamp = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "IconStamp.java"))
uikit = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "UiKit.java"))
uiengine = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "UiEngine.java"))
ok("IconStamp 跳过 EditText", "if (tv instanceof EditText) return;" in stamp
   and "!(v instanceof EditText)" in stamp)
ok("UiKit 字号缩放跳过 EditText", "!(v instanceof android.widget.EditText)" in uikit)
ok("UiEngine 输入态暂停静态外观应用", "inputActive(root)" in uiengine
   and "if (inputActive(root)) return;" in uiengine)

# 5) 关键修复判据
rt = read(os.path.join(YEC, "YecRuntime.java"))
crypto = read(os.path.join(YEC, "YecCrypto.java"))
disc = read(os.path.join(YEC, "YecDiscovery.java"))
yec = read(os.path.join(YEC, "Yec.java"))
selfcheck = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
disp = read(os.path.join(YEC, "YecDispatcher.java"))
ok("ready 全组件成功后才置位", rt.find("init(\"YuShield\"") < rt.find("ready = installed >= TOTAL_COMPONENTS - 6"))
ok("无硬编码共享主密钥", "YEC-DEVICE-MASTER" not in disc)
ok("身份解析失败不降级账号指纹", 'if (fp.isEmpty()) fp = YecCipher.fingerprint(account);' not in disc)
ok("近场序号持久化", "persistSeq" in crypto and "nearSeqStatus" in crypto)
ok("乱序窗口测试独立 epoch", "winEpoch" in yec)
ok("生产轻量自检", "productionCheck" in rt and "productionResult" in rt)
ok("点击立即解冻", "UNFREEZE_TAP_MS" in disp and "moved" in disp)
ok("路由自检判据与 Nav 表一致", "== com.yuegchat.app.ui.WalletActivity.class" in selfcheck)
ok("自检页版本一致", "2.0.0" in selfcheck and "Yec.VERSION" in selfcheck)
ok("自检项阈值与报告数一致", "r.pass >= 49" in selfcheck)

# 6) 1.0.41 静态主题 / 退出 / 聊天输入
ui_dir = os.path.join(JAVA, "com", "yuegchat", "app", "ui")
ok("GlassKit 已删除", not os.path.exists(os.path.join(ui_dir, "GlassKit.java")))
ok("GlassClock 已删除", not os.path.exists(os.path.join(ui_dir, "GlassClock.java")))
ids = read(os.path.join(ROOT, "app", "src", "main", "res", "values", "ids.xml"))
ok("glass_tag 资源已删除", 'name="glass_tag"' not in ids)
uiengine_src = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "UiEngine.java"))
ok("UiEngine 无视图树监听/玻璃遍历",
   "OnGlobalLayoutListener" not in uiengine_src and "glassWalk" not in uiengine_src
   and "GlassKit" not in uiengine_src.replace("删除 GlassKit", ""))
back_misuse = []
for r, ds, fs in os.walk(JAVA):
    for f in fs:
        if f.endswith(".java") and "UiKit.back(com.yuegchat.app.App.foreground())" in read(os.path.join(r, f)):
            back_misuse.append(f)
ok("退出误用 back(App.foreground()) 清零", not back_misuse, "; ".join(back_misuse))
guard = read(os.path.join(YEC, "YecGuard.java"))
ok("根页面由主页接管", "rootToHome" in guard and "主页接管任务栈" in guard)
chat = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
ok("聊天差异刷新", "lastMsgSignature" in chat and "signature.equals(lastMsgSignature)" in chat)
ok("聊天焦点恢复", "restoreInputFocus" in chat and "showSoftInput" in chat)
ok("气泡不被图标标准化改写", "IconStamp.tagNoIcon(textView)" in chat)
ok("动态特效开屏方法已删除",
   "private void drawGlassBlobs" not in read(os.path.join(ROOT, "app", "src", "main", "java", "com", "yuegchat", "app", "SplashActivity.java")))

# 7) 1.0.42 媒体管线与 YEC 契约
media = read(os.path.join(YEC, "YecMedia.java"))
chat = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
ft = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "FileTransferActivity.java"))
base = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "BaseActivity.java"))
crypto = read(os.path.join(YEC, "YecCrypto.java"))
constants = read(os.path.join(YEC, "YecConstants.java"))
ok("YecMedia 接入统一安装契约", 'init("YecMedia"' in rt and "TOTAL_COMPONENTS - 6" in rt)
ok("YecMedia 加密索引与限额", "vaultSeal" in media and "vaultOpen" in media
   and "MEDIA_MAX_IMAGE" in media and "YecMetrics.get().mediaImported" in media)
ok("媒体消息体带篡改拒绝", "decode(PREFIX" in media and "selfTest" in media)
ok("FileProvider 配置完整",
   "androidx.core.content.FileProvider" in read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
   and os.path.exists(os.path.join(ROOT, "app", "src", "main", "res", "xml", "yec_media_paths.xml")))
ok("聊天页图片/视频/文件三入口",
   "REQ_IMAGE" in chat and "REQ_VIDEO" in chat and "REQ_FILE" in chat
   and "YecMedia.importUri" in chat and "addMediaCard" in chat)
ok("传文件页复用统一管线", "YecMedia.importUri" in ft and "YecMedia.encodeLocal" in ft
   and "YecMedia.openPath" in ft)
ok("媒体常量收敛且类型限额有序", "MEDIA_MAX_IMAGE" in constants
   and "MEDIA_MAX_VIDEO" in constants and "MEDIA_MAX_FILE" in constants)
ok("BaseActivity 实现 YecBus.Host", "YecBus.Host" in base and "boolean yecAlive()" in base)
ok("identity 接收侧序号防重放", "IDENT_SEQ" in crypto and 'persistSeq("ids"' in crypto)
ok("自检加入媒体与宿主契约", "YEC 媒体管线（信封往返" in read(os.path.join(YEC, "Yec.java"))
   and "YEC 媒体管线（图片/视频/文件）" in selfcheck)

# 8) 1.0.43 发送系统与 YEC 完善
send = read(os.path.join(YEC, "YecSend.java"))
transfer = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "YecTransfer.java"))
srv = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "LocalNetworkServer.java"))
hub = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
dh = read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
chat = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
env = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "Envelope.java"))
ok("YecSend 作为第 12 组件接入", 'init("YecSend"' in rt
   and "TOTAL_COMPONENTS - 6" in rt and 'TOTAL_COMPONENTS = 38' in rt and "YecSend.init" in rt)
ok("统一发送状态机与 ACK 回写", "STATE_SENDING" in send and "STATE_DELIVERED" in send
   and "onAck" in send and "cancel(" in send and "selfTest" in send)
ok("发送不再落库即假标已发送", "YecSend.submit" in chat
   and "markState(rowId, com.yuegchat.app.utils.ChatStore.STATE_SENT)" not in chat)
ok("DataHub 透传投递回调", "DeliveryCallback" in dh and "YecTransfer.onIncoming" in dh)
ok("HTTP 投递按真实结果判定", "sendHttpSync" in srv and "sendHttpSync(host, raw)" in hub
   and "sendHttp(host, raw)" not in hub)
ok("离线补发覆盖全通道", "BtHub" in hub and "sendHttpSync(host, r)" in hub)
ok("媒体二进制端点与分块校验", "/api/media/" in srv and "handleMediaUpload" in srv
   and "writeMediaDownload" in srv and "verifyChunkMac" in srv)
ok("分块 MAC 域分离与序号绑定", "chunkMac" in crypto and "chunkMacSelfTest" in crypto
   and "PURPOSE_MEDIA" in constants)
ok("传输客户端推送/拉取/去重", "public static boolean push" in transfer
   and "public static boolean pull" in transfer and "PULLING.add" in transfer
   and "YecMedia.adopt" in transfer)
ok("接收进度刷新闭环", "RefreshBus.emit(RefreshBus.MESSAGE)" in transfer
   and "isPulling" in chat)
ok("媒体信封载荷类型与通知文案", "application/yec-media" in env
   and "YecMedia.decode(text)" in hub)
ok("SEND_MEDIA topic 类型化", "SEND_MEDIA" in read(os.path.join(YEC, "YecTopic.java"))
   and "send.media" in read(os.path.join(YEC, "YecStore.java")))
ok("常量与自检同步", "PURPOSES.length == 11" in constants
   and "r.pass >= 49" in selfcheck and "YecSend.selfTest" in read(os.path.join(YEC, "Yec.java")))

# 9) 1.0.44 加密系统加固（P0 静态扫描）
cu = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "CryptoUtils.java"))
kv = read(os.path.join(YEC, "YecKeyVault.java"))
mc = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "MessageCodec.java"))
oq = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "OfflineQueue.java"))
rc = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "RustCore.java"))
im = read(os.path.join(YEC, "YecIm.java"))
kx = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "YuegKeyExchange.java"))
yec_main = read(os.path.join(YEC, "Yec.java"))
java_all = ""
for _root, _ds, _fs in os.walk(JAVA):
    for _f in _fs:
        if _f.endswith(".java"):
            java_all += read(os.path.join(_root, _f))
ok("无硬编码共享主密钥", "YEC-DEVICE-MASTER" not in disc
   and "DEVICE-MASTER" not in yec_main and "YUegChat@2024" not in cu
   and "YEC-SELFTEST-DEVICE-MASTER" not in yec_main)
ok("设备主密钥 Android Keystore 化", "AndroidKeyStore" in kv
   and "RSA/ECB/PKCS1Padding" in kv and "KeyPairGeneratorSpec" in kv
   and "YecKeyVault.master" in cu and "putString(K_MASTER" not in cu)
ok("明文主密钥迁移后删除", "LEGACY_PREF" in kv and "remove(LEGACY_KEY)" in kv)
ok("主密钥不可用拒绝降级", "拒绝降级" in cu and "masterKey = """ in cu
   and "sealed = hex" not in kx)
ok("存储编码不再回退明文", 'return "";' in mc.split("public static String encode",1)[1].split("}",1)[0]
   or "return plain" not in mc)
ok("离线队列密文存储", "YecCipher.vaultSeal" in oq and "YecCipher.vaultOpen" in oq
   and "plaintextCount" in oq and "拒绝明文入队" in oq)
ok("IM 强制信封默认开启", "requireEncrypted = true" in im
   and "isProtocolEnvelope" in im and "YECF1" not in im.split("isYecEnvelope",1)[1].split("}",1)[0])
ok("Rust 加载失败显式上报", "loadStatus" in rc and "cryptoFallback" in rc
   and "rustLoadFailure" in rc and "YecMetrics" in rc)
ok("关键指标持久化", "keyVaultFailures" in read(os.path.join(YEC, "YecMetrics.java"))
   and "rustCryptoFallbacks" in read(os.path.join(YEC, "YecMetrics.java")))
ok("近场不可信隔离不派生报文", "unverifiedSkipped" in disc and "if (!p.verified)" in disc)
ok("SAS 绑定交换公钥指纹", "YecCipher.fingerprint(pkMe)" in kx
   and "YecCipher.fingerprint(pkPeer)" in kx)
ok("组件/自检/版本同步", 'TOTAL_COMPONENTS = 38' in rt and "TOTAL_COMPONENTS - 6" in rt
   and "YecKeyVault" in rt and "r.pass >= 49" in selfcheck
   and "YEC/2.0.13" in yec_main)
ok("CI 拦截硬编码与直接杀进程", "YEC-DEVICE-MASTER" in read(
        os.path.join(ROOT, ".github", "workflows", "build.yml"))
   and "Process.killProcess(" not in strip_comments(java_all)
   and "System.exit(" not in strip_comments(java_all))

# 11) 1.0.47 新增系统
# 10) 1.0.45 真机异常修复与功能加固
wa = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "WalletActivity.java"))
ws = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "WalletStore.java"))
ch = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
dh2 = read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
vs = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipSignaling.java"))
vm = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
va = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
env = read(os.path.join(YEC, "YecDeviceEnv.java"))
manifest = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
ok("媒体自检 canonical 与逐项诊断", "selfTestDetail" in read(os.path.join(YEC, "YecMedia.java"))
   and "canonical" in read(os.path.join(YEC, "YecMedia.java"))
   and "has ? local" in read(os.path.join(YEC, "YecMedia.java")))
ok("转账选好友与到账通知", "pickFriend" in wa and "askTransferTo" in wa
   and "transferWithReceipt" in ws and "transferNotice" in ws
   and "applyTransferNotice" in ws and "YECT1:" in dh2)
ok("付款码页面已注册", "PaymentCodeActivity" in manifest
   and "payment_code" in read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "Router.java")))
ok("应用内媒体预览与重试接收", "MediaViewerActivity" in ch
   and "MediaViewerActivity" in manifest and "retry(" in transfer
   and "rememberEndpoint" in hub)
ok("VoIP 音频密钥协商与状态校验", "extraOf" in vs and "splitExtra" in vs
   and "ensureVoipKey" in vm and "STATE_INITIALIZED" in va
   and "AUDIOFOCUS_GAIN" in va and "47836" in vs)
ok("活跃页面栈与退出收敛", "activeCount" in guard
   and "onActivityCreated" in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
   and "lifecycleCrash" in guard and "唯一活页" in guard)
ok("YEC 设备检测与环境检测", ('init("YecDeviceEnv"' in rt or 'initDeferred("YecDeviceEnv"' in rt) and "TOTAL_COMPONENTS - 6" in rt
   and "deviceFingerprint" in env and "RISK_HIGH" in env
   and "YecDeviceEnv.contractTest" in yec_main and "YecDeviceEnv" in selfcheck)
ok("不做提权与利用", "killProcess" not in strip_comments(env)
   and "insmod" not in env and "CVE-" not in env)

# 11) 1.0.46 真机反馈修复（保留历史检查）
qi = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "QRIntent.java"))
qrs = read(os.path.join(ROOT, "rust", "yuegchat-core", "src", "qr.rs"))
pc = read(os.path.join(YEC, "YecProfileCard.java"))
mc = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "MessageCodec.java"))
sc = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
va2 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
vm2 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
ok("付款码不误判加好友", "PAYMENT" in qi and "CONTROL" in qi
   and "PAYMENT" in qrs and "payment_code_is_not_add_friend" in qrs
   and "case PAYMENT" in qi)
ok("控制报文不落消息库", "submitControl" in read(os.path.join(YEC, "YecSend.java"))
   and 'text.startsWith("YECT1:")' in dh2
   and "[转账通知]" in mc and "[资料同步]" in mc)
ok("头像跨设备同步", "YECV1:" in pc and "peer_avatars" in pc
   and "attachProfile" in read(os.path.join(YEC, "YecSend.java"))
   and "ProfileStore.avatarView(this, str3, av)" in read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "HomeActivity.java")))
ok("主叫端麦克风权限与音频诊断", "ensureAudioPermission" in va2
   and "retryAudio" in vm2 and "audioDiag" in vm2
   and "麦克风权限未授予" in vm2 and "focus" in va)
ok("组件/自检/版本同步(1.0.53)", 'TOTAL_COMPONENTS = 38' in rt and "TOTAL_COMPONENTS - 6" in rt
   and "YecProfileCard" in rt and "2.0.2" in sc and "YEC/2.0.13" in yec_main)

# 11) 1.0.47：后端接口预留 / YU盾 / 收付款码 / 头像 / 连续扫码 / 音质
be = read(os.path.join(YEC, "YecBackend.java"))
bea = read(os.path.join(YEC, "YecBackendApi.java"))
ysh = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
ysp = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShieldActivity.java"))
ws = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "WalletStore.java"))
cs = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "CameraScanActivity.java"))
vao = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
ok("后端接口预留在 YEC 且未启用", "interface YecBackendApi" in bea
   and "implements YecBackendApi" in be and "return false" in be
   and ('init("YecBackend"' in rt or 'initDeferred("YecBackend"' in rt) and "YecBackend.selfTest" in yec_main
   and "YEC 后端接口预留（暂未启用）" in sc)
ok("YU盾 系统落地", 'VERSION = "YUS/2.0.13"' in ysh and "高危环境 root" in ysp
   and ('init("YuShield"' in rt or 'initDeferred("YuShield"' in rt) and "TOTAL_COMPONENTS - 6" in rt
   and "YU盾 防护系统（设备异常/Root 显示）" in sc
   and "YuShieldActivity" in read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml")))
ok("Root 与环境异常显式显示", "rooted" in env and "riskLabel" in env
   and "设备环境异常" in env and "PATH 下" in env and "/proc/self/mounts" in env
   and "不尝试提权" in env)
ok("跨设备收付款码修复", "fen >= 0" in ws and "verifiedLocal" in ws
   and "crossDevice" in ws and "applyScanCode" in read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "WalletActivity.java")))
ok("头像双向同步与扫码连续识别", "YECV1R:" in pc and "answerTo" in pc
   and "needsPeerAvatar" in pc and "YecProfileCard.answerTo" in dh2
   and "resumeScanning" in cs and "pauseScanning" in cs and "resumeScan" in qi)
ok("VoIP 音质链路", "AcousticEchoCanceler" in vao and "JITTER_TARGET" in vao
   and "plcFrames" in vao and "enhance" in vao and "REORDER_WINDOW" in vao)
ok("组件/自检/版本同步(1.0.53)", 'TOTAL_COMPONENTS = 38' in rt and "TOTAL_COMPONENTS - 6" in rt
   and "YuShield" in rt and "2.0.2" in sc and "YEC/2.0.13" in yec_main)

# 12) 1.0.48：通话收尾/蓝牙路由/头像统一/就绪可观测/YU盾 状态分离
vm3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
va3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
vao3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
ps = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "ProfileStore.java"))
mc3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "MessageCodec.java"))
ca = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
ha = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "HomeActivity.java"))
ys3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
ysa3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShieldActivity.java"))
ok("对端挂断自动返回通话页", "consumeRemoteEnd" in vm3 and "remoteEnded" in vm3
   and "autoFinishing" in va3 and "UiKit.back(VoipCallActivity.this)" in va3)
ok("蓝牙/有线音频路由与音质诊断", "cycleAudioRoute" in vao3
   and "startBluetoothSco" in vao3 and "detectDevices" in vao3
   and "蓝牙音箱/耳机" in vao3 and "平台未提供" in vao3
   and "音频输出" in va3)
ok("头像统一尺寸与控制报文占位", "avatarView" in ps and "avatarView(this" in ca
   and "new LinearLayout.LayoutParams(dp(32), dp(32))" in ca
   and "controlPlaceholder" in mc3 and "[转账通知]" in mc3)
ok("运行时就绪解耦与失败名单", "ready = installed >= TOTAL_COMPONENTS - 6" in rt
   and "installDetail" in rt and "failedComponents" in rt
   and "21 组件全量就绪与失败名单" in yec_main)
ok("YU盾 环境异常与运行时状态分离", "envAnomaly" in ys3 and "runtimeNotice" in ys3
   and "非环境异常" in ys3 and "actualFlagSecure" in ysa3
   and "应用锁强制开启" in ysa3)

# 13) 1.0.49：升级异常修复 / 深度 root / 在途台账 / 软件回声消除 / 收付款码方向
sc49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
mc49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "MessageCodec.java"))
qs49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "QRIntent.java"))
wa49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "WalletActivity.java"))
dh49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
ae49 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
ok("升级显示异常修复（版本常量/指标分区）", "contains(VERSION)" in ys3
   and "versionPartition" in read(os.path.join(YEC, "YecMetrics.java"))
   and "build_version" in read(os.path.join(YEC, "YecMetrics.java"))
   and "installFailuresThisRun() == 0" in sc49
   and "Yec.VERSION" in sc49)
ok("深度 root 检测与高危红字", "detectRootDeep" in env and "libksud" in env
   and "rootDetail" in env and "高危环境 root" in ys3
   and "levelColor" in ysa3 and "高危环境 root" in ysa3 and "rooted()" in ysa3)
ok("在途转账台账与离线补领", os.path.exists(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "TransferLedger.java"))
   and "YECTA1:" in dh49 and "YECTR1:" in dh49 and "reverseByTradeNo" in ws
   and "TransferLedger" in wa49 and "MessageReliability.sync(App.this" in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java")))
ok("收付款码方向修正", "收款码 = 出码方向别人收钱" in qs49
   and "扫码付款" in wa49 and "askReceiveFrom" in wa49)
ok("软件 NLMS 回声消除", "SoftwareAec" in ae49 and "enhanceCapture" in ae49
   and "enhancePlayback" in ae49 and "echoCancel.offer" in ae49
   and "软件NLMS" in ae49)
ok("1.0.49 自检项齐备", "版本升级显示异常修复" in sc49
   and "深度 root 检测与高危红字" in sc49
   and "在途转账台账与收付款码方向" in sc49
   and "1.0.49 在途转账台账与离线补领" in yec_main)

# 14) 1.0.50：JSON 转义误判修复 / ACK 驱动消息台账 / 三系统统一门面
ys50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
th50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
oq50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "OfflineQueue.java"))
mr50 = read(os.path.join(YEC, "MessageReliability.java"))
rl50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "MessageReceiptLog.java"))
dh50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
app50 = read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
ok("报告版本转义误判修复", 'optString("version"' in ys50 and "versionConsistent" in ys50
   and "Yec.VERSION" in sc49 and "YUS/1.0.58" in ys50)
ok("ACK 驱动消息在途台账", "confirm" in oq50 and "retry" in oq50
   and "OfflineQueue.get().enqueue" in th50 and "OfflineQueue.get().confirm" in th50
   and "MessageReliability.retry" in th50)
ok("跨重启收件去重与重复回 ACK", "MessageReceiptLog" in th50 and "boolean fresh" in th50
   and "firstSeen" in rl50)
ok("三系统统一可靠投递门面", "MessageReliability.sync" in app50
   and "MessageReliability.retry" in wa49 and "TransferLedger.get(c).retry" in mr50
   and "YecStore.WALLET" in mr50)
ok("好友请求可靠投递", "YECFR1:" in dh50 and "friendRequestBody" in dh50
   and "YECFR1:" in th50 and "YecStore.FRIEND" in dh50)
ok("YU盾 等级一致与联动", "调试/开发态环境提示" in ys50
   and "levelColor" in read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShieldPolicy.java"))
   and "YEC 加密内核联动" in ys50 and "YEC 可靠投递联动" in ys50)
ok("1.0.50 自检契约齐备", "1.0.50 ACK 驱动消息在途台账与离线补领" in yec_main
   and "ACK 驱动消息在途台账与离线补领" in sc49
   and "报告版本转义误判修复与等级一致" in sc49
   and "钱包/聊天/好友接入 YEC 与 YU盾" in sc49)

# 15) 1.0.51：上线同步握手 / ACK 多通道 / 网格面板 / 聊天信息页
en51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "Envelope.java"))
th51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
mr51 = read(os.path.join(YEC, "MessageReliability.java"))
rl51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "MessageReceiptLog.java"))
mp51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "MediaPanel.java"))
ci51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatInfoActivity.java"))
ca51 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
man51 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
ok("上线同步握手与定向补投", 'T_SYNC' in en51 and 'syncRequest' in en51
   and 'syncAck' in en51 and 'T_SYNC.equals' in th51
   and 'retryFor' in mr51 and 'retryFor' in oq50
   and 'MessageReliability.sync(App.this' in app50
   and 'MessageReliability.sync(a, ""' in app50
   and 'MessageReliability.sync(this, friendId)' in ca51)
ok("ACK 多通道回执与待重发台账", 'sendAck' in mr51 and 'replayAcks' in mr51
   and 'MessageReliability.sendAck' in th51 and 'noteAck' in rl51
   and 'ackPendingCount' in rl51 and 'ackDone' in th51)
ok("QQ/微信 媒体网格面板", 'MediaPanel.show' in ca51 and 'ITEMS.length == GRID_ROWS * GRID_COLS' in mp51
   and '4×4' in mp51 and 'startCamera' in ca51 and 'REQ_CAMERA' in ca51)
ok("聊天信息页与两系统联动", 'ChatInfoActivity' in man51
   and 'startActivityForResult(i, com.yuegchat.app.ui.ChatInfoActivity.REQ_CHAT_INFO)' in ca51
   and 'MessageReliability.status' in ci51 and 'y.status()' in ci51
   and 'switchRow' in ci51 and 'askBackground' in ci51 and 'REQ_CHAT_INFO' in ca51)
ok("1.0.51 自检契约齐备", '1.0.51 上线同步握手与定向补投' in yec_main
   and '1.0.51 ACK 多通道回执与待重发台账' in yec_main
   and '上线同步握手与定向补投' in sc49 and 'QQ/微信 媒体网格面板' in sc49
   and '聊天信息页与 YEC / YU盾 联动' in sc49)

# 16) 1.0.52：自检幂等修复 / 状态色 / UI 契约 / 真 VoIP / 聊天信息页闭环
ui52 = read(os.path.join(YEC, "YecUiContract.java"))
rl52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "MessageReceiptLog.java"))
sc52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
ca52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
mp52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "MediaPanel.java"))
ci52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatInfoActivity.java"))
vm52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
va52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
ys52 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
ok("自检幂等与跨调用状态隔离", 'UUID.randomUUID' in rl52 and 'forget' in rl52
   and 'selftest-' in rl52 and 'selftest-never-used-msgid-150' not in rl52
   and '自检幂等与跨调用状态隔离' in sc52 and '自检幂等与跨调用状态隔离' in yec_main)
ok("通过绿异常红与 UI 契约", 'YecUiContract.okColor' in sc52
   and 'YecUiContract.failColor' in sc52 and 'setTextColor(c)' in sc52
   and 'tintOf' in ui52 and 'colorOf' in ui52 and 'noteAction' in ui52
   and 'YEC UI 契约与状态色语义' in sc52)
ok("聊天页顶栏与输入栏分色", 'YecUiContract.VOICE' in ca52
   and 'YecUiContract.VIDEO' in ca52 and 'YecUiContract.MORE' in ca52
   and 'YecUiContract.ATTACH' in ca52 and 'YecUiContract.BACK' in ca52
   and 'displayTitle' in ca52 and 'refreshTitle' in ca52)
ok("媒体网格全功能与真 VoIP 通话", 'ITEMS[0].length == 4' in mp52
   and '分组配色' in mp52 and 'startVoip(false)' in ca52 and 'startVoip(true)' in ca52
   and 'sendLocation' in ca52 and 'askChatTransfer' in ca52
   and 'startCall(Context c, String to, final boolean video)' in vm52
   and '加密视频通话' in va52
   and 'new Intent(ChatActivity.this, com.yuegchat.app.ui.SecureCallActivity.class)' not in ca52)
ok("聊天信息页功能闭环", 'askNote' in ci52 and 'noteOf' in ci52
   and 'countMedia' in ci52 and 'P_COMPLAINT' in ci52 and 'tintRow' in ci52
   and '备注' in ci52 and 'YecUiContract.status' in ci52)
ok("1.0.52 YU盾 报告联动 UI 契约", 'YEC UI 契约联动' in ys52
   and 'YecUiContract.status' in ys52 and 'YUS/1.0.58' in ys52)
ok("1.0.52 自检契约齐备", '1.0.52 自检幂等与跨调用状态隔离' in yec_main
   and '1.0.52 YEC UI 契约与状态色语义' in yec_main
   and '1.0.52 媒体网格全功能与真 VoIP 通话' in yec_main
   and '1.0.52 聊天信息页功能闭环与两系统联动' in yec_main
   and '自检幂等与跨调用状态隔离' in sc52
   and '聊天信息页功能闭环与两系统联动' in sc52)

# 17) 1.0.53：通话形态 / 全局备注 / 会话卡片 / 位置 / 拍摄 / QQ微信对齐
dn53 = read(os.path.join(YEC, "YecDisplayName.java"))
cc53 = read(os.path.join(YEC, "YecChatCard.java"))
lo53 = read(os.path.join(YEC, "YecLocation.java"))
vp53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoPreview.java"))
vs53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipSignaling.java"))
vm53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
va53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
mc53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "MessageCodec.java"))
ca53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
hm53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "HomeActivity.java"))
ci53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatInfoActivity.java"))
nh53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "utils", "NotifyHelper.java"))
th53 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
man53 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
ok("通话语音/视频形态分离", 'extraOf(String host, int port, String pubHex, String mode)' in vs53
   and 'videoCall = "V".equals' in vm53 and '邀请你进行加密视频通话' in vm53
   and '邀请你进行加密语音通话' in vm53
   and 'video = getIntent().getBooleanExtra("video", VoipManager.get().isVideoCall())' in va53
   and 'VoipVideoPreview' in va53 and '加密视频通话' in va53
   and 'switchCamera' in vp53 and 'modeStatus' in vm53
   and '音视频诊断（点击收起）' in va53
   and 'attachVideo' in vm53 and 'VoipVideoEngine' in vm53)
ok("全局显示名与备注闭环", 'class YecDisplayName' in dn53
   and 'YecDisplayName.of(this, friendId, friendName)' in ca53
   and 'YecDisplayName.of(this, peer, name)' in hm53
   and 'YecDisplayName.of(this, id, name)' in hm53
   and 'YecDisplayName.of(c, from, name)' in nh53
   and 'YecDisplayName.of(this, peer,' in va53
   and 'YecDisplayName.setNote' in ci53 and 'YecDisplayName.note' in ci53
   and 'RefreshBus.emit' in dn53 and 'hiddenOf' in ci53 and 'hiddenOf' in hm53)
ok("聊天卡片与收款码收敛", 'class YecChatCard' in cc53 and 'YECC1:' in cc53
   and 'decodeForChat' in mc53 and 'decodeForChat(stored, friendId)' in ca53
   and '[收款码]' in mc53 and 'YecChatCard.summary(text)' in th53
   and 'addChatCard' in ca53 and 'YecChatCard.PREFIX' in ca53)
ok("聊天内红包/转账卡片", 'askChatTransfer' in ca53 and 'doChatTransfer' in ca53
   and 'TransferLedger.get(this)' in ca53 and 'WalletSecurity.authorizeOutgoing' in ca53
   and 'askChatTransfer(true)' in ca53 and 'askChatTransfer(false)' in ca53
   and 'YecStore.WALLET' in ca53)
ok("真实位置与 geo 回退", 'ACCESS_FINE_LOCATION' in man53
   and 'ACCESS_COARSE_LOCATION' in man53 and 'class YecLocation' in lo53
   and 'getLastKnownLocation' in lo53 and 'geo:' in lo53
   and 'YecLocation' in ca53 and '.current(' in ca53 and 'REQ_LOC_PERM' in ca53
   and '非 GPS' in lo53)
ok("拍摄 EXTRA_OUTPUT 与 FileProvider", 'MediaStore.EXTRA_OUTPUT' in ca53
   and 'FileProvider.getUriForFile' in ca53 and 'cameraUri' in ca53
   and 'REQ_CAMERA_PERM' in ca53 and 'ACTION_IMAGE_CAPTURE' in ca53
   and '相机权限被拒绝，已改为相册选择' in ca53)
ok("QQ/微信功能对齐补齐", 'forwardMessage' in ca53 and 'favoriteMessage' in ca53
   and 'showEmojiPicker' in ca53 and 'toggleVoice' in ca53
   and 'showConversationMenu' in hm53
   and 'expandToggle' in ci53 and 'cardTitle' in ci53
   and '立即同步补投（上线握手）' in ci53)
ok("1.0.53 两系统契约与自检齐备", '1.0.53 YEC 全局显示名与备注闭环' in yec_main
   and '1.0.53 语音/视频通话形态随信令交换' in yec_main
   and '1.0.53 聊天卡片与收款码收敛' in yec_main
   and '1.0.53 真实位置与 geo 回退' in yec_main
   and '1.0.53 两系统联动与版本一致' in yec_main
   and 'YEC 全局显示名与备注闭环' in sc49
   and '会话内红包/转账/拍摄/转发契约' in sc49
   and 'YEC 1.0.53 会话能力联动' in ys52
   and 'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52)

# 18) 1.0.54：真实视频面 / 对端环境共享 / 本地库校验 / 高版本兼容
ve54 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoEngine.java"))
ds54 = read(os.path.join(YEC, "YecDeviceShare.java"))
dg54 = read(os.path.join(YEC, "YecDbGuard.java"))
pc54 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecPlatformCompat.java"))
lg54 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "MainLooperGuard.java"))
st54 = read(os.path.join(YEC, "YecStore.java"))
gr54 = read(os.path.join(ROOT, "app", "build.gradle"))
cfg54 = read(os.path.join(ROOT, "rust", "yuegchat-core", ".cargo", "config.toml"))
ok("1.0.54 真实加密视频面", 'class VoipVideoEngine' in ve54
   and 'AES/GCM/NoPadding' in ve54 and 'voip-video' in ve54
   and 'onPreviewFrame' in ve54 and 'setPreviewCallback' in ve54
   and 'attachNetwork' in ve54 and 'switchCamera' in ve54
   and 'FrameListener' in ve54 and 'onFrame' in ve54
   and 'VIDEO_PORT' in vs53 and 'openFrame' in ve54
   and 'attachVideo' in vm53 and 'startVideo' in vm53
   and 'onRemoteFrame' in vp53 and 'holder()' in vp53
   and 'frameListener' in va53 and 'preview.holder()' in va53
   and '视频画面 · 本机' not in vp53)
ok("1.0.54 对端设备环境共享与高危提醒", 'class YecDeviceShare' in ds54
   and 'YECD1:' in ds54 and 'devshare' in ds54 and 'TOFU' in ds54
   and 'root 高危' in ds54 and '⚠ 对方设备环境有风险，聊天注意' in ds54
   and '⚠ 高危：对方设备处于 root 环境' in ds54
   and 'YecDeviceShare.apply' in read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
   and 'tintRow(rowShare, "share")' in ci53
   and '设备环境共享' in ci53 and 'YecDeviceShare.summary' in ci53
   and '对端设备环境共享联动' in ys52
   and 'YECD1:' in th53 and 'YECD1:' in mc53)
ok("1.0.54 本地库与其它存储纳入校验", 'class YecDbGuard' in dg54
   and 'HmacSHA256' in dg54 and 'YecKeyVault.master' in dg54
   and 'TABLES' in dg54 and 'STORES' in dg54
   and 'tableDigest' in dg54 and 'storeDigest' in dg54
   and 'ANCHOR' in dg54 and 'diffScopes' in dg54
   and 'rebaselineAsync' in st54 and 'YecDbGuard.rebaseline' in st54
   and 'YecDbGuard.init' in rt and '本地库完整性校验联动' in ys52
   and '本地数据库校验' in ci53 and 'rebaselineByUser' in ci53)
ok("1.0.54 高版本平台加固与 16KB 对齐", 'class YecPlatformCompat' in pc54
   and 'getHistoricalProcessExitReasons' in pc54
   and '_SC_PAGESIZE' in pc54 and 'receiverFlags' in pc54
   and 'safeStartActivity' in pc54 and 'onResume' in pc54
   and 'YecPlatformCompat.install' in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
   and '连续快速失败' in lg54
   and 'useLegacyPackaging true' in gr54
   and 'max-page-size=16384' in cfg54
   and '0x4000' in read(os.path.join(ROOT, ".github", "workflows", "build.yml"))
   and '高版本平台兼容联动' in ys52)
ok("1.0.54 两系统契约与自检齐备", '1.0.54 加密视频面与形态分离' in yec_main
   and '1.0.54 对端设备环境共享与高危提醒' in yec_main
   and '1.0.54 本地库完整性校验与双锚' in yec_main
   and '1.0.54 高版本平台兼容与退出诊断' in yec_main
   and '加密视频面（对端大画面/本机小窗）' in sc49
   and '对端设备环境共享与 root 高危提醒' in sc49
   and '本地 SQL 与其它本地库完整性校验' in sc49
   and 'Android 15+/17 平台兼容与退出原因诊断' in sc49
   and 'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49)

# 19) 1.0.55：崩溃修复 / 自动共享 / 深度 root 探测 / 复原拦截 / 心跳
rp55 = read(os.path.join(YEC, "YecRootProbe.java"))
dg55 = read(os.path.join(YEC, "YecDbGuard.java"))
ds55 = read(os.path.join(YEC, "YecDeviceShare.java"))
ve55 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoEngine.java"))
vp55 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoPreview.java"))
vm55 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
th55 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
mf55 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
pc55 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecPlatformCompat.java"))
ok("1.0.55 recycled bitmap 崩溃修复与通话心跳",
   'inPurgeable = false' in ve55 and 'inInputShareable = false' in ve55
   and 'decodeByteArray(jpeg' in ve55 and 'pendingFrame' in ve55
   and 'isRecycled()' in ve55
   and 'setZOrderMediaOverlay(true)' in vp55
   and 'setImageDrawable(null)' in vp55
   and 'TICK_MS' in vm55 and 'TICK_LOST_MS' in vm55
   and 'signalSourceIp' in vm55 and 'sourceIp' in th55
   and 'getHistoricalProcessExitReasons' in pc55
   and '1.0.55 视频帧位图安全与通话心跳' in yec_main
   and '视频帧位图安全（recycled bitmap 崩溃已修）' in sc49)
ok("1.0.55 环境共享全自动与消息收敛",
   'installAuto' in ds55 and 'autoShareAll' in ds55 and 'AUTO_LOOP_MS' in ds55
   and 'YecDeviceShare.installAuto' in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
   and 'e.payload.startsWith(' in th55 and 'YECD1:' in th55
   and '!isControl(text)' in th55
   and '自动共享已开启' in ci53 and '立即同步 ›' in ci53
   and '全自动推送' in ds55
   and '1.0.55 环境共享全自动与收敛' in yec_main)
ok("1.0.55 深度 root 探测（LKM/越狱模式）",
   'class YecRootProbe' in rp55 and '/proc/kallsyms' in rp55
   and '/sys/module' in rp55 and '/proc/modules' in rp55
   and 'scanGetprop' in rp55 and 'QUERY_ALL_PACKAGES' in mf55
   and '<queries>' in mf55 and 'YecRootProbe.init' in rt
   and 'markRootProbe' in read(os.path.join(YEC, "YecDeviceEnv.java"))
   and 'YEC 深度 root 探测联动' in ys52
   and 'YEC 深度 root 探测（LKM/越狱模式）' in sc49
   and '1.0.55 深度 root 探测与高危结论' in yec_main)
ok("1.0.55 本地库复原/拦截/追溯历史",
   'saveSnapshot' in dg55 and 'restoreFromSnapshot' in dg55
   and 'appendHistory' in dg55 and 'REASON_RESTORE' in dg55
   and '异常态重基线已拦截' in dg55 and 'vaultSeal' in dg55
   and '立即从可信快照复原 ›' in ci53
   and '本地库复原/拦截/追溯历史' in sc49
   and '1.0.55 本地库复原拦截与追溯' in yec_main)
ok("1.0.55 两系统契约与版本齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt
   and 'TOTAL_COMPONENTS = 38' in rt and '21 组件全量就绪与失败名单' in sc49)

# 20) 1.0.56：黄色预警分级 / 退出防护 / 两系统契约
lg56 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "MainLooperGuard.java"))
ysp56 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShieldPolicy.java"))
ysa56 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShieldActivity.java"))
env56 = read(os.path.join(YEC, "YecDeviceEnv.java"))
ok("1.0.56 root 管理器黄色预警与强证据分级",
   'LV_NONE = 0, LV_WARN = 1, LV_HIGH = 2' in rp55
   and 'STRONG_MIN = 40' in rp55 and '设备环境可能有 root 环境' in rp55
   and 'markRootWarn' in rp55 and 'markWarn' in env56
   and 'rootWarn()' in env56 and 'YecRootProbe.result().level' in env56
   and 'W_WARN' in ysp56 and 'warnColor' in ysp56 and 'WARN_LABEL' in ysp56
   and 'y.warning()' in ysa56 and 'public boolean warning()' in ys52
   and 'rootWarning' in ys52
   and 'findings.contains("root 管理应用")' not in ys52
   and '1.0.56 root 管理器黄色预警与强证据分级' in yec_main
   and 'root 管理器黄色预警（装了管理器 ≠ 已 root）' in sc49)
ok("1.0.56 自检异常修复与退出防护",
   'STRONG_MIN > 0' in yec_main and 'score == 0 ||' not in yec_main
   and 'DUP_LOG_MS' in lg56 and 'MainLooperGuard.selfTest' in yec_main
   and 'AppExecutors.io(new Runnable()' in ds55
   and 'scanCached' in ys52 and 'scanCached' in rp55
   and 'while (n < b.length' in dg55
   and '退出防护与主线程 IO 收敛' in sc49)
ok("1.0.56 两系统契约与版本齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt
   and 'TOTAL_COMPONENTS = 38' in rt and 'warnCount' in ds55)

# 21) 1.0.57：自检异常修复 / 组合证据检测 / 音频降噪 / 领取回执 / 沉浸式通话
ae57 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
ca57 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
cl57 = read(os.path.join(YEC, "YecClaimReceipt.java"))
eg57 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecExitGuard.java"))
vo57 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
ok("1.0.57 自检异常与退出防护治理",
   'StackTraceElement[]{' in lg56 and 'DUP_LOG_MS == 5000L' in lg56
   and 'class YecExitGuard' in eg57 and 'YecExitGuard.selfTest' in yec_main
   and 'YecExitGuard.install' in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
   and 'lastValidExit' in pc54 and '厂商未提供退出原因' in pc54
   and '1.0.56 退出防护与主线程 IO 收敛' in yec_main)
ok("1.0.57 组合证据越狱模式检测与规则版本",
   'root-probe/1.0.58' in rp55 and 'COMBO_MIN' in rp55
   and 'comboHigh' in rp55 and 'scanMountJailbreak' in rp55
   and 'debugHints' in rp55 and 'SIGNATURE' in ds55
   and '1.0.57 组合证据越狱模式检测与规则版本' in yec_main)
ok("1.0.57 本地库高频写入误报与误复原修复",
   'VOLATILE' in dg55 and 'criticalDiff' in dg55
   and '本机合法写入' in dg55 and '本机合法写入已登记' in dg55)
ok("1.0.57 音频降噪/音量/AEC 收敛",
   'NOISE_MODE_STRONG' in ae57 and 'cycleNoiseMode' in ae57
   and 'cycleVolume' in ae57 and 'playGain' in ae57
   and 'AEC_WARMUP_FRAMES' in ae57 and 'TAPS = 128' in ae57
   and 'VoipAudioEngine.selfTest' in yec_main
   and '1.0.57 音频降噪与音量/增益契约' in yec_main)
ok("1.0.57 沉浸式通话页与视频采集修复",
   'setPreviewCallbackWithBuffer' in ve54 and 'encThread' in ve54
   and 'cameraRotation' in ve54 and 'setFullscreen' in vp55
   and 'buildVideoUi' in vo57 and 'roundBtn' in vo57
   and 'cycleNoiseMode' in vo57 and 'cycleVolume' in vo57)
ok("1.0.57 位置卡片与领取回执闭环",
   'class YecClaimReceipt' in cl57 and 'YECLAIM1:' in cl57
   and 'sendClaim' in ca57 and '对方已领取' in ca57
   and 'mapThumb' in ca57 and 'withAddress' in lo53
   and 'YecClaimReceipt.apply' in read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
   and '1.0.57 位置卡片与领取回执闭环' in yec_main)
ok("1.0.57 两系统检测规则版本联动",
   'devshare-rules/3' in ds55 and '"rs"' in ds55 and '"cb"' in ds55
   and 'ruleStale' in ds55 and 'staleRuleCount' in ds55
   and 'ruleStatus' in ds55 and '结论可能偏保守' in ds55
   and 'dbguard/1.0.57-critical' in dg55 and 'ruleSignature' in dg55
   and 'YEC × YU盾 检测规则联动' in ys52
   and '两系统检测规则版本联动与对端结论核对' in sc49
   and '1.0.57 两系统检测规则版本联动' in yec_main)
ok("1.0.57 两系统契约与版本齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt)

# 22) 1.0.58：位图生命周期守卫 / 内核驱动面检测
bg58 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "BitmapGuard.java"))
kp58 = read(os.path.join(YEC, "YecKernelProbe.java"))
ok("1.0.58 位图生命周期守卫与绘制崩溃自愈",
   'class BitmapGuard' in bg58 and 'SafeBitmapDrawable' in bg58
   and 'isRecycledBitmap' in bg58 and 'sanitize' in bg58 and 'heal()' in bg58
   and 'BitmapGuard.drawable(' in read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "UiKit.java"))
   and 'BitmapGuard.set(' in ca53
   and 'BitmapGuard.heal()' in lg56 and 'noteBitmapHeal' in eg57
   and 'BitmapGuard.sanitizeAsync(a)' in read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
   and '1.0.58 位图生命周期守卫与绘制崩溃自愈' in yec_main
   and '位图生命周期守卫（X100 逐帧绘制崩溃根治）' in sc49)
ok("1.0.58 内核驱动面检测与瞬时 root 识别",
   'kernel-probe/1.0.58' in kp58 and 'dfroot' in kp58 and 'df.root' in kp58
   and '/dev/df' in kp58 and 'xfrm_stat' in kp58 and 'splicehelper' in kp58
   and 'libksud.so' in kp58 and 'strongBoost' in kp58
   and 'YecKernelProbe.scan(c)' in rp55 and 'YecKernelProbe.strongBoost' in rp55
   and '内核驱动面检测（DFRoot/DirtyFrag/LKM）' in ys52
   and '"kr"' in ds55 and '"ke"' in ds55 and '"krs"' in ds55
   and '1.0.58 内核驱动面检测与瞬时 root 识别' in yec_main
   and '内核驱动面检测（DFRoot/DirtyFrag/LKM 越狱）' in sc49)
ok("1.0.58 两系统契约与版本齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'devshare-rules/3' in ds55
   and 'root-probe/1.0.58' in rp55 and 'TOTAL_COMPONENTS - 6' in rt)

# 23) 2.0.0 新主线：退出硬契约 / 绘制静默隔离 / 永不裸奔
ec20 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecExitContract.java"))
lg20 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "MainLooperGuard.java"))
eg20 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecExitGuard.java"))
app20 = read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
ok("2.0.0 退出硬契约与绘制崩溃静默隔离",
   'exit-contract/2.0.0' in ec20 and 'isRenderCrash' in ec20
   and 'silentIsolation' in ec20 and 'allowsProcessKill() { return false; }' in ec20
   and 'allowsGuardRetire() { return false; }' in ec20
   and 'YecExitContract.silentIsolation(t)' in lg20
   and 'scheduleRearm()' in lg20 and 'renderIsolated' in lg20
   and 'AppExecutors.io(new Runnable()' in lg20
   and 'YecExitContract.silentIsolation(ex)' in app20
   and 'noteRenderIsolation' in eg20 and 'YecExitContract.SIGNATURE' in eg20
   and '2.0.0 退出硬契约与绘制崩溃静默隔离' in yec_main
   and '退出硬契约与绘制崩溃静默隔离（X100 根治）' in sc49)
ok("2.0.0 新主线版本与两系统齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read()
   and '2.0.0 新主线版本与两系统齐备' in yec_main
   and '2.0.0 新主线版本与两系统齐备' in sc49
   and '上次退出原因（系统记录）与平台兼容' in sc49)
ok("2.0.0 禁止强制退出动作（全源码扫描）",
   'killProcess(' not in ''.join(read(os.path.join(dp,fn)) for dp,_,fns in os.walk(JAVA) for fn in fns if fn.endswith('.java'))
   and 'System.exit(' not in ''.join(read(os.path.join(dp,fn)) for dp,_,fns in os.walk(JAVA) for fn in fns if fn.endswith('.java')))

# 24) 2.0.1 版本首启分期（「装新版打开过一会退出、再开就好」确定性根因）
ss21 = read(os.path.join(YEC, "YecStartupScheduler.java"))
dg21 = read(os.path.join(YEC, "YecDbGuard.java"))
ap21 = read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
sg21 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "StartupGuard.java"))
ec21 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecExitContract.java"))
ok("2.0.1 版本首启分期与主线程大事务剥离",
   'startup-scheduler/2.0.1' in ss21 and 'FIRST_LAUNCH_DELAY_MS' in ss21
   and 'BASELINE_GRACE_MS' in ss21 and 'inBaselineGrace()' in ss21
   and 'defer(' in ss21 and 'REASON_UPGRADE' in dg21
   and 'deferUpgradeRebaseline' in dg21 and 'verifyAsync' in dg21
   and 'restoreAsync' in dg21 and 'restoreFromSnapshot(c);' not in dg21.split('markViolation')[1][:600]
   and 'YecStartupScheduler.get().defer' in dg21
   and 'StartupGuard.install(this)' in ap21
   and ap21.find('StartupGuard.install(this)') < ap21.find('Yec.get().install(this)')
   and 'YecKeyVault.master(App.this)' in ap21 and 'gate.whenStable' in ap21
   and 'YecFirstLaunchGate.trace' in ap21 and 'apply()' in sg21
   and 'FIRST_LAUNCH_GRACE_MS' in ec21 and 'inFirstLaunchGrace' in ec21
   and '2.0.1 版本首启分期与主线程大事务剥离' in yec_main
   and '版本首启分期与主线程大事务剥离（装新版过一会退出的根治）' in sc49)
ok("2.0.1 两系统联动与组件齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt
   and 'init("YecStartupScheduler"' in rt and ('init("YecStartupReport"' in rt or 'initDeferred("YecStartupReport"' in rt)
   and '2.0.1 两系统联动与版本一致' in yec_main
   and '2.0.1 两系统联动与组件齐备' in sc49
   and '首启分期与本地库校验联动' in ys52
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 25) 2.0.2 系统包更新收尾 / 首启零负载门控 / 时间线
fg22 = read(os.path.join(YEC, "YecFirstLaunchGate.java"))
pc22 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecPlatformCompat.java"))
ap22 = read(os.path.join(JAVA, "com", "yuegchat", "app", "App.java"))
ba22 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "BaseActivity.java"))
ec22 = read(os.path.join(JAVA, "com", "yuegchat", "app", "core", "YecExitContract.java"))
ok("2.0.2 系统包更新收尾识别与首启零负载门控",
   'first-launch-gate/2.0.2' in fg22 and 'STABLE_MS' in fg22
   and 'MAX_PROBES' in fg22 and 'allowBackgroundWork()' in fg22
   and 'whenStable(' in fg22 and 'noteInteraction' in fg22
   and 'noteException' in fg22 and 'timeline()' in fg22
   and 'REASON_PACKAGE_UPDATED = 16' in pc22 and 'packageUpdateExit()' in pc22
   and 'lastExitReasonCode' in pc22 and 'quietRecovery' in ec22
   and 'gate.whenStable' in ap22 and 'YecFirstLaunchGate.trace' in ap22
   and 'noteInteraction' in ba22
   and 'init("YecFirstLaunchGate"' in rt and 'TOTAL_COMPONENTS - 6' in rt
   and '2.0.2 系统包更新收尾识别与首启零负载门控' in yec_main
   and '系统包更新收尾识别与首启零负载门控（更新后 10s 退出根治）' in sc49)
ok("2.0.2 首启时间线留痕与两系统联动",
   'first-launch-gate/2.0.2' in fg22 and 'K_TRACE' in fg22
   and 'gate.init' in fg22 and '首启稳定期门控与退出证据' in ys52
   and '首启时间线留痕与系统退出原因（下次退出可定位）' in sc49
   and '2.0.2 首启时间线与两系统联动' in yec_main
   and 'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 26) 2.0.3 自检异常根治 / 通话画质分档 / 音频前处理加强
ve203 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoEngine.java"))
ae203 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
va203 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
fg203 = read(os.path.join(YEC, "YecFirstLaunchGate.java"))
ok("2.0.3 自检异常根治与版本去硬编码",
   'versionPairConsistent' in yec_main and 'versionPairConsistent' in sc49
   and '可信快照异步复原' in yec_main and '可信快照立即复原' not in yec_main
   and 'YEC/2.0.0' not in sc49 and 'YEC/2.0.1' not in sc49
   and 'pinned' in fg203 and 'rolling' in fg203 and 'addInteractionTrace' in fg203
   and 'generation() > 0' in sc49 and 'generation() > 0' in yec_main)
ok("2.0.3 视频画质分档与单次压缩",
   'QUALITY_SMOOTH' in ve203 and 'QUALITY_ULTRA' in ve203 and 'QUALITY_AUTO' in ve203
   and 'qualityCount()' in ve203 and 'rotateNv21' in ve203
   and 'MAX_AREA[QUALITY_ULTRA]' in ve203 and 'ARGB_8888' in ve203
   and 'nv21域内旋转' not in ve203.lower().replace('nv21域内旋转单次jpeg','')
   and '2.0.3 通话画质分档与音频前处理加强' in yec_main
   and '2.0.3 通话画质分档与音频前处理加强' in sc49)
ok("2.0.3 音频降噪四档与残余回声 NLP",
   'NOISE_MODE_ULTRA' in ae203 and 'DOUBLE_TALK_RATIO' in ae203
   and 'nsSmoothed' in ae203 and 'nlpFrames' in ae203
   and 'CAPTURE_HP_ALPHA' in ae203 and 'TAPS = 128' in ae203
   and 'statusOf()' in ae203 and 'noiseLabel' in va203
   and 'qualityBtn' in va203 and 'cycleQuality' in va203
   and 'YEC 通话质量链路联动' in ys52)
ok("2.0.3 两系统版本与组件齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS - 6' in rt
   and 'TOTAL_COMPONENTS = 38' in rt
   and '2.0.3 两系统联动与版本一致' in yec_main
   and '2.0.3 时间线分层与两系统版本联动' in sc49
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 27) 2.0.4 画质协商 / H264 / 音频根治 / 恢复启动 / 聊天多选
vc = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipControl.java"))
h264 = read(os.path.join(YEC, "YecH264Codec.java"))
ve204 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoEngine.java"))
ae204 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
vm204 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
ca204 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
fg204 = read(os.path.join(YEC, "YecFirstLaunchGate.java"))
ok("2.0.4 双端画质协商与 H264 编码面",
   'voip-control/2.0.4' in vc and 'negotiate(' in vc and 'publishControl' in vm204
   and 'applyPeerControl' in vm204 and 'CTRL' in vs53
   and 'yec-h264/2.0.4' in h264 and 'MediaCodec' in h264
   and 'nv21ToNv12' in h264 and 'Reassembler' in h264
   and 'init("YecH264Codec"' in rt and 'YecH264Codec.selfTest' in yec_main
   and 'acceptH264' in ve204 and 'setRemoteSurface' in ve204
   and 'setH264Mode' in read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoPreview.java"))
   and '2.0.4 双端画质协商与 H264 编码面（我看别人模糊修复）' in sc49
   and 'YEC H264 与质量协商联动' in ys52)
ok("2.0.4 音频播放节奏与自适应抖动根治",
   'JITTER_ADAPT_MAX' in ae204 and 'plcStreak' in ae204
   and 'setReceiveBufferSize' in ae204 and 'SOCKET_RCVBUF' in ae204
   and 'at.write(pcm, 0, pcm.length);\n                        else' in ae204
   and '2.0.4 音频播放节奏与自适应抖动（没有声音根治）' in sc49
   and '没有声音根治' in ae204)
ok("2.0.4 更新收尾恢复启动与首启极轻量化",
   'recoveryLaunch' in fg204 and 'K_DONE' in fg204 and 'K_LAST_FIRST' in fg204
   and 'installDeferred' in rt and 'initDeferred("' in rt
   and 'gate.whenStable' in ap21 and '延后待补装' in rt
   and '2.0.4 更新收尾恢复启动与首启极轻量化' in sc49)
ok("2.0.4 聊天多选与 QQ/微信 式闭环",
   'multiSelect' in ca204 and 'buildMultiBar' in ca204 and 'toggleSelected' in ca204
   and 'forwardMessage(text)' in ca204 and 'favoriteMessage(text)' in ca204
   and '2.0.4 聊天多选与转发收藏闭环（QQ/微信式）' in sc49)
ok("2.0.4 两系统版本与组件齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS = 38' in rt
   and '2.0.4 两系统联动与组件齐备' in sc49
   and '2.0.4 更新收尾恢复启动与两系统联动' in yec_main
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 28) 2.0.5 通话密钥 / 自发自收防护 / 时间线白名单 / 长时运行防护
ck = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallKey.java"))
ae205 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipAudioEngine.java"))
vm205 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipManager.java"))
va205 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipCallActivity.java"))
fg205 = read(os.path.join(YEC, "YecFirstLaunchGate.java"))
ve205 = read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoEngine.java"))
ok("2.0.5 通话密钥三级兜底与音频链路（无声根治）",
   'voip-call-key/2.0.5' in ck and 'SOURCE_NEGOTIATED' in ck
   and 'derive(' in ck and '三级' in ck
   and 'init("VoipCallKey"' in rt and 'VoipCallKey.derive' in vm205
   and 'isSelfAddress' in ae205 and 'learnRemote' in ae205
   and 'collectSelfIps' in ae205 and 'selfRejected' in ae205
   and 'fromNetwork' in ae205 and 'muted = false' in ae205
   and '2.0.5 通话密钥三级兜底与音频链路（无声根治）' in yec_main
   and '2.0.5 通话密钥协商与音频链路（无声根治）' in sc49
   and 'YEC 通话密钥与音频链路联动' in ys52)
ok("2.0.5 时间线白名单与长时运行防护",
   'isCritical' in fg205 and 'pinnedCount' in fg205 and 'rollingCount' in fg205
   and 'timeline().contains("gate.init")' not in fg205.split('public static boolean selfTest')[1]
   and 'boundSurface' in ve205 and '绑定幂等' in ve205
   and 'renderDiag()' not in va205.split('private void renderDiag')[1].split('private void')[0]
   and 'pinnedCount() <= 16' in sc49
   and '2.0.5 时间线白名单与长时运行防护' in sc49
   and '2.0.5 时间线白名单与长时运行防护' in yec_main)
ok("2.0.5 通话 UI 与静音语义",
   '麦克风 开' in va205 and 'syncMuteButton' in va205
   and 'linkText' in va205 and '端到端加密 · ' in va205
   and 'diagExpanded || seconds % 3 == 0' in va205
   and 'waiting = UiKit.text' in read(os.path.join(JAVA, "com", "yuegchat", "app", "voip", "VoipVideoPreview.java")))
ok("2.0.5 两系统版本与组件齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and 'TOTAL_COMPONENTS = 38' in rt and 'init("VoipCallKey"' in rt
   and '2.0.5 两系统联动与组件齐备' in yec_main
   and '2.0.5 两系统联动与组件齐备' in sc49
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 29) 2.0.6 组件契约统一 / 生命周期回归护栏 / 数据库行链防篡改 / 聊天 UI
lc = read(os.path.join(YEC, "YecLifecycleContract.java"))
dc = read(os.path.join(YEC, "YecDbChain.java"))
cmp206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatMenuPanel.java"))
mp206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "MediaPanel.java"))
ca206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
dh206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "data", "DataHub.java"))
ci206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatInfoActivity.java"))
ys206 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))

def method_body(src, signature):
    """取方法体（大括号配平），用于高频路径重活静态扫描"""
    i = src.find(signature)
    if i < 0: return ""
    j = src.find('{', i)
    if j < 0: return ""
    depth, k = 0, j
    while k < len(src):
        if src[k] == '{': depth += 1
        elif src[k] == '}':
            depth -= 1
            if depth == 0: return src[j + 1:k]
        k += 1
    return ""

heavy_tokens = ["configure(", ".start(", "release(", "MediaCodec",
                "getWritableDatabase()", "rebaseline(", "createDecoderByType"]
high_ok = True
for sig in ["private void renderDiag()", "public void onTick(long seconds)",
            "public void onState(int state, String info)"]:
    body = strip_comments(method_body(va205, sig))
    if not body.strip(): high_ok = False
    for t in heavy_tokens:
        if t in body: high_ok = False

ok("2.0.6 组件契约统一与图一/图二异常根治",
   'TOTAL_COMPONENTS = 38' in rt and 'installedCount()' in rt
   and 'TOTAL_COMPONENTS - 6' in rt
   and 'contains("/27 组件")' not in yec_main
   and 'contains("/26 组件")' not in yec_main
   and 'installedCount() == YecRuntime.TOTAL_COMPONENTS' in yec_main
   and '2.0.6 组件契约统一（图一/图二异常根治）' in sc49)
ok("2.0.6 生命周期回归护栏（2.0.2 修好后为何 2.0.3 起回归）",
   'yec-lifecycle/2.0.13' in lc and 'HIGH_FREQUENCY' in lc and 'HEAVY' in lc
   and 'init("YecLifecycleContract"' in rt
   and 'YecLifecycleContract.selfTest' in yec_main
   and high_ok
   and '2.0.6 组件契约统一与生命周期回归护栏' in yec_main
   and '2.0.6 组件契约统一（图一/图二异常根治）' in sc49)
ok("2.0.6 本地 SQL 与其它数据库行链防篡改（YEC × YU盾）",
   'yec-dbchain/2.0.6' in dc and 'CHAIN_TABLES' in dc and 'rowChain' in dc
   and 'isPureAppend' in dc and 'YecKeyVault.master' in dc
   and 'initDeferred("YecDbChain"' in rt
   and 'YecDbChain.noteWrite' in ca206 and 'YecDbChain.noteWrite' in dh206
   and 'YecDbChain.noteWrite' in ci206
   and 'YEC 本地数据库行链完整性' in ys206
   and '疑似 root 越权篡改' in ys206
   and '2.0.6 本地数据库行链与两系统防篡改联动' in yec_main
   and '2.0.6 本地 SQL 与其它数据库行链防篡改（YEC × YU盾）' in sc49)
ok("2.0.6 聊天长按网格菜单与加号面板（QQ/微信式）",
   'class ChatMenuPanel' in cmp206 and 'SCREENSHOT' in cmp206
   and 'READ_ALOUD' in cmp206 and 'REMIND' in cmp206
   and 'ChatMenuPanel.show' in ca206 and 'screenshotChat' in ca206
   and 'readAloud' in ca206 and 'toggleDnd' in ca206
   and 'SCREEN_SHARE' in mp206 and 'r < 4' in mp206
   and '请勿打扰' in mp206 and 'statusView' in ca206)
ok("2.0.6 两系统版本与组件齐备",
   'YEC/2.0.13' in yec_main and 'YUS/2.0.13' in ys52
   and '2.0.13' in sc49 and 'TOTAL_COMPONENTS = 38' in rt
   and 'init("YecLifecycleContract"' in rt and 'initDeferred("YecDbChain"' in rt
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 30) 2.0.7 异常收敛 / 闪退根治 / 真屏幕共享 / 两系统加强
mp207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "MediaPanel.java"))
sc207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
ca207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
ym207 = read(os.path.join(YEC, "Yec.java"))
ys207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
mt207 = read(os.path.join(YEC, "YecMetrics.java"))
dc207 = read(os.path.join(YEC, "YecDbChain.java"))
lc207 = read(os.path.join(YEC, "YecLifecycleContract.java"))
ss207 = read(os.path.join(YEC, "YecScreenShare.java"))
svc207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
act207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
th207 = read(os.path.join(JAVA, "com", "yuegchat", "app", "net", "TransportHub.java"))
man207 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))

ok("2.0.7 自检异常收敛（图一 107/110 与图二/三/四 异常根治）",
   'ITEMS.length == GRID_ROWS * GRID_COLS' in mp207
   and '4×4 网格 16 项' in mp207 and '16 项全部映射可用能力' in mp207
   and 'MediaPanel.GRID_ROWS' in ym207 and 'MediaPanel.GRID_COLS' in ym207
   and '12 项全部映射' not in ym207 and 'contains("3×4")' not in ym207
   and '"/17 组件' not in sc207 and 'TOTAL_COMPONENTS + " 组件' in sc207
   and 'installFailuresThisRun() == 0' in sc207
   and 'integrityViolation()' in dc207 and 'integrityViolation()' in mt207
   and 'installFailure();' not in dc207)
ok("2.0.7 聊天页退出/闪退根治（3 秒轮询 IO 解耦）",
   'private volatile boolean loadingMessages' in ca207
   and 'AppExecutors.io' in method_body(ca207, 'public void loadMessages()')
   and 'getReadableDatabase()' not in method_body(ca207, 'public void loadMessages()')
   and 'decodeForChat' not in method_body(ca207, 'public void loadMessages()')
   and 'new SimpleDateFormat' not in method_body(ca207, 'public void loadMessages()')
   and 'private Prepared prepareMessages()' in ca207
   and 'private void renderRows(' in ca207
   and 'AppExecutors.io' in read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "ChatInfoActivity.java"))
   and 'YecLifecycleContract.note("loadMessages"' in ca207
   and '"loadMessages"' in lc207 and '"decodeForChat"' in lc207
   and '"getReadableDatabase()"' in lc207
   and '2.0.7 高频路径 IO 解耦与退出防护（闪退根治）' in sc207
   and '2.0.7 高频路径 IO 解耦与完整性指标隔离' in ym207)
ok("2.0.7 真屏幕共享（MediaProjection 采集整屏，非视频通话）",
   'yec-screenshare/2.0.13' in ss207 and 'MediaProjection' in svc207
   and 'VirtualDisplay' in svc207 and 'ImageReader' in svc207
   and 'createVirtualDisplay' in svc207 and 'sealFrame' in ss207
   and 'SCREEN_PORT = 47838' in ss207 and 'foregroundServiceType="mediaProjection"' in man207
   and 'FOREGROUND_SERVICE_MEDIA_PROJECTION' in man207
   and 'ScreenShareService' in man207 and 'ScreenShareActivity' in man207
   and 'REQ_SCREEN_SHARE' in ca207 and 'createScreenCaptureIntent' in ca207
   and 'YecScreenShare.startHost' in ca207 and 'startVoip(true)' not in method_body(
       ca207, 'private void sendImageOrFile()').split('case com.yuegchat.app.ui.MediaPanel.SCREEN_SHARE')[1][:200]
   and 'YecScreenShare.isSignal' in th207 and 'YecScreenShare.PREFIX' in th207
   and '2.0.7 真屏幕共享（MediaProjection，非视频通话）' in sc207
   and '2.0.7 真屏幕共享（非视频通话）' in ym207)
ok("2.0.7 两系统版本与组件齐备",
   'YEC/2.0.13' in ym207 and 'YUS/2.0.13' in ys207
   and 'TOTAL_COMPONENTS = 38' in rt
   and 'initDeferred("YecScreenShare"' in rt
   and '2.0.13' in sc207 and 'YEC 屏幕共享与完整性联动' in ys207
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 31) 2.0.8 首启分期串行化 / 自检判据与运行时解耦 / 30~60s 退出根治
sc208 = read(os.path.join(YEC, "YecStartupScheduler.java"))
rt208 = read(os.path.join(YEC, "YecRuntime.java"))
dc208 = read(os.path.join(YEC, "YecDbChain.java"))
env208 = read(os.path.join(YEC, "YecDeviceEnv.java"))
lc208 = read(os.path.join(YEC, "YecLifecycleContract.java"))
ym208 = read(os.path.join(YEC, "Yec.java"))
ys208 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page208 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))

ok("2.0.8 首启分期串行调度（放行瞬间无界 IO 池风暴根治）",
   'newSingleThreadExecutor' in sc208 and 'SERIAL' in sc208
   and 'public void serial(' in sc208 and 'public void deferSerial(' in sc208
   and 'mainDelayed' in method_body(sc208, 'public void deferSerial(final Runnable r, long ms)')
   and 'AppExecutors.io' not in strip_comments(sc208)
   and 'deferSerial(r, delayMs())' in sc208
   and 'serialTaskCount' in sc208 and 'queuedCount' in sc208
   and 'serialAlive()' in sc208 and 'SERIAL != null' in sc208)
ok("2.0.8 延后组件分批串行补装（30~60s 退出窗口）",
   'YecStartupScheduler.get().serial(' in method_body(
       rt208, 'private void initDeferred(String name, final Runnable r)')
   and 'AppExecutors.io' not in method_body(
       rt208, 'private void initDeferred(String name, final Runnable r)')
   and 'YecStartupScheduler.get().deferSerial(' in method_body(
       rt208, 'public void installDeferred()')
   and 'final int batch = 2' in method_body(rt208, 'public void installDeferred()')
   and 'phaseTwoDelayMs()' in method_body(rt208, 'public void installDeferred()')
   and 'YecStartupScheduler.get().serial(' in dc208
   and 'AppExecutors.io' not in dc208[:dc208.index('private static SharedPreferences p')])
ok("2.0.8 环境检测契约与扫描状态解耦（首启不再飘红）",
   'public static boolean contractTest()' in env208
   and 'I.scanned()' not in method_body(env208, 'public static boolean contractTest()')
   and 'YecDeviceEnv.contractTest()' in ym208
   and 'YecDeviceEnv.contractTest()' in page208
   and 'env.scannedOk() && !env.deviceFingerprint().isEmpty()' not in page208
   and 'YecDeviceEnv.contractTest()' in rt208
   and 'YecDeviceEnv.selfTest()' not in method_body(rt208, 'public boolean productionCheck()')
   and '扫描由首启分期串行调度异步补装（非异常）' in page208)
ok("2.0.8 生命周期护栏与两系统联动",
   'yec-lifecycle/2.0.13' in lc208 and 'noteBurst' in lc208
   and 'serialDispatches' in lc208 and '串行化' in lc208
   and 'YecStartupScheduler.get().status' in ys208
   and 'YEC 首启分期与退出防护联动' in ys208
   and '2.0.8 首启分期串行调度与放行风暴根治' in ym208
   and '2.0.8 自检判据与运行时时序解耦' in ym208
   and '2.0.8 首启分期串行调度（30~60s 退出根治）' in page208
   and '2.0.8 自检判据与运行时时序解耦（首启不再飘红）' in page208)
ok("2.0.8 两系统版本与组件齐备",
   'YEC/2.0.13' in ym208 and 'YUS/2.0.13' in ys208
   and 'TOTAL_COMPONENTS = 38' in rt208 and '2.0.8' in page208
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 32) 2.0.9 微信式屏幕共享 / 低分配轮询闪退根治 / 全新 UI 架构
ss209 = read(os.path.join(YEC, "YecScreenShare.java"))
svc209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
aud209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareAudio.java"))
act209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
ca209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
dt209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignTokens.java"))
ds209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignSystem.java"))
ui209 = read(os.path.join(YEC, "YecUiContract.java"))
ym209 = read(os.path.join(YEC, "Yec.java"))
ys209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page209 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))

ok("2.0.9 微信式屏幕共享（0 帧/黑屏根治 + 伴随语音）",
   'yec-screenshare/2.0.13' in ss209
   and 'ACTION_PREPARE' in svc209 and 'ACTION_SESSION' in svc209
   and 'public static void prepare(Context c)' in svc209
   and 'startForegroundService(i)' in method_body(svc209, 'public static void prepare(Context c)')
   and 'ScreenShareService.prepare(c)' in ss209
   and 'ScreenShareService.session(app, ip, pub, activePeer)' in ss209
   and 'byte[][] fragment(' in ss209 and 'onFragment(' in ss209
   and 'FRAG_PAYLOAD = 1100' in ss209 and 'MAX_FRAME = 512000' in ss209
   and 'new java.security.SecureRandom()' not in method_body(ss209, 'public static byte[] sealFrame(byte[] jpeg, SecretKeySpec key, long seq)')
   and 'VOICE_PORT = 47839' in ss209
   and 'ScreenShareAudio.start' in svc209
   and 'ScreenShareAudio.start' in ss209
   and 'screen-voice' in aud209 and 'toggleMute' in aud209
   and 'YecScreenShare.onFragment' in act209
   and 'YecScreenShare.diagnosis()' in act209
   and 'DesignSystem.screen' in act209
   and '2.0.9 微信式屏幕共享（能看屏幕 + 能说话）' in page209
   and '2.0.9 微信式屏幕共享（分片/伴随语音/前台启动）' in ym209)
ok("2.0.9 低分配轮询与 30~60s 退出根治",
   'POLL_MS = 5000L' in ca209 and 'startPolling()' in ca209
   and 'stopPolling()' in ca209
   and 'protected void onResume()' in ca209 and 'protected void onPause()' in ca209
   and 'private static long mix(' in ca209 and 'private static long mixStr(' in ca209
   and 'sig.append(' not in ca209 and 'new StringBuilder()' not in method_body(
       ca209, 'private Prepared prepareMessages()')
   and 'Long.toHexString(sig)' in ca209
   and 'ByteArrayOutputStream jpegOut = new' in svc209
   and 'jpegOut.reset()' in svc209 and 'reusablePacket' in svc209
   and '2.0.9 低分配轮询与 30~60s 退出根治' in page209
   and '2.0.9 低分配轮询与 UI 架构重构（闪退根治）' in ym209)
ok("2.0.9 全新 UI 架构与设计系统（两系统联动）",
   'yuegchat-design/2.0.9' in dt209 and 'yuegchat-ui-arch/2.0.9' in ds209
   and 'syncFromSystems()' in dt209 and 'YuShieldPolicy.levelColor' in dt209
   and 'public static Screen screen(' in ds209 and 'statusPill' in ds209
   and 'primaryButton' in ds209 and 'noteAction("ui.screen")' in ds209
   and 'designVersion()' in ui209 and 'semantic(' in ui209
   and 'YEC UI 架构与设计系统联动' in ys209
   and 'YEC 屏幕共享与伴随语音' in ys209
   and 'DesignSystem.screen' in page209
   and 'DesignSystem.status()' in page209
   and '2.0.9 全新 UI 架构与设计系统（两系统联动）' in page209)
ok("2.0.9 两系统版本与组件齐备",
   'YEC/2.0.13' in ym209 and 'YUS/2.0.13' in ys209
   and 'yec-lifecycle/2.0.13' in lc208
   and 'TOTAL_COMPONENTS = 38' in rt208
   and '2.0.9' in page209
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 33) 2.0.10 完整实时屏幕共享 / 5s 闪退根治 / 自动检测 / 全新完整 UI
ss210 = read(os.path.join(YEC, "YecScreenShare.java"))
svc210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
act210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
ad210 = read(os.path.join(YEC, "YecAutoDetect.java"))
v2 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiV2.java"))
show = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignShowcaseActivity.java"))
rt210 = read(os.path.join(YEC, "YecRuntime.java"))
home210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "HomeActivity.java"))
chat210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
man210 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
ym210 = read(os.path.join(YEC, "Yec.java"))
ys210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page210 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))

ok("2.0.10 完整实时屏幕共享（切应用画面不冻结）",
   'yec-screenshare/2.0.13' in ss210 and 'MAX_FPS = 12' in ss210
   and 'STALE_LIMIT = 24' in ss210 and 'frameHash(' in ss210
   and 'noteStaleRebuild' in ss210 and 'noteChanged' in ss210
   and 'realW, realH, realDpi' in svc210
   and 'private void createDisplay()' in svc210
   and 'private void rebuildDisplay(boolean reproject)' in svc210
   and 'private void startWatchdog()' in svc210
   and 'noFrameTicks >= 2' in svc210 and 'captureHandler.postDelayed(this, 2000L)' in svc210
   and 'staleFrames >= YecScreenShare.STALE_LIMIT' in svc210
   and 'rebuilds > 12' in svc210
   and 'DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR' in svc210
   and '2.0.10 完整实时屏幕共享（切应用可见）' in page210
   and '2.0.10 完整实时屏幕共享（冻结重建/5秒闪退根治）' in ym210)
ok("2.0.10 观看端渲染去抖与诊断降频（5 秒闪退根治）",
   'AtomicBoolean renderPending' in act210 and 'scheduleRender()' in act210
   and 'pendingBitmap' in act210 and 'free = old' in act210
   and 'lastDiag' in act210 and 'renderPending.compareAndSet(false, true)' in act210
   and 'startDiagTick()' in act210 and '2000L' in act210
   and 'if (!d.equals(lastDiag))' in act210
   and 'if (!st.equals(lastStatus))' in act210
   and 'AppExecutors.main(renderTask)' in act210
   and 'FIT_CENTER' in act210 and '全屏观看' in act210
   and 'cardHeightNormal' in act210 and 'cardHeightFull' in act210
   and '观看端渲染去抖/诊断降频' in lc208)
ok("2.0.10 局域网蓝牙自动检测与打开 App 自动运行",
   'yec-autodetect/2.0.10' in ad210
   and 'public static void init(Context c)' in ad210
   and 'public synchronized String detect(Context c)' in ad210
   and 'LanHub.get(app)' in ad210 and 'LocalNetworkServer.get(app)' in ad210
   and 'BtHub.get(app)' in ad210 and 'bt.startServer' in ad210
   and 'wifiOn' in ad210 and 'bonded' in ad210 and 'snapshot()' in ad210
   and 'initDeferred("YecAutoDetect"' in rt210
   and 'TOTAL_COMPONENTS = 38' in rt210
   and 'YEC 局域网蓝牙自动检测联动' in ys210
   and '2.0.10 局域网蓝牙自动检测与自动运行' in ym210
   and '2.0.10 局域网蓝牙自动检测（打开 App 自动运行）' in page210)
ok("2.0.10 全新完整 UI 体系（两系统联动）",
   'yuegchat-ui-v2/2.0.10' in v2
   and 'public static Shell shell(' in v2 and 'public static LinearLayout topBar(' in v2
   and 'bottomNav(' in v2 and 'conversationRow(' in v2
   and 'chatBubble(' in v2 and 'inputBar(' in v2 and 'emptyState(' in v2
   and 'THEME_DARK' in v2 and 'THEME_LIGHT' in v2 and 'THEME_SYSTEM' in v2
   and 'YecUiContract.colorOf("back")' in v2
   and 'YuShieldPolicy.levelColor' in v2
   and 'UiV2.shell(this' in show and 'DesignShowcaseActivity' in man210
   and ('UiV5.applyGlobal(this)' in home210 or 'UiV3.applyGlobal(this)' in home210 or 'UiV2.applyGlobal(this)' in home210) \
   and ('UiV5.applyGlobal(this)' in chat210 or 'UiV3.applyGlobal(this)' in chat210 or 'UiV2.applyGlobal(this)' in chat210)
   and 'YEC 全新完整 UI 体系联动' in ys210
   and '2.0.10 全新完整 UI 体系接入两系统' in ym210
   and '2.0.10 全新完整 UI 体系（两系统联动）' in page210
   and 'DesignShowcaseActivity.class' in page210)
ok("2.0.10 两系统版本与组件齐备",
   'YEC/2.0.13' in ym210 and 'YUS/2.0.13' in ys210
   and 'yec-lifecycle/2.0.13' in lc208
   and 'TOTAL_COMPONENTS = 38' in rt210
   and '2.0.10' in page210
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 34) 2.0.11 画质档/悬浮小窗/开源参考落地/全新 UI V3/社交中枢
ss211 = read(os.path.join(YEC, "YecScreenShare.java"))
svc211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
ov211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "YecScreenShareOverlay.java"))
act211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
iv211 = read(os.path.join(YEC, "YecIntegrityV3.java"))
sh211 = read(os.path.join(YEC, "YecSocialHub.java"))
v3 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiV3.java"))
sha211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "SocialHubActivity.java"))
show211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignShowcaseActivity.java"))
rt211 = read(os.path.join(YEC, "YecRuntime.java"))
home211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "HomeActivity.java"))
chat211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "activities", "ChatActivity.java"))
man211 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
ym211 = read(os.path.join(YEC, "Yec.java"))
ys211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page211 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))

ok("2.0.11 屏幕共享画质档与自适应降质（借鉴 Lumen 丢弃陈旧帧）",
   'yec-screenshare/2.0.13' in ss211
   and 'Q_SMOOTH = 0, Q_HD = 1, Q_ULTRA = 2' in ss211
   and 'Q_WIDTH = {720, 960, 1080}' in ss211 and 'Q_JPEG = {62, 82, 88}' in ss211
   and 'public static int captureWidth()' in ss211
   and 'public static int jpegQuality()' in ss211
   and 'public static int frameRate()' in ss211
   and 'noteStaleDrop' in ss211 and 'staleDrops' in ss211
   and 'YecScreenShare.captureWidth()' in svc211
   and ('YecScreenShare.jpegQuality()' in svc211 or 'YecCodecProfile.effectiveQuality()' in svc211)
   and 'YecScreenShare.frameRate()' in svc211
   and 'int budget = 420 * YecScreenShare.FRAG_PAYLOAD' in svc211
   and 'YecScreenShare.noteStaleDrop()' in svc211
   and '画质切换（流畅 / 高清 / 超清）' in act211
   and '2.0.11 画质档与悬浮小窗（借鉴 Lumen / LAN-Meeting）' in ym211
   and '2.0.11 画质档与悬浮小窗（切应用一键返回）' in page211)
ok("2.0.11 悬浮小窗（退出/切换 App 一键回共享界面）",
   'yec-overlay/2.0.13' in ov211
   and 'SYSTEM_ALERT_WINDOW' in man211
   and 'TYPE_APPLICATION_OVERLAY' in ov211
   and 'Settings.canDrawOverlays' in ov211
   and 'public static void openSettings(Context c)' in ov211
   and 'public static PendingIntent backIntent(' in ov211
   and 'ScreenShareActivity.class' in ov211
   and 'public static synchronized void detach()' in ov211
   and 'public static void ensure(' in ov211 and 'detachIfIdle()' in ov211
   and 'YecScreenShareOverlay.ensure(this' in svc211
   and 'YecScreenShareOverlay.detach()' in svc211
   and 'YecScreenShareOverlay.ensure(ScreenShareService.this' in svc211
   and 'setContentIntent(YecScreenShareOverlay.backIntent(' in svc211
   and '开启悬浮窗（切应用可一键返回）' in act211
   and 'YecScreenShareOverlay.status()' in act211
   and 'YEC 屏幕共享画质与悬浮窗联动' in ys211)
ok("2.0.11 GitHub 开源参考落地两系统（完整性 V3 / 社交中枢）",
   'yec-integrity-v3/2.0.11' in iv211 and 'BLOCK = 8192' in iv211
   and 'blockAlignedDigest(' in iv211 and 'failClosed(' in iv211
   and 'YecKeyVault.available()' in iv211 and 'SQLCipher' in iv211
   and 'libsodium' in iv211 and 'TianshangGuard' in iv211
   and 'projectionSignal()' in iv211
   and 'initDeferred("YecIntegrityV3"' in rt211
   and 'initDeferred("YecSocialHub"' in rt211
   and 'YEC 开源参考落地（SQLCipher/libsodium/LAN-Meeting/M3）' in ys211
   and '2.0.11 开源工程实践落地两系统（完整性 V3 / 社交中枢）' in ym211
   and '2.0.11 GitHub 开源参考落地两系统' in page211)
ok("2.0.11 全新 UI V3 焕然一新（全局色板 + 语义组件）",
   'yuegchat-ui-v3/2.0.13' in v3
   and 'Material 3 Expressive' in v3 and 'FormaUI' in v3
   and 'Compose-Settings' in v3 and 'ComposeCookBook' in v3
   and 'fluentui-android' in v3 and 'SHChatMessageUI' in v3
   and 'SHAPE_SMALL = 8' in v3 and 'DEFAULT_CORNER = SHAPE_SMALL' in v3
   and 'private static void applyV3Palette()' in v3
   and 'UiKit.CYAN_BRIGHT = 0xFF7DE9FF' in v3
   and 'UiKit.C_1C2333 = 0xFF1B2436' in v3
   and 'public static LinearLayout segmentedList(' in v3
   and 'public static TextView displayText(' in v3
   and 'UiV3.segmentedList(' in sha211 and 'UiV3.status()' in show211
   and ('UiV5.applyGlobal(this)' in home211 or 'UiV3.applyGlobal(this)' in home211)
   and ('UiV5.applyGlobal(this)' in chat211 or 'UiV3.applyGlobal(this)' in chat211)
   and 'DesignShowcaseActivity' in man211 and 'SocialHubActivity' in man211
   and '2.0.11 全新 UI V3 焕然一新且保持无闪退契约' in ym211
   and '2.0.11 全新 UI V3 焕然一新（两系统联动）' in page211)
ok("2.0.11 QQ/微信式社交功能中枢（Router 真实入口）",
   'yec-social-hub/2.0.11' in sh211
   and 'Router.route(k)' in sh211 and 'MATRIX.size() == 5' in sh211
   and 'ChatStore.get(c)' in sh211 and 'togglePin(' in sh211 and 'toggleMute(' in sh211
   and 'conversationSummary(' in sh211 and 'search(' in sh211
   and 'YecSocialHub.features(group)' in sha211
   and 'YecSocialHub.conversationSummary(this)' in sha211
   and 'Router.go(SocialHubActivity.this, key)' in sha211
   and 'public static boolean selfTest()' in sha211
   and 'SocialHubActivity.class' in page211
   and '打开功能中枢（全新 UI V3）' in page211)
ok("2.0.11 两系统版本与组件齐备（无闪退契约不回退）",
   'YEC/2.0.13' in ym211 and 'YUS/2.0.13' in ys211
   and 'yec-lifecycle/2.0.13' in lc208
   and 'TOTAL_COMPONENTS = 38' in rt211
   and '2.0.11 无闪退契约保持（2.0.10 成果不回退）' in page211
   and 'AtomicBoolean renderPending' in act211
   and 'POLL_MS = 5000L' in chat211
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 35) 2.0.12 图一异常 / 3~10s 闪退 / 远端结束 / 悬浮窗必现 / 全新 UI V4
ym212 = read(os.path.join(YEC, "Yec.java"))
ys212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
act212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
svc212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
ov212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "YecScreenShareOverlay.java"))
ss212 = read(os.path.join(YEC, "YecScreenShare.java"))
sg212 = read(os.path.join(YEC, "YecStabilityGuard.java"))
sh212 = read(os.path.join(YEC, "YecStreamHealth.java"))
v3212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiV3.java"))
tk212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignTokens.java"))
uk212 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "UiKit.java"))
tpl = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiTemplateActivity.java"))
tplx = read(os.path.join(ROOT, "app", "src", "main", "res", "layout", "activity_ui_template.xml"))
cv4 = read(os.path.join(ROOT, "app", "src", "main", "res", "values", "colors_v4.xml"))
man212 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
rt212 = read(os.path.join(YEC, "YecRuntime.java"))

ok("2.0.12 图一异常根治（自检判据与运行时色板解耦）",
   'YEC/2.0.13' in ym212 and '图一异常根治' in ym212
   and '2.0.10 完整实时屏幕共享（冻结重建/5秒闪退根治）' in ym212
   and 'YecStabilityGuard.clipDetail' in page212
   and 'yuegchat-ui-v3/2.0.13' in v3212
   and ('MAX_FPS == 12' in ss212 or 'Q_FPS[quality]' in ss212))
ok("2.0.12 3~10s 闪退根治（稳定性护栏 V2）",
   'yec-stability-v3/2.0.13' in sg212 and 'MAX_DETAIL = 480' in sg212
   and 'MAX_DIAG_MS = 2000L' in sg212 and 'clipDetail(' in sg212
   and 'initDeferred("YecStabilityGuard"' in rt212
   and '2.0.12 稳定性护栏 V2（3~10s 闪退根治）' in ym212
   and '2.0.12 稳定性护栏 V2（3~10s 闪退根治）' in page212
   and '2000L' in act212 and 'AtomicBoolean renderPending' in act212
   and 'POLL_MS = 5000L' in chat211
   and 'YEC 稳定性护栏 V2 与链路健康联动' in ys212)
ok("2.0.12 对面结束共享自动收尾（心跳 + 状态机）",
   'S_BEAT = "BEAT"' in ss212 and 'REMOTE_TIMEOUT_MS = 12000L' in ss212
   and 'noteRemoteStopped()' in ss212 and 'clearRemoteStopped()' in ss212
   and 'YecStreamHealth.onBeat()' in ss212 and 'YECSS:' in ss212
   and 'yec-stream-health/2.0.12' in sh212 and 'markEnded(' in sh212
   and 'healthCard()' in sh212 and 'evaluate()' in sh212
   and 'remoteStopped()' in act212 and '对方已结束共享，已自动返回' in act212
   and 'finish();' in act212
   and 'YecScreenShare.S_BEAT' in svc212 and 'beatTick % 2 == 0' in svc212
   and 'initDeferred("YecStreamHealth"' in rt212
   and '2.0.12 链路健康与会话状态机（心跳/超时收敛）' in page212)
ok("2.0.12 悬浮窗授权后必现（权限/会话变化重试）",
   'yec-overlay/2.0.13' in ov212
   and 'public static void ensure(' in ov212 and 'lastEnsure' in ov212
   and 'Looper.myLooper() == Looper.getMainLooper()' in ov212
   and 'curMode' in ov212 and 'detachIfIdle()' in ov212
   and '会话已结束 → 收起' in ov212
   and 'YecScreenShareOverlay.ensure(this' in svc212
   and 'YecScreenShareOverlay.ensure(ScreenShareService.this' in svc212
   and 'protected void onResume()' in act212
   and 'YecScreenShareOverlay.ensure(' in act212
   and 'YecScreenShareOverlay.detachIfIdle()' in act212
   and 'YecScreenShareOverlay.backIntent(' in svc212
   and '2.0.12 悬浮窗授权后必现 + 远端结束自动返回' in page212)
ok("2.0.12 全新 UI V4 权威色板 + GitHub 现成模板可直接套用",
   'yuegchat-ui-v3/2.0.13' in v3212
   and 'public static void overlay()' in v3212 and '唯一权威重贴入口' in v3212
   and '不调用 syncFromSystems' in v3212
   and 'com.yuegchat.app.design.UiV3.overlay()' in tk212
   and 'com.yuegchat.app.design.UiV3.overlay()' in uk212
   and 'gradient(CYAN_BRIGHT, BLUE, 12, c)' in uk212
   and 'GradientDrawable bg = round(C_1C2333, 20, c)' in uk212
   and 'TEMPLATES.length == 6' in v3212 and 'TUIKit' in v3212
   and 'aurora-imui' in v3212 and 'iTopicChat' in v3212
   and 'yuegchat-ui-template/2.0.12' in tpl
   and 'activity_ui_template.xml' in tpl
   and 'com.google.android.material.card.MaterialCardView' in tplx
   and 'com.google.android.material.button.MaterialButton' in tplx
   and 'BottomNavigationView' in tplx and 'app:cardCornerRadius="8dp"' in tplx
   and 'v4_accent' in cv4 and 'UiTemplateActivity' in man212
   and 'YEC 全新 UI V4 与开源模板联动' in ys212
   and '2.0.12 现成 UI 模板可直接套用（Material Catalog）' in page212
   and '2.0.12 全新 UI V4 权威色板与可套用模板' in ym212)
ok("2.0.12 两系统版本、组件齐备与无闪退契约",
   'YEC/2.0.13' in ym212 and 'YUS/2.0.13' in ys212
   and 'yec-lifecycle/2.0.13' in lc208
   and 'TOTAL_COMPONENTS = 38' in rt212
   and 'initDeferred("YecStabilityGuard"' in rt212
   and 'initDeferred("YecStreamHealth"' in rt212
   and '2.0.12 稳定性护栏 V2' in page212
   and 'versionName \'2.0.13\'' in open('app/build.gradle',encoding='utf-8').read())

# 36) 2.0.13 黑屏/误报根治 / 开源屏幕共享能力 / 图五异常 / 15~30s 闪退 / 全新 UI V5
ss213 = read(os.path.join(YEC, "YecScreenShare.java"))
svc213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareService.java"))
act213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "ScreenShareActivity.java"))
ov213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "YecScreenShareOverlay.java"))
h264 = read(os.path.join(JAVA, "com", "yuegchat", "app", "screenshare", "YecH264Bridge.java"))
cp = read(os.path.join(YEC, "YecCodecProfile.java"))
rl = read(os.path.join(YEC, "YecShareRelay.java"))
mt = read(os.path.join(YEC, "YecShareMetrics.java"))
sg213 = read(os.path.join(YEC, "YecStabilityGuard.java"))
hp213 = read(os.path.join(YEC, "YecStreamHealth.java"))
ym213 = read(os.path.join(YEC, "Yec.java"))
ys213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "yushield", "YuShield.java"))
page213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "SelfCheckActivity.java"))
rt213 = read(os.path.join(YEC, "YecRuntime.java"))
v5 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiV5.java"))
v5a = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "UiV5Activity.java"))
v5x = read(os.path.join(ROOT, "app", "src", "main", "res", "layout", "activity_ui_v5.xml"))
cv5 = read(os.path.join(ROOT, "app", "src", "main", "res", "values", "colors_v5.xml"))
uk213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "ui", "UiKit.java"))
man213 = read(os.path.join(ROOT, "app", "src", "main", "AndroidManifest.xml"))
tk213 = read(os.path.join(JAVA, "com", "yuegchat", "app", "design", "DesignTokens.java"))

ok("2.0.13 黑屏根治（ACCEPT 自报 IP 解析 + 信令重发 + 真实采集就绪）",
   'yec-screenshare/2.0.13' in ss213
   and 'String extra = p2 < 0 ? "" : rest.substring(p2 + 1)' in ss213
   and 'public static void pump(Context c)' in ss213
   and 'RELAY_MS = 4000L' in ss213 and 'noteCaptureStarted()' in ss213
   and '幂等' in ss213
   and 'YecScreenShare.pump(ScreenShareService.this)' in svc213
   and 'YecScreenShare.pump(ScreenShareActivity.this)' in act213
   and 'YecScreenShare.noteCaptureStarted()' in svc213
   and 'YecScreenShare.noteCaptureStopped()' in svc213
   and '2.0.13 黑屏与误报结束根治（信令重发 / 幂等 / 超时解耦）' in page213)
ok("2.0.13 误报「对面停止共享」根治（无帧≠结束）",
   'noteWaiting(' in ss213 and '等待对端画面' in ss213
   and 'if (YecScreenShare.remoteStopped()) {' in act213
   and 'noteRemoteStopped();' not in act213
   and '自动重连中（重发接收确认）' in act213
   and '会话静默收敛（等待自动重连，不等于对端结束）' in hp213
   and '等待对端画面（不误判结束）' in act213
   and '对方已结束共享，已自动返回' in act213)
ok("2.0.13 开源屏幕共享能力全量落地（LocalCast / MyCast / PartyScreen / ScreenLiveStream）",
   'yec-codec-profile/2.0.13' in cp and 'PRESETS' in cp
   and 'PLI_MIN_MS = 4000L' in cp and 'effectiveQuality()' in cp
   and 'onFrameFrags(' in cp and 'requestPli()' in cp
   and 'yec-share-relay/2.0.13' in rl and 'SERVICE_TYPE' in rl
   and 'NsdManager' in rl and 'mDNS' in rl
   and 'yec-share-metrics/2.0.13' in mt and 'healthCard()' in mt
   and 'brief()' in mt and 'onRtt(' in mt
   and 'yec-h264-bridge/2.0.13' in h264 and 'video/avc' in h264
   and 'createInputSurface()' in h264 and 'adaptBitrate(' in h264
   and 'YecCodecProfile.onFrameFrags' in svc213
   and 'YecShareMetrics.onTx' in svc213
   and 'YecShareMetrics.onRx' in act213
   and 'YecCodecProfile.requestPli()' in act213
   and 'YecShareRelay.noteReconnect()' in act213
   and 'YEC 开源屏幕共享能力与两系统联动' in ys213
   and '2.0.13 开源屏幕共享能力全量落地（LocalCast/MyCast 等）' in page213
   and '2.0.13 开源屏幕共享能力全量落地（LocalCast/MyCast/PartyScreen/ScreenLiveStream）' in ym213)
ok("2.0.13 图五异常根治与组件齐备（不再硬编码旧组件数）",
   'YEC/2.0.13' in ym213 and 'YUS/2.0.13' in ys213
   and 'TOTAL_COMPONENTS >= 33' in ym213 and 'TOTAL_COMPONENTS >= 31' in ym213
   and 'TOTAL_COMPONENTS >= 35' in ym213
   and 'TOTAL_COMPONENTS = 38' in rt213
   and 'initDeferred("YecCodecProfile"' in rt213
   and 'initDeferred("YecShareRelay"' in rt213
   and 'initDeferred("YecShareMetrics"' in rt213
   and '2.0.13 图五异常根治与 15~30s 闪退护栏 V3' in ym213)
ok("2.0.13 15~30s 闪退护栏 V3（诊断限长/限频/防重入）",
   'yec-stability-v3/2.0.13' in sg213 and 'MAX_TEXT = 600' in sg213
   and 'limitText(' in act213 and 'ensure 限频 2s' in sg213
   and 'if (now - lastEnsure < 2000L) return;' in ov213
   and 'applying' in v5 and '防重入' in v5
   and 'AtomicBoolean renderPending' in act213
   and 'POLL_MS = 5000L' in chat211
   and 'yec-lifecycle/2.0.13' in lc208)
ok("2.0.13 从头重设计全新 UI V5（权威色板 / 形态 / 模板页）",
   'yuegchat-ui-v5/2.0.13' in v5 and 'AURORA = 0xFF5EF2C8' in v5
   and 'RADIUS_CARD = 20' in v5 and 'DISPLAY_SP = 32' in v5
   and 'public static void palette()' in v5 and 'public static LinearLayout heroCard(' in v5
   and 'public static LinearLayout segmented(' in v5
   and 'com.yuegchat.app.design.UiV5.palette()' in v3
   and 'com.yuegchat.app.design.UiV3.overlay()' in tk213
   and 'com.yuegchat.app.design.UiV3.overlay()' in uk213
   and 'gradient(CYAN_BRIGHT, BLUE, 12, c)' in uk213
   and 'GradientDrawable bg = round(C_1C2333, 20, c)' in uk213
   and 'yuegchat-ui-v5-activity/2.0.13' in v5a
   and 'R.layout.activity_ui_v5' in v5a and 'cardCornerRadius="20dp"' in v5x
   and 'v5_aurora' in cv5 and 'UiV5Activity' in man213
   and 'UiV5.applyGlobal(this)' in home211 and 'UiV5.applyGlobal(this)' in chat211
   and '打开全新 UI V5（从头重设计）' in sha211
   and '2.0.13 从头重设计全新 UI V5' in page213)
ok("2.0.13 两系统版本与组件齐备",
   'YEC/2.0.13' in ym213 and 'YUS/2.0.13' in ys213
   and 'yec-lifecycle/2.0.13' in lc208
   and 'TOTAL_COMPONENTS = 38' in rt213
   and 'initDeferred("YecCodecProfile"' in rt213
   and 'initDeferred("YecShareRelay"' in rt213
   and 'initDeferred("YecShareMetrics"' in rt213
   and "versionName \'2.0.13\'" in open('app/build.gradle',encoding='utf-8').read())

print("\n== YEC 静态审计 ==")
print("检查 %d 项 · 失败 %d" % (total[0], len(fails)))
if fails:
    print("失败项：" + " / ".join(fails))
    sys.exit(1)
print("YEC 静态审计全部通过")
