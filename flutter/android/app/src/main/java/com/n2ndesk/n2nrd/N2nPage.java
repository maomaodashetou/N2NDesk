package com.n2ndesk.n2nrd;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.VpnService;
import android.os.Build;
import android.os.SystemClock;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.PasswordTransformationMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 内嵌在 RustDesk 主界面里的 N2N 设置页（不跳转二级页面，底栏保持可见）。
 * 界面风格对齐 RustDesk 设置页：AppBar（浅色 #2196F3 / 暗色 #121212）、
 * 背景（#F0F0F0 / #1B1B1B）、分组小标题（#0B57D0 / #D3E3FD）、带前置图标的设置行（无分割线）、
 * 同款开关与文案颜色；支持 明亮 / 暗黑 / 跟随系统（读取软件内「显示设置」所保存的主题选项）。
 */
public class N2nPage extends LinearLayout {
    // 浅色调色板
    private static final int L_TOOLBAR = 0xFF2196F3;
    private static final int L_BG = 0xFFF0F0F0;
    private static final int L_TEXT = 0xFF212121;
    private static final int L_SECTION = 0xFF0B57D0;
    private static final int L_LINK = 0xFF0071FF;
    private static final int L_ICON = 0xFF5F6368;
    // 暗色调色板
    private static final int D_TOOLBAR = 0xFF121212;
    private static final int D_BG = 0xFF1B1B1B;
    private static final int D_TEXT = 0xFFF0F0F0;
    private static final int D_SECTION = 0xFFD3E3FD;
    private static final int D_LINK = 0xFF8AB4F8;
    private static final int D_ICON = 0xFFBDBDBD;
    private static final int C_ACCENT = 0xFF0071FF;
    private static final int C_DOT_OFF = 0xFF9E9E9E;
    private static final int C_DOT_OK = 0xFF34C759;
    private static final int C_DOT_WARN = 0xFFFF9F0A;
    private static final int C_DOT_ERR = 0xFFE53935;

    private static final String ACTION_STATUS = "com.n2ndesk.n2nrd.N2N_STATUS";
    private static final String[] ENC_MODES = {"Twofish", "AES-CBC", "ChaCha20", "Speck-CTR"};

    private final Activity act;
    private final FrameLayout toolbar;
    private final TextView tvTitle;
    private final ScrollView sv;
    private final LinearLayout content;

    private EditText etSupernode, etCommunity, etKey, etIp, etNetmask, etMtu, etBackup, etMac;
    private ToggleView swHeader, swRun;
    private TextView tvStatus, tvConnectAddr, tvShowKey, tvEncValue;
    private View dotView;
    private String encMode = "Twofish";
    private boolean dark = false;

    private final List<TextView> rowLabels = new ArrayList<>();
    private final List<RowIcon> rowIcons = new ArrayList<>();
    private final List<TextView> sectionTitles = new ArrayList<>();
    private final List<EditText> editTexts = new ArrayList<>();

    private boolean binding = false;
    private int lastTop = -1, lastBottom = -1;
    private String lastRefreshed = "";
    private boolean receiverRegistered = false;

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshStatus();
        }
    };

    public N2nPage(Activity activity) {
        super(activity);
        this.act = activity;
        setOrientation(VERTICAL);

        // 顶部标题栏（与 RustDesk AppBar 一致：浅色 #2196F3 / 暗色 #121212）
        toolbar = new FrameLayout(act);
        tvTitle = new TextView(act);
        tvTitle.setText("N2N");
        tvTitle.setTextColor(0xFFFFFFFF);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tvTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tvTitle.setGravity(Gravity.CENTER);
        toolbar.addView(tvTitle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56), Gravity.CENTER));
        addView(toolbar, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));

        sv = new ScrollView(act);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        addView(sv, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        content = new LinearLayout(act);
        content.setOrientation(VERTICAL);
        sv.addView(content, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildContent();
        bindFields(N2nConfig.load(act));
        applyTheme(isDarkTheme(act));
        refreshStatus();
    }

    // ---------------- 主题（明亮 / 暗黑 / 跟随系统） ----------------

    /**
     * 读取 RustDesk 保存的主题选项（N2NDesk_local.toml [options] theme）：
     * "light"=明亮，"dark"=暗黑，其余(空/system)=跟随系统。
     */
    static boolean isDarkTheme(Context c) {
        String pref = readThemePref(c);
        if ("dark".equals(pref)) {
            return true;
        }
        if ("light".equals(pref)) {
            return false;
        }
        return (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    private static String readThemePref(Context c) {
        try {
            File f = new File(c.getDir("flutter", Context.MODE_PRIVATE), "N2NDesk_local.toml");
            if (!f.exists()) {
                return "";
            }
            byte[] buf = new byte[(int) Math.min(f.length(), 64 * 1024)];
            FileInputStream in = new FileInputStream(f);
            int n = in.read(buf);
            in.close();
            String s = new String(buf, 0, Math.max(n, 0), "UTF-8");
            int opt = s.indexOf("[options]");
            if (opt >= 0) {
                int end = s.indexOf("\n[", opt + 5);
                String sec = end > 0 ? s.substring(opt, end) : s.substring(opt);
                for (String line : sec.split("\r?\n")) {
                    String t = line.trim();
                    if (t.startsWith("\"theme\"") || t.startsWith("theme") && t.contains("=")) {
                        int eq = t.indexOf('=');
                        if (eq > 0) {
                            String key = t.substring(0, eq).trim().replace("\"", "");
                            if ("theme".equals(key)) {
                                return t.substring(eq + 1).trim().replace("\"", "").replace("'", "");
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private void applyTheme(boolean wantDark) {
        dark = wantDark;
        toolbar.setBackgroundColor(dark ? D_TOOLBAR : L_TOOLBAR);
        setBackgroundColor(dark ? D_BG : L_BG);
        sv.setBackgroundColor(dark ? D_BG : L_BG);
        int textColor = dark ? D_TEXT : L_TEXT;
        int sectionColor = dark ? D_SECTION : L_SECTION;
        int linkColor = dark ? D_LINK : L_LINK;
        int iconColor = dark ? D_ICON : L_ICON;
        tvStatus.setTextColor(textColor);
        tvConnectAddr.setTextColor(linkColor);
        tvShowKey.setTextColor(linkColor);
        tvEncValue.setTextColor(linkColor);
        for (TextView tv : rowLabels) {
            tv.setTextColor(textColor);
        }
        for (TextView tv : sectionTitles) {
            tv.setTextColor(sectionColor);
        }
        for (EditText et : editTexts) {
            et.setTextColor(textColor);
        }
        for (RowIcon ic : rowIcons) {
            ic.setColor(iconColor);
        }
        swRun.setDark(dark);
        swHeader.setDark(dark);
    }

    // ---------------- 生命周期（由 N2nBar 调用） ----------------

    void onShown() {
        boolean d = isDarkTheme(act);
        if (d != dark) {
            applyTheme(d);
        }
        refreshStatus();
    }

    private long lastThemeCheck = 0;

    void onTick() {
        if (getVisibility() != VISIBLE) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - lastThemeCheck > 800) {
            lastThemeCheck = now;
            boolean d = isDarkTheme(act);
            if (d != dark) {
                applyTheme(d);
            }
        }
        String s = N2nVpn.status();
        if (!s.equals(lastRefreshed)) {
            refreshStatus();
        }
    }

    void setInsets(int topInset, int bottomInset) {
        if (topInset == lastTop && bottomInset == lastBottom) {
            return;
        }
        lastTop = topInset;
        lastBottom = bottomInset;
        toolbar.setPadding(0, topInset, 0, 0);
        LayoutParams lp = (LayoutParams) toolbar.getLayoutParams();
        lp.height = topInset + dp(56);
        toolbar.setLayoutParams(lp);
        content.setPadding(0, 0, 0, bottomInset + dp(12));
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter(ACTION_STATUS);
            if (Build.VERSION.SDK_INT >= 33) {
                act.registerReceiver(statusReceiver, f, Context.RECEIVER_NOT_EXPORTED);
            } else {
                act.registerReceiver(statusReceiver, f);
            }
            receiverRegistered = true;
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (receiverRegistered) {
            try {
                act.unregisterReceiver(statusReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
    }

    void toastMsg(String s) {
        Toast.makeText(act, s, Toast.LENGTH_SHORT).show();
    }

    // ---------------- 界面构建 ----------------

    private void buildContent() {
        // 状态行：圆点 + 状态文字 + 开关
        LinearLayout statusRow = new LinearLayout(act);
        statusRow.setOrientation(HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setMinimumHeight(dp(56));
        statusRow.setPadding(dp(16), 0, dp(16), 0);
        dotView = new View(act);
        statusRow.addView(dotView, new LinearLayout.LayoutParams(dp(10), dp(10)));
        tvStatus = new TextView(act);
        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        tvStatus.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        stLp.leftMargin = dp(14);
        statusRow.addView(tvStatus, stLp);
        swRun = new ToggleView(act);
        swRun.setOnToggleListener(new ToggleView.OnToggleListener() {
            @Override
            public void onToggle(boolean checked) {
                if (checked) {
                    attemptStart();
                } else {
                    N2nVpn.stop(act);
                    refreshStatus();
                }
            }
        });
        statusRow.addView(swRun, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(statusRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 直连地址（连接后显示，可点击复制）
        tvConnectAddr = new TextView(act);
        tvConnectAddr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tvConnectAddr.setPadding(dp(40), 0, dp(16), dp(10));
        tvConnectAddr.setVisibility(View.GONE);
        tvConnectAddr.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                copyAddress();
            }
        });
        content.addView(tvConnectAddr, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        addSection("基本设置");
        etSupernode = addEditRow("超级节点", RowIcon.GLOBE,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, null);
        etCommunity = addEditRow("社区名称", RowIcon.GROUP,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, null);
        // 加密密钥行（右侧带 显示/隐藏）
        etKey = new EditText(act);
        styleEdit(etKey, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        etKey.setTransformationMethod(PasswordTransformationMethod.getInstance());
        tvShowKey = new TextView(act);
        tvShowKey.setText("显示");
        tvShowKey.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvShowKey.setPadding(dp(10), dp(10), 0, dp(10));
        tvShowKey.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean hidden = etKey.getTransformationMethod() != null;
                if (hidden) {
                    etKey.setTransformationMethod(null);
                    tvShowKey.setText("隐藏");
                } else {
                    etKey.setTransformationMethod(PasswordTransformationMethod.getInstance());
                    tvShowKey.setText("显示");
                }
                etKey.setSelection(etKey.getText().length());
            }
        });
        addRowWithViews("加密密钥", RowIcon.LOCK, etKey, tvShowKey);
        etIp = addEditRow("本机虚拟 IP", RowIcon.PIN,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, null);
        etNetmask = addEditRow("子网掩码", RowIcon.NET,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, null);
        etMtu = addEditRow("MTU", RowIcon.RULER, InputType.TYPE_CLASS_NUMBER, null);

        addSection("高级设置");
        // 加密方式（点击弹出单选列表）
        tvEncValue = new TextView(act);
        tvEncValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        tvEncValue.setPadding(dp(10), dp(10), 0, dp(10));
        tvEncValue.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                showEncDialog();
            }
        });
        addRowWithViews("加密方式", RowIcon.SHIELD, null, tvEncValue);
        // 头部加密开关
        swHeader = new ToggleView(act);
        swHeader.setOnToggleListener(new ToggleView.OnToggleListener() {
            @Override
            public void onToggle(boolean checked) {
                saveQuiet();
            }
        });
        addRowWithViews("头部加密 (-H)", RowIcon.KEY, null, swHeader);
        etBackup = addEditRow("备份超级节点", RowIcon.CLOUD,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, null);
        etMac = addEditRow("MAC 地址", RowIcon.TAG,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, null);
    }

    private void showEncDialog() {
        int sel = 0;
        for (int i = 0; i < ENC_MODES.length; i++) {
            if (ENC_MODES[i].equals(encMode)) {
                sel = i;
                break;
            }
        }
        int theme = dark ? android.R.style.Theme_DeviceDefault_Dialog_Alert
                : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;
        AlertDialog dlg = new AlertDialog.Builder(act, theme)
                .setTitle("加密方式")
                .setSingleChoiceItems(ENC_MODES, sel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        encMode = ENC_MODES[which];
                        tvEncValue.setText(encMode);
                        saveQuiet();
                        dialog.dismiss();
                    }
                })
                .create();
        dlg.show();
    }

    private EditText addEditRow(String label, int iconKind, int inputType, View right) {
        EditText et = new EditText(act);
        styleEdit(et, inputType);
        addRowWithViews(label, iconKind, et, right);
        return et;
    }

    private void styleEdit(EditText et, int inputType) {
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        et.setHint(null);
        et.setInputType(inputType);
        et.setSingleLine(true);
        et.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        et.setBackground(null);
        et.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        et.setPadding(0, dp(12), 0, dp(12));
        editTexts.add(et);
        et.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                saveQuiet();
            }
        });
    }

    private void addRowWithViews(String label, int iconKind, View input, View right) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(56));
        row.setPadding(dp(16), 0, dp(16), 0);
        RowIcon icon = new RowIcon(act, iconKind);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(22), dp(22));
        row.addView(icon, ilp);
        rowIcons.add(icon);
        TextView tv = new TextView(act);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(18);
        row.addView(tv, tlp);
        rowLabels.add(tv);
        if (input != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.leftMargin = dp(12);
            row.addView(input, lp);
        } else {
            View spacer = new View(act);
            row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        }
        if (right != null) {
            row.addView(right, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        content.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private void addSection(String title) {
        TextView tv = new TextView(act);
        tv.setText(title);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        tv.setPadding(dp(16), dp(22), dp(16), dp(6));
        content.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sectionTitles.add(tv);
    }

    // ---------------- 配置读写 ----------------

    private void bindFields(N2nConfig cfg) {
        binding = true;
        etSupernode.setText(cfg.supernode);
        etCommunity.setText(cfg.community);
        etKey.setText(cfg.key);
        etIp.setText(cfg.ip);
        etNetmask.setText(cfg.netmask == null || cfg.netmask.isEmpty() ? "255.255.255.0" : cfg.netmask);
        etMtu.setText(String.valueOf(cfg.mtu));
        etBackup.setText(cfg.backupSupernode);
        etMac.setText(cfg.mac);
        encMode = cfg.encryptionMode;
        if (encMode == null || encMode.isEmpty()) {
            encMode = "Twofish";
        }
        tvEncValue.setText(encMode);
        swHeader.setChecked(cfg.headerEnc);
        binding = false;
    }

    private N2nConfig collect() {
        N2nConfig cfg = new N2nConfig();
        cfg.supernode = text(etSupernode);
        cfg.community = text(etCommunity);
        cfg.key = text(etKey);
        cfg.ip = text(etIp);
        cfg.netmask = text(etNetmask);
        try {
            cfg.mtu = Integer.parseInt(text(etMtu));
        } catch (Exception e) {
            cfg.mtu = -1;
        }
        cfg.backupSupernode = text(etBackup);
        cfg.mac = text(etMac);
        cfg.encryptionMode = encMode == null || encMode.isEmpty() ? "Twofish" : encMode;
        cfg.headerEnc = swHeader.isChecked();
        return cfg;
    }

    /** 编辑即保存（仅写入 SharedPreferences，不做校验/弹窗）。 */
    private void saveQuiet() {
        if (binding) {
            return;
        }
        try {
            collect().save(act);
        } catch (Throwable ignored) {
        }
    }

    private static String text(EditText et) {
        return et.getText() == null ? "" : et.getText().toString().trim();
    }

    private void attemptStart() {
        N2nConfig cfg = collect();
        String err = cfg.validate();
        if (err != null) {
            toastMsg(err);
            refreshStatus();
            return;
        }
        cfg.normalize();
        cfg.save(act);
        bindFields(cfg);
        Intent prep = VpnService.prepare(act);
        if (prep == null) {
            N2nVpn.start(act, cfg);
            tvStatus.setText("连接中…");
            setDot(C_DOT_WARN);
            swRun.setChecked(true);
            lastRefreshed = "CONNECTING";
        } else {
            // 交由底栏(poller)在系统授权返回后继续启动
            N2nBar.requestVpnAuth(act);
            tvStatus.setText("等待 VPN 授权…");
            setDot(C_DOT_WARN);
            swRun.setChecked(true);
        }
    }

    private void copyAddress() {
        try {
            String addr = text(etIp) + ":21118";
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("n2ndesk", addr));
                toastMsg("已复制 " + addr);
            }
        } catch (Throwable ignored) {
        }
    }

    void refreshStatus() {
        String s = N2nVpn.status();
        lastRefreshed = s;
        String label;
        int color = C_DOT_OFF;
        if ("CONNECTED".equals(s)) {
            label = "已连接";
            color = C_DOT_OK;
        } else if ("CONNECTING".equals(s)) {
            label = "连接中…";
            color = C_DOT_WARN;
        } else if ("SUPERNODE_DISCONNECT".equals(s)) {
            label = "超级节点已断开，重试中…";
            color = C_DOT_WARN;
        } else if ("FAILED".equals(s)) {
            label = "启动失败";
            color = C_DOT_ERR;
        } else {
            label = "未启用";
        }
        tvStatus.setText(label);
        setDot(color);
        swRun.setChecked(N2nVpn.isActive());
        if ("CONNECTED".equals(s) && !text(etIp).isEmpty()) {
            tvConnectAddr.setText("N2NDesk 直连地址：" + text(etIp) + ":21118（点击复制）");
            tvConnectAddr.setVisibility(View.VISIBLE);
        } else {
            tvConnectAddr.setVisibility(View.GONE);
        }
    }

    private void setDot(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        dotView.setBackground(g);
    }

    private int dp(float v) {
        return Math.round(v * act.getResources().getDisplayMetrics().density);
    }

    /**
     * 自绘 Material 风格开关（不依赖 Activity 主题，支持明/暗两套配色）。
     */
    static final class ToggleView extends View {
        interface OnToggleListener {
            void onToggle(boolean checked);
        }

        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float density;
        private boolean checked = false;
        private boolean dark = false;
        private OnToggleListener listener;

        ToggleView(Context c) {
            super(c);
            density = c.getResources().getDisplayMetrics().density;
            setClickable(true);
            setFocusable(true);
            trackPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setStyle(Paint.Style.FILL);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    checked = !checked;
                    invalidate();
                    if (listener != null) {
                        listener.onToggle(checked);
                    }
                }
            });
        }

        void setOnToggleListener(OnToggleListener l) {
            listener = l;
        }

        void setChecked(boolean v) {
            if (checked != v) {
                checked = v;
                invalidate();
            }
        }

        void setDark(boolean d) {
            if (dark != d) {
                dark = d;
                invalidate();
            }
        }

        boolean isChecked() {
            return checked;
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = Math.round(46 * density);
            int h = Math.round(30 * density);
            setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec));
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth();
            float h = getHeight();
            float trackH = Math.min(Math.round(20 * density), h);
            float top = (h - trackH) / 2f;
            float r = trackH / 2f;
            if (checked) {
                trackPaint.setColor(C_ACCENT);
                thumbPaint.setColor(0xFFFFFFFF);
            } else if (dark) {
                trackPaint.setColor(0xFF606060);
                thumbPaint.setColor(0xFFBDBDBD);
            } else {
                trackPaint.setColor(0xFFBDBDBD);
                thumbPaint.setColor(0xFFFFFFFF);
            }
            cv.drawRoundRect(new RectF(0, top, w, top + trackH), r, r, trackPaint);
            float kr = r - Math.round(1 * density);
            float pad = Math.round(3 * density);
            float kx = checked ? (w - pad - kr) : (pad + kr);
            cv.drawCircle(kx, h / 2f, kr, thumbPaint);
        }
    }

    /** 设置行前置小图标（线性，明/暗自动着色） */
    static final class RowIcon extends View {
        static final int GLOBE = 0, GROUP = 1, LOCK = 2, PIN = 3, NET = 4, RULER = 5,
                SHIELD = 6, KEY = 7, CLOUD = 8, TAG = 9;
        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int color = 0xFF5F6368;

        RowIcon(Context c, int kind) {
            super(c);
            this.kind = kind;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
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
            paint.setColor(color);
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) {
                return;
            }
            float k = s / 24f;
            paint.setStrokeWidth(1.7f * k);
            cv.save();
            cv.scale(getWidth() / s, getHeight() / s);
            switch (kind) {
                case GLOBE: { // 地球
                    cv.drawCircle(12 * k, 12 * k, 8.5f * k, paint);
                    cv.drawLine(3.5f * k, 12 * k, 20.5f * k, 12 * k, paint);
                    RectF e = new RectF(8 * k, 3.5f * k, 16 * k, 20.5f * k);
                    cv.drawOval(e, paint);
                    break;
                }
                case GROUP: { // 人/社区
                    cv.drawCircle(9 * k, 8.5f * k, 3.2f * k, paint);
                    Path p = new Path();
                    p.moveTo(3 * k, 19.5f * k);
                    p.quadTo(9 * k, 13 * k, 15 * k, 19.5f * k);
                    cv.drawPath(p, paint);
                    cv.drawCircle(17 * k, 9.5f * k, 2.4f * k, paint);
                    Path p2 = new Path();
                    p2.moveTo(16 * k, 19.5f * k);
                    p2.quadTo(17.5f * k, 15 * k, 21 * k, 16.5f * k);
                    cv.drawPath(p2, paint);
                    break;
                }
                case LOCK: { // 锁
                    cv.drawRoundRect(new RectF(5 * k, 11 * k, 19 * k, 20.5f * k), 2 * k, 2 * k, paint);
                    Path p = new Path();
                    p.moveTo(8 * k, 11 * k);
                    p.lineTo(8 * k, 8 * k);
                    p.quadTo(12 * k, 3.5f * k, 16 * k, 8 * k);
                    p.lineTo(16 * k, 11 * k);
                    cv.drawPath(p, paint);
                    break;
                }
                case PIN: { // 位置图钉
                    Path p = new Path();
                    p.moveTo(12 * k, 21 * k);
                    p.cubicTo(5 * k, 13.5f * k, 5 * k, 5.5f * k, 12 * k, 5 * k);
                    p.cubicTo(19 * k, 5.5f * k, 19 * k, 13.5f * k, 12 * k, 21 * k);
                    cv.drawPath(p, paint);
                    cv.drawCircle(12 * k, 10 * k, 2.5f * k, paint);
                    break;
                }
                case NET: { // 三点组网
                    float tx = 12 * k, ty = 5.5f * k, lx = 5.5f * k, ly = 17.5f * k, rx = 18.5f * k, ry = 17.5f * k;
                    cv.drawLine(tx, ty, lx, ly, paint);
                    cv.drawLine(tx, ty, rx, ry, paint);
                    cv.drawLine(lx, ly, rx, ry, paint);
                    cv.drawCircle(tx, ty, 2.2f * k, paint);
                    cv.drawCircle(lx, ly, 2.2f * k, paint);
                    cv.drawCircle(rx, ry, 2.2f * k, paint);
                    break;
                }
                case RULER: { // 双向箭头（MTU）
                    cv.drawLine(4 * k, 12 * k, 20 * k, 12 * k, paint);
                    cv.drawLine(7.5f * k, 8.5f * k, 4 * k, 12 * k, paint);
                    cv.drawLine(7.5f * k, 15.5f * k, 4 * k, 12 * k, paint);
                    cv.drawLine(16.5f * k, 8.5f * k, 20 * k, 12 * k, paint);
                    cv.drawLine(16.5f * k, 15.5f * k, 20 * k, 12 * k, paint);
                    break;
                }
                case SHIELD: { // 盾牌（加密方式）
                    Path p = new Path();
                    p.moveTo(12 * k, 3.5f * k);
                    p.lineTo(19.5f * k, 6 * k);
                    p.lineTo(19.5f * k, 12 * k);
                    p.quadTo(19.5f * k, 18 * k, 12 * k, 21 * k);
                    p.quadTo(4.5f * k, 18 * k, 4.5f * k, 12 * k);
                    p.lineTo(4.5f * k, 6 * k);
                    p.close();
                    cv.drawPath(p, paint);
                    break;
                }
                case KEY: { // 钥匙（头部加密）
                    cv.drawCircle(7.5f * k, 12 * k, 4 * k, paint);
                    cv.drawLine(11.5f * k, 12 * k, 21 * k, 12 * k, paint);
                    cv.drawLine(18 * k, 12 * k, 18 * k, 15.5f * k, paint);
                    cv.drawLine(21 * k, 12 * k, 21 * k, 14.5f * k, paint);
                    break;
                }
                case CLOUD: { // 云（备份）
                    Path p = new Path();
                    p.moveTo(7 * k, 18.5f * k);
                    p.quadTo(2.5f * k, 18.5f * k, 3 * k, 14 * k);
                    p.quadTo(3.5f * k, 10.5f * k, 7 * k, 10.5f * k);
                    p.quadTo(8.5f * k, 5 * k, 13.5f * k, 6.5f * k);
                    p.quadTo(17.5f * k, 7.5f * k, 17.5f * k, 11 * k);
                    p.quadTo(21.5f * k, 11f * k, 21 * k, 15 * k);
                    p.quadTo(20.5f * k, 18.5f * k, 17 * k, 18.5f * k);
                    p.close();
                    cv.drawPath(p, paint);
                    break;
                }
                default: { // 标签（MAC）
                    Path p = new Path();
                    p.moveTo(3.5f * k, 9 * k);
                    p.lineTo(5.5f * k, 5 * k);
                    p.lineTo(18.5f * k, 5 * k);
                    p.lineTo(20.5f * k, 9 * k);
                    p.lineTo(20.5f * k, 19 * k);
                    p.lineTo(3.5f * k, 19 * k);
                    p.close();
                    cv.drawPath(p, paint);
                    cv.drawCircle(7.5f * k, 9.5f * k, 1.2f * k, paint);
                    break;
                }
            }
            cv.restore();
        }
    }
}
