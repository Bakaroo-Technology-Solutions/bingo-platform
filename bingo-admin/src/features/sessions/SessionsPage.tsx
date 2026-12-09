import {
  formatDateTimeInTimeZone,
  formatDeviceDateTime,
} from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { useEffect, useState } from "react";
import {
  Alert,
  Box,
  Button,
  Dialog,
  DialogContent,
  DialogTitle,
  Divider,
  IconButton,
  Link,
  MenuItem,
  Paper,
  Stack,
  SvgIcon,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Tooltip,
  Typography,
  useMediaQuery,
} from "@mui/material";
import {
  Link as RouterLink,
  useLocation,
  useNavigate,
  useSearchParams,
} from "react-router-dom";
import { listRooms, listSessions, updateSessionState } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import { StatusState } from "../../components/StatusState";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { AdminTablePage } from "../../components/AdminTablePage";
import { ListRefreshButton, ListRefreshError } from "../../components/ListRefreshButton";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { canCancelSession, sessionCancellationResult } from "./sessionCancellation";
import { useIdempotencyKey } from "../common/useIdempotencyKey";

const allowedStates: Record<string, string[]> = {
  DRAFT: ["OPEN", "CANCELLED"],
  OPEN: ["STARTED", "CANCELLED"],
  STARTED: ["DRAWING", "CLOSED"],
  DRAWING: ["CLOSED"],
  CLOSED: ["SETTLED"],
};
const sessionStates = [
  "DRAFT",
  "OPEN",
  "STARTED",
  "DRAWING",
  "CLOSED",
  "SETTLED",
  "CANCELLED",
];
const transitionActionLabels: Record<string, string> = {
  OPEN: "Open",
  STARTED: "Start",
  DRAWING: "Start drawing",
  CLOSED: "Close",
  SETTLED: "Settle",
  CANCELLED: "Cancel",
};

function availableTransitions(session: {
  state: string;
  scheduledStartAt: string;
  ticketCount: number;
  drawCount: number;
}) {
  let transitions = allowedStates[session.state] ?? [];
  if (
    session.state === "OPEN" &&
    !(Date.parse(session.scheduledStartAt) > Date.now())
  ) {
    transitions = transitions.filter((state) => state !== "STARTED");
  }
  return canCancelSession(session) ? transitions : transitions.filter((state) => state !== "CANCELLED");
}

export function SessionsPage() {
  const { t } = useTranslation();
  const isWideScreen = useMediaQuery("(min-width:1536px)");
  const queryClient = useQueryClient();
  const stateKey = useIdempotencyKey("admin-session-state-transition");
  const navigate = useNavigate();
  const location = useLocation();
  const [searchParams, setSearchParams] = useSearchParams();
  const [search, setSearch] = usePrivateListSearch("sessions");
  const roomsQuery = useQuery({ queryKey: ["rooms"], queryFn: listRooms });
  const stateParam = searchParams.get("status") ?? "ALL";
  const stateFilter = sessionStates.includes(stateParam) ? stateParam : "ALL";
  const roomParam = searchParams.get("room") ?? "ALL";
  const roomFilter =
    roomParam === "ALL" || /^[1-9]\d*$/.test(roomParam) ? roomParam : "ALL";
  const startParam = searchParams.get("start") ?? "ALL";
  const startFilter = ["ALL", "UPCOMING", "PAST"].includes(startParam)
    ? startParam
    : "ALL";
  const pageParam = Number(searchParams.get("page") ?? 0);
  const page = Number.isSafeInteger(pageParam) ? Math.max(0, pageParam) : 0;
  const pageSizeValue = Number(searchParams.get("size") ?? 20);
  const pageSize = [10, 20, 50].includes(pageSizeValue) ? pageSizeValue : 20;
  const updateListState = (updates: Record<string, string>) => {
    setSearchParams(
      (current) => {
        const next = new URLSearchParams(current);
        Object.entries(updates).forEach(([key, value]) =>
          value ? next.set(key, value) : next.delete(key),
        );
        return next;
      },
      { replace: true },
    );
  };
  // Keep potentially personal session search values out of the URL.
  useEffect(() => {
    if (!searchParams.has("search")) return;
    const safeParams = new URLSearchParams(searchParams);
    safeParams.delete("search");
    setSearchParams(safeParams, { replace: true });
  }, [searchParams, setSearchParams]);
  const [confirmOpen, setConfirmOpen] = useState(false);
  const [pendingTransition, setPendingTransition] = useState<{
    sessionId: number;
    nextState: string;
    version: number;
  } | null>(null);
  const [transitionError, setTransitionError] = useState<string | null>(null);
  const [selectedRoomId, setSelectedRoomId] = useState<number | null>(null);
  const normalizedSearch = search.trim();
  const sessionsQuery = useQuery({
    queryKey: [
      "sessions",
      normalizedSearch,
      stateFilter,
      roomFilter,
      startFilter,
      page,
      pageSize,
    ],
    queryFn: () =>
      listSessions(
        page,
        pageSize,
        normalizedSearch || undefined,
        stateFilter === "ALL" ? undefined : stateFilter,
        roomFilter === "ALL" ? undefined : Number(roomFilter),
        startFilter === "ALL" ? undefined : startFilter === "UPCOMING",
      ),
    placeholderData: keepPreviousData,
  });

  const transitionMutation = useMutation({
    mutationFn: ({
      sessionId,
      nextState,
      version,
    }: {
      sessionId: number;
      nextState: string;
      version: number;
    }) => updateSessionState(sessionId, nextState, version,
      stateKey.getKey(JSON.stringify({ sessionId, nextState, version }))),
    onSuccess: async () => {
      stateKey.resetKey();
      await queryClient.invalidateQueries({ queryKey: ["sessions"] });
      await queryClient.invalidateQueries({ queryKey: ["dashboard"] });
      setPendingTransition(null);
      setConfirmOpen(false);
    },
    onError: (error) =>
      setTransitionError(
        getUserFacingErrorMessage(error) ??
          "Something went wrong. Please try again.",
      ),
  });

  const rooms = roomsQuery.data ?? [];
  const selectedRoom = rooms.find((room) => room.id === selectedRoomId);
  const sessions = sessionsQuery.data?.content ?? [];
  const pendingSession = sessions.find(
    (session) => session.id === pendingTransition?.sessionId,
  );
  const renderScheduleTime = (value: string, roomId: number) => {
    const timeZone = rooms.find((room) => room.id === roomId)?.timezone;
    return (
      <Stack spacing={0.25} sx={{ minWidth: 0 }}>
        <Typography variant="body2" sx={{ overflowWrap: "anywhere" }}>
          {formatDeviceDateTime(value)}
        </Typography>
        {timeZone ? (
          <Typography variant="caption" color="text.secondary" sx={{ overflowWrap: "anywhere" }}>
            {t("Room local time")}: {formatDateTimeInTimeZone(value, timeZone)}
          </Typography>
        ) : null}
      </Stack>
    );
  };
  const renderPrizes = (session: (typeof sessions)[number]) =>
    (session.configuredPrizes ?? []).length > 0 ? (
      (session.configuredPrizes ?? []).map((prize) => (
        <Typography
          key={prize.prizeType}
          variant="body2"
          sx={{ overflowWrap: "anywhere" }}
        >
          {translateAdminValue(prize.prizeType, t)}: {prize.amount} {session.currency}
        </Typography>
      ))
    ) : (
      <Typography variant="body2" color="text.secondary">
        {t("—")}
      </Typography>
    );
  const renderStateActions = (session: (typeof sessions)[number]) => (
    <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap sx={{ minWidth: 0 }}>
      {availableTransitions(session).map((nextState) => {
        const actionLabel = transitionActionLabels[nextState];
        return (
          <Tooltip
            key={nextState}
            describeChild
            title={
              nextState === "CANCELLED" && session.ticketCount > 0
                ? t("Cancellation is available until the first draw, even when tickets have been sold.")
                : ""
            }
          >
            <Button
              size="small"
              variant="outlined"
              onClick={() => {
                setTransitionError(null);
                setPendingTransition({
                  sessionId: session.id,
                  nextState,
                  version: session.version,
                });
                setConfirmOpen(true);
              }}
              sx={{ minWidth: 0, maxWidth: "100%", whiteSpace: { xl: "normal" }, overflowWrap: "anywhere", px: { xl: 0.75 } }}
            >
              {actionLabel ? t(actionLabel) : translateAdminStatus(nextState, t)}
            </Button>
          </Tooltip>
        );
      })}
      {(allowedStates[session.state] ?? []).includes("CANCELLED") && !canCancelSession(session) ? (
        <Typography variant="body2" color="text.secondary" sx={{ minWidth: 0, overflowWrap: "anywhere" }}>
          {t(sessionCancellationResult(session).reason ?? "SESSION_STATE_NOT_CANCELLABLE")}
        </Typography>
      ) : availableTransitions(session).length === 0 ? (
        <Typography variant="body2" color="text.secondary">
          {t("—")}
        </Typography>
      ) : null}
    </Stack>
  );
  const renderSessionActions = (session: (typeof sessions)[number]) => (
    <Stack
      direction="row"
      spacing={0.5}
      flexWrap="wrap"
      useFlexGap
      justifyContent="flex-end"
      sx={{ minWidth: 0 }}
    >
      {session.state === "DRAFT" || session.state === "OPEN" ? (
        <Button
          component={RouterLink}
          to={`/sessions/${session.id}/edit${location.search}`}
          size="small"
          variant="outlined"
          sx={{ minWidth: 0, maxWidth: "100%", whiteSpace: { xl: "normal" }, overflowWrap: "anywhere", px: { xl: 0.75 } }}
        >
          {t("Edit")}
        </Button>
      ) : null}
      {session.ticketCount > 0 ? (
        <Button
          component={RouterLink}
          to={`/session-tickets?sessionId=${session.id}`}
          size="small"
          variant="outlined"
          sx={{ minWidth: 0, maxWidth: "100%", whiteSpace: { xl: "normal" }, overflowWrap: "anywhere", px: { xl: 0.75 } }}
        >
          {t("View tickets")}
        </Button>
      ) : null}
      {!["DRAFT", "OPEN", "CANCELLED"].includes(session.state) ? (
        <Button
          size="small"
          variant="text"
          onClick={() => navigate(`/sessions/${session.id}${location.search}`)}
          sx={{ minWidth: 0, maxWidth: "100%", whiteSpace: { xl: "normal" }, overflowWrap: "anywhere", px: { xl: 0.75 } }}
        >
          {t("Open live view")}
        </Button>
      ) : null}
    </Stack>
  );

  if (sessionsQuery.isLoading) {
    return (
      <StatusState
        title={t("Loading sessions")}
        loading
        message={t("Fetching session list")}
      />
    );
  }

  if (sessionsQuery.error && !sessionsQuery.data) {
    return (
      <StatusState
        title={t("Unable to load sessions")}
        message={t(
          getUserFacingErrorMessage(sessionsQuery.error) ??
            "Something went wrong. Please try again.",
        )}
        actionLabel={t("Retry")}
        onAction={() => sessionsQuery.refetch()}
      />
    );
  }

  return (
    <AdminTablePage>
      <Stack spacing={3}>
        <Stack spacing={1.5}>
          <Stack direction={{ xs: "column", xl: "row" }} spacing={1.5}>
            <TextField
              label={t("Search sessions")}
              placeholder={t("Name, room, or ID")}
              value={search}
              onChange={(event) => {
                setSearch(event.target.value);
                updateListState({ page: "" });
              }}
              size="small"
              sx={{ flex: 2, minWidth: { xl: 260 } }}
            />
            <TextField
              select
              label={t("Status")}
              value={stateFilter}
              onChange={(event) => {
                updateListState({
                  status:
                    event.target.value === "ALL" ? "" : event.target.value,
                  page: "",
                });
              }}
              InputLabelProps={{ shrink: true, sx: { fontSize: "1rem" } }}
              size="small"
              sx={{ flex: 1, minWidth: { xl: 150 } }}
            >
              <MenuItem value="ALL">{t("All statuses")}</MenuItem>
              {sessionStates.map((state) => (
                <MenuItem key={state} value={state}>
                  {translateAdminStatus(state, t)}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              select
              label={t("Room")}
              value={roomFilter}
              onChange={(event) => {
                updateListState({
                  room: event.target.value === "ALL" ? "" : event.target.value,
                  page: "",
                });
              }}
              InputLabelProps={{ shrink: true, sx: { fontSize: "1rem" } }}
              size="small"
              sx={{ flex: 1, minWidth: { xl: 150 } }}
            >
              <MenuItem value="ALL">{t("All rooms")}</MenuItem>
              {rooms.map((room) => (
                <MenuItem key={room.id} value={String(room.id)}>
                  {room.name}
                </MenuItem>
              ))}
            </TextField>
            <TextField
              select
              label={t("Start date")}
              value={startFilter}
              onChange={(event) => {
                updateListState({
                  start: event.target.value === "ALL" ? "" : event.target.value,
                  page: "",
                });
              }}
              InputLabelProps={{ shrink: true, sx: { fontSize: "1rem" } }}
              size="small"
              sx={{ flex: 1, minWidth: { xl: 150 } }}
            >
              <MenuItem value="ALL">{t("Any time")}</MenuItem>
              <MenuItem value="UPCOMING">{t("Upcoming")}</MenuItem>
              <MenuItem value="PAST">{t("Past")}</MenuItem>
            </TextField>
            <Stack direction="row" spacing={1} sx={{ flexShrink: 0 }}>
              <Button
                component={RouterLink}
                to={`/sessions/new${location.search}`}
                variant="contained"
              >
                {t("Create session")}
              </Button>
              <ListRefreshButton
                refreshing={sessionsQuery.isFetching}
                onRefresh={() => sessionsQuery.refetch()}
              />
            </Stack>
          </Stack>
          {sessionsQuery.isRefetchError ? (
            <ListRefreshError
              retrying={sessionsQuery.isFetching}
              error={sessionsQuery.error}
              onRetry={() => sessionsQuery.refetch()}
            />
          ) : null}
          <Typography variant="body2" color="text.secondary">
            {t("Showing")} {sessions.length} {t("of")}{" "}
            {sessionsQuery.data?.totalElements ?? 0} {t("sessions")}
          </Typography>
          {sessionsQuery.isFetching && !sessionsQuery.isLoading ? (
            <Alert severity="info">{t("Updating session results...")}</Alert>
          ) : null}
          {!isWideScreen ? (
            <Box sx={{ display: "grid", gap: 1.5, minWidth: 0 }}>
            {sessions.map((session) => (
              <Paper
                key={session.id}
                component="article"
                aria-label={session.sessionName}
                variant="outlined"
                sx={{ p: 1.5, minWidth: 0 }}
              >
                <Stack spacing={1.5} sx={{ minWidth: 0 }}>
                  <Stack
                    direction="row"
                    alignItems="flex-start"
                    justifyContent="space-between"
                    gap={1}
                    sx={{ minWidth: 0 }}
                  >
                    <Link
                      component={RouterLink}
                      to={`/sessions/${session.id}${location.search}`}
                      fontWeight={600}
                      sx={{ minWidth: 0, overflowWrap: "anywhere" }}
                    >
                      {session.sessionName}
                    </Link>
                    <AdminStatusChip
                      status={session.state}
                      label={translateAdminStatus(session.state, t)}
                      size="small"
                    />
                  </Stack>
                  <Stack direction="row" gap={0.75} flexWrap="wrap" useFlexGap>
                    <Typography variant="caption" color="text.secondary">
                      {t("Room")}
                    </Typography>
                    <Link
                      component="button"
                      type="button"
                      underline="hover"
                      onClick={() => setSelectedRoomId(session.roomId)}
                      sx={{ overflowWrap: "anywhere" }}
                    >
                      {session.roomName}
                    </Link>
                  </Stack>
                  <Box
                    sx={{
                      display: "grid",
                      gridTemplateColumns: "repeat(2, minmax(0, 1fr))",
                      gap: 1.5,
                      minWidth: 0,
                    }}
                  >
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Ticket price")}
                      </Typography>
                      <Typography sx={{ overflowWrap: "anywhere" }}>
                        {session.currency} {session.ticketPrice}
                      </Typography>
                    </Box>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Prize")}
                      </Typography>
                      {renderPrizes(session)}
                    </Box>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Prize (%)")}
                      </Typography>
                      <Typography>{session.prizePercentage}%</Typography>
                    </Box>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Tickets")}
                      </Typography>
                      <Typography>{session.ticketCount}</Typography>
                    </Box>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Capacity")}
                      </Typography>
                      <Typography>{session.sessionCapacity}</Typography>
                    </Box>
                    <Box sx={{ minWidth: 0 }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Draws")}
                      </Typography>
                      <Typography>{session.drawCount}</Typography>
                    </Box>
                    <Box sx={{ minWidth: 0, gridColumn: "1 / -1" }}>
                      <Typography variant="caption" color="text.secondary">
                        {t("Scheduled start")}
                      </Typography>
                      {renderScheduleTime(session.scheduledStartAt, session.roomId)}
                    </Box>
                  </Box>
                  <Box sx={{ minWidth: 0 }}>
                    <Typography variant="caption" color="text.secondary">
                      {t("State actions")}
                    </Typography>
                    {renderStateActions(session)}
                  </Box>
                  <Box sx={{ minWidth: 0 }}>
                    <Typography variant="caption" color="text.secondary">
                      {t("Actions")}
                    </Typography>
                    {renderSessionActions(session)}
                  </Box>
                </Stack>
              </Paper>
            ))}
            {sessionsQuery.data && sessions.length === 0 ? (
              <Paper variant="outlined" sx={{ p: 3, textAlign: "center" }}>
                {t("No sessions match your search and filters.")}
              </Paper>
            ) : null}
            </Box>
          ) : null}
          {isWideScreen ? (
            <TableContainer component={Paper} variant="outlined">
            <Table
              size="small"
              sx={{
                width: "100%",
                minWidth: 0,
                tableLayout: "fixed",
                "& .MuiTableCell-root": { px: 0.75, py: 1 },
                "& .MuiTableCell-head": { whiteSpace: "normal" },
              }}
              aria-label={t("Sessions")}
            >
              <TableHead>
                <TableRow>
                  <TableCell>{t("Session")}</TableCell>
                  <TableCell>{t("Room")}</TableCell>
                  <TableCell>{t("Ticket price")}</TableCell>
                  <TableCell>{t("Prize (%)")}</TableCell>
                  <TableCell>{t("Prize")}</TableCell>
                  <TableCell>{t("Status")}</TableCell>
                  <TableCell align="right">{t("Tickets")}</TableCell>
                  <TableCell align="right">{t("Capacity")}</TableCell>
                  <TableCell align="right">{t("Draws")}</TableCell>
                  <TableCell>{t("Scheduled start")}</TableCell>
                  <TableCell>{t("State actions")}</TableCell>
                  <TableCell align="right">{t("Actions")}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {sessions.map((session) => (
                  <TableRow key={session.id} hover>
                    <TableCell component="th" scope="row">
                      <Link
                        component={RouterLink}
                        to={`/sessions/${session.id}${location.search}`}
                        fontWeight={600}
                      >
                        {session.sessionName}
                      </Link>
                    </TableCell>
                    <TableCell>
                      <Link
                        component="button"
                        type="button"
                        underline="hover"
                        onClick={() => setSelectedRoomId(session.roomId)}
                      >
                        {session.roomName}
                      </Link>
                    </TableCell>
                    <TableCell>
                      {session.currency} {session.ticketPrice}
                    </TableCell>
                    <TableCell>{session.prizePercentage}%</TableCell>
                    <TableCell>
                      <Stack spacing={0.25}>{renderPrizes(session)}</Stack>
                    </TableCell>
                    <TableCell>
                      <AdminStatusChip
                        status={session.state}
                        label={translateAdminStatus(session.state, t)}
                        size="small"
                      />
                    </TableCell>
                    <TableCell align="right">{session.ticketCount}</TableCell>
                    <TableCell align="right">{session.sessionCapacity}</TableCell>
                    <TableCell align="right">{session.drawCount}</TableCell>
                    <TableCell>
                      {renderScheduleTime(session.scheduledStartAt, session.roomId)}
                    </TableCell>
                    <TableCell>
                      {renderStateActions(session)}
                    </TableCell>
                    <TableCell align="right">
                      {renderSessionActions(session)}
                    </TableCell>
                  </TableRow>
                ))}
                {sessionsQuery.data && sessions.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={12} align="center" sx={{ py: 4 }}>
                      {t("No sessions match your search and filters.")}
                    </TableCell>
                  </TableRow>
                ) : null}
              </TableBody>
            </Table>
            </TableContainer>
          ) : null}
          <AdminTablePagination
            component="div"
            dataLoaded={!!sessionsQuery.data}
            count={sessionsQuery.data?.totalElements ?? 0}
            page={page}
            onPageChange={(_, nextPage) =>
              updateListState({ page: String(nextPage) })
            }
            rowsPerPage={pageSize}
            onRowsPerPageChange={(event) => {
              updateListState({ size: event.target.value, page: "" });
            }}
            rowsPerPageOptions={[10, 20, 50]}
          />
        </Stack>

        <Dialog
          open={selectedRoomId !== null}
          onClose={() => setSelectedRoomId(null)}
          fullWidth
          maxWidth="sm"
          aria-labelledby="session-room-dialog-title"
        >
          <DialogTitle
            id="session-room-dialog-title"
            sx={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 1 }}
          >
            {selectedRoom?.name ?? t("Room information")}
            <IconButton
              aria-label={t("Close")}
              onClick={() => setSelectedRoomId(null)}
              size="small"
            >
              <SvgIcon fontSize="small" aria-hidden="true">
                <path d="M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z" />
              </SvgIcon>
            </IconButton>
          </DialogTitle>
          <DialogContent dividers>
            {selectedRoom ? (
              <Stack spacing={1.5}>
                <Typography color="text.secondary">
                  {selectedRoom.description || t("No description")}
                </Typography>
                <Divider />
                <Typography>
                  {t("Ticket price")}: {selectedRoom.ticketPrice}{" "}
                  {selectedRoom.currency}
                </Typography>
                <Typography>
                  {t("Timezone")}: {selectedRoom.timezone}
                </Typography>
                <Typography>
                  {t("Schedule")}: {translateAdminValue(
                    selectedRoom.scheduleRule,
                    t,
                  )}
                </Typography>
                <Typography>
                  {t("Session capacity")}: {selectedRoom.sessionCapacity}
                </Typography>
                <Typography>
                  {t("Max tickets per player")}: {selectedRoom.maxTicketsPerPlayer}
                </Typography>
                <Typography>
                  {t("Configured patterns")}: {" "}
                  {selectedRoom.configuredPatterns
                    .map((pattern) => translateAdminValue(pattern, t))
                    .join(", ") || t("—")}
                </Typography>
                <Typography>
                  {t("Multiple winners per prize")}: {t(
                    selectedRoom.allowMultipleWinnersPerPrize ? "Yes" : "No",
                  )}
                </Typography>
                <Typography>
                  {t("Close ticket sales when session starts")}: {t(
                    selectedRoom.ticketSalesCloseOnSessionStart ? "Yes" : "No",
                  )}
                </Typography>
                <Stack spacing={0.5}>
                  <Typography fontWeight={600}>{t("Prizes")}</Typography>
                  {selectedRoom.configuredPrizes.length > 0 ? (
                    selectedRoom.configuredPrizes.map((prize) => (
                      <Typography key={prize.prizeType} color="text.secondary">
                        {translateAdminValue(prize.prizeType, t)}: {prize.amount}{" "}
                        {selectedRoom.currency} ·{" "}
                        {translateAdminValue(prize.settlementPath, t)}
                      </Typography>
                    ))
                  ) : (
                    <Typography color="text.secondary">{t("—")}</Typography>
                  )}
                </Stack>
              </Stack>
            ) : roomsQuery.isLoading ? (
              <Typography>{t("Loading room information")}</Typography>
            ) : (
              <Typography color="text.secondary">
                {t("Room information unavailable.")}
              </Typography>
            )}
          </DialogContent>
        </Dialog>

        <ConfirmDialog
          open={confirmOpen}
          title={t("Change session state: {{sessionName}}", {
            sessionName: pendingSession?.sessionName ?? "",
          })}
          description={
            pendingTransition?.nextState === "CANCELLED" &&
            (pendingSession?.ticketCount ?? 0) > 0
              ? t(
                  "Cancel this undrawn game and refund all sold tickets to players’ wallets? Original promotional funding returns to the promotional balance.",
                )
              : t("Transition the session to {{status}}?", {
                  status: translateAdminStatus(
                    pendingTransition?.nextState ?? "",
                    t,
                  ),
                })
          }
          confirmLabel={t("Confirm")}
          cancelLabel={t("Back")}
          destructive={pendingTransition?.nextState === "CANCELLED"}
          confirming={transitionMutation.isPending}
          error={transitionError ? t(transitionError) : undefined}
          onCancel={() => {
            setConfirmOpen(false);
            setTransitionError(null);
          }}
          onConfirm={() =>
            pendingTransition && transitionMutation.mutate(pendingTransition)
          }
        />
      </Stack>
    </AdminTablePage>
  );
}
