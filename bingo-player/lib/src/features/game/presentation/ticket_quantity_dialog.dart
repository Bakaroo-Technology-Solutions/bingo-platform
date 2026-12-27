import 'package:bingo_player/src/core/formatting/currency_formatting.dart';
import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/features/lobby/domain/lobby_models.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

Future<int?> showTicketQuantityDialog({
  required BuildContext context,
  required GameSession session,
  required int maxQuantity,
  required String submitLabel,
}) {
  var quantityInput = '1';
  return showDialog<int>(
    context: context,
    builder: (dialogContext) => StatefulBuilder(
      builder: (context, setState) {
        final localizations = AppLocalizations.of(context)!;
        final quantity = int.tryParse(quantityInput);
        final isQuantityValid =
            quantity != null && quantity >= 1 && quantity <= maxQuantity;
        final ticketPriceMinor = parseAmountMinorUnits(session.ticketPrice);
        final colors = Theme.of(context).colorScheme;

        return AlertDialog(
          scrollable: true,
          title: Text(localizations.purchaseTicketTitle),
          content: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 360),
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(localizations.purchaseQuantityMaximum(maxQuantity)),
                const SizedBox(height: 16),
                TextFormField(
                  key: const ValueKey('ticket-quantity-input'),
                  initialValue: quantityInput,
                  autofocus: true,
                  keyboardType: const TextInputType.numberWithOptions(
                    signed: false,
                    decimal: false,
                  ),
                  textInputAction: TextInputAction.done,
                  inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                  decoration: InputDecoration(
                    labelText: localizations.ticketCountLabel,
                    prefixIcon: const Icon(Icons.confirmation_number_outlined),
                    border: const OutlineInputBorder(),
                    errorText: isQuantityValid
                        ? null
                        : localizations.purchaseQuantityInvalid(maxQuantity),
                  ),
                  onChanged: (value) => setState(() => quantityInput = value),
                ),
                if (isQuantityValid) ...[
                  const SizedBox(height: 16),
                  Container(
                    width: double.infinity,
                    padding: const EdgeInsets.all(14),
                    decoration: BoxDecoration(
                      color: colors.surfaceContainerHighest,
                      borderRadius: BorderRadius.circular(12),
                    ),
                    child: Row(
                      children: [
                        Icon(
                          Icons.account_balance_wallet_outlined,
                          color: colors.primary,
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Text(
                            localizations.purchaseTotalLabel(
                              formatCurrencyAmount(
                                ticketPriceMinor == null
                                    ? null
                                    : minorUnitsToAmount(
                                        ticketPriceMinor * BigInt.from(quantity),
                                      ),
                                null,
                                localizations.localeName,
                                minimumFractionDigits: 2,
                              ),
                              session.currency,
                            ),
                            style: Theme.of(context).textTheme.titleSmall,
                          ),
                        ),
                      ],
                    ),
                  ),
                ],
              ],
            ),
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(dialogContext),
              child: Text(localizations.cancel),
            ),
            FilledButton(
              key: const ValueKey('confirm-ticket-purchase'),
              onPressed: isQuantityValid
                  ? () => Navigator.pop(dialogContext, quantity)
                  : null,
              child: Text(submitLabel),
            ),
          ],
        );
      },
    ),
  );
}
