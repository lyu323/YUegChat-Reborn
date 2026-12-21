package com.yuegchat.app.utils;

import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.core.app.NotificationCompat;

import com.yuegchat.app.App;
import com.yuegchat.app.R;
import com.yuegchat.app.activities.HomeActivity;
import com.yuegchat.app.ui.UiKit;

/** 联网 / 近场消息到达时的本地通知，点击回到消息页。无网络推送、无外部服务。 */
public final class NotifyHelper {

    private static final String PREF = "yuegchat_notify";

    private NotifyHelper() {}

    public static boolean enabled(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getBoolean("enabled", true);
    }

    public static void setEnabled(Context c, boolean on) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean("enabled", on).apply();
    }

    public static void message(Context c, String from, String name, String text) {
        try {
            if (!enabled(c) || !UiKit.notificationGranted(c)) return;
            // 会话免打扰：仍落库、仍计入未读，但不弹通知
            if (from != null && com.yuegchat.app.utils.ChatStore.get(c).muted(from)) return;
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            int id = (from == null ? "lan" : from).hashCode() & 0x7fffffff;
            Intent i = new Intent(c, HomeActivity.class);
            i.putExtra("tab", 0);
            i.putExtra("open_peer", from == null ? "" : from);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            com.yuegchat.app.yec.YecGuard.get().guardIntent(i, "notify.click");
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(c, id, i, flags);
            NotificationCompat.Builder b = new NotificationCompat.Builder(c, App.CHANNEL_ID)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    // 1.0.53：通知标题也用备注名（会话列表/聊天页/资料/通话同源）
                    .setContentTitle(name == null || name.isEmpty() ? "新消息"
                            : com.yuegchat.app.yec.YecDisplayName.of(c, from, name))
                    .setContentText(text == null ? "" : text)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(text == null ? "" : text))
                    .setAutoCancel(true)
                    .setContentIntent(pi)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setCategory(NotificationCompat.CATEGORY_MESSAGE);
            nm.notify(id, b.build());
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("NotifyHelper.message", t);
        }
    }
}
