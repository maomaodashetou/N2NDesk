package com.n2ndesk.n2nrd;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * 启动/停止 N2N 服务的辅助方法。
 */
public final class N2nVpn {
    private N2nVpn() {
    }

    public static void start(Context ctx, N2nConfig cfg) {
        Intent i = new Intent();
        i.setClassName(ctx, "wang.switchy.hin2n.service.N2NService");
        i.setAction("com.n2ndesk.n2nrd.N2N_START");
        i.putExtra("supernode", cfg.supernode);
        i.putExtra("backup", cfg.backupSupernode);
        i.putExtra("community", cfg.community);
        i.putExtra("key", cfg.key);
        i.putExtra("ip", cfg.ip);
        i.putExtra("netmask", cfg.netmask);
        i.putExtra("mtu", cfg.mtu);
        i.putExtra("mac", cfg.mac);
        i.putExtra("enc", cfg.encryptionMode);
        i.putExtra("headEnc", cfg.headerEnc);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ctx.startForegroundService(i);
        } else {
            ctx.startService(i);
        }
    }

    public static void stop(Context ctx) {
        Intent i = new Intent();
        i.setClassName(ctx, "wang.switchy.hin2n.service.N2NService");
        i.setAction("com.n2ndesk.n2nrd.N2N_STOP");
        ctx.startService(i);
    }

    /** 当前是否处于启用状态（含连接中/已连接/重试中）。 */
    public static boolean isActive() {
        String s = status();
        return "CONNECTED".equals(s) || "CONNECTING".equals(s) || "SUPERNODE_DISCONNECT".equals(s);
    }

    public static String status() {
        return wang.switchy.hin2n.service.N2NService.sStatus;
    }

    public static String statusLabel(String s) {
        if ("CONNECTED".equals(s)) return "已连接";
        if ("CONNECTING".equals(s)) return "连接中…";
        if ("SUPERNODE_DISCONNECT".equals(s)) return "超级节点已断开，重试中…";
        if ("FAILED".equals(s)) return "启动失败";
        return "未启用";
    }
}
