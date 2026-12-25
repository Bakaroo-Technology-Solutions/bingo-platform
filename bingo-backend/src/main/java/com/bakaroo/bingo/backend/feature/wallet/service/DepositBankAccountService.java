package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PlayerDepositReceivingAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountAuditEntryResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountCreateRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountManagementResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.ReceivingAccountUpdateRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Map;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositBankAccountService {
    private static final String SELECT_COLUMNS = "id, bank_name, payment_provider_code, masked_account_number, account_holder_name, currency, active, player_deposits_enabled, gateway_assignment_enabled, configuration_version, created_at, updated_at";
    private final JdbcTemplate jdbc;
    private final byte[] encryptionKey;
    private final AuditLogService audit;
    private final PaymentGatewayProviderCatalogService providerCatalog;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private final SecureRandom secureRandom = new SecureRandom();

    public DepositBankAccountService(JdbcTemplate jdbc,
            @Value("${app.wallet.bank-account-encryption-key:}") String encodedKey,
            AuditLogService audit,
            PaymentGatewayProviderCatalogService providerCatalog,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.providerCatalog = providerCatalog;
        this.staffAuthorization = staffAuthorization;
        byte[] parsed = new byte[0];
        if (encodedKey != null && !encodedKey.isBlank()) {
            try {
                parsed = Base64.getDecoder().decode(encodedKey.trim());
            } catch (IllegalArgumentException exception) {
                throw new IllegalStateException("Bank account encryption key must be Base64", exception);
            }
            if (parsed.length != 32) {
                throw new IllegalStateException("Bank account encryption key must decode to 32 bytes");
            }
        }
        this.encryptionKey = parsed;
    }

    @Transactional
    public DepositBankAccountResponse create(BingoUserPrincipal principal, DepositBankAccountRequest request) {
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE);
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        if (!"ETB".equals(request.currency())) {
            throw new BadRequestException("UNSUPPORTED_CURRENCY", "Deposit receiving accounts must use ETB");
        }
        String normalized = request.accountNumber().replaceAll("[ -]", "");
        String providerCode = PaymentGatewayProviderCatalog.providerCodeForReceivingAccount(request.bankName());
        if (providerCode != null) {
            throw new ConflictException("PROVIDER_AWARE_CREATION_REQUIRED",
                    "Create provider-linked accounts through receiving account management");
        }
        String encrypted = encrypt(normalized);
        String masked = "••••" + normalized.substring(Math.max(0, normalized.length() - 4));
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_receiving_bank_accounts
                (bank_name, payment_provider_code, account_number_ciphertext, masked_account_number, account_holder_name, currency,
                 active, created_by_user_id, updated_by_user_id, created_at, updated_at)
                values (?, ?, ?, ?, ?, 'ETB', true, ?, ?, ?, ?)
                """, request.bankName().trim(), providerCode, encrypted, masked, request.accountHolderName().trim(),
                principal.getUser().getId(), principal.getUser().getId(), Timestamp.from(now), Timestamp.from(now));
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        return find(id);
    }

    @Transactional
    public TelebirrDepositAccountResponse createTelebirrRecipient(
            BingoUserPrincipal principal, TelebirrDepositAccountRequest request) {
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE);
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        String phoneNumber = normalizeTelebirrPhone(request.phoneNumber());
        var provider = providerCatalog.get("TELEBIRR");
        validateProviderCurrency(provider, "ETB");
        boolean gatewayAssignmentEnabled = provider.gatewayEnrollmentSupported();
        validateOperationalFlags(provider, true, true, gatewayAssignmentEnabled);
        ensureFingerprints("TELEBIRR");
        String fingerprint = fingerprint("TELEBIRR", phoneNumber);
        if (jdbc.queryForObject("""
                select count(*) from deposit_receiving_bank_accounts
                where payment_provider_code='TELEBIRR' and account_identifier_fingerprint=?
                """, Integer.class, fingerprint) > 0) {
            throw new ConflictException("RECEIVING_ACCOUNT_ALREADY_EXISTS",
                    "A receiving account with this provider identifier already exists");
        }
        String encrypted = encrypt(phoneNumber);
        String masked = "••••" + phoneNumber.substring(Math.max(0, phoneNumber.length() - 4));
        Instant now = Instant.now();
        try {
            jdbc.update("""
                    insert into deposit_receiving_bank_accounts
                    (bank_name, payment_provider_code, account_number_ciphertext, masked_account_number, account_holder_name, currency,
                     active, player_deposits_enabled, gateway_assignment_enabled, account_identifier_fingerprint,
                     configuration_version, created_by_user_id, updated_by_user_id, created_at, updated_at)
                    values ('Telebirr', 'TELEBIRR', ?, ?, ?, 'ETB', true, true, ?, ?, 1, ?, ?, ?, ?)
                    """, encrypted, masked, request.fullName().trim(), gatewayAssignmentEnabled, fingerprint,
                    principal.getUser().getId(),
                    principal.getUser().getId(), Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("RECEIVING_ACCOUNT_ALREADY_EXISTS",
                    "A receiving account with this provider identifier already exists");
        }
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        audit.record(principal.getUser(), "RECEIVING_ACCOUNT_CREATED", "DEPOSIT_RECEIVING_ACCOUNT", id,
                "Created through legacy Telebirr account endpoint", null, Map.of(
                        "paymentProviderCode", "TELEBIRR",
                        "currency", "ETB",
                        "active", true,
                        "playerDepositsEnabled", true,
                        "gatewayAssignmentEnabled", true));
        return findTelebirrRecipient(id);
    }

    @Transactional(readOnly = true)
    public List<ReceivingAccountManagementResponse> managedAccounts() {
        return jdbc.query(managementSelect() + " order by a.id desc",
                (rs, row) -> mapManagedAccount(rs, List.of()));
    }

    @Transactional(readOnly = true)
    public ReceivingAccountManagementResponse managedAccount(Long id) {
        ReceivingAccountManagementResponse account = jdbc.query(managementSelect() + " where a.id=?",
                (rs, row) -> mapManagedAccount(rs, List.of()), id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found"));
        return withAuditHistory(account, auditHistory(id));
    }

    @Transactional
    public ReceivingAccountManagementResponse createManaged(
            BingoUserPrincipal principal, ReceivingAccountCreateRequest request) {
        User actor = requirePermission(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE);
        if (request.active() || request.playerDepositsEnabled() || request.gatewayAssignmentEnabled()) {
            requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        }
        String providerCode = request.paymentProviderCode().trim().toUpperCase(java.util.Locale.ROOT);
        var provider = providerCatalog.get(providerCode);
        String currency = request.currency().trim().toUpperCase(java.util.Locale.ROOT);
        validateProviderCurrency(provider, currency);
        validateOperationalFlags(provider, request.active(),
                request.playerDepositsEnabled(), request.gatewayAssignmentEnabled());
        String identifier = normalizeIdentifier(providerCode, request.accountIdentifier());
        ensureFingerprints(providerCode);
        String fingerprint = fingerprint(providerCode, identifier);
        if (jdbc.queryForObject("""
                select count(*) from deposit_receiving_bank_accounts
                where payment_provider_code=? and account_identifier_fingerprint=?
                """, Integer.class, providerCode, fingerprint) > 0) {
            throw new ConflictException("RECEIVING_ACCOUNT_ALREADY_EXISTS",
                    "A receiving account with this provider identifier already exists");
        }
        Instant now = Instant.now();
        try {
            jdbc.update("""
                    insert into deposit_receiving_bank_accounts
                        (bank_name, payment_provider_code, account_type, internal_description,
                         account_number_ciphertext, masked_account_number, account_holder_name, currency,
                         active, player_deposits_enabled, gateway_assignment_enabled, configuration_version,
                         account_identifier_fingerprint, created_by_user_id, updated_by_user_id, created_at, updated_at)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?, ?)
                    """, provider.displayName(), providerCode, blankToNull(request.accountType()),
                    blankToNull(request.internalDescription()), encrypt(identifier), mask(identifier),
                    request.accountHolderName().trim(), currency, request.active(),
                    request.playerDepositsEnabled(), request.gatewayAssignmentEnabled(), fingerprint,
                    actor.getId(), actor.getId(), Timestamp.from(now), Timestamp.from(now));
        } catch (DuplicateKeyException exception) {
            throw new ConflictException("RECEIVING_ACCOUNT_ALREADY_EXISTS",
                    "A receiving account with this provider identifier already exists");
        }
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        audit.record(actor, "RECEIVING_ACCOUNT_CREATED", "DEPOSIT_RECEIVING_ACCOUNT", id,
                request.reason().trim(), null, Map.of(
                        "paymentProviderCode", providerCode,
                        "currency", currency,
                        "active", request.active(),
                        "playerDepositsEnabled", request.playerDepositsEnabled(),
                        "gatewayAssignmentEnabled", request.gatewayAssignmentEnabled()));
        return managedAccount(id);
    }

    @Transactional
    public ReceivingAccountManagementResponse updateManaged(
            BingoUserPrincipal principal, Long id, ReceivingAccountUpdateRequest request) {
        return updateManaged(principal, id, request, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE);
    }

    private ReceivingAccountManagementResponse updateManaged(
            BingoUserPrincipal principal, Long id, ReceivingAccountUpdateRequest request,
            StaffPermission permission) {
        User actor = requirePermission(principal, permission);
        DepositBankAccountResponse current = jdbc.query(
                "select " + SELECT_COLUMNS + " from deposit_receiving_bank_accounts where id=? for update",
                this::map, id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found"));
        boolean enablesOperationalFlag = request.active() && !current.active()
                || request.playerDepositsEnabled() && !current.playerDepositsEnabled()
                || request.gatewayAssignmentEnabled() && !current.gatewayAssignmentEnabled();
        if (enablesOperationalFlag && permission != StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE) {
            requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        }
        if (request.expectedConfigurationVersion() != current.configurationVersion()) {
            throw new ConflictException("RECEIVING_ACCOUNT_CONFIGURATION_CHANGED",
                    "Receiving account settings changed; refresh before saving");
        }
        if (current.paymentProviderCode() == null) {
            throw new ConflictException("RECEIVING_ACCOUNT_PROVIDER_REQUIRED",
                    "Assign a registered payment provider by creating a new receiving account");
        }
        var provider = providerCatalog.get(current.paymentProviderCode());
        validateOperationalFlags(provider, request.active(),
                request.playerDepositsEnabled(), request.gatewayAssignmentEnabled());
        int activeAssignments = countActiveAssignments(id);
        if (activeAssignments > 0 && (!request.active() || !request.gatewayAssignmentEnabled())) {
            throw new ConflictException("RECEIVING_ACCOUNT_HAS_ASSIGNED_DEVICES",
                    "Reassign or suspend assigned gateway devices before deactivating this account or disabling gateway assignment");
        }
        Instant now = Instant.now();
        int updated = jdbc.update("""
                update deposit_receiving_bank_accounts
                set internal_description=?, active=?, player_deposits_enabled=?, gateway_assignment_enabled=?,
                    configuration_version=configuration_version+1, updated_by_user_id=?, updated_at=?
                where id=? and configuration_version=?
                """, blankToNull(request.internalDescription()), request.active(),
                request.playerDepositsEnabled(), request.gatewayAssignmentEnabled(), actor.getId(),
                Timestamp.from(now), id, request.expectedConfigurationVersion());
        if (updated != 1) {
            throw new ConflictException("RECEIVING_ACCOUNT_CONFIGURATION_CHANGED",
                    "Receiving account settings changed; refresh before saving");
        }
        audit.record(actor, "RECEIVING_ACCOUNT_UPDATED", "DEPOSIT_RECEIVING_ACCOUNT", id,
                request.reason().trim(), null, Map.of(
                        "previousActive", current.active(),
                        "active", request.active(),
                        "previousPlayerDepositsEnabled", current.playerDepositsEnabled(),
                        "playerDepositsEnabled", request.playerDepositsEnabled(),
                        "previousGatewayAssignmentEnabled", current.gatewayAssignmentEnabled(),
                        "gatewayAssignmentEnabled", request.gatewayAssignmentEnabled(),
                        "configurationVersion", request.expectedConfigurationVersion() + 1));
        return managedAccount(id);
    }

    @Transactional(readOnly = true)
    public List<TelebirrDepositAccountResponse> telebirrRecipients() {
        return jdbc.query("""
                select id, account_number_ciphertext, account_holder_name, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where payment_provider_code='TELEBIRR'
                order by id
                """, this::mapTelebirrRecipient);
    }

    @Transactional
    public TelebirrDepositAccountResponse setTelebirrRecipientEnabled(
            BingoUserPrincipal principal, Long id, boolean enabled) {
        DepositBankAccountResponse current = findTelebirrForUpdate(id);
        ReceivingAccountManagementResponse managed = managedAccount(id);
        updateManaged(principal, id, new ReceivingAccountUpdateRequest(
                current.configurationVersion(), managed.internalDescription(), enabled, enabled,
                enabled && current.gatewayAssignmentEnabled(),
                "Updated through legacy Telebirr account endpoint"),
                StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        return findTelebirrRecipient(id);
    }

    @Transactional
    public DepositBankAccountResponse updateActiveStatus(BingoUserPrincipal principal, Long id, boolean active) {
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        DepositBankAccountResponse current = findForUpdate(id);
        if (current.paymentProviderCode() != null) {
            ReceivingAccountManagementResponse managed = managedAccount(id);
            updateManaged(principal, id, new ReceivingAccountUpdateRequest(
                    current.configurationVersion(), managed.internalDescription(), active,
                    active && current.playerDepositsEnabled(), active && current.gatewayAssignmentEnabled(),
                    "Updated through legacy receiving account endpoint"),
                    StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
            return find(id);
        }
        updateLegacyStatus(principal, current, active, current.playerDepositsEnabled());
        return find(id);
    }

    @Transactional
    public DepositBankAccountResponse updatePlayerDepositEligibility(BingoUserPrincipal principal, Long id,
            boolean enabled) {
        requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_MANAGE);
        if (enabled) {
            requireAuthorizedStaff(principal, StaffPermission.GATEWAY_RECEIVING_ACCOUNT_ACTIVATE);
        }
        DepositBankAccountResponse account = findForUpdate(id);
        if (enabled && !account.active()) {
            throw new ConflictException("DEPOSIT_BANK_ACCOUNT_INACTIVE",
                    "An inactive receiving account cannot accept player deposits");
        }
        if (enabled && account.paymentProviderCode() == null) {
            throw new ConflictException("PAYMENT_PROVIDER_REQUIRED",
                    "A receiving account must have an operational provider before player deposits can be enabled");
        }
        if (account.paymentProviderCode() != null) {
            ReceivingAccountManagementResponse managed = managedAccount(id);
            updateManaged(principal, id, new ReceivingAccountUpdateRequest(
                    account.configurationVersion(), managed.internalDescription(), account.active(),
                    enabled, account.gatewayAssignmentEnabled(),
                    "Updated through legacy receiving account endpoint"));
            return find(id);
        } else {
            updateLegacyStatus(principal, account, account.active(), enabled);
        }
        return find(id);
    }

    @Transactional(readOnly = true)
    public List<DepositBankAccountResponse> activeAccounts() {
        return jdbc.query("select " + SELECT_COLUMNS + " from deposit_receiving_bank_accounts where active=true order by bank_name, id",
                this::map);
    }

    @Transactional(readOnly = true)
    public List<PlayerDepositReceivingAccountResponse> playerEligibleAccounts(String currency) {
        return jdbc.query("""
                select a.id, a.payment_provider_code, p.display_name, a.account_number_ciphertext,
                       a.account_holder_name, a.currency, p.integration_status,
                       p.administratively_enabled, p.deposits_available
                from deposit_receiving_bank_accounts a
                join payment_provider_registry p on p.provider_code=a.payment_provider_code
                where a.active=true and a.player_deposits_enabled=true and a.currency=?
                  and p.integration_status='READY' and p.administratively_enabled=true
                  and p.deposits_available=true
                order by p.display_name, a.account_holder_name, a.id
                """, (rs, row) -> {
                    String providerCode = rs.getString("payment_provider_code");
                    if (!PaymentGatewayProviderCatalog.supportsPlayerDeposits(providerCode)) {
                        return null;
                    }
                    return new PlayerDepositReceivingAccountResponse(rs.getLong("id"),
                            rs.getString("display_name"), decrypt(rs.getString("account_number_ciphertext")),
                            rs.getString("account_holder_name"), rs.getString("currency"), providerCode);
                }, currency).stream().filter(java.util.Objects::nonNull).toList();
    }

    @Transactional(readOnly = true)
    public List<DepositBankAccountResponse> allAccounts() {
        return jdbc.query("select " + SELECT_COLUMNS + " from deposit_receiving_bank_accounts order by id", this::map);
    }

    @Transactional(readOnly = true)
    public DepositBankAccountResponse requireActive(Long id, String currency) {
        DepositBankAccountResponse account = find(id);
        if (!account.active()) throw new ConflictException("DEPOSIT_BANK_ACCOUNT_INACTIVE", "Receiving bank account is inactive");
        if (!account.currency().equalsIgnoreCase(currency)) {
            throw new BadRequestException("CURRENCY_MISMATCH", "Receiving bank account currency must match the deposit currency");
        }
        if (!account.playerDepositsEnabled()) {
            throw new ConflictException("DEPOSIT_BANK_ACCOUNT_NOT_ELIGIBLE",
                    "Receiving bank account is not enabled for player deposits");
        }
        if (account.paymentProviderCode() == null
                || !PaymentGatewayProviderCatalog.supportsPlayerDeposits(account.paymentProviderCode())) {
            throw new ConflictException("PAYMENT_PROVIDER_NOT_INTEGRATED",
                    "The receiving account's payment provider is not available for player deposits");
        }
        var provider = providerCatalog.get(account.paymentProviderCode());
        if (!provider.playerDepositSupported()) {
            throw new ConflictException("PAYMENT_PROVIDER_NOT_AVAILABLE",
                    "The receiving account's payment provider is not currently available for player deposits");
        }
        return account;
    }

    @Transactional(readOnly = true)
    public DepositBankAccountResponse requireConfigured(Long id, String currency) {
        DepositBankAccountResponse account = find(id);
        if (!account.currency().equalsIgnoreCase(currency)) {
            throw new BadRequestException("CURRENCY_MISMATCH",
                    "Receiving bank account currency must match the bank transaction currency");
        }
        return account;
    }

    @Transactional(readOnly = true)
    public DepositBankAccountResponse find(Long id) {
        return jdbc.query("select " + SELECT_COLUMNS + " from deposit_receiving_bank_accounts where id=?",
                this::map, id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found"));
    }

    private DepositBankAccountResponse findForUpdate(Long id) {
        return jdbc.query("select " + SELECT_COLUMNS + " from deposit_receiving_bank_accounts where id=? for update",
                this::map, id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found"));
    }

    private DepositBankAccountResponse findTelebirrForUpdate(Long id) {
        DepositBankAccountResponse account = findForUpdate(id);
        if (!"TELEBIRR".equals(account.paymentProviderCode())) {
            throw new NotFoundException("TELEBIRR_RECIPIENT_NOT_FOUND", "Telebirr receiving number not found");
        }
        return account;
    }

    private void updateLegacyStatus(
            BingoUserPrincipal principal, DepositBankAccountResponse current,
            boolean active, boolean playerDepositsEnabled) {
        Instant now = Instant.now();
        int updated = jdbc.update("""
                update deposit_receiving_bank_accounts
                set active=?, player_deposits_enabled=?, configuration_version=configuration_version+1,
                    updated_by_user_id=?, updated_at=?
                where id=? and configuration_version=?
                """, active, playerDepositsEnabled, principal.getUser().getId(), Timestamp.from(now),
                current.id(), current.configurationVersion());
        if (updated != 1) {
            throw new ConflictException("RECEIVING_ACCOUNT_CONFIGURATION_CHANGED",
                    "Receiving account settings changed; refresh before saving");
        }
        audit.record(principal.getUser(), "RECEIVING_ACCOUNT_UPDATED", "DEPOSIT_RECEIVING_ACCOUNT",
                current.id(), "Updated through legacy receiving account endpoint", null, Map.of(
                        "previousActive", current.active(),
                        "active", active,
                        "previousPlayerDepositsEnabled", current.playerDepositsEnabled(),
                        "playerDepositsEnabled", playerDepositsEnabled,
                        "configurationVersion", current.configurationVersion() + 1));
    }

    @Transactional(readOnly = true)
    public TelebirrDepositAccountResponse findTelebirrRecipient(Long id) {
        return jdbc.query("""
                select id, account_number_ciphertext, account_holder_name, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where id=? and payment_provider_code='TELEBIRR'
                """, this::mapTelebirrRecipient, id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "TELEBIRR_RECIPIENT_NOT_FOUND", "Telebirr receiving number not found"));
    }

    private String encrypt(String value) {
        if (encryptionKey.length != 32) {
            throw new ConflictException("BANK_ACCOUNT_ENCRYPTION_NOT_CONFIGURED",
                    "Receiving bank account management is unavailable until encryption is configured");
        }
        byte[] iv = new byte[12];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            byte[] ciphertext = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + ciphertext.length)
                    .put(iv).put(ciphertext).array());
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Unable to protect receiving bank account number", exception);
        }
    }

    private String decrypt(String encoded) {
        if (encryptionKey.length != 32) {
            throw new ConflictException("BANK_ACCOUNT_ENCRYPTION_NOT_CONFIGURED",
                    "Deposit instructions are unavailable until bank account encryption is configured");
        }
        try {
            ByteBuffer payload = ByteBuffer.wrap(Base64.getDecoder().decode(encoded));
            byte[] iv = new byte[12];
            payload.get(iv);
            byte[] ciphertext = new byte[payload.remaining()];
            payload.get(ciphertext);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(encryptionKey, "AES"), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (GeneralSecurityException | IllegalArgumentException exception) {
            throw new IllegalStateException("Unable to read protected deposit instructions", exception);
        }
    }

    private DepositBankAccountResponse map(ResultSet rs, int row) throws SQLException {
        return new DepositBankAccountResponse(rs.getLong("id"), rs.getString("bank_name"),
                rs.getString("payment_provider_code"), rs.getString("masked_account_number"),
                rs.getString("account_holder_name"),
                rs.getString("currency"), rs.getBoolean("active"), rs.getBoolean("player_deposits_enabled"),
                rs.getBoolean("gateway_assignment_enabled"), rs.getInt("configuration_version"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private TelebirrDepositAccountResponse mapTelebirrRecipient(ResultSet rs, int row) throws SQLException {
        return new TelebirrDepositAccountResponse(
                rs.getLong("id"),
                "TELEBIRR",
                rs.getString("account_holder_name"),
                decrypt(rs.getString("account_number_ciphertext")),
                rs.getBoolean("active"),
                rs.getBoolean("player_deposits_enabled"));
    }

    private String normalizeTelebirrPhone(String value) {
        String normalized = value.trim().replaceAll("[ -]", "");
        String digits = normalized.startsWith("+") ? normalized.substring(1) : normalized;
        if (!digits.matches("\\d{9,15}")) {
            throw new BadRequestException(
                    "INVALID_TELEBIRR_PHONE_NUMBER",
                    "Telebirr phone numbers must contain 9 to 15 digits");
        }
        return normalized;
    }

    private String managementSelect() {
        return """
                select a.id, a.payment_provider_code, coalesce(p.display_name, a.bank_name) provider_name,
                       p.integration_status, p.administratively_enabled, p.deposits_available,
                       coalesce(json_contains(p.supported_integration_methods, json_quote('SMS_GATEWAY')), false)
                           gateway_method_supported,
                       a.account_type, a.account_holder_name, a.masked_account_number, a.currency,
                       a.internal_description, a.active, a.player_deposits_enabled,
                       a.gateway_assignment_enabled, a.configuration_version,
                       (select count(*) from payment_gateway_devices d
                        where d.receiving_bank_account_id=a.id and d.status<>'REVOKED') assigned_device_count,
                       (select count(*) from payment_gateway_events e
                        where e.receiving_bank_account_id=a.id and e.event_kind='PAYMENT') payment_event_count,
                       (select count(*) from payment_gateway_events e
                        where e.receiving_bank_account_id=a.id and e.event_kind='PAYMENT'
                          and e.ingestion_status='ACCEPTED' and e.matching_status='UNMATCHED')
                           unmatched_payment_event_count,
                       (select count(*) from deposit_claims c
                        where c.receiving_bank_account_id=a.id) deposit_claim_count,
                       (select max(e.backend_received_at) from payment_gateway_events e
                        where e.receiving_bank_account_id=a.id and e.event_kind='PAYMENT') last_payment_event_at,
                       a.created_at, a.updated_at
                from deposit_receiving_bank_accounts a
                left join payment_provider_registry p on p.provider_code=a.payment_provider_code
                """;
    }

    private ReceivingAccountManagementResponse mapManagedAccount(
            ResultSet rs, List<ReceivingAccountAuditEntryResponse> history) throws SQLException {
        String providerCode = rs.getString("payment_provider_code");
        boolean implemented = PaymentGatewayProviderCatalog.supportsPlayerDeposits(providerCode)
                || PaymentGatewayProviderCatalog.supportsGatewayEnrollment(providerCode);
        boolean ready = implemented && "READY".equals(rs.getString("integration_status"))
                && rs.getBoolean("administratively_enabled");
        boolean depositsAvailable = ready && rs.getBoolean("deposits_available")
                && PaymentGatewayProviderCatalog.supportsPlayerDeposits(providerCode);
        boolean gatewayAvailable = ready && rs.getBoolean("gateway_method_supported")
                && PaymentGatewayProviderCatalog.supportsGatewayEnrollment(providerCode);
        String integrationStatus = implemented && rs.getString("integration_status") != null
                ? rs.getString("integration_status") : "NOT_INTEGRATED";
        Timestamp lastEvent = rs.getTimestamp("last_payment_event_at");
        return new ReceivingAccountManagementResponse(
                rs.getLong("id"),
                providerCode,
                rs.getString("provider_name"),
                integrationStatus,
                depositsAvailable,
                gatewayAvailable,
                rs.getString("account_type"),
                rs.getString("account_holder_name"),
                rs.getString("masked_account_number"),
                rs.getString("currency"),
                rs.getString("internal_description"),
                rs.getBoolean("active"),
                rs.getBoolean("player_deposits_enabled"),
                rs.getBoolean("gateway_assignment_enabled"),
                rs.getInt("configuration_version"),
                rs.getInt("assigned_device_count"),
                rs.getLong("payment_event_count"),
                rs.getLong("unmatched_payment_event_count"),
                rs.getLong("deposit_claim_count"),
                lastEvent == null ? null : lastEvent.toInstant(),
                instant(rs, "created_at"),
                instant(rs, "updated_at"),
                history);
    }

    private static ReceivingAccountManagementResponse withAuditHistory(
            ReceivingAccountManagementResponse account,
            List<ReceivingAccountAuditEntryResponse> history) {
        return new ReceivingAccountManagementResponse(
                account.id(), account.paymentProviderCode(), account.providerName(), account.integrationStatus(),
                account.providerDepositsAvailable(), account.providerGatewayEnrollmentSupported(),
                account.accountType(), account.accountHolderName(), account.maskedAccountNumber(), account.currency(),
                account.internalDescription(), account.active(), account.playerDepositsEnabled(),
                account.gatewayAssignmentEnabled(), account.configurationVersion(), account.assignedDeviceCount(),
                account.paymentEventCount(), account.unmatchedPaymentEventCount(), account.depositClaimCount(),
                account.lastPaymentEventAt(), account.createdAt(), account.updatedAt(), history);
    }

    private List<ReceivingAccountAuditEntryResponse> auditHistory(Long accountId) {
        return jdbc.query("""
                select l.id, l.action, u.display_name actor_display_name, l.reason, l.created_at
                from audit_log_entries l
                left join users u on u.id=l.actor_user_id
                where l.target_type='DEPOSIT_RECEIVING_ACCOUNT' and l.target_id=?
                order by l.created_at desc, l.id desc
                limit 50
                """, (rs, row) -> new ReceivingAccountAuditEntryResponse(
                rs.getLong("id"), rs.getString("action"), rs.getString("actor_display_name"),
                rs.getString("reason"), instant(rs, "created_at")), accountId);
    }

    private int countActiveAssignments(Long accountId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from payment_gateway_devices
                where receiving_bank_account_id=? and status='ACTIVE'
                """, Integer.class, accountId);
        return count == null ? 0 : count;
    }

    private void validateProviderCurrency(
            com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderCatalogEntry provider,
            String currency) {
        if (!provider.supportedCurrencies().contains(currency)) {
            throw new BadRequestException("UNSUPPORTED_PROVIDER_CURRENCY",
                    "The payment provider registry does not authorize this currency");
        }
    }

    private void validateOperationalFlags(
            com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderCatalogEntry provider,
            boolean active, boolean playerDepositsEnabled, boolean gatewayAssignmentEnabled) {
        boolean ready = "READY".equals(provider.integrationStatus()) && provider.administrativelyEnabled();
        if ((active || playerDepositsEnabled || gatewayAssignmentEnabled) && !ready) {
            throw new ConflictException("PAYMENT_PROVIDER_NOT_OPERATIONAL",
                    "An unintegrated or disabled provider cannot be activated");
        }
        if (playerDepositsEnabled && (!active || !provider.playerDepositSupported())) {
            throw new ConflictException("PAYMENT_PROVIDER_DEPOSITS_UNAVAILABLE",
                    "Player deposits require an active account and an integrated provider with deposit support");
        }
        if (gatewayAssignmentEnabled && (!active || !provider.gatewayEnrollmentSupported())) {
            throw new ConflictException("PAYMENT_PROVIDER_GATEWAY_UNAVAILABLE",
                    "Gateway assignment requires an active account and a provider with gateway support");
        }
    }

    private String normalizeIdentifier(String providerCode, String value) {
        if ("TELEBIRR".equals(providerCode)) {
            return normalizeTelebirrPhone(value);
        }
        String normalized = value.trim().replaceAll("[\\s-]", "");
        if (normalized.length() < 4 || normalized.length() > 120
                || !normalized.matches("[A-Za-z0-9+()./]+")) {
            throw new BadRequestException("RECEIVING_ACCOUNT_IDENTIFIER_INVALID",
                    "Use a valid provider account identifier");
        }
        return normalized;
    }

    private void ensureFingerprints(String providerCode) {
        List<Map<String, Object>> accounts = jdbc.queryForList("""
                select id, account_number_ciphertext
                from deposit_receiving_bank_accounts
                where payment_provider_code=? and account_identifier_fingerprint is null
                for update
                """, providerCode);
        for (Map<String, Object> account : accounts) {
            long id = ((Number) account.get("id")).longValue();
            String accountNumber = decrypt((String) account.get("account_number_ciphertext"));
            String normalized = normalizeIdentifier(providerCode, accountNumber);
            jdbc.update("""
                    update deposit_receiving_bank_accounts
                    set account_identifier_fingerprint=?
                    where id=? and account_identifier_fingerprint is null
                    """, fingerprint(providerCode, normalized), id);
        }
    }

    private String fingerprint(String providerCode, String normalizedIdentifier) {
        if (encryptionKey.length != 32) {
            throw new ConflictException("BANK_ACCOUNT_ENCRYPTION_NOT_CONFIGURED",
                    "Receiving account management is unavailable until encryption is configured");
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update("receiving-account-fingerprint-v1".getBytes(StandardCharsets.UTF_8));
            byte[] derivedKey = digest.digest(encryptionKey);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(derivedKey, "HmacSHA256"));
            byte[] value = mac.doFinal((providerCode + "\0" + normalizedIdentifier)
                    .getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(value);
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Unable to fingerprint a receiving account identifier", failure);
        }
    }

    private static String mask(String value) {
        return "••••" + value.substring(Math.max(0, value.length() - 4));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private User requirePermission(BingoUserPrincipal principal, StaffPermission permission) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || !actor.isActive() || !actor.hasStaffPermission(permission)) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account with the required receiving-account permission is required");
        }
        staffAuthorization.requireCurrentPermission(principal, permission.name());
        return actor;
    }

    private Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private void requireAuthorizedStaff(BingoUserPrincipal principal, StaffPermission permission) {
        requirePermission(principal, permission);
    }
}
