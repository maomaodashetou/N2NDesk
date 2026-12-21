package wang.switchy.hin2n.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.net.InetAddress;

import wang.switchy.hin2n.model.EdgeCmd;
import wang.switchy.hin2n.model.EdgeStatus;

/**
 * n2nrustdesk 精简版 N2N 服务：
 * 基于 Android 原生 VpnService 创建 tun 网卡，通过 hin2n 的 libedge_jni.so 运行 n2n v2s 协议，
 * 让手机加入 N2N 虚拟局域网（超级节点、社区、密钥等参数来自应用内 N2N 设置页）。
 * 注：本类的包名/类名/原生方法签名与 native 库导出符号严格绑定，不可修改。
 */
public class N2NService extends VpnService {
    private static final String TAG = "N2nService";

    public static final String ACTION_START = "com.n2ndesk.n2nrd.N2N_START";
    public static final String ACTION_STOP = "com.n2ndesk.n2nrd.N2N_STOP";
    public static final String ACTION_STATUS = "com.n2ndesk.n2nrd.N2N_STATUS";
    public static final String EXTRA_STATUS = "status";

    /** 最近一次状态（DISCONNECT / CONNECTING / CONNECTED / SUPERNODE_DISCONNECT / FAILED）。 */
    public static volatile String sStatus = "DISCONNECT";
    public static volatile N2NService sInstance;

    private static final int NOTIF_ID = 7011;
    private static final String CHANNEL_ID = "n2ndesk_n2n";

    private ParcelFileDescriptor mPfd = null;
    private Handler mMain;
    private volatile boolean mRunning = false;   // 服务是否处于“已启动”状态
    private volatile boolean mStopping = false;

    static {
        // 重要：必须先加载 edge_v2，再加载 edge_jni（它会连带加载 edge_v3/edge_v1）。
        // 若 edge_v3 先加载，其同名符号（edge_verify_conf / edge_term_conf 等，结构体布局不同）
        // 会抢占 edge_v2 的内部调用，导致 "Bad configuration" 甚至崩溃。
        System.loadLibrary("slog");
        System.loadLibrary("uip");
        System.loadLibrary("crypto");
        System.loadLibrary("edge_v2");
        System.loadLibrary("edge_jni");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sInstance = this;
        mMain = new Handler(Looper.getMainLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_NOT_STICKY;
        }
        String action = intent.getAction();
        if (ACTION_STOP.equals(action)) {
            stopAsync();
            return START_NOT_STICKY;
        }
        if (!ACTION_START.equals(action)) {
            return START_NOT_STICKY;
        }
        // 若已有会话在跑，先停掉再按新配置启动
        if (mRunning) {
            try {
                stopEdge();
            } catch (Throwable t) {
                Log.w(TAG, "stopEdge before restart failed", t);
            }
            closeFd();
            mRunning = false;
        }
        startFromIntent(intent);
        return START_NOT_STICKY;
    }

    private void startFromIntent(Intent intent) {
        // startForegroundService() 启动后必须尽快进入前台，即使后续校验/建连失败，
        // 否则 Android 8+ 会抛 RemoteServiceException 导致进程崩溃。
        startForegroundCompat();
        String supernode = intent.getStringExtra("supernode");
        String backup = intent.getStringExtra("backup");
        String community = intent.getStringExtra("community");
        String key = intent.getStringExtra("key");
        String ip = intent.getStringExtra("ip");
        String netmask = intent.getStringExtra("netmask");
        int mtu = intent.getIntExtra("mtu", 1300);
        String mac = intent.getStringExtra("mac");
        String encMode = intent.getStringExtra("enc");
        boolean headEnc = intent.getBooleanExtra("headEnc", false);

        int prefix = prefixLen(netmask);
        if (ip == null || prefix <= 0 || supernode == null || community == null) {
            setStatus("FAILED");
            stopForeground(true);
            stopSelf();
            return;
        }

        try {
            Builder b = new Builder();
            b.setMtu(mtu);
            b.addAddress(ip, prefix);
            b.addRoute(routeAddr(ip, prefix), prefix);
            b.setSession("N2NDesk");
            mPfd = b.establish();
        } catch (Throwable t) {
            Log.e(TAG, "establish vpn failed", t);
            mPfd = null;
        }
        if (mPfd == null) {
            setStatus("FAILED");
            stopForeground(true);
            stopSelf();
            return;
        }
        int vpnFd = mPfd.detachFd();
        mPfd = null; // fd 交给 native 的 uip 协议栈读写

        File logDir = new File(getFilesDir(), "log");
        if (!logDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            logDir.mkdirs();
        }
        String logPath = new File(logDir, "n2n_v2s.log").getAbsolutePath();

        EdgeCmd c = new EdgeCmd();
        // 该 n2n 协议实现支持 -A/-H（AES-CBC、头部加密），对应 edgeType=1 (v2) 引擎；
        // edgeType=2 (v2s) 为旧版实现，不支持选择加密方式与头部加密。
        c.edgeType = 1;
        c.ipMode = 0;   // 静态虚拟 IP
        c.ipAddr = ip;
        c.ipNetmask = netmask;
        c.supernodes = new String[]{supernode, backup == null ? "" : backup};
        c.community = community;
        c.devDesc = "";
        c.encKey = key == null ? "" : key;
        c.encKeyFile = "";
        c.macAddr = mac == null ? "" : mac;
        c.mtu = mtu;
        c.localIP = "";
        c.holePunchInterval = 20;
        c.reResoveSupernodeIP = false;
        c.localPort = 0;
        c.allowRouting = false;
        c.dropMuticast = true;
        c.httpTunnel = false;
        c.traceLevel = 3;
        c.vpnFd = vpnFd;
        c.logPath = logPath;
        c.gatewayIp = "";
        c.dnsServer = "";
        c.encryptionMode = (encMode == null || encMode.isEmpty()) ? "Twofish" : encMode;
        c.headerEnc = headEnc;

        Log.i(TAG, "startEdge edgeType=" + c.edgeType + " supernode=" + supernode + " ip=" + ip
                + " mtu=" + mtu + " enc=" + c.encryptionMode + " headerEnc=" + c.headerEnc);
        setStatus("CONNECTING");

        boolean ok;
        try {
            ok = startEdge(c);
        } catch (Throwable t) {
            Log.e(TAG, "startEdge failed", t);
            ok = false;
        }
        if (!ok) {
            setStatus("FAILED");
            cleanup();
            stopForeground(true);
            stopSelf();
            return;
        }
        mRunning = true;
    }

    private void stopAsync() {
        if (mStopping) {
            return;
        }
        mStopping = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    stopEdge();
                } catch (Throwable t) {
                    Log.w(TAG, "stopEdge failed", t);
                }
                closeFd();
                mMain.post(new Runnable() {
                    @Override
                    public void run() {
                        mRunning = false;
                        mStopping = false;
                        setStatus("DISCONNECT");
                        stopForegroundCompat();
                        stopSelf();
                    }
                });
            }
        }, "n2n-stop").start();
    }

    /** native 线程回调的状态变化（libedge_jni.so 通过 JNI 调用）。 */
    public void reportEdgeStatus(EdgeStatus status) {
        if (status == null || status.runningStatus == null) {
            return;
        }
        final String s = status.runningStatus.name();
        mMain.post(new Runnable() {
            @Override
            public void run() {
                if (mStopping) {
                    return;
                }
                setStatus(s);
                if ("DISCONNECT".equals(s) || "FAILED".equals(s)) {
                    // 协议栈已退出，做收尾
                    mRunning = false;
                    closeFd();
                    stopForegroundCompat();
                    stopSelf();
                }
            }
        });
    }

    @Override
    public void onRevoke() {
        super.onRevoke();
        stopAsync();
    }

    @Override
    public void onDestroy() {
        if (mRunning) {
            mStopping = true;
            try {
                stopEdge();
            } catch (Throwable t) {
                Log.w(TAG, "stopEdge in onDestroy failed", t);
            }
        }
        closeFd();
        mRunning = false;
        mStopping = false;
        sInstance = null;
        if (!"DISCONNECT".equals(sStatus)) {
            setStatus("DISCONNECT");
        }
        super.onDestroy();
    }

    // ---------------- native（libedge_jni.so） ----------------

    public native boolean startEdge(EdgeCmd cmd);

    public native void stopEdge();

    public native EdgeStatus getEdgeStatus();

    // ---------------- 内部实现 ----------------

    private void closeFd() {
        if (mPfd != null) {
            try {
                mPfd.close();
            } catch (IOException ignored) {
            }
            mPfd = null;
        }
    }

    private void cleanup() {
        closeFd();
        stopForegroundCompat();
    }

    private void setStatus(String s) {
        if (s == null) {
            return;
        }
        if (s.equals(sStatus)) {
            return;
        }
        sStatus = s;
        if (!"CONNECTING".equals(s)) {
            updateNotification();
        }
        try {
            Intent i = new Intent(ACTION_STATUS);
            i.setPackage(getPackageName());
            i.putExtra(EXTRA_STATUS, s);
            sendBroadcast(i);
        } catch (Throwable ignored) {
        }
    }

    private void startForegroundCompat() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "N2N 虚拟局域网",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                nm.createNotificationChannel(ch);
            }
            Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            nb.setSmallIcon(smallIconRes())
                    .setContentTitle("N2NDesk")
                    .setContentText(statusText())
                    .setOngoing(true)
                    .setContentIntent(contentIntent());
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, nb.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIF_ID, nb.build());
            }
        } catch (Throwable t) {
            Log.w(TAG, "startForeground failed", t);
        }
    }

    private void updateNotification() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            Notification.Builder nb = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, CHANNEL_ID)
                    : new Notification.Builder(this);
            nb.setSmallIcon(smallIconRes())
                    .setContentTitle("N2NDesk")
                    .setContentText(statusText())
                    .setOngoing(true)
                    .setContentIntent(contentIntent());
            nm.notify(NOTIF_ID, nb.build());
        } catch (Throwable ignored) {
        }
    }

    private int smallIconRes() {
        // 复用 RustDesk 资源表中的通知小图标（构建时已替换为 n2nrustdesk 图标）
        int id = getResources().getIdentifier("ic_stat_logo", "mipmap", getPackageName());
        return id != 0 ? id : android.R.drawable.stat_notify_sync;
    }

    private PendingIntent contentIntent() {
        Intent i = new Intent();
        i.setClassName(this, "com.carriez.rustdesk_lan.MainActivity");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        i.putExtra("open_n2n", true);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(this, 0, i, flags);
    }

    private String statusText() {
        String s = sStatus;
        if ("CONNECTED".equals(s)) return "N2N 已连接";
        if ("CONNECTING".equals(s)) return "N2N 连接中…";
        if ("SUPERNODE_DISCONNECT".equals(s)) return "N2N 超级节点断开，重试中…";
        if ("FAILED".equals(s)) return "N2N 启动失败";
        return "N2N 已停止";
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE);
            } else {
                //noinspection deprecation
                stopForeground(true);
            }
        } catch (Throwable ignored) {
        }
    }

    private static int prefixLen(String netmask) {
        try {
            byte[] a = InetAddress.getByName(netmask).getAddress();
            int n = 0;
            for (byte b : a) {
                for (int j = 0; j < 8; j++) {
                    if (((b << j) & 0xFF) != 0) {
                        n++;
                    } else {
                        return n;
                    }
                }
            }
            return n;
        } catch (Exception e) {
            return -1;
        }
    }

    private static String routeAddr(String ip, int prefix) {
        int[] masks = {0x00, 0x80, 0xC0, 0xE0, 0xF0, 0xF8, 0xFC, 0xFE, 0xFF};
        if (prefix < 0 || prefix > 32) {
            return "";
        }
        try {
            byte[] a = InetAddress.getByName(ip).getAddress();
            int idx = 0;
            int p = prefix;
            while (p >= 8) {
                idx++;
                p -= 8;
            }
            if (idx < a.length) {
                a[idx] &= (byte) masks[p];
                idx++;
            }
            for (; idx < a.length; idx++) {
                a[idx] = 0;
            }
            return InetAddress.getByAddress(a).getHostAddress();
        } catch (Exception e) {
            return "";
        }
    }
}
