package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Environment;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.activities.BackupRestoreActivity;
import com.yuegchat.app.utils.ApiClient;
import com.yuegchat.app.utils.BackupManager;
import com.yuegchat.app.utils.SessionManager;
import java.io.File;
import java.io.FilenameFilter;
import java.util.ArrayList;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class BackupRestoreActivity extends BaseActivity {
    private LinearLayout contentLayout;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.C_0A0E17);
        setContentView(linearLayout);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setPadding(20, 40, 20, 12);
        linearLayout2.setBackgroundColor(UiKit.C_141A26);
        linearLayout2.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("← 返回");
        textView.setTextColor(UiKit.C_00E5FF);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                BackupRestoreActivity.this.m33xcc3126b2(view);
            }
        });
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText("数据备份与恢复");
        textView2.setTextColor(-1);
        textView2.setTextSize(18.0f);
        textView2.setTypeface(null, 1);
        linearLayout2.addView(textView2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        linearLayout.addView(linearLayout2);
        ScrollView scrollView = new ScrollView(this);
        LinearLayout linearLayout3 = new LinearLayout(this);
        this.contentLayout = linearLayout3;
        linearLayout3.setOrientation(1);
        this.contentLayout.setPadding(20, 24, 20, 24);
        scrollView.addView(this.contentLayout);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        addButton("📤 导出数据备份", new View.OnClickListener() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda2
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                BackupRestoreActivity.this.m34xfbc4473(view);
            }
        });
        addButton("📥 导入数据备份", new View.OnClickListener() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                BackupRestoreActivity.this.m36x6173d938(view);
            }
        });
    }

    /* renamed from: lambda$onCreate$0$com-yuegchat-app-activities-BackupRestoreActivity, reason: not valid java name */
    public /* synthetic */ void m33xcc3126b2(View view) {
        com.yuegchat.app.ui.UiKit.back(BackupRestoreActivity.this);
    }

    /* renamed from: com.yuegchat.app.activities.BackupRestoreActivity$1, reason: invalid class name */
    class AnonymousClass1 implements BackupManager.BackupCallback {
        AnonymousClass1() {
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-BackupRestoreActivity$1, reason: not valid java name */
        public /* synthetic */ void m38xe2dc860e(String str) {
            new com.yuegchat.app.ui.CyberBuilder(BackupRestoreActivity.this).setTitle("导出成功").setMessage("文件已保存到:\n" + str).setPositiveButton("确定", (DialogInterface.OnClickListener) null).show();
        }

        @Override // com.yuegchat.app.utils.BackupManager.BackupCallback
        public void onSuccess(final String str) {
            BackupRestoreActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$1$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    BackupRestoreActivity.AnonymousClass1.this.m38xe2dc860e(str);
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-BackupRestoreActivity$1, reason: not valid java name */
        public /* synthetic */ void m37x40ce84d4() {
            Toast.makeText(BackupRestoreActivity.this, ApiClient.ERR_CONNECT, 1).show();
        }

        @Override // com.yuegchat.app.utils.BackupManager.BackupCallback
        public void onError(String str) {
            BackupRestoreActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$1$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    BackupRestoreActivity.AnonymousClass1.this.m37x40ce84d4();
                }
            });
        }
    }

    /* renamed from: lambda$onCreate$1$com-yuegchat-app-activities-BackupRestoreActivity, reason: not valid java name */
    public /* synthetic */ void m34xfbc4473(View view) {
        BackupManager.exportData(this, new AnonymousClass1());
    }

    /* renamed from: lambda$onCreate$6$com-yuegchat-app-activities-BackupRestoreActivity, reason: not valid java name */
    public /* synthetic */ void m36x6173d938(View view) {
        File[] listFiles;
        File[] listFiles2;
        File[] listFiles3;
        ArrayList arrayList = new ArrayList();
        File file = new File(getExternalFilesDir(null), "backups");
        if (file.exists() && (listFiles3 = file.listFiles(new FilenameFilter() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda4
            @Override // java.io.FilenameFilter
            public final boolean accept(File file2, String str) {
                boolean endsWith;
                endsWith = str.endsWith(".yueg");
                return endsWith;
            }
        })) != null) {
            for (File file2 : listFiles3) {
                arrayList.add(file2);
            }
        }
        File file3 = new File(Environment.getExternalStorageDirectory(), "YUegChat/backups");
        if (file3.exists() && (listFiles2 = file3.listFiles(new FilenameFilter() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda4
            @Override // java.io.FilenameFilter
            public final boolean accept(File file22, String str) {
                boolean endsWith;
                endsWith = str.endsWith(".yueg");
                return endsWith;
            }
        })) != null) {
            for (File file4 : listFiles2) {
                arrayList.add(file4);
            }
        }
        File file5 = new File(Environment.getExternalStorageDirectory(), "Download");
        if (file5.exists() && (listFiles = file5.listFiles(new FilenameFilter() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda4
            @Override // java.io.FilenameFilter
            public final boolean accept(File file22, String str) {
                boolean endsWith;
                endsWith = str.endsWith(".yueg");
                return endsWith;
            }
        })) != null) {
            for (File file6 : listFiles) {
                arrayList.add(file6);
            }
        }
        if (arrayList.isEmpty()) {
            Toast.makeText(this, "未找到备份文件(.yueg)\n请确保文件在以下目录:\n• 应用备份目录\n• YUegChat/backups/\n• Download/", 1).show();
            return;
        }
        final File[] fileArr = (File[]) arrayList.toArray(new File[0]);
        String[] strArr = new String[fileArr.length];
        for (int i = 0; i < fileArr.length; i++) {
            strArr[i] = fileArr[i].getName() + " (" + formatFileSize(fileArr[i].length()) + ")";
        }
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("选择备份文件 (" + fileArr.length + "个)").setItems(strArr, new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i2) {
                BackupRestoreActivity.this.m35x1de8bb77(fileArr, dialogInterface, i2);
            }
        }).show();
    }

    /* renamed from: com.yuegchat.app.activities.BackupRestoreActivity$2, reason: invalid class name */
    class AnonymousClass2 implements BackupManager.BackupCallback {
        AnonymousClass2() {
        }

        /* renamed from: lambda$onSuccess$0$com-yuegchat-app-activities-BackupRestoreActivity$2, reason: not valid java name */
        public /* synthetic */ void m40xe2dc860f() {
            Toast.makeText(BackupRestoreActivity.this, "导入成功！", 0).show();
        }

        @Override // com.yuegchat.app.utils.BackupManager.BackupCallback
        public void onSuccess(String str) {
            BackupRestoreActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$2$$ExternalSyntheticLambda1
                @Override // java.lang.Runnable
                public final void run() {
                    BackupRestoreActivity.AnonymousClass2.this.m40xe2dc860f();
                }
            });
        }

        /* renamed from: lambda$onError$1$com-yuegchat-app-activities-BackupRestoreActivity$2, reason: not valid java name */
        public /* synthetic */ void m39x40ce84d5() {
            Toast.makeText(BackupRestoreActivity.this, ApiClient.ERR_CONNECT, 1).show();
        }

        @Override // com.yuegchat.app.utils.BackupManager.BackupCallback
        public void onError(String str) {
            BackupRestoreActivity.this.runOnUiThread(new Runnable() { // from class: com.yuegchat.app.activities.BackupRestoreActivity$2$$ExternalSyntheticLambda0
                @Override // java.lang.Runnable
                public final void run() {
                    BackupRestoreActivity.AnonymousClass2.this.m39x40ce84d5();
                }
            });
        }
    }

    /* renamed from: lambda$onCreate$5$com-yuegchat-app-activities-BackupRestoreActivity, reason: not valid java name */
    public /* synthetic */ void m35x1de8bb77(File[] fileArr, DialogInterface dialogInterface, int i) {
        BackupManager.importData(this, fileArr[i].getAbsolutePath(), SessionManager.getInstance(this).getAccountId(), new AnonymousClass2());
    }

    private void addButton(String str, View.OnClickListener onClickListener) {
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(-1);
        textView.setTextSize(15.0f);
        textView.setPadding(24, 22, 24, 22);
        textView.setBackgroundColor(UiKit.C_1C2333);
        textView.setOnClickListener(onClickListener);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(0, 6, 0, 6);
        this.contentLayout.addView(textView, layoutParams);
    }

    private String formatFileSize(long j) {
        if (j >= 1024) {
            return j < 1048576 ? String.format("%.1fKB", Double.valueOf(j / 1024.0d)) : String.format("%.1fMB", Double.valueOf(j / 1048576.0d));
        }
        return j + "B";
    }
}
