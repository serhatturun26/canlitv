import 'dart:convert';
import 'package:http/http.dart' as http;
import '../models/channel_model.dart';
import 'xtream_service.dart';

class SeriesModel {
  final String seriesId;
  final String name;
  final String cover;

  SeriesModel({
    required this.seriesId,
    required this.name,
    required this.cover,
  });
}

extension XtreamServiceSeries on XtreamService {
  String get _seriesBaseUrl {
    var u = serverUrl.trim();
    if (!u.startsWith('http://') && !u.startsWith('https://')) {
      u = 'http://$u';
    }
    return u.endsWith('/') ? u.substring(0, u.length - 1) : u;
  }

  Future<List<CategoryModel>> getSeriesCategories() async {
    final url =
        '$_seriesBaseUrl/player_api.php?username=$username&password=$password&action=get_series_categories';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) => CategoryModel.fromJson(e)).toList();
    }
    return [];
  }

  Future<List<SeriesModel>> getSeriesList(String categoryId) async {
    final url =
        '$_seriesBaseUrl/player_api.php?username=$username&password=$password&action=get_series&category_id=$categoryId';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode == 200) {
      final List data = json.decode(response.body);
      return data.map((e) {
        return SeriesModel(
          seriesId: e['series_id'].toString(),
          name: e['name'] ?? 'Dizi',
          cover: e['cover'] ?? '',
        );
      }).toList();
    }
    return [];
  }

  Future<List<ChannelModel>> getSeriesEpisodes(String seriesId) async {
    final url =
        '$_seriesBaseUrl/player_api.php?username=$username&password=$password&action=get_series_info&series_id=$seriesId';
    final response = await http.get(Uri.parse(url));
    if (response.statusCode != 200) return [];

    final decoded = json.decode(response.body);
    if (decoded is! Map<String, dynamic>) return [];

    final episodesMap = decoded['episodes'];
    if (episodesMap is! Map<String, dynamic>) return [];

    final List<ChannelModel> result = [];
    final seasonKeys = episodesMap.keys.toList()..sort();

    for (final seasonKey in seasonKeys) {
      final epList = episodesMap[seasonKey];
      if (epList is! List) continue;
      for (final ep in epList) {
        if (ep is! Map<String, dynamic>) continue;
        final id = ep['id']?.toString() ?? '';
        if (id.isEmpty) continue;
        final ext = (ep['container_extension'] ?? 'mp4').toString();
        final title = ep['title']?.toString() ?? 'Bölüm';
        final epNum = ep['episode_num']?.toString() ?? '';
        result.add(
          ChannelModel(
            streamId: id,
            name: 'S$seasonKey • ${epNum.isNotEmpty ? 'B$epNum - ' : ''}$title',
            streamIcon: '',
            streamUrl: '$_seriesBaseUrl/series/$username/$password/$id.$ext',
          ),
        );
      }
    }
    return result;
  }
}
