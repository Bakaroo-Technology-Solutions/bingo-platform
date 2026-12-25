import 'dart:ui' show PlatformDispatcher;
import 'dart:developer' as developer;

import 'package:flutter/material.dart';
import 'package:bingo_player/l10n/app_localizations.dart';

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
    child: _ThemedFallbackContent(),
  );
}

class _ThemedFallbackContent extends StatelessWidget {
  const _ThemedFallbackContent();

  @override
  Widget build(BuildContext context) {
    final colors = _fallbackColors(context);
    final message =
        AppLocalizations.of(context)?.screenErrorFallback ??
        'This screen is unavailable. Please try again.';
    return ColoredBox(
      color: colors.surface,
      child: Center(
        child: Padding(
          padding: const EdgeInsets.all(20),
          child: Text(
            message,
            textAlign: TextAlign.center,
            style: TextStyle(
              color: colors.onSurface,
              fontSize: 15,
              fontWeight: FontWeight.w600,
            ),
          ),
        ),
      ),
    );
  }

  ColorScheme _fallbackColors(BuildContext context) {
    try {
      return Theme.of(context).colorScheme;
    } on FlutterError {
      return const ColorScheme.light();
    }
  }
}
