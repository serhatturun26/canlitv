import 'package:flutter/material.dart';
import '../models/channel_model.dart';
import '../services/xtream_series_ext.dart';
import '../services/xtream_service.dart';
import 'player_screen.dart';

class SeriesListScreen extends StatefulWidget {
  final XtreamService service;
  const SeriesListScreen({super.key, required this.service});

  @override
  State<SeriesListScreen> createState() => _SeriesListScreenState();
}

class _SeriesListScreenState extends State<SeriesListScreen> {
  List<CategoryModel> _categories = [];
  List<SeriesModel> _series = [];
  String? _selectedCategoryId;
  String _searchQuery = '';
  bool _loadingSeries = false;

  @override
  void initState() {
    super.initState();
    _loadCategories();
  }

  Future<void> _loadCategories() async {
    final cats = await widget.service.getSeriesCategories();
    if (!mounted) return;
    setState(() {
      _categories = cats;
      if (cats.isNotEmpty) {
        _selectedCategoryId = cats.first.categoryId;
        _loadSeries(cats.first.categoryId);
      }
    });
  }

  Future<void> _loadSeries(String categoryId) async {
    setState(() {
      _selectedCategoryId = categoryId;
      _loadingSeries = true;
    });
    final list = await widget.service.getSeriesList(categoryId);
    if (!mounted) return;
    setState(() {
      _series = list;
      _loadingSeries = false;
    });
  }

  Future<void> _openEpisodes(SeriesModel item) async {
    showDialog(
      context: context,
      barrierDismissible: false,
      builder: (_) => const Center(child: CircularProgressIndicator()),
    );

    final episodes = await widget.service.getSeriesEpisodes(item.seriesId);
    if (!mounted) return;
    Navigator.pop(context);

    if (episodes.isEmpty) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Bu dizi için bölüm bulunamadı.')),
      );
      return;
    }

    showModalBottomSheet(
      context: context,
      backgroundColor: const Color(0xFF161B22),
      builder: (ctx) => ListView.builder(
        itemCount: episodes.length,
        itemBuilder: (_, index) {
          final ep = episodes[index];
          return ListTile(
            leading: const Icon(Icons.play_circle_outline),
            title: Text(ep.name),
            onTap: () {
              Navigator.pop(ctx);
              Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => PlayerScreen(
                    channels: episodes,
                    initialIndex: index,
                  ),
                ),
              );
            },
          );
        },
      ),
    );
  }

  List<SeriesModel> get _filteredSeries {
    if (_searchQuery.trim().isEmpty) return _series;
    final q = _searchQuery.trim().toLowerCase();
    return _series.where((s) => s.name.toLowerCase().contains(q)).toList();
  }

  @override
  Widget build(BuildContext context) {
    final visibleSeries = _filteredSeries;

    return Scaffold(
      appBar: AppBar(title: const Text('Diziler')),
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
                  selectedTileColor: Colors.teal.withOpacity(0.25),
                  title: Text(cat.categoryName),
                  onTap: () => _loadSeries(cat.categoryId),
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
                      hintText: 'Dizi ara...',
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
                  child: _loadingSeries
                      ? const Center(child: CircularProgressIndicator())
                      : ListView.builder(
                          itemCount: visibleSeries.length,
                          itemBuilder: (context, index) {
                            final item = visibleSeries[index];
                            return ListTile(
                              leading: item.cover.isNotEmpty
                                  ? Image.network(
                                      item.cover,
                                      width: 40,
                                      height: 56,
                                      fit: BoxFit.cover,
                                      errorBuilder: (_, __, ___) =>
                                          const Icon(Icons.tv),
                                    )
                                  : const Icon(Icons.tv),
                              title: Text(item.name),
                              trailing: const Icon(Icons.chevron_right),
                              onTap: () => _openEpisodes(item),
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
