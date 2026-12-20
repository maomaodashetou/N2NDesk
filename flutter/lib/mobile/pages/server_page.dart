import 'dart:async';

import 'package:flutter/cupertino.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:provider/provider.dart';

import '../../common.dart';
import '../../consts.dart';
import '../../models/platform_model.dart';
import '../../models/server_model.dart';
import 'home_page.dart';

class ServerPage extends StatefulWidget implements PageShape {
  @override
  final String title = '共享屏幕';

  @override
  final Widget icon = const Icon(Icons.mobile_screen_share);

  @override
  final List<Widget> appBarActions = const [];

  ServerPage({Key? key}) : super(key: key);

  @override
  State<ServerPage> createState() => _ServerPageState();
}

class _ServerPageState extends State<ServerPage> {
  Timer? _updateTimer;
  bool _passwordSet = false;

  @override
  void initState() {
    super.initState();
    _updateTimer = periodic_immediate(const Duration(seconds: 3), () async {
      await gFFI.serverModel.fetchID();
      await _refreshPasswordState();
    });
    gFFI.serverModel.checkAndroidPermission();
    _ensureFixedPasswordMode();
    _refreshPasswordState();
    checkService();
  }

  @override
  void dispose() {
    _updateTimer?.cancel();
    super.dispose();
  }

  /// 始终强制使用固定密码校验并关闭“点击接受”与一次性密码：
  /// 即使配置被外部改动或尚未设置固定密码，也不存在免密/临时密码放行通道。
  /// 未设置固定密码时，页面会在启动服务前引导用户先完成设置。
  Future<void> _ensureFixedPasswordMode() async {
    try {
      if (!isOptionFixed(kOptionVerificationMethod)) {
        final vm = await bind.mainGetOption(key: kOptionVerificationMethod);
        if (vm != kUsePermanentPassword) {
          await bind.mainSetOption(
              key: kOptionVerificationMethod, value: kUsePermanentPassword);
        }
      }
      if (!isOptionFixed(kOptionApproveMode)) {
        final am = await bind.mainGetOption(key: kOptionApproveMode);
        if (am != 'password') {
          await bind.mainSetOption(key: kOptionApproveMode, value: 'password');
        }
      }
      await gFFI.serverModel.updatePasswordModel();
    } catch (_) {}
  }

  Future<void> _refreshPasswordState() async {
    try {
      final v = await bind.mainGetCommon(key: "permanent-password-set");
      final set = v == "true";
      if (mounted && set != _passwordSet) {
        setState(() {
          _passwordSet = set;
        });
      }
    } catch (_) {}
  }

  Future<bool> _applyFixedPassword(String pass) async {
    bool ok = false;
    try {
      ok = await bind.mainSetPermanentPasswordWithResult(password: pass);
    } catch (_) {
      ok = false;
    }
    if (ok) {
      await _ensureFixedPasswordMode();
      await _refreshPasswordState();
    }
    return ok;
  }

  Future<void> _openPasswordDialog() async {
    final ok = await showDialog<bool>(
      context: context,
      barrierColor: Colors.black54,
      builder: (_) => _PasswordDialog(
        isModify: _passwordSet,
        onSet: _applyFixedPassword,
      ),
    );
    if (ok == true && mounted) {
      _toast('固定密码已保存');
    }
  }

  /// 启动服务前必须已设置固定密码；未设置时引导用户先设置，杜绝免密连接。
  Future<void> _onStartStopPressed(ServerModel serverModel) async {
    if (serverModel.isStart) {
      await serverModel.toggleService();
      return;
    }
    await _refreshPasswordState();
    if (!_passwordSet) {
      HapticFeedback.selectionClick();
      final go = await showCupertinoDialog<bool>(
        context: context,
        barrierDismissible: true,
        builder: (ctx) => CupertinoAlertDialog(
          title: const Text('尚未设置固定密码'),
          content: const Text(
            '为防止未授权访问，请先设置固定密码，再启动共享屏幕服务。未设置固定密码时，任何人都无法连接本机。',
          ),
          actions: [
            CupertinoDialogAction(
              onPressed: () => Navigator.of(ctx).pop(false),
              child: const Text('取消'),
            ),
            CupertinoDialogAction(
              isDefaultAction: true,
              onPressed: () => Navigator.of(ctx).pop(true),
              child: const Text('去设置'),
            ),
          ],
        ),
      );
      if (go == true && mounted) {
        await _openPasswordDialog();
      }
      return;
    }
    await serverModel.toggleService();
  }

  @override
  Widget build(BuildContext context) {
    return ChangeNotifierProvider.value(
      value: gFFI.serverModel,
      child: Consumer<ServerModel>(
        builder: (context, serverModel, child) {
          final p = _Palette(context);
          return ColoredBox(
            color: p.bg,
            child: SingleChildScrollView(
              controller: gFFI.serverModel.controller,
              padding: EdgeInsets.only(
                top: 4,
                bottom: 100 + MediaQuery.of(context).padding.bottom,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _sectionTitle('服务状态', p),
                  _buildServiceCard(context, serverModel, p),
                  _sectionTitle('本机信息', p),
                  _buildDeviceCard(context, serverModel, p),
                  _sectionTitle('权限', p),
                  _buildPermissionCard(context, serverModel, p),
                ],
              ),
            ),
          );
        },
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

  Widget _buildServiceCard(
      BuildContext context, ServerModel serverModel, _Palette p) {
    final running = serverModel.isStart;
    final hideStopService = isAndroid &&
        bind.mainGetBuildinOption(key: kOptionHideStopService) == 'Y';
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: Container(
        decoration: BoxDecoration(
          color: p.card,
          borderRadius: BorderRadius.circular(16),
        ),
        padding: const EdgeInsets.all(16),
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
                    color: running
                        ? const Color(0xFF34C759)
                        : (p.dark
                            ? const Color(0xFF8E8E93)
                            : const Color(0xFFB0B0B5)),
                  ),
                ),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        running ? '服务运行中' : '服务未运行',
                        style: TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w600,
                          color: p.text,
                        ),
                      ),
                      const SizedBox(height: 3),
                      Text(
                        running
                            ? '本机已可被远程控制'
                            : (_passwordSet
                                ? '启动服务后即可接受远程控制连接'
                                : '请先设置固定密码，再启动服务'),
                        style: TextStyle(fontSize: 12.5, color: p.subText),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 14),
            if (!running || !hideStopService)
              SizedBox(
                height: 46,
                child: ElevatedButton(
                  onPressed: () => _onStartStopPressed(serverModel),
                  style: ElevatedButton.styleFrom(
                    elevation: 0,
                    backgroundColor: running
                        ? (p.dark
                            ? const Color(0xFF3A1D1F)
                            : const Color(0xFFFFE5E5))
                        : MyTheme.accent,
                    foregroundColor: running ? p.danger : Colors.white,
                    shape: RoundedRectangleBorder(
                      borderRadius: BorderRadius.circular(11),
                    ),
                    textStyle: const TextStyle(
                      fontSize: 15.5,
                      fontWeight: FontWeight.w600,
                    ),
                  ),
                  child: Text(running ? '停止服务' : '启动服务'),
                ),
              ),
          ],
        ),
      ),
    );
  }

  Widget _buildDeviceCard(
      BuildContext context, ServerModel serverModel, _Palette p) {
    final id = serverModel.serverId.text.trim();
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(16),
        child: Material(
          color: p.card,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _infoRow(context, p, '设备 ID', id, id.isNotEmpty),
              Padding(
                padding: const EdgeInsets.only(left: 16),
                child: Container(height: 0.6, color: p.divider),
              ),
              _passwordRow(context, p),
            ],
          ),
        ),
      ),
    );
  }

  Widget _infoRow(BuildContext context, _Palette p, String label, String value,
      bool copyable) {
    return SizedBox(
      height: 54,
      child: Padding(
        padding: const EdgeInsets.only(left: 16, right: 6),
        child: Row(
          children: [
            Text(label, style: TextStyle(fontSize: 15, color: p.subText)),
            const SizedBox(width: 12),
            Expanded(
              child: Text(
                value.isEmpty ? '—' : value,
                textAlign: TextAlign.right,
                overflow: TextOverflow.ellipsis,
                style: TextStyle(
                  fontSize: 16,
                  fontWeight: FontWeight.w600,
                  color: p.text,
                  letterSpacing: 0.5,
                ),
              ),
            ),
            IconButton(
              onPressed: copyable ? () => _copy(context, value) : null,
              icon: Icon(
                Icons.copy_outlined,
                size: 18,
                color: copyable ? p.subText : Colors.transparent,
              ),
              tooltip: '复制',
              splashRadius: 18,
            ),
          ],
        ),
      ),
    );
  }

  Widget _passwordRow(BuildContext context, _Palette p) {
    return SizedBox(
      height: 54,
      child: Padding(
        padding: const EdgeInsets.only(left: 16, right: 8),
        child: Row(
          children: [
            Text('固定密码', style: TextStyle(fontSize: 15, color: p.subText)),
            const SizedBox(width: 12),
            Expanded(
              child: Text(
                _passwordSet ? '已设置' : '未设置',
                textAlign: TextAlign.right,
                style: TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w500,
                  color: _passwordSet ? p.text : p.subText,
                ),
              ),
            ),
            const SizedBox(width: 2),
            TextButton(
              onPressed: _openPasswordDialog,
              style: TextButton.styleFrom(
                foregroundColor: MyTheme.accent,
                padding:
                    const EdgeInsets.symmetric(horizontal: 10, vertical: 8),
                minimumSize: const Size(0, 36),
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                textStyle: const TextStyle(
                  fontSize: 15,
                  fontWeight: FontWeight.w500,
                ),
              ),
              child: Text(_passwordSet ? '修改' : '设置'),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildPermissionCard(
      BuildContext context, ServerModel serverModel, _Palette p) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(16),
        child: Material(
          color: p.card,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              _permissionRow(
                p,
                title: '屏幕捕获',
                subtitle: '允许他人查看本机屏幕',
                value: serverModel.mediaOk,
                onPressed: () => _onStartStopPressed(serverModel),
              ),
              Padding(
                padding: const EdgeInsets.only(left: 16),
                child: Container(height: 0.6, color: p.divider),
              ),
              _permissionRow(
                p,
                title: '输入控制',
                subtitle: '允许他人使用鼠标和键盘操作本机',
                value: serverModel.inputOk,
                onPressed: () => serverModel.toggleInput(),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget _permissionRow(
    _Palette p, {
    required String title,
    required String subtitle,
    required bool value,
    required VoidCallback onPressed,
  }) {
    return Semantics(
      toggled: value,
      label: title,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: () {
          HapticFeedback.selectionClick();
          onPressed();
        },
        child: SizedBox(
          height: 60,
          child: Padding(
            padding: const EdgeInsets.only(left: 16, right: 8),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: TextStyle(fontSize: 15.5, color: p.text),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        subtitle,
                        style: TextStyle(fontSize: 12, color: p.subText),
                      ),
                    ],
                  ),
                ),
                IgnorePointer(
                  child: Transform.scale(
                    scale: 0.86,
                    child: CupertinoSwitch(
                      value: value,
                      onChanged: (_) => onPressed(),
                      activeTrackColor: const Color(0xFF34C759),
                      inactiveTrackColor: p.dark
                          ? const Color(0xFF3A3B42)
                          : const Color(0xFFD9D9DE),
                      thumbColor: Colors.white,
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }

  void _copy(BuildContext context, String value) {
    if (value.isEmpty) return;
    HapticFeedback.selectionClick();
    Clipboard.setData(ClipboardData(text: value));
    _toast('已复制');
  }

  void _toast(String text) {
    if (!mounted) return;
    final messenger = ScaffoldMessenger.maybeOf(context);
    if (messenger == null) return;
    messenger.hideCurrentSnackBar();
    messenger.showSnackBar(
      SnackBar(
        content: Text(text, style: const TextStyle(fontSize: 14)),
        behavior: SnackBarBehavior.floating,
        backgroundColor: Theme.of(context).brightness == Brightness.dark
            ? const Color(0xFF3A3B42)
            : const Color(0xFF2C2C2E),
        duration: const Duration(seconds: 2),
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(22)),
        margin: EdgeInsets.fromLTRB(
            20, 0, 20, 92 + MediaQuery.of(context).padding.bottom),
      ),
    );
  }
}

class _PasswordDialog extends StatefulWidget {
  const _PasswordDialog({required this.isModify, required this.onSet});

  final bool isModify;
  final Future<bool> Function(String password) onSet;

  @override
  State<_PasswordDialog> createState() => _PasswordDialogState();
}

class _PasswordDialogState extends State<_PasswordDialog> {
  final _passCtrl = TextEditingController();
  final _confirmCtrl = TextEditingController();
  bool _obscurePass = true;
  bool _obscureConfirm = true;
  bool _submitting = false;
  String _error = '';

  @override
  void dispose() {
    _passCtrl.dispose();
    _confirmCtrl.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_submitting) return;
    final pass = _passCtrl.text.trim();
    if (pass.isEmpty) {
      setState(() => _error = '请输入固定密码');
      return;
    }
    if (_confirmCtrl.text.trim() != pass) {
      setState(() => _error = '两次输入的密码不一致');
      return;
    }
    setState(() {
      _submitting = true;
      _error = '';
    });
    bool ok = false;
    try {
      ok = await widget.onSet(pass);
    } catch (_) {
      ok = false;
    }
    if (!mounted) return;
    if (!ok) {
      setState(() {
        _submitting = false;
        _error = '设置失败，请重试';
      });
      return;
    }
    Navigator.of(context).pop(true);
  }

  InputDecoration _decoration(_Palette p, String label) {
    final border = OutlineInputBorder(
      borderRadius: BorderRadius.circular(12),
      borderSide: BorderSide(color: p.divider),
    );
    return InputDecoration(
      labelText: label,
      labelStyle: TextStyle(color: p.subText, fontSize: 14),
      filled: true,
      fillColor: p.dark ? const Color(0xFF1B1B1F) : const Color(0xFFF2F2F7),
      isDense: true,
      contentPadding: const EdgeInsets.symmetric(horizontal: 14, vertical: 14),
      border: border,
      enabledBorder: border,
      focusedBorder: OutlineInputBorder(
        borderRadius: BorderRadius.circular(12),
        borderSide: const BorderSide(color: MyTheme.accent, width: 1.5),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final p = _Palette(context);
    return AlertDialog(
      backgroundColor: p.card,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(18)),
      titlePadding: const EdgeInsets.fromLTRB(22, 20, 22, 0),
      contentPadding: const EdgeInsets.fromLTRB(22, 14, 22, 8),
      actionsPadding: const EdgeInsets.fromLTRB(14, 0, 14, 12),
      title: Text(
        widget.isModify ? '修改固定密码' : '设置固定密码',
        style: TextStyle(
          fontSize: 17,
          fontWeight: FontWeight.w600,
          color: p.text,
        ),
      ),
      content: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Text(
              '密码长度不限，可包含字母、数字和符号。设置后，其他设备使用设备 ID 和该密码即可连接本机。',
              style: TextStyle(fontSize: 12.5, color: p.subText, height: 1.45),
            ),
            const SizedBox(height: 16),
            TextField(
              controller: _passCtrl,
              obscureText: _obscurePass,
              autocorrect: false,
              enableSuggestions: false,
              keyboardType: TextInputType.visiblePassword,
              textInputAction: TextInputAction.next,
              style: TextStyle(fontSize: 15, color: p.text),
              decoration: _decoration(p, '固定密码').copyWith(
                suffixIcon: IconButton(
                  onPressed: () => setState(() => _obscurePass = !_obscurePass),
                  icon: Icon(
                    _obscurePass
                        ? Icons.visibility_outlined
                        : Icons.visibility_off_outlined,
                    size: 20,
                    color: p.subText,
                  ),
                ),
              ),
              onChanged: (_) {
                if (_error.isNotEmpty) setState(() => _error = '');
              },
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _confirmCtrl,
              obscureText: _obscureConfirm,
              autocorrect: false,
              enableSuggestions: false,
              keyboardType: TextInputType.visiblePassword,
              textInputAction: TextInputAction.done,
              style: TextStyle(fontSize: 15, color: p.text),
              decoration: _decoration(p, '确认密码').copyWith(
                suffixIcon: IconButton(
                  onPressed: () =>
                      setState(() => _obscureConfirm = !_obscureConfirm),
                  icon: Icon(
                    _obscureConfirm
                        ? Icons.visibility_outlined
                        : Icons.visibility_off_outlined,
                    size: 20,
                    color: p.subText,
                  ),
                ),
              ),
              onChanged: (_) {
                if (_error.isNotEmpty) setState(() => _error = '');
              },
              onSubmitted: (_) => _submit(),
            ),
            if (_error.isNotEmpty)
              Padding(
                padding: const EdgeInsets.only(top: 10),
                child: Text(
                  _error,
                  style: TextStyle(fontSize: 13, color: p.danger),
                ),
              ),
          ],
        ),
      ),
      actions: [
        TextButton(
          onPressed: _submitting ? null : () => Navigator.of(context).pop(),
          style: TextButton.styleFrom(foregroundColor: p.subText),
          child: const Text('取消', style: TextStyle(fontSize: 15)),
        ),
        ElevatedButton(
          onPressed: _submitting ? null : _submit,
          style: ElevatedButton.styleFrom(
            elevation: 0,
            backgroundColor: MyTheme.accent,
            foregroundColor: Colors.white,
            disabledBackgroundColor: MyTheme.accent.withOpacity(0.5),
            disabledForegroundColor: Colors.white70,
            padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 10),
            shape: RoundedRectangleBorder(
              borderRadius: BorderRadius.circular(10),
            ),
            textStyle: const TextStyle(
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
          child: Text(_submitting ? '保存中…' : '保存'),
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
  Color get danger => dark ? const Color(0xFFFF453A) : const Color(0xFFFF3B30);
}

class ClientInfo extends StatelessWidget {
  final Client client;
  ClientInfo(this.client);

  @override
  Widget build(BuildContext context) {
    final p = _Palette(context);
    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Row(
        children: [
          Padding(
            padding: const EdgeInsets.only(right: 12),
            child: _buildAvatar(context),
          ),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  client.name,
                  style: TextStyle(
                    fontSize: 16,
                    fontWeight: FontWeight.w600,
                    color: p.text,
                  ),
                ),
                const SizedBox(height: 2),
                Text(
                  client.peerId,
                  style: TextStyle(fontSize: 11, color: p.subText),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildAvatar(BuildContext context) {
    final fallback = CircleAvatar(
      backgroundColor: str2color(client.name,
          Theme.of(context).brightness == Brightness.light ? 255 : 150),
      child: Text(client.name.isNotEmpty ? client.name[0] : '?'),
    );
    return buildAvatarWidget(
          avatar: client.avatar,
          size: 40,
          fallback: fallback,
        ) ??
        fallback;
  }
}

void checkService() async {
  gFFI.invokeMethod("check_service");
  // for Android 10/11, request MANAGE_EXTERNAL_STORAGE permission from system setting page
  if (AndroidPermissionManager.isWaitingFile() && !gFFI.serverModel.fileOk) {
    AndroidPermissionManager.complete(kManageExternalStorage,
        await AndroidPermissionManager.check(kManageExternalStorage));
    debugPrint("file permission finished");
  }
}

void androidChannelInit() {
  gFFI.setMethodCallHandler((method, arguments) {
    debugPrint("flutter got android msg,$method,$arguments");
    try {
      switch (method) {
        case "start_capture":
          {
            gFFI.dialogManager.dismissAll();
            gFFI.serverModel.updateClientState();
            break;
          }
        case "on_state_changed":
          {
            var name = arguments["name"] as String;
            var value = arguments["value"] as String == "true";
            debugPrint("from jvm:on_state_changed,$name:$value");
            gFFI.serverModel.changeStatue(name, value);
            break;
          }
        case "on_android_permission_result":
          {
            var type = arguments["type"] as String;
            var result = arguments["result"] as bool;
            AndroidPermissionManager.complete(type, result);
            break;
          }
        case "on_media_projection_canceled":
          {
            gFFI.serverModel.stopService();
            break;
          }
        case "msgbox":
          {
            var type = arguments["type"] as String;
            var title = arguments["title"] as String;
            var text = arguments["text"] as String;
            var link = (arguments["link"] ?? '') as String;
            msgBox(gFFI.sessionId, type, title, text, link, gFFI.dialogManager);
            break;
          }
        case "stop_service":
          {
            print(
                "stop_service by kotlin, isStart:${gFFI.serverModel.isStart}");
            if (gFFI.serverModel.isStart) {
              gFFI.serverModel.stopService();
            }
            break;
          }
      }
    } catch (e) {
      debugPrintStack(label: "MethodCallHandler err:$e");
    }
    return "";
  });
}
