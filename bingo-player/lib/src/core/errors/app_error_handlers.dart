import 'dart:ui' show PlatformDispatcher;
import 'dart:developer' as developer;

import 'package:flutter/material.dart';

void installAppErrorHandlers() {
  FlutterError.onError = (details) {
    _report(details.exception, details.stack);
  };
  PlatformDispatcher.instance.onError = (error, stackTrace) {
    _report(error, stackTrace);
    return true;
  };
  ErrorWidget.builder = (_) => const _AppErrorFallback();
}

void _report(Object error, StackTrace? stackTrace) {
  developer.log(
    'Unhandled player app error (${error.runtimeType})',
    name: 'bingo_player.errors',
    level: 1000,
    stackTrace: stackTrace,
  );
}

class _AppErrorFallback extends StatelessWidget {
  const _AppErrorFallback();

  @override
  Widget build(BuildContext context) => const Directionality(
    textDirection: TextDirection.ltr,
    child: ColoredBox(
      color: Color(0xFFF4F6FA),
      child: Center(
        child: Padding(
          padding: EdgeInsets.all(24),
          child: Text(
            'This screen could not be displayed. Please try again.',
            textAlign: TextAlign.center,
            style: TextStyle(
              color: Color(0xFF081D46),
              fontSize: 16,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ),
    ),
  );
}
