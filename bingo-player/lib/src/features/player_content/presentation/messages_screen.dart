import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:bingo_player/l10n/app_localizations.dart';

class MessagesScreen extends ConsumerStatefulWidget {
  const MessagesScreen({super.key});

  @override
  ConsumerState<MessagesScreen> createState() => _MessagesScreenState();
}

class _MessagesScreenState extends ConsumerState<MessagesScreen> {
  late Future<List<PlayerAnnouncement>> _messages;
  final _readIds = <int>{};
  final _markingRead = <int>{};

  Future<void> _markRead(PlayerAnnouncement message) async {
    if (message.read ||
        _readIds.contains(message.id) ||
        !_markingRead.add(message.id)) {
      return;
    }
    try {
      await ref.read(playerContentApiProvider).markMessageRead(message.id);
      if (mounted) setState(() => _readIds.add(message.id));
    } catch (_) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text(AppLocalizations.of(context)!.errorGeneric)),
        );
      }
    } finally {
      _markingRead.remove(message.id);
    }
  }

  @override
  void initState() {
    super.initState();
    _messages = ref.read(playerContentApiProvider).getMessages();
  }

  Future<void> _refresh() async {
    setState(
      () => _messages = ref.read(playerContentApiProvider).getMessages(),
    );
    try {
      await _messages;
    } catch (_) {
      // The list displays the error and retry action.
    }
  }

  @override
  Widget build(BuildContext context) => Scaffold(
    appBar: AppBar(title: Text(AppLocalizations.of(context)!.messagesTitle)),
    body: ResponsiveContent(
      child: RefreshIndicator(
        onRefresh: _refresh,
        child: FutureBuilder<List<PlayerAnnouncement>>(
          future: _messages,
          builder: (context, snapshot) {
            if (snapshot.connectionState == ConnectionState.waiting) {
              return const Center(child: CircularProgressIndicator());
            }
            if (snapshot.hasError) {
              return ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                children: [
                  const SizedBox(height: 140),
                  Center(
                    child: Text(
                      AppLocalizations.of(context)!.messagesLoadError,
                    ),
                  ),
                  Center(
                    child: TextButton(
                      onPressed: _refresh,
                      child: Text(AppLocalizations.of(context)!.retry),
                    ),
                  ),
                ],
              );
            }
            final messages = snapshot.data ?? const [];
            if (messages.isEmpty) {
              return ListView(
                physics: const AlwaysScrollableScrollPhysics(),
                children: [
                  SizedBox(height: 140),
                  Center(child: Icon(Icons.mark_email_read_outlined, size: 48)),
                  Center(
                    child: Padding(
                      padding: const EdgeInsets.all(16),
                      child: Text(AppLocalizations.of(context)!.messagesEmpty),
                    ),
                  ),
                ],
              );
            }
            final language = Localizations.localeOf(context).languageCode;
            return ListView.separated(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: const EdgeInsets.all(16),
              itemCount: messages.length,
              separatorBuilder: (_, _) => const SizedBox(height: 10),
              itemBuilder: (context, index) {
                final message = messages[index];
                final read = message.read || _readIds.contains(message.id);
                final amharic = language == 'am';
                final title = amharic && (message.titleAm?.isNotEmpty ?? false)
                    ? message.titleAm!
                    : message.titleEn;
                final body = amharic && (message.bodyAm?.isNotEmpty ?? false)
                    ? message.bodyAm!
                    : message.bodyEn;
                return Card(
                  child: ExpansionTile(
                    key: PageStorageKey('message-${message.id}'),
                    shape: const Border(),
                    collapsedShape: const Border(),
                    leading: Icon(
                      read
                          ? Icons.drafts_outlined
                          : Icons.mark_email_unread_outlined,
                    ),
                    title: Text(
                      title,
                      style: TextStyle(
                        fontWeight: read ? FontWeight.w500 : FontWeight.w800,
                      ),
                    ),
                    subtitle: Text(
                      EthiopianDateTime.date(
                        message.createdAt,
                        languageCode: language,
                      ),
                    ),
                    onExpansionChanged: (expanded) {
                      if (expanded) _markRead(message);
                    },
                    children: [
                      Padding(
                        padding: const EdgeInsets.fromLTRB(16, 0, 16, 16),
                        child: Align(
                          alignment: AlignmentDirectional.centerStart,
                          child: Text(body),
                        ),
                      ),
                    ],
                  ),
                );
              },
            );
          },
        ),
      ),
    ),
  );
}
