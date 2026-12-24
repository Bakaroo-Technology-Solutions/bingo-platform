import 'package:bingo_player/l10n/app_localizations.dart';
import 'package:flutter/material.dart';

String privatePatternLabel(AppLocalizations l, String pattern) =>
    switch (pattern) {
      'LINE' => l.patternLine,
      'TWO_LINES' => l.patternTwoLines,
      'FOUR_CORNERS' => l.patternFourCorners,
      'FULL_HOUSE' => l.patternFullHouse,
      'X_SHAPE' => l.patternXShape,
      'T_SHAPE' => l.patternTShape,
      'L_SHAPE' => l.patternLShape,
      'OUTER_FRAME' => l.patternOuterFrame,
      'POSTAGE_STAMP' => l.patternPostageStamp,
      'HORIZONTAL_LINE' => l.patternHorizontalLine,
      'VERTICAL_LINE' => l.patternVerticalLine,
      'DIAGONAL_LINES' => l.patternDiagonalLines,
      'BIG_H' => l.patternBigH,
      'BIG_U' => l.patternBigU,
      'BIG_Z' => l.patternBigZ,
      'SMALL_X' => l.patternSmallX,
      'SMALL_T' => l.patternSmallT,
      'SMALL_CROSS' => l.patternSmallCross,
      'SQUARE' => l.patternSquare,
      'RECTANGLE' => l.patternRectangle,
      'HALF_HOUSE' => l.patternHalfHouse,
      'NON_CROSSING_LINES' => l.patternNonCrossingLines,
      'LINE_TOUCHING_FREE' => l.patternLineTouchingFree,
      'LINE_NOT_TOUCHING_FREE' => l.patternLineNotTouchingFree,
      'CORNER_BALLS' => l.patternCornerBalls,
      _ => pattern,
    };

const _patternRows = <String, List<String>>{
  'LINE': ['.....', '.....', '#####', '.....', '.....'],
  'TWO_LINES': ['#####', '.....', '.....', '.....', '#####'],
  'FOUR_CORNERS': ['#...#', '.....', '.....', '.....', '#...#'],
  'FULL_HOUSE': ['#####', '#####', '#####', '#####', '#####'],
  'X_SHAPE': ['#...#', '.#.#.', '..#..', '.#.#.', '#...#'],
  'T_SHAPE': ['#####', '..#..', '..#..', '..#..', '..#..'],
  'L_SHAPE': ['#....', '#....', '#....', '#....', '#####'],
  'OUTER_FRAME': ['#####', '#...#', '#...#', '#...#', '#####'],
  'POSTAGE_STAMP': ['##...', '##...', '.....', '.....', '.....'],
  'HORIZONTAL_LINE': ['.....', '.....', '#####', '.....', '.....'],
  'VERTICAL_LINE': ['..#..', '..#..', '..#..', '..#..', '..#..'],
  'DIAGONAL_LINES': ['#...#', '.#.#.', '..#..', '.#.#.', '#...#'],
  'BIG_H': ['#...#', '#...#', '#####', '#...#', '#...#'],
  'BIG_U': ['#...#', '#...#', '#...#', '#...#', '#####'],
  'BIG_Z': ['#####', '...#.', '..#..', '.#...', '#####'],
  'SMALL_X': ['.....', '.#.#.', '..#..', '.#.#.', '.....'],
  'SMALL_T': ['.....', '.###.', '..#..', '..#..', '.....'],
  'SMALL_CROSS': ['.....', '..#..', '.###.', '..#..', '.....'],
  'SQUARE': ['.....', '.###.', '.###.', '.###.', '.....'],
  'RECTANGLE': ['.....', '.###.', '.###.', '.....', '.....'],
  'HALF_HOUSE': ['#####', '#####', '.....', '.....', '.....'],
  'NON_CROSSING_LINES': ['#####', '.....', '.....', '.....', '#####'],
  'LINE_TOUCHING_FREE': ['.....', '.....', '#####', '.....', '.....'],
  'LINE_NOT_TOUCHING_FREE': ['#####', '.....', '.....', '.....', '.....'],
  'CORNER_BALLS': ['#...#', '.....', '.....', '.....', '#...#'],
};

class PrivatePatternPreviewGrid extends StatelessWidget {
  const PrivatePatternPreviewGrid({super.key, required this.pattern});

  final String pattern;

  @override
  Widget build(BuildContext context) {
    final l = AppLocalizations.of(context)!;
    final colors = Theme.of(context).colorScheme;
    final rows = _patternRows[pattern];
    return Semantics(
      container: true,
      label: l.privatePatternPreviewSemantics(privatePatternLabel(l, pattern)),
      child: ExcludeSemantics(
        child: SizedBox(
          width: 96,
          height: 96,
          child: GridView.builder(
            physics: const NeverScrollableScrollPhysics(),
            itemCount: 25,
            gridDelegate: const SliverGridDelegateWithFixedCrossAxisCount(
              crossAxisCount: 5,
              crossAxisSpacing: 3,
              mainAxisSpacing: 3,
            ),
            itemBuilder: (context, index) {
              final marked = rows != null && rows[index ~/ 5][index % 5] == '#';
              return DecoratedBox(
                decoration: BoxDecoration(
                  color: marked
                      ? colors.primary
                      : colors.surfaceContainerHighest,
                  borderRadius: BorderRadius.circular(3),
                ),
              );
            },
          ),
        ),
      ),
    );
  }
}
