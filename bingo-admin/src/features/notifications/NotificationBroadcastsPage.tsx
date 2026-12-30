import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Card, CardContent, FormControlLabel, Stack, Switch, TextField, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { createPlayerAnnouncement, deletePlayerAnnouncement, playerAnnouncements, updatePlayerAnnouncement, type PlayerAnnouncementRequest, type PlayerAnnouncementResponse } from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { StatusState } from "../../components/StatusState";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";

const emptyBroadcast: PlayerAnnouncementRequest = {
  titleEn: "",
  titleAm: "",
  bodyEn: "",
  bodyAm: "",
  imageUrl: "",
  published: false,
  showInCarousel: false,
  displayOrder: 0,
};

export function NotificationBroadcastsPage() {
  const { t } = useTranslation();
  const session = useSession();
  const client = useQueryClient();
  const canManageBroadcasts = hasPermission(session?.user, "NOTIFICATION_BROADCAST_MANAGE")
    || hasPermission(session?.user, "ADMIN_PLAYER_APP_MANAGE");
  const [form, setForm] = useState<PlayerAnnouncementRequest>(emptyBroadcast);
  const [editing, setEditing] = useState<PlayerAnnouncementResponse | null>(null);
  const messages = useQuery({
    queryKey: ["player-app-messages"],
    queryFn: playerAnnouncements,
    enabled: canManageBroadcasts,
  });
  const save = useMutation({
    mutationFn: () => editing
      ? updatePlayerAnnouncement(editing.id, form)
      : createPlayerAnnouncement(form),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ["player-app-messages"] });
      setEditing(null);
      setForm(emptyBroadcast);
    },
  });
  const remove = useMutation({
    mutationFn: deletePlayerAnnouncement,
    onSuccess: () => client.invalidateQueries({ queryKey: ["player-app-messages"] }),
  });
  const update = (field: keyof PlayerAnnouncementRequest, value: string | boolean) =>
    setForm((current) => ({ ...current, [field]: value }));

  if (!canManageBroadcasts) {
    return <StatusState title={t("Access denied")} message={t("Your account does not have the permission required for this page.")} />;
  }

  return (
    <Stack spacing={2.5}>
      <AdminPageHeader
        title={t("nav.broadcasts")}
        description={t("Published messages appear in the player app inbox; carousel content is managed separately.")}
      />
      {messages.error ? <Alert severity="error">{t(getUserFacingErrorMessage(messages.error) ?? "Unable to load player messages.")}</Alert> : null}
      {save.error ? <Alert severity="error">{t(getUserFacingErrorMessage(save.error) ?? "Unable to save player message.")}</Alert> : null}
      {remove.error ? <Alert severity="error">{t(getUserFacingErrorMessage(remove.error) ?? "Unable to delete player message.")}</Alert> : null}
      <Card variant="outlined">
        <CardContent>
          <Stack spacing={1.5}>
            <Typography component="h2" variant="h6">{editing ? t("Edit broadcast") : t("Create broadcast")}</Typography>
            <TextField label={t("Title (English)")} value={form.titleEn} onChange={(event) => update("titleEn", event.target.value)} required fullWidth />
            <TextField label={t("Title (Amharic)")} value={form.titleAm ?? ""} onChange={(event) => update("titleAm", event.target.value)} fullWidth />
            <TextField label={t("Message (English)")} value={form.bodyEn} onChange={(event) => update("bodyEn", event.target.value)} required multiline minRows={2} fullWidth />
            <TextField label={t("Message (Amharic)")} value={form.bodyAm ?? ""} onChange={(event) => update("bodyAm", event.target.value)} multiline minRows={2} fullWidth />
            <TextField label={t("Image URL (optional)")} value={form.imageUrl ?? ""} onChange={(event) => update("imageUrl", event.target.value)} fullWidth />
            <FormControlLabel
              control={<Switch checked={form.published} onChange={(event) => update("published", event.target.checked)} />}
              label={t("Publish to players")}
            />
            <Stack direction="row" spacing={1}>
              <Button variant="contained" disabled={save.isPending} onClick={() => save.mutate()}>
                {save.isPending ? t("Saving...") : editing ? t("Save broadcast") : t("Create broadcast")}
              </Button>
              {editing ? <Button disabled={save.isPending} onClick={() => { setEditing(null); setForm(emptyBroadcast); }}>{t("Cancel")}</Button> : null}
            </Stack>
          </Stack>
        </CardContent>
      </Card>
      <Stack spacing={1}>
        {messages.isLoading ? <Typography role="status">{t("Loading…")}</Typography> : null}
        {(messages.data ?? []).map((message) => (
          <Card variant="outlined" key={message.id}>
            <CardContent sx={{ display: "flex", alignItems: "center", gap: 2 }}>
              <Box sx={{ flex: 1, minWidth: 0 }}>
                <Typography fontWeight={700}>{message.titleEn}</Typography>
                <Typography variant="body2" color="text.secondary">
                  {message.published ? t("Published") : t("Draft")} · {formatEthiopianDateTime(message.updatedAt)}
                </Typography>
              </Box>
              <Button onClick={() => {
                setEditing(message);
                setForm({
                  titleEn: message.titleEn,
                  titleAm: message.titleAm ?? "",
                  bodyEn: message.bodyEn,
                  bodyAm: message.bodyAm ?? "",
                  imageUrl: message.imageUrl ?? "",
                  published: message.published,
                  showInCarousel: false,
                  displayOrder: message.displayOrder,
                });
              }}>{t("Edit")}</Button>
              <Button color="error" disabled={remove.isPending} onClick={() => remove.mutate(message.id)}>{t("Delete")}</Button>
            </CardContent>
          </Card>
        ))}
        {!messages.isLoading && messages.data?.length === 0 ? <Typography color="text.secondary">{t("No player messages yet.")}</Typography> : null}
      </Stack>
    </Stack>
  );
}
