import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/channel_model.dart';

class XtreamService {
  final String serverUrl;
  final String username;
  final String password;

  XtreamService({
    required this.serverUrl,
    required this.username,
    required this.password,
  });

  String get _cleanUrl =>
      serverUrl.endsWith('/') ? serverUrl.substring(0, serverUrl.length - 1) : serverUrl;

  Future<bool> login() async {
    try {
      final url = '$_cleanUrl/player_api.php?username=$username&password=$password';
      final response = await http.get(Uri.parse(url));
      if (response.statusCode == 200) {
        final data = json.decode(response.body);
        return data['user_info'] != null && data['user_info']['auth'] == 1;
      }
      return false;
    } catch (e) {
      return false;
    }
  }

  Future<List<CategoryModel>> getCategories(String action) async {
    final url = '$_cleanUrl/player_api.php?username=$username&password=$password&action=$action';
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
