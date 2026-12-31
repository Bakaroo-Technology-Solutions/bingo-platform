import 'package:flutter/material.dart';
import 'player_design_tokens.dart';

/// Shared, inexpensive Material styling; system fonts retain native text scaling.
ThemeData buildAppTheme({Brightness brightness = Brightness.light}) {
  final isDark = brightness == Brightness.dark;
  final scheme = ColorScheme.fromSeed(
    seedColor: BingoGamePalette.primary,
    brightness: brightness,
    primary: BingoGamePalette.primary,
    onPrimary: Colors.white,
    secondary: const Color(0xFF176C5C),
    onSecondary: Colors.white,
    surface: isDark ? const Color(0xFF211B35) : Colors.white,
    onSurface: isDark ? const Color(0xFFF2EFFA) : BingoGamePalette.ink,
    onSurfaceVariant: isDark ? const Color(0xFFC3BBD8) : BingoGamePalette.muted,
    outlineVariant: isDark ? const Color(0xFF453B5D) : BingoGamePalette.line,
  );
  final outline = OutlineInputBorder(
    borderRadius: BorderRadius.circular(PlayerRadii.control),
  );
  final inputHighlightColor = isDark ? Colors.white : scheme.primary;
  final inputErrorColor = scheme.error;
  return ThemeData(
    useMaterial3: true,
    colorScheme: scheme,
    scaffoldBackgroundColor: isDark
        ? const Color(0xFF171326)
        : BingoGamePalette.canvas,
    materialTapTargetSize: MaterialTapTargetSize.padded,
    textTheme: ThemeData(brightness: brightness).textTheme.copyWith(
      headlineMedium: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 30,
        fontWeight: FontWeight.w800,
        letterSpacing: -.8,
      ),
      headlineSmall: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 24,
        fontWeight: FontWeight.w800,
        letterSpacing: -.5,
      ),
      titleLarge: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 23,
        fontWeight: FontWeight.w800,
        letterSpacing: -.3,
      ),
      titleMedium: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 16,
        fontWeight: FontWeight.w700,
      ),
      bodyLarge: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 16,
        height: 1.5,
      ),
      bodyMedium: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 14,
        height: 1.45,
      ),
    ),
    cardTheme: CardThemeData(
      elevation: 0,
      margin: EdgeInsets.zero,
      color: scheme.surface,
      surfaceTintColor: Colors.transparent,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.card),
        side: BorderSide(color: scheme.outlineVariant),
      ),
    ),
    dialogTheme: DialogThemeData(
      backgroundColor: scheme.surface,
      surfaceTintColor: Colors.transparent,
      titleTextStyle: TextStyle(
        fontFamily: 'Roboto',
        color: scheme.onSurface,
        fontSize: 20,
        fontWeight: FontWeight.w800,
      ),
      contentTextStyle: TextStyle(
        fontFamily: 'Roboto',
        color: scheme.onSurface,
        fontSize: 16,
        height: 1.45,
      ),
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.card),
        side: BorderSide(color: scheme.outlineVariant),
      ),
    ),
    bottomSheetTheme: BottomSheetThemeData(
      backgroundColor: scheme.surface,
      surfaceTintColor: Colors.transparent,
      showDragHandle: true,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(
          top: Radius.circular(PlayerRadii.sheet),
        ),
      ),
    ),
    chipTheme: ChipThemeData(
      backgroundColor: isDark
          ? const Color(0xFF27344B)
          : const Color(0xFFF1F5FB),
      side: BorderSide.none,
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(10)),
      labelStyle: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 12,
        fontWeight: FontWeight.w600,
      ).copyWith(color: scheme.onSurface),
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 4),
    ),
    tabBarTheme: TabBarThemeData(
      labelColor: isDark ? const Color(0xFFC8B8FF) : BingoGamePalette.primary,
      unselectedLabelColor: isDark
          ? const Color(0xFFB8B1CB)
          : BingoGamePalette.muted,
      labelStyle: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 14,
        fontWeight: FontWeight.w800,
      ),
      unselectedLabelStyle: const TextStyle(
        fontFamily: 'Roboto',
        fontSize: 14,
        fontWeight: FontWeight.w600,
      ),
      indicatorSize: TabBarIndicatorSize.label,
      dividerColor: isDark ? const Color(0xFF453B5D) : BingoGamePalette.line,
      indicatorColor: isDark
          ? const Color(0xFFC8B8FF)
          : BingoGamePalette.primary,
    ),
    snackBarTheme: SnackBarThemeData(
      behavior: SnackBarBehavior.floating,
      backgroundColor: isDark ? const Color(0xFF302645) : BingoGamePalette.plum,
      contentTextStyle: TextStyle(
        fontFamily: 'Roboto',
        color: isDark ? const Color(0xFFF4F6FA) : Colors.white,
        fontSize: 14,
        fontWeight: FontWeight.w600,
      ),
      actionTextColor: isDark ? BingoGamePalette.gold : BingoGamePalette.gold,
      closeIconColor: isDark ? const Color(0xFFF4F6FA) : Colors.white,
      elevation: 8,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.control),
        side: BorderSide(
          color: isDark ? const Color(0xFF584D70) : BingoGamePalette.plum,
        ),
      ),
    ),
    appBarTheme: AppBarTheme(
      backgroundColor: isDark
          ? const Color(0xFF171326)
          : BingoGamePalette.canvas,
      foregroundColor: isDark ? Colors.white : BingoGamePalette.ink,
      surfaceTintColor: Colors.transparent,
      centerTitle: true,
      titleSpacing: 20,
      titleTextStyle: TextStyle(
        fontFamily: 'Roboto',
        fontSize: 23,
        fontWeight: FontWeight.w800,
        color: isDark ? Colors.white : BingoGamePalette.ink,
        letterSpacing: -.5,
      ),
      scrolledUnderElevation: 0,
    ),
    inputDecorationTheme: InputDecorationTheme(
      filled: true,
      fillColor: scheme.surface,
      contentPadding: const EdgeInsets.symmetric(
        horizontal: PlayerSpacing.lg,
        vertical: PlayerSpacing.lg,
      ),
      border: outline,
      enabledBorder: outline.copyWith(
        borderSide: BorderSide(color: scheme.outlineVariant),
      ),
      focusedBorder: outline.copyWith(
        borderSide: BorderSide(color: inputHighlightColor, width: 2),
      ),
      errorBorder: outline.copyWith(
        borderSide: BorderSide(color: inputErrorColor),
      ),
      focusedErrorBorder: outline.copyWith(
        borderSide: BorderSide(color: inputErrorColor, width: 2),
      ),
      floatingLabelStyle: TextStyle(color: inputHighlightColor),
      errorStyle: TextStyle(color: inputErrorColor),
      errorMaxLines: 4,
    ),
    filledButtonTheme: FilledButtonThemeData(
      style: FilledButton.styleFrom(
        backgroundColor: BingoGamePalette.primary,
        foregroundColor: Colors.white,
        minimumSize: const Size(48, 48),
        padding: const EdgeInsets.symmetric(horizontal: 24, vertical: 16),
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(PlayerRadii.control),
        ),
        textStyle: const TextStyle(
          fontFamily: 'Roboto',
          fontSize: 16,
          fontWeight: FontWeight.w700,
        ),
      ),
    ),
    outlinedButtonTheme: OutlinedButtonThemeData(
      style: OutlinedButton.styleFrom(minimumSize: const Size(48, 48)),
    ),
    textButtonTheme: TextButtonThemeData(
      style: TextButton.styleFrom(minimumSize: const Size(48, 48)),
    ),
    listTileTheme: ListTileThemeData(
      contentPadding: const EdgeInsets.symmetric(
        horizontal: PlayerSpacing.lg,
        vertical: 6,
      ),
      iconColor: isDark ? scheme.onSurfaceVariant : scheme.secondary,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(PlayerRadii.control),
      ),
    ),
    progressIndicatorTheme: ProgressIndicatorThemeData(
      color: scheme.primary,
      linearTrackColor: scheme.surfaceContainerHighest,
      borderRadius: BorderRadius.circular(8),
    ),
    dividerTheme: DividerThemeData(color: scheme.outlineVariant, thickness: 1),
  );
}
