-- V54 was introduced on parallel development histories with the same version
-- but two different provider/reference indexes. Normalize the older shape
-- forward without changing historical transfer references or reservations.

SET @has_provider_key = (
    SELECT COUNT(*)
    FROM information_schema.columns
    WHERE table_schema = DATABASE()
      AND table_name = 'wallet_withdrawal_requests'
      AND column_name = 'transfer_provider_key'
);
SET @provider_key_ddl = IF(
    @has_provider_key = 0,
    'ALTER TABLE wallet_withdrawal_requests ADD COLUMN transfer_provider_key VARCHAR(100) NULL',
    'SELECT 1'
);
PREPARE provider_key_stmt FROM @provider_key_ddl;
EXECUTE provider_key_stmt;
DEALLOCATE PREPARE provider_key_stmt;

UPDATE wallet_withdrawal_requests
SET transfer_provider_key = CASE
    WHEN destination_type = 'BANK' THEN UPPER(TRIM(bank_name))
    ELSE 'TELEBIRR'
END
WHERE status = 'COMPLETED'
  AND transfer_reference IS NOT NULL
  AND TRIM(transfer_reference) <> '';

SET @reference_index_columns = (
    SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'wallet_withdrawal_requests'
      AND index_name = 'uk_withdrawal_provider_transfer_reference'
);
SET @drop_reference_index_ddl = IF(
    @reference_index_columns IS NOT NULL
        AND @reference_index_columns <> 'transfer_provider_key,normalized_transfer_reference',
    'ALTER TABLE wallet_withdrawal_requests DROP INDEX uk_withdrawal_provider_transfer_reference',
    'SELECT 1'
);
PREPARE drop_reference_index_stmt FROM @drop_reference_index_ddl;
EXECUTE drop_reference_index_stmt;
DEALLOCATE PREPARE drop_reference_index_stmt;

SET @reference_index_columns = (
    SELECT GROUP_CONCAT(column_name ORDER BY seq_in_index SEPARATOR ',')
    FROM information_schema.statistics
    WHERE table_schema = DATABASE()
      AND table_name = 'wallet_withdrawal_requests'
      AND index_name = 'uk_withdrawal_provider_transfer_reference'
);
SET @create_reference_index_ddl = IF(
    @reference_index_columns IS NULL,
    'CREATE UNIQUE INDEX uk_withdrawal_provider_transfer_reference ON wallet_withdrawal_requests (transfer_provider_key, normalized_transfer_reference)',
    'SELECT 1'
);
PREPARE create_reference_index_stmt FROM @create_reference_index_ddl;
EXECUTE create_reference_index_stmt;
DEALLOCATE PREPARE create_reference_index_stmt;
