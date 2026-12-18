import 'dart:async';

import 'package:bingo_player/src/core/theme/app_theme.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/core/config/app_config.dart';
import 'package:bingo_player/src/core/localization/app_locale_controller.dart';
import 'package:bingo_player/src/core/localization/player_localization_delegates.dart';
import 'package:bingo_player/src/core/storage/session_storage.dart';
import 'package:bingo_player/src/core/storage/player_preferences.dart';
import 'package:bingo_player/src/features/auth/presentation/auth_gate.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:bingo_player/l10n/app_localizations.dart';

class BingoApp extends StatelessWidget {
  const BingoApp({super.key, this.config});

  final AppConfig? config;

  @override
  Widget build(BuildContext context) {
    return ProviderScope(
      overrides: config == null
          ? const []
          : [appConfigProvider.overrideWithValue(config!)],
      child: const _BingoAppView(),
    );
  }
}

class _BingoAppView extends ConsumerWidget {
  const _BingoAppView();

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    final appConfig = ref.watch(appConfigProvider);
    final locale = ref.watch(appLocaleControllerProvider);
    final preferences = ref.watch(playerPreferencesProvider);
    ref.watch(sessionStorageProvider);
    ref.listen(authSessionControllerProvider, (previous, next) {
      final autoMarkDefault = next.session?.user.autoMarkCalledNumbers;
      if (autoMarkDefault != null &&
          autoMarkDefault != previous?.session?.user.autoMarkCalledNumbers) {
        unawaited(
          ref
              .read(playerPreferencesProvider)
              .applyAutoMarkDefault(autoMarkDefault),
        );
      }
      final language = next.session?.user.preferredLanguage;
      if (language != null &&
          language != previous?.session?.user.preferredLanguage) {
        unawaited(
          ref
              .read(appLocaleControllerProvider.notifier)
              .setLocale(AppLocaleController.localeFor(language)),
        );
      }
    });

    return MaterialApp(
      debugShowCheckedModeBanner: false,
      locale: locale,
      onGenerateTitle: (context) => AppLocalizations.of(context)!.appTitle,
      theme: buildAppTheme(),
      darkTheme: buildAppTheme(brightness: Brightness.dark),
      themeMode: preferences.themeMode,
      builder: (context, child) => ColoredBox(
        color: Theme.of(context).scaffoldBackgroundColor,
        child: SafeArea(
          top: false,
          bottom: false,
          child: ResponsiveContent(maxWidth: 1200, child: child!),
        ),
      ),
      localizationsDelegates: playerLocalizationDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: !appConfig.isValid
          ? _MissingConfigView(problem: appConfig.problem!)
          : const AuthGate(),
    );
  }
}

class _MissingConfigView extends StatelessWidget {
  const _MissingConfigView({required this.problem});

  final ApiBaseUrlProblem problem;

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return Scaffold(
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 520),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Text(
                  problem == ApiBaseUrlProblem.missing
                      ? localizations.missingApiBaseUrlTitle
                      : localizations.invalidApiBaseUrlTitle,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                const SizedBox(height: 12),
                Text(
                  problem == ApiBaseUrlProblem.missing
                      ? localizations.missingApiBaseUrlBody
                      : localizations.invalidApiBaseUrlBody,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
