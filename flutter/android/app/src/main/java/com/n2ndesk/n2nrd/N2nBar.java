package com.n2ndesk.n2nrd;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.RippleDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * n2nrustdesk 底部导航栏（叠加在 RustDesk 原底栏之上）：
 *   [ 连接 ] [ 共享屏幕 ] [ N2N ] [ 设置 ]
 * - RustDesk 原底栏为 4 个等分项（连接 / 聊天 / 共享屏幕 / 设置），本栏用同样坐标覆盖，
 *   其中「聊天」被替换为「N2N」；点击其它三个按钮时向下方 Flutter 视图派发同坐标触摸事件。
 * - 点击「N2N」不跳转二级页面，而是把 N2nPage 内嵌显示在 Flutter 视图之上（底栏保持可见）。
 * - 进入远程会话（RustDesk 切沉浸全屏）时自动隐藏底栏，退出后恢复。
 */
public final class N2nBar {
    private static final String BAR_TAG = "n2ndesk_bar";
    private static final String PAGE_TAG = "n2ndesk_page";
    private static final String[] LABELS = {"连接", "共享屏幕", "N2N", "设置"};
    private static final int ACCENT = 0xFF0071FF;

    private static WeakReference<Activity> sHost;
    private static LinearLayout sBar;
    private static LinearLayout sRow;
    private static N2nPage sPage;
    private static boolean sHostResumed = false;
    private static boolean sPendingAuth = false;
    private static boolean sSawPause = false;
    private static int sInset = -1;
    private static int sTopInset = -1;
    private static int sSelected = 0;
    private static int sGray = 0xFF949494;
    private static int sBarBg = 0xFFFFFFFF;
    private static boolean sDark = false;
    private static View sDivider;
    private static TextView sTitlePatch;
    private static long sLastThemeCheck = 0L;
    private static long sLastImmersiveAt = 0L;
    private static final long REVEAL_DELAY_MS = 4000L;
    private static final int POLL_MS = 400;
    private static final IconView[] sIcons = new IconView[4];
    private static final TextView[] sTexts = new TextView[4];

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private N2nBar() {
    }

    /** 在 RustDesk 主界面恢复时调用（幂等）。 */
    public static void attach(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            ViewGroup content = (ViewGroup) activity.findViewById(android.R.id.content);
            if (content == null) {
                return;
            }
            sHost = new WeakReference<>(activity);
            sHostResumed = true;
            if (content.findViewWithTag(BAR_TAG) == null) {
                buildBar(activity, content);
            }
            handleOpenExtra(activity);
        } catch (Throwable ignored) {
        }
    }

    /** 主界面进入后台（被系统 VPN 授权对话框等盖住）时调用。 */
    public static void onHostPaused(Activity activity) {
        if (activity != null
                && "com.carriez.rustdesk_lan.MainActivity".equals(activity.getClass().getName())) {
            sHostResumed = false;
            if (sPendingAuth) {
                sSawPause = true;
            }
        }
    }

    /** N2nPage 请求发起系统 VPN 授权（结果在主界面恢复后由轮询器处理）。 */
    public static void requestVpnAuth(Activity activity) {
        try {
            Intent prep = VpnService.prepare(activity);
            if (prep == null) {
                N2nConfig cfg = N2nConfig.load(activity);
                cfg.normalize();
                N2nVpn.start(activity, cfg);
                return;
            }
            sPendingAuth = true;
            sSawPause = false;
            activity.startActivityForResult(prep, 1001);
        } catch (Throwable t) {
            sPendingAuth = false;
            if (sPage != null) {
                sPage.refreshStatus();
                sPage.toastMsg("无法发起 VPN 授权");
            }
        }
    }

    private static void buildBar(Activity activity, ViewGroup content) {
        final Context ctx = activity;
        sDark = N2nPage.isDarkTheme(ctx);
        sBarBg = sDark ? 0xFF1B1B1B : 0xFFFFFFFF;
        sGray = sDark ? 0xFF8E8E93 : 0xFF949494;
        final int barH = dp(ctx, 56);

        // N2N 页面（内嵌视图，位于 Flutter 视图之上、底栏之下）
        sPage = new N2nPage(activity);
        sPage.setTag(PAGE_TAG);
        sPage.setVisibility(View.GONE);
        content.addView(sPage, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        sSelected = 0;
        sInset = -1;
        sTopInset = -1;

        // 覆盖 Flutter AppBar 的标题文字（RustDesk 由 Rust 内核写死，这里用同色标题块将其替换为 N2NDesk）
        sTitlePatch = new TextView(ctx);
        sTitlePatch.setText("N2NDesk");
        sTitlePatch.setTextColor(0xFFFFFFFF);
        sTitlePatch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        sTitlePatch.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                android.graphics.Typeface.NORMAL));
        sTitlePatch.setGravity(Gravity.CENTER);
        sTitlePatch.setPadding(dp(ctx, 18), 0, dp(ctx, 18), 0);
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(ctx, 56), Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        content.addView(sTitlePatch, plp);

        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setTag(BAR_TAG);
        root.setBackgroundColor(sBarBg);
        root.setClickable(true);

        View divider = new View(ctx);
        divider.setBackgroundColor(sDark ? 0xFF2A2A2A : 0xFFE3E3E8);
        sDivider = divider;
        root.addView(divider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(ctx, 0.5f))));

        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, 0);
        root.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, barH));
        sRow = row;

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(ctx);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setLayoutParams(new LinearLayout.LayoutParams(0, barH, 1f));
            item.setClickable(true);
            if (Build.VERSION.SDK_INT >= 21) {
                item.setBackground(new RippleDrawable(
                        ColorStateList.valueOf(sDark ? 0x22FFFFFF : 0x14000000), null, null));
            }
            IconView icon = new IconView(ctx, i);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(ctx, 25), dp(ctx, 25));
            ilp.topMargin = dp(ctx, 8);
            item.addView(icon, ilp);
            TextView tv = new TextView(ctx);
            tv.setText(LABELS[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
            tv.setGravity(Gravity.CENTER);
            tv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(ctx, 3);
            item.addView(tv, tlp);
            item.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onTabClick(idx);
                }
            });
            row.addView(item);
            sIcons[i] = icon;
            sTexts[i] = tv;
        }

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        content.addView(root, lp);
        sBar = root;
        sLastImmersiveAt = 0L;
        applyBarTheme(sDark);
        MAIN.removeCallbacks(sPoll);
        MAIN.post(sPoll);
    }

    /** 按主题刷新底栏与标题块配色（明亮 / 暗黑）。 */
    private static void applyBarTheme(boolean dark) {
        sDark = dark;
        sBarBg = dark ? 0xFF1B1B1B : 0xFFFFFFFF;
        sGray = dark ? 0xFF8E8E93 : 0xFF949494;
        if (sBar != null) {
            sBar.setBackgroundColor(sBarBg);
        }
        if (sDivider != null) {
            sDivider.setBackgroundColor(dark ? 0xFF2A2A2A : 0xFFE3E3E8);
        }
        if (sTitlePatch != null) {
            sTitlePatch.setBackgroundColor(dark ? 0xFF121212 : 0xFF2196F3);
        }
        updateSelection();
        for (IconView iv : sIcons) {
            if (iv != null) {
                iv.invalidate();
            }
        }
    }

    private static void handleOpenExtra(Activity activity) {
        try {
            Intent it = activity.getIntent();
            if (it != null && it.getBooleanExtra("open_n2n", false)) {
                it.removeExtra("open_n2n");
                showN2nPage();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void showN2nPage() {
        if (sPage == null) {
            return;
        }
        sPage.setVisibility(View.VISIBLE);
        sSelected = 2;
        updateSelection();
        if (sTitlePatch != null) {
            sTitlePatch.setVisibility(View.GONE);
        }
        sPage.onShown();
    }

    private static void onTabClick(int idx) {
        Activity a = sHost == null ? null : sHost.get();
        if (a == null) {
            return;
        }
        if (idx == 2) {
            showN2nPage();
            return;
        }
        if (sPage != null && sPage.getVisibility() == View.VISIBLE) {
            sPage.setVisibility(View.GONE);
            if (sTitlePatch != null) {
                sTitlePatch.setVisibility(View.VISIBLE);
            }
        }
        sSelected = idx;
        updateSelection();
        // 对应 RustDesk 原底栏的 tab 下标：0=连接, 2=共享屏幕, 3=设置（1=聊天，已被 N2N 取代）
        int flutterIndex = idx == 0 ? 0 : (idx == 1 ? 2 : 3);
        forwardTap(a, flutterIndex);
    }

    private static void forwardTap(Activity a, int flutterIndex) {
        View fv = findFlutterView(a);
        if (fv == null) {
            return;
        }
        int w = fv.getWidth();
        int h = fv.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        int inset = navInset(a);
        final float x = w * (2 * flutterIndex + 1) / 8f;
        final float y = h - inset - dp(a, 28);
        final View target = fv;
        final long t0 = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(t0, t0, MotionEvent.ACTION_DOWN, x, y, 0);
        down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        target.dispatchTouchEvent(down);
        down.recycle();
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                long t1 = SystemClock.uptimeMillis();
                MotionEvent up = MotionEvent.obtain(t0, t1, MotionEvent.ACTION_UP, x, y, 0);
                up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                target.dispatchTouchEvent(up);
                up.recycle();
            }
        }, 70);
    }

    /**
     * 查找承载 Flutter 界面的视图。
     * 注意：RustDesk 发布版经过 R8 混淆，FlutterView 的类名已不是 FlutterView（如 o2.C），
     * 因此不能按类名查找：取 content 中除本底栏 / N2N 页面外的第一个子视图（即 Flutter 视图），
     * 若未找到则退化为查找任意 SurfaceView 子类（FlutterView 继承自 SurfaceView）。
     */
    private static View findFlutterView(Activity a) {
        ViewGroup content = (ViewGroup) a.findViewById(android.R.id.content);
        if (content == null) {
            return null;
        }
        for (int i = 0; i < content.getChildCount(); i++) {
            View c = content.getChildAt(i);
            if (c == null || BAR_TAG.equals(c.getTag()) || PAGE_TAG.equals(c.getTag())) {
                continue;
            }
            return c;
        }
        return findSurfaceView(content);
    }

    private static View findSurfaceView(View v) {
        if (v == null) {
            return null;
        }
        if (v instanceof android.view.SurfaceView) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = findSurfaceView(g.getChildAt(i));
                if (r != null) {
                    return r;
                }
            }
        }
        return null;
    }

    private static void updateSelection() {
        for (int i = 0; i < 4; i++) {
            int c = i == sSelected ? ACCENT : sGray;
            if (sIcons[i] != null) {
                sIcons[i].setColor(c);
            }
            if (sTexts[i] != null) {
                sTexts[i].setTextColor(c);
            }
        }
    }

    /** 远程会话时 RustDesk 会隐藏系统栏（沉浸式），此时隐藏本底栏；退出后延迟恢复。 */
    private static boolean isImmersive(Activity a) {
        if (Build.VERSION.SDK_INT < 30) {
            return false;
        }
        try {
            WindowInsets wi = a.getWindow().getDecorView().getRootWindowInsets();
            if (wi == null) {
                return false;
            }
            int top = wi.getInsets(WindowInsets.Type.statusBars()).top;
            int bottom = wi.getInsets(WindowInsets.Type.navigationBars()).bottom;
            return top == 0 && bottom == 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static final Runnable sPoll = new Runnable() {
        @Override
        public void run() {
            Activity a = sHost == null ? null : sHost.get();
            if (a == null || sBar == null || a.isFinishing() || a.isDestroyed()) {
                return;
            }
            boolean immersive = isImmersive(a);
            long now = SystemClock.uptimeMillis();
            if (immersive) {
                sLastImmersiveAt = now;
            }
            int want = (immersive || (now - sLastImmersiveAt) < REVEAL_DELAY_MS)
                    ? View.GONE : View.VISIBLE;
            if (sBar.getVisibility() != want) {
                sBar.setVisibility(want);
            }
            // 跟随软件主题（明亮 / 暗黑 / 跟随系统），实时刷新底栏与标题块配色
            if (now - sLastThemeCheck > 600) {
                sLastThemeCheck = now;
                boolean d = N2nPage.isDarkTheme(a);
                if (d != sDark) {
                    applyBarTheme(d);
                }
            }
            // 标题块：底栏可见且不在 N2N 页时显示
            if (sTitlePatch != null) {
                boolean showTitle = want == View.VISIBLE
                        && (sPage == null || sPage.getVisibility() != View.VISIBLE);
                int tv = showTitle ? View.VISIBLE : View.GONE;
                if (sTitlePatch.getVisibility() != tv) {
                    sTitlePatch.setVisibility(tv);
                }
            }
            // 校正底栏/页面与系统栏的边距
            try {
                int inset = navInset(a);
                if (inset != sInset && sRow != null) {
                    sInset = inset;
                    sRow.setPadding(0, 0, 0, inset);
                    ViewGroup.LayoutParams lp = sRow.getLayoutParams();
                    if (lp != null) {
                        lp.height = dp(a, 56) + inset;
                        sRow.setLayoutParams(lp);
                    }
                }
                int topInset = topInset(a);
                if (sTitlePatch != null && topInset != sTopInset) {
                    FrameLayout.LayoutParams plp = (FrameLayout.LayoutParams) sTitlePatch.getLayoutParams();
                    if (plp != null && plp.topMargin != topInset) {
                        plp.topMargin = topInset;
                        sTitlePatch.setLayoutParams(plp);
                    }
                }
                if (sPage != null && (topInset != sTopInset || inset != sInset)) {
                    sTopInset = topInset;
                    sPage.setInsets(topInset, (sInset < 0 ? 0 : sInset) + dp(a, 56));
                }
            } catch (Throwable ignored) {
            }
            // VPN 授权返回处理：系统对话框关闭、主界面恢复后判断是否已同意
            try {
                if (sPendingAuth && sSawPause && sHostResumed) {
                    sPendingAuth = false;
                    sSawPause = false;
                    if (VpnService.prepare(a) == null) {
                        N2nConfig cfg = N2nConfig.load(a);
                        cfg.normalize();
                        N2nVpn.start(a, cfg);
                    } else if (sPage != null) {
                        sPage.toastMsg("未授权 VPN，无法开启 N2N");
                    }
                    if (sPage != null) {
                        sPage.refreshStatus();
                    }
                }
            } catch (Throwable ignored) {
            }
            if (sPage != null) {
                sPage.onTick();
            }
            if (sIcons[2] != null) {
                sIcons[2].invalidate();
            }
            MAIN.postDelayed(this, POLL_MS);
        }
    };

    static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static int navInset(Activity a) {
        if (Build.VERSION.SDK_INT < 30) {
            return 0;
        }
        try {
            View decor = a.getWindow().getDecorView();
            WindowInsets wi = decor.getRootWindowInsets();
            if (wi == null) {
                return 0;
            }
            int nb = wi.getInsets(WindowInsets.Type.navigationBars()).bottom;
            if (nb <= 0) {
                return 0;
            }
            View content = a.findViewById(android.R.id.content);
            if (content == null) {
                return nb;
            }
            // 非 edge-to-edge（Android 14 及以下默认）时 content 底部已被导航栏顶起，
            // 差值为导航栏高度，此时底栏不需要再额外留出导航栏内边距；
            // Android 15+ 强制 edge-to-edge 时差值 0，需要留出内边距与 Flutter 底栏对齐。
            int[] cLoc = new int[2];
            int[] dLoc = new int[2];
            content.getLocationOnScreen(cLoc);
            decor.getLocationOnScreen(dLoc);
            int relBottom = (cLoc[1] - dLoc[1]) + content.getHeight();
            int gap = decor.getHeight() - relBottom;
            int eff = nb - Math.max(0, gap);
            return Math.max(0, eff);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static int topInset(Activity a) {
        if (Build.VERSION.SDK_INT < 30) {
            return 0;
        }
        try {
            View decor = a.getWindow().getDecorView();
            WindowInsets wi = decor.getRootWindowInsets();
            if (wi == null) {
                return 0;
            }
            int top = wi.getInsets(WindowInsets.Type.statusBars()).top;
            if (top <= 0) {
                return 0;
            }
            View content = a.findViewById(android.R.id.content);
            if (content == null) {
                return top;
            }
            int[] cLoc = new int[2];
            int[] dLoc = new int[2];
            content.getLocationOnScreen(cLoc);
            decor.getLocationOnScreen(dLoc);
            int gap = cLoc[1] - dLoc[1];
            return Math.max(0, top - Math.max(0, gap));
        } catch (Throwable t) {
            return 0;
        }
    }

    /**
     * 线性图标：0=连接(显示器+指针) 1=共享屏幕(手机+上箭头) 2=N2N(三点组网，已连接时右上角蓝点) 3=设置(滑杆)
     */
    static final class IconView extends View {
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color = 0xFF949494;

        IconView(Context c, int kind) {
            super(c);
            this.kind = kind;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(color);
        }

        void setColor(int c) {
            if (color != c) {
                color = c;
                paint.setColor(c);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) {
                return;
            }
            float k = s / 24f;
            float sw = 1.9f * k;
            paint.setStrokeWidth(sw);
            paint.setStyle(Paint.Style.STROKE);
            cv.save();
            cv.scale(getWidth() / s, getHeight() / s);
            int bg = sBarBg;
            switch (kind) {
                case 0: { // 显示器 + 鼠标指针
                    RectF r = new RectF(2.4f * k, 4.6f * k, 21.6f * k, 17.2f * k);
                    cv.drawRoundRect(r, 2.4f * k, 2.4f * k, paint);
                    cv.drawLine(12f * k, 17.2f * k, 12f * k, 20.2f * k, paint);
                    cv.drawLine(8.2f * k, 20.2f * k, 15.8f * k, 20.2f * k, paint);
                    Path p = new Path();
                    p.moveTo(10.2f * k, 7.6f * k);
                    p.lineTo(15.6f * k, 11.4f * k);
                    p.lineTo(12.9f * k, 11.9f * k);
                    p.lineTo(14.4f * k, 14.2f * k);
                    p.lineTo(12.9f * k, 15.1f * k);
                    p.lineTo(11.4f * k, 12.8f * k);
                    p.lineTo(9.6f * k, 14.4f * k);
                    p.close();
                    Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
                    f.setStyle(Paint.Style.FILL);
                    f.setColor(color);
                    cv.drawPath(p, f);
                    break;
                }
                case 1: { // 手机 + 上箭头（共享屏幕）
                    RectF r = new RectF(7.4f * k, 2.8f * k, 16.6f * k, 21.2f * k);
                    cv.drawRoundRect(r, 2.4f * k, 2.4f * k, paint);
                    cv.drawLine(12f * k, 15.2f * k, 12f * k, 9.2f * k, paint);
                    Path p = new Path();
                    p.moveTo(9.6f * k, 11.4f * k);
                    p.lineTo(12f * k, 9.0f * k);
                    p.lineTo(14.4f * k, 11.4f * k);
                    cv.drawPath(p, paint);
                    break;
                }
                case 2: { // N2N：三点组网
                    float topX = 12f * k, topY = 5.6f * k;
                    float lx = 5.6f * k, ly = 17.6f * k;
                    float rx = 18.4f * k, ry = 17.6f * k;
                    float r = 2.7f * k;
                    cv.drawLine(topX, topY, lx, ly, paint);
                    cv.drawLine(topX, topY, rx, ry, paint);
                    cv.drawLine(lx, ly, rx, ry, paint);
                    Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                    fill.setStyle(Paint.Style.FILL);
                    fill.setColor(bg);
                    cv.drawCircle(topX, topY, r, fill);
                    cv.drawCircle(lx, ly, r, fill);
                    cv.drawCircle(rx, ry, r, fill);
                    cv.drawCircle(topX, topY, r, paint);
                    cv.drawCircle(lx, ly, r, paint);
                    cv.drawCircle(rx, ry, r, paint);
                    if ("CONNECTED".equals(N2nVpn.status())) {
                        Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
                        dot.setStyle(Paint.Style.FILL);
                        dot.setColor(bg);
                        cv.drawCircle(19.6f * k, 4.4f * k, 3.1f * k, dot);
                        dot.setColor(ACCENT);
                        cv.drawCircle(19.6f * k, 4.4f * k, 2.1f * k, dot);
                    }
                    break;
                }
                default: { // 设置：三滑杆
                    float x0 = 3.4f * k, x1 = 20.6f * k;
                    float y0 = 6.6f * k, y1 = 12f * k, y2 = 17.4f * k;
                    cv.drawLine(x0, y0, x1, y0, paint);
                    cv.drawLine(x0, y1, x1, y1, paint);
                    cv.drawLine(x0, y2, x1, y2, paint);
                    float r = 2.3f * k;
                    Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
                    fill.setStyle(Paint.Style.FILL);
                    fill.setColor(bg);
                    cv.drawCircle(9.2f * k, y0, r, fill);
                    cv.drawCircle(15.2f * k, y1, r, fill);
                    cv.drawCircle(8.2f * k, y2, r, fill);
                    cv.drawCircle(9.2f * k, y0, r, paint);
                    cv.drawCircle(15.2f * k, y1, r, paint);
                    cv.drawCircle(8.2f * k, y2, r, paint);
                    break;
                }
            }
            cv.restore();
        }
    }
}
