import 'package:flutter/material.dart';
import 'package:flutter/cupertino.dart';
import 'package:flutter/services.dart';

import '../../common.dart';
import '../../consts.dart';
import 'home_page.dart';

enum KeepScreenOn {
  never,
  duringControlled,
  serviceOn,
}

KeepScreenOn optionToKeepScreenOn(String value) {
  switch (value) {
    case 'never':
      return KeepScreenOn.never;
    case 'service-on':
      return KeepScreenOn.serviceOn;
    default:
      return KeepScreenOn.duringControlled;
  }
}

class SettingsPage extends StatefulWidget implements PageShape {
  @override
  final String title = '设置';

  @override
  final Widget icon = const Icon(Icons.settings_outlined);

  @override
  final List<Widget> appBarActions = const [];

  SettingsPage({Key? key}) : super(key: key);

  @override
  State<SettingsPage> createState() => _SettingsState();
}

class _SettingsState extends State<SettingsPage> {
  static const MethodChannel _aliveChannel = MethodChannel('n2ndesk/n2n');
  ThemeMode _themeMode = ThemeMode.system;
  bool _enableHardwareCodec = true;
  bool _hardwareCodecFixed = false;
  String _screenMode = 'bright';
  bool _keepAlive = true;
  bool _floating = true;
  bool _aliveUpdating = false;
  bool _aliveTouched = false;

  void _showSnack(String text) {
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

  String get _screenModeLabel {
    switch (_screenMode) {
      case 'bright':
        return '常亮';
      case 'dim':
        return '暗屏不熄';
      default:
        return '关闭';
    }
  }

  String get _screenModeSubtitle {
    switch (_screenMode) {
      case 'bright':
        return '保持屏幕常亮，不自动熄灭';
      case 'dim':
        return '屏幕变暗但不熄灭、不锁屏，长时间放置也能远控';
      default:
        return '不干预系统息屏与锁屏';
    }
  }

  @override
  void initState() {
    super.initState();
    _themeMode = MyTheme.getThemeModePreference();
    _enableHardwareCodec = mainGetBoolOptionSync(kOptionEnableHwcodec);
    _hardwareCodecFixed = isOptionFixed(kOptionEnableHwcodec);
    _loadAliveConfig();
  }

  Future<void> _loadAliveConfig() async {
    try {
      final r = await _aliveChannel
          .invokeMapMethod<String, dynamic>('getAliveConfig');
      if (r != null && mounted && !_aliveTouched) {
        setState(() {
          final mode = r['screen_mode'];
          if (mode == 'bright' || mode == 'dim' || mode == 'off') {
            _screenMode = mode as String;
          } else {
            _screenMode = r['keep_screen'] == false ? 'off' : 'bright';
          }
          _keepAlive = r['keep_alive'] != false;
          _floating = r['floating'] != false;
        });
      }
    } catch (_) {}
  }

  Future<void> _setAlive(String key, Object value) async {
    if (_aliveUpdating) return;
    _aliveTouched = true;
    _aliveUpdating = true;
    final prevMode = _screenMode;
    final prevKeepAlive = _keepAlive;
    final prevFloating = _floating;
    setState(() {
      if (key == 'screen_mode' && value is String) _screenMode = value;
      if (key == 'keep_alive' && value is bool) _keepAlive = value;
      if (key == 'floating' && value is bool) _floating = value;
    });
    try {
      final r = await _aliveChannel
          .invokeMapMethod<String, dynamic>('setAliveConfig', {
        'screen_mode': _screenMode,
        'keep_alive': _keepAlive,
        'floating': _floating,
      });
      if (r == null) {
        throw StateError('empty config response');
      }
      if (mounted) {
        setState(() {
          final mode = r['screen_mode'];
          if (mode == 'bright' || mode == 'dim' || mode == 'off') {
            _screenMode = mode as String;
          }
          _keepAlive = r['keep_alive'] != false;
          _floating = r['floating'] != false;
        });
        if (key == 'floating' &&
            value == true &&
            r['overlay_granted'] == false) {
          _showSnack('请在系统设置中允许“显示在其他应用上层”，返回后悬浮球会自动出现');
        }
      }
    } catch (_) {
      if (mounted) {
        setState(() {
          _screenMode = prevMode;
          _keepAlive = prevKeepAlive;
          _floating = prevFloating;
        });
        _showSnack('设置失败，请重试');
      }
    } finally {
      _aliveUpdating = false;
    }
  }

  Future<void> _pickScreenMode() async {
    await showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      backgroundColor: Colors.transparent,
      builder: (ctx) {
        final bp = _Palette(ctx);
        Widget option(String value, String label, String desc) {
          final selected = _screenMode == value;
          return InkWell(
            onTap: () {
              HapticFeedback.selectionClick();
              Navigator.of(ctx).pop();
              _setAlive('screen_mode', value);
            },
            child: Padding(
              padding: const EdgeInsets.fromLTRB(18, 14, 16, 14),
              child: Row(
                children: [
                  Expanded(
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Text(
                          label,
                          style: TextStyle(
                            fontSize: 16,
                            fontWeight:
                                selected ? FontWeight.w600 : FontWeight.w400,
                            color: bp.text,
                          ),
                        ),
                        const SizedBox(height: 3),
                        Text(
                          desc,
                          style: TextStyle(fontSize: 12.5, color: bp.subText),
                        ),
                      ],
                    ),
                  ),
                  if (selected)
                    const Icon(
                      Icons.check_rounded,
                      size: 20,
                      color: MyTheme.accent,
                    ),
                ],
              ),
            ),
          );
        }

        Widget divider() => Padding(
              padding: const EdgeInsets.only(left: 18),
              child: Container(height: 0.6, color: bp.divider),
            );

        return SafeArea(
          top: false,
          child: Material(
            color: bp.card,
            borderRadius: const BorderRadius.vertical(
              top: Radius.circular(20),
            ),
            clipBehavior: Clip.antiAlias,
            child: SingleChildScrollView(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Center(
                    child: Container(
                      margin: const EdgeInsets.only(top: 8, bottom: 6),
                      width: 36,
                      height: 5,
                      decoration: BoxDecoration(
                        color: bp.divider,
                        borderRadius: BorderRadius.circular(3),
                      ),
                    ),
                  ),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(18, 8, 18, 6),
                    child: Text(
                      '屏幕保持',
                      style: TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w600,
                        color: bp.text,
                      ),
                    ),
                  ),
                  option('bright', '常亮', '保持屏幕常亮，不自动熄灭'),
                  divider(),
                  option('dim', '暗屏不熄', '屏幕变暗但不熄灭、不锁屏，长时间放置也能远控'),
                  divider(),
                  option('off', '关闭', '不干预系统息屏与锁屏'),
                  Padding(
                    padding: const EdgeInsets.fromLTRB(18, 12, 18, 16),
                    child: Text(
                      '提示：普通应用无法在熄屏时绕过系统锁屏，暗屏不熄可让屏幕保持微亮且不触发锁屏。',
                      style: TextStyle(
                        fontSize: 12,
                        color: bp.subText,
                        height: 1.4,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        );
      },
    );
  }

  Future<void> _setTheme(ThemeMode mode) async {
    if (_themeMode == mode) return;
    final prev = _themeMode;
    HapticFeedback.selectionClick();
    setState(() => _themeMode = mode);
    try {
      await MyTheme.changeDarkMode(mode);
    } catch (_) {
      if (mounted) setState(() => _themeMode = prev);
    }
    if (mounted) {
      setState(() => _themeMode = MyTheme.getThemeModePreference());
    }
  }

  Future<void> _setHardwareCodec(bool value) async {
    if (_hardwareCodecFixed) return;
    await mainSetBoolOption(kOptionEnableHwcodec, value);
    final newValue = await mainGetBoolOption(kOptionEnableHwcodec);
    if (mounted) {
      setState(() => _enableHardwareCodec = newValue);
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
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _SectionTitle('外观', p),
            _GroupCard(
              p: p,
              children: [
                _SelectRow(
                  label: '跟随系统',
                  selected: _themeMode == ThemeMode.system,
                  p: p,
                  onTap: () => _setTheme(ThemeMode.system),
                ),
                _Divider(p: p),
                _SelectRow(
                  label: '浅色',
                  selected: _themeMode == ThemeMode.light,
                  p: p,
                  onTap: () => _setTheme(ThemeMode.light),
                ),
                _Divider(p: p),
                _SelectRow(
                  label: '深色',
                  selected: _themeMode == ThemeMode.dark,
                  p: p,
                  onTap: () => _setTheme(ThemeMode.dark),
                ),
              ],
            ),
            _SectionTitle('运行', p),
            _GroupCard(
              p: p,
              children: [
                _ActionRow(
                  label: '屏幕保持',
                  subtitle: _screenModeSubtitle,
                  value: _screenModeLabel,
                  p: p,
                  onTap: _pickScreenMode,
                ),
                _Divider(p: p),
                _SwitchRow(
                  label: '后台保活',
                  subtitle: '常驻服务、保持网络与 CPU 唤醒，防止休眠断连',
                  value: _keepAlive,
                  p: p,
                  onChanged: (v) => _setAlive('keep_alive', v),
                ),
                _Divider(p: p),
                _SwitchRow(
                  label: '悬浮窗',
                  subtitle: '在其他应用上层显示可拖动悬浮球，点击回到 N2NDesk',
                  value: _floating,
                  p: p,
                  onChanged: (v) => _setAlive('floating', v),
                ),
              ],
            ),
            _SectionTitle('性能', p),
            _GroupCard(
              p: p,
              children: [
                _SwitchRow(
                  label: '硬件解码',
                  subtitle: '使用硬件加速解码视频，通常保持开启',
                  value: _enableHardwareCodec,
                  p: p,
                  onChanged:
                      _hardwareCodecFixed ? null : (v) => _setHardwareCodec(v),
                ),
              ],
            ),
            _SectionTitle('关于', p),
            _GroupCard(
              p: p,
              children: [
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
                  child: Row(
                    children: [
                      Expanded(
                        child: Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              'N2NDesk',
                              style: TextStyle(
                                fontSize: 16,
                                fontWeight: FontWeight.w600,
                                color: p.text,
                              ),
                            ),
                            const SizedBox(height: 3),
                            Text(
                              '版本 ${version.isEmpty ? '—' : version}',
                              style: TextStyle(fontSize: 13, color: p.subText),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
                _Divider(p: p),
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 12, 16, 14),
                  child: Text(
                    '基于 RustDesk 与 N2N 的局域网远程桌面工具。\n在电脑端输入本机 N2N 直连地址和密码即可远控。',
                    style: TextStyle(
                      fontSize: 13,
                      color: p.subText,
                      height: 1.45,
                    ),
                  ),
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _SectionTitle extends StatelessWidget {
  const _SectionTitle(this.text, this.p);

  final String text;
  final _Palette p;

  @override
  Widget build(BuildContext context) {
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
}

class _GroupCard extends StatelessWidget {
  const _GroupCard({required this.p, required this.children});

  final _Palette p;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 16),
      child: ClipRRect(
        borderRadius: BorderRadius.circular(16),
        child: Material(
          color: p.card,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: children,
          ),
        ),
      ),
    );
  }
}

class _Divider extends StatelessWidget {
  const _Divider({required this.p});

  final _Palette p;

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(left: 16),
      child: Container(height: 0.6, color: p.divider),
    );
  }
}

class _SelectRow extends StatelessWidget {
  const _SelectRow({
    required this.label,
    required this.selected,
    required this.p,
    required this.onTap,
  });

  final String label;
  final bool selected;
  final _Palette p;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: () {
        HapticFeedback.selectionClick();
        onTap();
      },
      child: SizedBox(
        height: 52,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: Row(
            children: [
              Expanded(
                child: Text(
                  label,
                  style: TextStyle(fontSize: 15.5, color: p.text),
                ),
              ),
              if (selected)
                const Icon(
                  Icons.check_rounded,
                  size: 20,
                  color: MyTheme.accent,
                ),
            ],
          ),
        ),
      ),
    );
  }
}

class _ActionRow extends StatelessWidget {
  const _ActionRow({
    required this.label,
    required this.subtitle,
    required this.value,
    required this.p,
    required this.onTap,
  });

  final String label;
  final String subtitle;
  final String value;
  final _Palette p;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return InkWell(
      onTap: onTap,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(16, 11, 10, 11),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    label,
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
            const SizedBox(width: 8),
            Text(
              value,
              style: TextStyle(
                fontSize: 14.5,
                fontWeight: FontWeight.w500,
                color: p.subText,
              ),
            ),
            Icon(Icons.chevron_right_rounded, size: 20, color: p.subText),
          ],
        ),
      ),
    );
  }
}

class _SwitchRow extends StatelessWidget {
  const _SwitchRow({
    required this.label,
    required this.subtitle,
    required this.value,
    required this.p,
    required this.onChanged,
  });

  final String label;
  final String subtitle;
  final bool value;
  final _Palette p;
  final ValueChanged<bool>? onChanged;

  @override
  Widget build(BuildContext context) {
    final enabled = onChanged != null;
    return Semantics(
      toggled: value,
      enabled: enabled,
      label: label,
      child: GestureDetector(
        behavior: HitTestBehavior.opaque,
        onTap: enabled
            ? () {
                HapticFeedback.selectionClick();
                onChanged!(!value);
              }
            : null,
        child: SizedBox(
          height: 58,
          child: Opacity(
            opacity: enabled ? 1.0 : 0.55,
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
                          label,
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
                        onChanged: onChanged,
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
      ),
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
}
