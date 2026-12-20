import 'dart:convert';
import 'dart:math';
import 'package:http/http.dart' as http;

class QrPairPayload {
  final String sessionCode;
  final String pairUrl;
  final String rawQrData;

  const QrPairPayload({
    required this.sessionCode,
    required this.pairUrl,
    required this.rawQrData,
  });
}

class XtreamCredentials {
  final String host;
  final String username;
  final String password;

  const XtreamCredentials({
    required this.host,
    required this.username,
    required this.password,
  });
}

class QrPairService {
  // İstersen kendi eşleştirme sunucunu/endpointini buraya yaz.
  // Varsayılan olarak ntfy.sh benzeri ücretsiz topic tabanlı eşleştirme kanalı kullanır.
  static const String _relayBase = 'https://ntfy.sh';

  static String generateSessionCode() {
    const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    final rand = Random.secure();
    final code = List.generate(6, (_) => chars[rand.nextInt(chars.length)]).join();
    return 'TV-$code';
  }

  static QrPairPayload createPayload({
    String? existingCode,
    String host = '',
    String username = '',
  }) {
    final code = (existingCode != null && existingCode.isNotEmpty)
        ? existingCode
        : generateSessionCode();

    final encodedHost = Uri.encodeComponent(host.trim());
    final encodedUser = Uri.encodeComponent(username.trim());
    final pairUrl =
        '$_relayBase/canlitv_pair_${code.toLowerCase()}?code=$code&host=$encodedHost&user=$encodedUser';

    final rawQrData = jsonEncode({
      'app': 'canlitv',
      'code': code,
      'pair_url': pairUrl,
      'host': host.trim(),
      'username': username.trim(),
    });

    return QrPairPayload(
      sessionCode: code,
      pairUrl: pairUrl,
      rawQrData: rawQrData,
    );
  }

  /// Telefondan/webden QR okutulup gönderilen Xtream bilgilerini TV tarafında çeker.
  static Future<XtreamCredentials?> pollCredentials(String sessionCode) async {
    final topic = 'canlitv_pair_${sessionCode.toLowerCase()}';
    final uri = Uri.parse('$_relayBase/$topic/json?poll=1&since=5m');

    final res = await http.get(uri).timeout(const Duration(seconds: 8));
    if (res.statusCode != 200) return null;

    final lines = const LineSplitter().convert(res.body);
    for (final line in lines.reversed) {
      if (line.trim().isEmpty) continue;
      try {
        final map = jsonDecode(line);
        if (map is! Map<String, dynamic>) continue;
        final msg = map['message'];
        if (msg is! String || msg.trim().isEmpty) continue;

        final data = jsonDecode(msg);
        if (data is! Map<String, dynamic>) continue;
        final host = (data['host'] ?? '').toString().trim();
        final user = (data['username'] ?? '').toString().trim();
        final pass = (data['password'] ?? '').toString().trim();
        if (host.isNotEmpty && user.isNotEmpty && pass.isNotEmpty) {
          return XtreamCredentials(host: host, username: user, password: pass);
        }
      } catch (_) {}
    }
    return null;
  }

  /// Telefon/tarayıcı tarafında QR okutulduktan sonra TV'ye bilgileri göndermek için.
  static Future<bool> pushCredentials({
    required String sessionCode,
    required XtreamCredentials creds,
  }) async {
    final topic = 'canlitv_pair_${sessionCode.toLowerCase()}';
    final uri = Uri.parse('$_relayBase/$topic');
    final body = jsonEncode({
      'host': creds.host.trim(),
      'username': creds.username.trim(),
      'password': creds.password.trim(),
    });

    final res = await http
        .post(uri, body: body)
        .timeout(const Duration(seconds: 8));
    return res.statusCode >= 200 && res.statusCode < 300;
  }
}
