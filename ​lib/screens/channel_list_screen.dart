import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import '../models/channel_model.dart';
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
  String? _selectedCategoryId;
  String _searchQuery = '';
  bool _onlyFavorites = false;
  bool _loadingChannels = false;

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
          // Sol Panel: Kategoriler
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
          // Sağ Panel: Arama + Kanallar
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
                              trailing: IconButton(
                                icon: Icon(
                                  isFav ? Icons.star : Icons.star_border,
                                  color: isFav ? Colors.amber : null,
                                ),
                                onPressed: () => _toggleFavorite(channel.streamId),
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
