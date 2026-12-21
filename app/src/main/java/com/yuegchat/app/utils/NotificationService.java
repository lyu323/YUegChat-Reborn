package com.yuegchat.app.utils;

import android.R;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import com.yuegchat.app.App;
import com.yuegchat.app.activities.ChatActivity;
import com.yuegchat.app.database.DatabaseHelper;

public class NotificationService extends Service {
    @Override // android.app.Service
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override // android.app.Service
    public int onStartCommand(Intent intent, int i, int i2) {
        return 1;
    }

    public static void showMessageNotification(Context context, String str, String str2, String str3) {
        Intent intent = new Intent(context, (Class<?>) ChatActivity.class);
        intent.putExtra(DatabaseHelper.COL_FRIEND_ID, str3);
        intent.setFlags(335544320);
        Notification build = new NotificationCompat.Builder(context, App.CHANNEL_ID).setSmallIcon(R.drawable.ic_dialog_info).setContentTitle(str).setContentText(str2).setAutoCancel(true).setPriority(1).setContentIntent(PendingIntent.getActivity(context, str3.hashCode(), intent, Build.VERSION.SDK_INT >= 31 ? 201326592 : 134217728)).setVibrate(new long[]{0, 300, 200, 300}).setColor(ContextCompat.getColor(context, com.yuegchat.app.R.color.cyan_primary)).build();
        NotificationManager notificationManager = (NotificationManager) context.getSystemService("notification");
        if (notificationManager != null) {
            notificationManager.notify(str3.hashCode(), build);
        }
    }
}
