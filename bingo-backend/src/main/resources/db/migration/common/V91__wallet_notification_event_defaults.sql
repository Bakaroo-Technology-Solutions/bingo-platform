create table notification_event_channel_defaults (
    event_type varchar(80) not null,
    channel varchar(16) not null,
    enabled boolean not null default false,
    updated_at timestamp(6) not null,
    primary key(event_type, channel),
    constraint ck_notification_event_channel_defaults_channel check(channel in ('IN_APP', 'PUSH', 'EMAIL'))
);

insert into notification_event_channel_defaults(event_type, channel, enabled, updated_at)
select events.event_type, channels.channel,
       case when channels.channel = 'IN_APP' then true
            when channels.channel = 'PUSH' and events.push_default then true
            else false end,
       current_timestamp(6)
from (
    select 'DEPOSIT_SUBMITTED' event_type, false push_default union all
    select 'DEPOSIT_UNDER_REVIEW', false union all
    select 'DEPOSIT_COMPLETION_PENDING', false union all
    select 'DEPOSIT_APPROVED', true union all
    select 'DEPOSIT_REJECTED', true union all
    select 'DEPOSIT_REOPENED', true union all
    select 'WITHDRAWAL_SUBMITTED', false union all
    select 'WITHDRAWAL_COMPLETION_PENDING', false union all
    select 'WITHDRAWAL_COMPLETED', true union all
    select 'WITHDRAWAL_REJECTED', true
) events
cross join (select 'IN_APP' channel union all select 'PUSH' union all select 'EMAIL') channels;

update notification_rules set enabled = true, updated_at = current_timestamp(6)
where category in ('DEPOSIT', 'WITHDRAWAL') and channel = 'PUSH';

create temporary table wallet_notification_template_defaults (
    event_type varchar(80) not null,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null, title_am varchar(160) not null, title_ti varchar(160) not null,
    body_en varchar(500) not null, body_am varchar(500) not null, body_ti varchar(500) not null,
    push_en varchar(500) not null, push_am varchar(500) not null, push_ti varchar(500) not null,
    primary key(event_type)
);

insert into wallet_notification_template_defaults values
('DEPOSIT_SUBMITTED','DEPOSIT',json_array('amount','currency'),'Deposit submitted','ተቀማጭ ገንዘብ ቀርቧል','ተቐማጢ ገንዘብ ቀሪቡ','Your deposit request for {amount} {currency} was submitted.','የ{amount} {currency} ተቀማጭ ጥያቄዎ ቀርቧል።','ናይ {amount} {currency} ሕቶ ተቐማጢ ገንዘብካ ቀሪቡ።','Your deposit request was received.','ሕቶ ተቐማጢ ገንዘብዎ ደርሷል።','ሕቶ ተቐማጢ ገንዘብካ በጺሑ።'),
('DEPOSIT_UNDER_REVIEW','DEPOSIT',json_array('amount','currency'),'Deposit under review','ተቀማጭ ገንዘብ እየተገመገመ ነው','ተቐማጢ ገንዘብ ይግምገም ኣሎ','Your deposit request is being reviewed.','የተቀማጭ ገንዘብ ጥያቄዎ እየተገመገመ ነው።','ሕቶ ተቐማጢ ገንዘብካ ይግምገም ኣሎ።','Your deposit is being reviewed.','ተቀማጭ ገንዘብዎ እየተገመገመ ነው።','ተቐማጢ ገንዘብካ ይግምገም ኣሎ።'),
('DEPOSIT_COMPLETION_PENDING','DEPOSIT',json_array('amount','currency'),'Deposit approval in progress','የተቀማጭ ማጽደቅ በሂደት ላይ ነው','ምጽዳቕ ተቐማጢ ኣብ ሂደት ኣሎ','Your deposit approval is awaiting final review.','የተቀማጭ ገንዘብዎ የመጨረሻ ግምገማ እየጠበቀ ነው።','ተቐማጢ ገንዘብካ ናይ መወዳእታ ግምገማ ይጽበ ኣሎ።','Your deposit approval is in progress.','ማጽደቅ ተቀማጭ ገንዘብዎ በሂደት ላይ ነው።','ምጽዳቕ ተቐማጢ ገንዘብካ ኣብ ሂደት ኣሎ።'),
('DEPOSIT_REOPENED','DEPOSIT',json_array('amount','currency'),'Deposit reopened for review','ተቀማጭ ገንዘብ ለግምገማ እንደገና ተከፍቷል','ተቐማጢ ገንዘብ ንግምገማ እንደገና ተኸፊቱ','Your deposit request has been reopened for review.','የተቀማጭ ገንዘብ ጥያቄዎ ለግምገማ እንደገና ተከፍቷል።','ሕቶ ተቐማጢ ገንዘብካ ንግምገማ እንደገና ተኸፊቱ።','Your deposit status has been updated.','ኩነታት ተቐማጢ ገንዘብዎ ተሓዲሱ።','ኩነታት ተቐማጢ ገንዘብካ ተሓዲሱ።'),
('WITHDRAWAL_COMPLETION_PENDING','WITHDRAWAL',json_array('amount','currency'),'Withdrawal processing','የማውጣት ጥያቄ በሂደት ላይ ነው','ሕቶ ምውጻእ ኣብ ሂደት ኣሎ','Your withdrawal payment is awaiting final review.','የማውጣት ክፍያዎ የመጨረሻ ግምገማ እየጠበቀ ነው።','ክፍሊት ምውጻእካ ናይ መወዳእታ ግምገማ ይጽበ ኣሎ።','Your withdrawal is being processed.','ማውጣትዎ በሂደት ላይ ነው።','ምውጻእካ ኣብ ሂደት ኣሎ።');

insert into notification_templates(template_key,event_type,category,locale,title_template,body_template,
    action_label_template,push_title_template,push_body_template,supported_variables,active,version,created_at,updated_at)
select concat(d.event_type,':',l.locale),d.event_type,d.category,l.locale,
    case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
    case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
    case l.locale when 'en' then 'View' else 'ክፈት' end,'Sunset Bingo',
    case l.locale when 'am' then d.push_am when 'ti' then d.push_ti else d.push_en end,
    d.variables,true,1,current_timestamp(6),current_timestamp(6)
from wallet_notification_template_defaults d
cross join (select 'en' locale union all select 'am' union all select 'ti') l;

update notification_templates set active=false
where event_type in ('DEPOSIT_REJECTED','WITHDRAWAL_REJECTED') and active=true;

insert into notification_templates(template_key,event_type,category,locale,title_template,body_template,
    action_label_template,push_title_template,push_body_template,supported_variables,active,version,created_at,updated_at)
select concat(d.event_type,':',l.locale),d.event_type,d.category,l.locale,
    case when d.event_type='DEPOSIT_REJECTED' then
        case l.locale when 'am' then 'ተቀማጭ ገንዘብ አልጸደቀም' when 'ti' then 'ተቐማጢ ገንዘብ ኣይጸደቐን' else 'Deposit not approved' end
        else case l.locale when 'am' then 'ማውጣት ተከልክሏል፤ ገንዘቡ ተመልሷል' when 'ti' then 'ምውጻእ ተነጺጉ፤ ገንዘብ ተመሊሱ' else 'Withdrawal declined; funds restored' end end,
    case when d.event_type='DEPOSIT_REJECTED' then
        case l.locale when 'am' then 'ተቀማጭ ገንዘብዎ አልጸደቀም። ምክንያት፦ {rejectionReason}' when 'ti' then 'ተቐማጢ ገንዘብካ ኣይጸደቐን። ምኽንያት፦ {rejectionReason}' else 'Your deposit was not approved. Reason: {rejectionReason}' end
        else case l.locale when 'am' then 'የማውጣት ጥያቄዎ ውድቅ ሆኗል፤ {amount} {currency} ወደ ቀሪ ሂሳብዎ ተመልሷል። ምክንያት፦ {rejectionReason}' when 'ti' then 'ሕቶ ምውጻእካ ተነጺጉ፤ {amount} {currency} ናብ ቀሪ ሕሳብካ ተመሊሱ። ምኽንያት፦ {rejectionReason}' else 'Your withdrawal was rejected and {amount} {currency} was returned to your wallet. Reason: {rejectionReason}' end end,
    case l.locale when 'en' then 'View' else 'ክፈት' end,'Sunset Bingo',
    case when d.event_type='DEPOSIT_REJECTED' then
        case l.locale when 'am' then 'የተቀማጭ ሁኔታዎ ተዘምኗል።' when 'ti' then 'ኩነታት ተቐማጢ ተሓዲሱ።' else 'Your deposit status has been updated.' end
        else case l.locale when 'am' then 'የማውጣት ሁኔታዎ ተዘምኗል።' when 'ti' then 'ኩነታት ምውጻእካ ተሓዲሱ።' else 'Your withdrawal status has been updated.' end end,
    d.variables,true,2,current_timestamp(6),current_timestamp(6)
from (
    select 'DEPOSIT_REJECTED' event_type,'DEPOSIT' category,json_array('rejectionReason') variables union all
    select 'WITHDRAWAL_REJECTED','WITHDRAWAL',json_array('amount','currency','rejectionReason')
) d cross join (select 'en' locale union all select 'am' union all select 'ti') l;

drop temporary table wallet_notification_template_defaults;
