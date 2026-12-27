import { keepPreviousData, useQuery } from "@tanstack/react-query";
import {
  Alert,
  Box,
  Button,
  Card,
  CardContent,
  Chip,
  Dialog,
  DialogContent,
  DialogTitle,
  FormControl,
  InputLabel,
  MenuItem,
  Select,
  Stack,
  Tab,
  Table,
  TableBody,
  TableCell,
  TableHead,
  TablePagination,
  TableRow,
  Tabs,
  TextField,
  Typography,
} from "@mui/material";
import { useState } from "react";
import { useTranslation } from "react-i18next";
import { useSearchParams } from "react-router-dom";
import { hasPermission, useSession } from "../../api/session";
import {
  financialLedgerJournal,
  financialLedgerJournals,
  financialLedgerBackfillReport,
  financialLedgerTrialBalance,
  financialLedgerUnbalancedJournals,
  financialLedgerWalletReconciliation,
} from "../../api/admin";
import { AdminPageHeader } from "../../components/AdminPageHeader";
import { AdminTablePage } from "../../components/AdminTablePage";
import { formatEthiopianDateTime } from "../../utils/ethiopianDateTime";
import { compareDecimalAmounts } from "../../utils/moneyFormatting";

type LedgerTab = "journals" | "trial-balance" | "wallet-reconciliation" | "journal-integrity";

function isLedgerTab(value: string | null): value is LedgerTab {
  return value === "journals" || value === "trial-balance"
    || value === "wallet-reconciliation" || value === "journal-integrity";
}

function money(value: number | string, currency: string) {
  const raw = String(value);
  const negative = raw.startsWith("-");
  const unsigned = negative ? raw.slice(1) : raw;
  const [whole, fraction = ""] = unsigned.split(".");
  const exact = `${whole}.${fraction.padEnd(2, "0")}`;
  return `${negative ? "-" : ""}${exact} ${currency}`;
}

export function FinancialLedgerPage() {
  const { t } = useTranslation();
  const session = useSession();
  const canPreviewBackfill = hasPermission(session?.user, "FINANCE_LEDGER_BACKFILL_PREVIEW");
  const [searchParams, setSearchParams] = useSearchParams();
  const sourceCheckRequested = searchParams.get("source-check") === "run";
  const [tab, setTab] = useState<LedgerTab>(() => {
    const requestedTab = searchParams.get("tab");
    return isLedgerTab(requestedTab) ? requestedTab
      : sourceCheckRequested ? "journal-integrity" : "journals";
  });
  const [currency, setCurrency] = useState(() => searchParams.get("currency") === "ALL"
    ? "" : searchParams.get("currency") ?? "ETB");
  const [syntheticOnly, setSyntheticOnly] = useState(false);
  const [asOf, setAsOf] = useState("");
  const [timezone, setTimezone] = useState(() => Intl.DateTimeFormat().resolvedOptions().timeZone || "UTC");
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const [pageSize, setPageSize] = useState(25);
  const [selectedJournalId, setSelectedJournalId] = useState<number | null>(null);

  const journalsQuery = useQuery({
    queryKey: ["financial-ledger-journals", query, currency, page, pageSize],
    queryFn: () => financialLedgerJournals(query.trim() || undefined, currency.trim() || undefined, undefined, page, pageSize),
    enabled: tab === "journals",
    placeholderData: keepPreviousData,
  });
  const trialBalanceQuery = useQuery({
    queryKey: ["financial-ledger-trial-balance", currency, syntheticOnly, asOf, timezone],
    queryFn: () => financialLedgerTrialBalance(currency.trim(), syntheticOnly, asOf || undefined, timezone),
    enabled: tab === "trial-balance" && currency.trim().length === 3,
  });
  const reconciliationQuery = useQuery({
    queryKey: ["financial-ledger-wallet-reconciliation", currency, page, pageSize],
    queryFn: () => financialLedgerWalletReconciliation(currency.trim() || undefined, page, pageSize),
    enabled: tab === "wallet-reconciliation",
    placeholderData: keepPreviousData,
  });
  const integrityQuery = useQuery({
    queryKey: ["financial-ledger-journal-integrity", currency, syntheticOnly, page, pageSize],
    queryFn: () => financialLedgerUnbalancedJournals(currency.trim() || undefined, syntheticOnly, page, pageSize),
    enabled: tab === "journal-integrity",
    placeholderData: keepPreviousData,
  });
  const detailQuery = useQuery({
    queryKey: ["financial-ledger-journal", selectedJournalId],
    queryFn: () => financialLedgerJournal(selectedJournalId as number),
    enabled: selectedJournalId !== null,
  });
  const backfillQuery = useQuery({
    queryKey: ["financial-ledger-backfill-report"],
    queryFn: financialLedgerBackfillReport,
    enabled: sourceCheckRequested && canPreviewBackfill,
  });

  const activeQuery = tab === "journals"
    ? journalsQuery
    : tab === "trial-balance" ? trialBalanceQuery
      : tab === "wallet-reconciliation" ? reconciliationQuery : integrityQuery;

  const journalPage = journalsQuery.data;
  const reconciliationPage = reconciliationQuery.data;
  const integrityPage = integrityQuery.data;
  const mismatches = reconciliationPage?.content.filter((row) =>
    !row.walletExists ||
    compareDecimalAmounts(row.transferableDifference, "0") !== 0 ||
    compareDecimalAmounts(row.promotionalDifference, "0") !== 0,
  ).length ?? 0;
  const unresolvedJournalAssessments = backfillQuery.data?.journalAssessments
    .filter((assessment) => assessment.status !== "MATCHED") ?? [];

  return (
    <AdminTablePage>
      <Stack spacing={2}>
        <AdminPageHeader
          title={t("Finance ledger")}
          description={t("Review immutable journals, account balances, and wallet-to-ledger differences.")}
          actions={canPreviewBackfill ? (
            <Button
              variant="outlined"
              onClick={() => void backfillQuery.refetch()}
              disabled={backfillQuery.isFetching}
            >
              {backfillQuery.isFetching ? t("Previewing backfill…") : t("Preview historical backfill")}
            </Button>
          ) : undefined}
          refresh={{ isFetching: activeQuery.isFetching, failed: activeQuery.isRefetchError, error: activeQuery.error, onRefresh: () => activeQuery.refetch() }}
        />
        <Alert severity="warning">
          {t("Draft accounting view. Reconciliation differences must be investigated; this page does not authorize production cutover.")}
        </Alert>
        {backfillQuery.error ? <Alert severity="error">{t("The historical backfill preview could not be loaded.")}</Alert> : null}
        {activeQuery.isLoading ? <Alert severity="info">{t("Loading financial ledger data…")}</Alert> : null}
        {activeQuery.error && !activeQuery.data ? <Alert severity="error">{t("The accounting information could not be loaded. Please try again.")}</Alert> : null}
        <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
          <CardContent>
            <Stack spacing={2}>
              <Tabs
                value={tab}
                onChange={(_, value: LedgerTab) => {
                  setTab(value);
                  setPage(0);
                  const next = new URLSearchParams(searchParams);
                  if (value === "journals") next.delete("tab");
                  else next.set("tab", value);
                  setSearchParams(next, { replace: true });
                }}
                aria-label={t("Financial ledger views")}
                variant="scrollable"
                allowScrollButtonsMobile
              >
                <Tab value="journals" label={t("Journals")} />
                <Tab value="trial-balance" label={t("Trial balance")} />
                <Tab value="wallet-reconciliation" label={t("Wallet reconciliation")} />
                <Tab value="journal-integrity" label={t("Journal integrity")} />
              </Tabs>
              <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
                <TextField
                  label={t("Currency")}
                  value={currency}
                  onChange={(event) => {
                    setCurrency(event.target.value.toUpperCase());
                    setPage(0);
                  }}
                  inputProps={{ maxLength: 3 }}
                  sx={{ width: { xs: "100%", sm: 140 } }}
                />
                {tab === "journals" ? (
                  <TextField
                    label={t("Search source, event, reference, or description")}
                    value={query}
                    onChange={(event) => {
                      setQuery(event.target.value);
                      setPage(0);
                    }}
                    fullWidth
                  />
                ) : null}
                {tab === "trial-balance" || tab === "journal-integrity" ? (
                  <>
                    <FormControl sx={{ minWidth: 190 }}>
                      <InputLabel id="ledger-balance-source-label">{t("Journal source")}</InputLabel>
                      <Select
                        labelId="ledger-balance-source-label"
                        label={t("Journal source")}
                        value={syntheticOnly ? "synthetic" : "real"}
                        onChange={(event) => setSyntheticOnly(event.target.value === "synthetic")}
                      >
                        <MenuItem value="real">{t("Real journals (default)")}</MenuItem>
                        <MenuItem value="synthetic">{t("Synthetic-only view")}</MenuItem>
                      </Select>
                    </FormControl>
                    <TextField
                      label={t("As of cutoff")}
                      type="datetime-local"
                      value={asOf}
                      onChange={(event) => setAsOf(event.target.value)}
                      InputLabelProps={{ shrink: true }}
                    />
                    <TextField
                      label={t("Timezone (IANA)")}
                      value={timezone}
                      onChange={(event) => setTimezone(event.target.value)}
                      sx={{ minWidth: 190 }}
                    />
                  </>
                ) : null}
              </Stack>
            </Stack>
          </CardContent>
        </Card>

        {backfillQuery.data ? (
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent>
              <Stack spacing={1}>
                <Typography variant="h6">{t("Historical backfill preview")}</Typography>
                <Alert severity={backfillQuery.data.dryRun ? "info" : "warning"}>
                  {backfillQuery.data.dryRun
                    ? t("Read-only preview; no journals were written.")
                    : t("This report indicates an applied backfill; verify the posted journal count and audit records.")}
                </Alert>
                <Typography variant="body2">
                  {t("{{scanned}} wallet transactions scanned; {{assessed}} journal candidates assessed; {{planned}} journals missing; {{matched}} already matched; {{conflicts}} conflicts; {{insufficient}} with insufficient evidence; {{posted}} journals posted; {{existing}} already posted; {{mismatches}} wallet discrepancies.", {
                    scanned: backfillQuery.data.walletTransactionsScanned,
                    assessed: backfillQuery.data.journalCandidatesAssessed,
                    planned: backfillQuery.data.journalsPlanned,
                    matched: backfillQuery.data.journalsMatched,
                    conflicts: backfillQuery.data.journalConflicts,
                    insufficient: backfillQuery.data.candidatesWithInsufficientEvidence,
                    posted: backfillQuery.data.journalsPosted,
                    existing: backfillQuery.data.journalsAlreadyPosted,
                    mismatches: backfillQuery.data.walletsOutOfBalance,
                  })}
                </Typography>
                {unresolvedJournalAssessments.length ? (
                  <>
                    <Alert severity="warning">
                      {t("{{count}} journal candidate(s) require investigation. This read-only report did not repair or post them.", {
                        count: unresolvedJournalAssessments.length,
                      })}
                    </Alert>
                    <Box sx={{ overflowX: "auto" }}>
                      <Table size="small" aria-label={t("Unresolved journal candidates")}>
                        <TableHead><TableRow>
                          <TableCell>{t("Source")}</TableCell>
                          <TableCell>{t("Event")}</TableCell>
                          <TableCell>{t("Status")}</TableCell>
                          <TableCell>{t("Reason")}</TableCell>
                        </TableRow></TableHead>
                        <TableBody>
                          {unresolvedJournalAssessments.map((assessment) => (
                            <TableRow key={`${assessment.sourceType}:${assessment.sourceId}:${assessment.eventType}`}>
                              <TableCell>{assessment.sourceType} #{assessment.sourceId}</TableCell>
                              <TableCell>{assessment.eventType}</TableCell>
                              <TableCell>{assessment.status}</TableCell>
                              <TableCell>{assessment.reason ?? "—"}</TableCell>
                            </TableRow>
                          ))}
                        </TableBody>
                      </Table>
                    </Box>
                  </>
                ) : null}
                {backfillQuery.data.assessmentsTruncated ? (
                  <Alert severity="warning">
                    {t("Only the first 100 journal candidates are listed; totals above cover all assessed candidates.")}
                  </Alert>
                ) : null}
                {backfillQuery.data.exceptions.length ? (
                  <Alert severity="error">
                    <details>
                      <summary>
                        {t("Unresolved source evidence ({{count}})", { count: backfillQuery.data.exceptions.length })}
                      </summary>
                      <Box component="ul" sx={{ maxHeight: 240, overflowY: "auto", mt: 1, mb: 0, pl: 2.5 }}>
                        {backfillQuery.data.exceptions.map((exception) => <li key={exception}>{exception}</li>)}
                      </Box>
                      {backfillQuery.data.exceptionsTruncated ? <Typography variant="caption">{t("Only the first 100 exceptions are shown.")}</Typography> : null}
                    </details>
                  </Alert>
                ) : <Alert severity="success">{t("No source mapping exceptions were found.")}</Alert>}
              </Stack>
            </CardContent>
          </Card>
        ) : null}

        {tab === "journals" ? (
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent sx={{ p: 0 }}>
              {journalsQuery.isRefetchError ? <Alert severity="error">{t("The journal list could not be refreshed.")}</Alert> : null}
              <Box sx={{ overflowX: "auto" }}>
                <Table size="small" aria-label={t("Financial journals")}>
                  <TableHead><TableRow>
                    <TableCell>{t("Journal")}</TableCell>
                    <TableCell>{t("Posted")}</TableCell>
                    <TableCell>{t("Source / event")}</TableCell>
                    <TableCell>{t("Description")}</TableCell>
                    <TableCell align="right">{t("Debits")}</TableCell>
                    <TableCell align="right">{t("Credits")}</TableCell>
                  </TableRow></TableHead>
                  <TableBody>
                    {(journalPage?.content ?? []).map((journal) => (
                      <TableRow
                        key={journal.id}
                        hover
                        onClick={() => setSelectedJournalId(journal.id)}
                        sx={{ cursor: "pointer" }}
                        data-testid={`financial-ledger-journal-${journal.id}`}
                      >
                        <TableCell>#{journal.id}</TableCell>
                        <TableCell>{formatEthiopianDateTime(journal.postedAt)}</TableCell>
                        <TableCell>
                          <Typography variant="body2">{journal.sourceType} #{journal.sourceId}</Typography>
                          <Typography variant="caption" color="text.secondary">{journal.eventType}</Typography>
                          {journal.synthetic ? <Chip label={t("Synthetic QA")} color="warning" size="small" sx={{ mt: 0.5 }} /> : null}
                        </TableCell>
                        <TableCell>{journal.description}</TableCell>
                        <TableCell align="right">{money(journal.totalDebits, journal.currency)}</TableCell>
                        <TableCell align="right">{money(journal.totalCredits, journal.currency)}</TableCell>
                      </TableRow>
                    ))}
                    {!journalPage?.content.length ? <TableRow><TableCell colSpan={6} align="center">{t("No financial journals found.")}</TableCell></TableRow> : null}
                  </TableBody>
                </Table>
              </Box>
              <TablePagination
                component="div"
                count={journalPage?.totalElements ?? 0}
                page={page}
                onPageChange={(_, nextPage) => setPage(nextPage)}
                rowsPerPage={pageSize}
                onRowsPerPageChange={(event) => {
                  setPageSize(Number(event.target.value));
                  setPage(0);
                }}
                rowsPerPageOptions={[25, 50, 100]}
              />
            </CardContent>
          </Card>
        ) : null}

        {tab === "trial-balance" ? (
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent sx={{ p: 0 }}>
              {trialBalanceQuery.data ? (
                <Stack spacing={1} sx={{ p: 2 }}>
                  <Typography variant="body2">
                    {trialBalanceQuery.data.syntheticOnly ? t("Synthetic-only journals") : t("Real journals")}
                    {trialBalanceQuery.data.asOf
                      ? ` · ${t("As of")} ${asOf} (${trialBalanceQuery.data.timezone})`
                      : ` · ${t("No cutoff; all posting timestamps in scope")} (${trialBalanceQuery.data.timezone})`}
                  </Typography>
                  <Stack direction={{ xs: "column", sm: "row" }} spacing={2}>
                    <Typography>{t("Total debits")}: {money(trialBalanceQuery.data.totalDebits, trialBalanceQuery.data.currency)}</Typography>
                    <Typography>{t("Total credits")}: {money(trialBalanceQuery.data.totalCredits, trialBalanceQuery.data.currency)}</Typography>
                    <Typography color={String(trialBalanceQuery.data.difference) === "0.00" ? "success.main" : "error.main"}>
                      {t("Difference (debits − credits)")}: {money(trialBalanceQuery.data.difference, trialBalanceQuery.data.currency)}
                    </Typography>
                  </Stack>
                </Stack>
              ) : null}
              <Box sx={{ overflowX: "auto" }}>
                <Table size="small" aria-label={t("Trial balance")}>
                  <TableHead><TableRow>
                    <TableCell>{t("Account")}</TableCell><TableCell>{t("Class")}</TableCell>
                    <TableCell align="right">{t("Debits")}</TableCell><TableCell align="right">{t("Credits")}</TableCell>
                    <TableCell align="right">{t("Balance")}</TableCell>
                  </TableRow></TableHead>
                  <TableBody>
                    {(trialBalanceQuery.data?.accounts ?? []).map((account) => (
                      <TableRow key={account.accountCode}>
                        <TableCell><Typography variant="body2">{account.accountCode}</Typography><Typography variant="caption" color="text.secondary">{account.accountName}</Typography></TableCell>
                        <TableCell>{account.accountType}</TableCell>
                        <TableCell align="right">{money(account.totalDebits, account.currency)}</TableCell>
                        <TableCell align="right">{money(account.totalCredits, account.currency)}</TableCell>
                        <TableCell align="right">{money(account.balance, account.currency)}</TableCell>
                      </TableRow>
                    ))}
                  </TableBody>
                </Table>
              </Box>
            </CardContent>
          </Card>
        ) : null}

        {tab === "wallet-reconciliation" ? (
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent sx={{ p: 0 }}>
              <Alert severity="info">
                {t("Reconciliation compares wallet balances with real journal liabilities; synthetic QA journals are excluded.")}
              </Alert>
              {mismatches > 0 ? <Alert severity="error">{t("{{count}} wallet(s) on this page do not reconcile.", { count: mismatches })}</Alert> : null}
              {reconciliationQuery.isRefetchError ? <Alert severity="error">{t("Wallet reconciliation could not be refreshed.")}</Alert> : null}
              <Box sx={{ overflowX: "auto" }}>
                <Table size="small" aria-label={t("Wallet reconciliation")}>
                  <TableHead><TableRow>
                    <TableCell>{t("Player")}</TableCell><TableCell>{t("Transferable wallet / ledger / difference")}</TableCell>
                    <TableCell>{t("Promotional wallet / ledger / difference")}</TableCell>
                  </TableRow></TableHead>
                  <TableBody>
                    {(reconciliationPage?.content ?? []).map((row) => (
                      <TableRow key={`${row.playerId}:${row.currency}`} data-testid={`wallet-reconciliation-${row.playerId}-${row.currency}`}>
                        <TableCell>
                          {row.playerName} · #{row.playerId}
                          {!row.walletExists ? <Chip label={t("Wallet missing")} color="error" size="small" sx={{ ml: 1 }} /> : null}
                          {!row.ledgerEntriesExist
                            && (compareDecimalAmounts(row.walletTransferableBalance, "0") !== 0 ||
                              compareDecimalAmounts(row.walletPromotionalBalance, "0") !== 0)
                            ? <Chip label={t("No real journal lines")} color="warning" size="small" sx={{ ml: 1 }} />
                            : null}
                        </TableCell>
                        <TableCell>
                          {money(row.walletTransferableBalance, row.currency)} / {money(row.ledgerTransferableBalance, row.currency)} /{" "}
                          <Typography component="span" color={compareDecimalAmounts(row.transferableDifference, "0") === 0 ? "success.main" : "error.main"}>
                            {money(row.transferableDifference, row.currency)}
                          </Typography>
                        </TableCell>
                        <TableCell>
                          {money(row.walletPromotionalBalance, row.currency)} / {money(row.ledgerPromotionalBalance, row.currency)} /{" "}
                          <Typography component="span" color={compareDecimalAmounts(row.promotionalDifference, "0") === 0 ? "success.main" : "error.main"}>
                            {money(row.promotionalDifference, row.currency)}
                          </Typography>
                        </TableCell>
                      </TableRow>
                    ))}
                    {!reconciliationPage?.content.length ? <TableRow><TableCell colSpan={3} align="center">{t("No wallets found.")}</TableCell></TableRow> : null}
                  </TableBody>
                </Table>
              </Box>
              <TablePagination
                component="div"
                count={reconciliationPage?.totalElements ?? 0}
                page={page}
                onPageChange={(_, nextPage) => setPage(nextPage)}
                rowsPerPage={pageSize}
                onRowsPerPageChange={(event) => {
                  setPageSize(Number(event.target.value));
                  setPage(0);
                }}
                rowsPerPageOptions={[25, 50, 100]}
              />
            </CardContent>
          </Card>
        ) : null}
        {tab === "journal-integrity" ? (
          <Card elevation={0} sx={{ border: 1, borderColor: "divider", borderRadius: 2 }}>
            <CardContent sx={{ p: 0 }}>
              {integrityPage?.totalElements ? (
                <Alert severity="error">
                  {t("{{count}} unbalanced or line-less real journal(s) require investigation.", {
                    count: integrityPage.totalElements,
                  })}
                </Alert>
              ) : null}
              {integrityQuery.isRefetchError ? <Alert severity="error">{t("Journal integrity could not be refreshed.")}</Alert> : null}
              <Box sx={{ overflowX: "auto" }}>
                <Table size="small" aria-label={t("Journal integrity exceptions")}>
                  <TableHead><TableRow>
                    <TableCell>{t("Journal")}</TableCell>
                    <TableCell>{t("Source / event")}</TableCell>
                    <TableCell>{t("Lines")}</TableCell>
                    <TableCell align="right">{t("Debits")}</TableCell>
                    <TableCell align="right">{t("Credits")}</TableCell>
                    <TableCell>{t("Exception")}</TableCell>
                  </TableRow></TableHead>
                  <TableBody>
                    {(integrityPage?.content ?? []).map((item) => (
                      <TableRow key={item.journalId} data-testid={`journal-integrity-${item.journalId}`}>
                        <TableCell>#{item.journalId}</TableCell>
                        <TableCell>{item.sourceType} #{item.sourceId}<Typography variant="caption" display="block">{item.eventType}</Typography></TableCell>
                        <TableCell>{item.lineCount}</TableCell>
                        <TableCell align="right">{money(item.totalDebits, item.currency)}</TableCell>
                        <TableCell align="right">{money(item.totalCredits, item.currency)}</TableCell>
                        <TableCell>{item.exceptionReason}{item.synthetic ? <Chip label={t("Synthetic QA")} color="warning" size="small" sx={{ ml: 1 }} /> : null}</TableCell>
                      </TableRow>
                    ))}
                    {!integrityPage?.content.length ? <TableRow><TableCell colSpan={6} align="center">{t("No journal integrity exceptions found.")}</TableCell></TableRow> : null}
                  </TableBody>
                </Table>
              </Box>
              <TablePagination
                component="div"
                count={integrityPage?.totalElements ?? 0}
                page={page}
                onPageChange={(_, nextPage) => setPage(nextPage)}
                rowsPerPage={pageSize}
                onRowsPerPageChange={(event) => {
                  setPageSize(Number(event.target.value));
                  setPage(0);
                }}
                rowsPerPageOptions={[25, 50, 100]}
              />
            </CardContent>
          </Card>
        ) : null}
      </Stack>
      <Dialog
        open={selectedJournalId !== null}
        onClose={() => setSelectedJournalId(null)}
        fullWidth
        maxWidth="md"
      >
        <DialogTitle>{t("Journal detail")} #{selectedJournalId}</DialogTitle>
        <DialogContent>
          {detailQuery.isLoading ? <Typography>{t("Loading journal lines…")}</Typography> : null}
          {detailQuery.error ? <Alert severity="error">{t("Journal details could not be loaded.")}</Alert> : null}
          {detailQuery.data ? (
            <Stack spacing={2} sx={{ pt: 1 }}>
              {detailQuery.data.journal.synthetic ? (
                <Alert severity="warning">
                  {t("Synthetic QA journal: not bank evidence, real funds, or settlement.")}
                </Alert>
              ) : null}
              <Typography variant="body2">{detailQuery.data.journal.description}</Typography>
              <Typography variant="caption" color="text.secondary">
                {detailQuery.data.journal.sourceType} #{detailQuery.data.journal.sourceId} · {detailQuery.data.journal.eventType} · {formatEthiopianDateTime(detailQuery.data.journal.postedAt)}
              </Typography>
              <Box sx={{ overflowX: "auto" }}>
                <Table size="small" aria-label={t("Journal lines")}>
                  <TableHead><TableRow>
                    <TableCell>{t("Account")}</TableCell><TableCell>{t("Wallet owner")}</TableCell>
                    <TableCell align="right">{t("Debit")}</TableCell><TableCell align="right">{t("Credit")}</TableCell>
                  </TableRow></TableHead>
                  <TableBody>{detailQuery.data.lines.map((line) => (
                    <TableRow key={line.lineNumber}>
                      <TableCell>{line.accountCode}<Typography variant="caption" display="block" color="text.secondary">{line.accountName}</Typography></TableCell>
                      <TableCell>{line.walletOwnerId ?? "—"}</TableCell>
                      <TableCell align="right">{money(line.debitAmount, line.currency)}</TableCell>
                      <TableCell align="right">{money(line.creditAmount, line.currency)}</TableCell>
                    </TableRow>
                  ))}</TableBody>
                </Table>
              </Box>
            </Stack>
          ) : null}
        </DialogContent>
      </Dialog>
    </AdminTablePage>
  );
}
