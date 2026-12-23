create temporary table player_notification_defaults (
    event_type varchar(80) not null primary key,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null, title_am varchar(160) not null, title_ti varchar(160) not null,
    body_en varchar(500) not null, body_am varchar(500) not null, body_ti varchar(500) not null,
    push_en varchar(500) not null, push_am varchar(500) not null, push_ti varchar(500) not null,
    push_enabled boolean not null
);

insert into player_notification_defaults values
('ACCOUNT_REGISTERED','ACCOUNT',json_array(),'Welcome to Sunset Bingo','ወደ Sunset Bingo እንኳን በደህና መጡ','እንቋዕ ናብ Sunset Bingo ብደሓን መጻእካ','Your player account is ready.','የተጫዋች መለያዎ ዝግጁ ነው።','ሕሳብ ተጻዋታይካ ድሉው እዩ።','Your account is ready.','መለያዎ ዝግጁ ነው።','ሕሳብካ ድሉው እዩ።',false),
('ACCOUNT_ACTIVATED','ACCOUNT',json_array(),'Account activated','መለያ ነቅቷል','ሕሳብ ኣክቲቭ ኮይኑ','Your account is now active.','መለያዎ አሁን ንቁ ነው።','ሕሳብካ ሕጂ ኣክቲቭ እዩ።','Your account status changed.','የመለያ ሁኔታ ተቀይሯል።','ኩነታት ሕሳብ ተቐይሩ።',true),
('ACCOUNT_SUSPENDED','ACCOUNT',json_array(),'Account status update','የመለያ ሁኔታ ዝማኔ','ሓበሬታ ኩነታት ሕሳብ','Your account access is currently restricted. Contact support if you need help.','የመለያዎ መዳረሻ በአሁኑ ጊዜ ተገድቧል። እገዛ ከፈለጉ ድጋፍን ያግኙ።','ምእታው ሕሳብካ ኣብዚ ሕጂ ተገዲቡ ኣሎ። ሓገዝ እንተደሊኻ ደገፍ ርኸብ።','Your account status changed.','የመለያ ሁኔታ ተቀይሯል።','ኩነታት ሕሳብ ተቐይሩ።',true),
('ACCOUNT_REACTIVATED','ACCOUNT',json_array(),'Account reactivated','መለያ እንደገና ነቅቷል','ሕሳብ እንደገና ኣክቲቭ ኮይኑ','Your account is active again.','መለያዎ እንደገና ንቁ ሆኗል።','ሕሳብካ እንደገና ኣክቲቭ ኮይኑ።','Your account status changed.','የመለያ ሁኔታ ተቀይሯል።','ኩነታት ሕሳብ ተቐይሩ።',true),
('ACCOUNT_DISABLED','ACCOUNT',json_array(),'Account status update','የመለያ ሁኔታ ዝማኔ','ሓበሬታ ኩነታት ሕሳብ','Your account is unavailable. Contact support if you need help.','መለያዎ አይገኝም። እገዛ ከፈለጉ ድጋፍን ያግኙ።','ሕሳብካ ኣይርከብን እዩ። ሓገዝ እንተደሊኻ ደገፍ ርኸብ።','Your account status changed.','የመለያ ሁኔታ ተቀይሯል።','ኩነታት ሕሳብ ተቐይሩ።',true),
('ACCOUNT_VERIFICATION_IN_PROGRESS','ACCOUNT',json_array(),'Verification in progress','ማረጋገጫ በሂደት ላይ ነው','ምርግጋጽ ይካየድ ኣሎ','Your account verification is being reviewed.','የመለያዎ ማረጋገጫ እየተገመገመ ነው።','ምርግጋጽ ሕሳብካ ይግምገም ኣሎ።','Your verification status changed.','የማረጋገጫ ሁኔታ ተቀይሯል።','ኩነታት ምርግጋጽ ተቐይሩ።',false),
('ACCOUNT_VERIFIED','ACCOUNT',json_array(),'Account verified','መለያ ተረጋግጧል','ሕሳብ ተረጋጊጹ','Your account verification is complete.','የመለያዎ ማረጋገጫ ተጠናቋል።','ምርግጋጽ ሕሳብካ ተዛዚሙ።','Your account is verified.','መለያዎ ተረጋግጧል።','ሕሳብካ ተረጋጊጹ።',true),
('ACCOUNT_VERIFICATION_NEEDS_INFORMATION','ACCOUNT',json_array('rejectionReason'),'More information needed','ተጨማሪ መረጃ ያስፈልጋል','ተወሳኺ ሓበሬታ የድሊ','{rejectionReason}. Please review your verification details.','{rejectionReason}። እባክዎ የማረጋገጫ መረጃዎን ይመልከቱ።','{rejectionReason}። በጃኻ ዝርዝር ምርግጋጽካ ርአ።','Your verification needs attention.','ማረጋገጫዎ ትኩረት ይፈልጋል።','ምርግጋጽካ ትኹረት የድሊ።',true),
('ACCOUNT_VERIFICATION_REJECTED','ACCOUNT',json_array('rejectionReason'),'Verification update','የማረጋገጫ ዝማኔ','ሓበሬታ ምርግጋጽ','{rejectionReason}. Contact support if you need help.','{rejectionReason}። እገዛ ከፈለጉ ድጋፍን ያግኙ።','{rejectionReason}። ሓገዝ እንተደሊኻ ደገፍ ርኸብ።','Your verification status changed.','የማረጋገጫ ሁኔታ ተቀይሯል።','ኩነታት ምርግጋጽ ተቐይሩ።',true),
('PIN_CHANGED','SECURITY',json_array(),'Security update','የደህንነት ዝማኔ','ሓበሬታ ድሕነት','Your account PIN was changed. If you did not make this change, contact support.','የመለያዎ PIN ተቀይሯል። ይህን ለውጥ ካላደረጉ ድጋፍን ያግኙ።','PIN ሕሳብካ ተቐይሩ። እዚ ለውጢ እንተዘይገበርካዮ ደገፍ ርኸብ።','A security setting changed.','የደህንነት ቅንብር ተቀይሯል።','ቅንብር ድሕነት ተቐይሩ።',true),
('PROFILE_UPDATED','SECURITY',json_array(),'Profile updated','መገለጫ ተዘምኗል','መግለጺ ተሓዲሱ','Your profile was updated.','መገለጫዎ ተዘምኗል።','መግለጺኻ ተሓዲሱ።','Your profile was updated.','መገለጫዎ ተዘምኗል።','መግለጺኻ ተሓዲሱ።',false),
('PLAYER_SESSION_REPLACED','SECURITY',json_array(),'Security update','የደህንነት ዝማኔ','ሓበሬታ ድሕነት','A new sign-in replaced the active player session. If this was not you, contact support.','አዲስ መግቢያ ንቁውን የተጫዋች ክፍለ ጊዜ ተክቷል። እርስዎ ካልሆኑ ድጋፍን ያግኙ።','ሓድሽ ምእታው ነቲ ንጡፍ ክፍለ ግዜ ተኪኡ። ንስኻ እንተዘይኮንካ ደገፍ ርኸብ።','A sign-in changed your active session.','መግቢያ ንቁ ክፍለ ጊዜዎን ቀይሯል።','ምእታው ንጡፍ ክፍለ ግዜኻ ቀይሩ።',true),
('PRIVATE_GAME_INVITATION_RECEIVED','PRIVATE_GAME',json_array('gameName','roomName','scheduledStartTime'),'Private game invitation','የግል ጨዋታ ግብዣ','ዕድመ ናይ ብሕቲ ጸወታ','You are invited to {gameName} in {roomName}, starting {scheduledStartTime} UTC.','በ{roomName} ውስጥ ወደ {gameName} ተጋብዘዋል፤ በ{scheduledStartTime} UTC ይጀምራል።','ኣብ {roomName} ናብ {gameName} ተዓዲምካ፤ ብ{scheduledStartTime} UTC ክጅምር እዩ።','You received a private game invitation.','የግል ጨዋታ ግብዣ ደርሶዎታል።','ዕድመ ብሕቲ ጸወታ በጺሑካ።',true),
('PRIVATE_GAME_INVITATION_ACCEPTED','PRIVATE_GAME',json_array('gameName','roomName'),'Invitation accepted','ግብዣው ተቀባይነት አግኝቷል','ዕድመ ተቐቢሉ','A player accepted your invitation to {gameName} in {roomName}.','አንድ ተጫዋች በ{roomName} ውስጥ ወደ {gameName} የላኩትን ግብዣ ተቀብሏል።','ተጻዋታይ ኣብ {roomName} ናይ {gameName} ዕድመኻ ተቐቢሉ።','A player responded to your private game invitation.','ተጫዋች ለግል ጨዋታ ግብዣዎ ምላሽ ሰጥቷል።','ተጻዋታይ ንዕድመ ብሕቲ ጸወታኻ መልሲ ሂቡ።',false),
('PRIVATE_GAME_STARTED','PRIVATE_GAME',json_array('gameName','roomName'),'Private game started','የግል ጨዋታ ተጀምሯል','ብሕቲ ጸወታ ጀሚሩ','{gameName} in {roomName} has started.','በ{roomName} ውስጥ {gameName} ተጀምሯል።','{gameName} ኣብ {roomName} ጀሚሩ።','Your private game has started.','የግል ጨዋታዎ ተጀምሯል።','ብሕቲ ጸወታኻ ጀሚሩ።',true),
('SUPPORT_TICKET_CREATED','SUPPORT',json_array('supportTicketNumber'),'Support request received','የድጋፍ ጥያቄዎ ደርሷል','ሕቶ ደገፍ በጺሑ','We received support request {supportTicketNumber}.','የድጋፍ ጥያቄ {supportTicketNumber} ደርሶናል።','ሕቶ ደገፍ {supportTicketNumber} በጺሑና።','Your support request was received.','የድጋፍ ጥያቄዎ ደርሷል።','ሕቶ ደገፍካ በጺሑ።',false),
('SUPPORT_TICKET_ASSIGNED','SUPPORT',json_array('supportTicketNumber'),'Support request updated','የድጋፍ ጥያቄ ተዘምኗል','ሕቶ ደገፍ ተሓዲሱ','A support specialist is handling request {supportTicketNumber}.','የድጋፍ ባለሙያ ጥያቄዎን {supportTicketNumber} እያስተናገደ ነው።','ክኢላ ደገፍ ሕቶ {supportTicketNumber} ይሕዞ ኣሎ።','Your support request was updated.','የድጋፍ ጥያቄዎ ተዘምኗል።','ሕቶ ደገፍካ ተሓዲሱ።',false),
('SUPPORT_TICKET_REPLIED','SUPPORT',json_array('supportTicketNumber'),'Support replied','የድጋፍ ምላሽ ደርሷል','መልሲ ደገፍ በጺሑ','There is a new reply to request {supportTicketNumber}.','ለጥያቄ {supportTicketNumber} አዲስ ምላሽ አለ።','ንሕቶ {supportTicketNumber} ሓድሽ መልሲ ኣሎ።','Support replied to your request.','ድጋፍ ለጥያቄዎ መልስ ሰጥቷል።','ደገፍ ንሕቶኻ መሊሱ።',true),
('SUPPORT_TICKET_WAITING_FOR_CUSTOMER','SUPPORT',json_array('supportTicketNumber'),'Response requested','ምላሽ ያስፈልጋል','መልሲ የድሊ','Please review the reply to request {supportTicketNumber}.','እባክዎ ለጥያቄ {supportTicketNumber} የተሰጠውን ምላሽ ይመልከቱ።','በጃኻ ንሕቶ {supportTicketNumber} ዝተዋህበ መልሲ ርአ።','A reply needs your attention.','ምላሽ ትኩረትዎን ይፈልጋል።','መልሲ ትኹረትካ የድሊ።',true),
('SUPPORT_TICKET_RESOLVED','SUPPORT',json_array('supportTicketNumber'),'Support request resolved','የድጋፍ ጥያቄ ተፈትቷል','ሕቶ ደገፍ ተፈቲሑ','Support request {supportTicketNumber} was marked resolved.','የድጋፍ ጥያቄ {supportTicketNumber} ተፈትቷል ተብሎ ተመዝግቧል።','ሕቶ ደገፍ {supportTicketNumber} ከም ዝተፈትሐ ተመዝጊቡ።','Your support request was updated.','የድጋፍ ጥያቄዎ ተዘምኗል።','ሕቶ ደገፍካ ተሓዲሱ።',true),
('SUPPORT_TICKET_CLOSED','SUPPORT',json_array('supportTicketNumber'),'Support request closed','የድጋፍ ጥያቄ ተዘግቷል','ሕቶ ደገፍ ተዓጽዩ','Support request {supportTicketNumber} was closed.','የድጋፍ ጥያቄ {supportTicketNumber} ተዘግቷል።','ሕቶ ደገፍ {supportTicketNumber} ተዓጽዩ።','Your support request was updated.','የድጋፍ ጥያቄዎ ተዘምኗል።','ሕቶ ደገፍካ ተሓዲሱ።',true),
('SUPPORT_TICKET_REOPENED','SUPPORT',json_array('supportTicketNumber'),'Support request reopened','የድጋፍ ጥያቄ እንደገና ተከፍቷል','ሕቶ ደገፍ እንደገና ተኸፊቱ','Support request {supportTicketNumber} is open again.','የድጋፍ ጥያቄ {supportTicketNumber} እንደገና ተከፍቷል።','ሕቶ ደገፍ {supportTicketNumber} እንደገና ተኸፊቱ።','Your support request was reopened.','የድጋፍ ጥያቄዎ እንደገና ተከፍቷል።','ሕቶ ደገፍካ እንደገና ተኸፊቱ።',false),
('PRIVATE_GAME_CANCELLED','PRIVATE_GAME',json_array('gameName','roomName'),'Private game cancelled','የግል ጨዋታ ተሰርዟል','ብሕቲ ጸወታ ተሰሪዙ','{gameName} in {roomName} was cancelled.','በ{roomName} ያለው {gameName} ተሰርዟል።','{gameName} ኣብ {roomName} ተሰሪዙ።','Your private game was cancelled.','የግል ጨዋታዎ ተሰርዟል።','ብሕቲ ጸወታኻ ተሰሪዙ።',true),
('PRIVATE_GAME_DISABLED','PRIVATE_GAME',json_array('gameName','roomName'),'Private game unavailable','የግል ጨዋታ አይገኝም','ብሕቲ ጸወታ ኣይርከብን','{gameName} in {roomName} is no longer available.','በ{roomName} ያለው {gameName} ከእንግዲህ አይገኝም።','{gameName} ኣብ {roomName} ደጊም ኣይርከብን።','A private game is no longer available.','የግል ጨዋታ ከእንግዲህ አይገኝም።','ብሕቲ ጸወታ ደጊም ኣይርከብን።',true);

insert into notification_templates(template_key, event_type, category, locale, title_template, body_template,
    action_label_template, push_title_template, push_body_template, supported_variables, active, version,
    created_at, updated_at)
select concat(d.event_type, ':', l.locale, ':v2'), d.event_type, d.category, l.locale,
       case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
       case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
       case l.locale when 'en' then 'View' when 'am' then 'ይመልከቱ' else 'ርአ' end,
       'Sunset Bingo',
       case l.locale when 'am' then d.push_am when 'ti' then d.push_ti else d.push_en end,
       d.variables, true, 2, current_timestamp(6), current_timestamp(6)
from player_notification_defaults d
cross join (select 'en' locale union all select 'am' union all select 'ti') l;

insert into notification_event_channel_defaults(event_type, channel, enabled, updated_at)
select d.event_type, c.channel,
       case when c.channel = 'IN_APP' then true
            when c.channel = 'PUSH' then d.push_enabled else false end,
       current_timestamp(6)
from player_notification_defaults d
cross join (select 'IN_APP' channel union all select 'PUSH' union all select 'EMAIL') c;

update notification_rules set enabled = true, updated_at = current_timestamp(6)
where category in ('ACCOUNT', 'SECURITY', 'PRIVATE_GAME', 'SUPPORT') and channel = 'PUSH';

drop temporary table player_notification_defaults;
