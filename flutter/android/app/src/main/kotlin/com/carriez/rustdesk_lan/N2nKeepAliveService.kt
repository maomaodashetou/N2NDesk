package com.carriez.rustdesk_lan

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * N2NDesk 运行状态辅助：
 *  - 屏幕常亮（Activity 窗口 flag + 前台服务 wake lock + 悬浮窗 FLAG_KEEP_SCREEN_ON）
 *  - 后台保活（常驻前台服务 START_STICKY + PARTIAL_WAKE_LOCK + WifiLock + 申请忽略电池优化）
 *  - 悬浮窗（可拖动悬浮球，点击回到应用）
 */
object N2nKeepAlive {
    private const val TAG = "N2nAlive"
    private const val PREFS = "n2ndesk_alive"
    const val KEY_SCREEN = "keep_screen"
    const val KEY_SCREEN_MODE = "screen_mode"
    const val KEY_ALIVE = "keep_alive"
    const val KEY_FLOAT = "floating"
    const val SCREEN_BRIGHT = "bright"
    const val SCREEN_DIM = "dim"
    const val SCREEN_OFF = "off"
    private const val KEY_BATTERY_ASKED = "battery_asked"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun screenMode(ctx: Context): String {
        val p = prefs(ctx)
        val v = p.getString(KEY_SCREEN_MODE, null)
        if (v == SCREEN_BRIGHT || v == SCREEN_DIM || v == SCREEN_OFF) return v!!
        return if (p.getBoolean(KEY_SCREEN, true)) SCREEN_BRIGHT else SCREEN_OFF
    }

    fun keepScreen(ctx: Context): Boolean = screenMode(ctx) == SCREEN_BRIGHT
    fun keepAlive(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ALIVE, true)
    fun floating(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_FLOAT, true)
    fun anyEnabled(ctx: Context): Boolean =
        screenMode(ctx) != SCREEN_OFF || keepAlive(ctx) || floating(ctx)

    fun canDrawOverlays(ctx: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) Settings.canDrawOverlays(ctx) else true
    }

    fun getConfigMap(ctx: Context): Map<String, Any?> = mapOf(
        "keep_screen" to keepScreen(ctx),
        "screen_mode" to screenMode(ctx),
        "keep_alive" to keepAlive(ctx),
        "floating" to floating(ctx),
        "overlay_granted" to canDrawOverlays(ctx)
    )

    fun setConfig(ctx: Context, args: Map<*, *>): Map<String, Any?> {
        val p = prefs(ctx)
        val e = p.edit()
        val modeArg = args[KEY_SCREEN_MODE] as? String
        if (modeArg == SCREEN_BRIGHT || modeArg == SCREEN_DIM || modeArg == SCREEN_OFF) {
            e.putString(KEY_SCREEN_MODE, modeArg)
            e.putBoolean(KEY_SCREEN, modeArg == SCREEN_BRIGHT)
        }
        (args[KEY_SCREEN] as? Boolean)?.let {
            e.putBoolean(KEY_SCREEN, it)
            if (modeArg == null) {
                e.putString(KEY_SCREEN_MODE, if (it) SCREEN_BRIGHT else SCREEN_OFF)
            }
        }
        (args[KEY_ALIVE] as? Boolean)?.let { e.putBoolean(KEY_ALIVE, it) }
        (args[KEY_FLOAT] as? Boolean)?.let { e.putBoolean(KEY_FLOAT, it) }
        e.apply()
        if (anyEnabled(ctx)) ensureRunning(ctx) else stop(ctx)
        (ctx as? Activity)?.let { applyToActivity(it) }
        if (floating(ctx) && !canDrawOverlays(ctx)) {
            (ctx as? Activity)?.let { requestOverlayPermission(it) }
        }
        return getConfigMap(ctx)
    }

    fun ensureRunning(ctx: Context) {
        if (!anyEnabled(ctx)) {
            stop(ctx)
            return
        }
        try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, N2nKeepAliveService::class.java))
        } catch (t: Throwable) {
            Log.w(TAG, "startForegroundService failed", t)
        }
    }

    fun refresh(ctx: Context) {
        if (!anyEnabled(ctx)) {
            stop(ctx)
            return
        }
        try {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, N2nKeepAliveService::class.java)
                    .setAction(N2nKeepAliveService.ACTION_REFRESH)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "refresh service failed", t)
        }
    }

    fun stop(ctx: Context) {
        try {
            ctx.stopService(Intent(ctx, N2nKeepAliveService::class.java))
        } catch (t: Throwable) {
            Log.w(TAG, "stop service failed", t)
        }
    }

    fun onActivityCreated(activity: Activity) {
        ensureRunning(activity)
        maybeRequestIgnoreBattery(activity)
    }

    fun onActivityResumed(activity: Activity) {
        ensureRunning(activity)
        applyToActivity(activity)
        refresh(activity)
        if (floating(activity) && !canDrawOverlays(activity) &&
            !prefs(activity).getBoolean("overlay_asked", false)
        ) {
            prefs(activity).edit().putBoolean("overlay_asked", true).apply()
            requestOverlayPermission(activity)
        }
    }

    fun applyToActivity(activity: Activity) {
        val keep = keepScreen(activity)
        activity.runOnUiThread {
            try {
                if (keep) {
                    activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "apply window flag failed", t)
            }
        }
    }

    private fun maybeRequestIgnoreBattery(activity: Activity) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return
        val p = prefs(activity)
        if (p.getBoolean(KEY_BATTERY_ASKED, false)) return
        val pm = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        if (pm.isIgnoringBatteryOptimizations(activity.packageName)) {
            p.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
            return
        }
        p.edit().putBoolean(KEY_BATTERY_ASKED, true).apply()
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + activity.packageName)
                )
            )
        } catch (t: Throwable) {
            Log.w(TAG, "request ignore battery failed", t)
        }
    }

    fun requestOverlayPermission(activity: Activity) {
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + activity.packageName)
                )
            )
        } catch (t: Throwable) {
            Log.w(TAG, "request overlay permission failed", t)
        }
    }
}

class N2nKeepAliveService : Service() {
    companion object {
        private const val TAG = "N2nAlive"
        private const val CHANNEL_ID = "n2ndesk_alive"
        private const val NOTIF_ID = 7012
        const val ACTION_REFRESH = "com.carriez.rustdesk_lan.ALIVE_REFRESH"
    }

    private var wakeLock: PowerManager.WakeLock? = null
    private var screenLock: PowerManager.WakeLock? = null
    private var dimLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var floatView: ImageView? = null
    private var floatParams: WindowManager.LayoutParams? = null
    private lateinit var wm: WindowManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val any = N2nKeepAlive.anyEnabled(this)
        startForegroundCompat()
        if (!any) {
            releaseLocks()
            removeFloat()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        updateNotification()
        updateLocks()
        updateFloat()
        scheduleWatchdog()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // 划掉最近任务后继续保活（START_STICKY + 前台服务）
        if (N2nKeepAlive.anyEnabled(this)) {
            N2nKeepAlive.refresh(this)
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        removeFloat()
        releaseLocks()
        super.onDestroy()
    }

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private var watchdog: Runnable? = null

    private fun scheduleWatchdog() {
        watchdog?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (!N2nKeepAlive.anyEnabled(this@N2nKeepAliveService)) {
                    stopSelf()
                    return
                }
                // 周期校正 wake lock 与悬浮窗（例如用户刚从系统设置授予悬浮窗权限）
                updateLocks()
                updateFloat()
                handler.postDelayed(this, 5000)
            }
        }
        watchdog = r
        handler.postDelayed(r, 5000)
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "N2NDesk 后台运行", NotificationManager.IMPORTANCE_LOW)
                ch.setShowBadge(false)
                ch.setSound(null, null)
                ch.enableVibration(false)
                nm.createNotificationChannel(ch)
            }
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this,
            71,
            Intent(this, MainActivity::class.java).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            ),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val bits = ArrayList<String>()
        val screenMode = N2nKeepAlive.screenMode(this)
        if (screenMode == N2nKeepAlive.SCREEN_BRIGHT) {
            bits.add("屏幕常亮")
        } else if (screenMode == N2nKeepAlive.SCREEN_DIM) {
            bits.add("暗屏不熄")
        }
        if (N2nKeepAlive.keepAlive(this)) bits.add("后台保活")
        if (N2nKeepAlive.floating(this)) bits.add("悬浮窗")
        val text = if (bits.isEmpty()) "N2NDesk 正在运行" else bits.joinToString(" · ") + " · 点击返回应用"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_stat_logo)
            .setContentTitle("N2NDesk 正在运行")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(open)
            .build()
    }

    private fun startForegroundCompat() {
        val n = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, n)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "startForeground failed", t)
        }
    }

    private fun updateNotification() {
        try {
            val nm = getSystemService(NotificationManager::class.java)
            nm?.notify(NOTIF_ID, buildNotification())
        } catch (t: Throwable) {
            Log.w(TAG, "updateNotification failed", t)
        }
    }

    private fun releaseLock(lock: PowerManager.WakeLock?) {
        try {
            if (lock != null && lock.isHeld) lock.release()
        } catch (_: Throwable) {
        }
    }

    private fun releaseWifiLock(lock: WifiManager.WifiLock?) {
        try {
            if (lock != null && lock.isHeld) lock.release()
        } catch (_: Throwable) {
        }
    }

    @SuppressLint("WakelockTimeout")
    @Suppress("DEPRECATION")
    private fun updateLocks() {
        val mode = N2nKeepAlive.screenMode(this)
        val alive = N2nKeepAlive.keepAlive(this)
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        // 屏幕保持：常亮 / 暗屏不熄 / 关闭
        if (mode == N2nKeepAlive.SCREEN_BRIGHT) {
            releaseLock(dimLock)
            dimLock = null
            if (screenLock?.isHeld != true && pm != null) {
                try {
                    screenLock = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK, "N2NDesk:screen").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "acquire screen lock failed", t)
                }
            }
        } else if (mode == N2nKeepAlive.SCREEN_DIM) {
            releaseLock(screenLock)
            screenLock = null
            if (dimLock?.isHeld != true && pm != null) {
                try {
                    dimLock = pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK, "N2NDesk:screen_dim").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "acquire dim lock failed", t)
                }
            }
        } else {
            releaseLock(screenLock)
            screenLock = null
            releaseLock(dimLock)
            dimLock = null
        }
        // 后台保活：CPU + Wi-Fi
        if (alive) {
            if (wakeLock?.isHeld != true && pm != null) {
                try {
                    wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "N2NDesk:alive").apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "acquire wake lock failed", t)
                }
            }
            if (wifiLock?.isHeld != true) {
                try {
                    val wmgr = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                    wifiLock = wmgr?.createWifiLock(
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "N2NDesk:wifi"
                    )?.apply {
                        setReferenceCounted(false)
                        acquire()
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "acquire wifi lock failed", t)
                }
            }
        } else {
            releaseLock(wakeLock)
            wakeLock = null
            releaseWifiLock(wifiLock)
            wifiLock = null
        }
    }

    private fun releaseLocks() {
        releaseLock(screenLock)
        screenLock = null
        releaseLock(dimLock)
        dimLock = null
        releaseLock(wakeLock)
        wakeLock = null
        releaseWifiLock(wifiLock)
        wifiLock = null
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun updateFloat() {
        val want = N2nKeepAlive.floating(this) && N2nKeepAlive.canDrawOverlays(this)
        if (!want) {
            removeFloat()
            return
        }
        if (floatView == null) {
            addFloat()
        } else {
            applyFloatFlag()
        }
    }

    private fun applyFloatFlag() {
        val v = floatView ?: return
        val p = floatParams ?: return
        val flags = baseFloatFlags() or
                (if (N2nKeepAlive.keepScreen(this)) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0)
        if (p.flags != flags) {
            p.flags = flags
            try {
                wm.updateViewLayout(v, p)
            } catch (_: Throwable) {
            }
        }
    }

    private fun baseFloatFlags(): Int =
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

    @SuppressLint("ClickableViewAccessibility")
    private fun addFloat() {
        val size = dp(54)
        val iv = ImageView(this)
        iv.setImageResource(R.drawable.n2ndesk_float)
        iv.scaleType = ImageView.ScaleType.FIT_CENTER
        iv.contentDescription = "N2NDesk 悬浮球"
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val metrics = resources.displayMetrics
        val x = (metrics.widthPixels - size - dp(8)).coerceAtLeast(0)
        val y = (metrics.heightPixels * 0.42f).toInt()
        val p = WindowManager.LayoutParams(
            size,
            size,
            type,
            baseFloatFlags() or
                    (if (N2nKeepAlive.keepScreen(this)) WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON else 0),
            PixelFormat.TRANSLUCENT
        )
        p.gravity = Gravity.TOP or Gravity.START
        p.x = x
        p.y = y
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        iv.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = ev.rawX
                    downY = ev.rawY
                    startX = p.x
                    startY = p.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downX
                    val dy = ev.rawY - downY
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) moved = true
                    val m = resources.displayMetrics
                    p.x = (startX + dx).toInt().coerceIn(0, max(0, m.widthPixels - size))
                    p.y = (startY + dy).toInt().coerceIn(0, max(0, m.heightPixels - size))
                    try {
                        wm.updateViewLayout(v, p)
                    } catch (_: Throwable) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        openApp()
                    }
                    true
                }
                else -> false
            }
        }
        try {
            wm.addView(iv, p)
            floatView = iv
            floatParams = p
        } catch (t: Throwable) {
            Log.w(TAG, "add floating ball failed", t)
        }
    }

    private fun openApp() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
            )
        } catch (t: Throwable) {
            Log.w(TAG, "open app failed", t)
        }
    }

    private fun removeFloat() {
        val v = floatView ?: return
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
        floatView = null
        floatParams = null
    }
}
