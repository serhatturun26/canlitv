import 'package:flutter/material.dart';
import '../services/xtream_service.dart';
import 'channel_list_screen.dart';
import 'login_screen.dart';
import 'series_list_screen.dart';
import 'vod_list_screen.dart';

class HomeScreen extends StatelessWidget {
  final XtreamService service;
  const HomeScreen({super.key, required this.service});

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(
        title: const Text('Hiremco IPTV Player Clone'),
        backgroundColor: const Color(0xFF161B22),
        actions: [
          Padding(
            padding: const EdgeInsets.only(right: 12),
            child: OutlinedButton.icon(
              style: OutlinedButton.styleFrom(
                foregroundColor: Colors.white,
                side: const BorderSide(color: Colors.white54),
              ),
              onPressed: () {
                Navigator.pushReplacement(
                  context,
                  MaterialPageRoute(builder: (_) => const LoginScreen()),
                );
              },
              icon: const Icon(Icons.swap_horiz, size: 18),
              label: const Text('Sunucu Değiştir'),
            ),
          ),
        ],
      ),
      body: Padding(
        padding: const EdgeInsets.all(32.0),
        child: Row(
          children: [
            _buildMenuCard(
              context,
              title: 'CANLI TV',
              icon: Icons.live_tv,
              color: Colors.blue.shade800,
              onTap: () => Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => ChannelListScreen(service: service),
                ),
              ),
            ),
            const SizedBox(width: 24),
            _buildMenuCard(
              context,
              title: 'FİLMLER (VOD)',
              icon: Icons.movie,
              color: Colors.deepPurple.shade800,
              onTap: () => Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => VodListScreen(service: service),
                ),
              ),
            ),
            const SizedBox(width: 24),
            _buildMenuCard(
              context,
              title: 'DİZİLER',
              icon: Icons.tv,
              color: Colors.teal.shade800,
              onTap: () => Navigator.push(
                context,
                MaterialPageRoute(
                  builder: (_) => SeriesListScreen(service: service),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _buildMenuCard(
    BuildContext context, {
    required String title,
    required IconData icon,
    required Color color,
    required VoidCallback onTap,
  }) {
    return Expanded(
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(16),
        child: Container(
          height: 220,
          decoration: BoxDecoration(
            color: color,
            borderRadius: BorderRadius.circular(16),
          ),
          child: Column(
            mainAxisAlignment: MainAxisAlignment.center,
            children: [
              Icon(icon, size: 64, color: Colors.white),
              const SizedBox(height: 16),
              Text(
                title,
                style: const TextStyle(fontSize: 22, fontWeight: FontWeight.bold),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
