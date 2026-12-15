export type BingoPatternValue =
  | "LINE"
  | "TWO_LINES"
  | "FOUR_CORNERS"
  | "POSTAGE_STAMP"
  | "X_SHAPE"
  | "T_SHAPE"
  | "L_SHAPE"
  | "OUTER_FRAME"
  | "FULL_HOUSE"
  | "HORIZONTAL_LINE"
  | "VERTICAL_LINE"
  | "DIAGONAL_LINES"
  | "LINE_TOUCHING_FREE"
  | "LINE_NOT_TOUCHING_FREE"
  | "NON_CROSSING_LINES"
  | "SQUARE"
  | "RECTANGLE"
  | "SMALL_X"
  | "SMALL_T"
  | "SMALL_CROSS"
  | "BIG_T"
  | "BIG_Z"
  | "BIG_H"
  | "BIG_L"
  | "BIG_U"
  | "HALF_HOUSE"
  | "BIG_O"
  | "CORNER_BALLS";

export const patternExamples: Record<BingoPatternValue, readonly string[]> = {
  LINE: [".....", ".....", "#####", ".....", "....."],
  TWO_LINES: ["#####", ".....", ".....", ".....", "#####"],
  FOUR_CORNERS: ["#...#", ".....", ".....", ".....", "#...#"],
  POSTAGE_STAMP: ["##...", "##...", ".....", ".....", "....."],
  X_SHAPE: ["#...#", ".#.#.", "..#..", ".#.#.", "#...#"],
  T_SHAPE: ["#####", "..#..", "..#..", "..#..", "..#.."],
  L_SHAPE: ["#....", "#....", "#....", "#....", "#####"],
  OUTER_FRAME: ["#####", "#...#", "#...#", "#...#", "#####"],
  FULL_HOUSE: ["#####", "#####", "#####", "#####", "#####"],
  HORIZONTAL_LINE: [".....", ".....", "#####", ".....", "....."],
  VERTICAL_LINE: ["..#..", "..#..", "..#..", "..#..", "..#.."],
  DIAGONAL_LINES: ["#...#", ".#.#.", "..#..", ".#.#.", "#...#"],
  LINE_TOUCHING_FREE: [".....", ".....", "#####", ".....", "....."],
  LINE_NOT_TOUCHING_FREE: ["#####", ".....", ".....", ".....", "....."],
  NON_CROSSING_LINES: ["#####", ".....", ".....", ".....", "#####"],
  SQUARE: [".....", ".###.", ".###.", ".###.", "....."],
  RECTANGLE: [".....", ".###.", ".###.", ".....", "....."],
  SMALL_X: [".....", ".#.#.", "..#..", ".#.#.", "....."],
  SMALL_T: [".....", ".###.", "..#..", "..#..", "....."],
  SMALL_CROSS: [".....", "..#..", ".###.", "..#..", "....."],
  BIG_T: ["#####", "..#..", "..#..", "..#..", "..#.."],
  BIG_Z: ["#####", "....#", "...#.", "..#..", "#####"],
  BIG_H: ["#...#", "#...#", "#####", "#...#", "#...#"],
  BIG_L: ["#....", "#....", "#....", "#....", "#####"],
  BIG_U: ["#...#", "#...#", "#...#", "#...#", "#####"],
  HALF_HOUSE: ["#####", "#####", ".....", ".....", "....."],
  BIG_O: ["#####", "#...#", "#...#", "#...#", "#####"],
  CORNER_BALLS: ["#...#", ".....", ".....", ".....", "#...#"],
};

export function isBingoPatternValue(value: string): value is BingoPatternValue {
  return Object.prototype.hasOwnProperty.call(patternExamples, value);
}
