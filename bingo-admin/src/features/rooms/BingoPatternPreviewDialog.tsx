import {
  Box,
  Button,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Stack,
  Typography,
} from "@mui/material";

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

const patternExamples: Record<BingoPatternValue, readonly string[]> = {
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

interface BingoPatternPreviewDialogProps {
  pattern: BingoPatternValue | null;
  patternLabel: string;
  onClose: () => void;
  t: (key: string) => string;
}

export function BingoPatternPreviewDialog({
  pattern,
  patternLabel,
  onClose,
  t,
}: BingoPatternPreviewDialogProps) {
  if (pattern === null) return null;

  const shape = patternExamples[pattern];
  const columns = ["B", "I", "N", "G", "O"];

  return (
    <Dialog
      open
      onClose={onClose}
      fullWidth
      maxWidth="xs"
      aria-labelledby="bingo-pattern-preview-title"
    >
      <DialogTitle id="bingo-pattern-preview-title">
        {t("Pattern preview")}: {patternLabel}
      </DialogTitle>
      <DialogContent>
        <Stack spacing={2} sx={{ pt: 1 }}>
          <Typography variant="body2" color="text.secondary">
            {t(
              "Highlighted squares show the winning pattern. The free center is automatically marked.",
            )}
          </Typography>
          <Stack direction="row" spacing={2} flexWrap="wrap" useFlexGap>
            <Stack direction="row" spacing={0.75} alignItems="center">
              <Box
                aria-hidden="true"
                sx={{
                  width: 16,
                  height: 16,
                  borderRadius: 0.5,
                  bgcolor: "success.main",
                  outline: "2px solid",
                  outlineColor: "success.dark",
                  outlineOffset: "-2px",
                }}
              />
              <Typography variant="caption">{t("Winning squares")}</Typography>
            </Stack>
            <Stack direction="row" spacing={0.75} alignItems="center">
              <Box
                aria-hidden="true"
                sx={{
                  width: 16,
                  height: 16,
                  borderRadius: 0.5,
                  bgcolor: "secondary.light",
                  border: 1,
                  borderColor: "divider",
                }}
              />
              <Typography variant="caption">{t("Free space")}</Typography>
            </Stack>
          </Stack>
          <Box
            role="grid"
            aria-label={t("Example bingo card")}
            sx={{
              display: "grid",
              gridTemplateColumns: "repeat(5, minmax(0, 1fr))",
              overflow: "hidden",
              border: 1,
              borderColor: "divider",
              borderRadius: 2,
              bgcolor: "background.paper",
            }}
          >
            {columns.map((column) => (
              <Box
                key={column}
                role="columnheader"
                sx={{
                  py: 0.75,
                  textAlign: "center",
                  fontWeight: 800,
                  color: "primary.contrastText",
                  bgcolor: "primary.main",
                }}
              >
                {column}
              </Box>
            ))}
            {shape.flatMap((row, rowIndex) =>
              [...row].map((marker, columnIndex) => {
                const isFree = rowIndex === 2 && columnIndex === 2;
                const isWinning = marker === "#";
                const value = isFree ? 0 : columnIndex * 15 + rowIndex + 1;
                return (
                  <Box
                    key={`${rowIndex}-${columnIndex}`}
                    role="gridcell"
                    aria-label={
                      isFree
                        ? `${t("Free space")}${isWinning ? `, ${t("Winning square")}` : ""}`
                        : `${value}${isWinning ? `, ${t("Winning square")}` : ""}`
                    }
                    sx={{
                      minHeight: 48,
                      px: 0.5,
                      display: "grid",
                      placeItems: "center",
                      borderTop: 1,
                      borderLeft: columnIndex === 0 ? 0 : 1,
                      borderColor: "divider",
                      bgcolor: isWinning
                        ? "success.main"
                        : isFree
                          ? "secondary.light"
                          : "background.paper",
                      color: isWinning ? "success.contrastText" : "text.primary",
                      fontWeight: isWinning || isFree ? 900 : 600,
                      outline: isWinning ? "2px solid" : "none",
                      outlineColor: isWinning ? "success.dark" : "transparent",
                      outlineOffset: "-2px",
                    }}
                  >
                    {isFree ? t("Free space") : value}
                  </Box>
                );
              }),
            )}
          </Box>
        </Stack>
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t("Close")}</Button>
      </DialogActions>
    </Dialog>
  );
}
