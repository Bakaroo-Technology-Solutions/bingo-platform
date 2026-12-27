import { useTranslation } from "react-i18next";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useRef, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogActions,
  DialogContent,
  DialogTitle,
  Grid,
  Link,
  Stack,
  Typography,
} from "@mui/material";
import { Link as RouterLink, useLocation, useParams } from "react-router-dom";
import {
  DrawEventResponse,
  GameSessionResponse,
  playerDetail,
  postDraw,
  sessionDetail,
  sessionDraws,
  sessionSettlementReconciliation,
  sessionWinners,
  type AdminPlayerDetailResponse,
  updateSessionState,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { hasPermission, useSession } from "../../api/session";
import { StatusState } from "../../components/StatusState";
import {
  ListRefreshButton,
  ListRefreshError,
} from "../../components/ListRefreshButton";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";
import { isScheduledStartInFuture } from "./sessionScheduleTime";
import { connectLiveDrawStream } from "./liveDrawSocket";
import { canCancelSession, sessionCancellationResult } from "./sessionCancellation";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import {
  BingoPatternPreviewDialog,
} from "../rooms/BingoPatternPreviewDialog";
import { isBingoPatternValue, type BingoPatternValue } from "../rooms/bingoPatternPreview";

const allowedStates: Record<string, string[]> = {
  DRAFT: ["OPEN", "CANCELLED"],
  OPEN: ["STARTED", "CANCELLED"],
  STARTED: ["DRAWING", "CLOSED", "CANCELLED"],
  DRAWING: ["CLOSED"],
};
const transitionActionLabels: Record<string, string> = {
  STARTED: "Start",
  CANCELLED: "Cancel",
};

function availableTransitions(session: GameSessionResponse) {
  const transitions = allowedStates[session.state] ?? [];
  return transitions.filter(
    (state) =>
      state !== "CANCELLED" || canCancelSession(session),
  );
}

function mergeDraws(
  existing: DrawEventResponse[],
  incoming: DrawEventResponse[],
) {
  const map = new Map<number, DrawEventResponse>();
  [...existing, ...incoming].forEach((draw) => map.set(draw.sequenceNo, draw));
  return Array.from(map.values()).sort(
    (left, right) => left.sequenceNo - right.sequenceNo,
  );
}

function WinnerPlayerDialog({
  playerId,
  onClose,
}: {
  playerId: number;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const playerQuery = useQuery({
    queryKey: ["player", playerId],
    queryFn: () => playerDetail(playerId),
  });
  const player: AdminPlayerDetailResponse | undefined = playerQuery.data;

  return (
    <Dialog open onClose={onClose} fullWidth maxWidth="xs">
      <DialogTitle>{player?.displayName ?? t("Player details")}</DialogTitle>
      <DialogContent dividers>
        {playerQuery.isPending ? (
          <Typography>{t("Loading…")}</Typography>
        ) : null}
        {playerQuery.isError ? (
          <Alert
            severity="error"
            action={
              <Button
                size="small"
                onClick={() => void playerQuery.refetch()}
                disabled={playerQuery.isFetching}
              >
                {t("Retry")}
              </Button>
            }
          >
            {t(
              getUserFacingErrorMessage(playerQuery.error) ??
                "Unable to load player details.",
            )}
          </Alert>
        ) : null}
        {player ? (
          <Stack spacing={1.5}>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t("Player ID")}
              </Typography>
              <Typography>{player.id}</Typography>
            </Box>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t("Phone number")}
              </Typography>
              <Typography>{player.normalizedPhone || t("Not provided")}</Typography>
            </Box>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t("Email")}
              </Typography>
              <Typography>{player.email || t("Not provided")}</Typography>
            </Box>
            <Box>
              <Typography variant="caption" color="text.secondary">
                {t("Account status")}
              </Typography>
              <AdminStatusChip
                status={player.status}
                label={translateAdminStatus(player.status, t)}
              />
            </Box>
          </Stack>
        ) : null}
      </DialogContent>
      <DialogActions>
        <Button onClick={onClose}>{t("Close")}</Button>
      </DialogActions>
    </Dialog>
  );
}

export function SessionDetailPage() {
  const location = useLocation();
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const { sessionId } = useParams();
  const id = Number(sessionId);
  const queryClient = useQueryClient();
  const drawKey = useIdempotencyKey(`admin-manual-draw:${id}`);
  const stateKey = useIdempotencyKey(`admin-session-state:${id}`);
  const authSession = useSession();
  const [draws, setDraws] = useState<DrawEventResponse[]>([]);
  const [lastTriggeredDraw, setLastTriggeredDraw] =
    useState<DrawEventResponse | null>(null);
  const latestDraw = draws[draws.length - 1] ?? lastTriggeredDraw;
  const [drawError, setDrawError] = useState<string | null>(null);
  const [pendingState, setPendingState] = useState<string | null>(null);
  const [stateError, setStateError] = useState<string | null>(null);
  const [selectedWinnerId, setSelectedWinnerId] = useState<number | null>(null);
  const [patternPreview, setPatternPreview] =
    useState<BingoPatternValue | null>(null);
  const liveSequenceRef = useRef(0);

  const sessionQuery = useQuery({
    queryKey: ["session", id],
    queryFn: () => sessionDetail(id),
    enabled: Number.isFinite(id),
    refetchInterval: 5000,
  });
  const historyQuery = useQuery({
    queryKey: ["session-draws", id],
    queryFn: () => sessionDraws(id),
    enabled: Number.isFinite(id),
  });
  const winnersQuery = useQuery({
    queryKey: ["session-winners", id],
    queryFn: () => sessionWinners(id),
    enabled:
      Number.isFinite(id) &&
      ["CLOSED", "SETTLED"].includes(sessionQuery.data?.state ?? ""),
  });
  const settlementReconciliationQuery = useQuery({
    queryKey: ["session-settlement-reconciliation", id],
    queryFn: () => sessionSettlementReconciliation(id),
    enabled: false,
  });

  useEffect(() => {
    setDraws([]);
    setLastTriggeredDraw(null);
    setDrawError(null);
    setStateError(null);
    setPendingState(null);
    liveSequenceRef.current = 0;
  }, [id]);

  useEffect(() => {
    if (historyQuery.data) {
      setDraws((current) => mergeDraws(current, historyQuery.data));
      liveSequenceRef.current = historyQuery.data.reduce(
        (maxSequence: number, draw: DrawEventResponse) =>
          Math.max(maxSequence, draw.sequenceNo),
        0,
      );
    }
  }, [historyQuery.data]);

  useEffect(() => {
    if (!authSession?.accessToken || !Number.isFinite(id)) {
      return;
    }
    let active = true;
    const stream = connectLiveDrawStream({
      accessToken: authSession.accessToken,
      sessionId: id,
      onDraw: (event: DrawEventResponse) => {
        if (!active || event.sessionId !== id) return;
        setDraws((current: DrawEventResponse[]) =>
          mergeDraws(current, [event]),
        );
        void queryClient.invalidateQueries({ queryKey: ["session", id] });
      },
      onConnected: () => {
        if (!active) return;
        setDrawError(null);
        void queryClient.invalidateQueries({ queryKey: ["session", id] });
      },
      onError: (message) => active && setDrawError(message),
      onGap: async (fromSequence) => {
        const missing = await sessionDraws(id, fromSequence);
        if (!active) return;
        setDraws((current: DrawEventResponse[]) =>
          mergeDraws(current, missing),
        );
        liveSequenceRef.current = Math.max(
          liveSequenceRef.current,
          ...missing.map((item: DrawEventResponse) => item.sequenceNo),
          fromSequence ?? 0,
        );
      },
    });
    return () => {
      active = false;
      stream.close();
    };
  }, [authSession?.accessToken, id, queryClient]);

  const drawMutation = useMutation({
    mutationFn: () => postDraw(id, drawKey.getKey(`manual-draw:${id}`)),
    onSuccess: async (draw: DrawEventResponse) => {
      drawKey.resetKey();
      setLastTriggeredDraw(draw);
      setDraws((current: DrawEventResponse[]) => mergeDraws(current, [draw]));
      liveSequenceRef.current = Math.max(
        liveSequenceRef.current,
        draw.sequenceNo,
      );
      setDrawError(null);
      await queryClient.invalidateQueries({ queryKey: ["session", id] });
      await queryClient.invalidateQueries({ queryKey: ["session-draws", id] });
    },
    onError: (error: Error) =>
      setDrawError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      ),
  });

  const stateMutation = useMutation({
    mutationFn: (nextState: string) => {
      const version = sessionQuery.data?.version ?? -1;
      return updateSessionState(id, nextState, version,
        stateKey.getKey(JSON.stringify({ sessionId: id, nextState, version })));
    },
    onSuccess: async () => {
      stateKey.resetKey();
      await queryClient.invalidateQueries({ queryKey: ["session", id] });
      await queryClient.invalidateQueries({ queryKey: ["sessions"] });
      await queryClient.invalidateQueries({ queryKey: ["dashboard"] });
      setPendingState(null);
      setStateError(null);
    },
    onError: (error, nextState) => {
      setStateError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      );
      if (nextState === "STARTED") {
        setPendingState(nextState);
      }
    },
  });

  const session: GameSessionResponse | undefined = sessionQuery.data;
  const sessionTransitions = session
    ? availableTransitions(session).filter((nextState) =>
        hasPermission(
          authSession?.user,
          nextState === "STARTED"
            ? "GAME_SESSION_START"
            : nextState === "CANCELLED"
              ? "GAME_SESSION_CANCEL"
              : "GAME_SESSION_UPDATE",
        ),
      )
    : [];
  const scheduledStartPassed =
    session?.state === "OPEN" &&
    !isScheduledStartInFuture(session.scheduledStartAt);
  const canOperateDraws = hasPermission(authSession?.user, "GAME_SESSION_START");
  const sessionCanDraw =
    session?.state === "STARTED" || session?.state === "DRAWING";

  if (sessionQuery.isLoading) {
    return (
      <StatusState
        title={t("Loading session")}
        loading
        message={t("Fetching live session details")}
      />
    );
  }

  if ((sessionQuery.error && !sessionQuery.data) || !session) {
    return (
      <StatusState
        title={t("Unable to load session")}
        message={t(
          getUserFacingErrorMessage(sessionQuery.error) ??
            "This item is no longer available. Refresh and try again.",
        )}
        actionLabel={t("Retry")}
        onAction={() => sessionQuery.refetch()}
      />
    );
  }

  return (
    <Box sx={{ height: { xs: "auto", lg: "calc(100dvh - 92px)" }, minHeight: 0 }}>
      <Stack spacing={2} sx={{ height: { xs: "auto", lg: "100%" }, minHeight: 0 }}>
      <Box
        display="flex"
        justifyContent="space-between"
        alignItems="center"
        gap={2}
        flexWrap="wrap"
      >
        <div>
          <Typography variant="h4">{session.sessionName}</Typography>
          <Typography color="text.secondary">
            {session.roomName} {t("·")} {t("Session")} {session.id}
          </Typography>
        </div>
        <Stack direction="row" spacing={1} alignItems="center" flexWrap="wrap">
          <AdminStatusChip
            status={session.state}
            label={translateAdminStatus(session.state, t)}
          />
          <Button
            component={RouterLink}
            to={`/session-tickets?sessionId=${session.id}`}
            variant="outlined"
          >
            {t("View tickets")}
          </Button>
          <Button
            component={RouterLink}
            to={`/sessions${location.search}`}
            variant="outlined"
          >
            {t("Back to sessions")}
          </Button>
        </Stack>
      </Box>

      {drawError ? <Alert severity="warning">{t(drawError)}</Alert> : null}
      {historyQuery.isError ? (
        <Alert
          severity="warning"
          action={
            <Button onClick={() => historyQuery.refetch()}>{t("Retry")}</Button>
          }
        >
          {t(
            "Unable to load draw history. Refresh before making game decisions.",
          )}
        </Alert>
      ) : null}

      <Grid container spacing={2} sx={{ flex: { lg: 1 }, minHeight: { lg: 0 } }}>
        <Grid item xs={12} lg={5} sx={{ order: { xs: 2, lg: 1 }, minHeight: { lg: 0 } }}>
          <Card sx={{ border: "1px solid", borderColor: "divider", height: { lg: "100%" } }}>
            <CardContent sx={{ height: { lg: "100%" }, overflowY: { lg: "auto" } }}>
              <Stack spacing={1.5}>
                <Typography variant="h6">{t("Session details")}</Typography>
                {["CLOSED", "SETTLED"].includes(session.state) ? (
                  <Box>
                    <Typography variant="subtitle1">{t("Winners")}</Typography>
                    {winnersQuery.isPending ? (
                      <Typography variant="body2" color="text.secondary">
                        {t("Loading…")}
                      </Typography>
                    ) : null}
                    {winnersQuery.isError ? (
                      <Alert
                        severity="warning"
                        action={
                          <Button
                            size="small"
                            onClick={() => void winnersQuery.refetch()}
                            disabled={winnersQuery.isFetching}
                          >
                            {t("Retry")}
                          </Button>
                        }
                      >
                        {t(
                          getUserFacingErrorMessage(winnersQuery.error) ??
                            "Unable to load winners.",
                        )}
                      </Alert>
                    ) : null}
                    {winnersQuery.data?.length ? (
                      <Stack spacing={0.75} data-testid="session-winners">
                        {winnersQuery.data.map((winner) => (
                          <Box
                            key={winner.playerId}
                            display="flex"
                            alignItems="center"
                            justifyContent="space-between"
                            gap={1}
                            flexWrap="wrap"
                          >
                            <Link
                              component="button"
                              type="button"
                              underline="hover"
                              onClick={() => setSelectedWinnerId(winner.playerId)}
                            >
                              {winner.displayName}
                            </Link>
                            <Stack direction="row" spacing={0.5} flexWrap="wrap">
                              {winner.patterns.map((pattern) => (
                                <Chip
                                  key={pattern}
                                  size="small"
                                  label={translateAdminValue(pattern, t)}
                                />
                              ))}
                            </Stack>
                          </Box>
                        ))}
                      </Stack>
                    ) : null}
                    {!winnersQuery.isPending &&
                    !winnersQuery.isError &&
                    winnersQuery.data?.length === 0 ? (
                      <Typography variant="body2" color="text.secondary">
                        {t("No winners found.")}
                      </Typography>
                    ) : null}
                  </Box>
                ) : null}
                {session.state === "CLOSED" && hasPermission(authSession?.user, "FINANCE_LEDGER_VIEW") ? (
                  <Box>
                    <Button
                      size="small"
                      variant="outlined"
                      disabled={settlementReconciliationQuery.isFetching}
                      onClick={() => void settlementReconciliationQuery.refetch()}
                    >
                      {settlementReconciliationQuery.isFetching
                        ? t("Checking reconciliation...")
                        : t("Check settlement reconciliation")}
                    </Button>
                    {settlementReconciliationQuery.data ? (
                      settlementReconciliationQuery.data.reconciled ? (
                        <Alert severity="success" sx={{ mt: 1 }}>
                          {t("Session journals and involved wallet balances reconcile. No records were changed.")}
                        </Alert>
                      ) : (
                        <Alert severity="error" sx={{ mt: 1 }}>
                          <Stack spacing={0.5}>
                            <Typography variant="body2">
                              {t("Settlement is blocked. Review these financial reconciliation exceptions; no records were changed.")}
                            </Typography>
                            {Object.entries(settlementReconciliationQuery.data.exceptions).map(([code, count]) => (
                              <Typography key={code} variant="body2">{code}: {count}</Typography>
                            ))}
                          </Stack>
                        </Alert>
                      )
                    ) : null}
                    {settlementReconciliationQuery.error ? (
                      <Alert severity="error" sx={{ mt: 1 }}>
                        {getUserFacingErrorMessage(settlementReconciliationQuery.error)
                          ?? t("Unable to check settlement reconciliation.")}
                      </Alert>
                    ) : null}
                  </Box>
                ) : null}
                <Typography>
                  {t("Scheduled start:")}{" "}
                  {formatDeviceDateTime(session.scheduledStartAt)}
                </Typography>
                {session.ticketSalesCutoffAt ? <Typography>{t("Sales close:")} {formatDeviceDateTime(session.ticketSalesCutoffAt)}</Typography> : null}
                <Typography>
                  {t("Started:")}{" "}
                  {session.startedAt
                    ? formatDeviceDateTime(session.startedAt)
                    : "n/a"}
                </Typography>
                <Typography>
                  {t("Ended:")}{" "}
                  {session.endedAt
                    ? formatDeviceDateTime(session.endedAt)
                    : "n/a"}
                </Typography>
                <Typography>
                  {t("Ticket count:")} {session.ticketCount}
                </Typography>
                <Typography>
                  {t("Draw count:")} {Math.max(session.drawCount, draws.length)}
                </Typography>
                <Typography>
                  {t("Capacity:")} {session.sessionCapacity}
                </Typography>
                <Typography>
                  {t("Max tickets/player:")} {session.maxTicketsPerPlayer}
                </Typography>
                <Typography>
                  {t("Ticket sales close on start:")}{" "}
                  {session.ticketSalesCloseOnSessionStart ? "Yes" : "No"}
                </Typography>
                <Typography>
                  {t("Winner rule:")} {t("Earliest completion; split ties")}
                </Typography>
                <Stack spacing={0.75}>
                  <Typography>{t("Patterns:")}</Typography>
                  <Stack direction="row" spacing={1} flexWrap="wrap" useFlexGap>
                    {session.configuredPatterns.map((pattern) => (
                      <Stack
                        key={pattern}
                        direction="row"
                        spacing={0.5}
                        alignItems="center"
                      >
                        <Chip
                          size="small"
                          label={translateAdminValue(pattern, t)}
                        />
                        {isBingoPatternValue(pattern) ? (
                          <Button
                            size="small"
                            onClick={() => setPatternPreview(pattern)}
                          >
                            {t("Preview pattern")}
                          </Button>
                        ) : null}
                      </Stack>
                    ))}
                  </Stack>
                </Stack>
                <Typography>
                  {t("Ticket price:")} {formatCurrency(session.ticketPrice, session.currency)}
                </Typography>
                <Alert severity="info">
                  {t(
                    "The earliest tickets to complete each pattern share its fixed prize pool. Tied shares are determined by the server, regardless of review order.",
                  )}
                </Alert>
                {session.configuredPrizes.map((prize) => (
                  <Typography key={prize.prizeType}>
                    {translateAdminValue(prize.prizeType, t)}: {formatCurrency(prize.amount, session.currency)}
                  </Typography>
                ))}
                {session.actualPrizePools?.length ? (
                  <>
                    <Typography variant="subtitle2" sx={{ mt: 1 }}>
                      {t("Calculated prize pools")}
                    </Typography>
                    {session.actualPrizePools.map((prize) => (
                      <Typography key={`actual-${prize.prizeType}`}>
                        {translateAdminValue(prize.prizeType, t)}: {formatCurrency(prize.amount, session.currency)}
                      </Typography>
                    ))}
                  </>
                ) : null}
                {session.minimumHouseMarginBps != null ? (
                  <Typography>
                    {t("Minimum house margin:")}{" "}
                    {session.minimumHouseMarginBps / 100}%
                  </Typography>
                ) : null}
                {session.funding ? (
                  <Alert
                    severity={session.funding.funded ? "success" : "warning"}
                  >
                    {t("Ticket sales:")}{" "}
                    {formatCurrency(session.funding.ticketSalesRevenue, session.currency)}
                    <br />
                    {t("Prize pools:")} {formatCurrency(session.funding.prizeLiability, session.currency)}
                    <br />
                    {t("Cost reserve:")} {formatCurrency(session.funding.costReserve, session.currency)} ·{" "}
                    {t("Required house retention:")}{" "}
                    {formatCurrency(session.funding.requiredHouseRetention, session.currency)}
                    <br />
                    {t("Total required:")} {formatCurrency(session.funding.totalRequired, session.currency)}
                  </Alert>
                ) : null}
                {session.endedAt && session.claimWindowSeconds ? (
                  <Typography>
                    {t("Claims close:")}{" "}
                    {formatDeviceDateTime(
                      new Date(session.endedAt).getTime() +
                        session.claimWindowSeconds * 1000,
                    )}
                  </Typography>
                ) : null}
                <Stack direction="row" spacing={1} flexWrap="wrap">
                  {scheduledStartPassed ? (
                    <Button
                      component={RouterLink}
                      to={`/sessions/${session.id}/edit${location.search}`}
                      size="small"
                      variant="outlined"
                    >
                      {t("Edit")}
                    </Button>
                  ) : null}
                  {sessionTransitions.map((nextState: string) => (
                    <Button
                      key={nextState}
                      data-testid={`session-transition-${nextState.toLowerCase()}`}
                      size="small"
                      variant="outlined"
                      disabled={stateMutation.isPending}
                      onClick={() => {
                        setStateError(null);
                        if (nextState === "STARTED") {
                          stateMutation.mutate(nextState);
                        } else {
                          setPendingState(nextState);
                        }
                      }}
                    >
                      {transitionActionLabels[nextState]
                        ? t(transitionActionLabels[nextState])
                        : translateAdminStatus(nextState, t)}
                    </Button>
                  ))}
                  {!sessionTransitions.includes("CANCELLED") &&
                  (allowedStates[session.state] ?? []).includes("CANCELLED") ? (
                    <Typography variant="caption" color="text.secondary">
                      {t(sessionCancellationResult(session).reason ?? "SESSION_STATE_NOT_CANCELLABLE")}
                    </Typography>
                  ) : null}
                </Stack>
              </Stack>
            </CardContent>
          </Card>
        </Grid>
        <Grid item xs={12} lg={7} sx={{ order: { xs: 1, lg: 2 }, minHeight: { lg: 0 } }}>
          <Card sx={{ border: "1px solid", borderColor: "divider", height: { lg: "100%" }, minHeight: { xs: 280, lg: 0 }, display: "flex", flexDirection: "column" }}>
            <CardContent sx={{ p: 2, "&:last-child": { pb: 2 }, height: { lg: "100%" }, minHeight: 0, display: "flex", flexDirection: "column" }}>
              <Stack spacing={1} sx={{ flex: 1, minHeight: 0 }}>
                <Stack
                  direction="row"
                  justifyContent="space-between"
                  alignItems="center"
                  gap={1}
                  flexWrap="wrap"
                >
                  <Typography variant="h6">{t("Live draw")}</Typography>
                  <Stack direction="row" spacing={1} alignItems="center">
                    <ListRefreshButton
                      refreshing={historyQuery.isFetching}
                      onRefresh={() => historyQuery.refetch()}
                    />
                    {canOperateDraws ? (
                      <Button
                        data-testid="automatic-draw-button"
                        size="small"
                        variant="contained"
                        onClick={() => drawMutation.mutate()}
                        disabled={drawMutation.isPending || !sessionCanDraw}
                      >
                        {drawMutation.isPending
                          ? t("Drawing…")
                          : t("Draw next number")}
                      </Button>
                    ) : null}
                  </Stack>
                </Stack>
                {historyQuery.isRefetchError ? (
                  <ListRefreshError
                    retrying={historyQuery.isFetching}
                    error={historyQuery.error}
                    onRetry={() => historyQuery.refetch()}
                  />
                ) : null}
                {!sessionCanDraw ? (
                  <Typography variant="caption" color="text.secondary">
                    {t(
                      ["CLOSED", "SETTLED", "CANCELLED"].includes(session.state)
                        ? "This game has ended. Drawing is closed."
                        : "Start the session before drawing numbers.",
                    )}
                  </Typography>
                ) : null}
                {latestDraw ? (
                  <Alert
                    severity="success"
                    variant="outlined"
                    data-testid="automatic-draw-result"
                    sx={{ py: 0.5, flexShrink: 0, "& .MuiAlert-message": { py: 0.25 } }}
                  >
                    <Stack direction="row" alignItems="center" spacing={1}>
                      <Typography component="span" variant="body2">
                        {t("Server drew")} {" "}
                      </Typography>
                      <Typography
                        component="span"
                        data-testid="latest-draw-number"
                        sx={{ color: "success.dark", fontSize: "2.25rem", lineHeight: 1, fontWeight: 800, fontVariantNumeric: "tabular-nums" }}
                      >
                        {latestDraw.numberDrawn}
                      </Typography>
                      {" "}
                      <Typography component="span" variant="caption" color="text.secondary">
                        {t("at sequence")} {latestDraw.sequenceNo}
                      </Typography>
                    </Stack>
                  </Alert>
                ) : null}
                <Typography variant="caption" color="text.secondary">
                  {t(
                    "Numbers are selected by the server. History is synchronized from the live feed.",
                  )}
                </Typography>
                {draws.length === 0 ? (
                  <Typography variant="body2" color="text.secondary">
                      {t("No draws recorded yet.")}
                  </Typography>
                ) : (
                  <Box
                    data-testid="draw-history"
                    aria-label={t("Draw history")}
                    sx={{
                      display: "flex",
                      flexWrap: "wrap",
                      alignContent: "flex-start",
                      alignItems: "flex-start",
                      gap: 0.75,
                      flex: "1 1 auto",
                      minHeight: 64,
                      maxHeight: { xs: 112, lg: "none" },
                      overflowY: "auto",
                      pr: 0.5,
                    }}
                  >
                    {draws.map((draw: DrawEventResponse) => (
                      <Chip
                        key={draw.sequenceNo}
                        data-testid={`draw-history-chip-${draw.sequenceNo}`}
                        variant="outlined"
                        size="small"
                        sx={{
                          bgcolor: "success.light",
                          borderColor: "success.main",
                          "& .MuiChip-label": { px: 1 },
                        }}
                        label={
                          <Box
                            component="span"
                            sx={{
                              display: "inline-flex",
                              alignItems: "center",
                              gap: 0.5,
                            }}
                          >
                            <Typography
                              component="span"
                              variant="caption"
                              sx={{ color: "text.secondary", fontWeight: 700 }}
                            >
                              {t("#")}
                              {draw.sequenceNo}
                            </Typography>
                            <Typography
                              component="span"
                              variant="caption"
                              sx={{ color: "text.secondary" }}
                            >
                              {t("·")}
                            </Typography>
                            <Typography
                              component="span"
                              data-testid={`draw-history-number-${draw.sequenceNo}`}
                              variant="body2"
                              sx={{ color: "success.dark", fontWeight: 800 }}
                            >
                              {draw.numberDrawn}
                            </Typography>
                          </Box>
                        }
                        title={formatDeviceDateTime(draw.drawnAt)}
                      />
                    ))}
                  </Box>
                )}
              </Stack>
            </CardContent>
          </Card>
        </Grid>
      </Grid>
      <ConfirmDialog
        open={Boolean(pendingState)}
        title={t("Change session state: {{sessionName}}", {
          sessionName: session.sessionName,
        })}
        description={
          pendingState === "CANCELLED" && session.ticketCount > 0
            ? t(
                "Cancel this undrawn game and refund all sold tickets to players’ wallets? Original promotional funding returns to the promotional balance.",
              )
            : t("Transition the session to {{status}}?", {
                status: translateAdminStatus(pendingState ?? "", t),
              })
        }
        confirmLabel={t("Confirm")}
        cancelLabel={t("Back")}
        destructive={pendingState === "CANCELLED"}
        confirming={stateMutation.isPending}
        error={stateError ? t(stateError) : undefined}
        onCancel={() => {
          setPendingState(null);
          setStateError(null);
        }}
        onConfirm={() => pendingState && stateMutation.mutate(pendingState)}
      />
      {selectedWinnerId != null ? (
        <WinnerPlayerDialog
          playerId={selectedWinnerId}
          onClose={() => setSelectedWinnerId(null)}
        />
      ) : null}
      <BingoPatternPreviewDialog
        pattern={patternPreview}
        patternLabel={
          patternPreview
            ? translateAdminValue(patternPreview, t)
            : ""
        }
        onClose={() => setPatternPreview(null)}
        t={t}
      />
      </Stack>
    </Box>
  );
}
