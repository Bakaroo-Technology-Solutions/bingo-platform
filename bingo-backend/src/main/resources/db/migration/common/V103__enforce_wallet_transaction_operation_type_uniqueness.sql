alter table wallet_transactions
    add constraint uk_wallet_transactions_operation_type
        unique (operation_id, transaction_type);
