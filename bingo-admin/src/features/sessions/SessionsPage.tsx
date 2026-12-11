import { AdminActionButton, type AdminAction } from "../../components/AdminActionButton";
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
import { AdminPageHeader } from "../../components/AdminPageHeader";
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
  const isWideScreen = useMediaQuery("(min-width:1200px)");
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
    <Stack direction="row" spacing={0.75} flexWrap="wrap" useFlexGap sx={{ minWidth: 0, display: "contents" }}>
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
            <AdminActionButton
              action={({ STARTED: "start", DRAWING: "start", CANCELLED: "cancel", CLOSED: "close", SETTLED: "settle", OPEN: "open" } as Record<string, AdminAction>)[nextState] ?? "review"}
              onClick={() => {
                setTransitionError(null);
                setPendingTransition({
                  sessionId: session.id,
                  nextState,
                  version: session.version,
                });
                setConfirmOpen(true);
              }}
            >
              {actionLabel ? t(actionLabel) : translateAdminStatus(nextState, t)}
            </AdminActionButton>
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
      sx={{ minWidth: 0, display: "contents" }}
    >
      {session.state === "DRAFT" || session.state === "OPEN" ? (
        <AdminActionButton action="edit"
          component={RouterLink}
          to={`/sessions/${session.id}/edit${location.search}`}
          size="small"
        >
          {t("Edit")}
        </AdminActionButton>
      ) : null}
      {session.ticketCount > 0 ? (
        <AdminActionButton action="tickets"
          component={RouterLink}
          to={`/session-tickets?sessionId=${session.id}`}
          size="small"
        >
          {t("View tickets")}
        </AdminActionButton>
      ) : null}
      {!["DRAFT", "OPEN", "CANCELLED"].includes(session.state) ? (
        <AdminActionButton action="view"
          size="small"
          onClick={() => navigate(`/sessions/${session.id}${location.search}`)}
        >
          {t("Open live view")}
        </AdminActionButton>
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
        <AdminPageHeader title={t("Sessions")} actions={<Button component={RouterLink} to={`/sessions/new${location.search}`} variant="contained">{t("Create session")}</Button>} />
        <Stack spacing={1.5}>
          <Box className="admin-filter-bar" sx={{ display: "grid", gridTemplateColumns: { xs: "minmax(0, 1fr)", sm: "repeat(2, minmax(0, 1fr))", lg: "minmax(160px, 2fr) repeat(3, minmax(110px, 1fr)) auto" }, gap: 1.5, alignItems: "center" }}>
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
              <ListRefreshButton
                refreshing={sessionsQuery.isFetching}
                onRefresh={() => sessionsQuery.refetch()}
              />
            </Stack>
          </Box>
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
                "& .MuiTableCell-body": { py: 1.5 },
                "& .MuiTableCell-root": { px: 0.75, py: 1 },
                "& .MuiTableCell-head": { whiteSpace: "normal" },
              }}
              aria-label={t("Sessions")}
            >
              <TableHead>
                <TableRow>
                  <TableCell sx={{ width: "20%" }}>{t("Session")} / {t("Room")}</TableCell>
                  <TableCell sx={{ width: "17%" }}>{t("Ticket price")} / {t("Prize")}</TableCell>
                  <TableCell>{t("Tickets")} / {t("Capacity")}</TableCell>
                  <TableCell>{t("Status")}</TableCell>
                  <TableCell sx={{ width: "17%" }}>{t("Scheduled start")}</TableCell>
                  <TableCell align="right" sx={{ width: "25%" }}>{t("Actions")}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
                {sessions.map((session) => (
                  <TableRow key={session.id} hover>
                    <TableCell component="th" scope="row">
                      <Stack spacing={0.5} alignItems="flex-start">
                        <Link component={RouterLink} to={`/sessions/${session.id}${location.search}`} fontWeight={650}>{session.sessionName}</Link>
                        <Link component="button" type="button" underline="hover" color="text.secondary" sx={{ fontSize: "0.76rem", textAlign: "left" }} onClick={() => setSelectedRoomId(session.roomId)}>{session.roomName}</Link>
                      </Stack>
                    </TableCell>
                    <TableCell>
                      <Stack spacing={0.25}>
                        <Typography variant="body2" fontWeight={600}>{session.currency} {session.ticketPrice}</Typography>
                        <Typography variant="caption" color="text.secondary">{t("Prize (%)")}: {session.prizePercentage}%</Typography>
                        {renderPrizes(session)}
                      </Stack>
                    </TableCell>
                    <TableCell>
                      <Typography variant="body2" sx={{ fontVariantNumeric: "tabular-nums" }}>{session.ticketCount} / {session.sessionCapacity}</Typography>
                      <Box role="meter" aria-label={t("Tickets")} aria-valuemin={0} aria-valuemax={session.sessionCapacity || 1} aria-valuenow={session.ticketCount} sx={{ mt: 0.75, mb: 0.5, height: 4, borderRadius: 1, bgcolor: "#e1e7f0", maxWidth: 80, overflow: "hidden" }}><Box sx={{ height: "100%", width: `${Math.min(100, session.sessionCapacity > 0 ? session.ticketCount / session.sessionCapacity * 100 : 0)}%`, bgcolor: "primary.main", borderRadius: 1 }} /></Box>
                      <Typography variant="caption" color="text.secondary">{t("Draws")}: {session.drawCount}</Typography>
                    </TableCell>
                    <TableCell><AdminStatusChip status={session.state} label={translateAdminStatus(session.state, t)} size="small" /></TableCell>
                    <TableCell>{renderScheduleTime(session.scheduledStartAt, session.roomId)}</TableCell>
                    <TableCell align="right"><Stack direction="row" gap={0.75} flexWrap="wrap" justifyContent="flex-end" alignItems="center">{renderStateActions(session)}{renderSessionActions(session)}</Stack></TableCell>
                  </TableRow>
                ))}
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
                        {selectedRoom.currency}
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
