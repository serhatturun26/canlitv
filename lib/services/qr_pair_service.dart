import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math';

class QrCredentials {
  final String url;
  final String username;
  final String password;

  const QrCredentials({
    required this.url,
    required this.username,
    required this.password,
  });
}

class QrPairSession {
  final String pairUrl;
  final String token;
  final HttpServer _server;
  final Completer<QrCredentials?> _completer = Completer<QrCredentials?>();

  QrPairSession._(this.pairUrl, this.token, this._server);

  Future<QrCredentials?> get result => _completer.future;

  static Future<QrPairSession?> start() async {
    try {
      final ip = await _findLocalIpv4();
      if (ip == null) return null;

      final token = _randomToken();
      final server = await HttpServer.bind(InternetAddress.anyIPv4, 0);
      final pairUrl = 'http://$ip:${server.port}/?token=$token';

      final session = QrPairSession._(pairUrl, token, server);
      session._listen();
      return session;
    } catch (_) {
      return null;
    }
  }

  void _listen() {
    _server.listen((HttpRequest req) async {
      final reqToken = req.uri.queryParameters['token'];
      if (reqToken != token) {
        req.response.statusCode = HttpStatus.forbidden;
        await req.response.close();
        return;
      }

      if (req.method == 'GET') {
        req.response.headers.contentType = ContentType.html;
        req.response.write(_htmlForm(token));
        await req.response.close();
        return;
      }

      if (req.method == 'POST') {
        try {
          final body = await utf8.decoder.bind(req).join();
          final decoded = json.decode(body);
          if (decoded is Map<String, dynamic>) {
            final creds = QrCredentials(
              url: (decoded['url'] ?? '').toString().trim(),
              username: (decoded['username'] ?? '').toString().trim(),
              password: (decoded['password'] ?? '').toString().trim(),
            );
            req.response.statusCode = HttpStatus.ok;
            req.response.write('OK');
            await req.response.close();
            if (!_completer.isCompleted) {
              _completer.complete(creds);
            }
            await close();
            return;
          }
        } catch (_) {}

        req.response.statusCode = HttpStatus.badRequest;
        await req.response.close();
      }
    });
  }

  Future<void> close() async {
    try {
      await _server.close(force: true);
    } catch (_) {}
    if (!_completer.isCompleted) {
      _completer.complete(null);
    }
  }

  static String _randomToken() {
    final rng = Random.secure();
    return List.generate(6, (_) => rng.nextInt(10)).join();
  }

  static Future<String?> _findLocalIpv4() async {
    final interfaces = await NetworkInterface.list(
      type: InternetAddressType.IPv4,
      includeLinkLocal: false,
    );
    for (final iface in interfaces) {
      for (final addr in iface.addresses) {
        final ip = addr.address;
        if (!ip.startsWith('127.')) {
          return ip;
        }
      }
    }
    return null;
  }

  static String _htmlForm(String token) => '''
<!doctype html>
<html lang="tr">
<head>
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>IPTV Liste Gönder</title>
<style>
  body{font-family:sans-serif;background:#0d1117;color:#fff;padding:24px;max-width:460px;margin:auto}
  input{width:100%;padding:12px;margin:8px 0 14px;border-radius:8px;border:1px solid #30363d;background:#161b22;color:#fff;box-sizing:border-box}
  button{width:100%;padding:14px;border:0;border-radius:8px;background:#1f6feb;color:#fff;font-size:16px;font-weight:bold}
</style>
</head>
<body>
  <h2>TV'ye Liste Gönder</h2>
  <form id="f">
    <label>Sunucu URL</label>
    <input id="url" placeholder="http://panel.com:8080" required>
    <label>Kullanıcı Adı</label>
    <input id="user" required>
    <label>Şifre</label>
    <input id="pass" type="password" required>
    <button type="submit">TV'ye Gönder</button>
  </form>
  <p id="msg"></p>
  <script>
    document.getElementById('f').onsubmit = async (e) => {
      e.preventDefault();
      const r = await fetch('/?token=$token', {
        method: 'POST',
        headers: {'Content-Type':'application/json'},
        body: JSON.stringify({
          url: document.getElementById('url').value,
          username: document.getElementById('user').value,
          password: document.getElementById('pass').value
        })
      });
      document.getElementById('msg').textContent = r.ok ? 'Gönderildi! TV ekranına bak.' : 'Hata oluştu.';
    };
  </script>
</body>
</html>
''';
}
