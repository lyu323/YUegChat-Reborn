package com.yuegchat.app.activities;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;
import com.yuegchat.app.R;
import com.yuegchat.app.ui.UiKit;
import com.yuegchat.app.ui.SettingsActivity;
import com.yuegchat.app.database.DatabaseHelper;
import com.yuegchat.app.utils.CryptoUtils;
import com.yuegchat.app.utils.SessionManager;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.Locale;
import com.yuegchat.app.core.Actions;
import com.yuegchat.app.data.DataHub;
import com.yuegchat.app.core.AppLog;
import com.yuegchat.app.core.BaseActivity;
import com.yuegchat.app.core.Icons;
import com.yuegchat.app.core.RefreshBus;
import com.yuegchat.app.core.XmlUi;

public class HomeActivity extends BaseActivity {
    /** 1.0.33：抽屉资料区走 MVC，由统一架构层托管生命周期 */
    private final com.yuegchat.app.arch.mvc.ProfileController profileController =
            new com.yuegchat.app.arch.mvc.ProfileController();
    private String lastAvatarFingerprint = "";

    private static final String BG_CARD = "#131729";
    private static final String BG_DARK = "#080A14";
    private static final String CYAN = "#00D8C6";
    private static final String CYAN_BLUE = "#297BFF";
    private static final String DANGER = "#FF3C4D";
    private static final String DIVIDER = "#1E243F";
    private static final String GRAY_SUB = "#868FB8";
    private static final String WHITE = "#F8FBFF";
    private LinearLayout chatListLayout;
    private LinearLayout communityLayout;
    private LinearLayout contactLayout;
    private LinearLayout[] contentViews;
    private String currentAccount;
    private TextView drawerAccount;
    private DrawerLayout drawerLayout;
    private TextView drawerName;
    private TextView drawerSig;
    private LinearLayout momentLayout;
    private LinearLayout profileLayout;
    private View[] tabViews;
    private String[] tabIcons;
    private LinearLayout profileInner;
    private FrameLayout drawerAvatarFrame;
    private TextView tvName;
    private TextView tvStatus;
    private long lastBack;
    private DataHub hub;
    private final com.yuegchat.app.core.FrameGuard frameGuard = new com.yuegchat.app.core.FrameGuard();

    @Override // androidx.fragment.app.FragmentActivity, androidx.activity.ComponentActivity, androidx.core.app.ComponentActivity, android.app.Activity
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        UiKit.applyImmersive(this);
        // 2.0.10：全新 UI 架构全局接入（主题/语义色/字号，不改 XML 结构）
        try { com.yuegchat.app.design.UiV2.applyGlobal(this); } catch (Throwable ignored) {}
        // 点击通知直达对应会话（避免只回消息页还要再点一次）
        try {
            String openPeer = getIntent().getStringExtra("open_peer");
            if (openPeer != null && !openPeer.isEmpty()) {
                getIntent().removeExtra("open_peer");
                Intent chat = new Intent(this, ChatActivity.class);
                chat.putExtra(DatabaseHelper.COL_FRIEND_ID, openPeer);
                com.yuegchat.app.core.Router.start(this, chat);
            }
        } catch (Throwable ignored) {}
        try {
            String accountId = SessionManager.getInstance(this).getAccountId();
            this.currentAccount = accountId;
            this.hub = DataHub.get(this);
            // MVC 接入：Controller 从 ArchRepository 取数，抽屉 TextView 作为被动 View
            profileController.attachView(new com.yuegchat.app.arch.mvc.MvcView() {
                @Override public void render(com.yuegchat.app.arch.mvc.MvcModel m) {
                    applyProfileModel(m);
                }
            });
            com.yuegchat.app.arch.ArchRegistry.get().bind(this, profileController);
            if (accountId != null && !accountId.isEmpty()) {
                // 1.0.13：主界面骨架改由 res/layout/activity_home.xml 定义，
                // Java 只注入动态页面、抽屉内容与事件绑定。
                setContentView(R.layout.activity_home);
                this.drawerLayout = (DrawerLayout) findViewById(R.id.drawer_root);
                FrameLayout topBar = (FrameLayout) findViewById(R.id.top_bar);
                FrameLayout contentFrame = (FrameLayout) findViewById(R.id.content_frame);
                FrameLayout bottomBar = (FrameLayout) findViewById(R.id.bottom_bar);
                FrameLayout drawerContainer = (FrameLayout) findViewById(R.id.drawer_container);
                topBar.addView(buildCyberTopBar());
                // 容器根因修复：build*Page() 内部把字段指向 ScrollView 的内容容器，
                // 旧版 onCreate 又用返回值覆盖成外层容器，导致 refresh*() 把内容加在
                // ScrollView 之后（页面不能上下滑动）。这里只用局部数组持有外层页面。
                LinearLayout[] pages = {buildChatsPage(), buildContactsPage(),
                        buildCommunityPage(), buildMomentPage(), buildProfilePage()};
                this.contentViews = pages;
                for (int i = 0; i < pages.length; i++) {
                    pages[i].setVisibility(i == 0 ? 0 : 8);
                    contentFrame.addView(pages[i]);
                }
                bottomBar.addView(buildCyberBottomNav());
                drawerContainer.addView(buildDrawer());
                this.drawerLayout.setDrawerLockMode(0);
                // 架构层 onBind 时抽屉控件尚未建好，这里主动失效指纹做一次首帧渲染
                profileController.invalidate();
                loadUserInfo();
                updateTabSelection(0);
                try { showCrashRecoverNotice(); } catch (Throwable ignored) {}
                try {
                    int tab = getIntent().getIntExtra("tab", 0);
                    if (tab > 0 && tab < 5) switchTab(tab);
                } catch (Throwable ignored) {}
                return;
            }
            com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) LoginActivity.class));
            finish();
        } catch (Throwable t) {
            // 全新工程：异常保留可见界面并打印堆栈，绝不静默退出
            com.yuegchat.app.core.AppLog.e("HomeActivity onCreate", t);
            try {
                android.widget.TextView tv = new android.widget.TextView(this);
                tv.setText("YUegChat 启动异常\n" + android.util.Log.getStackTraceString(t));
                tv.setTextColor(0xFFFF8A80);
                tv.setBackgroundColor(0xFF0A0E17);
                tv.setPadding(28, 90, 28, 28);
                tv.setTextIsSelectable(true);
                setContentView(new android.widget.ScrollView(this) {{ addView(tv); }});
            } catch (Throwable ignored) {}
        }
    }

    @Override // androidx.activity.ComponentActivity, android.app.Activity
    public void onBackPressed() {
        if (this.drawerLayout != null && this.drawerLayout.isDrawerOpen(GravityCompat.START)) {
            this.drawerLayout.closeDrawer(GravityCompat.START);
        } else {
            long now = System.currentTimeMillis();
            if (now - lastBack < 2000L) {
                // 1.0.34：不 finish 主页（会清空任务栈回桌面），只退到后台保留栈
                com.yuegchat.app.yec.YecGuard.get().safeBack(this);
            } else {
                lastBack = now;
                UiKit.toast(this, "再按一次返回键退出");
            }
        }
    }

    /** 上次崩溃自动恢复后给出可见说明，而不是悄悄重开 */
    private void showCrashRecoverNotice() {
        if (!getIntent().getBooleanExtra("crash_recover", false)) return;
        getIntent().removeExtra("crash_recover");
        String why = getIntent().getStringExtra("crash_summary");
        com.yuegchat.app.ui.CyberDialog.show(this,
                com.yuegchat.app.core.Icons.HELP, "已自动恢复",
                "上次运行时出现异常，已自动回到主页，聊天数据未丢失。\n\n"
                        + (why == null ? "" : "原因：" + why + "\n\n")
                        + "可在「设置中心 → 崩溃日志」查看完整堆栈。",
                "知道了", null, "查看日志", new Runnable() {
                    @Override public void run() { showCrashLogInline(); }
                });
    }

    /** 崩溃日志就地查看 */
    private void showCrashLogInline() {
        try {
            java.io.File f = new java.io.File(getFilesDir(), com.yuegchat.app.core.CrashLog.FILE);
            if (!f.exists()) { UiKit.toast(this, "没有历史崩溃日志"); return; }
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(f));
            StringBuilder sb = new StringBuilder(); String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
            r.close();
            android.widget.ScrollView sv = new android.widget.ScrollView(this);
            sv.setBackgroundColor(UiKit.BG);
            android.widget.TextView tv = UiKit.text(this, sb.toString(), 11, UiKit.TEXT_SUB);
            tv.setTextIsSelectable(true);
            tv.setPadding(dp(16), dp(16), dp(16), dp(16));
            sv.addView(tv);
            com.yuegchat.app.ui.CyberDialog.custom(this,
                    com.yuegchat.app.core.Icons.HELP, "崩溃日志", sv,
                    "关闭", null, null, null);
        } catch (Throwable t) { UiKit.toast(this, "读取日志失败"); }
    }

    @Override // androidx.fragment.app.FragmentActivity, android.app.Activity
    protected void onResume() {
        super.onResume();
        // 1.0.23：首页真正起来 → 启动阶段结束、失败计数清零、关闭降级
        try { com.yuegchat.app.core.StartupGuard.markReady(this); } catch (Throwable ignored) {}
        try { UiKit.applyThemeIfNeeded(this); } catch (Throwable ignored) {}
        try {
            String accountId = SessionManager.getInstance(this).getAccountId();
            this.currentAccount = accountId;
            if (accountId != null && !accountId.isEmpty()) {
                // 流畅度：onResume 只刷当前可见页，且由 FrameGuard 节流；
                // 其余页的变更由 RefreshBus.onRefresh 精准投递，不再整页重建 5 次
                safe("loadUserInfo", new Runnable() { @Override public void run() { loadUserInfo(); } });
                int tab = currentTab();
                if (frameGuard.allow(tab, com.yuegchat.app.core.FrameGuard.digest(
                        "resume|" + tab + "|" + currentAccount))) {
                    safe("refreshVisible", new Runnable() { @Override public void run() { refreshVisible(tabIdx()); } });
                }
            }
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("HomeActivity onResume", t);
        }
    }

    /** 单个刷新任务失败时留可见提示，不把异常抛到主线程导致闪退 */
    /** 顶栏：XML 布局 view_top_bar.xml + 矢量菜单按钮 */
    private LinearLayout buildCyberTopBar() {
        LinearLayout bar = (LinearLayout) XmlUi.topBar(this);
        TextView menu = new TextView(this);
        menu.setText("☰");
        menu.setTextColor(Color.parseColor(WHITE));
        menu.setTextSize(24.0f);
        menu.setPadding(dp(10), dp(4), dp(12), dp(4));
        menu.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { m61x7e35d529(v); }
        });
        UiKit.press(menu);
        bar.addView(menu, 0);
        TextView search = XmlUi.v(bar, R.id.top_search);
        search.setTextColor(UiKit.accent(this));
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { m62x859b0a48(v); }
        });
        UiKit.press(search);
        final TextView add = XmlUi.v(bar, R.id.top_add);
        add.setTextColor(UiKit.accent(this));
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showCyberPopup(add); }
        });
        UiKit.press(add);
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        View accent = new View(this);
        accent.setBackground(UiKit.gradient(UiKit.accent(this), UiKit.PURPLE, 0, this));
        outer.addView(accent, new LinearLayout.LayoutParams(-1, UiKit.dp(this, 2)));
        return outer;
    }

    /* renamed from: lambda$buildCyberTopBar$0$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m61x7e35d529(View view) {
        this.drawerLayout.openDrawer(GravityCompat.START);
    }

    /* renamed from: lambda$buildCyberTopBar$1$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m62x859b0a48(View view) {
        showLocalSearch();
    }

    /* renamed from: lambda$buildCyberTopBar$2$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m63x8d003f67(TextView textView, View view) {
        showCyberPopup(textView);
    }

    /** MVC View：Model 指纹未变时 Controller 根本不回调，onResume 不再整块重绘 */
    private void applyProfileModel(com.yuegchat.app.arch.mvc.MvcModel m) {
        if (m == null) return;
        if (this.tvName != null) this.tvName.setText(m.name);
        if (this.drawerName != null) this.drawerName.setText(m.name);
        if (this.drawerAccount != null) this.drawerAccount.setText("账号: " + m.account);
        if (this.drawerSig != null) this.drawerSig.setText(sigText(m.signature));
        // 1.0.33：旧版每次 onResume 都 removeViewAt(1)+addView 重建头像 → 肉眼「闪一下」。
        // 现在只有头像路径真的变化才重建一次。
        String fp = m.account + "|" + m.avatar;
        if (fp.equals(lastAvatarFingerprint)) return;
        lastAvatarFingerprint = fp;
        if (drawerAvatarFrame != null && drawerAvatarFrame.getChildCount() >= 2) {
            try {
                drawerAvatarFrame.removeViewAt(1);
                View av = makeSimpleAvatar(dp(80));
                FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(80), dp(80));
                lp.gravity = 17;
                av.setLayoutParams(lp);
                drawerAvatarFrame.addView(av, 1);
            } catch (Throwable ignored) {}
        }
    }

    private String sigText(String s) { return s == null || s.isEmpty() ? "这个人很懒，什么都没写" : s; }

    private void loadUserInfo() {
        if (this.currentAccount == null) return;
        profileController.load(this);
    }

    /** 霓虹抽屉：发光外框 / 头像光环 / 徽章轮播 / 渐变行 / 红框退出（对齐参考图） */
    private LinearLayout buildDrawer() {
        final int accent = com.yuegchat.app.core.RustCore.accent();
        final int purple = 0xFF7C4DFF;

        // ---- 发光外框（右侧圆角）+ 右缘霓虹光带 ----
        // 1.0.33：抽屉曾被旧版玻璃叠层覆盖成半透明，背后主页文字透出来、前景文字发灰发虚。
        // 1.0.41 起叠层已彻底删除；这里保留高不透明度的独立渐变实体卡片与右缘霓虹光带。
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.HORIZONTAL);
        GradientDrawable frameBg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xFA152A46, 0xFC0D1220, 0xFA191430});
        frameBg.setCornerRadii(new float[]{0, 0, dp(28), dp(28), dp(28), dp(28), 0, 0});
        frameBg.setStroke(dp(2), accent);
        frame.setBackground(frameBg);

        LinearLayout stack = new LinearLayout(this);
        stack.setOrientation(LinearLayout.VERTICAL);
        frame.addView(stack, new LinearLayout.LayoutParams(0, -1, 1f));
        ScrollView scrollView = new ScrollView(this);
        stack.addView(scrollView, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(46), dp(20), dp(26));
        scrollView.addView(box, new ScrollView.LayoutParams(-1, -2));

        // ---- 返回行 ----
        LinearLayout backRow = new LinearLayout(this);
        backRow.setOrientation(LinearLayout.HORIZONTAL);
        backRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        backRow.setPadding(dp(12), dp(7), dp(16), dp(7));
        backRow.setBackground(UiKit.round(accent & 0x00FFFFFF | 0x1A000000, 18, this));
        backRow.addView(Icons.view(this, Icons.BACK, 18, accent));
        TextView back = UiKit.text(this, "返回", 14, accent);
        back.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        back.setPadding(dp(8), 0, 0, 0);
        backRow.addView(back);
        backRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { m64lambda$buildDrawer$3$comyuegchatappactivitiesHomeActivity(v); }
        });
        UiKit.press(backRow);
        box.addView(backRow, new LinearLayout.LayoutParams(-2, -2));
        View topGap = new View(this);
        box.addView(topGap, new LinearLayout.LayoutParams(-1, dp(20)));

        // ---- 发光头像环 + 名字 ----
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        int A = dp(96);
        FrameLayout avatarFrame = new FrameLayout(this);
        View glow = neonOval(A + dp(16), dp(7), 0x2200E5FF);
        FrameLayout.LayoutParams glp = new FrameLayout.LayoutParams(A + dp(16), A + dp(16));
        glp.gravity = android.view.Gravity.CENTER;
        glow.setLayoutParams(glp);
        avatarFrame.addView(glow);
        View simple = makeSimpleAvatar(dp(88));
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(88), dp(88));
        alp.gravity = android.view.Gravity.CENTER;
        simple.setLayoutParams(alp);
        avatarFrame.addView(simple);                       // index 1：loadUserInfo 固定替换此位
        View ring = neonOval(A, dp(2), accent);
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(A, A);
        rlp.gravity = android.view.Gravity.CENTER;
        ring.setLayoutParams(rlp);
        avatarFrame.addView(ring);
        this.drawerAvatarFrame = avatarFrame;
        head.addView(avatarFrame, new LinearLayout.LayoutParams(A + dp(16), A + dp(16)));

        LinearLayout who = new LinearLayout(this);
        who.setOrientation(LinearLayout.VERTICAL);
        who.setPadding(dp(16), 0, 0, 0);
        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        this.drawerName = UiKit.text(this, "加载中...", 20, UiKit.TEXT);
        this.drawerName.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        this.drawerName.setMaxLines(1);
        this.drawerName.setSingleLine(true);
        this.drawerName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameRow.addView(this.drawerName);
        TextView vipTag = new TextView(this);
        vipTag.setText("专属");
        vipTag.setTextColor(0xFF061018);
        vipTag.setTextSize(11f);
        vipTag.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        vipTag.setPadding(dp(10), dp(4), dp(10), dp(4));
        vipTag.setBackground(UiKit.gradient(accent, 0xFF00D8C6, 12, this));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
        vlp.leftMargin = dp(8);
        vipTag.setLayoutParams(vlp);
        nameRow.addView(vipTag);
        who.addView(nameRow);
        TextView brand = UiKit.text(this, "YuegChat 账号", 12, UiKit.TEXT_SUB);
        brand.setPadding(0, dp(4), 0, 0);
        // 1.0.29：单行省略，避免窄抽屉里「YuegChat账 / 号」折行
        brand.setSingleLine(true);
        brand.setEllipsize(android.text.TextUtils.TruncateAt.END);
        who.addView(brand);
        head.addView(who, new LinearLayout.LayoutParams(0, -2, 1f));
        // 头像行 → 个人资料页（1.0.17 重写抽屉时漏挂，导致 UserProfileActivity 进不去）
        head.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { m65lambda$buildDrawer$4$comyuegchatappactivitiesHomeActivity(v); }
        });
        UiKit.press(head);
        box.addView(head);

        // ---- 个性签名（大字）+ 编辑资料 ----
        // 1.0.33：签名与「编辑资料」不再挤在同一行互相压缩，层次改成
        // 签名（两行省略）→ 账号 → 右侧编辑按钮，视觉重心更稳、点击区域更大。
        this.drawerSig = UiKit.text(this, "", 15, UiKit.TEXT);
        this.drawerSig.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        this.drawerSig.setMaxLines(2);
        this.drawerSig.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams sigLp = new LinearLayout.LayoutParams(-1, -2);
        sigLp.topMargin = dp(18);
        box.addView(this.drawerSig, sigLp);
        this.drawerAccount = UiKit.text(this, "", 11, UiKit.TEXT_SUB);
        this.drawerAccount.setPadding(0, dp(6), 0, 0);
        box.addView(this.drawerAccount);
        LinearLayout editRow = new LinearLayout(this);
        editRow.setOrientation(LinearLayout.HORIZONTAL);
        editRow.setGravity(android.view.Gravity.END);
        LinearLayout.LayoutParams erLp = new LinearLayout.LayoutParams(-1, -2);
        erLp.topMargin = dp(12); erLp.bottomMargin = dp(12);
        TextView edit = new TextView(this);
        edit.setText("编辑资料");
        edit.setTextColor(0xFF061018);
        edit.setTextSize(13f);
        edit.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        edit.setPadding(dp(20), dp(9), dp(20), dp(9));
        edit.setBackground(UiKit.gradient(accent, UiKit.accentBright(this), 16, this));
        edit.setOnClickListener(new HomeActivity$$ExternalSyntheticLambda18(this));
        UiKit.press(edit);
        editRow.addView(edit);
        box.addView(editRow, erLp);

        View sigLine = new View(this);
        GradientDrawable sl = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{accent, purple, 0x0000E5FF});
        sigLine.setBackground(sl);
        box.addView(sigLine, new LinearLayout.LayoutParams(-1, dp(2)));

        // ---- 徽章轮播 + 分页点 + VIP 金框 ----
        LinearLayout badges = new LinearLayout(this);
        badges.setOrientation(LinearLayout.HORIZONTAL);
        badges.setGravity(android.view.Gravity.CENTER_VERTICAL);
        badges.setPadding(0, dp(16), 0, dp(10));
        String[] bi = {Icons.HEX, Icons.BADGE, Icons.HEX, Icons.HEX, Icons.CIRCLE, Icons.HEX};
        int[] bc = {0xFFFF3C4D, accent, accent, accent, 0xFF00E676, purple};
        for (int i = 0; i < bi.length; i++) {
            FrameLayout slot = new FrameLayout(this);
            GradientDrawable halo = new GradientDrawable();
            halo.setShape(GradientDrawable.OVAL);
            halo.setColor(0x1400E5FF);
            halo.setStroke(dp(1), bc[i]);
            slot.setBackground(halo);
            ImageView iv = Icons.view(this, bi[i], 20, bc[i]);
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(20), dp(20));
            ilp.gravity = android.view.Gravity.CENTER;
            iv.setLayoutParams(ilp);
            slot.addView(iv);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(34), dp(34));
            blp.rightMargin = dp(6);
            badges.addView(slot, blp);
        }
        // 1.0.33：旧版徽章 + 分页点 + VIP 金框 + 红点 + 独立进度条挤成两行杂乱装饰，
        // 收敛成「一行徽章 + 一条等级进度条」，去掉分页点与红点。
        LinearLayout.LayoutParams vpl = new LinearLayout.LayoutParams(0, -2, 1f);
        vpl.leftMargin = dp(10);
        TextView vip = new TextView(this);
        vip.setText("VIP 会员 · Lv.6");
        vip.setTextColor(UiKit.C_FFD700);
        vip.setTextSize(11f);
        vip.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        vip.setGravity(android.view.Gravity.END);
        vip.setLayoutParams(vpl);
        badges.addView(vip);
        box.addView(badges);

        LinearLayout levelRow = new LinearLayout(this);
        levelRow.setOrientation(LinearLayout.HORIZONTAL);
        levelRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        View track = new View(this);
        GradientDrawable pg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{accent, 0xFF00D8C6, purple});
        pg.setCornerRadius(dp(2));
        track.setBackground(pg);
        levelRow.addView(track, new LinearLayout.LayoutParams(dp(150), dp(3)));
        TextView lv = UiKit.text(this, " 成长值 6200 / 8000", 10, UiKit.TEXT_SUB);
        levelRow.addView(lv);
        box.addView(levelRow);
        View gap = new View(this);
        box.addView(gap, new LinearLayout.LayoutParams(-1, dp(12)));

        // ---- 功能行（统一霓虹行样式，见 addDrawerItem） ----
        addDrawerItem(box, "通信中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                        com.yuegchat.app.ui.CommunicationHubActivity.class));
            }
        });
        addDrawerItem(box, "联网服务", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.NetworkActivity.class);
            }
        });
        addDrawerItem(box, "二维码中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.QRCenterActivity.class);
            }
        });
        addDrawerItem(box, "近场通信", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.NearbyActivity.class);
            }
        });
        addDrawerItem(box, "相册", null);
        addDrawerItem(box, "收藏", null);
        addDrawerItem(box, "文件", null);
        addDrawerItemSub(box, "钱包", "个性装扮");
        addDrawerItemSub(box, "会员中心", "VIP特权");
        addDrawerItem(box, "设置中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, SettingsActivity.class);
            }
        });
        addDrawerItem(box, "账号安全", new HomeActivity$$ExternalSyntheticLambda21(this));

        View bottomGap = new View(this);
        box.addView(bottomGap, new LinearLayout.LayoutParams(-1, dp(16)));

        // ---- 红框霓虹退出登录 ----
        TextView logout = new TextView(this);
        logout.setText("退出登录");
        logout.setTextColor(0xFFFF6B7F);
        logout.setTextSize(16f);
        logout.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        logout.setGravity(android.view.Gravity.CENTER);
        logout.setPadding(0, dp(15), 0, dp(15));
        GradientDrawable lg = new GradientDrawable();
        lg.setColor(0x22FF2A48);
        lg.setCornerRadius(dp(28));
        lg.setStroke(dp(2), 0xFFFF2A48);
        logout.setBackground(lg);
        logout.setOnClickListener(new HomeActivity$$ExternalSyntheticLambda22(this));
        UiKit.press(logout);
        box.addView(logout, new LinearLayout.LayoutParams(-1, -2));

        loadUserInfo();

        // 右缘发光条
        View edge = new View(this);
        GradientDrawable eg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x0000E5FF, accent, purple, 0x0000E5FF});
        edge.setBackground(eg);
        frame.addView(edge, new LinearLayout.LayoutParams(dp(3), -1));
        return frame;
    }

    /** 圆形霓虹环（发光/描边都用它，避免 emoji 与字体差异） */
    private View neonOval(int sizePx, int strokeDp, int color) {
        View v = new View(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(0x00000000);
        g.setStroke(strokeDp, color);
        v.setBackground(g);
        v.setLayoutParams(new FrameLayout.LayoutParams(sizePx, sizePx));
        return v;
    }

    /* renamed from: lambda$buildDrawer$3$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m64lambda$buildDrawer$3$comyuegchatappactivitiesHomeActivity(View view) {
        this.drawerLayout.closeDrawer(GravityCompat.START);
    }

    /* renamed from: lambda$buildDrawer$4$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m65lambda$buildDrawer$4$comyuegchatappactivitiesHomeActivity(View view) {
        this.drawerLayout.closeDrawer(GravityCompat.START);
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) UserProfileActivity.class));
    }

    /* renamed from: lambda$buildDrawer$5$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m66lambda$buildDrawer$5$comyuegchatappactivitiesHomeActivity(View view) {
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) EditProfileActivity.class));
    }

    /* renamed from: lambda$buildDrawer$8$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m69lambda$buildDrawer$8$comyuegchatappactivitiesHomeActivity(View view) {
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) AccountSettingsActivity.class));
    }

    /* renamed from: lambda$buildDrawer$9$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m70lambda$buildDrawer$9$comyuegchatappactivitiesHomeActivity(View view) {
        // 1.0.29 深度排查真凶：旧值 268468224 = NEW_TASK|CLEAR_TASK，
        // 抽屉点「退出登录」会先清空整个任务栈，目标页稍慢/失败就直接掉回桌面，
        // 且后面还无条件 finish() —— 长时间使用后「点一下莫名退出」的高频路径。
        // 统一走已修好的 Nav.logout（CLEAR_TOP + Router 兜底 + 成功才收尾）。
        com.yuegchat.app.core.Nav.logout(HomeActivity.this, LoginActivity.class);
    }

    private void addDrawerItem(LinearLayout linearLayout, String str, View.OnClickListener onClickListener) {
        addDrawerItem(linearLayout, str, null, onClickListener);
    }

    private void addDrawerItemSub(LinearLayout linearLayout, String str, String str2) {
        addDrawerItem(linearLayout, str, str2, null);
    }

    private void addDrawerItem(LinearLayout linearLayout, final String str, String str2, View.OnClickListener onClickListener) {
        if (onClickListener == null) {
            onClickListener = new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda9
                @Override // android.view.View.OnClickListener
                public final void onClick(View view) {
                    HomeActivity.this.m59lambda$addDrawerItem$10$comyuegchatappactivitiesHomeActivity(str, view);
                }
            };
        }
        int accent = com.yuegchat.app.core.RustCore.accent();
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(0);
        row.setGravity(16);
        row.setPadding(dp(6), dp(15), dp(6), dp(15));
        row.setOnClickListener(onClickListener);
        UiKit.press(row);
        // 24dp 发光图标槽（图三风格）
        FrameLayout slot = new FrameLayout(this);
        GradientDrawable halo = new GradientDrawable();
        halo.setShape(GradientDrawable.OVAL);
        halo.setColor(0x1400E5FF);
        halo.setStroke(1, 0x3300E5FF);
        slot.setBackground(halo);
        ImageView iv = Icons.view(this, drawerIcon(str), 20, UiKit.accentBright(this));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(20), dp(20));
        ilp.gravity = android.view.Gravity.CENTER;
        iv.setLayoutParams(ilp);
        slot.addView(iv);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(34), dp(34));
        slp.rightMargin = dp(14);
        row.addView(slot, slp);
        TextView label = UiKit.text(this, str, 17, UiKit.C_E4EDF8);
        label.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, -2, 1.0f);
        row.addView(label, textLp);
        if (str2 != null) {
            TextView sub = UiKit.text(this, str2, 12, UiKit.C_7887A3);
            sub.setPadding(0, 0, dp(10), 0);
            row.addView(sub);
        }
        ImageView chev = Icons.chevron(this, 18);
        LinearLayout.LayoutParams chevLp = new LinearLayout.LayoutParams(dp(18), dp(18));
        chev.setLayoutParams(chevLp);
        row.addView(chev);
        linearLayout.addView(row);
        View sep = new View(this);
        GradientDrawable sg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x0000E5FF, 0x661E3355, 0x0000E5FF});
        sep.setBackground(sg);
        LinearLayout.LayoutParams sepLp = new LinearLayout.LayoutParams(-1, dp(1));
        sepLp.leftMargin = dp(48);
        linearLayout.addView(sep, sepLp);
    }

    /** 抽屉菜单图标映射：统一走 Icons 矢量图标库 */
    private String drawerIcon(String s) {
        if (s == null) return Icons.SPARKLE;
        if (s.contains("相册")) return Icons.ALBUM;
        if (s.contains("收藏")) return Icons.COLLECTION;
        if (s.contains("文件")) return Icons.FILE;
        if (s.contains("钱包") || s.contains("装扮")) return Icons.DRESS;
        if (s.contains("会员")) return Icons.VIP;
        if (s.contains("设置")) return Icons.SETTINGS;
        if (s.contains("账号") || s.contains("安全")) return Icons.SHIELD;
        if (s.contains("通信") || s.contains("联网") || s.contains("近场")) return Icons.NETWORK;
        if (s.contains("二维码")) return Icons.QR;
        return Icons.SPARKLE;
    }

    /* renamed from: lambda$addDrawerItem$10$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m59lambda$addDrawerItem$10$comyuegchatappactivitiesHomeActivity(String str, View view) {
        // 精确语义路由：不再用 contains 模糊匹配把「钱包」误跳到「会员中心」
        com.yuegchat.app.core.Nav.go(HomeActivity.this, str);
    }

    private GradientDrawable makeNeonStroke() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1A00F0FF);
        gradientDrawable.setCornerRadius(dp(14));
        gradientDrawable.setStroke(1, UiKit.C_00F0FF);
        return gradientDrawable;
    }

    /** 右上角 ＋ 快捷菜单：1.0.25 QQ 式锚定下拉，版式由 QuickMenuDialog 单独维护 */
    private void showCyberPopup(View anchor) {
        com.yuegchat.app.ui.QuickMenuDialog.show(this, anchor);
    }

    /** 数据层变更后局部刷新，替代整页 onResume 全量重建 */
    @Override public void onRefresh(int type) {
        if (!alive()) return;
        if (type == RefreshBus.MESSAGE || type == RefreshBus.ALL) frameGuard.invalidate(0);
        if (type == RefreshBus.FRIEND || type == RefreshBus.ALL) frameGuard.invalidate(1);
        if (type == RefreshBus.GROUP || type == RefreshBus.TOPIC || type == RefreshBus.ALL) frameGuard.invalidate(2);
        if (type == RefreshBus.ALL) frameGuard.invalidate(3);
        if (type == RefreshBus.PROFILE || type == RefreshBus.ALL) frameGuard.invalidate(4);
        if (type == RefreshBus.MESSAGE || type == RefreshBus.ALL) safe("refreshChatList", new Runnable() {
            @Override public void run() { refreshChatList(); }
        });
        if (type == RefreshBus.FRIEND || type == RefreshBus.ALL) safe("refreshFriendsList", new Runnable() {
            @Override public void run() { refreshFriendsList(); }
        });
        if (type == RefreshBus.PROFILE || type == RefreshBus.ALL) safe("refreshProfile", new Runnable() {
            @Override public void run() { refreshProfile(); }
        });
        if (type == RefreshBus.GROUP || type == RefreshBus.TOPIC || type == RefreshBus.ALL)
            safe("refreshCommunity", new Runnable() { @Override public void run() { refreshCommunity(); } });
        if (type == RefreshBus.THEME) {
            try { updateTabSelection(currentTab()); } catch (Throwable ignored) {}
        }
    }

    /** 只重建当前可见页，避免一次 onResume 触发 5 次数据库查询与 View 树重建 */
    private void refreshVisible(int i) {
        switch (i) {
            case 0: refreshChatList(); break;
            case 1: refreshFriendsList(); break;
            case 2: refreshCommunity(); break;
            case 3: refreshMoments(); break;
            case 4: refreshProfile(); break;
            default: break;
        }
    }

    private int tabIdx() {
        try { return currentTab(); } catch (Throwable t) { return 0; }
    }

    private int currentTab() {
        try {
            for (int i = 0; i < tabViews.length; i++)
                if (contentViews[i] != null && contentViews[i].getVisibility() == 0) return i;
        } catch (Throwable ignored) {}
        return 0;
    }

    /** 顶栏搜索：本地好友/账号检索，命中直接进入聊天 */
    private void showLocalSearch() {
        final android.widget.EditText e = new android.widget.EditText(this);
        e.setHint("输入账号或昵称");
        e.setTextColor(0xFFFFFFFF);
        e.setHintTextColor(0xFF868FB8);
        e.setPadding(dp(20), dp(16), dp(20), dp(16));
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("本地搜索").setView(e)
                .setPositiveButton("搜索", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        final String q = e.getText().toString().trim();
                        if (q.isEmpty()) return;
                        Cursor c = DatabaseHelper.getInstance(HomeActivity.this).getFriends(currentAccount);
                        final java.util.List<String[]> hits = new java.util.ArrayList<String[]>();
                        try {
                            while (c != null && c.moveToNext()) {
                                String id = c.getString(c.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
                                String nm = c.getString(c.getColumnIndex(DatabaseHelper.COL_FRIEND_NAME));
                                if (id != null && (id.contains(q) || (nm != null && nm.contains(q))))
                                    hits.add(new String[]{id, nm == null ? id : nm});
                            }
                        } catch (Throwable ignored) {} finally { try { c.close(); } catch (Throwable ignored) {} }
                        if (hits.isEmpty()) {
                            com.yuegchat.app.ui.CyberDialog.show(HomeActivity.this,
                                    com.yuegchat.app.core.Icons.SEARCH, "无结果",
                                    "本地好友里没有匹配「" + q + "」的账号。",
                                    "去添加好友", new Runnable() {
                                        @Override public void run() {
                                            com.yuegchat.app.core.Router.go(HomeActivity.this, AddFriendActivity.class);
                                        }
                                    }, "关闭", null);
                            return;
                        }
                        // Rust 核心层 bigram 相关性打分：子串完全命中优先，其次按命中率排序
                        java.util.Collections.sort(hits, new java.util.Comparator<String[]>() {
                            @Override public int compare(String[] a, String[] b) {
                                int sa = com.yuegchat.app.core.RustCore.score(q, a[1])
                                       + com.yuegchat.app.core.RustCore.score(q, a[0]);
                                int sb = com.yuegchat.app.core.RustCore.score(q, b[1])
                                       + com.yuegchat.app.core.RustCore.score(q, b[0]);
                                return sb - sa;
                            }
                        });
                        CharSequence[] items = new CharSequence[hits.size()];
                        for (int i = 0; i < hits.size(); i++) items[i] = hits.get(i)[1] + "  (" + hits.get(i)[0] + ")";
                        new com.yuegchat.app.ui.CyberBuilder(HomeActivity.this).setTitle("搜索结果")
                                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                                    @Override public void onClick(android.content.DialogInterface x, int y) {
                                        Intent i = new Intent(HomeActivity.this, ChatActivity.class);
                                        i.putExtra("friend_id", hits.get(y)[0]);
                                        i.putExtra("friend_name", hits.get(y)[1]);
                                        com.yuegchat.app.core.Router.start(HomeActivity.this, i);
                                    }
                                }).show();
                    }
                }).setNegativeButton("取消", null).show();
    }

    private LinearLayout buildCyberBottomNav() {
        // 渐变细线必须放在竖直外层：此前把 MATCH_PARENT 宽的线加进水平 tab 行，
        // 会先占满整行宽度，把 weight=1 的 tab 全部挤出屏幕（导航栏"消失"的根因）。
        LinearLayout outer = (LinearLayout) XmlUi.bottomNav(this);
        LinearLayout tabRow = XmlUi.v(outer, R.id.tab_row);
        this.tabIcons = new String[]{Icons.CHAT, Icons.CONTACTS, Icons.COMMUNITY, Icons.MOMENTS, Icons.PROFILE};
        this.tabViews = new View[]{makeCyberTab(Icons.CHAT, "消息", 0, tabRow), makeCyberTab(Icons.CONTACTS, "联系人", 1, tabRow), makeCyberTab(Icons.COMMUNITY, "社区", 2, tabRow), makeCyberTab(Icons.MOMENTS, "动态", 3, tabRow), makeCyberTab(Icons.PROFILE, "我的", 4, tabRow)};
        return outer;
    }

    /** 单个 tab：XML 布局 view_tab.xml */
    private LinearLayout makeCyberTab(String icon, String label, final int i, LinearLayout parent) {
        LinearLayout tab = (LinearLayout) XmlUi.tab(this);
        ImageView iv = XmlUi.v(tab, R.id.tab_icon);
        iv.setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                getResources(), Icons.bitmap(icon, UiKit.C_868FB8, UiKit.dp(this, 22))));
        TextView tv = XmlUi.v(tab, R.id.tab_label);
        tv.setText(label);
        tab.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(i); }
        });
        parent.addView(tab);
        return tab;
    }

    /* renamed from: lambda$makeCyberTab$12$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m72lambda$makeCyberTab$12$comyuegchatappactivitiesHomeActivity(int i, View view) {
        switchTab(i);
    }

    private void switchTab(int i) {
        if (i < 0 || i >= contentViews.length) return;
        boolean same = (i == currentTab());
        int i2 = 0;
        while (true) {
            LinearLayout[] linearLayoutArr = this.contentViews;
            if (i2 >= linearLayoutArr.length) {
                break;
            }
            linearLayoutArr[i2].setVisibility(i2 == i ? 0 : 8);
            i2++;
        }
        updateTabSelection(i);
        // 根因（1.0.31）：旧版每次点 tab 都无条件 refreshFriendsList()/refreshProfile()，
        // 两者内部 removeAllViews() 清空整页再逐条 addView；紧接着 UiEngine 的
        // 旧版 OnGlobalLayout 会对全树重扫图标/字号/玻璃叠层 —— 点「联系人」「我的」就闪一下。
        // 现在：重复点同一 tab 不重建；切 tab 走 FrameGuard 数据指纹节流，
        // 真正的数据变更仍由 RefreshBus.invalidate 精准放行，不会被吞掉。
        if (same) return;
        if (!frameGuard.allow(i, com.yuegchat.app.core.FrameGuard.digest(
                "tab|" + i + "|" + currentAccount))) return;
        try { refreshVisible(i); } catch (Throwable t) { com.yuegchat.app.core.AppLog.e("switchTab", t); }
    }

    /** 选中态缓存：主题色/选中 index 未变时不重绘 5 个图标 bitmap，避免切 tab 时图标闪 */
    private int lastSelection = -1, lastSelectionAccent = 0;

    private void updateTabSelection(int i) {
        int accentNow = UiKit.accent(this);
        if (i == lastSelection && accentNow == lastSelectionAccent) return;
        lastSelection = i; lastSelectionAccent = accentNow;
        int i2 = 0;
        while (i2 < 5) {
            LinearLayout linearLayout = (LinearLayout) this.tabViews[i2];
            View iconView = XmlUi.v(linearLayout, R.id.tab_icon);
            TextView textView2 = XmlUi.v(linearLayout, R.id.tab_label);
            if (iconView == null) iconView = linearLayout.getChildAt(0);
            if (textView2 == null) textView2 = (TextView) linearLayout.getChildAt(1);
            boolean z = i2 == i;
            int accent = UiKit.accent(this);
            int tint = z ? accent : UiKit.C_868FB8;
            if (iconView instanceof ImageView && tabIcons != null) {
                ((ImageView) iconView).setImageDrawable(com.yuegchat.app.core.BitmapGuard.drawable(
                        getResources(), Icons.bitmap(tabIcons[i2], tint, UiKit.dp(this, 22))));
            } else if (iconView instanceof TextView) {
                ((TextView) iconView).setTextColor(tint);
                ((TextView) iconView).setShadowLayer(z ? 12.0f : 0.0f, 0.0f, 0.0f,
                        accent & 0x00FFFFFF | 0x66000000);
            }
            if (textView2 != null) textView2.setTextColor(tint);
            linearLayout.setBackground(z ? UiKit.round(accent & 0x00FFFFFF | 0x1A000000, 12, this) : null);
            if (iconView != null) { iconView.setScaleX(z ? 1.08f : 1.0f); iconView.setScaleY(z ? 1.08f : 1.0f); }
            i2++;
        }
    }

    private LinearLayout buildChatsPage() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.chatListLayout = linearLayout2;
        linearLayout2.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.chatListLayout);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        return linearLayout;
    }

    private LinearLayout buildProfilePage() {
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(1);
        profileInner = new LinearLayout(this);
        profileInner.setOrientation(1);
        ScrollView sv = new ScrollView(this);
        sv.addView(profileInner, new ScrollView.LayoutParams(-1, -2));
        outer.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        return outer;
    }

    private void refreshProfile() {
        if (profileInner == null) return;
        this.profileLayout = profileInner;
        this.profileLayout.removeAllViews();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setGravity(17);
        linearLayout.setPadding(0, dp(30), 0, dp(16));
        linearLayout.addView(makeSimpleAvatar(dp(80)));
        TextView textView = new TextView(this);
        textView.setText(com.yuegchat.app.utils.ProfileStore.displayName(this, this.currentAccount));
        textView.setTextColor(Color.parseColor(WHITE));
        textView.setTextSize(18.0f);
        textView.setTypeface(null, 1);
        textView.setPadding(0, dp(10), 0, 0);
        linearLayout.addView(textView);
        this.profileLayout.addView(linearLayout);
        addProfileSection(this.profileLayout, "账号与资料");
        addProfileRow(this.profileLayout, "我的资料", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Nav.go(HomeActivity.this, "我的资料");
            }
        });
        addProfileRow(this.profileLayout, "编辑资料", new HomeActivity$$ExternalSyntheticLambda18(this));
        addProfileRow(this.profileLayout, "二维码中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.QRCenterActivity.class);
            }
        });
        addProfileRow(this.profileLayout, "近场通信", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.NearbyActivity.class);
            }
        });
        addProfileRow(this.profileLayout, "安全设置", new HomeActivity$$ExternalSyntheticLambda21(this));
        addProfileRow(this.profileLayout, "复制我的账号", new View.OnClickListener() {
            @Override public void onClick(View v) {
                UiKit.copy(HomeActivity.this, "我的账号",
                        SessionManager.getInstance(HomeActivity.this).getAccountId());
            }
        });
        addProfileSection(this.profileLayout, "通信与联网");
        addProfileRow(this.profileLayout, "通信中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                        com.yuegchat.app.ui.CommunicationHubActivity.class));
            }
        });
        addProfileRow(this.profileLayout, "加密通话", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                        com.yuegchat.app.ui.SecureCallActivity.class));
            }
        });
        addProfileRow(this.profileLayout, "本地群聊", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                        com.yuegchat.app.ui.GroupCenterActivity.class));
            }
        });
        addProfileRow(this.profileLayout, "联网服务", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.NetworkActivity.class);
            }
        });
        addProfileSection(this.profileLayout, "服务与设置");
        addProfileRow(this.profileLayout, "会员中心", new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, com.yuegchat.app.ui.MemberCenterActivity.class);
            }
        });
        addProfileRow(this.profileLayout, "备份恢复", new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda3
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                HomeActivity.this.m78xbcfb409a(view);
            }
        });
        addProfileRow(this.profileLayout, "退出登录", new HomeActivity$$ExternalSyntheticLambda22(this));
        try { UiKit.applyTextScale(this, profileLayout); } catch (Throwable ignored) {}
    }

    /* renamed from: lambda$refreshProfile$19$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m78xbcfb409a(View view) {
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) BackupRestoreActivity.class));
    }

    /** 微信「我」式功能行：XML 布局 + 统一矢量图标槽 + 统一 chevron */
    private void addProfileRow(LinearLayout parent, String label, View.OnClickListener click) {
        LinearLayout row = UiKit.iconRow(this, Icons.match(label), label, null, null, click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(UiKit.dp(this, 14), UiKit.dp(this, 5), UiKit.dp(this, 14), UiKit.dp(this, 5));
        row.setLayoutParams(lp);
        parent.addView(row);
    }

    /** 微信/QQ 式分组标题：功能按域收敛，不再一长串无分隔的卡片 */
    private void addProfileSection(LinearLayout parent, String title) {
        TextView t = UiKit.section(this, title);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(UiKit.dp(this, 18), UiKit.dp(this, 18), UiKit.dp(this, 18), UiKit.dp(this, 4));
        t.setLayoutParams(lp);
        parent.addView(t);
    }

    private LinearLayout buildContactsPage() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.contactLayout = linearLayout2;
        linearLayout2.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.contactLayout);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        return linearLayout;
    }

    private LinearLayout buildCommunityPage() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.communityLayout = linearLayout2;
        linearLayout2.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.communityLayout);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        return linearLayout;
    }

    private void refreshCommunity() {
        this.communityLayout.removeAllViews();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setPadding(dp(16), dp(12), dp(16), dp(12));
        linearLayout.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("🌐 社区广场");
        textView.setTextColor(Color.parseColor(WHITE));
        textView.setTextSize(18.0f);
        int i = 1;
        textView.setTypeface(null, 1);
        linearLayout.addView(textView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        TextView textView2 = new TextView(this);
        textView2.setText("＋ 发帖");
        textView2.setTextColor(Color.parseColor(CYAN));
        textView2.setTextSize(13.0f);
        textView2.setPadding(dp(12), dp(6), dp(12), dp(6));
        textView2.setBackground(makeNeonStroke());
        textView2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda1
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                HomeActivity.this.m73x2b9ccc23(view);
            }
        });
        linearLayout.addView(textView2);
        TextView topicBtn = new TextView(this);
        topicBtn.setText("# 话题");
        topicBtn.setTextColor(UiKit.accent(this));
        topicBtn.setTextSize(13.0f);
        topicBtn.setPadding(dp(12), dp(6), dp(6), dp(6));
        topicBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                        com.yuegchat.app.ui.CommunityTopicActivity.class));
            }
        });
        linearLayout.addView(topicBtn);
        this.communityLayout.addView(linearLayout);
        DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        Cursor friends = databaseHelper.getFriends(this.currentAccount);
        ArrayList arrayList = new ArrayList();
        arrayList.add(this.currentAccount);
        while (friends != null && friends.moveToNext()) {
            arrayList.add(friends.getString(friends.getColumnIndex(DatabaseHelper.COL_FRIEND_ID)));
        }
        friends.close();
        Iterator it = arrayList.iterator();
        boolean z = false;
        while (it.hasNext()) {
            String str = (String) it.next();
            Cursor moments = databaseHelper.getMoments(str);
            while (moments != null && moments.moveToNext()) {
                final long j = moments.getLong(moments.getColumnIndex(DatabaseHelper.COL_MOMENT_ID));
                final String string = moments.getString(moments.getColumnIndex("content"));
                Iterator it2 = it;
                long j2 = moments.getLong(moments.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
                Cursor userByAccount = databaseHelper.getUserByAccount(str);
                final String string2 = userByAccount.moveToFirst() ? userByAccount.getString(userByAccount.getColumnIndex(DatabaseHelper.COL_USERNAME)) : str;
                userByAccount.close();
                int likeCount = databaseHelper.getLikeCount(j);
                int commentCount = databaseHelper.getCommentCount(j);
                boolean isLiked = databaseHelper.isLiked(j, this.currentAccount);
                LinearLayout linearLayout2 = new LinearLayout(this);
                linearLayout2.setOrientation(i);
                linearLayout2.setBackground(makeCardBg());
                String str2 = str;
                Cursor cursor = moments;
                linearLayout2.setPadding(dp(18), dp(14), dp(18), dp(8));
                LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
                final DatabaseHelper databaseHelper2 = databaseHelper;
                layoutParams.setMargins(dp(14), dp(6), dp(14), dp(6));
                linearLayout2.setLayoutParams(layoutParams);
                LinearLayout linearLayout3 = new LinearLayout(this);
                linearLayout3.setOrientation(0);
                linearLayout3.setGravity(16);
                linearLayout3.addView(makeSimpleAvatar(dp(38)));
                TextView textView3 = new TextView(this);
                textView3.setText(string2);
                textView3.setTextColor(Color.parseColor(CYAN));
                textView3.setTextSize(14.0f);
                textView3.setTypeface(null, 1);
                LinearLayout.LayoutParams layoutParams2 = new LinearLayout.LayoutParams(0, -2, 1.0f);
                layoutParams2.leftMargin = dp(10);
                linearLayout3.addView(textView3, layoutParams2);
                TextView textView4 = new TextView(this);
                textView4.setText(formatTime(j2));
                textView4.setTextColor(Color.parseColor(GRAY_SUB));
                textView4.setTextSize(11.0f);
                linearLayout3.addView(textView4);
                linearLayout2.addView(linearLayout3);
                TextView textView5 = new TextView(this);
                textView5.setText(string);
                textView5.setTextColor(UiKit.C_E6F7FA);
                textView5.setTextSize(14.0f);
                textView5.setPadding(0, dp(10), 0, dp(10));
                linearLayout2.addView(textView5);
                LinearLayout linearLayout4 = new LinearLayout(this);
                linearLayout4.setOrientation(0);
                linearLayout4.setGravity(16);
                linearLayout4.setPadding(0, dp(6), 0, 0);
                TextView makeActionBtn = makeActionBtn(isLiked ? "❤️" : "🤍", likeCount + "", isLiked ? UiKit.C_FF2A48 : Color.parseColor(GRAY_SUB));
                makeActionBtn.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda8
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        HomeActivity.this.m74x33020142(databaseHelper2, j, view);
                    }
                });
                linearLayout4.addView(makeActionBtn);
                LinearLayout.LayoutParams layoutParams3 = new LinearLayout.LayoutParams(0, -2, 1.0f);
                TextView makeActionBtn2 = makeActionBtn("💬", commentCount + "", Color.parseColor(GRAY_SUB));
                makeActionBtn2.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda6
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        HomeActivity.this.m75x3a673661(j, view);
                    }
                });
                linearLayout4.addView(makeActionBtn2, layoutParams3);
                TextView makeActionBtn3 = makeActionBtn("↗", "分享", Color.parseColor(GRAY_SUB));
                makeActionBtn3.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda13
                    @Override // android.view.View.OnClickListener
                    public final void onClick(View view) {
                        HomeActivity.this.m76x41cc6b80(string2, string, view);
                    }
                });
                linearLayout4.addView(makeActionBtn3, layoutParams3);
                linearLayout2.addView(linearLayout4);
                this.communityLayout.addView(linearLayout2);
                databaseHelper = databaseHelper2;
                it = it2;
                str = str2;
                moments = cursor;
                z = true;
                i = 1;
            }
            moments.close();
            i = 1;
        }
        if (z) {
            return;
        }
        this.communityLayout.addView(makeEmptyView("社区暂无动态\n快来发第一条帖子吧"));
    }

    /* renamed from: lambda$refreshCommunity$21$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m73x2b9ccc23(View view) {
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) PostMomentActivity.class));
    }

    /* renamed from: lambda$refreshCommunity$22$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m74x33020142(DatabaseHelper databaseHelper, long j, View view) {
        databaseHelper.toggleLike(j, this.currentAccount);
        refreshCommunity();
    }

    /* renamed from: lambda$refreshCommunity$23$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m75x3a673661(long j, View view) {
        showCommentDialog(j);
    }

    /* renamed from: lambda$refreshCommunity$24$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m76x41cc6b80(String str, String str2, View view) {
        Intent intent = new Intent("android.intent.action.SEND");
        intent.setType("text/plain");
        intent.putExtra("android.intent.extra.TEXT", str + ": " + str2 + "\n—来自 YUegChat");
        com.yuegchat.app.core.Router.start(HomeActivity.this, Intent.createChooser(intent, "分享动态"));
    }

    private LinearLayout buildMomentPage() {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        LinearLayout linearLayout2 = new LinearLayout(this);
        this.momentLayout = linearLayout2;
        linearLayout2.setOrientation(1);
        ScrollView scrollView = new ScrollView(this);
        scrollView.addView(this.momentLayout);
        linearLayout.addView(scrollView, new LinearLayout.LayoutParams(-1, -1));
        return linearLayout;
    }

    private void refreshMoments() {
        this.momentLayout.removeAllViews();
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setPadding(dp(16), dp(12), dp(16), dp(12));
        linearLayout.setGravity(16);
        TextView textView = new TextView(this);
        textView.setText("✨ 我的动态");
        textView.setTextColor(Color.parseColor(WHITE));
        textView.setTextSize(18.0f);
        textView.setTypeface(null, 1);
        linearLayout.addView(textView, new LinearLayout.LayoutParams(0, -2, 1.0f));
        this.momentLayout.addView(linearLayout);
        Cursor moments = DatabaseHelper.getInstance(this).getMoments(this.currentAccount);
        boolean z = false;
        while (moments != null && moments.moveToNext()) {
            moments.getLong(moments.getColumnIndex(DatabaseHelper.COL_MOMENT_ID));
            String string = moments.getString(moments.getColumnIndex("content"));
            long j = moments.getLong(moments.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
            LinearLayout linearLayout2 = new LinearLayout(this);
            linearLayout2.setOrientation(1);
            linearLayout2.setBackground(makeCardBg());
            linearLayout2.setPadding(dp(18), dp(14), dp(18), dp(14));
            LinearLayout.LayoutParams layoutParams = new LinearLayout.LayoutParams(-1, -2);
            layoutParams.setMargins(dp(14), dp(6), dp(14), dp(6));
            linearLayout2.setLayoutParams(layoutParams);
            TextView textView2 = new TextView(this);
            textView2.setText(string);
            textView2.setTextColor(UiKit.C_E6F7FA);
            textView2.setTextSize(14.0f);
            linearLayout2.addView(textView2);
            TextView textView3 = new TextView(this);
            textView3.setText(formatTime(j));
            textView3.setTextColor(Color.parseColor(GRAY_SUB));
            textView3.setTextSize(11.0f);
            textView3.setPadding(0, dp(8), 0, 0);
            linearLayout2.addView(textView3);
            this.momentLayout.addView(linearLayout2);
            z = true;
        }
        moments.close();
        if (z) {
            return;
        }
        this.momentLayout.addView(makeEmptyView("你还没有动态\n去社区发帖吧"));
    }

    private void refreshChatList() {
        Cursor lastMessages = null;
        try {
            this.chatListLayout.removeAllViews();
            // 本地群聊统一入口：群消息在 group_messages 表，这里给消息页一个可见入口
            LinearLayout groupEntry = new LinearLayout(this);
            groupEntry.setOrientation(LinearLayout.HORIZONTAL);
            groupEntry.setGravity(16);
            groupEntry.setBackgroundColor(UiKit.C_141A26);
            groupEntry.setPadding(dp(16), dp(14), dp(16), dp(14));
            TextView gi = new TextView(this);
            gi.setText("👥");
            gi.setTextSize(20.0f);
            gi.setPadding(0, 0, dp(12), 0);
            groupEntry.addView(gi);
            LinearLayout gt = new LinearLayout(this);
            gt.setOrientation(1);
            TextView gn = new TextView(this);
            gn.setText("本地群聊");
            gn.setTextColor(-1);
            gn.setTextSize(15.0f);
            gt.addView(gn);
            TextView gs = new TextView(this);
            int gc = 0;
            try { gc = hub.groupCount(); }
            catch (Throwable ignored) {}
            gs.setText(gc > 0 ? "已有 " + gc + " 个群 · 点击查看/创建/加入" : "创建群或按群号加入");
            gs.setTextColor(UiKit.C_7887A3);
            gs.setTextSize(12.0f);
            gt.addView(gs);
            groupEntry.addView(gt, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView ga = new TextView(this);
            ga.setText("›");
            ga.setTextColor(UiKit.accent(this));
            ga.setTextSize(20.0f);
            groupEntry.addView(ga);
            groupEntry.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(HomeActivity.this,
                            com.yuegchat.app.ui.GroupCenterActivity.class));
                }
            });
            UiKit.press(groupEntry);
            this.chatListLayout.addView(groupEntry);
            lastMessages = hub.conversations();
            if (lastMessages.getCount() == 0) {
                this.chatListLayout.addView(makeEmptyView("暂无聊天记录\n去添加好友开始聊天吧"));
            }
            // 会话列表：置顶优先、其余按最后消息时间倒序（QQ/微信式）
            final com.yuegchat.app.utils.ChatStore cs = com.yuegchat.app.utils.ChatStore.get(this);
            java.util.List<String[]> conv = new java.util.ArrayList<String[]>();
            while (lastMessages != null && lastMessages.moveToNext()) {
                String sender = lastMessages.getString(lastMessages.getColumnIndex(DatabaseHelper.COL_SENDER_ID));
                String peer = (sender != null && sender.equals(this.currentAccount))
                        ? lastMessages.getString(lastMessages.getColumnIndex(DatabaseHelper.COL_RECEIVER_ID)) : sender;
                String name = lastMessages.getString(lastMessages.getColumnIndex(DatabaseHelper.COL_USERNAME));
                // 1.0.53：备注优先（会话列表与聊天页同源）；隐藏会话不在列表显示
                name = com.yuegchat.app.yec.YecDisplayName.of(this, peer, name);
                if (com.yuegchat.app.ui.ChatInfoActivity.hiddenOf(this, peer)) continue;
                String stored = lastMessages.getString(lastMessages.getColumnIndex("content"));
                long ts = lastMessages.getLong(lastMessages.getColumnIndex(DatabaseHelper.COL_TIMESTAMP));
                String preview = com.yuegchat.app.utils.MessageCodec.decode(stored, peer);
                if (preview.length() > 25) preview = preview.substring(0, 25) + "...";
                conv.add(new String[]{name == null || name.isEmpty() ? peer : name,
                        preview, String.valueOf(ts), peer});
            }
            java.util.Collections.sort(conv, new java.util.Comparator<String[]>() {
                @Override public int compare(String[] a, String[] b) {
                    int pa = cs.pinned(a[3]) ? 1 : 0, pb = cs.pinned(b[3]) ? 1 : 0;
                    if (pa != pb) return pb - pa;
                    try { return Long.compare(Long.parseLong(b[2]), Long.parseLong(a[2])); }
                    catch (Throwable t) { return 0; }
                }
            });
            for (String[] c : conv) {
                try { this.chatListLayout.addView(makeContactItem(c[0], c[1], Long.parseLong(c[2]), c[3])); }
                catch (Throwable ignored) {}
            }
        } finally {
            if (lastMessages != null) try { lastMessages.close(); } catch (Throwable ignored) {}
        }
    }

    /** 1.0.29：联系人页仿 QQ 分组导航（图四） */
    private int contactTab = 0;          // 0 分组 / 1 好友 / 2 群聊 / 3 频道 / 4 机器人 / 5 设备
    private boolean contactFoldFriends = false, contactFoldStar = false;
    private String contactQuery = "";

    private void refreshFriendsList() {
        this.contactLayout.removeAllViews();
        try {
            buildContactsHeader();
            buildContactsTabs();
            buildContactsBody();
        } catch (Throwable t) {
            com.yuegchat.app.core.AppLog.e("refreshFriendsList", t);
            this.contactLayout.addView(com.yuegchat.app.ui.UiKit.empty(this,
                    com.yuegchat.app.core.Icons.CONTACTS, "联系人加载失败", "可下拉刷新或重进页面"));
        }
    }

    /** 页内标题 + 搜索框 + 推荐条 + 新朋友/群通知 */
    private void buildContactsHeader() {
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(20), dp(16), dp(20), dp(8));
        TextView title = com.yuegchat.app.ui.UiKit.text(this, "联系人", 20, UiKit.C_FFFFFF);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        android.widget.ImageView add = com.yuegchat.app.core.Icons.view(this,
                com.yuegchat.app.core.Icons.ADD, 22, com.yuegchat.app.ui.UiKit.accent(this));
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, "add_friend");
            }
        });
        titleRow.addView(add);
        this.contactLayout.addView(titleRow);

        // 搜索框：点击后输入关键字即时过滤本地好友/群
        TextView search = com.yuegchat.app.ui.UiKit.text(this, "🔍  搜索", 14, UiKit.C_868FB8);
        search.setGravity(android.view.Gravity.CENTER_VERTICAL);
        search.setPadding(dp(18), dp(12), dp(18), dp(12));
        search.setBackground(com.yuegchat.app.ui.UiKit.round(UiKit.C_141A26, 12, this));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(16), dp(6), dp(16), dp(10));
        search.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showContactSearch(); }
        });
        com.yuegchat.app.ui.UiKit.press(search);
        this.contactLayout.addView(search, slp);

        // 推荐开启条（可关闭）
        if (!com.yuegchat.app.ui.UiKit.prefs(this).getBoolean("contact_tip_closed", false)) {
            LinearLayout tip = new LinearLayout(this);
            tip.setOrientation(LinearLayout.HORIZONTAL);
            tip.setGravity(android.view.Gravity.CENTER_VERTICAL);
            tip.setPadding(dp(18), dp(10), dp(14), dp(10));
            TextView tv = com.yuegchat.app.ui.UiKit.text(this,
                    "开启推荐，发现可能认识的人。", 13, UiKit.C_868FB8);
            tip.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView go = com.yuegchat.app.ui.UiKit.text(this, "开启", 13,
                    com.yuegchat.app.ui.UiKit.accent(this));
            go.setPadding(dp(10), dp(4), dp(10), dp(4));
            go.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    com.yuegchat.app.ui.UiKit.toast(HomeActivity.this, "本地版无推荐服务，可用「加好友 / 群」按账号添加");
                }
            });
            tip.addView(go);
            TextView close = com.yuegchat.app.ui.UiKit.text(this, "✕", 14, UiKit.C_868FB8);
            close.setPadding(dp(10), dp(4), dp(4), dp(4));
            close.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    com.yuegchat.app.ui.UiKit.prefs(HomeActivity.this)
                            .edit().putBoolean("contact_tip_closed", true).apply();
                    refreshFriendsList();
                }
            });
            tip.addView(close);
            this.contactLayout.addView(tip);
        }

        addContactEntry("新朋友", com.yuegchat.app.core.Icons.ADD, "加好友 / 群", "add_friend");
        addContactEntry("群通知", com.yuegchat.app.core.Icons.GROUP, "本地群聊", "group");
    }

    private void addContactEntry(String label, String icon, String sub, final String route) {
        LinearLayout row = com.yuegchat.app.ui.UiKit.iconRow(this, icon, label, sub, null,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.core.Router.go(HomeActivity.this, route);
                    }
                });
        this.contactLayout.addView(row);
        View sep = new View(this);
        sep.setBackgroundColor(UiKit.C_1E2838);
        this.contactLayout.addView(sep, new LinearLayout.LayoutParams(-1, 1));
    }

    /** 分组 / 好友 / 群聊 / 频道 / 机器人 / 设备 六个 tab（横向等权） */
    private void buildContactsTabs() {
        final String[] tabs = {"分组", "好友", "群聊", "频道", "机器人", "设备"};
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(8), dp(6), dp(8), dp(6));
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            TextView t = com.yuegchat.app.ui.UiKit.text(this, tabs[i], 14,
                    i == contactTab ? com.yuegchat.app.ui.UiKit.accent(this) : UiKit.C_868FB8);
            t.setGravity(android.view.Gravity.CENTER);
            t.setTypeface(i == contactTab ? android.graphics.Typeface.DEFAULT_BOLD
                    : android.graphics.Typeface.DEFAULT);
            t.setPadding(dp(4), dp(9), dp(4), dp(9));
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { contactTab = idx; refreshFriendsList(); }
            });
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        this.contactLayout.addView(row);
        View line = new View(this);
        line.setBackgroundColor(com.yuegchat.app.ui.UiKit.accent(this));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(2));
        this.contactLayout.addView(line, lp);
    }

    private void buildContactsBody() {
        if (contactTab >= 3) {
            this.contactLayout.addView(com.yuegchat.app.ui.UiKit.empty(this,
                    com.yuegchat.app.core.Icons.TOOLBOX,
                    "暂无" + new String[]{"", "", "", "频道", "机器人", "设备"}[contactTab],
                    "本地版不接入云端目录服务"));
            return;
        }
        Cursor friends = null;
        try { friends = DatabaseHelper.getInstance(this).getFriends(this.currentAccount); }
        catch (Throwable t) { com.yuegchat.app.core.AppLog.e("getFriends", t); }
        int total = friends == null ? 0 : friends.getCount();
        int star = 0;
        try {
            com.yuegchat.app.utils.ChatStore cs = com.yuegchat.app.utils.ChatStore.get(this);
            if (friends != null) {
                int ci = friends.getColumnIndex(DatabaseHelper.COL_FRIEND_ID);
                int pos = friends.getPosition();
                friends.moveToFirst();
                while (!friends.isAfterLast()) {
                    try { if (cs.pinned(friends.getString(ci))) star++; } catch (Throwable ignored) {}
                    friends.moveToNext();
                }
                friends.moveToPosition(pos < 0 ? -1 : pos);
            }
        } catch (Throwable ignored) {}

        if (contactTab == 2) { buildGroupList(); if (friends != null) friends.close(); return; }

        if (contactTab == 1) {
            // 好友 tab：平铺全部
            if (total == 0) { emptyContact(); if (friends != null) friends.close(); return; }
            while (friends != null && friends.moveToNext()) {
                addFriendRow(friends);
            }
            if (friends != null) friends.close();
            return;
        }

        // 分组 tab：特别关心 / 我的好友 两个可折叠分组
        addFoldGroup("特别关心", star + "/1", com.yuegchat.app.core.Icons.COLLECTION,
                contactFoldStar, new View.OnClickListener() {
                    @Override public void onClick(View v) { contactFoldStar = !contactFoldStar; refreshFriendsList(); }
                });
        if (!contactFoldStar && friends != null) {
            int ci = friends.getColumnIndex(DatabaseHelper.COL_FRIEND_ID);
            int pos = friends.getPosition();
            friends.moveToPosition(-1);
            while (friends.moveToNext()) {
                try {
                    if (com.yuegchat.app.utils.ChatStore.get(HomeActivity.this)
                            .pinned(friends.getString(ci))) addFriendRow(friends);
                } catch (Throwable ignored) {}
            }
            friends.moveToPosition(pos);
        }
        addFoldGroup("我的好友", total + "/131", com.yuegchat.app.core.Icons.FRIENDS,
                contactFoldFriends, new View.OnClickListener() {
                    @Override public void onClick(View v) { contactFoldFriends = !contactFoldFriends; refreshFriendsList(); }
                });
        if (!contactFoldFriends) {
            if (total == 0) emptyContact();
            else if (friends != null) {
                friends.moveToPosition(-1);
                while (friends.moveToNext()) addFriendRow(friends);
            }
        }
        if (friends != null) friends.close();
    }

    private void addFoldGroup(String name, String count, String icon, boolean folded,
                              View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(dp(18), dp(14), dp(18), dp(14));
        TextView arrow = com.yuegchat.app.ui.UiKit.text(this, folded ? "▸" : "▾", 13,
                com.yuegchat.app.ui.UiKit.accent(this));
        row.addView(arrow);
        row.addView(com.yuegchat.app.core.Icons.view(this, icon, 18,
                com.yuegchat.app.ui.UiKit.accent(this)));
        TextView tv = com.yuegchat.app.ui.UiKit.text(this, name, 15, UiKit.C_FFFFFF);
        tv.setPadding(dp(10), 0, 0, 0);
        tv.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        row.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView c = com.yuegchat.app.ui.UiKit.text(this, count, 12, UiKit.C_868FB8);
        row.addView(c);
        row.setOnClickListener(click);
        com.yuegchat.app.ui.UiKit.press(row);
        this.contactLayout.addView(row);
    }

    private void addFriendRow(Cursor friends) {
        try {
            String id = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_FRIEND_ID));
            String name = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_USERNAME));
            String sig = friends.getString(friends.getColumnIndex(DatabaseHelper.COL_SIGNATURE));
            if (sig == null || sig.isEmpty()) sig = "这个人很懒，什么都没写";
            // 1.0.53：联系人搜索同时匹配备注；列表展示名与全局显示名门面一致
            String shown = com.yuegchat.app.yec.YecDisplayName.of(this, id, name);
            String note = com.yuegchat.app.yec.YecDisplayName.note(this, id);
            if (contactQuery != null && contactQuery.length() > 0
                    && !(name != null && name.contains(contactQuery))
                    && !(shown != null && shown.contains(contactQuery))
                    && !(note != null && note.contains(contactQuery))
                    && !(id != null && id.contains(contactQuery))) return;
            this.contactLayout.addView(makeContactItem(shown, sig, 0L, id));
        } catch (Throwable ignored) {}
    }

    private void buildGroupList() {
        Cursor groups = null;
        try { groups = com.yuegchat.app.data.DataHub.get(this).groups(); }
        catch (Throwable ignored) {}
        int n = groups == null ? 0 : groups.getCount();
        addFoldGroup("我的群聊", String.valueOf(n), com.yuegchat.app.core.Icons.GROUP,
                false, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        com.yuegchat.app.core.Router.go(HomeActivity.this, "group");
                    }
                });
        if (n == 0) {
            this.contactLayout.addView(com.yuegchat.app.ui.UiKit.empty(this,
                    com.yuegchat.app.core.Icons.GROUP, "暂无群聊", "可在「本地群聊」创建或按群号加入"));
        }
        if (groups != null) groups.close();
    }

    private void emptyContact() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(17);
        l.setPadding(0, dp(48), 0, dp(24));
        TextView tv = com.yuegchat.app.ui.UiKit.text(this, "暂无好友\n快去添加好友吧", 14, UiKit.C_66FFFFFF);
        tv.setGravity(17);
        l.addView(tv);
        TextView b = com.yuegchat.app.ui.UiKit.text(this, "＋ 添加好友", 15, UiKit.C_0A0E17);
        b.setTypeface(null, 1);
        b.setPadding(40, 18, 40, 18);
        b.setBackground(makeGradient());
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                com.yuegchat.app.core.Router.go(HomeActivity.this, "add_friend");
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = 24;
        l.addView(b, lp);
        this.contactLayout.addView(l);
    }

    private void showContactSearch() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setHint("输入好友名或账号");
        et.setTextColor(UiKit.C_FFFFFF);
        et.setHintTextColor(UiKit.C_868FB8);
        et.setBackground(com.yuegchat.app.ui.UiKit.round(UiKit.C_1C2333, 10, this));
        et.setPadding(dp(12), dp(10), dp(12), dp(10));
        com.yuegchat.app.ui.CyberDialog.custom3(this, com.yuegchat.app.core.Icons.SEARCH,
                "搜索联系人", et, "搜索", new Runnable() {
                    @Override public void run() {
                        contactQuery = et.getText().toString().trim();
                        refreshFriendsList();
                    }
                }, "清空", new Runnable() {
                    @Override public void run() { contactQuery = ""; refreshFriendsList(); }
                }, "取消", null);
    }

    /* renamed from: lambda$refreshFriendsList$25$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m77x2a11f509(View view) {
        com.yuegchat.app.core.Router.start(HomeActivity.this, new Intent(this, (Class<?>) AddFriendActivity.class));
    }

    private LinearLayout makeContactItem(final String str, String str2, long j, final String str3) {
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(0);
        linearLayout.setPadding(20, 16, 20, 16);
        linearLayout.setGravity(16);
        linearLayout.setBackgroundColor(UiKit.C_141A26);
        linearLayout.setOnClickListener(new View.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda12
            @Override // android.view.View.OnClickListener
            public final void onClick(View view) {
                HomeActivity.this.m71xaf72ed5b(str3, str, view);
            }
        });
        // 1.0.53：QQ/微信式会话长按菜单（置顶/免打扰/已读/删除）
        linearLayout.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                showConversationMenu(str3, str); return true;
            }
        });
        // 1.0.46：会话/联系人行按「对端账号」取头像，旧版一律渲染 currentAccount，
        // 于是每个会话都顶着自己的头像，对方头像永远不显示。
        int av = com.yuegchat.app.ui.UiKit.dp(this, 48);
        View makeSimpleAvatar = com.yuegchat.app.utils.ProfileStore.avatarView(this, str3, av);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(av, av);
        alp.rightMargin = com.yuegchat.app.ui.UiKit.dp(this, 12);
        alp.gravity = android.view.Gravity.CENTER_VERTICAL;
        makeSimpleAvatar.setLayoutParams(alp);
        linearLayout.addView(makeSimpleAvatar);
        LinearLayout linearLayout2 = new LinearLayout(this);
        linearLayout2.setOrientation(1);
        TextView textView = new TextView(this);
        textView.setText(str);
        textView.setTextColor(-1);
        textView.setTextSize(15.0f);
        textView.setTypeface(null, 1);
        linearLayout2.addView(textView);
        TextView textView2 = new TextView(this);
        textView2.setText(str2);
        textView2.setTextColor(UiKit.C_66FFFFFF);
        textView2.setTextSize(12.0f);
        textView2.setSingleLine(true);
        linearLayout2.addView(textView2);
        linearLayout.addView(linearLayout2, new LinearLayout.LayoutParams(0, -2, 1.0f));
        if (j > 0) {
            com.yuegchat.app.utils.ChatStore cs = com.yuegchat.app.utils.ChatStore.get(this);
            if (cs.pinned(str3)) {
                textView.setText("📌 " + str);
                linearLayout.setBackgroundColor(UiKit.C_1E2838);
            }
            int unread = cs.unread(str3);
            if (unread > 0) {
                TextView badge = new TextView(this);
                badge.setText(unread > 99 ? "99+" : String.valueOf(unread));
                badge.setTextColor(UiKit.C_FFFFFF);
                badge.setTextSize(10.0f);
                badge.setGravity(17);
                badge.setBackground(UiKit.round(UiKit.DANGER, 10, this));
                badge.setPadding(dp(6), dp(2), dp(6), dp(2));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
                blp.rightMargin = dp(6);
                linearLayout.addView(badge, blp);
            }
            TextView textView3 = new TextView(this);
            textView3.setText(formatTime(j) + (cs.muted(str3) ? " 🔕" : ""));
            textView3.setTextColor(UiKit.C_44FFFFFF);
            textView3.setTextSize(11.0f);
            linearLayout.addView(textView3);
        }
        return linearLayout;
    }

    /** 1.0.53：会话长按操作，与「聊天信息页」共用 ChatStore 设置，同源生效 */
    private void showConversationMenu(final String peer, String name) {
        if (peer == null || peer.isEmpty()) return;
        final com.yuegchat.app.utils.ChatStore cs =
                com.yuegchat.app.utils.ChatStore.get(this);
        final String[] items = {
                cs.pinned(peer) ? "取消置顶" : "置顶会话",
                cs.muted(peer) ? "关闭免打扰" : "消息免打扰",
                "标记已读", "删除聊天记录"};
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle(name)
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        if (w == 0) { cs.setPinned(peer, !cs.pinned(peer)); UiKit.toast(HomeActivity.this, "已更新置顶"); }
                        else if (w == 1) { cs.setMuted(peer, !cs.muted(peer)); UiKit.toast(HomeActivity.this, "已更新免打扰"); }
                        else if (w == 2) { cs.clearUnread(peer); UiKit.toast(HomeActivity.this, "已标记已读"); }
                        else if (w == 3) {
                            com.yuegchat.app.data.DataHub.get(HomeActivity.this).clearChat(peer);
                            UiKit.toast(HomeActivity.this, "已删除本机聊天记录");
                        }
                        refreshChatList();
                    }
                }).setNegativeButton("取消", null).show();
    }

    /* renamed from: lambda$makeContactItem$26$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m71xaf72ed5b(String str, String str2, View view) {
        Intent intent = new Intent(this, (Class<?>) ChatActivity.class);
        intent.putExtra(DatabaseHelper.COL_FRIEND_ID, str);
        intent.putExtra(DatabaseHelper.COL_FRIEND_NAME, str2);
        com.yuegchat.app.core.Router.start(HomeActivity.this, intent);
    }

    private TextView makeActionBtn(String str, String str2, int i) {
        TextView textView = new TextView(this);
        textView.setText(str + " " + str2);
        textView.setTextColor(i);
        textView.setTextSize(12.0f);
        textView.setPadding(dp(6), dp(4), dp(6), dp(4));
        return textView;
    }

    private void showCommentDialog(final long j) {
        final DatabaseHelper databaseHelper = DatabaseHelper.getInstance(this);
        LinearLayout linearLayout = new LinearLayout(this);
        linearLayout.setOrientation(1);
        linearLayout.setPadding(dp(10), dp(10), dp(10), dp(10));
        Cursor comments = databaseHelper.getComments(j);
        while (comments != null && comments.moveToNext()) {
            String string = comments.getString(comments.getColumnIndex(DatabaseHelper.COL_USERNAME));
            String string2 = comments.getString(comments.getColumnIndex("content"));
            TextView textView = new TextView(this);
            textView.setText(string + ": " + string2);
            textView.setTextColor(UiKit.C_E6F7FA);
            textView.setTextSize(13.0f);
            textView.setPadding(0, 0, 0, dp(6));
            linearLayout.addView(textView);
        }
        comments.close();
        final EditText editText = new EditText(this);
        editText.setHint("写评论...");
        editText.setHintTextColor(Color.parseColor(GRAY_SUB));
        editText.setTextColor(-1);
        editText.setSingleLine(true);
        linearLayout.addView(editText);
        new com.yuegchat.app.ui.CyberBuilder(this).setTitle("💬 评论").setView(linearLayout).setPositiveButton("发送", new DialogInterface.OnClickListener() { // from class: com.yuegchat.app.activities.HomeActivity$$ExternalSyntheticLambda0
            @Override // android.content.DialogInterface.OnClickListener
            public final void onClick(DialogInterface dialogInterface, int i) {
                HomeActivity.this.m80x9683a3f(editText, databaseHelper, j, dialogInterface, i);
            }
        }).setNegativeButton("关闭", (DialogInterface.OnClickListener) null).show();
    }

    /* renamed from: lambda$showCommentDialog$27$com-yuegchat-app-activities-HomeActivity, reason: not valid java name */
    public /* synthetic */ void m80x9683a3f(EditText editText, DatabaseHelper databaseHelper, long j, DialogInterface dialogInterface, int i) {
        String trim = editText.getText().toString().trim();
        if (trim.isEmpty()) {
            return;
        }
        databaseHelper.addComment(j, this.currentAccount, trim);
        refreshCommunity();
    }

    private View makeSimpleAvatar(int i) { return makeSimpleAvatar(i, this.currentAccount); }

    private View makeSimpleAvatar(int i, String account) {
        return com.yuegchat.app.utils.ProfileStore.avatarView(this,
                account == null || account.isEmpty() ? this.currentAccount : account, i);
    }

    private TextView makeEmptyView(String str) {
        TextView textView = new TextView(this);
        textView.setText("◇  " + str.replace("\n", "\n      "));
        textView.setTextColor(UiKit.C_B3FFFFFF);
        textView.setTextSize(14.0f);
        textView.setGravity(17);
        textView.setLineSpacing(UiKit.dp(this, 4), 1.0f);
        textView.setPadding(UiKit.dp(this, 24), 80, UiKit.dp(this, 24), 0);
        return textView;
    }

    private Drawable makeGradient() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColors(new int[]{UiKit.C_00E5FF, UiKit.C_7C4DFF});
        gradientDrawable.setOrientation(GradientDrawable.Orientation.LEFT_RIGHT);
        gradientDrawable.setCornerRadius(28.0f);
        return gradientDrawable;
    }

    private Drawable makeCardBg() {
        GradientDrawable gradientDrawable = new GradientDrawable();
        gradientDrawable.setColor(UiKit.C_1C2333);
        gradientDrawable.setCornerRadius(16.0f);
        gradientDrawable.setStroke(1, UiKit.C_2200E5FF);
        return gradientDrawable;
    }

    private String formatTime(long j) {
        long currentTimeMillis = System.currentTimeMillis() - j;
        if (currentTimeMillis < 60000) {
            return "刚刚";
        }
        if (currentTimeMillis < 3600000) {
            return (currentTimeMillis / 60000) + "分钟前";
        }
        if (currentTimeMillis < 86400000) {
            return (currentTimeMillis / 3600000) + "小时前";
        }
        if (currentTimeMillis < 604800000) {
            return (currentTimeMillis / 86400000) + "天前";
        }
        return new SimpleDateFormat("MM/dd", Locale.getDefault()).format(new Date(j));
    }

    private int dp(int i) {
        return (int) (i * getResources().getDisplayMetrics().density);
    }
}
