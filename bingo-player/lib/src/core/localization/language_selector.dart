import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/localization/app_locale_controller.dart';
import 'package:bingo_player/src/features/auth/data/auth_repository.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

class LanguageSelector extends ConsumerStatefulWidget {
  const LanguageSelector({super.key});

  @override
  ConsumerState<LanguageSelector> createState() => _LanguageSelectorState();
}

class _LanguageSelectorState extends ConsumerState<LanguageSelector> {
  Locale? _savingLocale;

  Future<void> _saveLanguage(Locale locale) async {
    if (_savingLocale != null) return;
    setState(() => _savingLocale = locale);
    final localeController = ref.read(appLocaleControllerProvider.notifier);
    final currentSession = ref.read(authSessionControllerProvider).session;
    final preferencesRequest = currentSession == null
        ? null
        : (
            repository: ref.read(authRepositoryProvider),
            sessionController: ref.read(authSessionControllerProvider.notifier),
            session: currentSession,
          );
    try {
      await localeController.setLocale(locale);
      if (preferencesRequest != null) {
        final user = await preferencesRequest.repository.updatePreferences(
          preferredLanguage: locale.languageCode,
        );
        final applied = await preferencesRequest.sessionController.updateUser(
          user,
          expectedAccessToken: preferencesRequest.session.accessToken,
        );
        if (!applied) return;
      }
    } catch (error, stackTrace) {
      FlutterError.reportError(
        FlutterErrorDetails(
          exception: error,
          stack: stackTrace,
          library: 'player language preferences',
        ),
      );
      if (mounted) {
        final localizations = AppLocalizations.of(context)!;
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(
            content: Text(localizations.languagePreferenceSaveFailed),
            action: SnackBarAction(
              label: localizations.retry,
              onPressed: () => unawaited(_saveLanguage(locale)),
            ),
          ),
        );
      }
    } finally {
      if (mounted) setState(() => _savingLocale = null);
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final locale = ref.watch(appLocaleControllerProvider);

    return Semantics(
      label: localizations.languageSelectorLabel,
      child: DropdownButton<Locale>(
        key: const ValueKey('player-language-selector'),
        value: locale,
        isDense: true,
        underline: const SizedBox.shrink(),
        onChanged: _savingLocale == null
            ? (nextLocale) {
                if (nextLocale != null) unawaited(_saveLanguage(nextLocale));
              }
            : null,
        items: [
          DropdownMenuItem(
            value: const Locale('en'),
            child: Text(localizations.languageEnglish),
          ),
          DropdownMenuItem(
            value: const Locale('am'),
            child: Text(localizations.languageAmharic),
          ),
          DropdownMenuItem(
            value: const Locale('ti'),
            child: Text(localizations.languageTigrinya),
          ),
        ],
      ),
    );
  }
}
