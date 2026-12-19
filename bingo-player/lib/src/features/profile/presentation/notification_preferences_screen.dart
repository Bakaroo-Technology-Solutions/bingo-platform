import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/features/profile/presentation/notification_preferences_card.dart';
import 'package:flutter/material.dart';

class NotificationPreferencesScreen extends StatelessWidget {
  const NotificationPreferencesScreen({super.key});

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(l.notificationPreferencesTitle)),
      body: ResponsiveContent(
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: const [NotificationPreferencesCard(compact: false)],
        ),
      ),
    );
  }
}
