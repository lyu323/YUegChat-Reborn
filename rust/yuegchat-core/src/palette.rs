//! 霓虹 UI 色板：弹窗 / 抽屉 / 按钮 / 徽章统一从 Rust 核心取值

pub const ACCENT: i32 = 0xFF00E5FFu32 as i32;
pub const ACCENT_PURPLE: i32 = 0xFF7C4DFFu32 as i32;
pub const ACCENT_BLUE: i32 = 0xFF297BFFu32 as i32;
pub const BG_DEEP: i32 = 0xFF080A14u32 as i32;
pub const BG_CARD: i32 = 0xFF141A26u32 as i32;
pub const BG_CARD_2: i32 = 0xFF1C2333u32 as i32;
pub const TEXT_WHITE: i32 = 0xFFFFFFFFu32 as i32;
pub const TEXT_SUB: i32 = 0xFFB3C0D8u32 as i32;
pub const DANGER: i32 = 0xFFFF2A48u32 as i32;
pub const GOLD: i32 = 0xFFFFD700u32 as i32;
pub const SUCCESS: i32 = 0xFF00E676u32 as i32;

pub fn neon_pair() -> (i32, i32) { (ACCENT, ACCENT_PURPLE) }

/// 亮化描边：保留 RGB，把 alpha 压到 0x33，用于卡片外发光
pub fn glow(color: i32) -> i32 { (color & 0x00FFFFFF) | 0x33000000u32 as i32 }
