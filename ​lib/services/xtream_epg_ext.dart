import 'dart:async';
import 'dart:convert';
import 'package:http/http.dart' as http;
import 'xtream_service.dart';

class EpgEntry {
  final String title;
  final String start;
  final String end;

  const EpgEntry({
    required this.title,
    required this.start,
    required this.end,
  });
}

extension XtreamServiceEpg on XtreamService {
  String get _epgBaseUrl {
    var u = serverUrl.trim();
    if (!u.startsWith('http://') && !u.startsWith('https://')) {
      u = 'http://$u';
    }
    return u.endsWith('/') ? u.substring(0, u.length - 1) : u;
  }

  String _decodeBase64Title(dynamic raw) {
    if (raw == null) return '';
    final str = raw.toString();
    if (str.isEmpty) return '';
    try {
      return utf8.decode(base64.decode(str));
    } catch (_) {
      return str;
    }
  }

  Future<List<EpgEntry>> getShortEpg(String streamId, {int limit = 2}) async {
    try {
      final url =
          '$_epgBaseUrl/player_api.php?username=$username&password=$password&action=get_short_epg&stream_id=$streamId&limit=$limit';
      final response =
          await http.get(Uri.parse(url)).timeout(const Duration(seconds: 8));
      if (response.statusCode != 200) return [];

      final decoded = json.decode(response.body);
      if (decoded is! Map<String, dynamic>) return [];

      final listings = decoded['epg_listings'];
      if (listings is! List) return [];

      final result = <EpgEntry>[];
      for (final item in listings) {
        if (item is! Map) continue;
        final map = Map<String, dynamic>.from(item);
        final title = _decodeBase64Title(map['title']);
        if (title.isEmpty) continue;
        result.add(
          EpgEntry(
            title: title,
            start: map['start']?.toString() ?? '',
            end: map['end']?.toString() ?? '',
          ),
        );
      }
      return result;
    } on TimeoutException {
      return [];
    } catch (_) {
      return [];
    }
  }
}
