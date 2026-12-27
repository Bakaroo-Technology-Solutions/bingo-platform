import 'package:bingo_player/src/core/widgets/purchase_progress_dialog.dart';
import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/network/api_error.dart';
import 'package:bingo_player/src/features/game/application/live_game_controller.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';

/// Rechecks sales, inventory, and quote before requesting purchase consent.
/// Unknown outcomes and partially committed purchases are never retried here.
Future<PurchaseFlowResult?> purchaseAvailableTickets({
  required BuildContext context,
  required GameSession initialSession,
  required int requestedCount,
  required Future<GameSession> Function() loadSession,
  required Future<PurchaseFlowResult?> Function(int count, GameSession quote)
  purchase,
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
    return PurchaseFlowResult(
      purchasedCount: 0,
      remainingCount: quantity,
      currency: initialSession.currency,
      error: refreshError,
    );
  }
  while (context.mounted) {
    final salesCutoff =
        session!.ticketSalesCutoffAt ??
        (session.ticketSalesCloseOnSessionStart == true
            ? session.scheduledStartAt
            : null);
    if (session.state.toUpperCase() != 'OPEN') {
      return PurchaseFlowResult(
        purchasedCount: 0,
        remainingCount: quantity,
        currency: session.currency,
        error: ApiError(code: 'SESSION_CLOSED', statusCode: 409),
      );
    }
    if (salesCutoff != null &&
        !DateTime.now().toUtc().isBefore(salesCutoff.toUtc())) {
      return PurchaseFlowResult(
        purchasedCount: 0,
        remainingCount: quantity,
        currency: session.currency,
        error: ApiError(code: 'SESSION_SALES_CUTOFF_REACHED', statusCode: 409),
      );
    }
    final available = session.availableSeats;
    final ticketPriceMinor = parseAmountMinorUnits(session.ticketPrice);
    final quantityReduced = available < quantity;
    if (quantityReduced && available <= 0) {
      return PurchaseFlowResult(
        purchasedCount: 0,
        remainingCount: quantity,
        currency: session.currency,
        error: ApiError(code: 'SESSION_CAPACITY_REACHED', statusCode: 409),
      );
    }
    final termsChanged =
        session.ticketPrice != initialSession.ticketPrice ||
        session.currency != initialSession.currency;
    if (quantityReduced || termsChanged) {
      if (!context.mounted) return null;
      final l = AppLocalizations.of(context)!;
      final purchaseQuantity = quantityReduced ? available : quantity;
      final accepted = await showDialog<bool>(
        context: context,
        builder: (dialogContext) => AlertDialog(
          key: const ValueKey('available-tickets-confirmation'),
          title: Text(
            termsChanged
                ? l.purchaseTermsChangedTitle
                : l.availableTicketsTitle,
          ),
          content: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (quantityReduced) Text(l.buyAvailableTicketsPrompt(available)),
              if (termsChanged) ...[
                Text(l.purchaseTermsChangedBody),
                const SizedBox(height: 8),
              ],
              Text(
                l.purchaseTotalLabel(
                  formatCurrencyAmount(
                    ticketPriceMinor == null
                        ? null
                        : minorUnitsToAmount(
                            ticketPriceMinor * BigInt.from(purchaseQuantity),
                          ),
                    null,
                    Localizations.localeOf(dialogContext).toLanguageTag(),
                    minimumFractionDigits: 2,
                  ),
                  session!.currency,
                ),
              ),
            ],
          ),
          actions: [
            TextButton(
              key: const ValueKey('decline-available-tickets'),
              onPressed: () => Navigator.pop(dialogContext, false),
              child: Text(l.buyAvailableTicketsNo),
            ),
            FilledButton(
              key: const ValueKey('accept-available-tickets'),
              onPressed: () => Navigator.pop(dialogContext, true),
              child: Text(
                quantityReduced
                    ? l.buyAvailableTicketsYes(available)
                    : l.buyTicketsButton,
              ),
            ),
          ],
        ),
      );
      if (accepted != true || !context.mounted) return null;
      quantity = purchaseQuantity;
    }
    if (salesCutoff != null &&
        !DateTime.now().toUtc().isBefore(salesCutoff.toUtc())) {
      return PurchaseFlowResult(
        purchasedCount: 0,
        remainingCount: quantity,
        currency: session.currency,
        error: ApiError(code: 'SESSION_SALES_CUTOFF_REACHED', statusCode: 409),
      );
    }
    final result = await purchase(quantity, session);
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
