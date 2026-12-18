package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PlayerDepositReceivingAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositBankAccountService {
    private static final String SELECT_COLUMNS = "id, bank_name, masked_account_number, account_holder_name, currency, active, player_deposits_enabled, created_at, updated_at";
    private final JdbcTemplate jdbc;
    private final byte[] encryptionKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public DepositBankAccountService(JdbcTemplate jdbc,
            @Value("${app.wallet.bank-account-encryption-key:}") String encodedKey) {
        this.jdbc = jdbc;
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
        requireAuthorizedStaff(principal.getUser());
        if (!"ETB".equals(request.currency())) {
            throw new BadRequestException("UNSUPPORTED_CURRENCY", "Deposit receiving accounts must use ETB");
        }
        String normalized = request.accountNumber().replaceAll("[ -]", "");
        String encrypted = encrypt(normalized);
        String masked = "••••" + normalized.substring(Math.max(0, normalized.length() - 4));
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_receiving_bank_accounts
                (bank_name, account_number_ciphertext, masked_account_number, account_holder_name, currency,
                 active, created_by_user_id, updated_by_user_id, created_at, updated_at)
                values (?, ?, ?, ?, 'ETB', true, ?, ?, ?, ?)
                """, request.bankName().trim(), encrypted, masked, request.accountHolderName().trim(),
                principal.getUser().getId(), principal.getUser().getId(), Timestamp.from(now), Timestamp.from(now));
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        return find(id);
    }

    @Transactional
    public TelebirrDepositAccountResponse createTelebirrRecipient(
            BingoUserPrincipal principal, TelebirrDepositAccountRequest request) {
        requireAuthorizedStaff(principal.getUser());
        String phoneNumber = normalizeTelebirrPhone(request.phoneNumber());
        String encrypted = encrypt(phoneNumber);
        String masked = "••••" + phoneNumber.substring(Math.max(0, phoneNumber.length() - 4));
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_receiving_bank_accounts
                (bank_name, account_number_ciphertext, masked_account_number, account_holder_name, currency,
                 active, player_deposits_enabled, created_by_user_id, updated_by_user_id, created_at, updated_at)
                values ('Telebirr', ?, ?, ?, 'ETB', true, true, ?, ?, ?, ?)
                """, encrypted, masked, request.fullName().trim(), principal.getUser().getId(),
                principal.getUser().getId(), Timestamp.from(now), Timestamp.from(now));
        Long id = jdbc.queryForObject("select last_insert_id()", Long.class);
        return findTelebirrRecipient(id);
    }

    @Transactional(readOnly = true)
    public List<TelebirrDepositAccountResponse> telebirrRecipients() {
        return jdbc.query("""
                select id, account_number_ciphertext, account_holder_name, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where lower(bank_name)='telebirr'
                order by id
                """, this::mapTelebirrRecipient);
    }

    @Transactional
    public TelebirrDepositAccountResponse setTelebirrRecipientEnabled(
            BingoUserPrincipal principal, Long id, boolean enabled) {
        requireAuthorizedStaff(principal.getUser());
        findTelebirrRecipient(id);
        jdbc.update("""
                update deposit_receiving_bank_accounts
                set active=?, player_deposits_enabled=?, updated_by_user_id=?, updated_at=?
                where id=? and lower(bank_name)='telebirr'
                """, enabled, enabled, principal.getUser().getId(), Timestamp.from(Instant.now()), id);
        return findTelebirrRecipient(id);
    }

    @Transactional
    public DepositBankAccountResponse updateActiveStatus(BingoUserPrincipal principal, Long id, boolean active) {
        requireAuthorizedStaff(principal.getUser());
        int updated = jdbc.update("update deposit_receiving_bank_accounts set active=?, updated_by_user_id=?, updated_at=? where id=?",
                active, principal.getUser().getId(), Timestamp.from(Instant.now()), id);
        if (updated != 1) throw new NotFoundException("DEPOSIT_BANK_ACCOUNT_NOT_FOUND", "Receiving account not found");
        return find(id);
    }

    @Transactional
    public DepositBankAccountResponse updatePlayerDepositEligibility(BingoUserPrincipal principal, Long id,
            boolean enabled) {
        requireAuthorizedStaff(principal.getUser());
        DepositBankAccountResponse account = find(id);
        if (enabled && !account.active()) {
            throw new ConflictException("DEPOSIT_BANK_ACCOUNT_INACTIVE",
                    "An inactive receiving account cannot accept player deposits");
        }
        jdbc.update("""
                update deposit_receiving_bank_accounts
                set player_deposits_enabled=?, updated_by_user_id=?, updated_at=?
                where id=?
                """, enabled, principal.getUser().getId(), Timestamp.from(Instant.now()), id);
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
                select id, bank_name, account_number_ciphertext, account_holder_name, currency
                from deposit_receiving_bank_accounts
                where active=true and player_deposits_enabled=true and currency=? order by bank_name, id
                """, (rs, row) -> new PlayerDepositReceivingAccountResponse(rs.getLong("id"),
                rs.getString("bank_name"), decrypt(rs.getString("account_number_ciphertext")),
                rs.getString("account_holder_name"), rs.getString("currency")), currency);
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

    @Transactional(readOnly = true)
    public TelebirrDepositAccountResponse findTelebirrRecipient(Long id) {
        return jdbc.query("""
                select id, account_number_ciphertext, account_holder_name, active, player_deposits_enabled
                from deposit_receiving_bank_accounts
                where id=? and lower(bank_name)='telebirr'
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
                rs.getString("masked_account_number"), rs.getString("account_holder_name"),
                rs.getString("currency"), rs.getBoolean("active"), rs.getBoolean("player_deposits_enabled"),
                instant(rs, "created_at"), instant(rs, "updated_at"));
    }

    private TelebirrDepositAccountResponse mapTelebirrRecipient(ResultSet rs, int row) throws SQLException {
        return new TelebirrDepositAccountResponse(
                rs.getLong("id"),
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

    private Instant instant(ResultSet rs, String column) throws SQLException {
        return rs.getTimestamp(column).toInstant();
    }

    private void requireAuthorizedStaff(User user) {
        if ((!user.hasRole(UserRole.ADMIN) && !user.hasRole(UserRole.SUPPORT)) || !user.isActive()) {
            throw new ConflictException("FINANCE_AUTHORIZATION_REQUIRED", "An active authorized user is required");
        }
    }
}
