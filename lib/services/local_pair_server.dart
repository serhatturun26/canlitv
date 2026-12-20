import 'dart:async';
import 'dart:convert';
import 'dart:io';

enum PlaylistInputType { xtream, m3u8 }

class ImportedPlaylistData {
  final PlaylistInputType type;
  final String? host;
  final String? username;
  final String? password;
  final String? m3uUrl;
  final String? m3uContent;

  const ImportedPlaylistData.xtream({
    required this.host,
    required this.username,
    required this.password,
  })  : type = PlaylistInputType.xtream,
        m3uUrl = null,
        m3uContent = null;

  const ImportedPlaylistData.m3u8({
    this.m3uUrl,
    this.m3uContent,
  })  : type = PlaylistInputType.m3u8,
        host = null,
        username = null,
        password = null;
}

class LocalPairServer {
  HttpServer? _server;
  String? _ipAddress;
  int _port = 8765;

  String? get ipAddress => _ipAddress;
  int get port => _port;
  String? get serverUrl => _ipAddress == null ? null : 'http://$_ipAddress:$_port';

  Future<String?> start({
    int port = 8765,
    required void Function(ImportedPlaylistData data) onImported,
  }) async {
    await stop();
    _port = port;

    final ip = await _detectLocalIpv4();
    if (ip == null) return null;

    final server = await HttpServer.bind(InternetAddress.anyIPv4, _port, shared: true);
    _server = server;
    _ipAddress = ip;

    unawaited(_listen(server, onImported));
    return serverUrl;
  }

  Future<void> stop() async {
    try {
      await _server?.close(force: true);
    } catch (_) {}
    _server = null;
    _ipAddress = null;
  }

  Future<void> _listen(
    HttpServer server,
    void Function(ImportedPlaylistData data) onImported,
  ) async {
    await for (final req in server) {
      try {
        if (req.method == 'GET' && req.uri.path == '/') {
          req.response
            ..statusCode = HttpStatus.ok
            ..headers.contentType = ContentType('text', 'html', charset: 'utf-8')
            ..write(_htmlForm());
          await req.response.close();
          continue;
        }

        if (req.method == 'POST' && req.uri.path == '/api/import') {
          final body = await utf8.decoder.bind(req).join();
          final jsonMap = jsonDecode(body);
          if (jsonMap is! Map<String, dynamic>) {
            await _jsonReply(req, 400, {'ok': false, 'error': 'Gecersiz JSON'});
            continue;
          }

          final mode = (jsonMap['mode'] ?? 'xtream').toString();
          if (mode == 'm3u8') {
            final url = (jsonMap['m3uUrl'] ?? '').toString().trim();
            final content = (jsonMap['m3uContent'] ?? '').toString().trim();
            if (url.isEmpty && content.isEmpty) {
              await _jsonReply(req, 400, {'ok': false, 'error': 'M3U8 URL veya icerik gerekli'});
              continue;
            }
            onImported(ImportedPlaylistData.m3u8(
              m3uUrl: url.isEmpty ? null : url,
              m3uContent: content.isEmpty ? null : content,
            ));
            await _jsonReply(req, 200, {'ok': true, 'message': 'M3U8 TVye gonderildi'});
            continue;
          }

          final host = (jsonMap['host'] ?? '').toString().trim();
          final username = (jsonMap['username'] ?? '').toString().trim();
          final password = (jsonMap['password'] ?? '').toString().trim();
          if (host.isEmpty || username.isEmpty || password.isEmpty) {
            await _jsonReply(req, 400, {'ok': false, 'error': 'Host, kullanici ve sifre gerekli'});
            continue;
          }

          onImported(ImportedPlaylistData.xtream(
            host: host,
            username: username,
            password: password,
          ));
          await _jsonReply(req, 200, {'ok': true, 'message': 'Xtream bilgileri TVye gonderildi'});
          continue;
        }

        req.response.statusCode = HttpStatus.notFound;
        await req.response.close();
      } catch (e) {
        try {
          await _jsonReply(req, 500, {'ok': false, 'error': e.toString()});
        } catch (_) {}
      }
    }
  }

  Future<void> _jsonReply(HttpRequest req, int code, Map<String, Object> data) async {
    req.response
      ..statusCode = code
      ..headers.contentType = ContentType('application', 'json', charset: 'utf-8')
      ..write(jsonEncode(data));
    await req.response.close();
  }

  Future<String?> _detectLocalIpv4() async {
    final interfaces = await NetworkInterface.list(
      type: InternetAddressType.IPv4,
      includeLoopback: false,
    );

    for (final iface in interfaces) {
      for (final addr in iface.addresses) {
        final ip = addr.address;
        if (ip.startsWith('192.168.') || ip.startsWith('10.') || ip.startsWith('172.')) {
          return ip;
        }
      }
    }
    return interfaces.isNotEmpty && interfaces.first.addresses.isNotEmpty
        ? interfaces.first.addresses.first.address
        : null;
  }

  String _htmlForm() => '''
<!doctype html>
<html lang="tr">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width,initial-scale=1">
  <title>CanliTV Yerel Liste Yukleyici</title>
  <style>
    body{font-family:system-ui,sans-serif;background:#0d1117;color:#e6edf3;margin:0;padding:20px}
    .card{max-width:520px;margin:0 auto;background:#161b22;border:1px solid #30363d;border-radius:12px;padding:20px}
    h2{margin:0 0 14px;font-size:18px}
    .tabs{display:flex;gap:8px;margin-bottom:16px}
    button.tab{flex:1;padding:10px;border-radius:8px;border:1px solid #30363d;background:#0d1117;color:#e6edf3;cursor:pointer}
    button.tab.active{background:#238636;border-color:#2ea043;font-weight:600}
    label{display:block;font-size:13px;color:#9da7b3;margin:10px 0 4px}
    input,textarea{width:100%;box-sizing:border-box;padding:10px;border-radius:8px;border:1px solid #30363d;background:#0d1117;color:#e6edf3}
    textarea{min-height:110px;resize:vertical}
    .send{margin-top:16px;width:100%;padding:12px;border-radius:8px;border:0;background:#1f6feb;color:#fff;font-weight:600;cursor:pointer}
    #msg{margin-top:12px;font-size:13px;color:#7ee787}
  </style>
</head>
<body>
  <div class="card">
    <h2>TV Liste Yukle (Ayni Wi-Fi)</h2>
    <div class="tabs">
      <button id="t-xt" class="tab active" onclick="setMode('xtream')">Xtream</button>
      <button id="t-m3" class="tab" onclick="setMode('m3u8')">M3U / M3U8</button>
    </div>
    <div id="f-xt">
      <label>Sunucu URL</label><input id="host" placeholder="http://panel.ornek.com:8080">
      <label>Kullanici Adi</label><input id="user">
      <label>Sifre</label><input id="pass" type="password">
    </div>
    <div id="f-m3" style="display:none">
      <label>M3U / M3U8 Linki</label><input id="m3uUrl" placeholder="http://.../playlist.m3u8">
      <label>veya M3U8 Icerigi Yapistir</label><textarea id="m3uContent" placeholder="#EXTM3U..."></textarea>
    </div>
    <button class="send" onclick="sendData()">TVye Gonder</button>
    <div id="msg"></div>
  </div>
  <script>
    let mode = 'xtream';
    function setMode(m){
      mode = m;
      document.getElementById('t-xt').classList.toggle('active', m==='xtream');
      document.getElementById('t-m3').classList.toggle('active', m==='m3u8');
      document.getElementById('f-xt').style.display = m==='xtream' ? 'block' : 'none';
      document.getElementById('f-m3').style.display = m==='m3u8' ? 'block' : 'none';
    }
    async function sendData(){
      const payload = mode === 'xtream'
        ? {mode, host: host.value, username: user.value, password: pass.value}
        : {mode, m3uUrl: m3uUrl.value, m3uContent: m3uContent.value};
      const res = await fetch('/api/import', {
        method:'POST',
        headers:{'Content-Type':'application/json'},
        body:JSON.stringify(payload)
      });
      const data = await res.json();
      document.getElementById('msg').textContent = data.message || data.error || 'Tamam';
    }
  </script>
</body>
</html>
''';
}
