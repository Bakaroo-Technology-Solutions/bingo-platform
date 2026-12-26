package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderReportImportRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderReportImportResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayProviderReportImportService {
    private static final String REQUEST_PATH = "/api/v1/admin/payment-gateway/provider-reports/import";

    private final JdbcTemplate jdbc;
    private final IdempotencyService idempotency;
    private final RequestHashService requestHashes;
    private final AuditLogService audit;
    private final DepositBankAccountService receivingAccounts;
    private final TelebirrReferenceNormalizer referenceNormalizer;

    public PaymentGatewayProviderReportImportService(JdbcTemplate jdbc, IdempotencyService idempotency,
            RequestHashService requestHashes, AuditLogService audit, DepositBankAccountService receivingAccounts,
            TelebirrReferenceNormalizer referenceNormalizer) {
        this.jdbc = jdbc;
        this.idempotency = idempotency;
        this.requestHashes = requestHashes;
        this.audit = audit;
        this.receivingAccounts = receivingAccounts;
        this.referenceNormalizer = referenceNormalizer;
    }

    @Transactional
    public IdempotentResult<PaymentGatewayProviderReportImportResponse> importReport(
            User actor, PaymentGatewayProviderReportImportRequest request, String idempotencyKey) {
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.GATEWAY_RECONCILIATION_MANAGE)) {
            throw new ConflictException("PAYMENT_GATEWAY_REPORT_IMPORT_AUTHORIZATION_REQUIRED",
                    "An active administrator is required to import provider evidence");
        }
        String requestHash = requestHashes.hash("POST", REQUEST_PATH, request);
        return idempotency.execute(actor.getId(), idempotencyKey, requestHash, UUID.randomUUID().toString(),
                HttpStatus.CREATED.value(), PaymentGatewayProviderReportImportResponse.class,
                () -> persist(actor, request, idempotencyKey, requestHash));
    }

    private PaymentGatewayProviderReportImportResponse persist(User actor,
            PaymentGatewayProviderReportImportRequest request, String idempotencyKey, String requestHash) {
        Instant coverageStart = request.coverageStart();
        Instant coverageEnd = request.coverageEnd();
        if (!coverageEnd.isAfter(coverageStart)) {
            throw new BadRequestException("INVALID_PROVIDER_REPORT_COVERAGE",
                    "Provider report coverage end must be after its start");
        }
        receivingAccounts.requireConfigured(request.receivingBankAccountId(), "ETB");
        Long telebirrAccount = jdbc.queryForObject("""
                select count(*) from deposit_receiving_bank_accounts
                where id=? and payment_provider_code='TELEBIRR' and currency='ETB'
                """, Long.class, request.receivingBankAccountId());
        if (telebirrAccount == null || telebirrAccount != 1L) {
            throw new BadRequestException("PROVIDER_REPORT_ACCOUNT_NOT_TELEBIRR",
                    "Provider reports can only be imported for an authorized Telebirr receiving account");
        }
        List<NormalizedTransaction> transactions = request.transactions().stream()
                .map(transaction -> normalize(transaction, coverageStart, coverageEnd))
                .toList();
        Map<TransactionKey, NormalizedTransaction> uniqueTransactions = new HashMap<>();
        for (NormalizedTransaction transaction : transactions) {
            TransactionKey key = new TransactionKey(transaction.reference(), transaction.eventKind(),
                    transaction.direction());
            NormalizedTransaction previous = uniqueTransactions.putIfAbsent(key, transaction);
            if (previous != null) {
                boolean exactDuplicate = previous.amount().compareTo(transaction.amount()) == 0
                        && Objects.equals(previous.currency(), transaction.currency())
                        && Objects.equals(previous.transactionAt(), transaction.transactionAt());
                throw new BadRequestException(exactDuplicate
                        ? "DUPLICATE_PROVIDER_REPORT_TRANSACTION"
                        : "CONFLICTING_PROVIDER_REPORT_TRANSACTION",
                        exactDuplicate
                                ? "A provider report cannot contain the same transaction more than once"
                                : "A provider report contains conflicting records for one transaction reference");
            }
        }
        Instant importedAt = Instant.now();
        try {
            jdbc.update("""
                    insert into payment_gateway_provider_report_imports
                        (receiving_bank_account_id, report_reference, idempotency_key,
                         request_fingerprint, coverage_start, coverage_end,
                         imported_by_user_id, imported_at, transaction_count)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, request.receivingBankAccountId(), request.reportReference().trim(), idempotencyKey,
                    requestHash, Timestamp.from(coverageStart), Timestamp.from(coverageEnd), actor.getId(),
                    Timestamp.from(importedAt), transactions.size());
        } catch (DataIntegrityViolationException conflict) {
            throw new ConflictException("PROVIDER_REPORT_ALREADY_IMPORTED",
                    "This report reference or idempotency key has already been imported");
        }
        Long importId = jdbc.queryForObject("select last_insert_id()", Long.class);
        for (int index = 0; index < transactions.size(); index++) {
            NormalizedTransaction transaction = transactions.get(index);
            jdbc.update("""
                    insert into payment_gateway_provider_report_rows
                        (import_id, source_row_number, normalized_transaction_reference, event_kind,
                         transaction_direction, amount, currency, provider_transaction_at, created_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, importId, index + 1, transaction.reference(), transaction.eventKind(),
                    transaction.direction(), transaction.amount(), transaction.currency(),
                    Timestamp.from(transaction.transactionAt()), Timestamp.from(importedAt));
        }
        audit.record(actor, "PAYMENT_GATEWAY_PROVIDER_REPORT_IMPORTED", "PAYMENT_GATEWAY_PROVIDER_REPORT",
                importId, "Authorized normalized official provider report imported", null,
                Map.of("receivingBankAccountId", request.receivingBankAccountId(),
                        "reportReference", request.reportReference().trim(),
                        "transactionCount", transactions.size(), "source", "OFFICIAL_PROVIDER_REPORT"));
        return new PaymentGatewayProviderReportImportResponse(importId, request.receivingBankAccountId(),
                request.reportReference().trim(), "OFFICIAL_PROVIDER_REPORT_NORMALIZED",
                coverageStart, coverageEnd, transactions.size(), importedAt);
    }

    private NormalizedTransaction normalize(PaymentGatewayProviderReportImportRequest.Transaction transaction,
            Instant coverageStart, Instant coverageEnd) {
        if (!"ETB".equals(transaction.currency())
                || transaction.transactionAt().isBefore(coverageStart)
                || !transaction.transactionAt().isBefore(coverageEnd)) {
            throw new BadRequestException("PROVIDER_REPORT_TRANSACTION_OUTSIDE_COVERAGE",
                    "Provider report transactions must use ETB and fall within the declared coverage window");
        }
        return new NormalizedTransaction(referenceNormalizer.normalize(transaction.transactionReference()),
                transaction.eventKind(), transaction.direction(), transaction.amount(), transaction.currency(),
                transaction.transactionAt());
    }

    private record NormalizedTransaction(String reference, String eventKind, String direction,
            java.math.BigDecimal amount, String currency, Instant transactionAt) {
    }

    private record TransactionKey(String reference, String eventKind, String direction) {
    }
}
