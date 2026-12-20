import 'dart:async';
import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../services/qr_pair_service.dart';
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

  late QrPairPayload _qrPayload;
  Timer? _pollTimer;
  bool _loading = false;
  bool _pairing = false;
  String? _statusMessage;

  @override
  void initState() {
    super.initState();
    _qrPayload = QrPairService.createPayload();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted) return;
      _loadSaved();
      _startPairingPoll();
    });
  }

  void _refreshQr() {
    setState(() {
      _qrPayload = QrPairService.createPayload(
        host: _hostCtrl.text,
        username: _userCtrl.text,
      );
      _statusMessage = 'Yeni QR kodu oluşturuldu: ${_qrPayload.sessionCode}';
    });
  }

  void _startPairingPoll() {
    _pollTimer?.cancel();
    _pollTimer = Timer.periodic(const Duration(seconds: 4), (_) async {
      if (_loading || !mounted) return;
      setState(() => _pairing = true);
      try {
        final creds = await QrPairService.pollCredentials(_qrPayload.sessionCode);
        if (creds != null && mounted) {
          _pollTimer?.cancel();
          _hostCtrl.text = creds.host;
          _userCtrl.text = creds.username;
          _passCtrl.text = creds.password;
          setState(() => _statusMessage = 'QR eşleşti, giriş yapılıyor...');
          await _login();
        }
      } catch (_) {
        // Ağ yoksa sessizce bekle
      } finally {
        if (mounted) setState(() => _pairing = false);
      }
    });
  }

  Future<void> _loadSaved() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      if (!mounted) return;
      _hostCtrl.text = prefs.getString('xtream_host') ?? '';
      _userCtrl.text = prefs.getString('xtream_user') ?? '';
      _passCtrl.text = prefs.getString('xtream_pass') ?? '';
      _qrPayload = QrPairService.createPayload(
        existingCode: _qrPayload.sessionCode,
        host: _hostCtrl.text,
        username: _userCtrl.text,
      );
      setState(() {});
    } catch (e) {
      if (mounted) setState(() => _statusMessage = 'Kayıt okunamadı: $e');
    }
  }

  Future<void> _login() async {
    final host = _hostCtrl.text.trim();
    final user = _userCtrl.text.trim();
    final pass = _passCtrl.text.trim();
    if (host.isEmpty || user.isEmpty || pass.isEmpty) {
      setState(() => _statusMessage = 'Sunucu, kullanıcı ve şifre gerekli.');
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
      if (!mounted) return;
      _pollTimer?.cancel();
      Navigator.pushReplacement(
        context,
        MaterialPageRoute(builder: (_) => HomeScreen(service: service)),
      );
    } catch (e) {
      if (mounted) setState(() => _statusMessage = 'Giriş hatası: $e');
    } finally {
      if (mounted) setState(() => _loading = false);
    }
  }

  @override
  void dispose() {
    _pollTimer?.cancel();
    _hostCtrl.dispose();
    _userCtrl.dispose();
    _passCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Hiremco IPTV Giriş'),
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
                  onChanged: (_) => setState(() {
                    _qrPayload = QrPairService.createPayload(
                      existingCode: _qrPayload.sessionCode,
                      host: _hostCtrl.text,
                      username: _userCtrl.text,
                    );
                  }),
                  decoration: const InputDecoration(labelText: 'Sunucu URL'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _userCtrl,
                  onChanged: (_) => setState(() {
                    _qrPayload = QrPairService.createPayload(
                      existingCode: _qrPayload.sessionCode,
                      host: _hostCtrl.text,
                      username: _userCtrl.text,
                    );
                  }),
                  decoration: const InputDecoration(labelText: 'Kullanıcı Adı'),
                ),
                const SizedBox(height: 12),
                TextField(
                  controller: _passCtrl,
                  obscureText: true,
                  decoration: const InputDecoration(labelText: 'Şifre'),
                ),
                const SizedBox(height: 16),
                ElevatedButton(
                  onPressed: _loading ? null : _login,
                  child: Text(_loading ? 'Bağlanıyor...' : 'Giriş Yap'),
                ),
                if (_statusMessage != null) ...[
                  const SizedBox(height: 12),
                  Text(
                    _statusMessage!,
                    style: const TextStyle(color: Colors.amber),
                  ),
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
                    'QR ile TV Eşleştirme',
                    style: TextStyle(fontSize: 16, fontWeight: FontWeight.bold),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    'Kod: ${_qrPayload.sessionCode}',
                    style: const TextStyle(color: Colors.cyanAccent, fontSize: 13),
                  ),
                  const SizedBox(height: 12),
                  Container(
                    color: Colors.white,
                    padding: const EdgeInsets.all(10),
                    child: QrImageView(
                      data: _qrPayload.rawQrData,
                      version: QrVersions.auto,
                      size: 180,
                    ),
                  ),
                  const SizedBox(height: 10),
                  Text(
                    _pairing
                        ? 'Eşleşme bekleniyor...'
                        : 'Telefondan kodu okut veya bilgileri gönder',
                    textAlign: TextAlign.center,
                    style: const TextStyle(fontSize: 12, color: Colors.white70),
                  ),
                  const SizedBox(height: 10),
                  OutlinedButton.icon(
                    onPressed: _refreshQr,
                    icon: const Icon(Icons.refresh),
                    label: const Text('QR Yenile'),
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
