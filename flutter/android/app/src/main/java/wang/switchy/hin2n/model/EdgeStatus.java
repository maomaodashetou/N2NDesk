package wang.switchy.hin2n.model;

/**
 * 供 libedge_jni.so 通过 JNI 反射访问的状态类（类名/字段名必须与原生库约定一致）。
 */
public class EdgeStatus {
    public enum RunningStatus {
        CONNECTING,             // 正在连接 N2N 网络
        CONNECTED,              // 已加入 N2N 虚拟局域网
        SUPERNODE_DISCONNECT,   // 与超级节点断开，正在重试
        DISCONNECT,             // 已断开
        FAILED                  // 启动失败
    }

    public RunningStatus runningStatus;
}
