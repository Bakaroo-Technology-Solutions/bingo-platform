import 'dart:async';

import 'package:bingo_player/src/core/localization/ethiopian_date_time.dart';
import 'package:bingo_player/src/core/widgets/responsive_content.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/core/network/api_provider.dart';
import 'package:bingo_player/src/features/support/domain/support_models.dart';
import 'package:bingo_player/src/features/support/data/pending_support_ticket_storage.dart';
import 'package:bingo_player/src/features/auth/data/auth_session_controller.dart';
import 'package:uuid/uuid.dart';
import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

final playerSupportTicketsProvider =
    FutureProvider.autoDispose<SupportTicketPage>((ref) {
      return ref.watch(supportApiProvider).getMyTickets(page: 0, size: 20);
    });

const _categories = [
  'ACCOUNT',
  'WALLET',
  'GAME',
  'TECHNICAL',
  'BILLING',
  'OTHER',
];
const _priorities = ['LOW', 'NORMAL', 'HIGH', 'URGENT'];

class SupportScreen extends ConsumerStatefulWidget {
  const SupportScreen({super.key});

  @override
  ConsumerState<SupportScreen> createState() => _SupportScreenState();
}

class _SupportScreenState extends ConsumerState<SupportScreen> {
  final List<SupportTicketSummary> _additionalTickets = [];
  bool _loadingMore = false;
  bool _hasMore = true;
  int _nextPage = 1;

  Future<void> _loadMore(int nextPage) async {
    setState(() => _loadingMore = true);
    try {
      final page = await ref
          .read(supportApiProvider)
          .getMyTickets(page: nextPage, size: 20);
      if (mounted) {
        setState(() {
          _additionalTickets.addAll(page.content);
          _hasMore = !page.last;
          _nextPage = page.page + 1;
        });
      }
    } catch (error) {
      if (mounted) {
        final message =
            userFacingApiError(error, AppLocalizations.of(context)!) ??
            AppLocalizations.of(context)!.errorGeneric;
        ScaffoldMessenger.of(
          context,
        ).showSnackBar(SnackBar(content: Text(message)));
      }
    } finally {
      if (mounted) setState(() => _loadingMore = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final tickets = ref.watch(playerSupportTicketsProvider);

    return Scaffold(
      appBar: AppBar(
        title: Text(localizations.supportTitle),
        actions: [
          IconButton(
            key: const ValueKey('support-refresh-button'),
            tooltip: localizations.refresh,
            onPressed: () {
              setState(() {
                _additionalTickets.clear();
                _hasMore = true;
                _nextPage = 1;
              });
              ref.invalidate(playerSupportTicketsProvider);
            },
            icon: const Icon(Icons.refresh),
          ),
        ],
      ),
      body: ResponsiveContent(
        child: ListView(
          padding: const EdgeInsets.all(16),
          children: [
            Text(
              localizations.supportIntro,
              style: Theme.of(context).textTheme.bodyLarge,
            ),
            const SizedBox(height: 16),
            FilledButton.icon(
              key: const ValueKey('support-create-button'),
              onPressed: () async {
                final createdTicket = await Navigator.of(context)
                    .push<SupportTicketSummary>(
                      MaterialPageRoute(
                        builder: (_) => const SupportTicketFormScreen(),
                      ),
                    );
                if (createdTicket != null && context.mounted) {
                  ref.invalidate(playerSupportTicketsProvider);
                  ScaffoldMessenger.of(context).showSnackBar(
                    SnackBar(content: Text(localizations.supportSubmitted)),
                  );
                }
              },
              icon: const Icon(Icons.add),
              label: Text(localizations.supportCreateTicket),
            ),
            const SizedBox(height: 20),
            tickets.when(
              loading: () => const Center(
                child: Padding(
                  padding: EdgeInsets.all(24),
                  child: CircularProgressIndicator(),
                ),
              ),
              error: (error, _) => Column(
                children: [
                  Text(
                    userFacingApiError(error, localizations) ??
                        localizations.errorGeneric,
                    textAlign: TextAlign.center,
                  ),
                  const SizedBox(height: 8),
                  OutlinedButton(
                    onPressed: () =>
                        ref.invalidate(playerSupportTicketsProvider),
                    child: Text(localizations.retry),
                  ),
                ],
              ),
              data: (page) => page.content.isEmpty && _additionalTickets.isEmpty
                  ? Padding(
                      padding: const EdgeInsets.symmetric(vertical: 28),
                      child: Center(child: Text(localizations.supportEmpty)),
                    )
                  : Column(
                      children: <Widget>[
                        ...[...page.content, ..._additionalTickets].map(
                          (ticket) => Card(
                            child: ListTile(
                              key: ValueKey('support-ticket-${ticket.id}'),
                              title: Text(ticket.subject),
                              onTap: () => Navigator.of(context).push(
                                MaterialPageRoute(
                                  builder: (_) => SupportTicketDetailScreen(
                                    ticketId: ticket.id,
                                  ),
                                ),
                              ),
                              subtitle: Text(
                                '${ticket.ticketNumber} · ${ticket.category} · ${EthiopianDateTime.dateTime(ticket.createdAt, languageCode: Localizations.localeOf(context).languageCode)}',
                              ),
                              trailing: Column(
                                mainAxisAlignment: MainAxisAlignment.center,
                                crossAxisAlignment: CrossAxisAlignment.end,
                                children: [
                                  Text(ticket.status),
                                  Text(
                                    ticket.priority,
                                    style: Theme.of(
                                      context,
                                    ).textTheme.labelSmall,
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ),
                        if (_additionalTickets.isEmpty ? !page.last : _hasMore)
                          Padding(
                            padding: const EdgeInsets.symmetric(vertical: 12),
                            child: OutlinedButton(
                              onPressed: _loadingMore
                                  ? null
                                  : () => _loadMore(_nextPage),
                              child: _loadingMore
                                  ? const CircularProgressIndicator()
                                  : Text(localizations.supportLoadMore),
                            ),
                          ),
                      ],
                    ),
            ),
          ],
        ),
      ),
    );
  }
}

class SupportTicketDetailScreen extends ConsumerStatefulWidget {
  const SupportTicketDetailScreen({super.key, required this.ticketId});
  final int ticketId;
  @override
  ConsumerState<SupportTicketDetailScreen> createState() =>
      _SupportTicketDetailScreenState();
}

class _SupportTicketDetailScreenState
    extends ConsumerState<SupportTicketDetailScreen> {
  final _reply = TextEditingController();
  bool _busy = false;
  String? _error;
  late Future<SupportTicketDetail> _detail;
  @override
  void initState() {
    super.initState();
    _detail = ref.read(supportApiProvider).getMyTicket(widget.ticketId);
  }

  @override
  void dispose() {
    _reply.dispose();
    super.dispose();
  }

  Future<void> _send() async {
    if (_reply.text.trim().isEmpty || _busy) return;
    final user = ref.read(authSessionControllerProvider).session?.user;
    if (user == null) return;
    final body = _reply.text.trim();
    final storage = ref.read(pendingSupportTicketStorageProvider);
    String idempotencyKey;
    try {
      final pending = await storage.readReply(user.id, widget.ticketId);
      final retained = pending != null && pending.body == body
          ? pending
          : PendingSupportReply(body, const Uuid().v4());
      idempotencyKey = retained.key;
      await storage.writeReply(user.id, widget.ticketId, retained);
    } catch (_) {
      if (mounted) {
        setState(
          () => _error = AppLocalizations.of(context)!.supportReplySaveError,
        );
      }
      return;
    }
    setState(() {
      _busy = true;
      _error = null;
    });
    try {
      final result = await ref
          .read(supportApiProvider)
          .reply(widget.ticketId, body, idempotencyKey: idempotencyKey);
      try {
        await storage.clearReply(user.id, widget.ticketId);
      } catch (_) {
        // The same key safely replays if a later submission repeats this text.
      }
      if (!mounted) return;
      setState(() {
        _detail = Future.value(result);
        _reply.clear();
      });
    } catch (error) {
      final parsed = normalizeApiError(error);
      if (!parsed.outcomeUnknown && !parsed.cancelled) {
        try {
          await storage.clearReply(user.id, widget.ticketId);
        } catch (_) {
          // Replacing the stored body on the next attempt creates a fresh key.
        }
      }
      if (mounted) {
        setState(
          () => _error = parsed.cancelled
              ? null
              : (parsed.userMessage(AppLocalizations.of(context)!) == ''
                    ? AppLocalizations.of(context)!.supportReplyError
                    : parsed.userMessage(AppLocalizations.of(context)!)),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return Scaffold(
      appBar: AppBar(title: Text(localizations.supportConversationTitle)),
      body: FutureBuilder<SupportTicketDetail>(
        future: _detail,
        builder: (context, snapshot) {
          if (snapshot.hasError) {
            return Center(child: Text(localizations.supportLoadError));
          }
          if (!snapshot.hasData) {
            return const Center(child: CircularProgressIndicator());
          }
          final ticket = snapshot.data!;
          final closed = ticket.status == 'CLOSED';
          final currentUserId = ref
              .watch(authSessionControllerProvider)
              .session
              ?.user
              .id;
          return ResponsiveContent(
            child: Column(
              children: [
                Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        ticket.ticketNumber,
                        style: Theme.of(context).textTheme.labelLarge,
                      ),
                      Text(
                        ticket.subject,
                        style: Theme.of(context).textTheme.titleLarge,
                      ),
                      Text(localizations.supportStatus(ticket.status)),
                    ],
                  ),
                ),
                const Divider(height: 1),
                Expanded(
                  child: ListView(
                    padding: const EdgeInsets.all(16),
                    children: ticket.messages
                        .map(
                          (m) => Card(
                            child: ListTile(
                              title: Text(m.body),
                              subtitle: Column(
                                crossAxisAlignment: CrossAxisAlignment.start,
                                children: [
                                  Text(
                                    m.authorId == currentUserId
                                        ? localizations.supportYou
                                        : localizations.supportTeam,
                                  ),
                                  Text(
                                    EthiopianDateTime.dateTime(
                                      m.createdAt,
                                      languageCode: Localizations.localeOf(
                                        context,
                                      ).languageCode,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        )
                        .toList(),
                  ),
                ),
                if (!closed)
                  Padding(
                    padding: const EdgeInsets.all(16),
                    child: Column(
                      children: [
                        TextField(
                          controller: _reply,
                          minLines: 2,
                          maxLines: 5,
                          decoration: InputDecoration(
                            labelText: localizations.supportReply,
                          ),
                        ),
                        if (_error != null)
                          Text(
                            _error!,
                            style: TextStyle(
                              color: Theme.of(context).colorScheme.error,
                            ),
                          ),
                        Align(
                          alignment: Alignment.centerRight,
                          child: FilledButton(
                            onPressed: _busy ? null : _send,
                            child: _busy
                                ? const CircularProgressIndicator()
                                : Text(localizations.supportSendReply),
                          ),
                        ),
                      ],
                    ),
                  ),
              ],
            ),
          );
        },
      ),
    );
  }
}

class SupportTicketFormScreen extends ConsumerStatefulWidget {
  const SupportTicketFormScreen({super.key});

  @override
  ConsumerState<SupportTicketFormScreen> createState() =>
      _SupportTicketFormScreenState();
}

class _SupportTicketFormScreenState
    extends ConsumerState<SupportTicketFormScreen> {
  final _formKey = GlobalKey<FormState>();
  final _subjectController = TextEditingController();
  final _descriptionController = TextEditingController();
  String _category = 'OTHER';
  String _priority = 'NORMAL';
  String? _error;
  ApiError? _apiError;
  bool _submitting = false;
  bool _restoringPending = true;
  bool _pendingRestoreFailed = false;
  bool _pendingRestoreStarted = false;
  PendingSupportTicket? _pending;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) unawaited(_restorePendingTicket());
    });
  }

  Future<void> _restorePendingTicket() async {
    if (_pendingRestoreStarted) return;
    _pendingRestoreStarted = true;
    setState(() {
      _restoringPending = true;
      _pendingRestoreFailed = false;
      _error = null;
    });
    try {
      final user = ref.read(authSessionControllerProvider).session?.user;
      if (user == null) throw StateError('No authenticated player');
      final pending = await ref
          .read(pendingSupportTicketStorageProvider)
          .read(user.id);
      if (!mounted) return;
      setState(() {
        _pending = pending;
        if (pending != null) {
          _subjectController.text = pending.request.subject;
          _descriptionController.text = pending.request.description;
          _category = pending.request.category;
          _priority = pending.request.priority;
        }
      });
    } catch (_) {
      if (mounted) {
        setState(() {
          _pendingRestoreFailed = true;
          _error = AppLocalizations.of(context)!.supportPendingRestoreError;
        });
      }
    } finally {
      _restoringPending = false;
      if (mounted) setState(() {});
    }
  }

  @override
  void dispose() {
    _subjectController.dispose();
    _descriptionController.dispose();
    super.dispose();
  }

  Future<void> _submit() async {
    if (_submitting || _restoringPending || _pendingRestoreFailed) return;
    if (!_formKey.currentState!.validate()) return;
    final user = ref.read(authSessionControllerProvider).session?.user;
    if (user == null) return;
    final request =
        _pending?.request ??
        SupportTicketCreateRequest(
          subject: _subjectController.text.trim(),
          description: _descriptionController.text.trim(),
          category: _category,
          priority: _priority,
        );
    final pending =
        _pending ?? PendingSupportTicket(request, const Uuid().v4());
    try {
      await ref
          .read(pendingSupportTicketStorageProvider)
          .write(user.id, pending);
      _pending = pending;
    } catch (_) {
      setState(
        () => _error = AppLocalizations.of(context)!.supportRequestSaveError,
      );
      return;
    }
    setState(() {
      _submitting = true;
      _error = null;
      _apiError = null;
    });

    try {
      final ticket = await ref
          .read(supportApiProvider)
          .createTicket(request, idempotencyKey: pending.key);
      try {
        await ref.read(pendingSupportTicketStorageProvider).clear(user.id);
      } catch (_) {
        // Retaining the same key is safe; a later replay returns this ticket.
      }
      _pending = null;
      if (mounted) Navigator.of(context).pop(ticket);
    } catch (error) {
      if (mounted) {
        final parsed = normalizeApiError(error);
        if (!parsed.outcomeUnknown && !parsed.cancelled) {
          try {
            await ref.read(pendingSupportTicketStorageProvider).clear(user.id);
          } catch (_) {
            // Keep the saved request so retries cannot create a duplicate.
          }
          _pending = null;
        }
        setState(() {
          _submitting = false;
          _apiError = parsed;
          _error = parsed.cancelled
              ? null
              : parsed.userMessage(AppLocalizations.of(context)!);
        });
      }
    }
  }

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    final subjectError = fieldErrorMessage(_apiError, 'subject', localizations);
    final descriptionError = fieldErrorMessage(
      _apiError,
      'description',
      localizations,
    );
    final hasInlineError = subjectError != null || descriptionError != null;
    return Scaffold(
      appBar: AppBar(title: Text(localizations.supportCreateTicket)),
      body: ResponsiveContent(
        child: SafeArea(
          child: Form(
            key: _formKey,
            child: ListView(
              padding: const EdgeInsets.all(16),
              children: [
                TextFormField(
                  key: const ValueKey('support-subject-field'),
                  controller: _subjectController,
                  enabled: !_restoringPending && !_pendingRestoreFailed,
                  textCapitalization: TextCapitalization.sentences,
                  decoration: InputDecoration(
                    labelText: localizations.supportSubject,
                    errorText: subjectError,
                  ),
                  validator: (value) => value == null || value.trim().isEmpty
                      ? localizations.requiredField
                      : null,
                ),
                const SizedBox(height: 16),
                TextFormField(
                  key: const ValueKey('support-description-field'),
                  controller: _descriptionController,
                  enabled: !_restoringPending && !_pendingRestoreFailed,
                  minLines: 4,
                  maxLines: 7,
                  textCapitalization: TextCapitalization.sentences,
                  decoration: InputDecoration(
                    labelText: localizations.supportDescription,
                    errorText: descriptionError,
                  ),
                  validator: (value) => value == null || value.trim().isEmpty
                      ? localizations.requiredField
                      : null,
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  key: const ValueKey('support-category-field'),
                  initialValue: _category,
                  decoration: InputDecoration(
                    labelText: localizations.supportCategory,
                  ),
                  items: _categories
                      .map(
                        (value) =>
                            DropdownMenuItem(value: value, child: Text(value)),
                      )
                      .toList(),
                  onChanged:
                      _submitting ||
                          _restoringPending ||
                          _pendingRestoreFailed ||
                          _pending != null
                      ? null
                      : (value) =>
                            setState(() => _category = value ?? _category),
                ),
                const SizedBox(height: 16),
                DropdownButtonFormField<String>(
                  key: const ValueKey('support-priority-field'),
                  initialValue: _priority,
                  decoration: InputDecoration(
                    labelText: localizations.supportPriority,
                  ),
                  items: _priorities
                      .map(
                        (value) =>
                            DropdownMenuItem(value: value, child: Text(value)),
                      )
                      .toList(),
                  onChanged:
                      _submitting ||
                          _restoringPending ||
                          _pendingRestoreFailed ||
                          _pending != null
                      ? null
                      : (value) =>
                            setState(() => _priority = value ?? _priority),
                ),
                if (_error != null && !hasInlineError) ...[
                  const SizedBox(height: 16),
                  Text(
                    _error!,
                    style: TextStyle(
                      color: Theme.of(context).colorScheme.error,
                    ),
                  ),
                ],
                const SizedBox(height: 24),
                FilledButton(
                  key: const ValueKey('support-submit-button'),
                  onPressed:
                      _submitting || _restoringPending || _pendingRestoreFailed
                      ? null
                      : _submit,
                  child: _submitting
                      ? const SizedBox.square(
                          dimension: 20,
                          child: CircularProgressIndicator(strokeWidth: 2),
                        )
                      : Text(
                          _restoringPending
                              ? localizations.loading
                              : localizations.supportSubmit,
                        ),
                ),
                if (_pendingRestoreFailed)
                  TextButton(
                    key: const ValueKey('support-retry-pending-restore'),
                    onPressed: () {
                      _pendingRestoreStarted = false;
                      unawaited(_restorePendingTicket());
                    },
                    child: Text(localizations.retry),
                  ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
