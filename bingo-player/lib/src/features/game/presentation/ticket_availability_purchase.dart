import 'package:bingo_player/src/core/widgets/purchase_progress_dialog.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';

/// Rechecks inventory and obtains consent before reducing a purchase quantity.
/// Unknown outcomes and partially committed purchases are never retried here.
Future<PurchaseFlowResult?> purchaseAvailableTickets({
  required BuildContext context,
  required int requestedCount,
  required Future<GameSession> Function() loadSession,
  required Future<PurchaseFlowResult?> Function(int count) purchase,
}) async {
  var quantity = requestedCount;
  ApiError? refreshError;
  Future<GameSession?> refresh() async {
    if (!context.mounted) return null;
    try {
      return await runWithProgressDialog<GameSession>(
        context: context,
        message: AppLocalizations.of(context)!.loading,
        operation: loadSession,
      );
    } catch (error) {
      refreshError = normalizeApiError(error);
      return null;
    }
  }

  var session = await refresh();
  if (!context.mounted) return null;
  if (session == null) {
    return PurchaseFlowResult(purchasedCount: 0, error: refreshError);
  }
  while (context.mounted) {
    final available = session!.availableSeats;
    if (session.state == 'OPEN' && available < quantity) {
      if (available <= 0) {
        return PurchaseFlowResult(
          purchasedCount: 0,
          error: ApiError(code: 'SESSION_CAPACITY_REACHED', statusCode: 409),
        );
      }
      if (!context.mounted) return null;
      final l = AppLocalizations.of(context)!;
      final accepted = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          key: const ValueKey('available-tickets-confirmation'),
          title: Text(l.availableTicketsTitle),
          content: Text(l.buyAvailableTicketsPrompt(available)),
          actions: [
            TextButton(
              key: const ValueKey('decline-available-tickets'),
              onPressed: () => Navigator.pop(dialogContext, false),
              child: Text(l.buyAvailableTicketsNo),
            ),
            FilledButton(
              key: const ValueKey('accept-available-tickets'),
              onPressed: () => Navigator.pop(dialogContext, true),
              child: Text(l.buyAvailableTicketsYes(available)),
            ),
          ],
        ),
      );
      if (accepted != true || !context.mounted) return null;
      quantity = available;
    }
    final result = await purchase(quantity);
    if (!context.mounted ||
        result == null ||
        result.purchasedCount > 0 ||
        result.error?.outcomeUnknown == true ||
        result.error?.code != 'SESSION_CAPACITY_REACHED') {
      return result;
    }
    final latest = await refresh();
    // A retry is safe only after a definitive rejection, with a strictly
    // smaller quantity and renewed consent. Preserve the original error if
    // availability cannot be established.
    if (latest == null ||
        latest.state != 'OPEN' ||
        latest.availableSeats >= quantity) {
      return result;
    }
    session = latest;
  }
  return null;
}
