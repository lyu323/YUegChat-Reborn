//! 二维码内容解析（纯 Rust，零依赖）
//! 与 Java QRIntent 保持同一口径：可读中文说明 + 机读行，逐行扫描。

pub const TEXT: i32 = 0;
pub const ADD_FRIEND: i32 = 1;
pub const JOIN_GROUP: i32 = 2;
pub const LOGIN: i32 = 3;
pub const KEY: i32 = 4;
pub const PAY: i32 = 5;
pub const HANDSHAKE: i32 = 6;
pub const ACCOUNT: i32 = 7;
/// 1.0.46：YEC 签名付款码 / 收款码（含账号串，绝不能被当加好友码）
pub const PAYMENT: i32 = 8;
/// 1.0.46：YEC 内部控制报文（转账到账 / 资料卡 / 媒体元数据 / 呼叫信令）
pub const CONTROL: i32 = 9;

pub const SEP: char = '\u{1f}'; // 单元分隔符，业务文本中不可能出现

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Parsed {
    pub kind: i32,
    pub account: String,
    pub gid: String,
    pub payload: String,
}

impl Parsed {
    pub fn new(kind: i32) -> Self {
        Parsed { kind, account: String::new(), gid: String::new(), payload: String::new() }
    }
    /// JNI 边界只用一根字符串：kind SEP account SEP gid SEP payload
    pub fn serialize(&self) -> String {
        format!("{}{}{}{}{}{}{}", self.kind, SEP, self.account, SEP, self.gid, SEP, self.payload)
    }
    pub fn deserialize(s: &str) -> Option<Parsed> {
        let v: Vec<&str> = s.split(SEP).collect();
        if v.len() != 4 { return None; }
        Some(Parsed {
            kind: v[0].parse().ok()?, account: v[1].to_string(),
            gid: v[2].to_string(), payload: v[3].to_string(),
        })
    }
}

pub fn is_account(s: &str) -> bool {
    let b = s.as_bytes();
    if b.len() == 14 && eq_ignore_case(&b[..2], b"yg") && b[2..].iter().all(|c| c.is_ascii_hexdigit()) {
        return true;
    }
    if b.len() >= 11 && eq_ignore_case(&b[..3], b"teg") && b[3..].iter().all(|c| c.is_ascii_digit()) {
        return true;
    }
    false
}

pub fn is_gid(s: &str) -> bool {
    let b = s.as_bytes();
    b.len() >= 7 && b.len() <= 13 && (b[0] == b'g' || b[0] == b'G')
        && b[1..].iter().all(|c| c.is_ascii_digit())
}

fn eq_ignore_case(a: &[u8], b: &[u8]) -> bool {
    a.len() == b.len() && a.iter().zip(b).all(|(x, y)| x.eq_ignore_ascii_case(y))
}

/// 从任意一行里抠出账号 / 群号（不依赖正则 crate）
fn token_at(line: &str, from: usize) -> Option<(String, i32)> {
    let b = line.as_bytes();
    if from >= b.len() { return None; }
    for i in from..b.len() {
        // yg + 12 hex
        if i + 14 <= b.len() && eq_ignore_case(&b[i..i + 2], b"yg")
            && b[i + 2..i + 14].iter().all(|c| c.is_ascii_hexdigit()) {
            return Some((line[i..i + 14].to_string(), ADD_FRIEND));
        }
        // teg + 8+ 数字
        if i + 11 <= b.len() && eq_ignore_case(&b[i..i + 3], b"teg") {
            let mut j = i + 3;
            while j < b.len() && b[j].is_ascii_digit() { j += 1; }
            if j - (i + 3) >= 8 { return Some((line[i..j].to_string(), ADD_FRIEND)); }
        }
        // G + 6..12 数字
        if b[i] == b'g' || b[i] == b'G' {
            let mut j = i + 1;
            while j < b.len() && b[j].is_ascii_digit() && j - (i + 1) <= 12 { j += 1; }
            if (6..=12).contains(&(j - (i + 1))) {
                return Some((line[i..j].to_string(), JOIN_GROUP));
            }
        }
    }
    None
}

fn tail_after_colon(s: &str) -> String {
    let i = s.rfind(|c| c == ':' || c == '：').unwrap_or(0);
    s[i + 1..].trim().to_string()
}

pub fn parse(raw: &str) -> Parsed {
    let text = raw.trim();
    for raw_line in text.lines() {
        let s = raw_line.trim();
        if s.is_empty() { continue; }
        let low = s.to_ascii_lowercase();
        // 1.0.46：协议码必须先于 token_at 的「内嵌账号」扫描。
        // 付款码 YEC1PAY:ygXXXXXXXXXXXX:... 里的账号会被逐字节扫描成 ADD_FRIEND，
        // 真机表现为「扫码结果显示 xxx 已是好友，可直接进入聊天」（图三）。
        if s.starts_with("YEC1PAY:") || s.starts_with("YUEGPAY2:") {
            let mut p = Parsed::new(PAYMENT); p.payload = s.to_string(); return p;
        }
        if s.starts_with("YECT1:") || s.starts_with("YECV1:") || s.starts_with("YECF1:")
            || s.starts_with("YUEGVOIP1:") {
            let mut p = Parsed::new(CONTROL); p.payload = s.to_string(); return p;
        }
        if let Some(v) = s.strip_prefix("YUEGCHAT_ADD:") {
            let mut p = Parsed::new(ADD_FRIEND); p.account = v.trim().to_string(); return p;
        }
        if low.starts_with("yuegchat://add") {
            if let Some(i) = low.find("account=") {
                let mut p = Parsed::new(ADD_FRIEND);
                p.account = s[i + 8..].split('&').next().unwrap_or("").trim().to_string();
                return p;
            }
        }
        if low.starts_with("yuegchat://group") {
            if let Some(i) = low.find("gid=") {
                let mut p = Parsed::new(JOIN_GROUP);
                p.gid = s[i + 4..].split('&').next().unwrap_or("").trim().to_string();
                return p;
            }
        }
        if s.starts_with("YGE1:") {
            let mut p = Parsed::new(HANDSHAKE); p.payload = s.to_string(); return p;
        }
        if s.starts_with("YUEGSEC:") {
            let mut p = Parsed::new(KEY); p.payload = s.to_string(); return p;
        }
        if s.starts_with("YUEGCHAT:") {
            let mut p = Parsed::new(LOGIN);
            p.account = s.split(':').nth(1).unwrap_or("").to_string();
            return p;
        }
        if s.starts_with("YUEGPAY:") {
            let mut p = Parsed::new(PAY); p.payload = s.to_string(); return p;
        }
        if s.contains("账号") && (s.contains('：') || s.contains(':')) {
            let t = tail_after_colon(s);
            if is_account(&t) {
                let mut p = Parsed::new(ADD_FRIEND); p.account = t; return p;
            }
        }
        if let Some((v, kind)) = token_at(s, 0) {
            let mut p = Parsed::new(kind);
            if kind == ADD_FRIEND { p.account = v; } else { p.gid = v; }
            return p;
        }
    }
    let mut p = Parsed::new(TEXT);
    p.payload = text.to_string();
    p
}

/// 40 字节内的短中文可读码：微信/浏览器扫出显示文本，本 App 扫一扫提取账号执行
pub fn readable_add(account: &str, name: &str) -> String {
    let mut n = name.chars().take(8).collect::<String>();
    if n.is_empty() { n = "好友".to_string(); }
    format!("YUegChat 好友码\n{}\n{}", n, account)
}

pub fn readable_group(gid: &str) -> String {
    format!("YUegChat 群邀请\n{}", gid)
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn payment_code_is_not_add_friend() {
        let code = "YEC1PAY:yg11F8A0F91945:0.0:付款码:1797756672136:1797757272136:ef8d23a8:9ac92ceaa20616b3";
        let p = parse(code);
        assert_eq!(p.kind, PAYMENT);
        assert!(p.account.is_empty());
        assert_eq!(p.payload, code);
        let p2 = parse("YUEGPAY2:ygFA10ECCF241A:123.0::179775832991:1797754432991:f4779f4d:9c6d2556cab5862");
        assert_eq!(p2.kind, PAYMENT);
    }
    #[test]
    fn control_bodies_are_not_add_friend() {
        for s in &["YECT1:eyJ2IjoxfQ", "YECV1:eyJuIjoieCJ9", "YECF1:eyJrIjoxfQ"] {
            assert_eq!(parse(s).kind, CONTROL);
        }
    }
    #[test]
    fn readable_add_still_works() {
        let s = readable_add("yg11F8A0F91945", "林囚宇");
        let p = parse(&s);
        assert_eq!(p.kind, ADD_FRIEND);
        assert_eq!(p.account, "yg11F8A0F91945");
    }
}
