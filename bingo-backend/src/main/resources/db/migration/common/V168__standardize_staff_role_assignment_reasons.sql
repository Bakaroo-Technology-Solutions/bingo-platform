alter table staff_role_access_requests
    add column reason_code varchar(40) null after reason,
    add column reason_details varchar(500) null after reason_code,
    add constraint chk_staff_role_access_requests_reason_code check (
        reason_code is null or reason_code in (
            'NEW_STAFF_ONBOARDING',
            'RESPONSIBILITY_CHANGE',
            'ADDITIONAL_RESPONSIBILITIES',
            'DEPARTMENT_TRANSFER',
            'PROMOTION',
            'ACCESS_CORRECTION',
            'PERIODIC_ACCESS_REVIEW',
            'SECURITY_COMPLIANCE',
            'STAFF_OFFBOARDING',
            'OTHER'
        )
    ),
    add constraint chk_staff_role_access_requests_other_details check (
        reason_code is null or reason_code <> 'OTHER'
        or nullif(trim(reason_details), '') is not null
    );
