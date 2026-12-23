insert into notification_event_channel_defaults(event_type, channel, enabled, updated_at)
select e.event_type, c.channel,
       case when c.channel = 'IN_APP' then true
            when c.channel = 'PUSH' and e.push_enabled then true else false end,
       current_timestamp(6)
from (
    select 'GAME_AVAILABLE' event_type, false push_enabled union all
    select 'GAME_REGISTRATION_OPENED', false union all
    select 'NEXT_GAME_AVAILABLE', false union all
    select 'GAME_STARTED', true union all
    select 'GAME_RESCHEDULED', true union all
    select 'GAME_DELAYED', true union all
    select 'GAME_CANCELLED', true union all
    select 'GAME_TICKET_SALES_CLOSED', false union all
    select 'GAME_COMPLETED', true union all
    select 'GAME_RESULTS_AVAILABLE', true
) e
cross join (select 'IN_APP' channel union all select 'PUSH' union all select 'EMAIL') c;

update notification_rules set enabled = true, updated_at = current_timestamp(6)
where category = 'GAME' and channel = 'PUSH';

create temporary table lifecycle_game_template_defaults (
    event_type varchar(80) not null,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null, title_am varchar(160) not null, title_ti varchar(160) not null,
    body_en varchar(500) not null, body_am varchar(500) not null, body_ti varchar(500) not null,
    push_en varchar(500) not null, push_am varchar(500) not null, push_ti varchar(500) not null,
    primary key(event_type)
);

insert into lifecycle_game_template_defaults values
('GAME_AVAILABLE','GAME',json_array('gameName','roomName','scheduledStartTime'),
 'Game available','ጨዋታ ይገኛል','ጸወታ ኣሎ',
 'A game in {roomName} is available: {gameName}, starting {scheduledStartTime} UTC.',
 'በ{roomName} ውስጥ {gameName} ጨዋታ ይገኛል፤ በ{scheduledStartTime} UTC ይጀምራል።',
 'ኣብ {roomName} {gameName} ጸወታ ኣሎ፤ ብ{scheduledStartTime} UTC ክጅምር እዩ።',
 'A game is available to join.','አዲስ ጨዋታ ለመቀላቀል ይገኛል።','ሓድሽ ጸወታ ንምጽንባር ኣሎ።'),
('GAME_REGISTRATION_OPENED','GAME',json_array('gameName','roomName','scheduledStartTime'),
 'Registration is open','ምዝገባ ተከፍቷል','ምዝገባ ተኸፊቱ',
 'Registration is open for {gameName} in {roomName}, starting {scheduledStartTime} UTC.',
 'ለ{roomName} ውስጥ {gameName} ምዝገባ ተከፍቷል፤ በ{scheduledStartTime} UTC ይጀምራል።',
 'ን{gameName} ኣብ {roomName} ምዝገባ ተኸፊቱ፤ ብ{scheduledStartTime} UTC ክጅምር እዩ።',
 'Registration is open for a game.','ለጨዋታ ምዝገባ ተከፍቷል።','ንጸወታ ምዝገባ ተኸፊቱ።'),
('NEXT_GAME_AVAILABLE','GAME',json_array('gameName','roomName','scheduledStartTime'),
 'Next game available','ቀጣዩ ጨዋታ ይገኛል','ዝቕጽል ጸወታ ኣሎ',
 'The next game in {roomName} is {gameName}, starting {scheduledStartTime} UTC.',
 'በ{roomName} የሚቀጥለው {gameName} ጨዋታ በ{scheduledStartTime} UTC ይጀምራል።',
 'ኣብ {roomName} ዝቕጽል {gameName} ጸወታ ብ{scheduledStartTime} UTC ክጅምር እዩ።',
 'The next game is available.','ቀጣዩ ጨዋታ ይገኛል።','ዝቕጽል ጸወታ ኣሎ።'),
('GAME_STARTED','GAME',json_array('gameName','roomName'),
 'Game started','ጨዋታ ተጀምሯል','ጸወታ ጀሚሩ',
 '{gameName} in {roomName} has started.', '{roomName} ውስጥ {gameName} ተጀምሯል።',
 '{gameName} ኣብ {roomName} ጀሚሩ።',
 'Your game has started.','ጨዋታዎ ተጀምሯል።','ጸወታኻ ጀሚሩ።'),
('GAME_RESCHEDULED','GAME',json_array('gameName','roomName','scheduledStartTime'),
 'Game rescheduled','ጨዋታ እንደገና ተወስኗል','ጸወታ እንደገና ተመዲቡ',
 '{gameName} in {roomName} is now scheduled for {scheduledStartTime} UTC.',
 'በ{roomName} ያለው {gameName} አሁን ለ{scheduledStartTime} UTC ተወስኗል።',
 '{gameName} ኣብ {roomName} ሕጂ ን{scheduledStartTime} UTC ተመዲቡ።',
 'Your game schedule has changed.','የጨዋታዎ ሰዓት ተቀይሯል።','መደብ ጸወታኻ ተቐይሩ።'),
('GAME_DELAYED','GAME',json_array('gameName','roomName','scheduledStartTime'),
 'Game delayed','ጨዋታ ዘግይቷል','ጸወታ ደንጉዩ',
 '{gameName} in {roomName} has been delayed. It is now scheduled for {scheduledStartTime} UTC.',
 'በ{roomName} ያለው {gameName} ዘግይቷል። አሁን ለ{scheduledStartTime} UTC ተወስኗል።',
 '{gameName} ኣብ {roomName} ደንጉዩ። ሕጂ ን{scheduledStartTime} UTC ተመዲቡ።',
 'Your game has been delayed.','ጨዋታዎ ዘግይቷል።','ጸወታኻ ደንጉዩ።'),
('GAME_CANCELLED','GAME',json_array('gameName','amount','currency'),
 'Game cancelled','ጨዋታ ተሰርዟል','ጸወታ ተሰሪዙ',
 '{gameName} was cancelled. {amount} {currency} in ticket refunds has been returned to your wallet.',
 '{gameName} ተሰርዟል። የቲኬት ተመላሽ {amount} {currency} ወደ ኪስ ቦርሳዎ ተመልሷል።',
 '{gameName} ተሰሪዙ። ናይ ቲኬት ምምላስ {amount} {currency} ናብ ዋሌትካ ተመሊሱ።',
 'Your game was cancelled; ticket refunds were processed.','ጨዋታው ተሰርዟል፤ ተመላሾች ተከናውነዋል።','ጸወታ ተሰሪዙ፤ ምምላስ ተፈጺሙ።'),
('GAME_TICKET_SALES_CLOSED','GAME',json_array('gameName','roomName'),
 'Ticket sales closed','የቲኬት ሽያጭ ተዘግቷል','ሽያጭ ቲኬት ተዓጽዩ',
 'Ticket sales for {gameName} in {roomName} are now closed.',
 'በ{roomName} ውስጥ ለ{gameName} የቲኬት ሽያጭ ተዘግቷል።',
 'ኣብ {roomName} ናይ {gameName} ሽያጭ ቲኬት ተዓጽዩ።',
 'Ticket sales for your game are closed.','የጨዋታዎ የቲኬት ሽያጭ ተዘግቷል።','ሽያጭ ቲኬት ጸወታኻ ተዓጽዩ።'),
('GAME_COMPLETED','GAME',json_array('gameName','roomName'),
 'Game completed','ጨዋታ ተጠናቋል','ጸወታ ተዛዚሙ',
 '{gameName} in {roomName} is complete. View the game history for its results.',
 'በ{roomName} ያለው {gameName} ተጠናቋል። ውጤቱን በጨዋታ ታሪክ ይመልከቱ።',
 '{gameName} ኣብ {roomName} ተዛዚሙ። ውጽኢቱ ኣብ ታሪኽ ጸወታ ርአ።',
 'Your game is complete.','ጨዋታዎ ተጠናቋል።','ጸወታኻ ተዛዚሙ።'),
('GAME_RESULTS_AVAILABLE','GAME',json_array('gameName','roomName'),
 'Game results available','የጨዋታ ውጤት ይገኛል','ውጽኢት ጸወታ ኣሎ',
 'Results for {gameName} in {roomName} are available in your game history.',
 'የ{roomName} ውስጥ {gameName} ውጤቶች በጨዋታ ታሪክዎ ይገኛሉ።',
 'ውጽኢት {gameName} ኣብ {roomName} ኣብ ታሪኽ ጸወታኻ ኣሎ።',
 'Game results are available.','የጨዋታ ውጤት ይገኛል።','ውጽኢት ጸወታ ኣሎ።');

insert into notification_templates(template_key, event_type, category, locale, title_template, body_template,
    action_label_template, push_title_template, push_body_template, supported_variables, active, version,
    created_at, updated_at)
select concat(d.event_type, ':', l.locale), d.event_type, d.category, l.locale,
       case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
       case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
       case l.locale when 'en' then 'View' else 'ክፈት' end,
       'Sunset Bingo',
       case l.locale when 'am' then d.push_am when 'ti' then d.push_ti else d.push_en end,
       d.variables, true, case when d.event_type = 'NEXT_GAME_AVAILABLE' then 2 else 1 end,
       current_timestamp(6), current_timestamp(6)
from lifecycle_game_template_defaults d
cross join (select 'en' locale union all select 'am' union all select 'ti') l;

drop temporary table lifecycle_game_template_defaults;
