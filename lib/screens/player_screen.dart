import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import '../models/channel_model.dart';

class PlayerScreen extends StatefulWidget {
  final List<ChannelModel> channels;
  final int initialIndex;

  const PlayerScreen({
    super.key,
    required this.channels,
    required this.initialIndex,
  });

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen> {
  late final Player player;
  late final VideoController controller;
  late int _currentIndex;

  @override
  void initState() {
    super.initState();
    _currentIndex = widget.initialIndex;
    player = Player();
    controller = VideoController(player);
    _playChannel(_currentIndex);
  }

  void _playChannel(int index) {
    setState(() => _currentIndex = index);
    player.open(Media(widget.channels[index].streamUrl));
  }

  void _nextChannel() {
    if (_currentIndex < widget.channels.length - 1) {
      _playChannel(_currentIndex + 1);
    }
  }

  void _prevChannel() {
    if (_currentIndex > 0) {
      _playChannel(_currentIndex - 1);
    }
  }

  @override
  void dispose() {
    player.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return RawKeyboardListener(
      focusNode: FocusNode()..requestFocus(),
      onKey: (event) {
        if (event is RawKeyDownEvent) {
          if (event.logicalKey == LogicalKeyboardKey.arrowUp) _nextChannel();
          if (event.logicalKey == LogicalKeyboardKey.arrowDown) _prevChannel();
          if (event.logicalKey == LogicalKeyboardKey.escape ||
              event.logicalKey == LogicalKeyboardKey.goBack) {
            Navigator.pop(context);
          }
        }
      },
      child: Scaffold(
        backgroundColor: Colors.black,
        body: Stack(
          children: [
            Center(child: Video(controller: controller)),
            Positioned(
              top: 20,
              left: 20,
              child: Container(
                padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                color: Colors.black54,
                child: Text(
                  '${_currentIndex + 1}. ${widget.channels[_currentIndex].name}',
                  style: const TextStyle(fontSize: 18, color: Colors.white),
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}
