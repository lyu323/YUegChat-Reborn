package com.yuegchat.app.utils;

import android.content.Context;

public class AccountGenerator {
    /**
     * 旧版按本机 users 表 MAX(account_id)+1 生成 teg00000001，每台设备都一样。
     * 现在统一返回「安装级唯一账号」：注册与本地会话共用同一个身份，不再造第二个账号。
     */
    public static String generateNextAccountId(Context context) {
        return SessionManager.ensureUniqueAccount(context);
    }
}
