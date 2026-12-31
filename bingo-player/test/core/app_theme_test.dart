import 'package:bingo_player/src/core/theme/app_theme.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('builds accessible light and dark application themes', () {
    final lightTheme = buildAppTheme();
    final darkTheme = buildAppTheme(brightness: Brightness.dark);

    expect(lightTheme.brightness, Brightness.light);
    expect(darkTheme.brightness, Brightness.dark);
    expect(lightTheme.tabBarTheme.labelColor, const Color(0xFF5D3FC6));
    expect(
      lightTheme.tabBarTheme.unselectedLabelColor,
      const Color(0xFF67617B),
    );
    expect(darkTheme.scaffoldBackgroundColor, const Color(0xFF171326));
    expect(darkTheme.tabBarTheme.labelColor, const Color(0xFFC8B8FF));
    expect(darkTheme.tabBarTheme.unselectedLabelColor, const Color(0xFFB8B1CB));
    expect(darkTheme.tabBarTheme.indicatorColor, const Color(0xFFC8B8FF));
    const darkInputHighlightColor = Colors.white;
    expect(
      darkTheme.inputDecorationTheme.focusedBorder!.borderSide.color,
      darkInputHighlightColor,
    );
    expect(
      darkTheme.inputDecorationTheme.errorBorder!.borderSide.color,
      darkTheme.colorScheme.error,
    );
    expect(
      darkTheme.inputDecorationTheme.focusedErrorBorder!.borderSide.color,
      darkTheme.colorScheme.error,
    );
    expect(
      darkTheme.inputDecorationTheme.errorStyle!.color,
      darkTheme.colorScheme.error,
    );
    const lightInputHighlightColor = BingoGamePalette.primary;
    expect(
      lightTheme.inputDecorationTheme.focusedBorder!.borderSide.color,
      lightInputHighlightColor,
    );
    expect(
      lightTheme.inputDecorationTheme.errorBorder!.borderSide.color,
      lightTheme.colorScheme.error,
    );
    expect(
      lightTheme.inputDecorationTheme.focusedErrorBorder!.borderSide.color,
      lightTheme.colorScheme.error,
    );
    expect(
      lightTheme.inputDecorationTheme.errorStyle!.color,
      lightTheme.colorScheme.error,
    );
    for (final theme in [lightTheme, darkTheme]) {
      final colors = theme.colorScheme;
      _expectTextContrast(
        'onSurface/surface',
        colors.onSurface,
        colors.surface,
      );
      _expectTextContrast(
        'onSurfaceVariant/surfaceContainerHigh',
        colors.onSurfaceVariant,
        colors.surfaceContainerHigh,
      );
      _expectTextContrast(
        'chip-label/chip-background',
        theme.chipTheme.labelStyle!.color!,
        theme.chipTheme.backgroundColor!,
      );
      _expectTextContrast(
        'onPrimary/primary',
        colors.onPrimary,
        colors.primary,
      );
      _expectTextContrast(
        'onSecondary/secondary',
        colors.onSecondary,
        colors.secondary,
      );
      _expectTextContrast('onError/error', colors.onError, colors.error);
      _expectTextContrast(
        'onPrimaryContainer/primaryContainer',
        colors.onPrimaryContainer,
        colors.primaryContainer,
      );
      _expectTextContrast(
        'onSecondaryContainer/secondaryContainer',
        colors.onSecondaryContainer,
        colors.secondaryContainer,
      );
      _expectTextContrast(
        'onTertiaryContainer/tertiaryContainer',
        colors.onTertiaryContainer,
        colors.tertiaryContainer,
      );
      _expectBorderContrast(colors.outline, colors.surface);
    }
  });
}

void _expectBorderContrast(Color border, Color surface) {
  expect(_contrastRatio(border, surface), greaterThanOrEqualTo(3));
}

void _expectTextContrast(String pair, Color foreground, Color background) {
  expect(
    _contrastRatio(foreground, background),
    greaterThanOrEqualTo(4.5),
    reason: pair,
  );
}

double _contrastRatio(Color foreground, Color background) {
  final foregroundLuminance = foreground.computeLuminance();
  final backgroundLuminance = background.computeLuminance();
  return (foregroundLuminance > backgroundLuminance
          ? foregroundLuminance + .05
          : backgroundLuminance + .05) /
      (foregroundLuminance > backgroundLuminance
          ? backgroundLuminance + .05
          : foregroundLuminance + .05);
}
