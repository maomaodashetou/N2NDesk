package cn.yunzhou.n2nrd;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * N2N 配置（保存在应用私有 SharedPreferences 中）。
 */
public final class N2nConfig {
    private static final String SP = "n2ndesk_n2n";

    public String supernode = "";
    public String backupSupernode = "";
    public String community = "";
    public String key = "";
    public String ip = "";
    public String netmask = "255.255.255.0";
    public int mtu = 1300;
    public String mac = "";
    /** 载荷加密方式：Twofish / AES-CBC / ChaCha20 / Speck-CTR（对应 edge 的 -A2/-A3/-A4/-A5）。 */
    public String encryptionMode = "Twofish";
    /** 头部加密（对应 edge 的 -H，要求超级节点使用固定社区）。 */
    public boolean headerEnc = false;

    public static N2nConfig load(Context c) {
        SharedPreferences sp = c.getSharedPreferences(SP, Context.MODE_PRIVATE);
        N2nConfig g = new N2nConfig();
        g.supernode = sp.getString("supernode", "");
        g.backupSupernode = sp.getString("backup", "");
        g.community = sp.getString("community", "");
        g.key = sp.getString("key", "");
        g.ip = sp.getString("ip", "");
        g.netmask = sp.getString("netmask", "255.255.255.0");
        g.mtu = sp.getInt("mtu", 1300);
        g.mac = sp.getString("mac", "");
        g.encryptionMode = sp.getString("enc_mode", "Twofish");
        g.headerEnc = sp.getBoolean("header_enc", false);
        return g;
    }

    public void save(Context c) {
        c.getSharedPreferences(SP, Context.MODE_PRIVATE).edit()
                .putString("supernode", supernode)
                .putString("backup", backupSupernode)
                .putString("community", community)
                .putString("key", key)
                .putString("ip", ip)
                .putString("netmask", netmask)
                .putInt("mtu", mtu)
                .putString("mac", mac)
                .putString("enc_mode", encryptionMode)
                .putBoolean("header_enc", headerEnc)
                .apply();
    }

    /** 配置是否可用于启动（未通过校验时返回中文错误原因）。 */
    public String validate() {
        if (supernode == null || supernode.trim().isEmpty()) {
            return "请填写超级节点地址（IP:端口）";
        }
        if (!checkSupernode(supernode.trim())) {
            return "超级节点格式应为 IP:端口，例如 1.2.3.4:6011";
        }
        if (backupSupernode != null && !backupSupernode.trim().isEmpty()
                && !checkSupernode(backupSupernode.trim())) {
            return "备份超级节点格式应为 IP:端口";
        }
        if (community == null || community.trim().isEmpty()) {
            return "请填写社区名称";
        }
        if (community.trim().length() > 15) {
            return "社区名称长度不能超过 15 个字符";
        }
        if (ip == null || !checkIPv4(ip.trim())) {
            return "本机虚拟 IP 格式不正确，例如 10.30.43.253";
        }
        if (!checkMask(netmask == null ? "" : netmask.trim())) {
            return "子网掩码格式不正确，例如 255.255.255.0";
        }
        if (mtu < 46 || mtu > 1500) {
            return "MTU 应在 46 ~ 1500 之间";
        }
        if (encryptionMode == null || !(encryptionMode.equals("Twofish")
                || encryptionMode.equals("AES-CBC")
                || encryptionMode.equals("ChaCha20")
                || encryptionMode.equals("Speck-CTR"))) {
            return "加密方式不正确";
        }
        if (mac != null && !mac.trim().isEmpty() && !checkMac(mac.trim())) {
            return "MAC 地址格式不正确，例如 02:11:22:33:44:55";
        }
        return null;
    }

    /** 规范化字段（去掉首尾空格，自动补齐 MAC）。 */
    public void normalize() {
        supernode = safeTrim(supernode);
        backupSupernode = safeTrim(backupSupernode);
        community = safeTrim(community);
        key = key == null ? "" : key.trim();
        ip = safeTrim(ip);
        netmask = safeTrim(netmask);
        mac = safeTrim(mac).toLowerCase(Locale.ROOT);
        if (mac.isEmpty()) {
            mac = randomMac();
        }
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    public static String randomMac() {
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder("02");
        for (int i = 0; i < 5; i++) {
            sb.append(':').append(String.format(Locale.US, "%02x", r.nextInt(256)));
        }
        return sb.toString();
    }

    public static boolean checkIPv4(String ip) {
        if (ip == null || ip.length() < 7 || ip.length() > 15) return false;
        String[] p = ip.split("\\.");
        if (p.length != 4) return false;
        for (String s : p) {
            try {
                int n = Integer.parseInt(s);
                if (n < 0 || n > 255 || !String.valueOf(n).equals(s)) return false;
            } catch (Exception e) {
                return false;
            }
        }
        return true;
    }

    public static boolean checkMask(String mask) {
        if (!checkIPv4(mask)) return false;
        String[] p = mask.split("\\.");
        int m = (Integer.parseInt(p[0]) << 24)
                | (Integer.parseInt(p[1]) << 16)
                | (Integer.parseInt(p[2]) << 8)
                | Integer.parseInt(p[3]);
        if (m == 0) return false;
        int inv = ~m;
        return (inv & (inv + 1)) == 0;
    }

    public static boolean checkSupernode(String s) {
        if (s == null || s.isEmpty() || s.length() > 60) return false;
        int idx = s.lastIndexOf(':');
        if (idx <= 0 || idx == s.length() - 1) return false;
        try {
            int port = Integer.parseInt(s.substring(idx + 1));
            return port > 0 && port <= 65535;
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean checkMac(String mac) {
        if (mac == null || mac.length() != 17) return false;
        for (int i = 0; i < 17; i++) {
            char c = mac.charAt(i);
            if ((i + 1) % 3 == 0) {
                if (c != ':') return false;
            } else if (Character.digit(c, 16) < 0) {
                return false;
            }
        }
        return true;
    }
}
