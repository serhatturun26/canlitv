import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/channel_model.dart';
import 'xtream_service.dart';

extension XtreamServiceVod on XtreamService {
  String get _vodBaseUrl {
    var u = serverUrl.trim();
    if (!u.startsWith('http://') && !u.startsWith('https://')) {
      u = 'http://$u';
    }
    return u.endsWith('/') ? u.substring(0, u.length - 1) : u;
  }

  Future<List<CategoryModel>> getVodCategories() async {
    final url =
        '$_vodBaseUrl/player_api.php?username=$username&password=$password&action=get_vod_categories';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) => CategoryModel.fromJson(e)).toList();
    }
    return [];
  }

  Future<List<ChannelModel>> getVodStreams(String categoryId) async {
    final url =
        '$_vodBaseUrl/player_api.php?username=$username&password=$password&action=get_vod_streams&category_id=$categoryId';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) {
        final id = e['stream_id'].toString();
        final ext = (e['container_extension'] ?? 'mp4').toString();
        return ChannelModel(
          streamId: id,
          name: e['name'] ?? 'Film',
          streamIcon: e['stream_icon'] ?? '',
          streamUrl: '$_vodBaseUrl/movie/$username/$password/$id.$ext',
        );
      }).toList();
    }
    return [];
  }
}
