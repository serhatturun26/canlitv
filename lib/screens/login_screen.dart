import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../services/qr_pair_service.dart';
import '../services/xtream_service.dart';
import '../services/xtream_service_ext.dart';
import 'home_screen.dart';

class LoginScreen extends StatefulWidget {
  const LoginScreen({super.key});

  @override
  State<LoginScreen> createState() => _LoginScreenState();
}

class _LoginScreenState extends State<LoginScreen> {
  final _urlController = TextEditingController();
  final _userController = TextEditingController();
  final _passController = TextEditingController();
  bool _isLoading = false;

  @override
  void initState() {
    super.initState();
    _loadSavedCredentials();
  }

  Future<void> _loadSavedCredentials() async {
    final prefs = await SharedPreferences.getInstance();
    _urlController.text = prefs.getString('url') ?? '';
    _userController.text = prefs.getString('user') ?? '';
    _passController.text = prefs.getString('pass') ?? '';
  }

  Future<void> _openQrDialog() async {
    final session = await QrPairSession.start();
    if (!mounted) return;

    if (session == null) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Yerel ağ IP adresi bulunamadı. Wi-Fi bağlantısını kontrol et.'),
        ),
      );
      return;
    }

    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (ctx) => AlertDialog(
        backgroundColor: const Color(0xFF161B22),
        title: const Text('Telefonla QR Tara'),
        content: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            Container(
              padding: const EdgeInsets.all(12),
              color: Colors.white,
              child: QrImageView(
                data: session.pairUrl,
                version: QrVersions.auto,
                size: 210,
              ),
            ),
            const SizedBox(height: 12),
            Text(
              session.pairUrl,
              textAlign: TextAlign.center,
              style: const TextStyle(fontSize: 12, color: Colors.white70),
            ),
          ],
        ),
        actions: [
          TextButton(
            onPressed: () async {
              await session.close();
              if (ctx.mounted) Navigator.pop(ctx);
            },
            child: const Text('İptal'),
          ),
        ],
      ),
    );

    final creds = await session.result;
    if (mounted && Navigator.canPop(context)) {
      Navigator.pop(context);
    }

    if (creds != null && mounted) {
      setState(() {
        if (creds.url.isNotEmpty) _urlController.text = creds.url;
        if (creds.username.isNotEmpty) _userController.text = creds.username;
        if (creds.password.isNotEmpty) _passController.text = creds.password;
      });
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Bilgiler telefondan alındı.')),
      );
    }
  }

  Future<void> _connect() async {
    setState(() => _isLoading = true);
    final service = XtreamService(
      serverUrl: _urlController.text.trim(),
      username: _userController.text.trim(),
      password: _passController.text.trim(),
    );

    final result = await service.loginWithDetail();
    setState(() => _isLoading = false);

    if (result.ok && mounted) {
      final prefs = await SharedPreferences.getInstance();
      await prefs.setString('url', _urlController.text.trim());
      await prefs.setString('user', _userController.text.trim());
      await prefs.setString('pass', _passController.text.trim());

      Navigator.pushReplacement(
        context,
        MaterialPageRoute(builder: (_) => HomeScreen(service: service)),
      );
    } else if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(content: Text('Giriş başarısız: ${result.message}')),
      );
    }
  }

  @override
  void dispose() {
    _urlController.dispose();
    _userController.dispose();
    _passController.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: Center(
        child: Container(
          width: 420,
          padding: const EdgeInsets.all(24),
          decoration: BoxDecoration(
            color: const Color(0xFF161B22),
            borderRadius: BorderRadius.circular(12),
            border: Border.all(color: Colors.blueGrey.shade800),
          ),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Text(
                'IPTV PORTAL GİRİŞ',
                style: TextStyle(fontSize: 22, fontWeight: FontWeight.bold, letterSpacing: 1.5),
              ),
              const SizedBox(height: 20),
              TextField(
                controller: _urlController,
                decoration: const InputDecoration(
                  labelText: 'Sunucu URL (http://...)',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _userController,
                decoration: const InputDecoration(
                  labelText: 'Kullanıcı Adı',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 12),
              TextField(
                controller: _passController,
                obscureText: true,
                decoration: const InputDecoration(
                  labelText: 'Şifre',
                  border: OutlineInputBorder(),
                ),
              ),
              const SizedBox(height: 20),
              SizedBox(
                width: double.infinity,
                height: 48,
                child: ElevatedButton(
                  onPressed: _isLoading ? null : _connect,
                  child: _isLoading
                      ? const CircularProgressIndicator(color: Colors.white)
                      : const Text('BAĞLAN', style: TextStyle(fontSize: 16)),
                ),
              ),
              const SizedBox(height: 10),
              SizedBox(
                width: double.infinity,
                height: 44,
                child: OutlinedButton.icon(
                  onPressed: _isLoading ? null : _openQrDialog,
                  icon: const Icon(Icons.qr_code_2),
                  label: const Text('Telefondan QR ile Yükle'),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
