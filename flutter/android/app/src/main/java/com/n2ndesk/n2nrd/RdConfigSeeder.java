package com.n2ndesk.n2nrd;

import android.content.Context;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 在 RustDesk 内核读取配置之前，为关键选项写入默认值：
 *  - N2NDesk2.toml  [options] direct-server = Y     （允许通过 IP 直连，走 N2N 虚拟局域网）
 *  - N2NDesk_local.toml [options] enable-check-update = N / allow-auto-update = N （不接收版本更新）
 * 仅在对应配置项不存在时写入，不覆盖用户已有设置。
 */
public final class RdConfigSeeder {
    private static final String TAG = "RdConfigSeeder";

    private RdConfigSeeder() {
    }

    public static void seed(Context ctx) {
        try {
            // path_provider 的 getApplicationDocumentsDirectory 在 Android 上即 app_flutter 目录
            File dir = ctx.getDir("flutter", Context.MODE_PRIVATE);
            if (dir == null) {
                return;
            }
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            ensureOptions(new File(dir, "N2NDesk2.toml"), new String[]{
                    "direct-server", "Y",
            });
            ensureOptions(new File(dir, "N2NDesk_local.toml"), new String[]{
                    "enable-check-update", "N",
                    "allow-auto-update", "N",
            });
        } catch (Throwable t) {
            Log.w(TAG, "seed failed", t);
        }
    }

    /** 只补写缺失的 [options] 键，其余内容原样保留。 */
    private static void ensureOptions(File file, String[] kv) throws Exception {
        String text = "";
        if (file.exists()) {
            text = readUtf8(file);
        }
        String nl = text.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = new ArrayList<>();
        if (!text.isEmpty()) {
            for (String s : text.split("\r?\n", -1)) {
                lines.add(s);
            }
        }
        boolean changed = false;
        int optHeader = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                if (t.equals("[options]")) {
                    optHeader = i;
                } else if (optHeader >= 0) {
                    break;
                }
            }
        }
        for (int k = 0; k + 1 < kv.length; k += 2) {
            String key = kv[k], val = kv[k + 1];
            if (hasKey(lines, optHeader, key)) {
                continue;
            }
            String line = "\"" + key + "\" = \"" + val + "\"";
            if (optHeader < 0) {
                if (lines.size() > 0 && !lines.get(lines.size() - 1).trim().isEmpty()) {
                    lines.add("");
                }
                lines.add("[options]");
                optHeader = lines.size() - 1;
                lines.add(line);
            } else {
                // 插到 [options] 表内其它键之后（表头下一行）
                lines.add(optHeader + 1, line);
            }
            changed = true;
        }
        if (changed) {
            StringBuilder sb = new StringBuilder();
            for (String s : lines) {
                sb.append(s).append(nl);
            }
            writeUtf8(file, sb.toString());
        }
    }

    private static boolean hasKey(List<String> lines, int optHeader, String key) {
        if (optHeader < 0) {
            return false;
        }
        String q1 = "\"" + key + "\"";
        for (int i = optHeader + 1; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("[") && t.endsWith("]")) {
                break;
            }
            if (t.startsWith(q1) && t.contains("=")) {
                return true;
            }
        }
        return false;
    }

    private static String readUtf8(File f) throws Exception {
        InputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
            }
            return new String(bo.toByteArray(), "UTF-8");
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static void writeUtf8(File f, String s) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes("UTF-8"));
            out.flush();
        } finally {
            try {
                out.close();
            } catch (Exception ignored) {
            }
        }
    }
}
