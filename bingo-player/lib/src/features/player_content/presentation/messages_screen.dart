import 'dart:async';

import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:bingo_player/src/features/player_content/domain/player_content_models.dart';
import 'package:bingo_player/src/features/player_content/presentation/notification_providers.dart';
import 'package:bingo_player/src/features/player_content/presentation/game_history_screen.dart';
import 'package:bingo_player/src/features/wallet/presentation/wallet_screen.dart';
import 'package:bingo_player/src/features/support/presentation/support_screen.dart';
import 'package:bingo_player/src/features/community/presentation/private_games_screen.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:intl/intl.dart';

class MessagesScreen extends ConsumerStatefulWidget {
  const MessagesScreen({super.key});
  @override
  ConsumerState<MessagesScreen> createState() => _MessagesScreenState();
}

class _MessagesScreenState extends ConsumerState<MessagesScreen>
    with WidgetsBindingObserver {
  static const _categories = <String, String?>{
    'all': null,
    'unread': 'UNREAD',
    'wallet': 'WALLET',
    'games': 'GAME',
    'claims': 'WIN_CLAIM',
    'rewards': 'REWARD',
    'account': 'ACCOUNT',
    'support': 'SUPPORT',
    'announcements': 'ANNOUNCEMENT',
  };
  String _filter = 'all';
  bool? _readFilter;
  final List<PlayerNotificationItem> _items = [];
  int _page = 0;
  bool _loading = true, _loadingMore = false, _last = false;
  Object? _error;
  int? _loadedUserId;

  String _label(String key, String language) => switch (key) {
    'all' => {'am': 'ሁሉም', 'ti': 'ኩሉ', 'en': 'All'}[language] ?? 'All',
    'unread' =>
      {'am': 'ያልተነበቡ', 'ti': 'ዘይተነበቡ', 'en': 'Unread'}[language] ?? 'Unread',
    'wallet' =>
      {'am': 'Wallet', 'ti': 'Wallet', 'en': 'Wallet'}[language] ?? 'Wallet',
    'games' =>
      {'am': 'ጨዋታዎች', 'ti': 'ጸወታታት', 'en': 'Games'}[language] ?? 'Games',
    'claims' =>
      {
            'am': 'የማሸነፍ ጥያቄዎችና ሽልማቶች',
            'ti': 'ሕቶታትን ሽልማትን',
            'en': 'Claims & prizes',
          }[language] ??
          'Claims & prizes',
    'rewards' =>
      {'am': 'ሽልማቶች', 'ti': 'ሽልማታት', 'en': 'Rewards'}[language] ?? 'Rewards',
    'account' =>
      {
            'am': 'መለያና ደህንነት',
            'ti': 'ኣካውንትን ድሕነትን',
            'en': 'Account & security',
          }[language] ??
          'Account & security',
    'support' =>
      {'am': 'ድጋፍ', 'ti': 'ደገፍ', 'en': 'Support'}[language] ?? 'Support',
    'announcements' =>
      {'am': 'ማስታወቂያዎች', 'ti': 'ምልክታታት', 'en': 'Announcements'}[language] ??
          'Announcements',
    _ => key,
  };

  String _text(String key, String language) => switch (key) {
    'allStatus' =>
      {'am': 'ሁሉም ሁኔታ', 'ti': 'ኩሉ ኩነታት', 'en': 'All status'}[language] ??
          'All status',
    'read' => {'am': 'የተነበቡ', 'ti': 'ዝተነበቡ', 'en': 'Read'}[language] ?? 'Read',
    'unread' => _label('unread', language),
    'markAll' =>
      {
            'am': 'ሁሉንም እንደተነበቡ ምልክት አድርግ',
            'ti': 'ንኹሉ ከም ዝተነበበ ምልክት ግበር',
            'en': 'Mark all as read',
          }[language] ??
          'Mark all as read',
    'open' => {'am': 'ክፈት', 'ti': 'ክፈት', 'en': 'Open'}[language] ?? 'Open',
    _ => key,
  };

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _load(reset: true);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed && mounted) _load(reset: true);
  }

  Future<void> _load({bool reset = false}) async {
    final requestUserId = ref
        .read(authSessionControllerProvider)
        .session
        ?.user
        .id;
    if (reset) {
      setState(() {
        _loadedUserId = requestUserId;
        _loading = true;
        _error = null;
        _page = 0;
        _items.clear();
        _last = false;
      });
    } else {
      setState(() {
        _loadingMore = true;
        _error = null;
      });
    }
    try {
      final categoryKey = _categories[_filter];
      final result = await ref
          .read(playerContentApiProvider)
          .getNotifications(
            page: reset ? 0 : _page + 1,
            category: categoryKey == 'UNREAD' ? null : categoryKey,
            read: categoryKey == 'UNREAD' ? false : _readFilter,
          );
      if (!mounted) return;
      if (ref.read(authSessionControllerProvider).session?.user.id !=
          requestUserId) {
        return;
      }
      setState(() {
        _items.addAll(result.content);
        _page = result.page;
        _last = result.last;
        _loading = false;
        _loadingMore = false;
      });
      final id = ref.read(authSessionControllerProvider).session?.user.id;
      if (id != null) ref.invalidate(notificationUnreadCountProvider(id));
    } catch (e) {
      if (mounted &&
          ref.read(authSessionControllerProvider).session?.user.id ==
              requestUserId) {
        setState(() {
          _error = e;
          _loading = false;
          _loadingMore = false;
        });
      }
    }
  }

  Future<void> _markRead(PlayerNotificationItem item) async {
    if (item.read) return;
    try {
      await ref.read(playerContentApiProvider).markNotificationRead(item.id);
      if (!mounted) return;
      setState(() {
        final i = _items.indexWhere((x) => x.id == item.id);
        if (i >= 0) {
          _items[i] = PlayerNotificationItem(
            id: item.id,
            category: item.category,
            priority: item.priority,
            title: item.title,
            body: item.body,
            actionLabel: item.actionLabel,
            deepLink: item.deepLink,
            createdAt: item.createdAt,
            read: true,
            expiresAt: item.expiresAt,
            groupKey: item.groupKey,
          );
        }
      });
      final id = ref.read(authSessionControllerProvider).session?.user.id;
      if (id != null) ref.invalidate(notificationUnreadCountProvider(id));
    } catch (_) {
      if (mounted) _snack(AppLocalizations.of(context)!.errorGeneric);
    }
  }

  void _snack(String text) =>
      ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(text)));

  IconData _icon(String category) => switch (category) {
    'DEPOSIT' ||
    'WITHDRAWAL' ||
    'WALLET' => Icons.account_balance_wallet_outlined,
    'GAME' || 'TICKET' || 'PRIVATE_GAME' => Icons.sports_esports_outlined,
    'WIN_CLAIM' || 'PRIZE' => Icons.emoji_events_outlined,
    'REWARD' => Icons.card_giftcard_outlined,
    'ACCOUNT' || 'SECURITY' => Icons.shield_outlined,
    'SUPPORT' => Icons.support_agent_outlined,
    'ANNOUNCEMENT' => Icons.campaign_outlined,
    _ => Icons.notifications_none_rounded,
  };

  Color _statusColor(PlayerNotificationItem n, ColorScheme colors) => n.read
      ? colors.onSurfaceVariant
      : switch (n.priority) {
          'CRITICAL' => colors.error,
          'HIGH' => colors.onTertiaryContainer,
          _ => colors.primary,
        };

  String _dateGroup(DateTime value, String language) {
    final d = value.toLocal();
    final now = DateTime.now();
    if (d.year == now.year && d.month == now.month && d.day == now.day) {
      return {'en': 'Today', 'am': 'ዛሬ', 'ti': 'ሎሚ'}[language]!;
    }
    final yesterday = now.subtract(const Duration(days: 1));
    if (d.year == yesterday.year &&
        d.month == yesterday.month &&
        d.day == yesterday.day) {
      return {'en': 'Yesterday', 'am': 'ትማሊ', 'ti': 'ትማሊ'}[language]!;
    }
    return EthiopianDateTime.date(d, languageCode: language);
  }

  Future<void> _open(PlayerNotificationItem item) async {
    unawaited(_markRead(item));
    var detail = item;
    try {
      detail = await ref
          .read(playerContentApiProvider)
          .getNotification(item.id);
    } catch (_) {
      if (mounted) {
        _snack(
          {
                'en': 'This item is no longer available.',
                'am': 'ይህ ንጥል አሁን አይገኝም።',
                'ti': 'እዚ ኣቕሓ ኣይርከብን።',
              }[Localizations.localeOf(context).languageCode] ??
              'This item is no longer available.',
        );
      }
      return;
    }
    if (!mounted) return;
    item = detail;
    showModalBottomSheet<void>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      builder: (sheetContext) => Padding(
        padding: const EdgeInsets.fromLTRB(22, 16, 22, 26),
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 600),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Row(
                children: [
                  Icon(
                    _icon(item.category),
                    color: Theme.of(context).colorScheme.primary,
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      item.title,
                      style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        fontWeight: FontWeight.w800,
                      ),
                    ),
                  ),
                ],
              ),
              const SizedBox(height: 12),
              Align(
                alignment: AlignmentDirectional.centerStart,
                child: Text(item.body),
              ),
              const SizedBox(height: 14),
              Text(
                EthiopianDateTime.dateTime(
                  item.createdAt,
                  languageCode: Localizations.localeOf(context).languageCode,
                ),
                style: Theme.of(context).textTheme.bodySmall,
              ),
              if (item.deepLink != null && item.deepLink!.isNotEmpty) ...[
                const SizedBox(height: 18),
                SizedBox(
                  width: double.infinity,
                  child: FilledButton(
                    onPressed: () {
                      Navigator.pop(sheetContext);
                      _navigate(item.deepLink!);
                    },
                    child: Text(
                      item.actionLabel?.trim().isNotEmpty == true
                          ? item.actionLabel!
                          : _text(
                              'open',
                              Localizations.localeOf(context).languageCode,
                            ),
                    ),
                  ),
                ),
              ],
            ],
          ),
        ),
      ),
    );
  }

  void _navigate(String link) {
    // Only recognize known internal destinations; arbitrary links are never opened.
    final uri = Uri.tryParse(link);
    final path = uri?.path ?? '';
    final segments = uri?.pathSegments ?? const <String>[];
    if (path.startsWith('/wallet') ||
        path.startsWith('/deposit') ||
        path.startsWith('/withdrawal') ||
        path.startsWith('/transactions')) {
      final walletTab =
          path.startsWith('/deposit') || path.startsWith('/wallet/deposit')
          ? 1
          : path.startsWith('/withdrawal') ||
                path.startsWith('/wallet/withdrawal')
          ? 3
          : 0;
      Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (_) => WalletScreen(initialTab: walletTab),
        ),
      );
    } else if (path.startsWith('/game') ||
        path.startsWith('/ticket') ||
        path.startsWith('/claim') ||
        path.startsWith('/prize')) {
      Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (_) => GameHistoryScreen(initialDeepLink: path),
        ),
      );
    } else if (path.startsWith('/support')) {
      Navigator.of(
        context,
      ).push(MaterialPageRoute<void>(builder: (_) => const SupportScreen()));
    } else if (path.startsWith('/private-game')) {
      Navigator.of(context).push(
        MaterialPageRoute<void>(
          builder: (_) => PrivateGamesScreen(
            initialRoomId: segments.length > 1
                ? int.tryParse(segments[1])
                : null,
          ),
        ),
      );
    } else {
      _snack(
        {
              'en': 'This item is no longer available.',
              'am': 'ይህ ንጥል አሁን አይገኝም።',
              'ti': 'እዚ ኣቕሓ ኣይርከብን።',
            }[Localizations.localeOf(context).languageCode] ??
            'This item is no longer available.',
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final language = Localizations.localeOf(context).languageCode;
    final activeUserId = ref
        .watch(authSessionControllerProvider)
        .session
        ?.user
        .id;
    ref.listen(authSessionControllerProvider, (previous, next) {
      final previousId = previous?.session?.user.id;
      final nextId = next.session?.user.id;
      if (previousId != nextId || _loadedUserId != nextId) {
        _load(reset: true);
      }
    });
    ref.listen(notificationRealtimeEventProvider, (previous, next) {
      if (next == null ||
          next.sequence == previous?.sequence ||
          next.userId != activeUserId ||
          !mounted) {
        return;
      }
      if (next.type == 'NOTIFICATION_CREATED' ||
          next.type == 'REST_RECONCILE') {
        unawaited(_load(reset: true));
      } else {
        setState(() {
          for (var i = 0; i < _items.length; i++) {
            final item = _items[i];
            if (next.type == 'ALL_NOTIFICATIONS_READ' ||
                item.id == next.notificationId) {
              _items[i] = PlayerNotificationItem(
                id: item.id,
                category: item.category,
                priority: item.priority,
                title: item.title,
                body: item.body,
                actionLabel: item.actionLabel,
                deepLink: item.deepLink,
                createdAt: item.createdAt,
                read: true,
                expiresAt: item.expiresAt,
                groupKey: item.groupKey,
              );
            }
          }
        });
      }
    });
    return Scaffold(
      appBar: AppBar(
        title: Text(l.notificationsTitle),
        actions: [
          if (_items.any((item) => !item.read))
            IconButton(
              tooltip: _text('markAll', language),
              icon: const Icon(Icons.done_all_rounded),
              onPressed: () async {
                try {
                  await ref
                      .read(playerContentApiProvider)
                      .markAllNotificationsRead();
                  if (mounted) await _load(reset: true);
                } catch (_) {
                  if (mounted) _snack(l.errorGeneric);
                }
              },
            ),
        ],
      ),
      body: ResponsiveContent(
        child: Column(
          children: [
            SizedBox(
              height: 56,
              child: ListView(
                scrollDirection: Axis.horizontal,
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 8,
                ),
                children: [
                  for (final key in _categories.keys)
                    Padding(
                      padding: const EdgeInsetsDirectional.only(end: 8),
                      child: ChoiceChip(
                        label: Text(_label(key, language)),
                        selected: _filter == key,
                        onSelected: (_) {
                          setState(() => _filter = key);
                          _load(reset: true);
                        },
                      ),
                    ),
                ],
              ),
            ),
            Padding(
              padding: const EdgeInsetsDirectional.fromSTEB(16, 0, 16, 8),
              child: Row(
                children: [
                  TextButton.icon(
                    onPressed: () {
                      setState(
                        () => _readFilter = _readFilter == null
                            ? false
                            : _readFilter == false
                            ? true
                            : null,
                      );
                      _load(reset: true);
                    },
                    icon: Icon(
                      _readFilter == true
                          ? Icons.mark_email_read_outlined
                          : _readFilter == false
                          ? Icons.mark_email_unread_outlined
                          : Icons.filter_list,
                    ),
                    label: Text(
                      _readFilter == null
                          ? _text('allStatus', language)
                          : _text(_readFilter! ? 'read' : 'unread', language),
                    ),
                  ),
                ],
              ),
            ),
            Expanded(
              child: RefreshIndicator(
                onRefresh: () => _load(reset: true),
                child: _notificationList(l),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _notificationList(AppLocalizations l) {
    if (_loading) {
      return ListView(
        children: [
          SizedBox(
            height: 220,
            child: Center(child: CircularProgressIndicator()),
          ),
        ],
      );
    }
    if (_error != null) {
      return ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        children: [
          const SizedBox(height: 120),
          const Center(child: Icon(Icons.wifi_off_rounded, size: 44)),
          const SizedBox(height: 12),
          Center(child: Text(l.messagesLoadError)),
          Center(
            child: TextButton(
              onPressed: () => _load(reset: true),
              child: Text(l.retry),
            ),
          ),
        ],
      );
    }
    if (_items.isEmpty) {
      return ListView(
        physics: const AlwaysScrollableScrollPhysics(),
        children: [
          const SizedBox(height: 130),
          const Center(child: Icon(Icons.notifications_none_rounded, size: 52)),
          const SizedBox(height: 12),
          Center(child: Text(l.messagesEmpty)),
        ],
      );
    }
    return NotificationListener<ScrollNotification>(
      onNotification: (notification) {
        if (notification.metrics.pixels >=
                notification.metrics.maxScrollExtent - 180 &&
            !_last &&
            !_loadingMore) {
          _load();
        }
        return false;
      },
      child: ListView.builder(
        physics: const AlwaysScrollableScrollPhysics(),
        padding: const EdgeInsets.fromLTRB(14, 4, 14, 24),
        itemCount: _items.length + (_loadingMore ? 1 : 0),
        itemBuilder: (context, index) {
          if (index >= _items.length) {
            return const Center(
              child: Padding(
                padding: EdgeInsets.all(16),
                child: CircularProgressIndicator(),
              ),
            );
          }
          final item = _items[index];
          final first =
              index == 0 ||
              _dateGroup(
                    _items[index - 1].createdAt,
                    Localizations.localeOf(context).languageCode,
                  ) !=
                  _dateGroup(
                    item.createdAt,
                    Localizations.localeOf(context).languageCode,
                  );
          return Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (first)
                Padding(
                  padding: const EdgeInsets.fromLTRB(6, 14, 6, 8),
                  child: Text(
                    _dateGroup(
                      item.createdAt,
                      Localizations.localeOf(context).languageCode,
                    ),
                    style: Theme.of(context).textTheme.titleSmall?.copyWith(
                      fontWeight: FontWeight.w800,
                    ),
                  ),
                ),
              Card(
                clipBehavior: Clip.antiAlias,
                child: InkWell(
                  onTap: () => _open(item),
                  child: Padding(
                    padding: const EdgeInsets.all(14),
                    child: Row(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        Container(
                          width: 44,
                          height: 44,
                          decoration: BoxDecoration(
                            color: _statusColor(
                              item,
                              Theme.of(context).colorScheme,
                            ).withValues(alpha: .12),
                            borderRadius: BorderRadius.circular(14),
                          ),
                          child: Icon(
                            _icon(item.category),
                            color: _statusColor(
                              item,
                              Theme.of(context).colorScheme,
                            ),
                          ),
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Row(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Expanded(
                                    child: Text(
                                      item.title,
                                      style: TextStyle(
                                        fontWeight: item.read
                                            ? FontWeight.w500
                                            : FontWeight.w800,
                                      ),
                                    ),
                                  ),
                                  if (!item.read)
                                    Container(
                                      width: 9,
                                      height: 9,
                                      margin: const EdgeInsets.only(
                                        top: 6,
                                        left: 8,
                                      ),
                                      decoration: BoxDecoration(
                                        color: _statusColor(
                                          item,
                                          Theme.of(context).colorScheme,
                                        ),
                                        shape: BoxShape.circle,
                                      ),
                                    ),
                                ],
                              ),
                              const SizedBox(height: 5),
                              Text(
                                item.body,
                                maxLines: 2,
                                overflow: TextOverflow.ellipsis,
                                style: Theme.of(context).textTheme.bodyMedium
                                    ?.copyWith(
                                      color: Theme.of(
                                        context,
                                      ).colorScheme.onSurfaceVariant,
                                    ),
                              ),
                              const SizedBox(height: 8),
                              Text(
                                _relative(
                                  item.createdAt,
                                  Localizations.localeOf(context).languageCode,
                                ),
                                style: Theme.of(context).textTheme.labelSmall,
                              ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 4),
            ],
          );
        },
      ),
    );
  }

  String _relative(DateTime value, String language) {
    final minutes = DateTime.now().difference(value.toLocal()).inMinutes;
    if (minutes < 1) {
      return {'en': 'Just now', 'am': 'አሁን', 'ti': 'ሕጂ'}[language] ??
          'Just now';
    }
    if (minutes < 60) return '$minutes min';
    final hours = minutes ~/ 60;
    if (hours < 24) return '$hours hr';
    return DateFormat(
      'h:mm a',
      language == 'am' ? 'am' : 'en',
    ).format(value.toLocal());
  }
}
