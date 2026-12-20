import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/channel_model.dart';
import '../services/local_pair_server.dart';
import '../services/xtream_service.dart';
import 'home_screen.dart';

class LoginScreen extends StatefulWidget {
  const LoginScreen({super.key});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final _hostCtrl = TextEditingController();
  final _userCtrl = TextEditingController();
  final _passCtrl = TextEditingController();
  final _m3uUrlCtrl = TextEditingController();

  final LocalPairServer _localServer = LocalPairServer();
  String? _localUrl;
  bool _loading = false;
  String? _statusMessage;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _loadSaved();
      _startLocalServer();
    });
  }

  Future<void> _startLocalServer() async {
    try {
      final url = await _localServer.start(
        port: 8765,
        onImported: _handleImportedPlaylist,
      );
      if (!mounted) return;
      setState(() {
        _localUrl = url;
        _statusMessage = url != null
            ? 'Yerel yukleme aktif: $url'
            : 'Yerel IP alinamadi (Wi-Fi baglantisini kontrol et)';
      });
    } catch (e) {
      if (mounted) {
        setState(() => _statusMessage = 'Yerel sunucu hatasi: $e');
      }
    }
  }

  Future<void> _handleImportedPlaylist(ImportedPlaylistData data) async {
    if (!mounted) return;
    final prefs = await SharedPreferences.getInstance();

    if (data.type == PlaylistInputType.xtream) {
      final host = data.host ?? '';
      final user = data.username ?? '';
      final pass = data.password ?? '';
      _hostCtrl.text = host;
      _userCtrl.text = user;
      _passCtrl.text = pass;

      await prefs.setString('xtream_host', host);
      await prefs.setString('xtream_user', user);
      await prefs.setString('xtream_pass', pass);

      if (!mounted) return;
      setState(() => _statusMessage = 'Telefondan Xtream alindi, giris yapiliyor...');
      await _loginXtream();
      return;
    }

    final raw = (data.m3uContent != null && data.m3uContent!.isNotEmpty)
        ? data.m3uContent!
        : (data.m3uUrl ?? '');
    if (raw.isEmpty) return;

    await prefs.setString('saved_m3u_source', raw);
    final channels = _parseM3u(raw);
    await prefs.setString(
      'saved_m3u_channels',
      jsonEncode(
        channels
            .map((c) => {
                  'streamId': c.streamId,
                  'name': c.name,
                  'streamIcon': c.streamIcon,
                  'streamUrl': c.streamUrl,
                })
            .toList(),
      ),
    );

    if (!mounted) return;
    setState(() {
      _m3uUrlCtrl.text = data.m3uUrl ?? 'M3U8 icerik';
      _statusMessage =
          'M3U8 kaydedildi (${channels.length} kanal). Xtream girisi yap veya devam et.';
    });
  }

  List<ChannelModel> _parseM3u(String input) {
    final lines = input.split(RegExp(r'\r?\n'));
    final list = <ChannelModel>[];
    String currentName = 'Kanal';
    String currentIcon = '';

    for (final line in lines) {
      final trimmed = line.trim();
      if (trimmed.isEmpty) continue;
      if (trimmed.startsWith('#EXTINF:')) {
        final logoMatch = RegExp(r'tvg-logo="([^"]*)"').firstMatch(trimmed);
        currentIcon = logoMatch?.group(1) ?? '';
        final commaIdx = trimmed.lastIndexOf(',');
        currentName = commaIdx != -1 ? trimmed.substring(commaIdx + 1).trim() : 'Kanal';
      } else if (!trimmed.startsWith('#')) {
        list.add(
          ChannelModel(
            streamId: 'm3u_${list.length + 1}',
            name: currentName,
            streamIcon: currentIcon,
            streamUrl: trimmed,
          ),
        );
        currentName = 'Kanal';
        currentIcon = '';
      }
    }

    if (list.isEmpty && (input.startsWith('http://') || input.startsWith('https://'))) {
      list.add(
        ChannelModel(
          streamId: 'm3u_1',
          name: 'M3U8 Yayin',
          streamIcon: '',
          streamUrl: input.trim(),
        ),
      );
    }
    return list;
  }

  Future<void> _loadSaved() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      if (!mounted) return;
      _hostCtrl.text = prefs.getString('xtream_host') ?? '';
      _userCtrl.text = prefs.getString('xtream_user') ?? '';
      _passCtrl.text = prefs.getString('xtream_pass') ?? '';
      _m3uUrlCtrl.text = prefs.getString('saved_m3u_source') ?? '';
      setState(() {});
    } catch (e) {
      if (mounted) setState(() => _statusMessage = 'Kayit okunamadi: $e');
    }
  }

  Future<void> _loginXtream() async {
    final host = _hostCtrl.text.trim();
    final user = _userCtrl.text.trim();
    final pass = _passCtrl.text.trim();
    if (host.isEmpty || user.isEmpty || pass.isEmpty) {
      setState(() => _statusMessage = 'Sunucu, kullanici ve sifre gerekli.');
      return;
    }

    setState(() {
      _loading = true;
      _statusMessage = null;
    });

    try {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString('xtream_host', host);
      await prefs.setString('xtream_user', user);
      await prefs.setString('xtream_pass', pass);

      final service = XtreamService(
        baseUrl: host,
        username: user,
        password: pass,
      );
      await _localServer.stop();
      if (!mounted) return;
      Navigator.pushReplacement(
        context,
        MaterialPageRoute(builder: (_) => HomeScreen(service: service)),
      );
    } catch (e) {
      if (mounted) setState(() => _statusMessage = 'Giris hatasi: $e');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  Future<void> _saveM3uDirect() async {
    final raw = _m3uUrlCtrl.text.trim();
    if (raw.isEmpty) {
      setState(() => _statusMessage = 'M3U / M3U8 linki gir.');
      return;
    }
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString('saved_m3u_source', raw);
    final channels = _parseM3u(raw);
    await prefs.setString(
      'saved_m3u_channels',
      jsonEncode(
        channels
            .map((c) => {
                  'streamId': c.streamId,
                  'name': c.name,
                  'streamIcon': c.streamIcon,
                  'streamUrl': c.streamUrl,
                })
            .toList(),
      ),
    );
    if (!mounted) return;
    setState(() => _statusMessage = 'M3U8 kaydedildi (${channels.length} kanal).');
  }

  @override
  void dispose() {
    _localServer.stop();
    _hostCtrl.dispose();
    _userCtrl.dispose();
    _passCtrl.dispose();
    _m3uUrlCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final qrValue = _localUrl ?? 'http://0.0.0.0:8765';

    return Scaffold(
      appBar: AppBar(
        title: const Text('Hiremco IPTV Giris'),
        backgroundColor: const Color(0xFF161B22),
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(24),
        child: LayoutBuilder(
          builder: (context, constraints) {
            final isWide = constraints.maxWidth > 680;

            final formColumn = Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                TextField(
                  controller: _hostCtrl,
                  decoration: const InputDecoration(labelText: 'Xtream Sunucu URL'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _userCtrl,
                  decoration: const InputDecoration(labelText: 'Kullanici Adi'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _passCtrl,
                  obscureText: true,
                  decoration: const InputDecoration(labelText: 'Sifre'),
                ),
                const SizedBox(height: 14),
                ElevatedButton(
                  onPressed: _loading ? null : _loginXtream,
                  child: Text(_loading ? 'Baglaniyor...' : 'Xtream Giris'),
                ),
                const Divider(height: 28),
                TextField(
                  controller: _m3uUrlCtrl,
                  decoration: const InputDecoration(labelText: 'M3U / M3U8 URL'),
                ),
                const SizedBox(height: 10),
                OutlinedButton(
                  onPressed: _saveM3uDirect,
                  child: const Text('M3U8 Kaydet'),
                ),
                if (_statusMessage != null) ...[
                  const SizedBox(height: 12),
                  Text(_statusMessage!, style: const TextStyle(color: Colors.amber)),
                ],
              ],
            );

            final qrCard = Container(
              padding: const EdgeInsets.all(16),
              decoration: BoxDecoration(
                color: const Color(0xFF161B22),
                borderRadius: BorderRadius.circular(12),
                border: Border.all(color: Colors.white24),
              ),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  const Text(
                    'Ayni Wi-Fi QR Yukleme',
                    style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
                  ),
                  const SizedBox(height: 6),
                  SelectableText(
                    qrValue,
                    style: const TextStyle(color: Colors.cyanAccent, fontSize: 13),
                  ),
                  const SizedBox(height: 12),
                  Container(
                    color: Colors.white,
                    padding: const EdgeInsets.all(10),
                    child: QrImageView(
                      data: qrValue,
                      version: QrVersions.auto,
                      size: 180,
                    ),
                  ),
                  const SizedBox(height: 10),
                  const Text(
                    'Telefonu ayni agda tut, QRyi okut ve Xtream/M3U8 gonder',
                    textAlign: TextAlign.center,
                    style: TextStyle(fontSize: 12, color: Colors.white70),
                  ),
                  const SizedBox(height: 10),
                  OutlinedButton.icon(
                    onPressed: _startLocalServer,
                    icon: const Icon(Icons.refresh),
                    label: const Text('IP Yenile'),
                  ),
                ],
              ),
            );

            if (isWide) {
              return Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Expanded(flex: 3, child: formColumn),
                  const SizedBox(width: 24),
                  Expanded(flex: 2, child: qrCard),
                ],
              );
            }

            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                formColumn,
                const SizedBox(height: 24),
                Center(child: qrCard),
              ],
            );
          },
        ),
      ),
    );
  }
}
