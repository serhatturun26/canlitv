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
  late final FocusNode _focusNode;
  late int _currentIndex;
  bool _isBuffering = true;
  bool _disposed = false;
  String? _errorMessage;

  @override
  void initState() {
    super.initState();
    _currentIndex = widget.initialIndex;
    _focusNode = FocusNode();

    player = Player(
      configuration: const PlayerConfiguration(
        bufferSize: 16 * 1024 * 1024,
      ),
    );
    controller = VideoController(
      player,
      configuration: const VideoControllerConfiguration(
        enableHardwareAcceleration: false,
      ),
    );

    player.stream.buffering.listen((buffering) {
      if (mounted && !_disposed) setState(() => _isBuffering = buffering);
    });

    player.stream.error.listen((err) {
      if (mounted && !_disposed && err.isNotEmpty) {
        setState(() {
          _errorMessage = err;
          _isBuffering = false;
        });
      }
    });

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted || _disposed) return;
      _startPlayer();
    });
  }

  Future<void> _startPlayer() async {
    await _configureNativePlayer();
    await _playChannel(_currentIndex);
  }

  Future<void> _configureNativePlayer() async {
    try {
      final platform = player.platform;
      if (platform is NativePlayer) {
        await platform.setProperty('hwdec', 'no');
        await platform.setProperty('vd-lavc-threads', '2');
        await platform.setProperty('cache', 'yes');
        await platform.setProperty('cache-secs', '2');
        await platform.setProperty('demuxer-max-bytes', '12MiB');
        await platform.setProperty('demuxer-max-back-bytes', '4MiB');
        await platform.setProperty('demuxer-readahead-secs', '2');
        await platform.setProperty('cache-pause-initial', 'no');
        await platform.setProperty('network-timeout', '6');
        await platform.setProperty('reconnect', 'yes');
        await platform.setProperty('reconnect-delay-max', '2');
        await platform.setProperty('video-sync', 'audio');
        await platform.setProperty('framedrop', 'decoder+vo');
        await platform.setProperty('user-agent', 'Mozilla/5.0');
      }
    } catch (_) {}
  }

  Future<void> _playChannel(int index) async {
    if (_disposed) return;
    setState(() {
      _currentIndex = index;
      _isBuffering = true;
      _errorMessage = null;
    });
    try {
      await player.open(
        Media(widget.channels[index].streamUrl),
        play: true,
      );
    } catch (e) {
      if (mounted && !_disposed) {
        setState(() {
          _errorMessage = e.toString();
          _isBuffering = false;
        });
      }
    }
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
    _disposed = true;
    _focusNode.dispose();
    try {
      player.dispose();
    } catch (_) {}
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    return Focus(
      autofocus: true,
      focusNode: _focusNode,
      onKeyEvent: (node, event) {
        if (event is KeyDownEvent) {
          if (event.logicalKey == LogicalKeyboardKey.arrowUp ||
              event.logicalKey == LogicalKeyboardKey.channelUp) {
            _nextChannel();
            return KeyEventResult.handled;
          }
          if (event.logicalKey == LogicalKeyboardKey.arrowDown ||
              event.logicalKey == LogicalKeyboardKey.channelDown) {
            _prevChannel();
            return KeyEventResult.handled;
          }
          if (event.logicalKey == LogicalKeyboardKey.escape ||
              event.logicalKey == LogicalKeyboardKey.goBack) {
            Navigator.pop(context);
            return KeyEventResult.handled;
          }
        }
        return KeyEventResult.ignored;
      },
      child: Scaffold(
        backgroundColor: Colors.black,
        body: Stack(
          children: [
            Center(child: Video(controller: controller)),
            if (_isBuffering)
              const Center(
                child: CircularProgressIndicator(color: Colors.white),
              ),
            if (_errorMessage != null)
              Center(
                child: Container(
                  padding: const EdgeInsets.all(16),
                  margin: const EdgeInsets.symmetric(horizontal: 24),
                  color: Colors.black87,
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      const Text(
                        'Yayın açılamadı',
                        style: TextStyle(fontSize: 18, fontWeight: FontWeight.bold),
                      ),
                      const SizedBox(height: 8),
                      Text(
                        _errorMessage!,
                        textAlign: TextAlign.center,
                        style: const TextStyle(fontSize: 13, color: Colors.white70),
                      ),
                      const SizedBox(height: 12),
                      ElevatedButton(
                        onPressed: () => _playChannel(_currentIndex),
                        child: const Text('Tekrar Dene'),
                      ),
                    ],
                  ),
                ),
              ),
            Positioned(
              top: 20,
              right: 20,
              child: Row(
                children: [
                  IconButton(
                    style: IconButton.styleFrom(backgroundColor: Colors.black54),
                    onPressed: _prevChannel,
                    icon: const Icon(Icons.skip_previous, color: Colors.white),
                  ),
                  const SizedBox(width: 8),
                  IconButton(
                    style: IconButton.styleFrom(backgroundColor: Colors.black54),
                    onPressed: _nextChannel,
                    icon: const Icon(Icons.skip_next, color: Colors.white),
                  ),
                  const SizedBox(width: 8),
                  IconButton(
                    style: IconButton.styleFrom(backgroundColor: Colors.black54),
                    onPressed: () => Navigator.pop(context),
                    icon: const Icon(Icons.close, color: Colors.white),
                  ),
                ],
              ),
            ),
          ],
        ),
      ),
    );
  }
}
