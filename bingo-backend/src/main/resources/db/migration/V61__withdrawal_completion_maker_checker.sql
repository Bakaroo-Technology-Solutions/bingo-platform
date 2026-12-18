alter table wallet_withdrawal_requests
    drop check ck_withdrawal_status,
    add column completion_maker_user_id bigint null after reviewed_by,
    add column completion_submitted_at timestamp(6) null after completion_maker_user_id,
    add column completion_decision varchar(20) null after payment_evidence,
    add constraint fk_withdrawal_completion_maker
        foreign key (completion_maker_user_id) references users (id),
    add constraint ck_withdrawal_status
        check (status in ('PENDING', 'COMPLETION_PENDING', 'COMPLETED', 'REJECTED')),
    add constraint ck_withdrawal_checker_differs_from_maker
        check (completion_maker_user_id is null or reviewed_by is null
               or completion_maker_user_id <> reviewed_by),
    add constraint ck_withdrawal_completion_decision
        check (completion_decision is null or completion_decision in ('APPROVED', 'REJECTED'));
