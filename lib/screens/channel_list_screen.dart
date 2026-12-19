import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/channel_model.dart';
import '../services/xtream_epg_ext.dart';
import '../services/xtream_service.dart';
import 'player_screen.dart';

class ChannelListScreen extends StatefulWidget {
  final XtreamService service;
  const ChannelListScreen({super.key, required this.service});

  @override
  State<ChannelListScreen> createState() => _ChannelListScreenState();
}

class _ChannelListScreenState extends State<ChannelListScreen> {
  List<CategoryModel> _categories = [];
  List<ChannelModel> _channels = [];
  Set<String> _favoriteIds = {};
  final Map<String, List<EpgEntry>> _epgCache = {};
  String? _selectedCategoryId;
  String? _activeEpgStreamId;
  String _searchQuery = '';
  bool _onlyFavorites = false;
  bool _loadingChannels = false;
  bool _loadingEpg = false;

  @override
  void initState() {
    super.initState();
    _loadFavorites();
    _loadCategories();
  }

  Future<void> _loadFavorites() async {
    final prefs = await SharedPreferences.getInstance();
    final saved = prefs.getStringList('favorite_channels') ?? [];
    if (mounted) {
      setState(() => _favoriteIds = saved.toSet());
    }
  }

  Future<void> _toggleFavorite(String streamId) async {
    final prefs = await SharedPreferences.getInstance();
    setState(() {
      if (_favoriteIds.contains(streamId)) {
        _favoriteIds.remove(streamId);
      } else {
        _favoriteIds.add(streamId);
      }
    });
    await prefs.setStringList('favorite_channels', _favoriteIds.toList());
  }

  Future<void> _loadCategories() async {
    final cats = await widget.service.getCategories('get_live_categories');
    if (!mounted) return;
    setState(() {
      _categories = cats;
      if (cats.isNotEmpty) {
        _selectedCategoryId = cats.first.categoryId;
        _loadChannels(cats.first.categoryId);
      }
    });
  }

  Future<void> _loadChannels(String categoryId) async {
    setState(() {
      _selectedCategoryId = categoryId;
      _loadingChannels = true;
    });
    final chs = await widget.service.getLiveStreams(categoryId);
    if (!mounted) return;
    setState(() {
      _channels = chs;
      _loadingChannels = false;
    });
  }

  Future<void> _loadEpgForChannel(String streamId) async {
    setState(() {
      _activeEpgStreamId = streamId;
      if (!_epgCache.containsKey(streamId)) {
        _loadingEpg = true;
      }
    });
    if (_epgCache.containsKey(streamId)) return;

    final entries = await widget.service.getShortEpg(streamId, limit: 2);
    if (!mounted) return;
    setState(() {
      _epgCache[streamId] = entries;
      _loadingEpg = false;
    });
  }

  List<ChannelModel> get _filteredChannels {
    return _channels.where((ch) {
      final matchesFav = !_onlyFavorites || _favoriteIds.contains(ch.streamId);
      final matchesQuery = _searchQuery.trim().isEmpty ||
          ch.name.toLowerCase().contains(_searchQuery.trim().toLowerCase());
      return matchesFav && matchesQuery;
    }).toList();
  }

  @override
  Widget build(BuildContext context) {
    final visibleChannels = _filteredChannels;
    final activeEpg =
        _activeEpgStreamId != null ? _epgCache[_activeEpgStreamId!] : null;

    return Scaffold(
      appBar: AppBar(
        title: const Text('Canlı TV Kanalları'),
        actions: [
          Padding(
            padding: const EdgeInsets.only(right: 12),
            child: FilterChip(
              selected: _onlyFavorites,
              label: const Text('Favoriler'),
              avatar: const Icon(Icons.star, size: 18),
              onSelected: (val) => setState(() => _onlyFavorites = val),
            ),
          ),
        ],
      ),
      body: Row(
        children: [
          SizedBox(
            width: 260,
            child: ListView.builder(
              itemCount: _categories.length,
              itemBuilder: (context, index) {
                final cat = _categories[index];
                final isSelected = cat.categoryId == _selectedCategoryId;
                return ListTile(
                  selected: isSelected,
                  selectedTileColor: Colors.blue.withOpacity(0.25),
                  title: Text(cat.categoryName),
                  onTap: () => _loadChannels(cat.categoryId),
                );
              },
            ),
          ),
          const VerticalDivider(width: 1),
          Expanded(
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.all(10),
                  child: TextField(
                    decoration: InputDecoration(
                      hintText: 'Kanal ara...',
                      prefixIcon: const Icon(Icons.search),
                      suffixIcon: _searchQuery.isEmpty
                          ? null
                          : IconButton(
                              icon: const Icon(Icons.clear),
                              onPressed: () => setState(() => _searchQuery = ''),
                            ),
                      border: const OutlineInputBorder(),
                      isDense: true,
                    ),
                    onChanged: (v) => setState(() => _searchQuery = v),
                  ),
                ),
                if (_activeEpgStreamId != null)
                  Container(
                    width: double.infinity,
                    margin:
                        const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                    padding: const EdgeInsets.all(8),
                    color: const Color(0xFF161B22),
                    child: _loadingEpg
                        ? const Text(
                            'Yayın akışı yükleniyor...',
                            style:
                                TextStyle(fontSize: 12, color: Colors.white70),
                          )
                        : Text(
                            (activeEpg != null && activeEpg.isNotEmpty)
                                ? 'Şimdi: ${activeEpg.first.title}'
                                    '${activeEpg.length > 1 ? '  •  Sonraki: ${activeEpg[1].title}' : ''}'
                                : 'Bu kanal için EPG verisi bulunamadı.',
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: const TextStyle(
                                fontSize: 12, color: Colors.white70),
                          ),
                  ),
                Expanded(
                  child: _loadingChannels
                      ? const Center(child: CircularProgressIndicator())
                      : ListView.builder(
                          itemCount: visibleChannels.length,
                          itemBuilder: (context, index) {
                            final channel = visibleChannels[index];
                            final isFav = _favoriteIds.contains(channel.streamId);
                            return ListTile(
                              leading: const Icon(Icons.tv),
                              title: Text(channel.name),
                              trailing: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  IconButton(
                                    tooltip: 'Yayın Akışı (EPG)',
                                    icon: const Icon(Icons.schedule, size: 20),
                                    onPressed: () =>
                                        _loadEpgForChannel(channel.streamId),
                                  ),
                                  IconButton(
                                    icon: Icon(
                                      isFav ? Icons.star : Icons.star_border,
                                      color: isFav ? Colors.amber : null,
                                    ),
                                    onPressed: () =>
                                        _toggleFavorite(channel.streamId),
                                  ),
                                ],
                              ),
                              onTap: () => Navigator.push(
                                context,
                                MaterialPageRoute(
                                  builder: (_) => PlayerScreen(
                                    channels: visibleChannels,
                                    initialIndex: index,
                                  ),
                                ),
                              ),
                            );
                          },
                        ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}
