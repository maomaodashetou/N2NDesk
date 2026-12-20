import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:flutter_svg/flutter_svg.dart';
import 'package:rustdesk_lan/mobile/pages/n2n_page.dart';
import 'package:rustdesk_lan/mobile/pages/server_page.dart';
import 'package:rustdesk_lan/mobile/pages/settings_page.dart';
import 'package:rustdesk_lan/web/settings_page.dart';

import '../../common.dart';
import '../../models/platform_model.dart';
import '../../models/state_model.dart';
import 'connection_page.dart';

abstract class PageShape extends Widget {
  final String title = "";
  final Widget icon = Icon(null);
  final List<Widget> appBarActions = [];
}

class HomePage extends StatefulWidget {
  static final homeKey = GlobalKey<HomePageState>();

  HomePage() : super(key: homeKey);

  @override
  HomePageState createState() => HomePageState();
}

class HomePageState extends State<HomePage> with WidgetsBindingObserver {
  var _selectedIndex = 0;
  int get selectedIndex => _selectedIndex;
  final List<PageShape> _pages = [];

  bool get isChatPageCurrentTab => false;

  void refreshPages() {
    setState(() {
      initPages();
    });
  }

  void _applyEdgeToEdge() {
    if (!isAndroid && !isIOS) return;
    SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _applyEdgeToEdge();
    initPages();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed) return;
    // Only restore the main page chrome when HomePage itself is the visible route.
    final route = ModalRoute.of(context);
    if (mounted && (route == null || route.isCurrent)) {
      _applyEdgeToEdge();
      gFFI.invokeMethod("enable_soft_keyboard", true);
    }
  }

  void initPages() {
    _pages.clear();
    _pages.add(ConnectionPage(appBarActions: const []));
    _pages.add(ServerPage());
    _pages.add(N2nPage());
    _pages.add(SettingsPage());
  }

  @override
  Widget build(BuildContext context) {
    final dark = Theme.of(context).brightness == Brightness.dark;
    final pageBg = dark ? const Color(0xFF18191E) : const Color(0xFFF0F0F0);
    final titleColor = dark ? const Color(0xFFF0F0F0) : const Color(0xFF1C1C1E);
    final overlayStyle =
        (dark ? SystemUiOverlayStyle.light : SystemUiOverlayStyle.dark)
            .copyWith(
      statusBarColor: Colors.transparent,
      systemNavigationBarColor: Colors.transparent,
      systemNavigationBarDividerColor: Colors.transparent,
      systemNavigationBarIconBrightness:
          dark ? Brightness.light : Brightness.dark,
    );
    return WillPopScope(
      onWillPop: () async {
        if (_selectedIndex != 0) {
          setState(() {
            _selectedIndex = 0;
          });
        } else {
          return true;
        }
        return false;
      },
      child: AnnotatedRegion<SystemUiOverlayStyle>(
        value: overlayStyle,
        child: Scaffold(
          backgroundColor: pageBg,
          resizeToAvoidBottomInset: false,
          appBar: AppBar(
            centerTitle: true,
            elevation: 0,
            scrolledUnderElevation: 0,
            toolbarHeight: 52,
            backgroundColor: pageBg,
            foregroundColor: titleColor,
            systemOverlayStyle: overlayStyle,
            titleTextStyle: TextStyle(
              fontSize: 17,
              fontWeight: FontWeight.w600,
              letterSpacing: -0.2,
              color: titleColor,
            ),
            title: appTitle(),
            actions: _pages.elementAt(_selectedIndex).appBarActions,
          ),
          body: Stack(
            fit: StackFit.expand,
            children: <Widget>[
              // Keep all tabs mounted so inputs, scroll offsets and page state
              // survive tab switches; cross-fade only the active page.
              for (var i = 0; i < _pages.length; i++)
                AnimatedSlide(
                  offset: i == _selectedIndex
                      ? Offset.zero
                      : Offset(i < _selectedIndex ? -0.02 : 0.02, 0),
                  duration: const Duration(milliseconds: 240),
                  curve: Curves.easeOutCubic,
                  child: AnimatedOpacity(
                    opacity: i == _selectedIndex ? 1.0 : 0.0,
                    duration: const Duration(milliseconds: 200),
                    curve: Curves.easeOutCubic,
                    child: IgnorePointer(
                      ignoring: i != _selectedIndex,
                      child: ExcludeSemantics(
                        excluding: i != _selectedIndex,
                        child: TickerMode(
                          enabled: i == _selectedIndex,
                          child: _pages[i],
                        ),
                      ),
                    ),
                  ),
                ),
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                child: _AppleTabBar(
                  currentIndex: _selectedIndex,
                  dark: dark,
                  onTap: (index) {
                    if (_selectedIndex != index) {
                      HapticFeedback.selectionClick();
                      FocusManager.instance.primaryFocus?.unfocus();
                      setState(() {
                        _selectedIndex = index;
                      });
                    }
                  },
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }

  Widget appTitle() {
    return Text(bind.mainGetAppNameSync());
  }
}

/// Floating glass tab bar, designed to match Apple's iOS floating tab style.
/// The bar is rendered inside the page [Stack] so only the pill is visible;
/// no rectangular system or scaffold background is ever drawn behind it.
class _AppleTabBar extends StatelessWidget {
  const _AppleTabBar({
    required this.currentIndex,
    required this.dark,
    required this.onTap,
  });

  final int currentIndex;
  final bool dark;
  final ValueChanged<int> onTap;

  static const _tabs = <_TabSpec>[
    _TabSpec('连接', 'assets/n2_nav_connect.svg'),
    _TabSpec('共享屏幕', 'assets/n2_nav_screen.svg'),
    _TabSpec('N2N', 'assets/n2_nav_network.svg'),
    _TabSpec('设置', 'assets/n2_nav_settings.svg'),
  ];

  Alignment _alignmentFor(int index) {
    if (_tabs.length <= 1) return Alignment.center;
    return Alignment(-1 + (2.0 * index) / (_tabs.length - 1), 0);
  }

  @override
  Widget build(BuildContext context) {
    final selectedColor = dark ? const Color(0xFF6CB0FF) : MyTheme.accent;
    final unselectedColor =
        dark ? const Color(0xFF9A9AA0) : const Color(0xFF86868B);
    final indicatorColor = selectedColor.withOpacity(dark ? 0.20 : 0.11);
    final glassColors = dark
        ? const [Color(0xC7222328), Color(0xB3141418)]
        : const [Color(0xD9FFFFFF), Color(0xB8FFFFFF)];
    final borderColor =
        dark ? Colors.white.withOpacity(0.10) : Colors.white.withOpacity(0.72);
    return SafeArea(
      top: false,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(20, 0, 20, 12),
        child: DecoratedBox(
          decoration: BoxDecoration(
            borderRadius: BorderRadius.circular(33),
            boxShadow: [
              BoxShadow(
                color: Colors.black.withOpacity(dark ? 0.42 : 0.10),
                blurRadius: 28,
                offset: const Offset(0, 12),
              ),
              BoxShadow(
                color: Colors.black.withOpacity(dark ? 0.16 : 0.04),
                blurRadius: 4,
                offset: const Offset(0, 1),
              ),
            ],
          ),
          child: ClipRRect(
            borderRadius: BorderRadius.circular(33),
            child: BackdropFilter(
              filter: ui.ImageFilter.blur(sigmaX: 28, sigmaY: 28),
              child: Container(
                height: 64,
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(33),
                  gradient: LinearGradient(
                    begin: Alignment.topCenter,
                    end: Alignment.bottomCenter,
                    colors: glassColors,
                  ),
                  border: Border.all(color: borderColor, width: 0.7),
                ),
                child: LayoutBuilder(
                  builder: (context, constraints) {
                    final itemWidth = constraints.maxWidth / _tabs.length;
                    return Stack(
                      alignment: Alignment.center,
                      children: <Widget>[
                        AnimatedAlign(
                          alignment: _alignmentFor(currentIndex),
                          duration: const Duration(milliseconds: 300),
                          curve: Curves.easeOutCubic,
                          child: SizedBox(
                            width: itemWidth,
                            height: 64,
                            child: Center(
                              child: Container(
                                width: itemWidth - 12,
                                height: 50,
                                decoration: BoxDecoration(
                                  color: indicatorColor,
                                  borderRadius: BorderRadius.circular(25),
                                ),
                              ),
                            ),
                          ),
                        ),
                        Row(
                          children: List.generate(_tabs.length, (i) {
                            final tab = _tabs[i];
                            final selected = i == currentIndex;
                            final color =
                                selected ? selectedColor : unselectedColor;
                            return Expanded(
                              child: Semantics(
                                button: true,
                                selected: selected,
                                label: tab.label,
                                excludeSemantics: true,
                                child: GestureDetector(
                                  behavior: HitTestBehavior.opaque,
                                  onTap: () => onTap(i),
                                  child: SizedBox(
                                    height: 64,
                                    child: Column(
                                      mainAxisAlignment:
                                          MainAxisAlignment.center,
                                      children: <Widget>[
                                        AnimatedScale(
                                          scale: selected ? 1.0 : 0.94,
                                          duration:
                                              const Duration(milliseconds: 220),
                                          curve: Curves.easeOutCubic,
                                          child: TweenAnimationBuilder<Color?>(
                                            tween: ColorTween(end: color),
                                            duration: const Duration(
                                                milliseconds: 220),
                                            builder: (context, c, _) =>
                                                SvgPicture.asset(
                                              tab.icon,
                                              width: 22,
                                              height: 22,
                                              colorFilter: ColorFilter.mode(
                                                c ?? color,
                                                BlendMode.srcIn,
                                              ),
                                            ),
                                          ),
                                        ),
                                        const SizedBox(height: 3),
                                        TweenAnimationBuilder<Color?>(
                                          tween: ColorTween(end: color),
                                          duration:
                                              const Duration(milliseconds: 220),
                                          builder: (context, c, _) => Text(
                                            tab.label,
                                            style: TextStyle(
                                              fontSize: 10.5,
                                              height: 1.1,
                                              letterSpacing: -0.1,
                                              fontWeight: selected
                                                  ? FontWeight.w600
                                                  : FontWeight.w500,
                                              color: c ?? color,
                                            ),
                                          ),
                                        ),
                                      ],
                                    ),
                                  ),
                                ),
                              ),
                            );
                          }),
                        ),
                      ],
                    );
                  },
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _TabSpec {
  const _TabSpec(this.label, this.icon);
  final String label;
  final String icon;
}

class WebHomePage extends StatelessWidget {
  final connectionPage =
      ConnectionPage(appBarActions: <Widget>[const WebSettingsPage()]);

  @override
  Widget build(BuildContext context) {
    stateGlobal.isInMainPage = true;
    handleUnilink(context);
    return Scaffold(
      // backgroundColor: MyTheme.grayBg,
      appBar: AppBar(
        centerTitle: true,
        title: Text("${bind.mainGetAppNameSync()} (Preview)"),
        actions: connectionPage.appBarActions,
      ),
      body: connectionPage,
    );
  }

  handleUnilink(BuildContext context) {
    if (webInitialLink.isEmpty) {
      return;
    }
    final link = webInitialLink;
    webInitialLink = '';
    final splitter = ["/#/", "/#", "#/", "#"];
    var fakelink = '';
    for (var s in splitter) {
      if (link.contains(s)) {
        var list = link.split(s);
        if (list.length < 2 || list[1].isEmpty) {
          return;
        }
        list.removeAt(0);
        fakelink = "rustdesk://${list.join(s)}";
        break;
      }
    }
    if (fakelink.isEmpty) {
      return;
    }
    final uri = Uri.tryParse(fakelink);
    if (uri == null) {
      return;
    }
    final args = urlLinkToCmdArgs(uri);
    if (args == null || args.isEmpty) {
      return;
    }
    bool isFileTransfer = false;
    bool isViewCamera = false;
    bool isTerminal = false;
    String? id;
    String? password;
    for (int i = 0; i < args.length; i++) {
      switch (args[i]) {
        case '--connect':
        case '--play':
          id = args[i + 1];
          i++;
          break;
        case '--file-transfer':
          isFileTransfer = true;
          id = args[i + 1];
          i++;
          break;
        case '--view-camera':
          isViewCamera = true;
          id = args[i + 1];
          i++;
          break;
        case '--terminal':
          isTerminal = true;
          id = args[i + 1];
          i++;
          break;
        case '--terminal-admin':
          setEnvTerminalAdmin();
          isTerminal = true;
          id = args[i + 1];
          i++;
          break;
        case '--password':
          password = args[i + 1];
          i++;
          break;
        default:
          break;
      }
    }
    if (id != null) {
      connect(context, id,
          isFileTransfer: isFileTransfer,
          isViewCamera: isViewCamera,
          isTerminal: isTerminal,
          password: password);
    }
  }
}
