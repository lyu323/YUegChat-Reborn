package com.yuegchat.app.activities;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.SessionManager;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.core.BaseActivity;

public class UserProfileActivity extends BaseActivity {
    private static final String CYAN = "#00E5FF";
    private String currentAccount;
    private TextView tvAccount;
    private TextView tvBigName;
    private TextView tvSig;
    private android.widget.ImageView avatarView;
    /** 1.0.35：资料指纹 + 头像缓存，避免每次 onResume 重新解码 512px 位图导致闪一下 */
    private String lastProfileSig = "";
    private android.graphics.Bitmap lastAvatar;

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        this.currentAccount = SessionManager.getInstance(this).getAccountId();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setBackgroundColor(UiKit.BG);
        // 1.0.35：底部安全内边距，避免「开通会员 / 专属装扮 / 云端数据」被系统导航条裁掉
        linearLayout.setPadding(0, 0, 0, dp(UiKit.Tokens.SPACE_XL + 8));
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(UiKit.BG);
        scrollView.addView(linearLayout);
        setContentView(scrollView);
        linearLayout.addView(buildTopBar());
        linearLayout.addView(buildProfileHeader());
        linearLayout.addView(buildInfoCard());
        linearLayout.addView(buildButtonGrid());
        linearLayout.addView(buildBottomBar());
        // 1.0.35：资料变更才刷，版本号驱动替代 onResume 全量重绘
        yecAuto(com.yuegchat.app.yec.YecStore.PROFILE,
                new Runnable() { @Override public void run() { loadUserInfo(); } });
    }

    private LinearLayout buildTopBar() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setPadding(dp(UiKit.Tokens.SPACE_L), dp(UiKit.Tokens.SPACE_XL),
                dp(UiKit.Tokens.SPACE_L), dp(UiKit.Tokens.SPACE_S));
        linearLayout.setGravity(16);
        linearLayout.setBackgroundColor(UiKit.C_0A0A12);
        linearLayout.addView(com.yuegchat.app.core.Icons.view(this,
                com.yuegchat.app.core.Icons.BACK, 20, UiKit.accent(this)));
        TextView textView = new TextView(this);
        textView.setText("返回");
        textView.setTextColor(UiKit.accent(this));
        textView.setTextSize(16.0f);
        textView.setPadding(dp(6), 0, 0, 0);
        textView.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.UserProfileActivity$$ExternalSyntheticLambda0
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                UserProfileActivity.this.m143xe69ba8db(view);
            }
        });
        linearLayout.addView(textView);
        UiKit.press(linearLayout);
        linearLayout.addView(new View(this), new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText("编辑资料");
        textView2.setTextColor(UiKit.accent(this));
        textView2.setTextSize(14.0f);
        textView2.setPadding(dp(16), dp(8), dp(16), dp(8));
        textView2.setBackground(makeStroke(UiKit.accent(this)));
        UiKit.press(textView2);
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.UserProfileActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                UserProfileActivity.this.m144xe62542dc(view);
            }
        });
        linearLayout.addView(textView2);
        return linearLayout;
    }

    /* renamed from: lambda$buildTopBar$0$com-yuegchat-app-activities-UserProfileActivity, reason: not valid java name */
    public /* synthetic */ void m143xe69ba8db(View view) {
        com.yuegchat.app.ui.UiKit.back(UserProfileActivity.this);
    }

    /* renamed from: lambda$buildTopBar$1$com-yuegchat-app-activities-UserProfileActivity, reason: not valid java name */
    public /* synthetic */ void m144xe62542dc(View view) {
        com.yuegchat.app.core.Router.start(UserProfileActivity.this, new Intent(this, (Class<?>) EditProfileActivity.class));
    }

    private LinearLayout buildProfileHeader() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setPadding(dp(20), dp(20), dp(20), dp(20));
        linearLayout.setGravity(16);
        android.widget.FrameLayout halo = new android.widget.FrameLayout(this);
        GradientDrawable glow = new GradientDrawable();
        glow.setShape(GradientDrawable.OVAL);
        // 1.0.29：跟随主题色，不再写死青色（换配色后头像环与页面图标不一致）
        int accent = com.yuegchat.app.ui.UiKit.accent(this);
        glow.setColor(accent & 0x00FFFFFF | 0x22000000);
        glow.setStroke(dp(2), accent);
        halo.setBackground(glow);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setLayoutParams(new android.widget.FrameLayout.LayoutParams(dp(100), dp(100)));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{accent, com.yuegchat.app.ui.UiKit.PURPLE});
        gradientDrawable.setShape(1);
        linearLayout2.setBackground(gradientDrawable);
        linearLayout2.setGravity(17);
        android.widget.ImageView iv = new android.widget.ImageView(this);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        iv.setLayoutParams(new LinearLayout.LayoutParams(dp(100), dp(100)));
        if (android.os.Build.VERSION.SDK_INT >= 21) {
            iv.setClipToOutline(true);
            iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                @Override public void getOutline(View v, android.graphics.Outline o) {
                    o.setOval(0, 0, v.getWidth(), v.getHeight());
                }
            });
        }
        this.avatarView = iv;
        linearLayout2.addView(iv);
        halo.addView(linearLayout2);
        linearLayout.addView(halo, new LinearLayout.LayoutParams(dp(112), dp(112)));
        LinearLayout linearLayout3 = new LinearLayout(this);
        linearLayout3.setOrientation(1);
        linearLayout3.setPadding(dp(16), 0, 0, 0);
        TextView textView2 = new TextView(this);
        this.tvBigName = textView2;
        textView2.setText("加载中...");
        this.tvBigName.setTextColor(-1);
        this.tvBigName.setTextSize(22.0f);
        this.tvBigName.setTypeface(null, 1);
        // 1.0.29：单行省略号，避免大字号档下把整行撑开/换行错位
        this.tvBigName.setSingleLine(true);
        this.tvBigName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        linearLayout3.addView(this.tvBigName);
        TextView textView3 = new TextView(this);
        this.tvAccount = textView3;
        textView3.setText("");
        this.tvAccount.setTextColor(UiKit.C_7788AA);
        this.tvAccount.setTextSize(12.0f);
        this.tvAccount.setSingleLine(true);
        this.tvAccount.setEllipsize(android.text.TextUtils.TruncateAt.END);
        linearLayout3.addView(this.tvAccount);
        TextView textView4 = new TextView(this);
        this.tvSig = textView4;
        textView4.setText("");
        this.tvSig.setTextColor(UiKit.C_A1B4D8);
        this.tvSig.setTextSize(14.0f);
        this.tvSig.setMaxLines(2);
        this.tvSig.setEllipsize(android.text.TextUtils.TruncateAt.END);
        this.tvSig.setPadding(0, dp(6), 0, 0);
        linearLayout3.addView(this.tvSig);
        // 1.0.29：玻璃透明后下层文字会透上来，给文字区加一个局部柔和底衬保证可读，
        // 不盖整页（否则又回到「不透明板」）
        GradientDrawable textShade = new GradientDrawable();
        textShade.setColor(0x660A0E17);
        textShade.setCornerRadius(dp(14));
        linearLayout3.setBackground(textShade);
        linearLayout3.setPadding(dp(12), dp(10), dp(10), dp(10));
        linearLayout.addView(linearLayout3, new LinearLayout.LayoutParams(0, -2, 1.0f));
        loadUserInfo();
        return linearLayout;
    }

    private LinearLayout buildInfoCard() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_152238);
        gradientDrawable.setCornerRadius(dp(16));
        gradientDrawable.setStroke(1, UiKit.C_1A00E5FF);
        linearLayout.setBackground(gradientDrawable);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(dp(16), dp(8), dp(16), dp(8));
        linearLayout.setLayoutParams(layoutParams);
        TextView textView = new TextView(this);
        textView.setText("账号信息");
        textView.setTextColor(UiKit.accent(this));
        textView.setTextSize(16.0f);
        textView.setTypeface(null, 1);
        linearLayout.addView(textView);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(0);
        linearLayout2.setPadding(0, dp(12), 0, 0);
        linearLayout2.setGravity(17);
        addMiniIcon(linearLayout2, com.yuegchat.app.core.Icons.VIP, "钱包");
        addMiniIcon(linearLayout2, com.yuegchat.app.core.Icons.DRESS, "装扮");
        addMiniIcon(linearLayout2, com.yuegchat.app.core.Icons.QR, "二维码");
        addMiniIcon(linearLayout2, com.yuegchat.app.core.Icons.CROWN, "会员");
        linearLayout.addView(linearLayout2);
        return linearLayout;
    }

    private void addMiniIcon(LinearLayout linearLayout, String str, final String str2) {
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        linearLayout2.setGravity(17);
        linearLayout2.setPadding(dp(12), 0, dp(12), 0);
        linearLayout2.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Nav.go(UserProfileActivity.this, str2);
            }
        });
        UiKit.press(linearLayout2);
        // QQ 资料卡式：矢量图标在上、文字在下，单色随主题
        ImageView iv = com.yuegchat.app.core.Icons.view(this, str, 24, UiKit.accentBright(this));
        linearLayout2.addView(iv);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(UiKit.C_A1B4D8);
        textView2.setTextSize(11.0f);
        textView2.setGravity(17);
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
    }

    private LinearLayout buildButtonGrid() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(dp(16), dp(16), dp(16), 0);
        linearLayout.setLayoutParams(layoutParams);
        String[][] strArr = {new String[]{"我的相册", "个性装扮"}, new String[]{"我的收藏", "云端装扮"}, new String[]{"文件中心", "我的二维码"}, new String[]{"会员中心", "系统设置"}};
        for (int i = 0; i < 4; i++) {
            String[] strArr2 = strArr[i];
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(0);
            linearLayout2.setPadding(0, 0, 0, dp(UiKit.Tokens.SPACE_S));
            for (final String str : strArr2) {
                LinearLayout cell = new LinearLayout(this);
                cell.setOrientation(1);
                cell.setGravity(17);
                cell.setPadding(0, dp(UiKit.Tokens.SPACE_M), 0, dp(UiKit.Tokens.SPACE_M));
                cell.setBackground(makeGlassBg());
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View view) {
                        UserProfileActivity.this.m142xdd8578f7(str, view);
                    }
                });
                UiKit.press(cell);
                cell.addView(com.yuegchat.app.core.Icons.view(this,
                        com.yuegchat.app.core.Icons.match(str), 22, UiKit.accentBright(this)));
                TextView cap = new TextView(this);
                cap.setText(str);
                cap.setTextColor(UiKit.accent(this));
                cap.setTextSize(UiKit.Tokens.TEXT_BODY - 1);
                cap.setGravity(17);
                cap.setPadding(0, dp(6), 0, 0);
                cell.addView(cap);
                // 1.0.35：左右间距对称，边缘与卡片对齐，不再一侧贴边
                LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(0, -2, 1.0f);
                layoutParams2.setMargins(0, 0, dp(UiKit.Tokens.SPACE_S), 0);
                cell.setLayoutParams(layoutParams2);
                linearLayout2.addView(cell);
            }
            linearLayout.addView(linearLayout2);
        }
        return linearLayout;
    }

    /* renamed from: lambda$buildButtonGrid$2$com-yuegchat-app-activities-UserProfileActivity, reason: not valid java name */
    public /* synthetic */ void m142xdd8578f7(String str, View view) {
        com.yuegchat.app.core.Nav.go(UserProfileActivity.this, str);
    }

    private LinearLayout buildBottomBar() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setGravity(17);
        linearLayout.setPadding(0, dp(14), 0, dp(14));
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_1A00E5FF, UiKit.C_1A7C4DFF});
        gradientDrawable.setCornerRadius(dp(UiKit.Tokens.RADIUS_BTN));
        linearLayout.setBackground(gradientDrawable);
        LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
        layoutParams.setMargins(dp(UiKit.Tokens.SPACE_L), dp(UiKit.Tokens.SPACE_XL),
                dp(UiKit.Tokens.SPACE_L), dp(UiKit.Tokens.SPACE_L));
        linearLayout.setLayoutParams(layoutParams);
        addBarBtn(linearLayout, "开通会员");
        addBarDiv(linearLayout);
        addBarBtn(linearLayout, "专属装扮");
        addBarDiv(linearLayout);
        addBarBtn(linearLayout, "云端数据");
        return linearLayout;
    }

    private void addBarBtn(LinearLayout linearLayout, final String str) {
        TextView textView = new TextView(this);
        textView.setText(str);
        com.yuegchat.app.ui.UiKit.press(textView);
        textView.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Nav.go(UserProfileActivity.this, str);
            }
        });
        textView.setTextColor(-1);
        textView.setTextSize(13.0f);
        textView.setGravity(17);
        textView.setPadding(dp(8), 0, dp(8), 0);
        linearLayout.addView(textView, new LinearLayout.LayoutParams(0, -2, 1.0f));
    }

    private void addBarDiv(LinearLayout linearLayout) {
        View view = new View(this);
        view.setLayoutParams(new LinearLayout.LayoutParams(dp(1), dp(24)));
        view.setBackgroundColor(UiKit.C_33FFFFFF);
        linearLayout.addView(view);
    }

    private void loadUserInfo() {
        if (this.currentAccount == null) return;
        com.yuegchat.app.utils.ProfileStore.Profile p =
                com.yuegchat.app.utils.ProfileStore.get(this, this.currentAccount);
        String name = p.name.isEmpty()
                ? com.yuegchat.app.utils.ProfileStore.displayName(this, this.currentAccount) : p.name;
        String sig = name + "|" + currentAccount + "|" + p.signature + "|" + p.avatar;
        // 1.0.35：资料没变就零 UI 操作，尤其不重新解码头像位图（旧版每次返回都闪一下）
        if (sig.equals(lastProfileSig)) return;
        lastProfileSig = sig;
        if (this.tvBigName != null) this.tvBigName.setText(name);
        if (this.tvAccount != null) this.tvAccount.setText("账号: " + this.currentAccount);
        if (this.tvSig != null) this.tvSig.setText(p.signature.isEmpty() ? "未设置个性签名" : p.signature);
        if (this.avatarView != null) {
            // 显示尺寸只有 100dp，256px 足够且在低端机上解码快得多
            android.graphics.Bitmap bmp = com.yuegchat.app.utils.ProfileStore.avatarBitmap(p.avatar, 256);
            com.yuegchat.app.core.BitmapGuard.set(this.avatarView, bmp);
            // avatarBitmap 走 LruCache，这里绝不 recycle（否则会污染全局缓存）
            lastAvatar = bmp;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        // 由 yecAuto 的版本号判定决定是否刷新，不再无条件 loadUserInfo()
    }

    private GradientDrawable makeStroke(int color) {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(0);
        gradientDrawable.setCornerRadius(dp(UiKit.Tokens.RADIUS_ROW));
        gradientDrawable.setStroke(1, color);
        return gradientDrawable;
    }

    private GradientDrawable makeGlassBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_152238);
        gradientDrawable.setCornerRadius(dp(UiKit.Tokens.RADIUS_CARD));
        gradientDrawable.setStroke(1, UiKit.C_1A00E5FF);
        return gradientDrawable;
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
