alter table notification_templates
    add column event_type varchar(80) null after template_key,
    add column category varchar(32) null after event_type,
    add column action_label_template varchar(80) null after body_template,
    add column push_title_template varchar(160) null after action_label_template,
    add column push_body_template varchar(500) null after push_title_template,
    add column supported_variables json null after push_body_template,
    add column created_at timestamp(6) null after version,
    add column created_by_user_id bigint null after created_at,
    add column updated_by_user_id bigint null after created_by_user_id;

update notification_templates
set event_type = template_key,
    category = 'SYSTEM',
    supported_variables = json_array(),
    created_at = coalesce(updated_at, current_timestamp(6));

alter table notification_templates
    modify event_type varchar(80) not null,
    modify category varchar(32) not null,
    modify supported_variables json not null,
    modify created_at timestamp(6) not null,
    add constraint fk_notification_templates_created_by foreign key(created_by_user_id) references users(id) on delete set null,
    add constraint fk_notification_templates_updated_by foreign key(updated_by_user_id) references users(id) on delete set null,
    add constraint ck_notification_templates_category check(category in ('DEPOSIT', 'WITHDRAWAL', 'WIN_CLAIM', 'PRIZE', 'WALLET', 'TICKET', 'GAME', 'PRIVATE_GAME', 'REWARD', 'ACCOUNT', 'SECURITY', 'SUPPORT', 'ANNOUNCEMENT', 'SYSTEM'));

create index idx_notification_templates_event_locale_active
    on notification_templates(event_type, locale, active, version);

alter table notifications
    add column action_label_en varchar(80) null,
    add column action_label_am varchar(80) null,
    add column action_label_ti varchar(80) null,
    add column push_title_en varchar(160) null,
    add column push_title_am varchar(160) null,
    add column push_title_ti varchar(160) null,
    add column push_body_en varchar(500) null,
    add column push_body_am varchar(500) null,
    add column push_body_ti varchar(500) null;

create temporary table notification_template_defaults (
    event_type varchar(80) not null,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null,
    title_am varchar(160) not null,
    title_ti varchar(160) not null,
    body_en varchar(500) not null,
    body_am varchar(500) not null,
    body_ti varchar(500) not null,
    primary key(event_type)
);

insert into notification_template_defaults values
('DEPOSIT_RECEIVED','WALLET',json_array('amount','currency','safeTransactionReference'),'Deposit received','ተቀማጭ ገንዘብ ደርሷል','ተቐማጢ ገንዘብ በጺሑ','Your deposit request was received.','የተቀማጭ ገንዘብ ጥያቄዎ ደርሷል።','ሕቶ ተቐማጢ ገንዘብካ በጺሑ።'),
('DEPOSIT_APPROVED','DEPOSIT',json_array('amount','currency','safeTransactionReference'),'Deposit approved','ተቀማጭ ጸድቋል','ተቐማጢ ጸዲቑ','Your deposit has been approved.','ተቀማጭ ገንዘብዎ ጸድቋል።','ተቐማጢ ገንዘብካ ጸዲቑ።'),
('DEPOSIT_REJECTED','DEPOSIT',json_array('safeTransactionReference','rejectionReason'),'Deposit update','የተቀማጭ ሁኔታ ተለውጧል','ኩነታት ተቐማጢ ተቐይሩ','Your deposit request could not be approved.','የተቀማጭ ገንዘብ ጥያቄዎ ሊጸድቅ አልቻለም።','ሕቶ ተቐማጢ ገንዘብካ ክጸድቕ ኣይከኣለን።'),
('WITHDRAWAL_SUBMITTED','WITHDRAWAL',json_array('amount','currency','safeTransactionReference'),'Withdrawal requested','የማውጣት ጥያቄ ቀርቧል','ሕቶ ምውጻእ ቀሪቡ','Your withdrawal request was received.','የማውጣት ጥያቄዎ ደርሷል።','ሕቶ ምውጻእካ በጺሑ።'),
('WITHDRAWAL_COMPLETED','WITHDRAWAL',json_array('amount','currency','safeTransactionReference'),'Withdrawal completed','ማውጣት ተጠናቋል','ምውጻእ ተዛዚሙ','Your withdrawal is complete.','ማውጣትዎ ተጠናቋል።','ምውጻእካ ተዛዚሙ።'),
('WITHDRAWAL_REJECTED','WITHDRAWAL',json_array('safeTransactionReference','rejectionReason'),'Withdrawal update','የማውጣት ሁኔታ ተለውጧል','ኩነታት ምውጻእ ተቐይሩ','Your withdrawal request could not be completed.','የማውጣት ጥያቄዎ ሊጠናቀቅ አልቻለም።','ሕቶ ምውጻእካ ክዛዘም ኣይከኣለን።'),
('TRANSFER_RECEIVED','WALLET',json_array('amount','currency','safeTransactionReference'),'Transfer received','ዝውውር ደርሷል','ምትሕልላፍ በጺሑ','A wallet transfer was received.','የኪስ ቦርሳ ዝውውር ደርሷል።','ምትሕልላፍ ዋሌት በጺሑ።'),
('TRANSFER_SENT','WALLET',json_array('amount','currency','safeTransactionReference'),'Transfer sent','ዝውውር ተልኳል','ምትሕልላፍ ተላኢኹ','Your wallet transfer was sent.','የኪስ ቦርሳ ዝውውርዎ ተልኳል።','ምትሕልላፍ ዋሌትካ ተላኢኹ።'),
('WALLET_ADJUSTMENT_POSTED','WALLET',json_array('amount','currency'),'Wallet updated','የኪስ ቦርሳ ተዘምኗል','ዋሌት ተሓዲሱ','Your wallet was updated.','የኪስ ቦርሳዎ ተዘምኗል።','ዋሌትካ ተሓዲሱ።'),
('SIGNUP_REWARD_GRANTED','REWARD',json_array('rewardName','rewardAmount','currency'),'Reward received','ሽልማት ደርሷል','ሽልማት በጺሑ','A signup reward was added to your account.','የምዝገባ ሽልማት ወደ መለያዎ ተጨምሯል።','ሽልማት ምዝገባ ናብ ሕሳብካ ተወሲኹ።'),
('SESSION_TICKET_PURCHASED','TICKET',json_array('amount','currency','ticketCode','gameName'),'Tickets purchased','ቲኬቶች ተገዝተዋል','ቲኬታት ተገዚኦም','Your game ticket purchase is complete.','የጨዋታ ቲኬት ግዢዎ ተጠናቋል።','ዕድጊ ቲኬት ጸወታኻ ተዛዚሙ።'),
('GAME_UPCOMING_REMINDER','GAME',json_array('gameName','roomName','scheduledStartTime','minutesRemaining'),'Game reminder','የጨዋታ ማስታወሻ','መዘኻኸሪ ጸወታ','A game you joined is coming up soon.','የተቀላቀሉት ጨዋታ በቅርቡ ይጀምራል።','ዝተጸንበርካዮ ጸወታ ቀልጢፉ ክጅምር እዩ።'),
('GAME_SESSION_SCHEDULE_CHANGED','GAME',json_array('gameName','roomName','scheduledStartTime'),'Game schedule updated','የጨዋታ ሰዓት ተዘምኗል','መደብ ጸወታ ተሓዲሱ','The schedule for your game has changed.','የጨዋታዎ ሰዓት ተቀይሯል።','መደብ ጸወታኻ ተቐይሩ።'),
('GAME_SESSION_STARTED','GAME',json_array('gameName','roomName'),'Game started','ጨዋታው ተጀምሯል','ጸወታ ጀሚሩ','Your game has started.','ጨዋታዎ ተጀምሯል።','ጸወታኻ ጀሚሩ።'),
('GAME_WIN_READY','WIN_CLAIM',json_array('gameName','claimReference','scheduledStartTime'),'You may have a winning ticket','ሊያሸንፍ የሚችል ቲኬት አለዎት','ዝስዕር ቲኬት ክህልወካ ይኽእል','A game result needs your attention.','የጨዋታ ውጤት ትኩረትዎን ይፈልጋል።','ውጽኢት ጸወታ ቆላሕታኻ የድልዮ።'),
('GAME_PRIZE_CLAIMED_OR_SETTLED','PRIZE',json_array('gameName','amount','currency','claimReference'),'Prize update','የሽልማት ዝማኔ','ሓበሬታ ሽልማት','Your prize status has been updated.','የሽልማት ሁኔታዎ ተዘምኗል።','ኩነታት ሽልማትካ ተሓዲሱ።'),
('GAME_SESSION_CANCELLED_REFUND','GAME',json_array('gameName','amount','currency'),'Game cancelled','ጨዋታው ተሰርዟል','ጸወታ ተሰሪዙ','Your game was cancelled and ticket refunds were processed.','ጨዋታዎ ተሰርዟል፤ የቲኬት ተመላሽ ተከናውኗል።','ጸወታኻ ተሰሪዙ፤ ምምላስ ቲኬት ተፈጺሙ።'),
('NEXT_GAME_AVAILABLE','GAME',json_array('gameName','roomName','scheduledStartTime'),'A new game is available','አዲስ ጨዋታ ይገኛል','ሓድሽ ጸወታ ኣሎ','A new game is available to join.','አዲስ ጨዋታ ለመቀላቀል ይገኛል።','ሓድሽ ጸወታ ንምጽንባር ኣሎ።'),
('PRIVATE_GAME_INVITATION','PRIVATE_GAME',json_array('gameName','roomName','scheduledStartTime'),'Private game invitation','የግል ጨዋታ ግብዣ','ዕድመ ናይ ብሕቲ ጸወታ','You have a private game invitation.','የግል ጨዋታ ግብዣ ደርሶዎታል።','ዕድመ ናይ ብሕቲ ጸወታ በጺሑካ።'),
('PRIVATE_GAME_INVITATION_ACCEPTED','PRIVATE_GAME',json_array('gameName','roomName'),'Invitation accepted','ግብዣው ተቀባይነት አግኝቷል','ዕድመ ተቐቢሉ','A player accepted your private game invitation.','አንድ ተጫዋች የግል ጨዋታ ግብዣዎን ተቀብሏል።','ተጻዋታይ ዕድመ ጸወታኻ ተቐቢሉ።'),
('PRIVATE_GAME_INVITATION_DECLINED','PRIVATE_GAME',json_array('gameName','roomName'),'Invitation update','የግብዣ ዝማኔ','ሓበሬታ ዕድመ','A player responded to your private game invitation.','አንድ ተጫዋች ለግል ጨዋታ ግብዣዎ ምላሽ ሰጥቷል።','ተጻዋታይ ንዕድመ ጸወታኻ መልሲ ሂቡ።'),
('SUPPORT_REPLY_RECEIVED','SUPPORT',json_array('supportTicketNumber'),'Support replied','የድጋፍ ምላሽ ደርሷል','መልሲ ደገፍ በጺሑ','There is a new reply to your support request.','ለድጋፍ ጥያቄዎ አዲስ ምላሽ አለ።','ንሕቶ ደገፍካ ሓድሽ መልሲ ኣሎ።'),
('SUPPORT_TICKET_STATUS_CHANGED','SUPPORT',json_array('supportTicketNumber'),'Support request updated','የድጋፍ ጥያቄ ተዘምኗል','ሕቶ ደገፍ ተሓዲሱ','Your support request status has changed.','የድጋፍ ጥያቄዎ ሁኔታ ተቀይሯል።','ኩነታት ሕቶ ደገፍካ ተቐይሩ።'),
('PLAYER_VERIFICATION_UPDATED','ACCOUNT',json_array('rejectionReason'),'Verification update','የማረጋገጫ ዝማኔ','ሓበሬታ ምርግጋጽ','Your account verification status has changed.','የመለያዎ ማረጋገጫ ሁኔታ ተቀይሯል።','ኩነታት ምርግጋጽ ሕሳብካ ተቐይሩ።'),
('ACCOUNT_STATUS_CHANGED','ACCOUNT',json_array(),'Account update','የመለያ ዝማኔ','ሓበሬታ ሕሳብ','Your account status has changed.','የመለያዎ ሁኔታ ተቀይሯል።','ኩነታት ሕሳብካ ተቐይሩ።'),
('PLAYER_SECURITY_EVENT','SECURITY',json_array(),'Security update','የደህንነት ዝማኔ','ሓበሬታ ድሕነት','There is an update about your account security.','ስለ መለያዎ ደህንነት ዝማኔ አለ።','ብዛዕባ ድሕነት ሕሳብካ ሓበሬታ ኣሎ።'),
('ADMIN_BROADCAST','ANNOUNCEMENT',json_array(),'Announcement','ማስታወቂያ','ምልክታ','There is a new announcement.','አዲስ ማስታወቂያ አለ።','ሓድሽ ምልክታ ኣሎ።'),
('ANNOUNCEMENT_PUBLISHED','ANNOUNCEMENT',json_array(),'Announcement','ማስታወቂያ','ምልክታ','There is a new announcement.','አዲስ ማስታወቂያ አለ።','ሓድሽ ምልክታ ኣሎ።');

update notification_template_defaults set
    body_en = 'Your deposit of {amount} {currency} has been approved.',
    body_am = '{amount} {currency} የሆነው ተቀማጭ ገንዘብዎ ጸድቋል።',
    body_ti = '{amount} {currency} ዝኾነ ተቐማጢ ገንዘብካ ጸዲቑ።'
where event_type = 'DEPOSIT_APPROVED';
update notification_template_defaults set
    body_en = 'Your withdrawal of {amount} {currency} is complete.',
    body_am = '{amount} {currency} የሆነው ማውጣትዎ ተጠናቋል።',
    body_ti = '{amount} {currency} ዝኾነ ምውጻእካ ተዛዚሙ።'
where event_type = 'WITHDRAWAL_COMPLETED';
update notification_template_defaults set
    body_en = 'A wallet transfer of {amount} {currency} was received.',
    body_am = '{amount} {currency} የሆነ የኪስ ቦርሳ ዝውውር ደርሷል።',
    body_ti = '{amount} {currency} ዝኾነ ምትሕልላፍ ዋሌት በጺሑ።'
where event_type = 'TRANSFER_RECEIVED';
update notification_template_defaults set
    body_en = '{rewardName} reward added: {rewardAmount} {currency}.',
    body_am = '{rewardName} ሽልማት ተጨምሯል፦ {rewardAmount} {currency}።',
    body_ti = 'ሽልማት {rewardName} ተወሲኹ፦ {rewardAmount} {currency}።'
where event_type = 'SIGNUP_REWARD_GRANTED';
update notification_template_defaults set
    body_en = '{gameName} in {roomName} starts at {scheduledStartTime} UTC.',
    body_am = '{roomName} ውስጥ {gameName} በ{scheduledStartTime} UTC ይጀምራል።',
    body_ti = '{gameName} ኣብ {roomName} ብ{scheduledStartTime} UTC ክጅምር እዩ።'
where event_type = 'GAME_UPCOMING_REMINDER';

insert into notification_templates(
    template_key, event_type, category, locale, title_template, body_template, action_label_template,
    push_title_template, push_body_template, supported_variables, active, version, created_at, updated_at)
select concat(d.event_type, ':', l.locale), d.event_type, d.category, l.locale,
       case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
       case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
       case l.locale when 'am' then 'ክፈት' when 'ti' then 'ክፈት' else 'View' end,
       case l.locale when 'am' then 'Sunset Bingo' when 'ti' then 'Sunset Bingo' else 'Sunset Bingo' end,
       case when d.event_type in ('DEPOSIT_APPROVED','DEPOSIT_REJECTED') then
            case l.locale when 'am' then 'የተቀማጭ ሁኔታ ተዘምኗል።' when 'ti' then 'ኩነታት ተቐማጢ ተሓዲሱ።' else 'Your deposit status has been updated.' end
            when d.event_type in ('WITHDRAWAL_SUBMITTED','WITHDRAWAL_COMPLETED','WITHDRAWAL_REJECTED') then
            case l.locale when 'am' then 'የማውጣት ሁኔታ ተዘምኗል።' when 'ti' then 'ኩነታት ምውጻእ ተሓዲሱ።' else 'Your withdrawal status has been updated.' end
            when d.event_type in ('TRANSFER_RECEIVED','TRANSFER_SENT','WALLET_ADJUSTMENT_POSTED','PLAYER_VERIFICATION_UPDATED','ACCOUNT_STATUS_CHANGED','PLAYER_SECURITY_EVENT') then
            case l.locale when 'am' then 'የመለያዎ ሁኔታ ተዘምኗል።' when 'ti' then 'ኩነታት ሕሳብካ ተሓዲሱ።' else 'Your account status has been updated.' end
            else case l.locale when 'am' then 'ዝርዝር ለማየት መተግበሪያውን ይክፈቱ' when 'ti' then 'ዝርዝር ንምርኣይ ኣፕ ክፈት' else 'Open the app to view details' end end,
       d.variables, true, 1, current_timestamp(6), current_timestamp(6)
from notification_template_defaults d cross join (
    select 'en' locale union all select 'am' union all select 'ti'
) l;

drop temporary table notification_template_defaults;
