import 'dart:async';
import 'package:flutter/material.dart';
import 'package:media_kit/media_kit.dart';
import 'screens/login_screen.dart';

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();

  runZonedGuarded(() async {
    try {
      MediaKit.ensureInitialized();
    } catch (_) {}

    FlutterError.onError = (details) {
      FlutterError.presentError(details);
    };

    runApp(const HiremcoIptvApp());
  }, (error, stack) {});
}

class HiremcoIptvApp extends StatelessWidget {
  const HiremcoIptvApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Hiremco IPTV Player Clone',
      debugShowCheckedModeBanner: false,
      theme: ThemeData.dark().copyWith(
        scaffoldBackgroundColor: const Color(0xFF0D1117),
      ),
      home: const LoginScreen(),
    );
  }
}
