import 'package:flutter/material.dart';
import '../models/channel_model.dart';
import '../services/xtream_service.dart';
import '../services/xtream_vod_ext.dart';
import 'player_screen.dart';

class VodListScreen extends StatefulWidget {
  final XtreamService service;
  const VodListScreen({super.key, required this.service});

  @override
  State<VodListScreen> createState() => _VodListScreenState();
}

class _VodListScreenState extends State<VodListScreen> {
  List<CategoryModel> _categories = [];
  List<ChannelModel> _movies = [];
  String? _selectedCategoryId;
  String _searchQuery = '';
  bool _loadingMovies = false;

  @override
  void initState() {
    super.initState();
    _loadCategories();
  }

  Future<void> _loadCategories() async {
    final cats = await widget.service.getVodCategories();
    if (!mounted) return;
    setState(() {
      _categories = cats;
      if (cats.isNotEmpty) {
        _selectedCategoryId = cats.first.categoryId;
        _loadMovies(cats.first.categoryId);
      }
    });
  }

  Future<void> _loadMovies(String categoryId) async {
    setState(() {
      _selectedCategoryId = categoryId;
      _loadingMovies = true;
    });
    final list = await widget.service.getVodStreams(categoryId);
    if (!mounted) return;
    setState(() {
      _movies = list;
      _loadingMovies = false;
    });
  }

  List<ChannelModel> get _filteredMovies {
    if (_searchQuery.trim().isEmpty) return _movies;
    final q = _searchQuery.trim().toLowerCase();
    return _movies.where((m) => m.name.toLowerCase().contains(q)).toList();
  }

  @override
  Widget build(BuildContext context) {
    final visibleMovies = _filteredMovies;

    return Scaffold(
      appBar: AppBar(title: const Text('Filmler (VOD)')),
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
                  selectedTileColor: Colors.deepPurple.withOpacity(0.25),
                  title: Text(cat.categoryName),
                  onTap: () => _loadMovies(cat.categoryId),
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
                      hintText: 'Film ara...',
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
                  child: _loadingMovies
                      ? const Center(child: CircularProgressIndicator())
                      : ListView.builder(
                          itemCount: visibleMovies.length,
                          itemBuilder: (context, index) {
                            final movie = visibleMovies[index];
                            return ListTile(
                              leading: movie.streamIcon.isNotEmpty
                                  ? Image.network(
                                      movie.streamIcon,
                                      width: 40,
                                      height: 56,
                                      fit: BoxFit.cover,
                                      errorBuilder: (_, __, ___) =>
                                          const Icon(Icons.movie),
                                    )
                                  : const Icon(Icons.movie),
                              title: Text(movie.name),
                              onTap: () => Navigator.push(
                                context,
                                MaterialPageRoute(
                                  builder: (_) => PlayerScreen(
                                    channels: visibleMovies,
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
