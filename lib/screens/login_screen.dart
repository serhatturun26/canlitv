import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:shared_preferences/shared_preferences.dart';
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
  bool _loading = false;
  String? _statusMessage;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _loadSaved();
    });
  }

  Future<void> _loadSaved() async {
    try {
      final prefs = await SharedPreferences.getInstance();
      if (!mounted) return;
      _hostCtrl.text = prefs.getString('xtream_host') ?? '';
      _userCtrl.text = prefs.getString('xtream_user') ?? '';
      _passCtrl.text = prefs.getString('xtream_pass') ?? '';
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
    _hostCtrl.dispose();
    _userCtrl.dispose();
    _passCtrl.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final qrData = '${_hostCtrl.text.trim()}|${_userCtrl.text.trim()}';

    return Scaffold(
      appBar: AppBar(
        title: const Text('Hiremco IPTV Giriş'),
        backgroundColor: const Color(0xFF161B22),
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(24),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            TextField(
              controller: _hostCtrl,
              decoration: const InputDecoration(labelText: 'Sunucu URL'),
            ),
            const SizedBox(height: 12),
            TextField(
              controller: _userCtrl,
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
              Text(_statusMessage!, style: const TextStyle(color: Colors.amber)),
            ],
            if (qrData.length > 1) ...[
              const SizedBox(height: 24),
              Center(
                child: Container(
                  color: Colors.white,
                  padding: const EdgeInsets.all(8),
                  child: SizedBox(
                    width: 140,
                    height: 140,
                    child: Builder(
                      builder: (_) {
                        try {
                          return QrImageView(
                            data: qrData,
                            version: QrVersions.auto,
                            size: 140,
                          );
                        } catch (_) {
                          return const Center(
                            child: Text(
                              'QR yok',
                              style: TextStyle(color: Colors.black),
                            ),
                          );
                        }
                      },
                    ),
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
