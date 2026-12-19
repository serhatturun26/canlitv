import 'package:flutter/material.dart';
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
  String? _selectedCategoryId;

  @override
  void initState() {
    super.initState();
    _loadCategories();
  }

  Future<void> _loadCategories() async {
    final cats = await widget.service.getCategories('get_live_categories');
    setState(() {
      _categories = cats;
      if (cats.isNotEmpty) {
        _selectedCategoryId = cats.first.categoryId;
        _loadChannels(cats.first.categoryId);
      }
    });
  }

  Future<void> _loadChannels(String categoryId) async {
    setState(() => _selectedCategoryId = categoryId);
    final chs = await widget.service.getLiveStreams(categoryId);
    setState(() => _channels = chs);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: const Text('Canlı TV Kanalları')),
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
          // Sağ Panel: Kanallar
          Expanded(
            child: ListView.builder(
              itemCount: _channels.length,
              itemBuilder: (context, index) {
                final channel = _channels[index];
                return ListTile(
                  leading: const Icon(Icons.tv),
                  title: Text(channel.name),
                  onTap: () => Navigator.push(
                    context,
                    MaterialPageRoute(
                      builder: (_) => PlayerScreen(
                        channels: _channels,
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
    );
  }
}
