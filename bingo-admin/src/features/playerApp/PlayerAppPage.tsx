import { useEffect, useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { Alert, Box, Button, Card, CardContent, FormControlLabel, LinearProgress, Stack, Switch, Tab, Tabs, TextField, Typography } from "@mui/material";
import { useTranslation } from "react-i18next";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { useLocation, useNavigate, useParams } from "react-router-dom";
import {
  createPlayerAnnouncement,
  deletePlayerAnnouncement,
  playerAnnouncements,
  playerBannerSlides,
  playerAppSettings,
  playerSessionDuration,
  playerApkRelease,
  savePlayerSessionDuration,
  savePlayerAppSettings,
  updatePlayerAnnouncement,
  uploadPlayerBannerImage,
  uploadPlayerApk,
  type PlayerAnnouncementRequest,
  type PlayerAnnouncementResponse,
  type PlayerApkReleaseResponse,
  type PlayerAppSettingsRequest,
} from "../../api/admin";
import { getUserFacingErrorMessage } from "../../api/types";
import { hasPermission, useSession } from "../../api/session";
import { AdminPageHeader } from "../../components/AdminPageHeader";

const emptySettings: PlayerAppSettingsRequest = {
  bannerTitleEn: "", bannerTitleAm: "", bannerBodyEn: "", bannerBodyAm: "",
  bannerImageUrl: "", termsUrl: "", telegramUrl: "", tiktokUrl: "", supportPhoneNumbers: "",
};

const emptyAnnouncement: PlayerAnnouncementRequest = {
  titleEn: "", titleAm: "", bodyEn: "", bodyAm: "", imageUrl: "", published: false,
  showInCarousel: false, displayOrder: 0,
};

const playerAppTabIds = new Set(["information", "carousel", "messages", "apk"]);

export function PlayerAppPage() {
  const { t } = useTranslation();
  const { tab } = useParams<{ tab?: string }>();
  const location = useLocation();
  const navigate = useNavigate();
  const session = useSession();
  const canManageApp = hasPermission(session?.user, "ADMIN_PLAYER_APP_MANAGE");
  const canManageApk = hasPermission(session?.user, "ADMIN_APK_MANAGE");
  const isApkRoute = location.pathname === "/player-app/apk";
  const client = useQueryClient();
  const activeTab = isApkRoute ? "apk" : tab && playerAppTabIds.has(tab) ? tab : "information";
  const settingsQuery = useQuery({ queryKey: ["player-app-settings"], queryFn: playerAppSettings, enabled: canManageApp && activeTab === "information" });
  const sessionDurationQuery = useQuery({ queryKey: ["player-app-session-duration"], queryFn: playerSessionDuration, enabled: canManageApp && activeTab === "information" });
  const messagesQuery = useQuery({ queryKey: ["player-app-messages"], queryFn: playerAnnouncements, enabled: canManageApp && activeTab === "messages" });
  const bannersQuery = useQuery({ queryKey: ["player-app-banners"], queryFn: playerBannerSlides, enabled: canManageApp && activeTab === "carousel" });
  const apkQuery = useQuery({ queryKey: ["player-app-apk"], queryFn: playerApkRelease, enabled: canManageApk && activeTab === "apk" });
  const [settings, setSettings] = useState(emptySettings);
  const [sessionDurationHours, setSessionDurationHours] = useState(72);
  const [sessionDurationNotice, setSessionDurationNotice] = useState(false);
  const [message, setMessage] = useState(emptyAnnouncement);
  const [editingId, setEditingId] = useState<number | null>(null);
  const [banner, setBanner] = useState<PlayerAnnouncementRequest>({ ...emptyAnnouncement, showInCarousel: true });
  const [editingBannerId, setEditingBannerId] = useState<number | null>(null);
  const [bannerImageFile, setBannerImageFile] = useState<File | null>(null);
  const [apkFile, setApkFile] = useState<File | null>(null);
  const [apkProgress, setApkProgress] = useState(0);
  const [apkNotice, setApkNotice] = useState<string | null>(null);
  const [apkFileError, setApkFileError] = useState<string | null>(null);

  useEffect(() => {
    if (location.pathname === "/player-app" && location.search) {
      const legacyTab = new URLSearchParams(location.search).get("tab");
      if (legacyTab === "telebirr") {
        navigate("/payment-gateways/receiving-accounts", { replace: true });
      } else if (legacyTab && playerAppTabIds.has(legacyTab)) {
        navigate(legacyTab === "information" ? "/player-app" : `/player-app/${legacyTab}`, { replace: true });
      } else {
        navigate("/player-app", { replace: true });
      }
    } else if (tab === "telebirr") {
      navigate("/payment-gateways/receiving-accounts", { replace: true });
    } else if (tab && !playerAppTabIds.has(tab)) {
      navigate("/player-app", { replace: true });
    }
  }, [location.pathname, location.search, navigate, tab]);

  useEffect(() => {
    if (settingsQuery.data) setSettings({
      bannerTitleEn: settingsQuery.data.bannerTitleEn ?? "",
      bannerTitleAm: settingsQuery.data.bannerTitleAm ?? "",
      bannerBodyEn: settingsQuery.data.bannerBodyEn ?? "",
      bannerBodyAm: settingsQuery.data.bannerBodyAm ?? "",
      bannerImageUrl: settingsQuery.data.bannerImageUrl ?? "",
      termsUrl: settingsQuery.data.termsUrl ?? "",
      telegramUrl: settingsQuery.data.telegramUrl ?? "",
      tiktokUrl: settingsQuery.data.tiktokUrl ?? "",
      supportPhoneNumbers: settingsQuery.data.supportPhoneNumbers ?? "",
    });
  }, [settingsQuery.data]);

  const saveSettings = useMutation({
    mutationFn: () => savePlayerAppSettings(settings),
    onSuccess: async () => client.invalidateQueries({ queryKey: ["player-app-settings"] }),
  });
  useEffect(() => {
    if (sessionDurationQuery.data) setSessionDurationHours(sessionDurationQuery.data.durationHours);
  }, [sessionDurationQuery.data]);
  const saveSessionDuration = useMutation({
    mutationFn: () => savePlayerSessionDuration(sessionDurationHours),
    onSuccess: async () => {
      setSessionDurationNotice(true);
      await client.invalidateQueries({ queryKey: ["player-app-session-duration"] });
    },
  });
  const saveMessage = useMutation({
    mutationFn: () => editingId === null ? createPlayerAnnouncement(message) : updatePlayerAnnouncement(editingId, message),
    onSuccess: async () => {
      await client.invalidateQueries({ queryKey: ["player-app-messages"] });
      await client.invalidateQueries({ queryKey: ["player-app-banners"] });
      setMessage(emptyAnnouncement);
      setEditingId(null);
    },
  });
  const saveBanner = useMutation({
    mutationFn: async () => {
      const saved = editingBannerId === null
        ? await createPlayerAnnouncement(banner)
        : await updatePlayerAnnouncement(editingBannerId, banner);
      if (bannerImageFile) await uploadPlayerBannerImage(saved.id, bannerImageFile);
      return saved;
    },
    onSuccess: async () => {
      await Promise.all([
        client.invalidateQueries({ queryKey: ["player-app-messages"] }),
        client.invalidateQueries({ queryKey: ["player-app-banners"] }),
      ]);
      setBanner({ ...emptyAnnouncement, showInCarousel: true });
      setEditingBannerId(null);
      setBannerImageFile(null);
    },
  });
  const removeMessage = useMutation({
    mutationFn: deletePlayerAnnouncement,
    onSuccess: async () => Promise.all([
      client.invalidateQueries({ queryKey: ["player-app-messages"] }),
      client.invalidateQueries({ queryKey: ["player-app-banners"] }),
    ]),
  });
  const uploadApk = useMutation({
    mutationFn: (file: File) => uploadPlayerApk(file, setApkProgress),
    onSuccess: async (release: PlayerApkReleaseResponse) => {
      client.setQueryData(["player-app-apk"], release);
      setApkFile(null);
      setApkProgress(0);
      setApkNotice(t("APK uploaded. The public download link now serves this version."));
    },
  });

  const updateSettingsField = (field: keyof PlayerAppSettingsRequest, value: string) =>
    setSettings(current => ({ ...current, [field]: value }));
  const updateMessageField = (field: keyof PlayerAnnouncementRequest, value: string | boolean) =>
    setMessage(current => ({ ...current, [field]: value }));
  const updateBannerField = (field: keyof PlayerAnnouncementRequest, value: string | boolean | number) =>
    setBanner(current => ({ ...current, [field]: value }));
  const edit = (item: PlayerAnnouncementResponse) => {
    setEditingId(item.id);
    setMessage({ titleEn: item.titleEn, titleAm: item.titleAm ?? "", bodyEn: item.bodyEn, bodyAm: item.bodyAm ?? "", imageUrl: item.imageUrl ?? "", published: item.published, showInCarousel: item.showInCarousel, displayOrder: item.displayOrder });
  };
  const editBanner = (item: PlayerAnnouncementResponse) => {
    setEditingBannerId(item.id);
    setBanner({ titleEn: item.titleEn, titleAm: item.titleAm ?? "", bodyEn: item.bodyEn, bodyAm: item.bodyAm ?? "", imageUrl: item.imageUrl?.startsWith("/") ? "" : item.imageUrl ?? "", published: item.published, showInCarousel: true, displayOrder: item.displayOrder });
    setBannerImageFile(null);
  };
  const errors = [settingsQuery.error, sessionDurationQuery.error, messagesQuery.error, bannersQuery.error, saveSettings.error, saveSessionDuration.error, saveMessage.error, saveBanner.error, removeMessage.error]
    .filter(Boolean)
    .map(error => getUserFacingErrorMessage(error) ?? t("Something went wrong. Please try again."));

  return <Box>
    <AdminPageHeader title={t(isApkRoute ? "Android APK" : "Player app content")} description={t(isApkRoute ? "Manage the Android APK release available to players." : "Manage the banner, contact links, legal information, and player announcements.")} />
    {errors.map((error, index) => <Alert key={`${index}-${error}`} severity="error" sx={{ mb: 2 }}>{t(error)}</Alert>)}

    {canManageApp || canManageApk ? <Tabs
      value={activeTab}
      onChange={(_, value: string) => navigate(value === "information" ? "/player-app" : `/player-app/${value}`)}
      variant="scrollable"
      scrollButtons="auto"
      allowScrollButtonsMobile
      aria-label={t("Player app sections")}
      sx={{ mb: 2, borderBottom: 1, borderColor: "divider" }}
    >
      {canManageApp ? <Tab id="player-app-tab-information" aria-controls="player-app-panel-information" value="information" label={t("App information")} /> : null}
      {canManageApp ? <Tab id="player-app-tab-carousel" aria-controls="player-app-panel-carousel" value="carousel" label={t("Carousel slides")} /> : null}
      {canManageApp ? <Tab id="player-app-tab-messages" aria-controls="player-app-panel-messages" value="messages" label={t("Messages and announcements")} /> : null}
      {canManageApk ? <Tab id="player-app-tab-apk" aria-controls="player-app-panel-apk" value="apk" label={t("Android APK")} /> : null}
    </Tabs> : null}

    {canManageApp ? <Box role="tabpanel" id="player-app-panel-information" aria-labelledby="player-app-tab-information" hidden={activeTab !== "information"}>
    <Card sx={{ mb: 3 }}>
      <CardContent>
        <Typography variant="h6" gutterBottom>{t("Player app information")}</Typography>
        <Stack spacing={2}>
          <TextField label={t("Banner title (English)")} value={settings.bannerTitleEn} onChange={event => updateSettingsField("bannerTitleEn", event.target.value)} />
          <TextField label={t("Banner title (Amharic)")} value={settings.bannerTitleAm} onChange={event => updateSettingsField("bannerTitleAm", event.target.value)} />
          <TextField multiline minRows={2} label={t("Banner message (English)")} value={settings.bannerBodyEn} onChange={event => updateSettingsField("bannerBodyEn", event.target.value)} />
          <TextField multiline minRows={2} label={t("Banner message (Amharic)")} value={settings.bannerBodyAm} onChange={event => updateSettingsField("bannerBodyAm", event.target.value)} />
          <TextField label={t("Banner image URL")} value={settings.bannerImageUrl} onChange={event => updateSettingsField("bannerImageUrl", event.target.value)} />
          <TextField label={t("Terms and conditions URL")} value={settings.termsUrl} onChange={event => updateSettingsField("termsUrl", event.target.value)} />
          <TextField label={t("Telegram URL")} value={settings.telegramUrl} onChange={event => updateSettingsField("telegramUrl", event.target.value)} />
          <TextField label={t("TikTok URL")} value={settings.tiktokUrl} onChange={event => updateSettingsField("tiktokUrl", event.target.value)} />
          <TextField label={t("Support phone numbers")} helperText={t("Separate multiple numbers with commas.")} value={settings.supportPhoneNumbers} onChange={event => updateSettingsField("supportPhoneNumbers", event.target.value)} />
          <Box><Button variant="contained" disabled={saveSettings.isPending} onClick={() => saveSettings.mutate()}>{t("Save player app information")}</Button></Box>
        </Stack>
      </CardContent>
    </Card>
    <Card sx={{ mb: 3 }}>
      <CardContent>
        <Typography variant="h6" gutterBottom>{t("Player sign-in duration")}</Typography>
        <Typography color="text.secondary" sx={{ mb: 2 }}>{t("New sign-ins use this duration before players need to sign in again.")}</Typography>
        {sessionDurationNotice && <Alert severity="success" sx={{ mb: 2 }} onClose={() => setSessionDurationNotice(false)}>
          {t("Player sign-in duration saved.")}
        </Alert>}
        <Stack spacing={2}>
          <TextField
            type="number"
            label={t("Session duration (hours)")}
            value={sessionDurationHours}
            onChange={event => setSessionDurationHours(Number(event.target.value))}
            inputProps={{ min: 1, max: 720, step: 1 }}
            helperText={t("Choose from 1 to 720 hours.")}
            disabled={sessionDurationQuery.isPending}
          />
          <Box><Button
            variant="contained"
            disabled={saveSessionDuration.isPending || !Number.isInteger(sessionDurationHours) || sessionDurationHours < 1 || sessionDurationHours > 720}
            onClick={() => saveSessionDuration.mutate()}
          >{t("Save sign-in duration")}</Button></Box>
        </Stack>
      </CardContent>
    </Card>
    </Box> : null}

    {canManageApk ? <Box role="tabpanel" id="player-app-panel-apk" aria-labelledby="player-app-tab-apk" hidden={activeTab !== "apk"}>
      <Card>
        <CardContent>
          <Typography variant="h6" gutterBottom>{t("Android production APK")}</Typography>
          {apkQuery.isPending && <LinearProgress aria-label={t("Loading APK details")} />}
          {apkQuery.error && <Alert severity="error">{getUserFacingErrorMessage(apkQuery.error) ?? t("Could not load APK details.")}</Alert>}
          {uploadApk.error && <Alert severity="error" sx={{ mb: 2 }}>{getUserFacingErrorMessage(uploadApk.error) ?? t("APK upload failed. Please try again.")}</Alert>}
          {apkNotice && <Alert severity="success" sx={{ mb: 2 }} onClose={() => setApkNotice(null)}>{apkNotice}</Alert>}
          {apkFileError && <Alert severity="error" sx={{ mb: 2 }}>{apkFileError}</Alert>}
          {apkQuery.data?.enabled === false && <Alert severity="info">{t("APK uploads are disabled on this server.")}</Alert>}
          {apkQuery.data?.enabled && <>
            {apkQuery.data.available && apkQuery.data.downloadUrl ? <>
              <Typography variant="body2" color="text.secondary" sx={{ mb: 1 }}>
                {t("Current APK")}
                {apkQuery.data.fileName ? ` · ${apkQuery.data.fileName}` : ""}
                {" · "}
                {(apkQuery.data.sizeBytes / (1024 * 1024)).toFixed(1)} MB
                {apkQuery.data.uploadedAt ? ` · ${formatEthiopianDateTime(apkQuery.data.uploadedAt)}` : ""}
              </Typography>
              <Stack spacing={1} sx={{ mb: 2 }}>
                <TextField
                  label={t("Public download link")}
                  value={apkQuery.data.downloadUrl}
                  InputProps={{ readOnly: true }}
                  fullWidth
                />
                <Button
                  variant="outlined"
                  onClick={async () => {
                    const downloadUrl = apkQuery.data?.downloadUrl;
                    if (!downloadUrl) return;
                    try {
                      await navigator.clipboard.writeText(downloadUrl);
                      setApkNotice(t("Download link copied."));
                    } catch {
                      setApkFileError(t("Could not copy the download link."));
                    }
                  }}
                  sx={{ alignSelf: "flex-start" }}
                >
                  {t("Copy download link")}
                </Button>
              </Stack>
              {apkQuery.data.sha256 && <Typography variant="caption" color="text.secondary" sx={{ display: "block", overflowWrap: "anywhere", mb: 2 }}>
                SHA-256: {apkQuery.data.sha256}
              </Typography>}
            </> : <Typography color="text.secondary" sx={{ mb: 2 }}>{t("No APK is published yet.")}</Typography>}
            <Typography variant="body2" sx={{ mb: 1 }}>
              {t("When replacing an existing APK, the current file is backed up on the server before the public download is updated. Maximum size: 100 MB.")}
            </Typography>
            <Stack direction={{ xs: "column", sm: "row" }} spacing={1} alignItems={{ xs: "stretch", sm: "center" }}>
              <Button component="label" variant="outlined" disabled={uploadApk.isPending} sx={{ alignSelf: { xs: "flex-start", sm: "center" } }}>
                {apkFile?.name ?? t("Choose APK")}
                <input
                  hidden
                  type="file"
                  accept=".apk,application/vnd.android.package-archive"
                  onChange={event => {
                    const file = event.target.files?.[0] ?? null;
                    setApkFileError(null);
                    setApkNotice(null);
                      uploadApk.reset();
                    if (file && file.size > 100 * 1024 * 1024) {
                      setApkFile(null);
                      setApkFileError(t("APK files must be 100 MB or smaller."));
                      return;
                    }
                    setApkFile(file);
                  }}
                />
              </Button>
              <Button
                variant="contained"
                disabled={!apkFile || uploadApk.isPending}
                onClick={() => apkFile && uploadApk.mutate(apkFile)}
              >
                {uploadApk.isPending ? t("Uploading...") : t("Upload APK")}
              </Button>
            </Stack>
            {uploadApk.isPending && <Box sx={{ mt: 2 }}>
              <LinearProgress variant="determinate" value={apkProgress} />
              <Typography variant="caption" color="text.secondary">{apkProgress}%</Typography>
            </Box>}
          </>}
        </CardContent>
      </Card>
    </Box> : null}

    {canManageApp ? <Box role="tabpanel" id="player-app-panel-carousel" aria-labelledby="player-app-tab-carousel" hidden={activeTab !== "carousel"}>
    <Card sx={{ mb: 3 }}>
      <CardContent>
        <Typography variant="h6" gutterBottom>{t("Profile carousel slides")}</Typography>
        <Typography color="text.secondary" sx={{ mb: 2 }}>{t("Manage published carousel slides separately from inbox messages. Lower order numbers appear first; slides rotate automatically in the player profile.")}</Typography>
        <Stack spacing={2} sx={{ mb: 3 }}>
          <TextField label={t("Title (English)")} value={banner.titleEn} onChange={event => updateBannerField("titleEn", event.target.value)} />
          <TextField label={t("Title (Amharic)")} value={banner.titleAm} onChange={event => updateBannerField("titleAm", event.target.value)} />
          <TextField multiline minRows={2} label={t("Message (English)")} value={banner.bodyEn} onChange={event => updateBannerField("bodyEn", event.target.value)} />
          <TextField multiline minRows={2} label={t("Message (Amharic)")} value={banner.bodyAm} onChange={event => updateBannerField("bodyAm", event.target.value)} />
          <TextField label={t("Image URL (optional)")} helperText={t("Use a publicly accessible HTTPS image URL.")} value={banner.imageUrl} onChange={event => updateBannerField("imageUrl", event.target.value)} />
          <Button component="label" variant="outlined" sx={{ alignSelf: "flex-start" }}>
            {bannerImageFile ? bannerImageFile.name : t("Upload image (JPEG, PNG, or WebP)")}
            <input hidden type="file" accept="image/jpeg,image/png,image/webp" onChange={event => { const file = event.target.files?.[0] ?? null; setBannerImageFile(file); if (file) updateBannerField("imageUrl", ""); }} />
          </Button>
          <Typography variant="caption" color="text.secondary">{t("Uploaded image limit: 5 MB. Uploaded image replaces the image URL.")}</Typography>
          <TextField type="number" label={t("Display order")} value={banner.displayOrder} onChange={event => updateBannerField("displayOrder", Math.max(0, Math.floor(Number(event.target.value) || 0)))} inputProps={{ min: 0, step: 1 }} />
          <FormControlLabel control={<Switch checked={banner.published} onChange={event => updateBannerField("published", event.target.checked)} />} label={t("Publish slide to players")} />
          <Stack direction="row" spacing={1}>
            <Button variant="contained" disabled={saveBanner.isPending} onClick={() => saveBanner.mutate()}>{editingBannerId === null ? t("Create slide") : t("Save slide")}</Button>
            {editingBannerId !== null && <Button onClick={() => { setEditingBannerId(null); setBanner({ ...emptyAnnouncement, showInCarousel: true }); }}>{t("Cancel edit")}</Button>}
          </Stack>
        </Stack>
        <Stack spacing={1}>
          {(bannersQuery.data ?? []).map(item => <Card variant="outlined" key={item.id}>
            <CardContent sx={{ display: "flex", alignItems: "center", gap: 2 }}>
              <Box sx={{ flex: 1 }}>
                <Typography fontWeight={700}>{item.displayOrder}. {item.titleEn}</Typography>
                <Typography variant="body2" color="text.secondary">{item.published ? t("Published") : t("Draft")} · {item.imageUrl ? t("Image configured") : t("No image configured")}</Typography>
              </Box>
              <Button onClick={() => editBanner(item)}>{t("Edit")}</Button>
              <Button color="error" onClick={() => removeMessage.mutate(item.id)}>{t("Delete")}</Button>
            </CardContent>
          </Card>)}
          {bannersQuery.data?.length === 0 && <Typography color="text.secondary">{t("No carousel slides yet.")}</Typography>}
        </Stack>
      </CardContent>
    </Card>
    </Box> : null}

    {canManageApp ? <Box role="tabpanel" id="player-app-panel-messages" aria-labelledby="player-app-tab-messages" hidden={activeTab !== "messages"}>
    <Card>
      <CardContent>
        <Typography variant="h6" gutterBottom>{t("Player messages and announcements")}</Typography>
        <Typography color="text.secondary" sx={{ mb: 2 }}>{t("Published messages appear in the player app inbox. Drafts are visible only to administrators.")}</Typography>
        <Stack spacing={2} sx={{ mb: 3 }}>
          <TextField label={t("Title (English)")} value={message.titleEn} onChange={event => updateMessageField("titleEn", event.target.value)} />
          <TextField label={t("Title (Amharic)")} value={message.titleAm} onChange={event => updateMessageField("titleAm", event.target.value)} />
          <TextField multiline minRows={3} label={t("Message (English)")} value={message.bodyEn} onChange={event => updateMessageField("bodyEn", event.target.value)} />
          <TextField multiline minRows={3} label={t("Message (Amharic)")} value={message.bodyAm} onChange={event => updateMessageField("bodyAm", event.target.value)} />
          <TextField label={t("Banner image URL (optional)")} value={message.imageUrl} onChange={event => updateMessageField("imageUrl", event.target.value)} />
          <FormControlLabel control={<Switch checked={message.published} onChange={event => updateMessageField("published", event.target.checked)} />} label={t("Publish to players")} />
          <Stack direction="row" spacing={1}>
            <Button variant="contained" disabled={saveMessage.isPending} onClick={() => saveMessage.mutate()}>{editingId === null ? t("Create message") : t("Save message")}</Button>
            {editingId !== null && <Button onClick={() => { setEditingId(null); setMessage(emptyAnnouncement); }}>{t("Cancel edit")}</Button>}
          </Stack>
        </Stack>
        <Stack spacing={1}>
          {(messagesQuery.data ?? []).map(item => <Card variant="outlined" key={item.id}>
            <CardContent sx={{ display: "flex", alignItems: "center", gap: 2 }}>
              <Box sx={{ flex: 1 }}>
                <Typography fontWeight={700}>{item.titleEn}</Typography>
                <Typography variant="body2" color="text.secondary">{item.published ? t("Published") : t("Draft")} · {formatEthiopianDateTime(item.updatedAt)}</Typography>
              </Box>
              <Button onClick={() => edit(item)}>{t("Edit")}</Button>
              <Button color="error" onClick={() => removeMessage.mutate(item.id)}>{t("Delete")}</Button>
            </CardContent>
          </Card>)}
          {messagesQuery.data?.length === 0 && <Typography color="text.secondary">{t("No player messages yet.")}</Typography>}
        </Stack>
      </CardContent>
    </Card>
    </Box> : null}
  </Box>;
}
