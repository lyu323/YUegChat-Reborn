# YUegChat 局域网消息中心（带 Web 管理网站）

## ⚡ 只有一条内网穿透隧道？照这 3 步做

```bash
./start_single_tunnel.sh mytoken          # 或 python3 server.py --single-port --token mytoken
```
1. 穿透平台建 **1 条 TCP 隧道**，本地端口填 `47832`（协议选 TCP，别选 HTTPS/HTTP 型/UDP）
2. App「联网服务」→ **远端投递** 填 `穿透域名:远程端口`
3. App「联网服务」→ **TCP 客户端** 也填**同一个** `穿透域名:远程端口`

控制台：`http://穿透域名:远程端口/?token=mytoken`

原理：`--single-port` 在 47832 上按首字节分流——HTTP 方法走网站与 `/api/message`，
JSON 行（`hello/msg/ping`）走实时下发与离线补发。所以一条隧道就能跑全部功能，
不需要 47833 的独立隧道。`python3 test_single_port.py` 可本地验证 6 项。


**可选组件**：App 本身是 P2P（每台手机自带 HTTP/TCP 服务端），不装后端也能局域网通信。后端用于：一台常开的机器（手机 / 树莓派 / PC / 服务器）做**消息中转 + 设备发现 + 离线队列 + 可视化管理**，让不同时段、蓝牙与局域网通道的消息汇合，并在浏览器里实时查看与发送。

## 网站长什么样
启动后浏览器打开 `http://本机IP:47832/`：
- 顶栏：版本、连接状态、自动刷新开关
- 概览卡片：运行时间 / 在线设备 / 消息总数 / 投递成功
- 实时速率图：最近 60 秒消息分布，明文/信封与加密消息双色叠加，EWMA 延迟
- 在线设备列表（TCP 在线 + 已注册离线）、消息流（密文只显示前缀与长度）
- 发送消息控制台（可广播/定向）、运行日志、服务配置（TTL 在线修改）
- 霓虹暗色主题与 App 一致，移动端自适应，纯原生 HTML/CSS/JS 零框架

## 文件
| 文件 | 说明 |
|---|---|
| `server.py` | Python 3.8+ 零依赖主服务：网站 + HTTP 47832 + TCP 47833 + SQLite 离线队列 + 去重 + TTL + 心跳 + 可选 token + 日志脱敏 |
| `server.rs` | Rust 单文件版（`rustc -O server.rs -o yuegchat-backend`，零 crate）：`include_str!` 把网站编进二进制，接口与 Python 版对齐 |
| `web/index.html` `web/style.css` `web/app.js` | 管理站点前端（2 秒轮询、canvas 速率图、发送/配置交互） |
| `test_backend.py` | 20 项端到端自检（网站 3 项 + HTTP 11 项 + TCP 4 项 + 扩展接口），本地实测全通过 |
| `test_single_port.py` | 单端口复用自检 6 项（一条隧道跑全部功能），本地实测全通过 |

## 启动
```bash
python3 server.py                          # 默认 0.0.0.0:47832 / TCP 47833
python3 server.py --token mytoken --ttl 604800 --web ./web
python3 test_backend.py                    # 自检 20 项
python3 test_single_port.py                # 单端口复用自检 6 项
python3 server.py --single-port --token mytoken
# ↑ 内网穿透「一条隧道只能选一个协议」时用：HTTP 端口同时接收 TCP 行协议

rustc -O server.rs -o yuegchat-backend && ./yuegchat-backend
# 浏览器：http://127.0.0.1:47832/
```
启用 `--token` 后：HTTP 需 `X-YuegChat-Token` 头、TCP hello 带 `token` 字段；网站可在 URL 加 `?token=xxx`（app.js 自动带请求头）。

## 协议（与 App 内置 LocalNetworkServer 完全一致）
| 端口 | 接口 | 说明 |
|---|---|---|
| HTTP 47832 | `GET /` | **管理网站首页** |
| | `GET /static/style.css` `/static/app.js` | 站点静态资源 |
| | `GET /api/status` `/api/stats` | 状态 / 运行指标（成功率、速率、加密分布、EWMA 延迟） |
| | `GET /api/peers` `/api/messages?peer=x` `/api/health` | 设备 / 消息 / 健康 |
| | `GET /api/log` `GET|POST /api/config` | 环形日志 / 查看与修改 TTL |
| | `POST /api/message` | `{"from","name","text"}`，返回 `{"ok":true,...}`（App `sendHttp` 据此判送达） |
| | `POST /api/send` | 网站发消息（支持 `to` 定向、留空广播） |
| | `POST /api/friend` `/api/ack` `/api/clear` | 好友关系 / 投递确认 / 清理已投递 |
| TCP 47833 | `{"t":"hello","id","name"}` | 注册；上线自动补发离线队列 |
| | `{"t":"msg","to","text","msgId"}` | to 为空=广播；回 `{"t":"ack","msgId"}` |
| | `{"t":"ping"}` | 回 pong；与 App 客户端 20s 心跳对齐 |

## 与 App 对接
1. 「联网服务」页 → 远端投递填后端 IP（如 `192.168.1.10:47832`），App 发消息会 `POST /api/message`；
2. 「联网服务」页 → TCP 客户端连 `192.168.1.10:47833`，即可收到后端实时转发与离线补发；
3. 局域网 UDP 47831（LanHub 发现/广播）和蓝牙 RFCOMM（BtHub，仅已配对设备）**不经后端**，仍由 App 直连；同一条消息经多通道到达时由 App 的 Rust 去重只落库一次。

## 安全与边界
- `YGE1:` 信封、`YG2:` 本地认证密文、`SECURE2:`/`SECURE1:` 端到端密文一律**原样转发不解密**，后端只按 `msgId` 去重、按 `to` 路由、按 TTL 清理；日志只记前缀与长度，网站消息流同样只显示密文标签。
- 默认局域网免鉴权；`--token` 启用简单鉴权。离线队列 Python 版用 SQLite、Rust 版用 jsonl 持久化。
- 不含公网穿透、TLS、云账号、推送、支付、实时音视频信令；如需跨网使用，请置于内网 / VPN / 反向代理之后。

## 云端数据后端（1.0.21 新增，带网站）
| 文件 | 说明 |
|---|---|
| `cloud_server.py` | 云端数据服务（默认端口 **47834**，零依赖）：快照上传/校验/历史/取回/下载/删除/注册设备/配置/日志，SQLite 持久化，每账号保留 N 份 |
| `cloud_web/index.html\|style.css\|app.js` | 云端管理站点：同步账号、快照列表、详情预览、下载/删除、近 7 日趋势、配置、日志（3 秒轮询、霓虹暗色、移动端自适应） |
| `test_cloud.py` | 16 项自检（网站 3 项 + 上传/坏校验拒收/保留策略/取回/下载/删除/配置/日志） |

```bash
python3 cloud_server.py                      # 浏览器 http://本机IP:47834/
python3 cloud_server.py --token mytoken --max-snapshots 20
python3 test_cloud.py
```
App 对接：「云端数据」页把地址填为 `本机IP:47834`（启用 token 时填令牌），点「上传备份」生成快照、「下载恢复」按最新快照合并回本机；管理站点可预览/下载/删除快照。

快照结构由 `CloudSync.snapshot()` 生成：`profile` / `appearance` / `wallet`（余额、积分、账单）/ `member`（等级、经验、VIP）/ `chatSettings`（置顶、免打扰、草稿）/ 可选 `messages`（默认关闭，编码后的消息内容）。服务端**整包原样存储**，不解析业务字段、不解密密文，只校验 checksum 格式并自算 sha256 保证存储完整性。恢复是合并语义：不覆盖账号身份与已有消息。


## 内网穿透：一条隧道只能选一种协议时怎么选

**选 TCP，不要选 HTTPS/HTTP 型隧道，也不要选 UDP/WOL。**

原因：App 的「远端投递」是裸 Socket 发 `POST /api/message HTTP/1.1`（`sendHttpSync` 里
只是把 `https://` 前缀剥掉，并不做 TLS 握手）。所以：
- **HTTPS 隧道**：平台在边缘终止 TLS，App 明文 HTTP 打到 443 会直接失败；
- **HTTP 型（域名/反代）隧道**：网站和 `/api/message` 可用，但 TCP 47833 的
  `hello/msg/ping` 长连接过不来 → 控制台在、实时收件与离线补发没了；
- **UDP 隧道**：只适合 VoIP 音频 47836，消息和控制台都丢；
- **WOL**：与消息后端无关；
- **TCP 隧道**：按字节流转发，不解析协议，天然兼容网站 + 裸 HTTP POST + JSON 行协议。

### 情况 A：能开多条隧道（最常见）
开 **2 条 TCP 隧道**，分别映射本地 `47832`（网站 + 发消息）与 `47833`（实时下发/离线补发）：
1. 「联网服务」→ 远端投递填 `穿透域名:远程端口A`
2. 「联网服务」→ TCP 客户端连 `穿透域名:远程端口B`
控制台 `http://穿透域名:远程端口A/`（启用 token 时加 `?token=xxx`）。不用改任何代码。

### 情况 B：账号只允许一条隧道
启动加 `--single-port`，让 `47832` 同时识别 HTTP 与 JSON 行协议（首字节分流）：

```bash
python3 server.py --single-port --token mytoken
# 穿透平台：1 条 TCP 隧道，本地端口 47832
```
App 两处都填**同一个** `穿透域名:远程端口`：远端投递走 HTTP POST，TCP 客户端走 JSON 行，
网站也在同一端口。独立 47833 仍保留给局域网直连，不受影响。

### 公网安全
`--token` 必开；控制台别裸奔公网，建议再叠一层反代密码。后端只做 `msgId` 去重、
`to` 路由、TTL 清理，密文原样透传不解密。若要真正的 HTTPS，在**服务端前面**放
Caddy/Nginx 做 TLS 终止并把明文转发到 47832，App 仍连 TCP 隧道的明文侧。
