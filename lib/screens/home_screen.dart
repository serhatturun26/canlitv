import 'package:flutter/material.dart';
import '../services/xtream_service.dart';
import 'channel_list_screen.dart';
import 'login_screen.dart';
import 'series_list_screen.dart';
import 'vod_list_screen.dart';

class HomeScreen extends StatelessWidget {
  final XtreamService service;
  const HomeScreen({super.key, required this.service});

  Future<void> _openSection(BuildContext context, Widget page) async {
    try {
      await Navigator.push(
        context,
        MaterialPageRoute(builder: (_) => page),
      );
    } catch (e) {
      if (!context.mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Bölüm açılamadı: $e')),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Hiremco IPTV Player Clone'),
        backgroundColor: const Color(0xFF161B22),
        actions: [
          Padding(
            padding: const EdgeInsets.only(right: 12),
            child: _FocusableActionButton(
              onPressed: () {
                Navigator.pushReplacement(
                  context,
                  MaterialPageRoute(builder: (_) => const LoginScreen()),
                );
              },
            ),
          ),
        ],
      ),
      body: Padding(
        padding: const EdgeInsets.all(24.0),
        child: Row(
          children: [
            Expanded(
              child: _FocusableMenuCard(
                autofocus: true,
                title: 'CANLI TV',
                icon: Icons.live_tv,
                baseColor: Colors.blue.shade800,
                onTap: () => _openSection(
                  context,
                  ChannelListScreen(service: service),
                ),
              ),
            ),
            const SizedBox(width: 16),
            Expanded(
              child: _FocusableMenuCard(
                title: 'FİLMLER (VOD)',
                icon: Icons.movie,
                baseColor: Colors.deepPurple.shade800,
                onTap: () => _openSection(
                  context,
                  VodListScreen(service: service),
                ),
              ),
            ),
            const SizedBox(width: 16),
            Expanded(
              child: _FocusableMenuCard(
                title: 'DİZİLER',
                icon: Icons.tv,
                baseColor: Colors.teal.shade800,
                onTap: () => _openSection(
                  context,
                  SeriesListScreen(service: service),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _FocusableActionButton extends StatefulWidget {
  final VoidCallback onPressed;
  const _FocusableActionButton({required this.onPressed});

  @override
  State<_FocusableActionButton> createState() => _FocusableActionButtonState();
}

class _FocusableActionButtonState extends State<_FocusableActionButton> {
  bool _focused = false;

  @override
  Widget build(BuildContext context) {
    return FocusableActionDetector(
      onShowFocusHighlight: (v) => setState(() => _focused = v),
      actions: {
        ActivateIntent: CallbackAction<ActivateIntent>(
          onInvoke: (_) {
            widget.onPressed();
            return null;
          },
        ),
      },
      child: Material(
        color: _focused ? Colors.amber : Colors.transparent,
        borderRadius: BorderRadius.circular(8),
        child: InkWell(
          borderRadius: BorderRadius.circular(8),
          onTap: widget.onPressed,
          child: AnimatedContainer(
            duration: const Duration(milliseconds: 120),
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            decoration: BoxDecoration(
              borderRadius: BorderRadius.circular(8),
              border: Border.all(
                color: _focused ? Colors.white : Colors.white54,
                width: _focused ? 3 : 1,
              ),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Icon(
                  Icons.swap_horiz,
                  size: 18,
                  color: _focused ? Colors.black : Colors.white,
                ),
                const SizedBox(width: 6),
                Text(
                  'Sunucu Değiştir',
                  style: TextStyle(
                    color: _focused ? Colors.black : Colors.white,
                    fontWeight: _focused ? FontWeight.bold : FontWeight.w500,
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _FocusableMenuCard extends StatefulWidget {
  final String title;
  final IconData icon;
  final Color baseColor;
  final VoidCallback onTap;
  final bool autofocus;

  const _FocusableMenuCard({
    required this.title,
    required this.icon,
    required this.baseColor,
    required this.onTap,
    this.autofocus = false,
  });

  @override
  State<_FocusableMenuCard> createState() => _FocusableMenuCardState();
}

class _FocusableMenuCardState extends State<_FocusableMenuCard> {
  bool _focused = false;

  @override
  Widget build(BuildContext context) {
    return FocusableActionDetector(
      autofocus: widget.autofocus,
      onShowFocusHighlight: (v) => setState(() => _focused = v),
      actions: {
        ActivateIntent: CallbackAction<ActivateIntent>(
          onInvoke: (_) {
            widget.onTap();
            return null;
          },
        ),
      },
      child: AnimatedScale(
        scale: _focused ? 1.04 : 1.0,
        duration: const Duration(milliseconds: 140),
        child: Material(
          color: widget.baseColor,
          borderRadius: BorderRadius.circular(16),
          child: InkWell(
            borderRadius: BorderRadius.circular(16),
            onTap: widget.onTap,
            child: AnimatedContainer(
              duration: const Duration(milliseconds: 140),
              height: 220,
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(16),
                border: Border.all(
                  color: _focused ? Colors.amberAccent : Colors.transparent,
                  width: _focused ? 5 : 0,
                ),
                boxShadow: _focused
                    ? [
                        BoxShadow(
                          color: Colors.amber.withOpacity(0.55),
                          blurRadius: 24,
                          spreadRadius: 3,
                        ),
                      ]
                    : const [],
              ),
              child: Column(
                mainAxisAlignment: MainAxisAlignment.center,
                children: [
                  Icon(
                    widget.icon,
                    size: _focused ? 72 : 64,
                    color: _focused ? Colors.amberAccent : Colors.white,
                  ),
                  const SizedBox(height: 16),
                  Text(
                    widget.title,
                    textAlign: TextAlign.center,
                    style: TextStyle(
                      fontSize: 20,
                      fontWeight: FontWeight.bold,
                      color: _focused ? Colors.amberAccent : Colors.white,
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
