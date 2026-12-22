import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:bingo_player/src/core/theme/player_design_tokens.dart';
import 'package:flutter/material.dart';

class BingoNumberBoard extends StatelessWidget {
  const BingoNumberBoard({
    super.key,
    required this.calledNumbers,
    this.latestNumber,
    this.compactRows = false,
    this.forceCompactRows = false,
  });

  final Set<int> calledNumbers;
  final int? latestNumber;
  final bool compactRows;
  final bool forceCompactRows;

  static const latestColor = BingoGamePalette.latest;
  static const letters = ['B', 'I', 'N', 'G', 'O'];
  static const columnColors = [
    BingoGamePalette.greenLight,
    BingoGamePalette.blueLight,
    BingoGamePalette.indigoLight,
    BingoGamePalette.roseLight,
    BingoGamePalette.orangeLight,
  ];

  @override
  Widget build(BuildContext context) {
    final localizations = AppLocalizations.of(context)!;
    return LayoutBuilder(
      builder: (context, constraints) {
        final textScale = MediaQuery.textScalerOf(context).scale(1);
        final compactMinimumWidth = 22 + 15 * 28 * textScale;
        final useCompactRows =
            compactRows &&
            (!constraints.maxWidth.isFinite ||
                constraints.maxWidth >= compactMinimumWidth ||
                (forceCompactRows && constraints.maxWidth >= 260 * textScale));
        final compactColumnWidths = <int, TableColumnWidth>{
          0: const FixedColumnWidth(22),
        };
        if (useCompactRows && constraints.maxWidth.isFinite) {
          final numberColumnWidth = (constraints.maxWidth - 22) / 15;
          for (var column = 1; column <= 15; column++) {
            compactColumnWidths[column] = FixedColumnWidth(numberColumnWidth);
          }
        }
        return Table(
          key: ValueKey(
            compactRows
                ? 'ticket-transparency-number-board'
                : 'spectator-number-board',
          ),
          defaultVerticalAlignment: TableCellVerticalAlignment.middle,
          columnWidths: useCompactRows ? compactColumnWidths : null,
          children: useCompactRows
              ? [
                  for (var column = 0; column < letters.length; column++)
                    TableRow(
                      children: [
                        _letterCell(context, letters[column], compact: true),
                        for (var row = 0; row < 15; row++)
                          _number(
                            context,
                            column * 15 + row + 1,
                            localizations,
                            compact: true,
                          ),
                      ],
                    ),
                ]
              : [
                  TableRow(
                    children: [
                      for (final letter in letters)
                        _letterCell(context, letter, compact: false),
                    ],
                  ),
                  for (var row = 0; row < 15; row++)
                    TableRow(
                      children: [
                        for (var column = 0; column < letters.length; column++)
                          _number(
                            context,
                            row + column * 15 + 1,
                            localizations,
                            compact: false,
                          ),
                      ],
                    ),
                ],
        );
      },
    );
  }

  Widget _letterCell(
    BuildContext context,
    String letter, {
    required bool compact,
  }) {
    final columnColor = columnColors[letters.indexOf(letter)];
    return Container(
      margin: EdgeInsets.all(compact ? 1 : 2),
      padding: EdgeInsets.symmetric(vertical: compact ? 2 : 4),
      alignment: Alignment.center,
      decoration: BoxDecoration(
        color: columnColor,
        borderRadius: BorderRadius.circular(compact ? 5 : 6),
      ),
      child: Text(
        letter,
        style:
            (compact
                    ? Theme.of(context).textTheme.labelSmall
                    : Theme.of(context).textTheme.titleSmall)
                ?.copyWith(
                  color: columnColor.computeLuminance() > 0.179
                      ? Colors.black
                      : Colors.white,
                  fontWeight: FontWeight.w800,
                ),
      ),
    );
  }

  Widget _number(
    BuildContext context,
    int number,
    AppLocalizations localizations, {
    required bool compact,
  }) {
    final called = calledNumbers.contains(number);
    final latest = called && latestNumber == number;
    final colors = Theme.of(context).colorScheme;
    final columnColor = columnColors[(number - 1) ~/ 15];
    final background = called
        ? columnColor
        : Theme.of(context).scaffoldBackgroundColor;
    final foreground = called
        ? columnColor.computeLuminance() > 0.179
              ? Colors.black
              : Colors.white
        : colors.onSurface;
    return Semantics(
      label:
          '${letters[(number - 1) ~/ 15]} $number${latest
              ? ', ${localizations.currentNumber}'
              : called
              ? ', ${localizations.calledNumbersLabel}'
              : ''}',
      selected: called,
      child: ExcludeSemantics(
        child: Container(
          key: ValueKey('spectator-number-$number'),
          constraints: const BoxConstraints(minHeight: 24),
          margin: EdgeInsets.all(compact ? 1 : 2),
          padding: const EdgeInsets.symmetric(vertical: 2),
          alignment: Alignment.center,
          decoration: BoxDecoration(
            color: background,
            borderRadius: BorderRadius.circular(6),
            border: Border.all(
              color: latest
                  ? latestColor
                  : called
                  ? columnColor
                  : colors.outlineVariant,
              width: 1,
            ),
          ),
          child: compact
              ? FittedBox(
                  fit: BoxFit.scaleDown,
                  child: Text(
                    '$number',
                    style: Theme.of(context).textTheme.labelSmall?.copyWith(
                      color: foreground,
                      fontWeight: called ? FontWeight.w800 : FontWeight.w500,
                    ),
                  ),
                )
              : Text(
                  '$number',
                  style: Theme.of(context).textTheme.labelMedium?.copyWith(
                    color: foreground,
                    fontWeight: called ? FontWeight.w800 : FontWeight.w500,
                  ),
                ),
        ),
      ),
    );
  }
}
