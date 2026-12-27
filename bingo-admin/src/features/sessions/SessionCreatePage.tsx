import { useTranslation } from "react-i18next";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import type { FormEvent } from "react";
import {
  Alert,
  Box,
  Button,
  Checkbox,
  FormControlLabel,
  Grid,
  MenuItem,
  Paper,
  Stack,
  TextField,
  Typography,
} from "@mui/material";
import { Link as RouterLink, useLocation, useNavigate } from "react-router-dom";
import { createSession, listRooms } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { StatusState } from "../../components/StatusState";
import { ConfirmDialog } from "../../components/ConfirmDialog";
import { EthiopianDatePicker } from "../../components/EthiopianDatePicker";
import {
  ethiopianDateInputToGregorianDate,
  formatEthiopianDateInput,
  currentCalendarPreference,
  formatDateTimeInTimeZone,
  getDeviceTimeZone,
} from "../../utils/ethiopianDateTime";
import { translateAdminStatus, translateAdminValue } from "../../i18n";
import {
  compareDecimalAmounts,
  isDecimalAmountAtLeast,
  isValidMoneyInput,
  minorUnitsToDecimal,
} from "../../utils/moneyFormatting";
import { getDefaultEthiopianScheduleTime, resolveEthiopianScheduleTime } from "./sessionScheduleTime";
import { useIdempotencyKey } from "../common/useIdempotencyKey";
import {
  BingoPatternPreviewDialog,
} from "../rooms/BingoPatternPreviewDialog";
import type { BingoPatternValue } from "../rooms/bingoPatternPreview";

const prizePatterns = [
  "LINE", "TWO_LINES", "FOUR_CORNERS", "POSTAGE_STAMP", "X_SHAPE",
  "T_SHAPE", "L_SHAPE", "OUTER_FRAME", "FULL_HOUSE", "HORIZONTAL_LINE",
  "VERTICAL_LINE", "DIAGONAL_LINES", "LINE_TOUCHING_FREE",
  "LINE_NOT_TOUCHING_FREE", "NON_CROSSING_LINES", "SQUARE", "RECTANGLE",
  "SMALL_X", "SMALL_T", "SMALL_CROSS", "BIG_T", "BIG_Z", "BIG_H",
  "BIG_L", "BIG_U", "HALF_HOUSE", "BIG_O", "CORNER_BALLS",
] as const;
type PrizePattern = BingoPatternValue;

interface PrizeDraft {
  prizeType: PrizePattern;
  amount: string;
}

interface SessionDraft {
  roomId: string;
  sessionName: string;
  scheduledDate: string;
  scheduledTime: string;
  state: string;
  configuredPrizes: PrizeDraft[];
  ticketPrice: string;
  prizePercentage: string;
  currency: string;
  sessionCapacity: string;
  maxTicketsPerPlayer: string;
  ticketSalesCloseOnSessionStart: boolean;
  allowMultipleWinnersPerPrize: boolean;
}

function createInitialDraft(): SessionDraft {
  return {
    roomId: "",
    sessionName: "",
    scheduledDate: "",
    scheduledTime: "",
    state: "OPEN",
    configuredPrizes: [],
    ticketPrice: "",
    prizePercentage: "",
    currency: "",
    sessionCapacity: "",
    maxTicketsPerPlayer: "",
    ticketSalesCloseOnSessionStart: true,
    allowMultipleWinnersPerPrize: false,
  };
}

const initialSessionStates = ["DRAFT", "OPEN"];

function sessionNameForRoom(scheduleRule: string, roomName: string) {
  const cadence = scheduleRule
    .toLowerCase()
    .replace(/(^|_)([a-z])/g, (_match, _separator: string, letter: string) =>
      letter.toUpperCase(),
    );
  const prefix = `${cadence} `;
  return `${prefix}${roomName}`.slice(0, 120).trimEnd();
}

export function SessionCreatePage() {
  const location = useLocation();
  const { t } = useTranslation();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const createKey = useIdempotencyKey("admin-session-create");
  const roomsQuery = useQuery({ queryKey: ["rooms"], queryFn: listRooms });
  const rooms = (roomsQuery.data ?? []).filter((room) => room.active);
  const calendarPreference = currentCalendarPreference();
  const deviceTimeZone = getDeviceTimeZone();
  const [draft, setDraft] = useState<SessionDraft>(createInitialDraft);
  const [discardOpen, setDiscardOpen] = useState(false);
  const [patternPreview, setPatternPreview] =
    useState<BingoPatternValue | null>(null);
  const selectedRoom = rooms.find((room) => room.id === Number(draft.roomId));
  const scheduleTime = selectedRoom
    ? resolveEthiopianScheduleTime(draft.scheduledDate, draft.scheduledTime, deviceTimeZone)
    : { instant: null, error: null };
  const roomScheduleTime = selectedRoom && scheduleTime.instant
    ? formatDateTimeInTimeZone(scheduleTime.instant, selectedRoom.timezone)
    : selectedRoom?.timezone;
  const scheduleTimeContext = selectedRoom
    ? `${t("Device local time")} (${deviceTimeZone}) · ${t("Room local time")}: ${roomScheduleTime}`
    : t("Choose a room to set its local time zone.");

  const createMutation = useMutation({
    mutationFn: (body: SessionDraft) => {
      const room = rooms.find((candidate) => candidate.id === Number(body.roomId));
      if (!room) throw new Error("Choose an active room before creating a session.");
      const resolvedStart = resolveEthiopianScheduleTime(body.scheduledDate, body.scheduledTime, deviceTimeZone);
      if (!resolvedStart.instant) throw new Error(resolvedStart.error);
      const payload = {
        sessionName: body.sessionName,
        scheduledStartAt: resolvedStart.instant.toISOString(),
        state: body.state,
        ticketPrice: body.ticketPrice || undefined,
        prizePercentage: body.prizePercentage,
        currency: body.currency.trim() || undefined,
        sessionCapacity: body.sessionCapacity ? Number(body.sessionCapacity) : undefined,
        maxTicketsPerPlayer: body.maxTicketsPerPlayer ? Number(body.maxTicketsPerPlayer) : undefined,
        ticketSalesCloseOnSessionStart: body.ticketSalesCloseOnSessionStart,
        allowMultipleWinnersPerPrize: body.allowMultipleWinnersPerPrize,
        configuredPatterns: body.configuredPrizes.map((prize) => prize.prizeType),
        configuredPrizes: body.configuredPrizes.map((prize) => ({
          prizeType: prize.prizeType,
          amount: prize.amount,
          settlementPath: "PLAYER_WALLET",
        })),
      };
      return createSession(Number(body.roomId), payload,
        createKey.getKey(JSON.stringify({ roomId: body.roomId, payload })));
    },
    onSuccess: async (session) => {
      createKey.resetKey();
      await queryClient.invalidateQueries({ queryKey: ["sessions"] });
      await queryClient.invalidateQueries({ queryKey: ["dashboard"] });
      navigate(`/sessions/${session.id}${location.search}`);
    },
  });

  const minimumPrizeAmount = selectedRoom
    ? minorUnitsToDecimal(selectedRoom.sessionCapacity)
    : null;
  const ticketPriceComparison = compareDecimalAmounts(draft.ticketPrice, "0.01");
  const prizePercentageLowerComparison = compareDecimalAmounts(draft.prizePercentage, "0");
  const prizePercentageUpperComparison = compareDecimalAmounts(draft.prizePercentage, "100");
  const isDraftValid = Boolean(
    selectedRoom
    && draft.sessionName.trim()
    && draft.sessionName.trim().length <= 120
    && draft.scheduledDate
    && draft.scheduledTime
    && (!draft.ticketPrice || isValidMoneyInput(draft.ticketPrice) && ticketPriceComparison !== null && ticketPriceComparison >= 0)
    && isValidMoneyInput(draft.prizePercentage)
    && prizePercentageLowerComparison !== null
    && prizePercentageUpperComparison !== null
    && prizePercentageLowerComparison >= 0
    && prizePercentageUpperComparison <= 0
    && (!draft.currency.trim() || /^[A-Z]{3}$/.test(draft.currency.trim()))
    && (!draft.sessionCapacity || (/^\d+$/.test(draft.sessionCapacity) && Number(draft.sessionCapacity) > 0 && Number(draft.sessionCapacity) <= selectedRoom.sessionCapacity))
    && (!draft.maxTicketsPerPlayer || (/^\d+$/.test(draft.maxTicketsPerPlayer) && Number(draft.maxTicketsPerPlayer) > 0))
    && draft.configuredPrizes.length === 1
    && new Set(draft.configuredPrizes.map((prize) => prize.prizeType)).size ===
      draft.configuredPrizes.length
    && draft.configuredPrizes.every(
      (prize) =>
        isValidMoneyInput(prize.amount) &&
        minimumPrizeAmount !== null &&
        isDecimalAmountAtLeast(
          prize.amount,
          minorUnitsToDecimal(BigInt(draft.sessionCapacity || selectedRoom.sessionCapacity)),
        ),
    )
    && scheduleTime.instant
    && initialSessionStates.includes(draft.state),
  );
  const hasUnsavedChanges = Boolean(draft.roomId || draft.sessionName.trim() || draft.scheduledDate || draft.scheduledTime || draft.state !== "OPEN");

  function cancelCreation() {
    if (hasUnsavedChanges) setDiscardOpen(true);
    else navigate(`/sessions${location.search}`);
  }

  function updateDraft(next: Partial<SessionDraft>) {
    setDraft((current) => ({ ...current, ...next }));
    if (createMutation.error) createMutation.reset();
  }

  function updatePrize(index: number, next: Partial<PrizeDraft>) {
    updateDraft({
      ...(next.prizeType
        ? {
            sessionName: sessionNameForRoom(
              selectedRoom?.scheduleRule ?? "",
              translateAdminValue(next.prizeType, t),
            ),
          }
        : {}),
      configuredPrizes: draft.configuredPrizes.map((prize, prizeIndex) =>
        prizeIndex === index ? { ...prize, ...next } : prize,
      ),
    });
  }

  function handleSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (isDraftValid && !createMutation.isPending) {
      createMutation.mutate(draft);
    }
  }

  if (roomsQuery.isLoading) {
    return <StatusState title={t("Loading rooms")} loading message={t("Fetching room catalog")} />;
  }

  if (roomsQuery.error) {
    return (
      <StatusState
        title={t("Unable to load rooms")}
        message={t(getUserFacingErrorMessage(roomsQuery.error) ?? "Something went wrong. Please try again.")}
        actionLabel={t("Retry")}
        onAction={() => roomsQuery.refetch()}
      />
    );
  }

  return (
    <Stack spacing={2}>
      <Paper variant="outlined" sx={{ borderRadius: 3, overflow: "hidden" }}>
        <Box sx={{ display: "flex", alignItems: "center", justifyContent: "space-between", gap: 2, flexWrap: "wrap", px: { xs: 2, md: 3 }, py: 2, borderBottom: "1px solid", borderColor: "divider", bgcolor: "grey.50" }}>
          <Typography variant="h5">{t("Session details")}</Typography>
          <Button onClick={cancelCreation} variant="outlined">
            {t("Back to sessions")}
          </Button>
        </Box>
        <Box
          component="form"
          onSubmit={handleSubmit}
          sx={{
            maxWidth: 1180,
            mx: 0,
            px: { xs: 2, md: 3 },
            py: { xs: 2, md: 2.5 },
          }}
        >
          <Stack spacing={2}>
            {createMutation.error ? (
              <Alert severity="error">
                {t(getUserFacingErrorMessage(createMutation.error) ?? "Something went wrong. Please try again.")}
              </Alert>
            ) : null}
            {rooms.length === 0 ? (
              <Alert
                severity="info"
                action={
                  <Button component={RouterLink} to={roomsQuery.data?.length ? "/rooms" : "/rooms/new"} color="inherit" size="small">
                    {t(roomsQuery.data?.length ? "Manage rooms" : "Create room")}
                  </Button>
                }
              >
                {t(roomsQuery.data?.length
                  ? "No active rooms are available. Activate a room before scheduling a session."
                  : "No rooms are available. Create a room before scheduling a session.")}
              </Alert>
            ) : null}

            <Grid container spacing={1.5}>
              <Grid item xs={12} md={selectedRoom ? 4 : 12}>
                <TextField
                  select
                  label={t("Room")}
                  value={draft.roomId}
                  onChange={(event) => {
                    const roomId = event.target.value;
                    const room = rooms.find((candidate) => candidate.id === Number(roomId));
                    const defaults = room
                      ? getDefaultEthiopianScheduleTime(deviceTimeZone)
                      : { scheduledDate: "", scheduledTime: "" };
                    updateDraft({
                      roomId,
                      sessionName: room
                        ? sessionNameForRoom(room.scheduleRule, room.name)
                        : "",
                      ticketPrice: room ? String(room.ticketPrice) : "",
                      prizePercentage: room ? String(room.prizePercentage) : "",
                      currency: "",
                      sessionCapacity: room ? String(room.sessionCapacity) : "",
                      maxTicketsPerPlayer: room
                        ? String(room.maxTicketsPerPlayer)
                        : "",
                      ticketSalesCloseOnSessionStart: true,
                      configuredPrizes: room
                        ? room.configuredPrizes
                            .filter((prize) =>
                              prizePatterns.includes(
                                prize.prizeType as PrizePattern,
                              ),
                            )
                            .slice(0, 1)
                            .map((prize) => ({
                              prizeType: prize.prizeType as PrizePattern,
                              amount: String(prize.amount),
                            }))
                        : [],
                      scheduledDate:
                        draft.scheduledDate || defaults.scheduledDate,
                      scheduledTime:
                        draft.scheduledTime || defaults.scheduledTime,
                    });
                  }}
                  fullWidth
                  required
                >
                  {rooms.map((room) => (
                    <MenuItem value={room.id} key={room.id}>
                      {room.name}
                    </MenuItem>
                  ))}
                </TextField>
              </Grid>
              <Grid item xs={12} md={selectedRoom ? 4 : 12}>
                <TextField
                  label={t("Session name")}
                  value={draft.sessionName}
                  onChange={(event) => updateDraft({ sessionName: event.target.value })}
                  fullWidth
                  required
                  inputProps={{ maxLength: 120 }}
                  error={draft.sessionName.trim().length > 120}
                  helperText={
                    draft.sessionName.trim().length > 120
                      ? t("Session name must be 120 characters or fewer.")
                      : undefined
                  }
                />
              </Grid>
              {selectedRoom ? (
                <>
                  <Grid item xs={12}>
                    <Paper
                      component="section"
                      aria-labelledby="session-prize-calculation-heading"
                      variant="outlined"
                      sx={{ p: { xs: 1.5, md: 2 }, borderRadius: 2 }}
                    >
                      <Stack spacing={1.5}>
                      <Box>
                        <Typography
                          id="session-prize-calculation-heading"
                          variant="h6"
                        >
                          {t("Prize calculation")}
                        </Typography>
                        <Typography variant="body2" color="text.secondary">
                          {t(
                            "The prize amount is based on the ticket price, session capacity, and prize percentage.",
                          )}
                        </Typography>
                      </Box>
                      <Grid container spacing={1.5}>
                        <Grid item xs={12} md={3}>
                          <TextField
                            label={`${t("Ticket price")} (${draft.currency.trim() || selectedRoom.currency})`}
                            type="text"
                            value={draft.ticketPrice}
                            onChange={(event) =>
                              updateDraft({ ticketPrice: event.target.value })
                            }
                            inputProps={{ inputMode: "decimal" }}
                            fullWidth
                            helperText={t(
                              "Inherited from the room and editable for this session.",
                            )}
                          />
                        </Grid>
                        <Grid item xs={12} md={3}>
                          <TextField
                            label={t("Session capacity override")}
                            type="number"
                            value={draft.sessionCapacity}
                            placeholder={String(selectedRoom.sessionCapacity)}
                            onChange={(event) =>
                              updateDraft({ sessionCapacity: event.target.value })
                            }
                            inputProps={{
                              min: 1,
                              max: selectedRoom.sessionCapacity,
                              step: 1,
                            }}
                            fullWidth
                            helperText={t(
                              "Cannot exceed the room capacity: {{value}}",
                              { value: selectedRoom.sessionCapacity },
                            )}
                          />
                        </Grid>
                        <Grid item xs={12} md={3}>
                          <TextField
                            label={t("Prize percentage (%)")}
                            type="number"
                            value={draft.prizePercentage}
                            onChange={(event) =>
                              updateDraft({ prizePercentage: event.target.value })
                            }
                            inputProps={{ inputMode: "decimal" }}
                            fullWidth
                            helperText={t(
                              "Inherited from the room and editable for this session.",
                            )}
                          />
                        </Grid>
                        <Grid item xs={12} md={3}>
                          <TextField
                            label={t("Currency override")}
                            value={draft.currency}
                            placeholder={selectedRoom.currency}
                            onChange={(event) =>
                              updateDraft({
                                currency: event.target.value.toUpperCase(),
                              })
                            }
                            inputProps={{ maxLength: 3 }}
                            fullWidth
                            helperText={t("Leave blank to use the room currency.")}
                          />
                        </Grid>
                      </Grid>
                      <Stack spacing={1}>
                        <Box>
                          <Typography variant="subtitle1">
                            {t("Session prizes")}
                          </Typography>
                          <Typography variant="body2" color="text.secondary">
                            {t(
                              "Prizes are copied from the room and can be edited for this session.",
                            )}
                          </Typography>
                        </Box>
                        {draft.configuredPrizes.map((prize, index) => (
                          <Paper
                            key={`${prize.prizeType}-${index}`}
                            variant="outlined"
                            sx={{ p: 1 }}
                          >
                            <Grid container spacing={1} alignItems="center">
                              <Grid item xs={12} sm={6}>
                                <Stack spacing={0.75}>
                                  <TextField
                                    select
                                    label={t("Pattern")}
                                    value={prize.prizeType}
                                    onChange={(event) =>
                                      updatePrize(index, {
                                        prizeType: event.target
                                          .value as PrizePattern,
                                      })
                                    }
                                    fullWidth
                                  >
                                    {prizePatterns.map((pattern) => (
                                      <MenuItem
                                        key={pattern}
                                        value={pattern}
                                        disabled={draft.configuredPrizes.some(
                                          (other, otherIndex) =>
                                            otherIndex !== index &&
                                            other.prizeType === pattern,
                                        )}
                                      >
                                        {translateAdminValue(pattern, t)}
                                      </MenuItem>
                                    ))}
                                  </TextField>
                                  <Button
                                    size="small"
                                    sx={{ alignSelf: "flex-start" }}
                                    onClick={() =>
                                      setPatternPreview(prize.prizeType)
                                    }
                                  >
                                    {t("Preview pattern")}
                                  </Button>
                                </Stack>
                              </Grid>
                              <Grid item xs={12} sm={6}>
                                <TextField
                                  label={`${t("Prize amount")} (${selectedRoom.currency})`}
                                  type="text"
                                  value={prize.amount}
                                  onChange={(event) =>
                                    updatePrize(index, {
                                      amount: event.target.value,
                                    })
                                  }
                                  inputProps={{
                                    inputMode: "decimal",
                                  }}
                                  error={
                                    !isDecimalAmountAtLeast(
                                      prize.amount,
                                      minimumPrizeAmount ?? "0",
                                    )
                                  }
                                  helperText={t("Minimum {{amount}} {{currency}}", {
                                    amount: minimumPrizeAmount,
                                    currency: selectedRoom.currency,
                                  })}
                                  fullWidth
                                />
                              </Grid>
                            </Grid>
                          </Paper>
                        ))}
                      </Stack>
                      </Stack>
                    </Paper>
                  </Grid>
                  <Grid item xs={12} md={4}>
                    <TextField
                      label={t("Maximum tickets per player override")}
                      type="number"
                      value={draft.maxTicketsPerPlayer}
                      placeholder={String(selectedRoom.maxTicketsPerPlayer)}
                      onChange={(event) =>
                        updateDraft({
                          maxTicketsPerPlayer: event.target.value,
                        })
                      }
                      inputProps={{ min: 1, step: 1 }}
                      fullWidth
                    />
                  </Grid>
                  <Grid item xs={12} md={6}>
                    <FormControlLabel
                      control={
                        <Checkbox
                          checked={draft.allowMultipleWinnersPerPrize}
                          onChange={(event) =>
                            updateDraft({
                              allowMultipleWinnersPerPrize: event.target.checked,
                            })
                          }
                        />
                      }
                      label={t("Allow multiple winners per prize")}
                    />
                  </Grid>
                </>
              ) : null}
              <Grid item xs={12} md={4}>
                {calendarPreference === "ETHIOPIAN" ? (
                  <EthiopianDatePicker
                    label={t("Ethiopian calendar date")}
                    value={draft.scheduledDate}
                    onChange={(scheduledDate) => updateDraft({ scheduledDate })}
                    required
                    error={Boolean(selectedRoom && draft.scheduledDate && scheduleTime.error)}
                    helperText={selectedRoom
                      ? scheduleTime.error
                        ? t(scheduleTime.error)
                        : scheduleTimeContext
                      : scheduleTimeContext}
                  />
                ) : (
                  <TextField
                    label={t("Gregorian calendar date")}
                    type="date"
                    value={ethiopianDateInputToGregorianDate(draft.scheduledDate) ?? ""}
                    onChange={(event) => updateDraft({ scheduledDate: event.target.value ? formatEthiopianDateInput(`${event.target.value}T12:00:00Z`) : "" })}
                    fullWidth
                    required
                    error={Boolean(selectedRoom && draft.scheduledDate && scheduleTime.error)}
                    helperText={selectedRoom
                      ? scheduleTime.error
                        ? t(scheduleTime.error)
                        : scheduleTimeContext
                      : scheduleTimeContext}
                    slotProps={{ inputLabel: { shrink: true } }}
                  />
                )}
              </Grid>
              <Grid item xs={12} md={4}>
                <TextField
                  label={t("Scheduled time")}
                  type="time"
                  value={draft.scheduledTime}
                  onChange={(event) => updateDraft({ scheduledTime: event.target.value })}
                  fullWidth
                  required
                  error={Boolean(selectedRoom && draft.scheduledTime && scheduleTime.error)}
                  helperText={scheduleTimeContext}
                  slotProps={{ inputLabel: { shrink: true } }}
                />
              </Grid>
              <Grid item xs={12} md={4}>
                <TextField
                  select
                  label={t("Initial state")}
                  value={draft.state}
                  onChange={(event) => updateDraft({ state: event.target.value })}
                  fullWidth
                  required
                >
                  {initialSessionStates.map((state) => (
                    <MenuItem key={state} value={state}>
                      {translateAdminStatus(state, t)}
                    </MenuItem>
                  ))}
                </TextField>
              </Grid>
            </Grid>

            <Stack direction="row" spacing={1} justifyContent="flex-end">
              <Button onClick={cancelCreation}>
                {t("Cancel")}
              </Button>
              <Button type="submit" variant="contained" disabled={!isDraftValid || createMutation.isPending}>
                {createMutation.isPending ? t("Creating…") : t("Create session")}
              </Button>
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
      <ConfirmDialog
        open={discardOpen}
        title={t("Discard unsaved changes?")}
        description={t("Your changes have not been saved. Discard them?")}
        confirmLabel={t("Discard")}
        cancelLabel={t("Keep editing")}
        destructive
        onCancel={() => setDiscardOpen(false)}
        onConfirm={() => navigate(`/sessions${location.search}`)}
      />
    </Stack>
  );
}
