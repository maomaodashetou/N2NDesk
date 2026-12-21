package com.carriez.rustdesk_lan

import android.app.Activity
import android.net.VpnService
import android.util.Log
import com.n2ndesk.n2nrd.N2nConfig
import com.n2ndesk.n2nrd.N2nVpn
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import wang.switchy.hin2n.service.N2NService
import java.lang.ref.WeakReference

/**
 * Flutter <-> N2N native bridge (channel "n2ndesk/n2n").
 */
object N2nBridge {
    private const val TAG = "N2nBridge"
    const val CHANNEL = "n2ndesk/n2n"
    const val REQ_N2N_VPN = 43210

    private var activityRef: WeakReference<Activity>? = null
    @Volatile
    private var channel: MethodChannel? = null

    fun register(engine: FlutterEngine, activity: Activity) {
        activityRef = WeakReference(activity)
        val ch = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
        ch.setMethodCallHandler { call, result -> handleCall(call, result) }
        channel = ch
    }

    /** Called from MainActivity.onActivityResult when the VPN permission dialog returns. */
    fun handleVpnAuthResult(activity: Activity, granted: Boolean) {
        if (granted) {
            try {
                val cfg = N2nConfig.load(activity)
                cfg.normalize()
                val err = cfg.validate()
                if (err != null) {
                    Log.w(TAG, "config invalid after vpn auth: $err")
                    notifyVpnAuth(false)
                    return
                }
                cfg.save(activity)
                N2nVpn.start(activity, cfg)
            } catch (t: Throwable) {
                Log.e(TAG, "start after vpn auth failed", t)
            }
        }
        notifyVpnAuth(granted)
    }

    private fun notifyVpnAuth(granted: Boolean) {
        try {
            channel?.invokeMethod("vpnAuthResult", granted)
        } catch (t: Throwable) {
            Log.w(TAG, "notify vpnAuthResult failed", t)
        }
    }

    private fun handleCall(call: MethodCall, result: MethodChannel.Result) {
        val activity = activityRef?.get()
        if (activity == null) {
            when (call.method) {
                "getConfig", "status" -> result.success(currentStatusMap())
                "saveConfig", "stop" -> result.success(false)
                "start" -> result.success("error:activity not attached")
                "getAliveConfig" -> result.success(
                    mapOf(
                        "keep_screen" to true,
                        "screen_mode" to N2nKeepAlive.SCREEN_BRIGHT,
                        "keep_alive" to true,
                        "floating" to true,
                        "overlay_granted" to false
                    )
                )
                "setAliveConfig" -> result.success(null)
                else -> result.success(null)
            }
            return
        }
        when (call.method) {
            "getConfig" -> result.success(getConfigMap(activity))
            "saveConfig" -> result.success(saveConfig(activity, call.arguments))
            "start" -> result.success(startN2n(activity))
            "stop" -> result.success(stopN2n(activity))
            "status" -> result.success(currentStatusMap())
            "getAliveConfig" -> result.success(N2nKeepAlive.getConfigMap(activity))
            "setAliveConfig" -> {
                val args = call.arguments as? Map<*, *>
                result.success(
                    if (args == null) N2nKeepAlive.getConfigMap(activity)
                    else N2nKeepAlive.setConfig(activity, args)
                )
            }
            else -> result.success(null)
        }
    }

    private fun isRunning(status: String): Boolean {
        return status == "CONNECTED" || status == "CONNECTING" || N2NService.sInstance != null
    }

    private fun currentStatusMap(): Map<String, Any?> {
        val st: String = N2NService.sStatus ?: "DISCONNECT"
        return mapOf(
            "status" to st,
            "running" to isRunning(st)
        )
    }

    private fun getConfigMap(activity: Activity): Map<String, Any?> {
        val cfg = N2nConfig.load(activity)
        val st: String = N2NService.sStatus ?: "DISCONNECT"
        return mapOf(
            "supernode" to cfg.supernode,
            "community" to cfg.community,
            "key" to cfg.key,
            "ip" to cfg.ip,
            "netmask" to cfg.netmask,
            "mtu" to cfg.mtu,
            "status" to st,
            "running" to isRunning(st)
        )
    }

    private fun saveConfig(activity: Activity, arguments: Any?): Boolean {
        val args = arguments as? Map<*, *> ?: return false
        try {
            val cfg = N2nConfig.load(activity)
            (args["supernode"] as? String)?.let { cfg.supernode = it }
            (args["community"] as? String)?.let { cfg.community = it }
            (args["key"] as? String)?.let { cfg.key = it }
            (args["ip"] as? String)?.let { cfg.ip = it }
            (args["netmask"] as? String)?.let { cfg.netmask = it }
            (args["mtu"] as? Number)?.let { cfg.mtu = it.toInt() }
            cfg.normalize()
            cfg.save(activity)
            return true
        } catch (t: Throwable) {
            Log.e(TAG, "saveConfig failed", t)
            return false
        }
    }

    private fun startN2n(activity: Activity): String {
        return try {
            val cfg = N2nConfig.load(activity)
            cfg.normalize()
            val err = cfg.validate()
            if (err != null) {
                return "error:$err"
            }
            // 持久化规范化后的配置（含首次生成的 MAC），保证多次启动设备身份一致。
            cfg.save(activity)
            val prep = VpnService.prepare(activity)
            if (prep == null) {
                N2nVpn.start(activity, cfg)
                "started"
            } else {
                activity.startActivityForResult(prep, REQ_N2N_VPN)
                "auth"
            }
        } catch (t: Throwable) {
            Log.e(TAG, "start failed", t)
            "error:" + (t.message ?: t.javaClass.simpleName)
        }
    }

    private fun stopN2n(activity: Activity): Boolean {
        return try {
            N2nVpn.stop(activity)
            true
        } catch (t: Throwable) {
            Log.e(TAG, "stop failed", t)
            false
        }
    }
}
