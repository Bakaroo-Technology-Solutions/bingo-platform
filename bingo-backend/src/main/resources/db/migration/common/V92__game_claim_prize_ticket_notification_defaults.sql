insert into notification_event_channel_defaults(event_type, channel, enabled, updated_at)
select events.event_type, channels.channel,
       case when channels.channel = 'IN_APP' then true
            when channels.channel = 'PUSH' and events.push_default then true else false end,
       current_timestamp(6)
from (
    select 'WINNING_TICKET_IDENTIFIED' event_type, false push_default union all
    select 'WIN_CLAIM_SUBMITTED', false union all
    select 'AUTOMATIC_WIN_CLAIM_SUBMITTED', false union all
    select 'WIN_CLAIM_VALIDATION_FAILED', true union all
    select 'WIN_CLAIM_APPROVED', true union all
    select 'WIN_CLAIM_REJECTED', true union all
    select 'WIN_CLAIM_EXPIRED', true union all
    select 'TICKET_PURCHASED', false union all
    select 'TICKET_REFUNDED', true
) events
cross join (select 'IN_APP' channel union all select 'PUSH' union all select 'EMAIL') channels;

update notification_rules set enabled = true, updated_at = current_timestamp(6)
where category in ('WIN_CLAIM', 'PRIZE', 'TICKET') and channel = 'PUSH';

create temporary table game_notification_template_defaults (
    event_type varchar(80) not null,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null, title_am varchar(160) not null, title_ti varchar(160) not null,
    body_en varchar(500) not null, body_am varchar(500) not null, body_ti varchar(500) not null,
    push_en varchar(500) not null, push_am varchar(500) not null, push_ti varchar(500) not null,
    primary key(event_type)
);

insert into game_notification_template_defaults values
('WINNING_TICKET_IDENTIFIED','WIN_CLAIM',json_array('gameName','ticketCode'),
 'Winning ticket identified','የአሸናፊ ቲኬት ተለይቷል','ዓወታዊ ቲኬት ተለልዩ',
 'A winning ticket {ticketCode} was identified for {gameName}. Submit a claim for review.',
 'ለ{gameName} አሸናፊ ቲኬት {ticketCode} ተለይቷል። ለግምገማ ጥያቄ ያቅርቡ።',
 'ን{gameName} ዓወታዊ ቲኬት {ticketCode} ተለልዩ። ንግምገማ ሕቶ ኣቕርብ።',
 'A potential winning ticket was identified.', 'አሸናፊ ሊሆን የሚችል ቲኬት ተለይቷል።','ዓወታዊ ክኸውን ዝኽእል ቲኬት ተለልዩ።'),
('WIN_CLAIM_SUBMITTED','WIN_CLAIM',json_array('gameName','claimReference'),
 'Claim submitted','የድል ጥያቄ ቀርቧል','ሕቶ ዓወት ቀሪቡ',
 'Your winning claim {claimReference} for {gameName} was submitted for review.',
 'ለ{gameName} ያቀረቡት የድል ጥያቄ {claimReference} ለግምገማ ተልኳል።',
 'ናይ {gameName} ሕቶ ዓወት {claimReference} ንግምገማ ቀሪቡ።',
 'Your winning claim was submitted for review.','የድል ጥያቄዎ ለግምገማ ቀርቧል።','ሕቶ ዓወትካ ንግምገማ ቀሪቡ።'),
('AUTOMATIC_WIN_CLAIM_SUBMITTED','WIN_CLAIM',json_array('gameName','claimReference'),
 'Winning claim submitted','የድል ጥያቄ ቀርቧል','ሕቶ ዓወት ቀሪቡ',
 'A winning claim {claimReference} for {gameName} was submitted automatically for review.',
 'ለ{gameName} የድል ጥያቄ {claimReference} በራስ-ሰር ለግምገማ ቀርቧል።',
 'ናይ {gameName} ሕቶ ዓወት {claimReference} ብኣውቶማቲክ ንግምገማ ቀሪቡ።',
 'A winning claim was submitted for review.','የድል ጥያቄ ለግምገማ ቀርቧል።','ሕቶ ዓወት ንግምገማ ቀሪቡ።'),
('WIN_CLAIM_VALIDATION_FAILED','WIN_CLAIM',json_array('gameName','rejectionReason'),
 'Claim needs attention','የድል ጥያቄ ትኩረት ይፈልጋል','ሕቶ ዓወት ቆላሕታ የድልዮ',
 'We could not validate your claim for {gameName}. {rejectionReason}.',
 'ለ{gameName} ያቀረቡትን ጥያቄ ማረጋገጥ አልተቻለም። {rejectionReason}።',
 'ን{gameName} ዘቕረብካዮ ሕቶ ከነረጋግጾ ኣይከኣልናን። {rejectionReason}።',
 'Your claim needs attention.','የድል ጥያቄዎ ትኩረት ይፈልጋል።','ሕቶ ዓወትካ ቆላሕታ የድልዮ።'),
('WIN_CLAIM_APPROVED','WIN_CLAIM',json_array('gameName','amount','currency','claimReference'),
 'Claim approved and prize credited','ጥያቄው ጸድቆ ሽልማቱ ገብቷል','ሕቶ ጸዲቑ ሽልማት ተቐቢሉ',
 'Your winning claim has been approved, and your prize of {amount} {currency} has been credited to your wallet.',
 'የድል ጥያቄዎ ጸድቋል፤ {amount} {currency} ሽልማትዎ ወደ ኪስ ቦርሳዎ ገብቷል።',
 'ሕቶ ዓወትካ ጸዲቑ፤ ሽልማትካ {amount} {currency} ናብ ዋሌትካ ተኣትዩ።',
 'Your claim was approved and the prize was credited.','ጥያቄዎ ጸድቋል ሽልማቱም ገብቷል።','ሕቶኻ ጸዲቑ ሽልማት ኣታዊ ኮይኑ።'),
('WIN_CLAIM_REJECTED','WIN_CLAIM',json_array('gameName','rejectionReason'),
 'Claim not approved','ጥያቄው አልጸደቀም','ሕቶ ኣይጸደቐን',
 'Your winning claim for {gameName} was not approved. {rejectionReason}.',
 'ለ{gameName} ያቀረቡት የድል ጥያቄ አልጸደቀም። {rejectionReason}።',
 'ናይ {gameName} ሕቶ ዓወትካ ኣይጸደቐን። {rejectionReason}።',
 'Your claim status has been updated.','የድል ጥያቄዎ ሁኔታ ተዘምኗል።','ኩነታት ሕቶ ዓወትካ ተሓዲሱ።'),
('WIN_CLAIM_EXPIRED','WIN_CLAIM',json_array('gameName'),
 'Claim expired','የድል ጥያቄው ጊዜ አልፏል','ሕቶ ዓወት ግዜኡ ሓሊፉ',
 'Your claim for {gameName} was marked expired after the claim window.',
 'ለ{gameName} ያቀረቡት ጥያቄ የጥያቄ ጊዜው ካለፈ በኋላ ጊዜው ያለፈ ተብሎ ተመዝግቧል።',
 'ናይ {gameName} ሕቶኻ ድሕሪ ምሕላፍ ግዜ ሕቶ ግዜኡ ዝሓለፈ ተባሂሉ ተመዝጊቡ።',
 'Your claim status has been updated.','የጥያቄዎ ሁኔታ ተዘምኗል።','ኩነታት ሕቶኻ ተሓዲሱ።'),
('TICKET_PURCHASED','TICKET',json_array('amount','currency','gameName'),
 'Ticket purchase complete','የቲኬት ግዢ ተጠናቋል','ዕድጊ ቲኬት ተዛዚሙ',
 'Your ticket purchase for {gameName} is complete. Total: {amount} {currency}.',
 'የ{gameName} ቲኬት ግዢዎ ተጠናቋል። ጠቅላላ፦ {amount} {currency}።',
 'ዕድጊ ቲኬትካ ን{gameName} ተዛዚሙ። ጠቕላላ፦ {amount} {currency}።',
 'Your ticket purchase is complete.','የቲኬት ግዢዎ ተጠናቋል።','ዕድጊ ቲኬትካ ተዛዚሙ።'),
('TICKET_REFUNDED','TICKET',json_array('gameName','amount','currency'),
 'Tickets refunded','የቲኬት ገንዘብ ተመልሷል','ገንዘብ ቲኬት ተመሊሱ',
 'Your tickets for cancelled game {gameName} were refunded to your wallet: {amount} {currency}.',
 'ለተሰረዘው {gameName} የገዙት ቲኬቶች ገንዘብ {amount} {currency} ወደ ኪስ ቦርሳዎ ተመልሷል።',
 'ናይ {gameName} ቲኬታትካ ተመሊሶም፤ {amount} {currency} ናብ ዋሌትካ ተመሊሱ።',
 'Your ticket refund has been credited to your wallet.','የቲኬት ገንዘብ ተመላሽ ወደ ኪስ ቦርሳዎ ገብቷል።','ገንዘብ ቲኬት ናብ ዋሌትካ ተመሊሱ።');

insert into notification_templates(template_key,event_type,category,locale,title_template,body_template,
    action_label_template,push_title_template,push_body_template,supported_variables,active,version,created_at,updated_at)
select concat(d.event_type,':',l.locale),d.event_type,d.category,l.locale,
    case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
    case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
    case l.locale when 'en' then 'View' else 'ክፈት' end,'Sunset Bingo',
    case l.locale when 'am' then d.push_am when 'ti' then d.push_ti else d.push_en end,
    d.variables,true,1,current_timestamp(6),current_timestamp(6)
from game_notification_template_defaults d
cross join (select 'en' locale union all select 'am' union all select 'ti') l;

drop temporary table game_notification_template_defaults;
