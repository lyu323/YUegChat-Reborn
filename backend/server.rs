//! YUegChat 局域网后端 · Rust 单文件版（零第三方依赖）
//! 编译：rustc -O server.rs -o yuegchat-backend
//! 运行：./yuegchat-backend --http-port 47832 --tcp-port 47833 [--token xxx]
//!
//! 与 App 内置协议兼容：HTTP 47832 (/api/status|/api/peers|/api/messages|POST /api/message|
//! /api/friend|/api/ack|/api/health) + TCP 47833 行协议 (hello/msg/ping/peers)。
//! YG2: / SECURE3: / SECURE2: / YGE1: 密文与信封原样透传，后端只按 msgId 去重、按 to 路由、不解密。

use std::collections::{HashMap, HashSet};
use std::fs::{File, OpenOptions};
use std::io::{BufRead, BufReader, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::sync::{Arc, Mutex};
use std::time::{SystemTime, UNIX_EPOCH};

const VERSION: &str = "yuegchat-backend-rs/1.1.0-web";
// 网站文件编译进二进制，单文件发布即可直接用浏览器管理
const WEB_INDEX: &str = include_str!("web/index.html");
const WEB_CSS: &str = include_str!("web/style.css");
const WEB_JS: &str = include_str!("web/app.js");

#[derive(Clone)]
struct Msg {
    mid: String, from: String, name: String, to: String,
    text: String, crypto: String, ts: u64, delivered: bool,
}

struct State {
    msgs: Vec<Msg>,
    seen: HashSet<String>,
    peers: HashMap<String, (String, String, u64)>,   // id -> (name, ip, last_seen)
    conns: HashMap<String, TcpStream>,               // id -> 在线 TCP 连接（写端）
    token: String,
    http_port: u16, tcp_port: u16,
    db: String,
    logs: Vec<String>,
    ttl: u64,
    started: u64,
}

type Shared = Arc<Mutex<State>>;

fn push_log(st: &Shared, msg: &str) {
    if let Ok(mut g) = st.lock() {
        g.logs.push(format!("[{}] {}", now_ms() / 1000 % 86400, msg));
        if g.logs.len() > 300 { g.logs.remove(0); }
    }
}

fn now_ms() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as u64).unwrap_or(0)
}

fn json_escape(s: &str) -> String {
    let mut o = String::with_capacity(s.len() + 8);
    for c in s.chars() {
        match c {
            '"' => o.push_str("\\\""), '\\' => o.push_str("\\\\"),
            '\n' => o.push_str("\\n"), '\r' => o.push_str("\\r"), '\t' => o.push_str("\\t"),
            c if (c as u32) < 0x20 => o.push_str(&format!("\\u{:04x}", c as u32)),
            c => o.push(c),
        }
    }
    o
}

/// 极简 JSON 取字符串字段（够用于协议字段，不引入 serde）
fn field(s: &str, key: &str) -> String {
    let pat = format!("\"{}\"", key);
    let mut i = match s.find(&pat) { Some(v) => v + pat.len(), None => return String::new() };
    let b = s.as_bytes();
    while i < b.len() && b[i] != b':' { i += 1; }
    i += 1;
    while i < b.len() && b[i].is_ascii_whitespace() { i += 1; }
    if i >= b.len() || b[i] != b'"' { return String::new(); }
    i += 1;
    let mut buf: Vec<u8> = Vec::new();
    while i < b.len() && b[i] != b'"' {
        if b[i] == b'\\' && i + 1 < b.len() {
            i += 1;
            buf.push(match b[i] { b'n' => b'\n', b'r' => b'\r', b't' => b'\t', x => x });
        } else { buf.push(b[i]); }
        i += 1;
    }
    String::from_utf8_lossy(&buf).into_owned()   // 中文等 UTF-8 原样还原
}

fn crypto_of(text: &str) -> String {
    for p in ["YG2:", "SECURE3:", "SECURE2:", "SECURE1:"] {
        if text.starts_with(p) { return p.trim_end_matches(':').to_string(); }
    }
    "none".to_string()
}

fn summarize(text: &str) -> String {
    for p in ["YG2:", "SECURE3:", "SECURE2:", "SECURE1:", "YGE1:", "YUEGSEC:"] {
        if text.starts_with(p) { return format!("{}… [{} 字, 不解密]", p, text.len()); }
    }
    if text.len() > 24 { format!("{}…", &text[..24]) } else { text.to_string() }
}

/// sha256-less 稳定摘要：FNV-1a 64 位，够做 msgId 去重（Rust 核心层有 SHA-256）
fn digest(s: &str) -> String {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() { h ^= *b as u64; h = h.wrapping_mul(0x100000001b3); }
    format!("{:016x}", h)
}

fn msg_id_of(text: &str, from: &str) -> String {
    if text.starts_with("YGE1:") {
        let v = field(&text[5..], "msgId");
        if !v.is_empty() { return v; }
    }
    digest(&format!("{}|{}", from, text))
}

fn persist(st: &Shared, m: &Msg) {
    let db = st.lock().unwrap().db.clone();
    if let Ok(mut f) = OpenOptions::new().create(true).append(true).open(&db) {
        let _ = writeln!(f, "{}", msg_json(m));
    }
}

fn msg_json(m: &Msg) -> String {
    format!("{{\"msgId\":\"{}\",\"from\":\"{}\",\"name\":\"{}\",\"to\":\"{}\",\"text\":\"{}\",\"crypto\":\"{}\",\"ts\":{},\"delivered\":{}}}",
        json_escape(&m.mid), json_escape(&m.from), json_escape(&m.name), json_escape(&m.to),
        json_escape(&m.text), m.crypto, m.ts, m.delivered)
}

fn load_db(st: &Shared) {
    let db = st.lock().unwrap().db.clone();
    if let Ok(f) = File::open(&db) {
        for line in BufReader::new(f).lines().flatten() {
            let m = Msg {
                mid: field(&line, "msgId"), from: field(&line, "from"),
                name: field(&line, "name"), to: field(&line, "to"),
                text: field(&line, "text"), crypto: field(&line, "crypto"),
                ts: field(&line, "ts").parse().unwrap_or(0),
                delivered: line.contains("\"delivered\":true"),
            };
            if m.mid.is_empty() { continue; }
            let mut s = st.lock().unwrap();
            if s.seen.insert(m.mid.clone()) { s.msgs.push(m); }
        }
    }
}

/// 落库 + 去重，返回 (是否新消息, msgId)
fn store(st: &Shared, from: &str, name: &str, to: &str, text: &str, mid_hint: &str) -> (bool, String) {
    let mid = if mid_hint.is_empty() { msg_id_of(text, from) } else { mid_hint.to_string() };
    let m = Msg { mid: mid.clone(), from: from.to_string(), name: name.to_string(),
                  to: to.to_string(), text: text.to_string(), crypto: crypto_of(text),
                  ts: now_ms(), delivered: false };
    {
        let mut s = st.lock().unwrap();
        if !s.seen.insert(mid.clone()) { return (false, mid); }
        s.msgs.push(m.clone());
        if s.msgs.len() > 5000 { s.msgs.remove(0); }
    }
    persist(st, &m);
    println!("[store] {} → {} : {}", from, if to.is_empty() { "广播" } else { to }, summarize(text));
    (true, mid)
}

fn tcp_line(stream: &TcpStream, obj: &str) -> bool {
    let mut s = match stream.try_clone() { Ok(v) => v, Err(_) => return false };
    s.write_all(obj.as_bytes()).is_ok() && s.write_all(b"\n").is_ok() && s.flush().is_ok()
}

fn fanout(st: &Shared, from: &str, name: &str, to: &str, text: &str, mid: &str) -> usize {
    let payload = format!("{{\"t\":\"msg\",\"from\":\"{}\",\"name\":\"{}\",\"text\":\"{}\",\"msgId\":\"{}\",\"ts\":{}}}",
        json_escape(from), json_escape(name), json_escape(text), json_escape(mid), now_ms());
    let mut n = 0;
    let mut dead = Vec::new();
    {
        let s = st.lock().unwrap();
        for (id, c) in &s.conns {
            if id == from || (!to.is_empty() && id != to) { continue; }
            if tcp_line(c, &payload) { n += 1; } else { dead.push(id.clone()); }
        }
    }
    if !dead.is_empty() {
        let mut s = st.lock().unwrap();
        for d in dead { s.conns.remove(&d); }
    }
    n
}

fn broadcast_peers(st: &Shared) {
    let mut list = Vec::new();
    {
        let s = st.lock().unwrap();
        for (id, (name, ip, seen)) in &s.peers {
            list.push(format!("{{\"id\":\"{}\",\"name\":\"{}\",\"ip\":\"{}\",\"last_seen\":{}}}",
                json_escape(id), json_escape(name), json_escape(ip), seen));
        }
    }
    let obj = format!("{{\"t\":\"peers\",\"peers\":[{}]}}", list.join(","));
    let s = st.lock().unwrap();
    for c in s.conns.values() { let _ = tcp_line(c, &obj); }
}

fn tcp_client(stream: TcpStream, addr: std::net::SocketAddr, st: Shared) {
    let _ = stream.set_read_timeout(Some(std::time::Duration::from_secs(120)));
    let mut reader = match stream.try_clone() { Ok(v) => BufReader::new(v), Err(_) => return };
    let mut id = String::new();
    let mut line = String::new();
    loop {
        line.clear();
        match reader.read_line(&mut line) {
            Ok(0) | Err(_) => break,
            Ok(_) => {}
        }
        let s = line.trim().to_string();
        if s.is_empty() { continue; }
        let t = field(&s, "t");
        match t.as_str() {
            "hello" => {
                let token = field(&s, "token");
                let need = st.lock().unwrap().token.clone();
                if !need.is_empty() && token != need {
                    let _ = tcp_line(&stream, "{\"t\":\"error\",\"msg\":\"token 不正确\"}");
                    break;
                }
                id = field(&s, "id");
                if id.is_empty() { id = addr.ip().to_string(); }
                let name = field(&s, "name");
                {
                    let mut g = st.lock().unwrap();
                    if let Some(old) = g.conns.remove(&id) { let _ = old.shutdown(std::net::Shutdown::Both); }
                    g.conns.insert(id.clone(), match stream.try_clone() { Ok(v) => v, Err(_) => break });
                    g.peers.insert(id.clone(), (name.clone(), addr.ip().to_string(), now_ms()));
                }
                let _ = tcp_line(&stream, &format!("{{\"t\":\"hello\",\"id\":\"{}\",\"name\":\"YUegChat 后端\",\"version\":\"{}\"}}",
                    json_escape(&id), VERSION));
                // 上线补发离线队列
                let pending: Vec<Msg> = {
                    let g = st.lock().unwrap();
                    g.msgs.iter().filter(|m| !m.delivered && (m.to.is_empty() || m.to == id)).cloned().collect()
                };
                for m in pending {
                    let p = format!("{{\"t\":\"msg\",\"from\":\"{}\",\"name\":\"{}\",\"text\":\"{}\",\"msgId\":\"{}\"}}",
                        json_escape(&m.from), json_escape(&m.name), json_escape(&m.text), json_escape(&m.mid));
                    if tcp_line(&stream, &p) {
                        let mut g = st.lock().unwrap();
                        if let Some(x) = g.msgs.iter_mut().find(|x| x.mid == m.mid) { x.delivered = true; }
                    }
                }
                broadcast_peers(&st);
                println!("[tcp] hello {} ({})", id, addr.ip());
                push_log(&st, &format!("[tcp] hello {} ({})", id, addr.ip()));
            }
            "msg" => {
                let text = field(&s, "text");
                let to = field(&s, "to");
                let frm = { let v = field(&s, "from"); if v.is_empty() { id.clone() } else { v } };
                let name = field(&s, "name");
                let hint = field(&s, "msgId");
                let (ok, mid) = store(&st, &frm, &name, &to, &text, &hint);
                if ok { fanout(&st, &frm, &name, &to, &text, &mid); }
                let _ = tcp_line(&stream, &format!("{{\"t\":\"ack\",\"msgId\":\"{}\",\"duplicate\":{}}}",
                    json_escape(&mid), !ok));
            }
            "ping" => { let _ = tcp_line(&stream, &format!("{{\"t\":\"pong\",\"ts\":{}}}", now_ms())); }
            "peers" => broadcast_peers(&st),
            "ack" => {
                let mid = field(&s, "msgId");
                let mut g = st.lock().unwrap();
                if let Some(x) = g.msgs.iter_mut().find(|x| x.mid == mid) { x.delivered = true; }
            }
            _ => {}
        }
    }
    if !id.is_empty() {
        let mut g = st.lock().unwrap();
        if g.conns.get(&id).map(|c| c.peer_addr().ok() == stream.peer_addr().ok()).unwrap_or(false) {
            g.conns.remove(&id);
        }
        println!("[tcp] 断开 {}", id);
        drop(g);
        broadcast_peers(&st);
    }
}

fn tcp_server(host: &str, port: u16, st: Shared) {
    let l = TcpListener::bind((host, port)).expect("TCP 端口被占用");
    println!("[tcp] 监听 {}:{}", host, port);
    for s in l.incoming().flatten() {
        let addr = s.peer_addr().ok().unwrap_or_else(|| "0.0.0.0:0".parse().unwrap());
        let st2 = st.clone();
        std::thread::spawn(move || tcp_client(s, addr, st2));
    }
}

fn respond(stream: &mut TcpStream, code: u16, ctype: &str, body: &str) {
    let reason = if code == 200 { "OK" } else if code == 400 { "Bad Request" }
                 else if code == 401 { "Unauthorized" } else { "Not Found" };
    let head = format!("HTTP/1.1 {} {}\r\nContent-Type: {}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
        code, reason, ctype, body.as_bytes().len());
    let _ = stream.write_all(head.as_bytes());
    let _ = stream.write_all(body.as_bytes());
    let _ = stream.flush();
}

fn status_json(st: &Shared) -> String {
    let g = st.lock().unwrap();
    let now = now_ms();
    let recent = g.msgs.iter().filter(|m| now.saturating_sub(m.ts) < 60_000).count();
    let enc_recent = g.msgs.iter().filter(|m| now.saturating_sub(m.ts) < 60_000 && m.crypto != "none").count();
    let enc = g.msgs.iter().filter(|m| m.crypto != "none").count();
    let ok = g.msgs.iter().filter(|m| m.delivered).count();
    let pending = g.msgs.len() - ok;
    format!("{{\"ok\":true,\"service\":\"{}\",\"uptime\":{},\"http_port\":{},\"tcp_port\":{},\"auth\":{},\"ttl_seconds\":{},\"accounts\":{},\"tcp_connections\":{},\"messages\":{},\"queue_pending\":{},\"delivery_ok\":{},\"delivery_fail\":{},\"ewma_ms\":0.0,\"rate_60s\":{},\"crypto_total\":{},\"crypto_recent\":{},\"crypto\":\"YG2/SECURE3/SECURE2 原样透传(不解密)\"}}",
        VERSION, now.saturating_sub(g.started) / 1000, g.http_port, g.tcp_port, !g.token.is_empty(), g.ttl,
        g.peers.len(), g.conns.len(), g.msgs.len(), pending, ok, pending,
        recent, enc, enc_recent)
}
fn peers_json(st: &Shared) -> String {
    let g = st.lock().unwrap();
    let mut live: Vec<String> = Vec::new();
    let mut known: Vec<String> = Vec::new();
    for (id, (name, ip, seen)) in &g.peers {
        let o = format!("{{\"id\":\"{}\",\"name\":\"{}\",\"ip\":\"{}\",\"last_seen\":{}}}",
            json_escape(id), json_escape(name), json_escape(ip), seen);
        if g.conns.contains_key(id) { live.push(o.clone()); }
        known.push(o);
    }
    format!("{{\"ok\":true,\"live\":[{}],\"known\":[{}]}}", live.join(","), known.join(","))
}

fn http_client(mut stream: TcpStream, st: Shared) {
    let _ = stream.set_read_timeout(Some(std::time::Duration::from_secs(10)));
    let mut buf = Vec::new();
    let mut tmp = [0u8; 4096];
    let mut header_end = None;
    loop {
        match stream.read(&mut tmp) {
            Ok(0) | Err(_) => break,
            Ok(n) => buf.extend_from_slice(&tmp[..n]),
        }
        if let Some(p) = buf.windows(4).position(|w| w == b"\r\n\r\n") { header_end = Some(p + 4); break; }
        if buf.len() > 1 << 20 { break; }
    }
    let he = match header_end { Some(v) => v, None => return };
    let head = String::from_utf8_lossy(&buf[..he]).to_string();
    let first = head.lines().next().unwrap_or("");
    let mut it = first.split_whitespace();
    let method = it.next().unwrap_or("").to_string();
    let full = it.next().unwrap_or("/").to_string();
    let (path, query) = match full.find('?') {
        Some(i) => (full[..i].to_string(), full[i + 1..].to_string()),
        None => (full.clone(), String::new()),
    };
    let mut len = 0usize;
    let mut token = String::new();
    for l in head.lines() {
        let low = l.to_ascii_lowercase();
        if low.starts_with("content-length:") { len = l[15..].trim().parse().unwrap_or(0); }
        if low.starts_with("x-yuegchat-token:") { token = l[17..].trim().to_string(); }
    }
    while buf.len() < he + len {
        match stream.read(&mut tmp) { Ok(0) | Err(_) => break, Ok(n) => buf.extend_from_slice(&tmp[..n]) }
    }
    let body = String::from_utf8_lossy(&buf[he..(he + len).min(buf.len())]).to_string();
    let need = st.lock().unwrap().token.clone();
    let authorized = need.is_empty() || token == need;

    if method == "GET" {
        if path == "/" || path == "/index.html" {
            return respond(&mut stream, 200, "text/html; charset=utf-8", WEB_INDEX);
        }
        if path == "/static/style.css" {
            return respond(&mut stream, 200, "text/css; charset=utf-8", WEB_CSS);
        }
        if path == "/static/app.js" {
            return respond(&mut stream, 200, "application/javascript; charset=utf-8", WEB_JS);
        }
        if path == "/favicon.ico" {
            return respond(&mut stream, 204, "image/x-icon", "");
        }
    }
    if !authorized {
        return respond(&mut stream, 401, "application/json", "{\"ok\":false,\"error\":\"token 不正确\"}");
    }
    match (method.as_str(), path.as_str()) {
        ("GET", "/api/health") => respond(&mut stream, 200, "application/json",
            &format!("{{\"ok\":true,\"service\":\"{}\"}}", VERSION)),
        ("GET", "/api/status") | ("GET", "/api/stats") =>
            respond(&mut stream, 200, "application/json", &status_json(&st)),
        ("GET", "/api/log") => {
            let lines: Vec<String> = {
                let g = st.lock().unwrap();
                g.logs.iter().map(|l| format!("\"{}\"", json_escape(l))).collect()
            };
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"lines\":[{}]}}", lines.join(",")))
        }
        ("GET", "/api/config") => {
            let g = st.lock().unwrap();
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"ttl\":{},\"auth\":{},\"version\":\"{}\"}}",
                    g.ttl, !g.token.is_empty(), VERSION))
        },
        ("GET", "/api/peers") => respond(&mut stream, 200, "application/json", &peers_json(&st)),
        ("GET", "/api/messages") => {
            let peer = query.split('&').find_map(|kv| kv.strip_prefix("peer=")).unwrap_or("");
            let pending = query.contains("pending=1");
            let arr = {
                let g = st.lock().unwrap();
                g.msgs.iter().rev().filter(|m| (m.to.is_empty() || m.to == peer)
                        && (!pending || !m.delivered)).take(200)
                    .map(|m| msg_json(m)).collect::<Vec<_>>()
            };
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"messages\":[{}]}}", arr.join(",")))
        }
        ("POST", "/api/send") | ("POST", "/api/message") => {
            let frm = field(&body, "from");
            let name = field(&body, "name");
            let text = field(&body, "text");
            let to = field(&body, "to");
            if text.is_empty() {
                return respond(&mut stream, 400, "application/json", "{\"ok\":false,\"error\":\"text 不能为空\"}");
            }
            let (ok, mid) = store(&st, &frm, &name, &to, &text, &field(&body, "msgId"));
            let sent = if ok { fanout(&st, &frm, &name, &to, &text, &mid) } else { 0 };
            {
                let mut g = st.lock().unwrap();
                g.peers.insert(frm.clone(), (name.clone(), "http".to_string(), now_ms()));
            }
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"msgId\":\"{}\",\"duplicate\":{},\"forwarded\":{},\"queued\":{}}}",
                    json_escape(&mid), !ok, sent, !ok || sent == 0))
        }
        ("POST", "/api/friend") => respond(&mut stream, 200, "application/json", "{\"ok\":true}"),
        ("POST", "/api/config") => {
            let v = field(&body, "ttl").parse::<u64>().unwrap_or(0);
            if v < 60 || v > 2592000 {
                return respond(&mut stream, 400, "application/json",
                    "{\"ok\":false,\"error\":\"ttl 需在 60 ~ 2592000 秒\"}");
            }
            { let mut g = st.lock().unwrap(); g.ttl = v; }
            push_log(&st, &format!("[config] TTL → {} 秒", v));
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"ttl\":{}}}", v))
        }
        ("POST", "/api/clear") => {
            let n = {
                let mut g = st.lock().unwrap();
                let before = g.msgs.len();
                g.msgs.retain(|m| !m.delivered);
                before - g.msgs.len()
            };
            push_log(&st, &format!("[clear] 清理已投递消息 {} 条", n));
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"removed\":{}}}", n))
        },
        ("POST", "/api/ack") => {
            let mid = field(&body, "msgId");
            let mut g = st.lock().unwrap();
            if let Some(m) = g.msgs.iter_mut().find(|m| m.mid == mid) { m.delivered = true; }
            respond(&mut stream, 200, "application/json",
                &format!("{{\"ok\":true,\"msgId\":\"{}\"}}", json_escape(&mid)))
        }
        _ => respond(&mut stream, 404, "application/json", "{\"ok\":false,\"error\":\"未知接口\"}"),
    }
}

fn arg(args: &[String], key: &str, default: &str) -> String {
    args.iter().position(|a| a == key)
        .and_then(|i| args.get(i + 1)).cloned().unwrap_or_else(|| default.to_string())
}

fn main() {
    let args: Vec<String> = std::env::args().collect();
    let http_port: u16 = arg(&args, "--http-port", "47832").parse().unwrap_or(47832);
    let tcp_port: u16 = arg(&args, "--tcp-port", "47833").parse().unwrap_or(47833);
    let host = arg(&args, "--host", "0.0.0.0");
    let token = arg(&args, "--token", "");
    let db = arg(&args, "--db", "yuegchat_backend.jsonl");
    let st: Shared = Arc::new(Mutex::new(State {
        msgs: Vec::new(), seen: HashSet::new(), peers: HashMap::new(), conns: HashMap::new(),
        token, http_port, tcp_port, db, logs: Vec::new(), ttl: 604800, started: now_ms(),
    }));
    load_db(&st);
    let s2 = st.clone();
    let h = host.clone();
    std::thread::spawn(move || tcp_server(&h, tcp_port, s2));
    let l = TcpListener::bind((host.as_str(), http_port)).expect("HTTP 端口被占用");
    println!("[http] 监听 {}:{} · 持久化 {} · token {}", host, http_port,
        st.lock().unwrap().db, if st.lock().unwrap().token.is_empty() { "关闭（局域网模式）" } else { "已启用" });
    push_log(&st, &format!("[ready] {} 已启动 · 网站 http://{}:{}/", VERSION, host, http_port));
    println!("[ready] {} 已启动 · 网站 http://{}:{}/", VERSION, host, http_port);
    for s in l.incoming().flatten() {
        let s3 = st.clone();
        std::thread::spawn(move || http_client(s, s3));
    }
}
