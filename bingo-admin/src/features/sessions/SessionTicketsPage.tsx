import { formatDeviceDateTime } from "../../utils/ethiopianDateTime";
import { useTranslation } from "react-i18next";
import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useState } from "react";
import {
  Alert,
  Box,
  Button,
  Link,
  Paper,
  Stack,
  Table,
  TableBody,
  TableCell,
  TableContainer,
  TableHead,
  TableRow,
  TextField,
  Typography,
} from "@mui/material";
import { Link as RouterLink, useSearchParams } from "react-router-dom";
import {
  searchSessionTicketSessions,
  searchSessionTickets,
} from "../../api/admin";
import { useSession } from "../../api/session";
import { getUserFacingErrorMessage } from "../../api/types";
import { AdminTablePagination } from "../../components/AdminTablePagination";
import { AdminStatusChip } from "../../components/AdminStatusChip";
import {
  ListRefreshButton,
  ListRefreshError,
} from "../../components/ListRefreshButton";
import { StatusState } from "../../components/StatusState";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { usePrivateListSearch } from "../../components/usePrivateListSearch";
import { useListSessionState } from "../../components/useListSessionState";
import { translateAdminStatus } from "../../i18n";
import { useAdminCurrencyFormatter } from "../../utils/moneyFormatting";

function sessionIdFromSearch(search: string) {
  const parsed = Number(search);
  return Number.isSafeInteger(parsed) && parsed > 0 ? parsed : null;
}

export function SessionTicketsPage() {
  const { t } = useTranslation();
  const formatCurrency = useAdminCurrencyFormatter();
  const [searchParams, setSearchParams] = useSearchParams();
  const currentSessionId = searchParams.get("sessionId") ?? "";
  const [sessionQuery, setSessionQuery] = useState(currentSessionId);
  const [sessionPage, setSessionPage] = useListSessionState(
    "session-tickets:session-page",
    0,
  );
  const [ticketQuery, setTicketQuery] = usePrivateListSearch(
    "session-tickets-query",
  );
  const [ticketPage, setTicketPage] = useListSessionState(
    "session-tickets:page",
    0,
  );
  const [ticketPageSize, setTicketPageSize] = useListSessionState(
    "session-tickets:size",
    20,
  );
  const selectedSessionId = sessionIdFromSearch(currentSessionId);
  const session = useSession();
  const canOpenPlayer = Boolean(
    session?.user.roles.includes("ADMIN") ||
    session?.user.roles.includes("SUPPORT"),
  );

  const sessionsQuery = useQuery({
    queryKey: [
      "session-ticket-lookup-sessions",
      sessionQuery.trim(),
      sessionPage,
    ],
    queryFn: () =>
      searchSessionTicketSessions(
        sessionQuery.trim() || undefined,
        sessionPage,
        20,
      ),
    placeholderData: keepPreviousData,
  });

  const ticketsQuery = useQuery({
    queryKey: [
      "session-tickets",
      selectedSessionId,
      ticketQuery.trim(),
      ticketPage,
      ticketPageSize,
    ],
    queryFn: () => {
      if (selectedSessionId === null) {
        throw new Error("Select a session before searching its tickets.");
      }
      return searchSessionTickets(
        selectedSessionId,
        ticketQuery.trim() || undefined,
        ticketPage,
        ticketPageSize,
      );
    },
    enabled: selectedSessionId !== null,
    placeholderData: keepPreviousData,
  });

  const sessions = sessionsQuery.data?.content ?? [];
  const selectedSession = sessions.find(
    (item) => item.id === selectedSessionId,
  );
  const tickets = ticketsQuery.data?.content ?? [];

  function searchSessions(value: string) {
    setSessionQuery(value);
    setSessionPage(0);
    setTicketPage(0);
    if (currentSessionId) {
      setSearchParams({}, { replace: true });
    }
  }

  function selectSession(sessionId: number) {
    setSessionQuery(String(sessionId));
    setSessionPage(0);
    setTicketQuery("");
    setTicketPage(0);
    setSearchParams({ sessionId: String(sessionId) }, { replace: true });
  }

  if (selectedSessionId === null && sessionsQuery.isLoading) {
    return (
      <StatusState
        title={t("Loading sessions")}
        loading
        message={t("Fetching session list")}
      />
    );
  }

  if (selectedSessionId === null && sessionsQuery.error && !sessionsQuery.data) {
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
    <Stack spacing={2.5}>
      {selectedSessionId === null ? (
        <AdminPageHeader
          title={t("Session ticket lookup")}
          description={t(
            "Find a session, then review the tickets purchased for it.",
          )}
          refresh={{
            isFetching: sessionsQuery.isFetching,
            failed: sessionsQuery.isRefetchError,
            error: sessionsQuery.error,
            onRefresh: () => sessionsQuery.refetch(),
          }}
        />
      ) : null}

      {selectedSessionId === null ? <Stack spacing={1.5}>
        <TextField
          label={t("Search sessions")}
          placeholder={t("Session name, room, or ID")}
          value={sessionQuery}
          onChange={(event) => searchSessions(event.target.value)}
          size="small"
          fullWidth
        />
        {sessionsQuery.isFetching ? (
          <Alert severity="info">{t("Updating session results...")}</Alert>
        ) : null}
        <Typography variant="body2" color="text.secondary">
          {t("Showing")} {sessions.length} {t("of")}{" "}
          {sessionsQuery.data?.totalElements ?? 0} {t("sessions")}
        </Typography>
        <TableContainer component={Paper} variant="outlined">
          <Table size="small" aria-label={t("Sessions")}>
            <TableHead>
              <TableRow>
                <TableCell>{t("Session")}</TableCell>
                <TableCell>{t("Room")}</TableCell>
                <TableCell>{t("Status")}</TableCell>
                <TableCell>{t("Scheduled start")}</TableCell>
                <TableCell align="right">{t("Tickets")}</TableCell>
                <TableCell align="right">{t("Action")}</TableCell>
              </TableRow>
            </TableHead>
            <TableBody>
              {sessions.map((item) => (
                <TableRow
                  key={item.id}
                  hover
                  selected={item.id === selectedSessionId}
                >
                  <TableCell>
                    <Typography fontWeight={600}>{item.sessionName}</Typography>
                    <Typography variant="caption" color="text.secondary">
                      {t("#")}
                      {item.id}
                    </Typography>
                  </TableCell>
                  <TableCell>{item.roomName}</TableCell>
                  <TableCell>
                    <AdminStatusChip
                      status={item.state}
                      label={translateAdminStatus(item.state, t)}
                      size="small"
                    />
                  </TableCell>
                  <TableCell>
                    {formatDeviceDateTime(item.scheduledStartAt)}
                  </TableCell>
                  <TableCell align="right">{item.ticketCount}</TableCell>
                  <TableCell align="right">
                    <Button
                      size="small"
                      variant={
                        item.id === selectedSessionId ? "contained" : "outlined"
                      }
                      onClick={() => selectSession(item.id)}
                    >
                      {t("View tickets")}
                    </Button>
                  </TableCell>
                </TableRow>
              ))}
              {sessions.length === 0 ? (
                <TableRow>
                  <TableCell colSpan={6} align="center">
                    {t("No sessions match your search.")}
                  </TableCell>
                </TableRow>
              ) : null}
            </TableBody>
          </Table>
        </TableContainer>
        <AdminTablePagination
          component="div"
          dataLoaded={!!sessionsQuery.data}
          count={sessionsQuery.data?.totalElements ?? 0}
          page={sessionPage}
          onPageChange={(_, nextPage) => setSessionPage(nextPage)}
          rowsPerPage={20}
          onRowsPerPageChange={() => undefined}
          rowsPerPageOptions={[20]}
        />
      </Stack> : null}

      {selectedSessionId === null ? (
        <Alert severity="info">
          {t("Select a session to see its tickets.")}
        </Alert>
      ) : (
        <Stack spacing={1.5}>
          <Paper
            variant="outlined"
            sx={{
              p: { xs: 1.75, sm: 2.5 },
              borderRadius: 3,
              background:
                "linear-gradient(135deg, rgba(183, 70, 22, 0.07), rgba(255, 255, 255, 0.98) 60%)",
            }}
          >
            <Stack spacing={{ xs: 1.75, sm: 2.5 }}>
              <Stack
                direction={{ xs: "column", sm: "row" }}
                justifyContent="space-between"
                alignItems={{ xs: "stretch", sm: "center" }}
                spacing={2}
              >
                <Box sx={{ minWidth: 0 }}>
                  <Typography
                    variant="overline"
                    color="text.secondary"
                    sx={{ letterSpacing: 1.1 }}
                  >
                    {t("Session")} {t("#")}
                    {selectedSessionId}
                  </Typography>
                  <Typography
                    variant="h5"
                    fontWeight={700}
                    sx={{ overflowWrap: "anywhere" }}
                  >
                    {selectedSession?.sessionName ?? t("Session")}
                  </Typography>
                  <Typography variant="body2" color="text.secondary">
                    {selectedSession?.roomName ?? t("Loading session details")}
                  </Typography>
                </Box>
                <Stack
                  direction={{ xs: "column", sm: "row" }}
                  alignItems={{ xs: "stretch", sm: "center" }}
                  spacing={1}
                >
                  <Button
                    component={RouterLink}
                    to={`/sessions/${selectedSessionId}`}
                    size="small"
                    variant="outlined"
                    sx={{ flexShrink: 0 }}
                  >
                    {t("Back to session")}
                  </Button>
                  <Paper
                    elevation={0}
                    sx={{
                      px: 2.25,
                      py: 1.5,
                      minWidth: { sm: 190 },
                      borderRadius: 2.5,
                      bgcolor: "primary.main",
                      color: "primary.contrastText",
                    }}
                  >
                    <Typography variant="caption" sx={{ opacity: 0.82 }}>
                      {t("Ticket price")}
                    </Typography>
                    <Typography variant="h5" fontWeight={700}>
                      {selectedSession
                        ? formatCurrency(selectedSession.ticketPrice, selectedSession.currency)
                        : "—"}
                    </Typography>
                  </Paper>
                </Stack>
              </Stack>

              <Box
                sx={{
                  display: "grid",
                  gridTemplateColumns: {
                    xs: "repeat(2, minmax(0, 1fr))",
                    sm: "repeat(4, minmax(0, 1fr))",
                  },
                  gap: { xs: 0.75, sm: 1 },
                }}
              >
                <Box
                  sx={{
                    minWidth: 0,
                    p: { xs: 1, sm: 1.25 },
                    borderRadius: 2,
                    border: 1,
                    borderColor: "divider",
                    bgcolor: "background.paper",
                  }}
                >
                  <Typography variant="caption" color="text.secondary">
                    {t("Status")}
                  </Typography>
                  <Typography variant="body2" fontWeight={600} sx={{ overflowWrap: "anywhere" }}>
                    {selectedSession
                      ? translateAdminStatus(selectedSession.state, t)
                      : "—"}
                  </Typography>
                </Box>
                <Box
                  sx={{
                    minWidth: 0,
                    p: { xs: 1, sm: 1.25 },
                    borderRadius: 2,
                    border: 1,
                    borderColor: "divider",
                    bgcolor: "background.paper",
                  }}
                >
                  <Typography variant="caption" color="text.secondary">
                    {t("Tickets sold")}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {selectedSession?.ticketCount ??
                      ticketsQuery.data?.totalElements ??
                      "—"}
                  </Typography>
                </Box>
                <Box
                  sx={{
                    minWidth: 0,
                    p: { xs: 1, sm: 1.25 },
                    borderRadius: 2,
                    border: 1,
                    borderColor: "divider",
                    bgcolor: "background.paper",
                  }}
                >
                  <Typography variant="caption" color="text.secondary">
                    {t("Capacity")}
                  </Typography>
                  <Typography variant="body2" fontWeight={600}>
                    {selectedSession?.sessionCapacity ?? "—"}
                  </Typography>
                </Box>
                <Box
                  sx={{
                    minWidth: 0,
                    p: { xs: 1, sm: 1.25 },
                    borderRadius: 2,
                    border: 1,
                    borderColor: "divider",
                    bgcolor: "background.paper",
                  }}
                >
                  <Typography variant="caption" color="text.secondary">
                    {t("Scheduled start")}
                  </Typography>
                  <Typography variant="body2" fontWeight={600} sx={{ overflowWrap: "anywhere" }}>
                    {selectedSession
                      ? formatDeviceDateTime(selectedSession.scheduledStartAt)
                      : "—"}
                  </Typography>
                </Box>
              </Box>
            </Stack>
          </Paper>
          <Stack
            component="section"
            aria-label={t("Tickets")}
            direction={{ xs: "column", sm: "row" }}
            justifyContent="space-between"
            alignItems={{ xs: "stretch", sm: "center" }}
            gap={1.5}
            sx={{ minWidth: 0 }}
          >
            <Box sx={{ minWidth: 0 }}>
              <Typography variant="h6">{t("Tickets")}</Typography>
              <Typography variant="body2" color="text.secondary">
                {t("Showing")}{" "}
                {ticketsQuery.data?.totalElements ?? tickets.length}{" "}
                {t("tickets")}
              </Typography>
            </Box>
            <Stack
              direction="row"
              spacing={1}
              alignItems="center"
              sx={{ minWidth: 0, width: { xs: "100%", sm: "auto" } }}
            >
              <TextField
                label={t("Search tickets")}
                placeholder={t("Player name, phone, or ticket number")}
                value={ticketQuery}
                onChange={(event) => {
                  setTicketQuery(event.target.value);
                  setTicketPage(0);
                }}
                size="small"
                sx={{ flex: 1, minWidth: 0, maxWidth: { sm: 420 } }}
              />
              <ListRefreshButton
                refreshing={ticketsQuery.isFetching}
                onRefresh={() => ticketsQuery.refetch()}
              />
            </Stack>
          </Stack>
          {ticketsQuery.isRefetchError ? (
            <ListRefreshError
              retrying={ticketsQuery.isFetching}
              error={ticketsQuery.error}
              onRetry={() => ticketsQuery.refetch()}
            />
          ) : null}
          {ticketsQuery.error && !ticketsQuery.data ? (
            <Alert severity="error">
              {t(
                getUserFacingErrorMessage(ticketsQuery.error) ??
                  "Unable to load session tickets.",
              )}
            </Alert>
          ) : null}
          {ticketsQuery.isFetching ? (
            <Alert severity="info">{t("Updating ticket results...")}</Alert>
          ) : null}
          <TableContainer
            component={Paper}
            variant="outlined"
            sx={{ borderRadius: 2.5 }}
          >
            <Table
              size="small"
              aria-label={t("Tickets for session {{sessionId}}", {
                sessionId: selectedSessionId,
              })}
              sx={{ minWidth: { xs: 700, md: 0 } }}
            >
              <TableHead>
                <TableRow>
                  <TableCell>{t("Ticket number")}</TableCell>
                  <TableCell>{t("Player")}</TableCell>
                  <TableCell>{t("Phone")}</TableCell>
                  <TableCell>{t("Purchased")}</TableCell>
                </TableRow>
              </TableHead>
              <TableBody>
              {tickets.map((ticket) => (
                <TableRow key={ticket.ticketId} hover>
                  <TableCell
                    sx={{
                      color: "primary.dark",
                      fontFamily: "monospace",
                      fontWeight: 600,
                      whiteSpace: "nowrap",
                    }}
                  >
                    {ticket.publicTicketCode}
                  </TableCell>
                  <TableCell sx={{ fontWeight: 600 }}>
                    {canOpenPlayer ? (
                      <Link
                        component={RouterLink}
                        to={`/players/${ticket.playerId}`}
                        underline="hover"
                      >
                        {ticket.playerName}
                      </Link>
                    ) : (
                      ticket.playerName
                    )}
                  </TableCell>
                  <TableCell sx={{ whiteSpace: "nowrap" }}>
                    {ticket.playerPhone ?? t("Not available")}
                  </TableCell>
                  <TableCell sx={{ whiteSpace: "nowrap" }}>
                    {formatDeviceDateTime(ticket.purchasedAt)}
                  </TableCell>
                </TableRow>
              ))}
                {!ticketsQuery.isFetching &&
                !ticketsQuery.error &&
                tickets.length === 0 ? (
                  <TableRow>
                    <TableCell colSpan={4} align="center">
                      {ticketQuery.trim()
                        ? t("No tickets match this session and search.")
                        : t("No tickets have been purchased for this session.")}
                    </TableCell>
                  </TableRow>
                ) : null}
              </TableBody>
            </Table>
          </TableContainer>
          <AdminTablePagination
            component="div"
            dataLoaded={!!ticketsQuery.data}
            count={ticketsQuery.data?.totalElements ?? 0}
            page={ticketPage}
            onPageChange={(_, nextPage) => setTicketPage(nextPage)}
            rowsPerPage={ticketPageSize}
            onRowsPerPageChange={(event) => {
              setTicketPageSize(Number(event.target.value));
              setTicketPage(0);
            }}
            rowsPerPageOptions={[10, 20, 50]}
          />
        </Stack>
      )}
    </Stack>
  );
}
