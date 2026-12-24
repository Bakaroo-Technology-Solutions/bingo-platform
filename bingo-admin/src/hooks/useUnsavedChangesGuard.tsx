import { useCallback } from "react";
import { useBeforeUnload, useBlocker, type Location as RouterLocation } from "react-router-dom";
import { useTranslation } from "react-i18next";
import { ConfirmDialog } from "../components/ConfirmDialog";

export function UnsavedChangesGuard({ when }: { when: boolean }) {
  const { t } = useTranslation();
  const shouldBlock = useCallback(({ currentLocation, nextLocation }: {
    currentLocation: RouterLocation;
    nextLocation: RouterLocation;
  }) => when && (
    currentLocation.pathname !== nextLocation.pathname
    || currentLocation.search !== nextLocation.search
    || currentLocation.hash !== nextLocation.hash
  ), [when]);
  const blocker = useBlocker(shouldBlock);

  useBeforeUnload((event) => {
    if (!when) return;
    event.preventDefault();
    event.returnValue = "";
  }, { capture: true });

  return (
    <ConfirmDialog
      open={blocker.state === "blocked"}
      title={t("Leave without saving?")}
      description={t("Your changes have not been saved. Leave this page and discard them?")}
      confirmLabel={t("Leave page")}
      cancelLabel={t("Keep editing")}
      destructive
      onCancel={() => {
        if (blocker.state === "blocked") blocker.reset();
      }}
      onConfirm={() => {
        if (blocker.state === "blocked") blocker.proceed();
      }}
    />
  );
}
