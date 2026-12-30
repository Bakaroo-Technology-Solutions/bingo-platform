import { useEffect, useMemo, useState } from "react";
import type { FormEvent } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useTranslation } from "react-i18next";
import { Alert, Box, Button, Checkbox, FormControlLabel, Grid, MenuItem, Paper, Stack, TextField, Typography } from "@mui/material";
import { Link as RouterLink, useLocation, useNavigate, useParams } from "react-router-dom";
import { listRooms, sessionDetail, updateSession, updateSessionState } from "../../api/admin";
import type { BingoPatternConfig } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { StatusState } from "../../components/StatusState";
import { EthiopianDatePicker } from "../../components/EthiopianDatePicker";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import { currentCalendarPreference, ethiopianDateInputToGregorianDate, formatDateTimeInTimeZone, formatEthiopianDateInput, getDeviceTimeZone } from "../../utils/ethiopianDateTime";
import {
  compareDecimalAmounts,
  isDecimalAmountAtLeast,
  isValidMoneyInput,
  minorUnitsToDecimal,
} from "../../utils/moneyFormatting";
import { formatDateTimeLocal, resolveScheduleTime } from "./sessionScheduleTime";
import { canCancelSession, sessionCancellationResult } from "./sessionCancellation";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import {
  BingoPatternPreviewDialog,
} from "../rooms/BingoPatternPreviewDialog";
import { isBingoPatternValue, type BingoPatternValue } from "../rooms/bingoPatternPreview";

const patterns = ["LINE", "TWO_LINES", "FOUR_CORNERS", "POSTAGE_STAMP", "X_SHAPE", "T_SHAPE", "L_SHAPE", "OUTER_FRAME", "FULL_HOUSE", "HORIZONTAL_LINE", "VERTICAL_LINE", "DIAGONAL_LINES", "LINE_TOUCHING_FREE", "LINE_NOT_TOUCHING_FREE", "NON_CROSSING_LINES", "SQUARE", "RECTANGLE", "SMALL_X", "SMALL_T", "SMALL_CROSS", "BIG_T", "BIG_Z", "BIG_H", "BIG_L", "BIG_U", "HALF_HOUSE", "BIG_O", "CORNER_BALLS"];
type PrizeDraft = Omit<BingoPatternConfig, "amount" | "settlementPath"> & {
  amount: string;
};

export function SessionEditPage() {
  const { t } = useTranslation();
  const { sessionId } = useParams();
  const id = Number(sessionId);
  const location = useLocation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const saveKey = useIdempotencyKey(`admin-session-edit:${id}`);
  const cancelKey = useIdempotencyKey(`admin-session-cancel:${id}`);
  const deviceTimeZone = getDeviceTimeZone();
  const sessionQuery = useQuery({ queryKey: ["session", id], queryFn: () => sessionDetail(id), enabled: Number.isFinite(id) });
  const roomsQuery = useQuery({ queryKey: ["rooms"], queryFn: listRooms });
  const session = sessionQuery.data;
  const room = roomsQuery.data?.find((item) => item.id === session?.roomId);
  const [name, setName] = useState("");
  const [date, setDate] = useState("");
  const [time, setTime] = useState("");
  const [state, setState] = useState("DRAFT");
  const [ticketPrice, setTicketPrice] = useState("");
  const [prizePercentage, setPrizePercentage] = useState("");
  const [currency, setCurrency] = useState("");
  const [sessionCapacity, setSessionCapacity] = useState("");
  const [maxTicketsPerPlayer, setMaxTicketsPerPlayer] = useState("");
  const [allowMultipleWinnersPerPrize, setAllowMultipleWinnersPerPrize] = useState(true);
  const [prizes, setPrizes] = useState<PrizeDraft[]>([]);
  const [patternPreview, setPatternPreview] =
    useState<BingoPatternValue | null>(null);
  const [cancelOpen, setCancelOpen] = useState(false);
  const [cancelError, setCancelError] = useState<string | null>(null);
  const [formError, setFormError] = useState<string | null>(null);

  useEffect(() => {
    if (!session || !room) return;
    const local = formatDateTimeLocal(new Date(session.scheduledStartAt), deviceTimeZone);
    setName(session.sessionName);
    setDate(currentCalendarPreference() === "ETHIOPIAN"
      ? formatEthiopianDateInput(`${local.slice(0, 10)}T12:00:00Z`)
      : local.slice(0, 10));
    setTime(local.slice(11, 16));
    setState(session.state);
    setTicketPrice(String(session.ticketPrice));
    setPrizePercentage(String(session.prizePercentage));
    setCurrency(session.currency);
    setSessionCapacity(String(session.sessionCapacity));
    setMaxTicketsPerPlayer(String(session.maxTicketsPerPlayer));
    setAllowMultipleWinnersPerPrize(session.allowMultipleWinnersPerPrize);
    setPrizes((session.configuredPrizes ?? []).map((prize) => ({
      ...prize,
      amount: String(prize.amount),
    })));
  }, [session, room, deviceTimeZone]);

  const start = useMemo(() => {
    if (!room || !date || !time) return null;
    const gregorian = currentCalendarPreference() === "ETHIOPIAN" ? ethiopianDateInputToGregorianDate(date) : date;
    return gregorian ? resolveScheduleTime(`${gregorian}T${time}`, deviceTimeZone) : null;
  }, [room, date, time, deviceTimeZone]);
  const roomScheduleTime = start?.instant && room
    ? formatDateTimeInTimeZone(start.instant, room.timezone)
    : room?.timezone;
  const scheduleTimeContext = room
    ? `${t("Device local time")} (${deviceTimeZone}) · ${t("Room local time")}: ${roomScheduleTime ?? room.timezone}`
    : t("Choose a room to set its local time zone.");
  const ticketPriceComparison = compareDecimalAmounts(ticketPrice, "0.01");
  const prizePercentageLowerComparison = compareDecimalAmounts(prizePercentage, "0");
  const prizePercentageUpperComparison = compareDecimalAmounts(prizePercentage, "100");
  const minimumPrizeAmount = /^\d+$/.test(sessionCapacity)
    ? minorUnitsToDecimal(BigInt(sessionCapacity))
    : "0";
  const valid = Boolean(session && room && name.trim() && name.trim().length <= 120 && start?.instant
    && isValidMoneyInput(ticketPrice)
    && ticketPriceComparison !== null && ticketPriceComparison >= 0
    && isValidMoneyInput(prizePercentage)
    && prizePercentageLowerComparison !== null && prizePercentageLowerComparison >= 0
    && prizePercentageUpperComparison !== null && prizePercentageUpperComparison <= 0
    && /^[A-Z]{3}$/.test(currency.trim())
    && /^\d+$/.test(sessionCapacity) && Number(sessionCapacity) > 0
    && /^\d+$/.test(maxTicketsPerPlayer) && Number(maxTicketsPerPlayer) > 0
    && prizes.length > 0 && new Set(prizes.map((prize) => prize.prizeType)).size === prizes.length
    && prizes.every((prize) => isValidMoneyInput(prize.amount) &&
      isDecimalAmountAtLeast(prize.amount, minimumPrizeAmount)));

  const saveMutation = useMutation({
    mutationFn: () => {
      const payload = {
      version: session!.version,
      sessionName: name.trim(),
      scheduledStartAt: start!.instant!.toISOString(),
      state,
      configuredPatterns: prizes.map((prize) => prize.prizeType),
      configuredPrizes: prizes.map((prize) => ({
        prizeType: prize.prizeType,
        amount: prize.amount,
        settlementPath: "PLAYER_WALLET",
      })),
      ticketPrice,
      prizePercentage,
      currency: currency.trim().toUpperCase(),
      sessionCapacity: Number(sessionCapacity),
      maxTicketsPerPlayer: Number(maxTicketsPerPlayer),
      ticketSalesCloseOnSessionStart: true,
      allowMultipleWinnersPerPrize,
      };
      return updateSession(id, payload, saveKey.getKey(JSON.stringify(payload)));
    },
    onSuccess: async () => {
      saveKey.resetKey();
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: ["session", id] }),
        queryClient.invalidateQueries({ queryKey: ["sessions"] }),
        queryClient.invalidateQueries({ queryKey: ["dashboard"] }),
      ]);
      navigate(`/sessions/${id}${location.search}`);
    },
  });
  const cancelMutation = useMutation({
    mutationFn: () => {
      const version = session?.version ?? -1;
      return updateSessionState(id, "CANCELLED", version,
        cancelKey.getKey(JSON.stringify({ sessionId: id, state: "CANCELLED", version })));
    },
    onSuccess: async () => {
      cancelKey.resetKey();
      await Promise.all([queryClient.invalidateQueries({ queryKey: ["sessions"] }), queryClient.invalidateQueries({ queryKey: ["session", id] })]);
      navigate(`/sessions${location.search}`);
    },
    onError: (error) => setCancelError(getUserFacingErrorMessage(error) ?? "Unable to cancel this session."),
  });

  if (sessionQuery.isLoading || roomsQuery.isLoading) return <StatusState title={t("Loading session")} loading message={t("Fetching session details")} />;
  if (sessionQuery.error || roomsQuery.error || !session || !room) return <StatusState title={t("Unable to load session")} message={t(getUserFacingErrorMessage(sessionQuery.error ?? roomsQuery.error) ?? "Session details could not be loaded.")} actionLabel={t("Back to sessions")} onAction={() => navigate(`/sessions${location.search}`)} />;
  if (session.state !== "DRAFT" && session.state !== "OPEN") return <StatusState title={t("Session cannot be edited")} message={t("Only draft or open sessions can be edited.")} actionLabel={t("Back to sessions")} onAction={() => navigate(`/sessions${location.search}`)} />;

  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!valid || saveMutation.isPending) return;
    setFormError(null);
    saveMutation.mutate();
  }
  function changePrize(index: number, changes: Partial<PrizeDraft>) {
    setPrizes((current) => current.map((prize, i) => i === index ? { ...prize, ...changes } : prize));
  }

  return <Stack spacing={3}>
    <Box display="flex" justifyContent="space-between" alignItems="center" gap={2} flexWrap="wrap">
      <Typography variant="h4">{t("Edit session")}</Typography>
      <Button component={RouterLink} to={`/sessions${location.search}`} variant="outlined">{t("Back to sessions")}</Button>
    </Box>
    <Paper variant="outlined" sx={{ p: { xs: 2, md: 3 }, borderRadius: 3 }}>
      <Box component="form" onSubmit={submit}>
        <Stack spacing={3}>
          {saveMutation.error || formError ? <Alert severity="error">{t(formError ?? getUserFacingErrorMessage(saveMutation.error) ?? "Something went wrong. Please try again.")}</Alert> : null}
          <Typography variant="body2" color="text.secondary">{t("Room")}: {session.roomName} · {t("Status")}: {translateAdminStatus(session.state, t)}</Typography>
          <Grid container spacing={2}>
            <Grid item xs={12} md={6}><TextField label={t("Session name")} value={name} onChange={(event) => setName(event.target.value)} fullWidth required inputProps={{ maxLength: 120 }} /></Grid>
            <Grid item xs={12} md={6}><TextField select label={t("Status")} value={state} onChange={(event) => setState(event.target.value)} fullWidth>
              {(session.state === "DRAFT" ? ["DRAFT", "OPEN"] : ["OPEN"]).map((value) => <MenuItem key={value} value={value}>{translateAdminStatus(value, t)}</MenuItem>)}
            </TextField></Grid>
            <Grid item xs={12} md={6}>{currentCalendarPreference() === "ETHIOPIAN"
              ? <EthiopianDatePicker label={t("Ethiopian calendar date")} value={date} onChange={setDate} required helperText={scheduleTimeContext} />
              : <TextField label={t("Gregorian calendar date")} type="date" value={date} onChange={(event) => setDate(event.target.value)} fullWidth required helperText={scheduleTimeContext} slotProps={{ inputLabel: { shrink: true } }} />}</Grid>
            <Grid item xs={12} md={6}><TextField label={t("Scheduled time")} type="time" value={time} onChange={(event) => setTime(event.target.value)} fullWidth required slotProps={{ inputLabel: { shrink: true } }} helperText={scheduleTimeContext} /></Grid>
            <Grid item xs={12} md={3}><TextField label={t("Ticket price")} type="text" value={ticketPrice} onChange={(event) => setTicketPrice(event.target.value)} inputProps={{ inputMode: "decimal" }} fullWidth required /></Grid>
            <Grid item xs={12} md={3}><TextField label={t("Prize percentage (%)")} type="text" value={prizePercentage} onChange={(event) => setPrizePercentage(event.target.value)} inputProps={{ inputMode: "decimal" }} fullWidth required /></Grid>
            <Grid item xs={12} md={3}><TextField label={t("Currency")} value={currency} onChange={(event) => setCurrency(event.target.value.toUpperCase())} inputProps={{ maxLength: 3 }} fullWidth required /></Grid>
            <Grid item xs={12} md={3}><TextField label={t("Session capacity")} type="number" value={sessionCapacity} onChange={(event) => setSessionCapacity(event.target.value)} inputProps={{ min: 1, step: 1 }} fullWidth required /></Grid>
            <Grid item xs={12} md={3}><TextField label={t("Maximum tickets per player")} type="number" value={maxTicketsPerPlayer} onChange={(event) => setMaxTicketsPerPlayer(event.target.value)} inputProps={{ min: 1, step: 1 }} fullWidth required /></Grid>
            <Grid item xs={12} md={6}><FormControlLabel control={<Checkbox checked={allowMultipleWinnersPerPrize} onChange={(event) => setAllowMultipleWinnersPerPrize(event.target.checked)} />} label={t("Allow multiple winners per prize")} /></Grid>
          </Grid>
          {start && !start.instant ? <Alert severity="error">{t(start.error)}</Alert> : null}
          <Stack spacing={1.5}>
            <Typography variant="h6">{t("Session prizes")}</Typography>
            {prizes.map((prize, index) => <Grid container spacing={1.5} key={`${prize.prizeType}-${index}`}>
              <Grid item xs={12} sm={4}>
                <Stack spacing={0.75}>
                  <TextField select label={t("Pattern")} value={prize.prizeType} fullWidth onChange={(event) => changePrize(index, { prizeType: event.target.value })}>
                    {patterns.map((pattern) => <MenuItem key={pattern} value={pattern} disabled={prizes.some((item, other) => other !== index && item.prizeType === pattern)}>{translateAdminValue(pattern, t)}</MenuItem>)}
                  </TextField>
                  {isBingoPatternValue(prize.prizeType) ? (
                    <Button
                      size="small"
                      sx={{ alignSelf: "flex-start" }}
                      onClick={() => {
                        if (isBingoPatternValue(prize.prizeType)) {
                          setPatternPreview(prize.prizeType);
                        }
                      }}
                    >
                      {t("Preview pattern")}
                    </Button>
                  ) : null}
                </Stack>
              </Grid>
              <Grid item xs={12} sm={4}><TextField label={`${t("Prize amount")} (${session.currency})`} type="text" value={prize.amount} inputProps={{ inputMode: "decimal" }} onChange={(event) => changePrize(index, { amount: event.target.value })} fullWidth /></Grid>
            </Grid>)}
          </Stack>
          <Stack direction="row" spacing={1} justifyContent="space-between" flexWrap="wrap">
            <Button color="error" variant="outlined" disabled={!canCancelSession(session)} onClick={() => { setCancelError(null); setCancelOpen(true); }}>{t("Cancel session")}</Button>
            {!canCancelSession(session) ? <Typography variant="caption" color="text.secondary">{t(sessionCancellationResult(session).reason ?? "SESSION_STATE_NOT_CANCELLABLE")}</Typography> : null}
            <Stack direction="row" spacing={1}><Button onClick={() => navigate(`/sessions${location.search}`)}>{t("Discard")}</Button><Button type="submit" variant="contained" disabled={!valid || saveMutation.isPending}>{saveMutation.isPending ? t("Saving…") : t("Save changes")}</Button></Stack>
          </Stack>
        </Stack>
      </Box>
    </Paper>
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
    <ConfirmDialog open={cancelOpen} title={t("Cancel session?")} description={t("The session will be cancelled. Any eligible ticket refunds will be processed.")} confirmLabel={t("Cancel session")} cancelLabel={t("Keep session")} destructive confirming={cancelMutation.isPending} error={cancelError ?? undefined} onCancel={() => setCancelOpen(false)} onConfirm={() => cancelMutation.mutate()} />
  </Stack>;
}
