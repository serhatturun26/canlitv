import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/channel_model.dart';

class LoginResult {
  final bool ok;
  final String message;
  LoginResult(this.ok, this.message);
}

class XtreamService {
  final String serverUrl;
  final String username;
  final String password;

  XtreamService({
    required this.serverUrl,
    required this.username,
    required this.password,
  });

  String get _cleanUrl {
    var u = serverUrl.trim();
    if (!u.startsWith('http://') && !u.startsWith('https://')) {
      u = 'http://$u';
    }
    return u.endsWith('/') ? u.substring(0, u.length - 1) : u;
  }

  Future<LoginResult> loginWithDetail() async {
    try {
      final uri = Uri.parse(
        '$_cleanUrl/player_api.php?username=$username&password=$password',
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
          return LoginResult(true, 'OK');
        }
        return LoginResult(false, 'Yetki reddedildi (auth=$auth, status=$status)');
      }

      return LoginResult(false, 'user_info bulunamadı');
    } catch (e) {
      return LoginResult(false, 'Bağlantı hatası: $e');
    }
  }

  Future<List<CategoryModel>> getCategories(String action) async {
    final url =
        '$_cleanUrl/player_api.php?username=$username&password=$password&action=$action';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) => CategoryModel.fromJson(e)).toList();
    }
    return [];
  }

  Future<List<ChannelModel>> getLiveStreams(String categoryId) async {
    final url =
        '$_cleanUrl/player_api.php?username=$username&password=$password&action=get_live_streams&category_id=$categoryId';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) {
        final id = e['stream_id'].toString();
        return ChannelModel(
          streamId: id,
          name: e['name'] ?? 'Kanal',
          streamIcon: e['stream_icon'] ?? '',
          streamUrl: '$_cleanUrl/live/$username/$password/$id.m3u8',
        );
      }).toList();
    }
    return [];
  }
}
