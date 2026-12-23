update notification_rules set enabled=1, updated_at=current_timestamp(6)
where channel='IN_APP'
  and category in ('DEPOSIT','WITHDRAWAL','WIN_CLAIM','PRIZE','WALLET','TICKET','ACCOUNT','SECURITY');
