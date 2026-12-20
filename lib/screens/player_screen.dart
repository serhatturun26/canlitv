import 'dart:async';
import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'package:media_kit_video/media_kit_video.dart';
import '../models/channel_model.dart';

class PlayerScreen extends StatefulWidget {
  final List<ChannelModel> channels;
  final int initialIndex;

  const PlayerScreen({
    super.key,
    required this.channels,
    this.initialIndex = 0,
  });

  @override
  State<PlayerScreen> createState() => _PlayerScreenState();
}

class _PlayerScreenState extends State<PlayerScreen> {
  late final Player player;
  late final VideoController controller;
  late int _currentIndex;

  StreamSubscription<String>? _errorSub;
  bool _retriedSeekable = false;
  bool _useHardwareDecoder = true;
  String? _errorText;

  @override
  void initState() {
    super.initState();
    _currentIndex = widget.initialIndex.clamp(0, widget.channels.length - 1);

    player = Player(
      configuration: const PlayerConfiguration(
        bufferSize: 8 * 1024 * 1024,
      ),
    );
    controller = VideoController(
      player,
      configuration: const VideoControllerConfiguration(
        enableHardwareAcceleration: true,
      ),
    );

    _errorSub = player.stream.error.listen((err) async {
      if (!mounted) return;
      if (!_retriedSeekable && err.toLowerCase().contains('force-seekable')) {
        _retriedSeekable = true;
        await _applyLiveOptions();
        await _openChannel(_currentIndex, keepRetryFlag: true);
        return;
      }
      if (_useHardwareDecoder) {
        _useHardwareDecoder = false;
        await _applyLiveOptions();
        await _openChannel(_currentIndex, keepRetryFlag: true);
        return;
      }
      setState(() => _errorText = err);
    });

    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _initAndPlay();
    });
  }

  Future<void> _initAndPlay() async {
    await _applyLiveOptions();
    await _openChannel(_currentIndex);
  }

  Future<void> _applyLiveOptions() async {
    final platform = player.platform;
    if (platform is NativePlayer) {
      await platform.setProperty('force-seekable', 'yes');
      await platform.setProperty('cache', 'yes');
      await platform.setProperty('cache-pause', 'no');
      await platform.setProperty('cache-pause-initial', 'no');
      await platform.setProperty('demuxer-max-bytes', '12MiB');
      await platform.setProperty('demuxer-max-back-bytes', '2MiB');
      await platform.setProperty('cache-secs', '2');
      await platform.setProperty('framedrop', 'vo');
      await platform.setProperty('video-sync', 'audio');
      await platform.setProperty('network-timeout', '8');
      await platform.setProperty(
        'hwdec',
        _useHardwareDecoder ? 'mediacodec' : 'no',
      );
    }
  }

  Future<void> _toggleDecoder() async {
    _useHardwareDecoder = !_useHardwareDecoder;
    await _applyLiveOptions();
    await _openChannel(_currentIndex, keepRetryFlag: true);
  }

  Future<void> _openChannel(int index, {bool keepRetryFlag = false}) async {
    if (widget.channels.isEmpty) return;
    _currentIndex = index.clamp(0, widget.channels.length - 1);
    if (!keepRetryFlag) {
      _retriedSeekable = false;
    }
    setState(() => _errorText = null);

    final url = widget.channels[_currentIndex].streamUrl;
    await player.open(Media(url), play: true);
  }

  @override
  void dispose() {
    _errorSub?.cancel();
    player.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final channel = widget.channels[_currentIndex];

    return Scaffold(
      backgroundColor: Colors.black,
      body: Stack(
        children: [
          Center(child: Video(controller: controller)),
          Positioned(
            top: 20,
            left: 20,
            child: Container(
              padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
              decoration: BoxDecoration(
                color: Colors.black54,
                borderRadius: BorderRadius.circular(8),
              ),
              child: Text(
                '${channel.name}  •  ${_useHardwareDecoder ? "HW" : "SW"}',
                style: const TextStyle(color: Colors.white, fontSize: 16),
              ),
            ),
          ),
          Positioned(
            top: 16,
            right: 16,
            child: Row(
              children: [
                TextButton(
                  style: TextButton.styleFrom(
                    backgroundColor: Colors.black54,
                    foregroundColor: Colors.cyanAccent,
                  ),
                  onPressed: _toggleDecoder,
                  child: Text(_useHardwareDecoder ? 'SW Geç' : 'HW Geç'),
                ),
                const SizedBox(width: 6),
                IconButton(
                  color: Colors.white,
                  icon: const Icon(Icons.skip_previous),
                  onPressed: () => _openChannel(_currentIndex - 1),
                ),
                IconButton(
                  color: Colors.white,
                  icon: const Icon(Icons.skip_next),
                  onPressed: () => _openChannel(_currentIndex + 1),
                ),
                IconButton(
                  color: Colors.white,
                  icon: const Icon(Icons.close),
                  onPressed: () => Navigator.of(context).pop(),
                ),
              ],
            ),
          ),
          if (_errorText != null)
            Center(
              child: Container(
                constraints: const BoxConstraints(maxWidth: 420),
                padding: const EdgeInsets.all(20),
                decoration: BoxDecoration(
                  color: const Color(0xCC161B22),
                  borderRadius: BorderRadius.circular(12),
                  border: Border.all(color: Colors.white24),
                ),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    const Text(
                      'Yayın açılamadı',
                      style: TextStyle(
                        color: Colors.white,
                        fontSize: 18,
                        fontWeight: FontWeight.bold,
                      ),
                    ),
                    const SizedBox(height: 8),
                    Text(
                      _errorText!,
                      textAlign: TextAlign.center,
                      style: const TextStyle(color: Colors.white70, fontSize: 13),
                    ),
                    const SizedBox(height: 16),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.center,
                      children: [
                        ElevatedButton(
                          onPressed: () async {
                            await _applyLiveOptions();
                            await _openChannel(_currentIndex, keepRetryFlag: true);
                          },
                          child: const Text('Tekrar Dene'),
                        ),
                        const SizedBox(width: 10),
                        OutlinedButton(
                          onPressed: _toggleDecoder,
                          child: Text(_useHardwareDecoder ? 'SW Dene' : 'HW Dene'),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}
