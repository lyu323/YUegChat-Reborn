//! 语义路由表：精确 label → route id（编译期字符串匹配，O(1) 无分配）
//! 修掉旧版 `label.contains(...)` 模糊匹配把「钱包」跳到「会员中心」这类错跳。

pub const UNKNOWN: i32 = 0;
pub const HUB: i32 = 1;
pub const NETWORK: i32 = 2;
pub const QR: i32 = 3;
pub const NEARBY: i32 = 4;
pub const COLLECTION: i32 = 5;
pub const FILE: i32 = 6;
pub const PAY: i32 = 7;
pub const MEMBER: i32 = 8;
pub const SETTINGS: i32 = 9;
pub const ACCOUNT_SETTINGS: i32 = 10;
pub const SECURE: i32 = 11;
pub const GROUP: i32 = 12;
pub const SCAN: i32 = 13;
pub const ADD_FRIEND: i32 = 14;
pub const INVITE: i32 = 15;
pub const BACKUP: i32 = 16;
pub const EDIT_PROFILE: i32 = 17;
pub const PROFILE: i32 = 18;
pub const SELFCHECK: i32 = 19;
pub const QR_LOGIN: i32 = 20;
pub const POST_MOMENT: i32 = 21;
pub const TOPIC: i32 = 22;
pub const GROUP_CHAT: i32 = 23;
pub const LOGOUT: i32 = 24;
pub const CLOUD: i32 = 25;
pub const SECURITY: i32 = 26;
pub const KEY_EXCHANGE: i32 = 27;
pub const YU_SHIELD: i32 = 28;

pub fn route_of(label: &str) -> i32 {
    let s = label.trim();
    match s {
        "通信中心" | "通信" => HUB,
        "联网服务" | "联网" => NETWORK,
        "二维码中心" | "我的二维码" | "二维码" => QR,
        "近场通信" | "近场" => NEARBY,
        "相册" | "收藏" | "相册与收藏" | "我的相册" | "我的收藏" => COLLECTION,
        "文件" | "传文件" | "文件中心" => FILE,
        "钱包" | "收付款" | "付款码" | "钱包中心" | "账户余额" | "账单明细" => PAY,
        "会员中心" | "VIP会员" | "个性装扮" | "专属装扮" | "装扮" | "会员"
            | "云端装扮" | "开通会员" => MEMBER,
        "云端数据" | "云同步" | "云端备份" => CLOUD,
        "安全与诊断" | "安全中心" | "安全诊断" | "加密状态" => SECURITY,
        "密钥协商" | "X25519" | "公钥交换" => KEY_EXCHANGE,
        "YU盾" | "YU盾防护" | "设备防护" | "环境检测" => YU_SHIELD,
        "设置中心" | "设置" | "系统设置" => SETTINGS,
        "账号安全" | "安全设置" => ACCOUNT_SETTINGS,
        "加密通话" | "加密会话密钥" => SECURE,
        "本地群聊" | "群聊中心" | "创建群聊" => GROUP,
        "扫一扫" => SCAN,
        "加好友" | "加好友 / 群" => ADD_FRIEND,
        "分享邀请链接" | "邀请码" => INVITE,
        "备份恢复" | "备份与还原" => BACKUP,
        "编辑资料" => EDIT_PROFILE,
        "我的资料" => PROFILE,
        "架构自检" => SELFCHECK,
        "扫码登录页" | "扫码登录" => QR_LOGIN,
        "发布个人动态" | "发布动态" => POST_MOMENT,
        "社区话题" | "创建社区话题" => TOPIC,
        "群会话" => GROUP_CHAT,
        "退出登录" => LOGOUT,
        _ => UNKNOWN,
    }
}

pub fn count() -> i32 { 25 }

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn profile_labels_all_mapped() {
        let labels = ["我的相册","个性装扮","我的收藏","云端装扮","文件中心","我的二维码",
                      "会员中心","系统设置","钱包","装扮","二维码","会员","开通会员","云端数据"];
        for l in labels { assert_ne!(route_of(l), UNKNOWN, "{}", l); }
        assert_eq!(route_of("我的相册"), COLLECTION);
        assert_eq!(route_of("系统设置"), SETTINGS);
        assert_eq!(route_of("钱包"), PAY);
        assert_eq!(route_of("云端数据"), CLOUD);
        assert_eq!(route_of("账单明细"), PAY);
        assert_eq!(route_of("安全与诊断"), SECURITY);
        assert_eq!(route_of("密钥协商"), KEY_EXCHANGE);
        assert_eq!(route_of("YU盾"), YU_SHIELD);
    }

    #[test]
    fn no_false_positive() {
        assert_eq!(route_of("钱包"), PAY);
        assert_eq!(route_of("云端数据"), CLOUD);
        assert_eq!(route_of("账单明细"), PAY);
        assert_eq!(route_of("安全与诊断"), SECURITY);
        assert_eq!(route_of("会员中心"), MEMBER);
        assert_eq!(route_of("个性装扮"), MEMBER);
        assert_eq!(route_of("相册"), COLLECTION);
        assert_ne!(route_of("钱包"), MEMBER);
        assert_eq!(route_of("随便一个入口"), UNKNOWN);
    }
    #[test]
    fn aliases_consistent() {
        assert_eq!(route_of("联网"), route_of("联网服务"));
        assert_eq!(route_of("收付款"), route_of("付款码"));
        assert_eq!(route_of("设置"), route_of("设置中心"));
    }
}
