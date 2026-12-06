import { useTranslation } from "react-i18next";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useEffect, useMemo, useRef, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Grid,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  Typography,
} from "@mui/material";
import { Link as RouterLink, useLocation, useParams } from "react-router-dom";
import {
  DrawEventResponse,
  GameSessionResponse,
  SessionWinningTicketResponse,
  postDraw,
  sessionDetail,
  sessionDraws,
  sessionWinningTickets,
  updateSessionState,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { useSession } from "../../api/session";
import { StatusState } from "../../components/StatusState";
import {
  ListRefreshButton,
  ListRefreshError,
} from "../../components/ListRefreshButton";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { translateAdminStatus, translateAdminValue, translateSessionState } from "../../i18n";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { connectLiveDrawStream } from "./liveDrawSocket";
import { canCancelSession, sessionCancellationResult } from "./sessionCancellation";

const allowedStates: Record<string, string[]> = {
  DRAFT: ["OPEN", "CANCELLED"],
  OPEN: ["STARTED", "CANCELLED"],
  STARTED: ["DRAWING", "CLOSED", "CANCELLED"],
  DRAWING: ["CLOSED"],
  CLOSED: ["SETTLED"],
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

export function SessionDetailPage() {
  const location = useLocation();
  const { t } = useTranslation();
  const { sessionId } = useParams();
  const id = Number(sessionId);
  const queryClient = useQueryClient();
  const authSession = useSession();
  const [draws, setDraws] = useState<DrawEventResponse[]>([]);
  const [lastTriggeredDraw, setLastTriggeredDraw] =
    useState<DrawEventResponse | null>(null);
  const [drawError, setDrawError] = useState<string | null>(null);
  const [pendingState, setPendingState] = useState<string | null>(null);
  const [stateError, setStateError] = useState<string | null>(null);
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
  const winningTicketsQuery = useQuery({
    queryKey: ["session-winning-tickets", id],
    queryFn: () => sessionWinningTickets(id),
    enabled: Number.isFinite(id) && ["CLOSED", "SETTLED"].includes(sessionQuery.data?.state ?? ""),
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
    mutationFn: () => postDraw(id),
    onSuccess: async (draw: DrawEventResponse) => {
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
    mutationFn: (nextState: string) => updateSessionState(id, nextState, sessionQuery.data?.version ?? -1),
    onSuccess: async () => {
      await queryClient.invalidateQueries({ queryKey: ["session", id] });
      await queryClient.invalidateQueries({ queryKey: ["sessions"] });
      await queryClient.invalidateQueries({ queryKey: ["session-winning-tickets", id] });
      await queryClient.invalidateQueries({ queryKey: ["dashboard"] });
      setPendingState(null);
      setStateError(null);
    },
    onError: (error) =>
      setStateError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      ),
  });

  const session: GameSessionResponse | undefined = sessionQuery.data;
  const sessionTransitions = useMemo(
    () => (session ? availableTransitions(session) : []),
    [session],
  );
  const roles = authSession?.user.roles ?? [];
  const canOperateDraws = roles.includes("ADMIN") && !roles.includes("SUPPORT");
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
    <Stack spacing={3}>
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
            label={translateSessionState(session.state, t)}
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

      <Grid container spacing={2}>
        <Grid item xs={12} lg={5}>
          <Card sx={{ border: "1px solid", borderColor: "divider" }}>
            <CardContent>
              <Stack spacing={1.5}>
                <Typography variant="h6">{t("Session details")}</Typography>
                <Typography>
                  {t("Scheduled start:")}{" "}
                  {formatEthiopianDateTime(session.scheduledStartAt)}
                </Typography>
                {session.ticketSalesCutoffAt ? <Typography>{t("Sales close:")} {formatEthiopianDateTime(session.ticketSalesCutoffAt)}</Typography> : null}
                <Typography>
                  {t("Started:")}{" "}
                  {session.startedAt
                    ? formatEthiopianDateTime(session.startedAt)
                    : "n/a"}
                </Typography>
                <Typography>
                  {t("Ended:")}{" "}
                  {session.endedAt
                    ? formatEthiopianDateTime(session.endedAt)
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
                <Typography>
                  {t("Patterns:")}{" "}
                  {session.configuredPatterns
                    .map((pattern) => translateAdminValue(pattern, t))
                    .join(", ")}
                </Typography>
                <Typography>
                  {t("Ticket price:")} {session.ticketPrice} {session.currency}
                </Typography>
                <Alert severity="info">
                  {t(
                    "The earliest tickets to complete each pattern share its fixed prize pool. Tied shares are determined by the server, regardless of review order.",
                  )}
                </Alert>
                {session.configuredPrizes.map((prize) => (
                  <Typography key={prize.prizeType}>
                    {translateAdminValue(prize.prizeType, t)}: {prize.amount}{" "}
                    {session.currency} ·{" "}
                    {translateAdminValue(prize.settlementPath, t)}
                  </Typography>
                ))}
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
                    {t("Cash-backed sales:")}{" "}
                    {session.funding.cashBackedRevenue} {session.currency}
                    <br />
                    {t("Prize pools:")} {session.funding.prizeLiability}
                    <br />
                    {t("Cost reserve:")} {session.funding.costReserve} ·{" "}
                    {t("Required house retention:")}{" "}
                    {session.funding.requiredHouseRetention}
                    <br />
                    {t("Total required:")} {session.funding.totalRequired}{" "}
                    {session.currency}
                  </Alert>
                ) : null}
                {session.endedAt && session.claimWindowSeconds ? (
                  <Typography>
                    {t("Claims close:")}{" "}
                    {formatEthiopianDateTime(
                      new Date(session.endedAt).getTime() +
                        session.claimWindowSeconds * 1000,
                    )}
                  </Typography>
                ) : null}
                <Stack direction="row" spacing={1} flexWrap="wrap">
                  {sessionTransitions.map((nextState: string) => (
                    <Button
                      key={nextState}
                      data-testid={`session-transition-${nextState.toLowerCase()}`}
                      size="small"
                      variant="outlined"
                      disabled={
                        stateMutation.isPending ||
                        (nextState === "STARTED" &&
                          session.funding?.funded === false)
                      }
                      onClick={() => {
                        setStateError(null);
                        setPendingState(nextState);
                      }}
                    >
                      {translateAdminStatus(nextState, t)}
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
        <Grid item xs={12} lg={7}>
          <Card sx={{ border: "1px solid", borderColor: "divider" }}>
            <CardContent sx={{ p: 2, "&:last-child": { pb: 2 } }}>
              <Stack spacing={1}>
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
                {lastTriggeredDraw ? (
                  <Alert
                    severity="success"
                    variant="outlined"
                    data-testid="automatic-draw-result"
                    sx={{ py: 0, "& .MuiAlert-message": { py: 0.25 } }}
                  >
                    {t("Server drew")} {lastTriggeredDraw.numberDrawn}{" "}
                    {t("at sequence")} {lastTriggeredDraw.sequenceNo}
                    {t(".")}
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
                      gap: 0.75,
                      maxHeight: 112,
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
                        title={formatEthiopianDateTime(draw.drawnAt)}
                      />
                    ))}
                  </Box>
                )}
              </Stack>
            </CardContent>
          </Card>
        </Grid>
        {["CLOSED", "SETTLED"].includes(session.state) ? (
          <Grid item xs={12}>
            <Card sx={{ border: "1px solid", borderColor: "divider" }}>
              <CardContent>
                <Stack spacing={1.5}>
                  <Typography variant="h6">{t("Winning tickets")}</Typography>
                  {winningTicketsQuery.isLoading ? (
                    <Typography color="text.secondary">{t("Loading winning tickets")}</Typography>
                  ) : winningTicketsQuery.isError ? (
                    <Alert
                      severity="warning"
                      action={<Button onClick={() => winningTicketsQuery.refetch()}>{t("Retry")}</Button>}
                    >
                      {t("Unable to load winning tickets.")}
                    </Alert>
                  ) : winningTicketsQuery.data?.length ? (
                    <TableContainer>
                      <Table size="small" aria-label={t("Winning tickets")}>
                        <TableHead>
                          <TableRow>
                            <TableCell>{t("Ticket")}</TableCell>
                            <TableCell>{t("Player")}</TableCell>
                            <TableCell>{t("Pattern")}</TableCell>
                            <TableCell align="right">{t("Prize amount")}</TableCell>
                          </TableRow>
                        </TableHead>
                        <TableBody>
                          {winningTicketsQuery.data.map((winner: SessionWinningTicketResponse) => (
                            <TableRow key={`${winner.ticketId}-${winner.prizeType}`}>
                              <TableCell>{winner.ticketCode}</TableCell>
                              <TableCell>{winner.playerName}</TableCell>
                              <TableCell>{translateAdminValue(winner.prizeType, t)}</TableCell>
                              <TableCell align="right">{winner.prizeAmount} {winner.currency}</TableCell>
                            </TableRow>
                          ))}
                        </TableBody>
                      </Table>
                    </TableContainer>
                  ) : (
                    <Typography color="text.secondary">{t("No winning tickets")}</Typography>
                  )}
                  {session.state === "CLOSED" ? (
                    <Typography variant="body2" color="text.secondary">
                      {t("A session can be settled after the claim window expires, all claims are resolved, and all payable prizes are settled.")}
                    </Typography>
                  ) : null}
                </Stack>
              </CardContent>
            </Card>
          </Grid>
        ) : null}
      </Grid>
      <ConfirmDialog
        open={Boolean(pendingState)}
        title={t("Change session state")}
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
    </Stack>
  );
}
