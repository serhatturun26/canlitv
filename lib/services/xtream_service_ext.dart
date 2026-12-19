import 'dart:convert';
import 'package:http/http.dart' as http;
import 'xtream_service.dart';

class LoginResult {
  final bool ok;
  final String message;
  const LoginResult(this.ok, this.message);
}

extension XtreamServiceLoginDetail on XtreamService {
  String get _baseUrl {
    var u = serverUrl.trim();
    if (!u.startsWith('http://') && !u.startsWith('https://')) {
      u = 'http://$u';
    }
    return u.endsWith('/') ? u.substring(0, u.length - 1) : u;
  }

  Future<LoginResult> loginWithDetail() async {
    try {
      final uri = Uri.parse(
        '$_baseUrl/player_api.php?username=$username&password=$password',
      );
      final response = await http.get(uri).timeout(const Duration(seconds: 12));

      if (response.statusCode != 200) {
        return LoginResult(false, 'HTTP ${response.statusCode}');
      }

      final decoded = json.decode(response.body);
      if (decoded is! Map<String, dynamic>) {
        return LoginResult(false, 'Beklenmeyen yanıt formatı');
      }

      final userInfo = decoded['user_info'];
      if (userInfo is Map<String, dynamic>) {
        final auth = userInfo['auth'];
        final status = userInfo['status']?.toString() ?? '';
        if (auth == 1 || auth == '1' || status.toUpperCase() == 'ACTIVE') {
          return const LoginResult(true, 'OK');
        }
        return LoginResult(false, 'Yetki reddedildi (auth=$auth, status=$status)');
      }

      return const LoginResult(false, 'user_info bulunamadı');
    } catch (e) {
      return LoginResult(false, 'Bağlantı hatası: $e');
    }
  }
}
