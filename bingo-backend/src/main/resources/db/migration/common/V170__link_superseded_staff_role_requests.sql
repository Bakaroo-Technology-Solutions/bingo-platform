alter table staff_role_access_requests
    add column superseded_by_request_id bigint null;

create temporary table tmp_staff_role_request_supersession (
    stale_request_id bigint not null primary key,
    replacement_request_id bigint not null
);

insert into tmp_staff_role_request_supersession (stale_request_id, replacement_request_id)
select stale.id, min(newer.id)
from staff_role_access_requests stale
join staff_role_access_requests newer
    on newer.target_user_id = stale.target_user_id
   and newer.id > stale.id
   and newer.request_type = 'ROLE_ASSIGNMENT'
where stale.request_type = 'ROLE_ASSIGNMENT'
  and stale.status = 'STALE'
  and stale.decision_reason = 'Superseded by a newer role assignment request'
group by stale.id;

update staff_role_access_requests stale
join tmp_staff_role_request_supersession mapping
    on mapping.stale_request_id = stale.id
set stale.superseded_by_request_id = mapping.replacement_request_id;

drop temporary table tmp_staff_role_request_supersession;

alter table staff_role_access_requests
    add constraint fk_staff_role_access_requests_superseded_by
        foreign key (superseded_by_request_id) references staff_role_access_requests (id),
    add index idx_staff_role_access_requests_superseded_by (superseded_by_request_id);
