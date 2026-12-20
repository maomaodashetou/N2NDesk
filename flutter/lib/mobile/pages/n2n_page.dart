import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../../common.dart';
import 'home_page.dart';

class N2nPage extends StatefulWidget implements PageShape {
  @override
  final String title = 'N2N';

  @override
  final Widget icon = const Icon(Icons.hub_outlined);

  @override
  final List<Widget> appBarActions = const [];

  N2nPage({Key? key}) : super(key: key);

  @override
  State<N2nPage> createState() => _N2nPageState();
}

class _N2nPageState extends State<N2nPage> {
  static const _channel = MethodChannel('n2ndesk/n2n');
  static const _directPort = 21118;
  static const _pollInterval = Duration(milliseconds: 800);
  static const _saveDelay = Duration(milliseconds: 500);
  static const _connectGrace = Duration(milliseconds: 2500);
  static const _stopGrace = Duration(milliseconds: 1800);

  static const _iSupernode = 0;
  static const _iCommunity = 1;
  static const _iKey = 2;
  static const _iIp = 3;
  static const _iNetmask = 4;
  static const _iMtu = 5;
  static const _fieldCount = 6;

  final _supernodeCtrl = TextEditingController();
  final _communityCtrl = TextEditingController();
  final _keyCtrl = TextEditingController();
  final _ipCtrl = TextEditingController();
  final _netmaskCtrl = TextEditingController();
  final _mtuCtrl = TextEditingController();

  final _supernodeFocus = FocusNode();
  final _communityFocus = FocusNode();
  final _keyFocus = FocusNode();
  final _ipFocus = FocusNode();
  final _netmaskFocus = FocusNode();
  final _mtuFocus = FocusNode();

  late final List<TextEditingController> _ctrls;
  late final List<FocusNode> _focusNodes;
  final List<GlobalKey> _fieldKeys =
      List<GlobalKey>.generate(_fieldCount, (_) => GlobalKey());
  final List<String?> _errors = List<String?>.filled(_fieldCount, null);

  String _status = 'DISCONNECT';
  bool _authPending = false;
  bool _optimisticConnecting = false;
  DateTime? _optimisticStartAt;
  DateTime? _stopUntil;
  String _connectedIp = '';
  bool _obscureKey = true;
  bool _busy = false;
  bool _binding = false;
  bool _userEdited = false;
  bool _dirty = false;
  bool _cancelAuth = false;

  Timer? _pollTimer;
  Timer? _saveTimer;

  @override
  void initState() {
    super.initState();
    _ctrls = [
      _supernodeCtrl,
      _communityCtrl,
      _keyCtrl,
      _ipCtrl,
      _netmaskCtrl,
      _mtuCtrl,
    ];
    _focusNodes = [
      _supernodeFocus,
      _communityFocus,
      _keyFocus,
      _ipFocus,
      _netmaskFocus,
      _mtuFocus,
    ];
    for (var i = 0; i < _ctrls.length; i++) {
      _ctrls[i].addListener(() => _onFieldChanged(i));
      _focusNodes[i].addListener(() => _onFocusChanged(i));
    }
    _channel.setMethodCallHandler(_onNativeCall);
    _loadInitial();
    _pollTimer = Timer.periodic(_pollInterval, (_) => _pollStatus());
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    _saveTimer?.cancel();
    _channel.setMethodCallHandler(null);
    if (_dirty && !_locked) {
      final mtu = int.tryParse(_ctrls[_iMtu].text.trim());
      if (mtu != null) {
        final config = _buildConfig(mtu);
        unawaited(Future<void>(() async {
          try {
            await _channel.invokeMethod('saveConfig', config);
          } catch (_) {}
        }));
      }
    }
    for (final ctrl in _ctrls) {
      ctrl.dispose();
    }
    for (final node in _focusNodes) {
      node.dispose();
    }
    super.dispose();
  }

  String get _effectiveStatus => _authPending ? 'CONNECTING' : _status;

  bool _isActiveStatus(String s) =>
      s == 'CONNECTING' || s == 'CONNECTED' || s == 'SUPERNODE_DISCONNECT';

  bool get _locked => _isActiveStatus(_effectiveStatus);

  bool get _switchOn => _isActiveStatus(_effectiveStatus);

  String _normalizeStatus(String s) {
    switch (s) {
      case 'CONNECTING':
      case 'CONNECTED':
      case 'SUPERNODE_DISCONNECT':
      case 'FAILED':
        return s;
      default:
        return 'DISCONNECT';
    }
  }

  Future<void> _loadInitial() async {
    await _loadConfig();
    await _pollStatus();
  }

  void _setCtrlText(TextEditingController ctrl, String value) {
    if (ctrl.text != value) {
      ctrl.text = value;
    }
  }

  Future<void> _loadConfig() async {
    try {
      final res = await _channel.invokeMethod('getConfig');
      if (!mounted || res is! Map) return;
      final map = Map<String, dynamic>.from(res);
      if (!_userEdited || _locked) {
        _binding = true;
        _setCtrlText(_ctrls[_iSupernode], (map['supernode'] ?? '').toString());
        _setCtrlText(_ctrls[_iCommunity], (map['community'] ?? '').toString());
        _setCtrlText(_ctrls[_iKey], (map['key'] ?? '').toString());
        _setCtrlText(_ctrls[_iIp], (map['ip'] ?? '').toString());
        final netmask = (map['netmask'] ?? '').toString().trim();
        _setCtrlText(
          _ctrls[_iNetmask],
          netmask.isEmpty ? '255.255.255.0' : netmask,
        );
        final mtu = map['mtu'];
        _setCtrlText(
          _ctrls[_iMtu],
          mtu is num ? mtu.toInt().toString() : '1300',
        );
        _binding = false;
      }
      final status =
          _normalizeStatus((map['status'] ?? 'DISCONNECT').toString());
      final running = map['running'] == true;
      if (_effectiveStatus == 'CONNECTED') {
        final ip = _currentIpForDisplay();
        if (ip != _connectedIp && mounted) {
          setState(() => _connectedIp = ip);
        }
      }
      _applyStatus(status, running);
    } catch (e) {
      debugPrint('N2N getConfig failed: $e');
    }
  }

  Future<void> _pollStatus() async {
    if (!mounted) return;
    try {
      final res = await _channel.invokeMethod('status');
      if (!mounted || res is! Map) return;
      final status =
          _normalizeStatus((res['status'] ?? 'DISCONNECT').toString());
      final running = res['running'] == true;
      _applyStatus(status, running);
    } catch (_) {
      // 原生通道尚未就绪时忽略轮询异常
    }
  }

  Future<dynamic> _onNativeCall(MethodCall call) async {
    if (call.method == 'vpnAuthResult') {
      final granted = call.arguments == true;
      if (!mounted) return null;
      if (granted) {
        if (_cancelAuth) {
          // 用户在系统授权弹窗期间已经手动关闭了开关，立即停止刚启动的 VPN。
          _cancelAuth = false;
          try {
            await _channel.invokeMethod('stop');
          } catch (_) {}
          if (!mounted) return null;
          setState(() {
            _authPending = false;
            _optimisticConnecting = false;
            _optimisticStartAt = null;
            _status = 'DISCONNECT';
            _stopUntil = DateTime.now().add(_stopGrace);
            _connectedIp = '';
          });
          return null;
        }
        setState(() {
          _authPending = false;
          _optimisticConnecting = true;
          _optimisticStartAt = DateTime.now();
          _stopUntil = null;
          _status = 'CONNECTING';
        });
        _pollStatus();
      } else {
        setState(() {
          _authPending = false;
          _optimisticConnecting = false;
          _optimisticStartAt = null;
          _status = 'DISCONNECT';
        });
        _snack('未获得 VPN 授权，无法建立连接');
      }
    }
    return null;
  }

  void _applyStatus(String rawStatus, bool running) {
    final now = DateTime.now();
    final prevEffective = _effectiveStatus;

    var s = rawStatus;
    if (s == 'DISCONNECT' && running) {
      s = 'CONNECTING';
    }

    var newStatus = s;
    var newOptimistic = _optimisticConnecting;
    var newOptimisticStartAt = _optimisticStartAt;
    var newStopUntil = _stopUntil;

    if (newStopUntil != null) {
      if (s == 'DISCONNECT' || now.isAfter(newStopUntil)) {
        newStopUntil = null;
      } else {
        newStatus = 'DISCONNECT';
      }
    }

    if (newStopUntil == null) {
      if (s == 'DISCONNECT') {
        if (newOptimistic &&
            newOptimisticStartAt != null &&
            now.difference(newOptimisticStartAt) < _connectGrace) {
          newStatus = 'CONNECTING';
        } else {
          newOptimistic = false;
          newOptimisticStartAt = null;
          newStatus = 'DISCONNECT';
        }
      } else {
        newOptimistic = false;
        newOptimisticStartAt = null;
        newStatus = s;
      }
    }

    final nextEffective = _authPending ? 'CONNECTING' : newStatus;
    final wasConnected = prevEffective == 'CONNECTED';
    final isConnected = nextEffective == 'CONNECTED';
    String nextIp = _connectedIp;
    if (isConnected && !wasConnected) {
      nextIp = _currentIpForDisplay();
    } else if (!isConnected) {
      nextIp = '';
    }

    final changed = _status != newStatus ||
        _optimisticConnecting != newOptimistic ||
        _optimisticStartAt != newOptimisticStartAt ||
        _stopUntil != newStopUntil ||
        _connectedIp != nextIp;
    if (!changed) return;

    final wasLocked = _isActiveStatus(prevEffective);
    final nowLocked = _isActiveStatus(nextEffective);
    if (!wasLocked && nowLocked) {
      FocusScope.of(context).unfocus();
    }
    if (!mounted) return;
    setState(() {
      _status = newStatus;
      _optimisticConnecting = newOptimistic;
      _optimisticStartAt = newOptimisticStartAt;
      _stopUntil = newStopUntil;
      _connectedIp = nextIp;
    });
    if (isConnected && !wasConnected && nextIp.isEmpty) {
      _loadConfig();
    }
  }

  String _currentIpForDisplay() {
    final ip = _ctrls[_iIp].text.trim();
    return _isValidIpv4(ip) ? ip : '';
  }

  String? _validateValue(int index, String raw) {
    final v = raw.trim();
    switch (index) {
      case _iSupernode:
        if (v.isEmpty) return '请填写超级节点地址';
        if (!_isValidHostPort(v)) return '格式应为 IP:端口，例如 1.2.3.4:7777';
        return null;
      case _iCommunity:
        if (v.isEmpty) return '请填写社区名称';
        if (v.length > 15) return '社区名称不能超过 15 个字符';
        return null;
      case _iKey:
        return null;
      case _iIp:
        if (v.isEmpty) return '请填写本机虚拟 IP';
        if (!_isValidIpv4(v)) return '请输入正确的 IPv4 地址，例如 10.10.0.10';
        return null;
      case _iNetmask:
        if (v.isEmpty) return '请填写子网掩码';
        if (!_isValidIpv4(v)) return '请输入正确的 IPv4 地址，例如 255.255.255.0';
        if (!_isValidNetmask(v)) return '请输入连续的子网掩码，例如 255.255.255.0';
        return null;
      case _iMtu:
        if (v.isEmpty) return '请填写 MTU';
        final n = int.tryParse(v);
        if (n == null || n < 576 || n > 1500) {
          return 'MTU 应为 576 ~ 1500 之间的整数';
        }
        return null;
    }
    return null;
  }

  bool _isValidIpv4(String s) {
    final parts = s.split('.');
    if (parts.length != 4) return false;
    for (final part in parts) {
      if (part.isEmpty || part.length > 3) return false;
      if (!RegExp(r'^\d+$').hasMatch(part)) return false;
      if (part.length > 1 && part.startsWith('0')) return false;
      final n = int.tryParse(part);
      if (n == null || n < 0 || n > 255) return false;
    }
    return true;
  }

  bool _isValidNetmask(String s) {
    final parts = s.split('.').map(int.parse).toList();
    final mask =
        (parts[0] << 24) | (parts[1] << 16) | (parts[2] << 8) | parts[3];
    if (mask == 0) return false;
    final inv = (~mask) & 0xFFFFFFFF;
    return (inv & (inv + 1)) == 0;
  }

  bool _isValidHostPort(String s) {
    if (s.isEmpty || s.length > 60 || s.contains(' ')) return false;
    final idx = s.lastIndexOf(':');
    if (idx <= 0 || idx == s.length - 1) return false;
    final host = s.substring(0, idx);
    final portStr = s.substring(idx + 1);
    if (host.isEmpty || host.contains(':')) return false;
    if (!RegExp(r'^\d+$').hasMatch(portStr)) return false;
    final port = int.tryParse(portStr);
    return port != null && port >= 1 && port <= 65535;
  }

  bool _validateField(int index) {
    final error = _validateValue(index, _ctrls[index].text);
    if (mounted && _errors[index] != error) {
      setState(() => _errors[index] = error);
    }
    return error == null;
  }

  bool _validateAll() {
    var firstError = -1;
    final results = List<String?>.filled(_fieldCount, null);
    for (var i = 0; i < _fieldCount; i++) {
      results[i] = _validateValue(i, _ctrls[i].text);
      if (results[i] != null && firstError < 0) {
        firstError = i;
      }
    }
    if (mounted) {
      setState(() {
        for (var i = 0; i < _fieldCount; i++) {
          _errors[i] = results[i];
        }
      });
    }
    if (firstError >= 0) {
      final ctx = _fieldKeys[firstError].currentContext;
      if (ctx != null) {
        Scrollable.ensureVisible(
          ctx,
          duration: const Duration(milliseconds: 250),
          alignment: 0.15,
        );
      }
      return false;
    }
    return true;
  }

  void _onFieldChanged(int index) {
    if (_binding) return;
    _userEdited = true;
    if (_errors[index] != null && mounted) {
      setState(() => _errors[index] = null);
    }
    _dirty = true;
    _saveTimer?.cancel();
    _saveTimer = Timer(_saveDelay, _autoSave);
  }

  void _onFocusChanged(int index) {
    if (!_focusNodes[index].hasFocus) {
      _validateField(index);
    }
  }

  Map<String, dynamic> _buildConfig(int mtu) {
    return {
      'supernode': _ctrls[_iSupernode].text.trim(),
      'community': _ctrls[_iCommunity].text.trim(),
      'key': _ctrls[_iKey].text.trim(),
      'ip': _ctrls[_iIp].text.trim(),
      'netmask': _ctrls[_iNetmask].text.trim(),
      'mtu': mtu,
    };
  }

  Future<void> _autoSave() async {
    if (!mounted || _locked) return;
    final mtu = int.tryParse(_ctrls[_iMtu].text.trim());
    if (mtu == null) return;
    try {
      final ok = await _channel.invokeMethod('saveConfig', _buildConfig(mtu));
      if (ok == true) {
        _dirty = false;
      } else {
        _dirty = true;
      }
    } catch (e) {
      _dirty = true;
      debugPrint('N2N saveConfig failed: $e');
    }
  }

  Future<void> _onToggle(bool value) async {
    if (_busy) return;
    if (!value) {
      await _stop();
      return;
    }
    FocusScope.of(context).unfocus();
    if (!_validateAll()) return;
    final mtu = int.tryParse(_ctrls[_iMtu].text.trim());
    if (mtu == null) return;
    _saveTimer?.cancel();
    setState(() => _busy = true);
    try {
      final saved =
          await _channel.invokeMethod('saveConfig', _buildConfig(mtu));
      if (!mounted) return;
      if (saved != true) {
        setState(() => _busy = false);
        _snack('保存配置失败，请重试');
        return;
      }
      _dirty = false;
      final res = await _channel.invokeMethod('start');
      if (!mounted) return;
      final r = res is String ? res : '';
      if (r == 'started') {
        setState(() {
          _busy = false;
          _authPending = false;
          _optimisticConnecting = true;
          _optimisticStartAt = DateTime.now();
          _stopUntil = null;
          _status = 'CONNECTING';
        });
      } else if (r == 'auth') {
        setState(() {
          _busy = false;
          _authPending = true;
          _optimisticConnecting = false;
          _optimisticStartAt = null;
          _stopUntil = null;
        });
        _snack('请在系统弹窗中允许创建 VPN 连接');
      } else {
        final msg = r.startsWith('error:') ? r.substring(6) : r;
        setState(() {
          _busy = false;
          _authPending = false;
          _optimisticConnecting = false;
          _optimisticStartAt = null;
          _stopUntil = null;
          _status = 'FAILED';
        });
        _snack(msg.isEmpty ? '启动失败' : '启动失败：$msg');
      }
    } catch (e) {
      if (mounted) {
        setState(() {
          _busy = false;
          _optimisticConnecting = false;
          _optimisticStartAt = null;
          _status = 'FAILED';
        });
        _snack('启动失败：$e');
      }
    }
  }

  Future<void> _stop() async {
    if (_busy) return;
    if (_authPending) _cancelAuth = true;
    _saveTimer?.cancel();
    setState(() => _busy = true);
    try {
      await _channel.invokeMethod('stop');
    } catch (e) {
      debugPrint('N2N stop failed: $e');
    }
    if (!mounted) return;
    setState(() {
      _busy = false;
      _authPending = false;
      _optimisticConnecting = false;
      _optimisticStartAt = null;
      _status = 'DISCONNECT';
      _stopUntil = DateTime.now().add(_stopGrace);
      _connectedIp = '';
    });
  }

  Future<void> _copyAddress() async {
    final ip = _connectedIp.isNotEmpty ? _connectedIp : _currentIpForDisplay();
    if (ip.isEmpty) return;
    await Clipboard.setData(ClipboardData(text: '$ip:$_directPort'));
    HapticFeedback.selectionClick();
    if (!mounted) return;
    _snack('已复制');
  }

  void _snack(String message) {
    if (!mounted) return;
    final messenger = ScaffoldMessenger.maybeOf(context);
    if (messenger == null) return;
    final dark = Theme.of(context).brightness == Brightness.dark;
    messenger.hideCurrentSnackBar();
    messenger.showSnackBar(
      SnackBar(
        content: Text(message, style: const TextStyle(fontSize: 14)),
        behavior: SnackBarBehavior.floating,
        backgroundColor:
            dark ? const Color(0xFF3A3B42) : const Color(0xFF2C2C2E),
        duration: const Duration(seconds: 2),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
        margin: EdgeInsets.fromLTRB(
            20, 0, 20, 92 + MediaQuery.of(context).padding.bottom),
      ),
    );
  }

  String get _statusLabel {
    switch (_effectiveStatus) {
      case 'CONNECTED':
        return '已连接';
      case 'CONNECTING':
        return '连接中…';
      case 'SUPERNODE_DISCONNECT':
        return '超级节点已断开，重试中…';
      case 'FAILED':
        return '启动失败';
      default:
        return '未启用';
    }
  }

  String get _statusHint {
    switch (_effectiveStatus) {
      case 'CONNECTED':
        return '已加入 N2N 虚拟局域网';
      case 'CONNECTING':
        return _authPending ? '等待 VPN 授权…' : '正在建立 N2N 连接…';
      case 'SUPERNODE_DISCONNECT':
        return '请检查超级节点地址或网络';
      case 'FAILED':
        return '请检查配置后重试';
      default:
        return '开启后即可加入 N2N 虚拟局域网';
    }
  }

  Color _statusColor(_Palette p) {
    switch (_effectiveStatus) {
      case 'CONNECTED':
        return const Color(0xFF34C759);
      case 'CONNECTING':
        return const Color(0xFFFF9F0A);
      case 'SUPERNODE_DISCONNECT':
        return p.dark ? const Color(0xFFFF7A00) : const Color(0xFFFF6B22);
      case 'FAILED':
        return p.danger;
      default:
        return p.dark ? const Color(0xFF8E8E93) : const Color(0xFFB0B0B5);
    }
  }

  @override
  Widget build(BuildContext context) {
    final p = _Palette(context);
    final mq = MediaQuery.of(context);
    final bottomInset = mq.viewInsets.bottom + mq.padding.bottom;
    return ColoredBox(
      color: p.bg,
      child: SingleChildScrollView(
        padding: EdgeInsets.only(top: 4, bottom: 100 + bottomInset),
        keyboardDismissBehavior: ScrollViewKeyboardDismissBehavior.onDrag,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _sectionTitle('连接状态', p),
            _buildStatusCard(p),
            _sectionTitle('基本设置', p),
            _buildBasicCard(p),
          ],
        ),
      ),
    );
  }

  Widget _sectionTitle(String text, _Palette p) {
    return Padding(
      padding: const EdgeInsets.fromLTRB(32, 18, 16, 8),
      child: Text(
        text,
        style: TextStyle(
          fontSize: 13,
          fontWeight: FontWeight.w500,
          color: p.subText,
          letterSpacing: 0.2,
        ),
      ),
    );
  }

  Widget _buildStatusCard(_Palette p) {
    final status = _effectiveStatus;
    final connected = status == 'CONNECTED';
    final addressIp =
        _connectedIp.isNotEmpty ? _connectedIp : _currentIpForDisplay();
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(16),
        child: Material(
          color: p.card,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 8, 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Container(
                      width: 11,
                      height: 11,
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: _statusColor(p),
                      ),
                    ),
                    const SizedBox(width: 12),
                    Expanded(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.start,
                        children: [
                          Text(
                            _statusLabel,
                            style: TextStyle(
                              fontSize: 16,
                              fontWeight: FontWeight.w600,
                              color: p.text,
                            ),
                          ),
                          const SizedBox(height: 3),
                          Text(
                            _statusHint,
                            style: TextStyle(fontSize: 12.5, color: p.subText),
                          ),
                        ],
                      ),
                    ),
                    Semantics(
                      toggled: _switchOn,
                      label: 'N2N 开关',
                      child: GestureDetector(
                        behavior: HitTestBehavior.opaque,
                        onTap: _busy
                            ? null
                            : () {
                                HapticFeedback.selectionClick();
                                _onToggle(!_switchOn);
                              },
                        child: Padding(
                          padding: const EdgeInsets.all(7),
                          child: IgnorePointer(
                            child: Transform.scale(
                              scale: 0.86,
                              child: CupertinoSwitch(
                                value: _switchOn,
                                onChanged: (v) => _onToggle(v),
                                activeTrackColor: const Color(0xFF34C759),
                                inactiveTrackColor: p.dark
                                    ? const Color(0xFF3A3B42)
                                    : const Color(0xFFD9D9DE),
                                thumbColor: Colors.white,
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                  ],
                ),
                if (connected) ...[
                  Padding(
                    padding: const EdgeInsets.only(top: 12, right: 8),
                    child: Container(height: 0.6, color: p.divider),
                  ),
                  InkWell(
                    onTap: _copyAddress,
                    borderRadius: BorderRadius.circular(8),
                    child: Padding(
                      padding:
                          const EdgeInsets.only(top: 12, bottom: 4, right: 8),
                      child: Text(
                        '直连地址：$addressIp:$_directPort（点击复制）',
                        style: const TextStyle(
                          fontSize: 14.5,
                          fontWeight: FontWeight.w600,
                          color: MyTheme.accent,
                        ),
                      ),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.only(top: 2, right: 8),
                    child: Text(
                      '在电脑端打开 N2NDesk，输入该 N2N 直连地址和固定密码即可远控本机',
                      style: TextStyle(
                        fontSize: 12,
                        color: p.subText,
                        height: 1.3,
                      ),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  Widget _buildBasicCard(_Palette p) {
    final locked = _locked;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: Container(
        decoration: BoxDecoration(
          color: p.card,
          borderRadius: BorderRadius.circular(16),
        ),
        padding: const EdgeInsets.fromLTRB(16, 16, 16, 18),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (locked)
              Padding(
                padding: const EdgeInsets.only(bottom: 14),
                child: Text(
                  '断开连接后可修改配置',
                  style: TextStyle(fontSize: 12.5, color: p.subText),
                ),
              ),
            AnimatedOpacity(
              duration: const Duration(milliseconds: 150),
              opacity: locked ? 0.55 : 1.0,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _buildField(
                    p,
                    _iSupernode,
                    label: '超级节点',
                    hint: 'IP:端口，例如 1.2.3.4:7777',
                    helper: '超级节点的 IP 地址与端口，例如 1.2.3.4:7777',
                    keyboardType: TextInputType.url,
                  ),
                  const SizedBox(height: 16),
                  _buildField(
                    p,
                    _iCommunity,
                    label: '社区名称',
                    hint: '例如 my_network',
                    helper: 'N2N 虚拟局域网的社区名，例如 my_network',
                  ),
                  const SizedBox(height: 16),
                  _buildField(
                    p,
                    _iKey,
                    label: '加密密钥',
                    hint: '可留空',
                    helper: '社区的共享密钥（可留空）',
                    password: true,
                  ),
                  const SizedBox(height: 16),
                  _buildField(
                    p,
                    _iIp,
                    label: '本机虚拟 IP',
                    hint: '例如 10.10.0.10',
                    helper: '手机在虚拟局域网中的固定 IP，例如 10.10.0.10',
                    keyboardType:
                        const TextInputType.numberWithOptions(decimal: true),
                    formatters: [
                      FilteringTextInputFormatter.allow(RegExp(r'[0-9.]')),
                    ],
                  ),
                  const SizedBox(height: 16),
                  _buildField(
                    p,
                    _iNetmask,
                    label: '子网掩码',
                    hint: '255.255.255.0',
                    helper: '一般保持 255.255.255.0',
                    keyboardType:
                        const TextInputType.numberWithOptions(decimal: true),
                    formatters: [
                      FilteringTextInputFormatter.allow(RegExp(r'[0-9.]')),
                    ],
                  ),
                  const SizedBox(height: 16),
                  _buildField(
                    p,
                    _iMtu,
                    label: 'MTU',
                    hint: '1300',
                    helper: '推荐 1300',
                    keyboardType: TextInputType.number,
                    formatters: [FilteringTextInputFormatter.digitsOnly],
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildField(
    _Palette p,
    int index, {
    required String label,
    required String hint,
    required String helper,
    TextInputType? keyboardType,
    List<TextInputFormatter>? formatters,
    bool password = false,
  }) {
    final locked = _locked;
    final error = _errors[index];
    return Column(
      key: _fieldKeys[index],
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          label,
          style: TextStyle(
            fontSize: 14.5,
            fontWeight: FontWeight.w600,
            color: p.text,
          ),
        ),
        const SizedBox(height: 8),
        TextField(
          controller: _ctrls[index],
          focusNode: _focusNodes[index],
          enabled: !locked,
          obscureText: password ? _obscureKey : false,
          keyboardType: keyboardType,
          inputFormatters: formatters,
          textInputAction:
              index == _iMtu ? TextInputAction.done : TextInputAction.next,
          onSubmitted:
              index == _iMtu ? (_) => _focusNodes[index].unfocus() : null,
          style: TextStyle(fontSize: 15.5, color: p.text, height: 1.25),
          cursorColor: MyTheme.accent,
          decoration: InputDecoration(
            isDense: true,
            filled: true,
            fillColor: p.inputFill,
            hintText: hint,
            hintStyle: TextStyle(
              fontSize: 15,
              color: p.hint,
              fontWeight: FontWeight.w400,
            ),
            contentPadding:
                const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
            suffixIcon: password
                ? IconButton(
                    onPressed: locked
                        ? null
                        : () => setState(() => _obscureKey = !_obscureKey),
                    icon: Icon(
                      _obscureKey
                          ? Icons.visibility_outlined
                          : Icons.visibility_off_outlined,
                      size: 20,
                      color: p.subText,
                    ),
                    tooltip: _obscureKey ? '显示密钥' : '隐藏密钥',
                    splashRadius: 20,
                    padding: EdgeInsets.zero,
                  )
                : null,
            suffixIconConstraints:
                const BoxConstraints(minWidth: 44, minHeight: 42),
            enabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(11),
              borderSide: BorderSide(
                color: error != null ? p.danger : p.inputBorder,
                width: 1,
              ),
            ),
            focusedBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(11),
              borderSide: BorderSide(
                color: error != null ? p.danger : MyTheme.accent,
                width: 1.5,
              ),
            ),
            disabledBorder: OutlineInputBorder(
              borderRadius: BorderRadius.circular(11),
              borderSide: BorderSide(color: p.inputBorder, width: 1),
            ),
          ),
        ),
        const SizedBox(height: 6),
        Text(
          error ?? helper,
          style: TextStyle(
            fontSize: 12,
            color: error != null ? p.danger : p.subText,
            height: 1.3,
          ),
        ),
      ],
    );
  }
}

class _Palette {
  _Palette(BuildContext context)
      : dark = Theme.of(context).brightness == Brightness.dark;

  final bool dark;

  Color get bg => dark ? const Color(0xFF18191E) : const Color(0xFFF0F0F0);
  Color get card => dark ? const Color(0xFF24252B) : Colors.white;
  Color get text => dark ? const Color(0xFFF0F0F0) : const Color(0xFF1C1C1E);
  Color get subText => dark ? const Color(0xFF9A9AA0) : const Color(0xFF6C6C70);
  Color get divider => dark ? const Color(0xFF33343C) : const Color(0xFFE5E5EA);
  Color get inputFill =>
      dark ? const Color(0xFF1B1B1F) : const Color(0xFFF2F2F7);
  Color get inputBorder =>
      dark ? const Color(0xFF3A3B42) : const Color(0xFFD9D9DE);
  Color get hint => dark ? const Color(0xFF8E8E93) : const Color(0xFF8A8A8E);
  Color get danger => dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
}
