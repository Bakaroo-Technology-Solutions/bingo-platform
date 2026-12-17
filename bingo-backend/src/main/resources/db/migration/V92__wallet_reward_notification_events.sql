insert into notification_event_channel_defaults(event_type, channel, enabled, updated_at)
select e.event_type, c.channel, c.enabled, current_timestamp(6)
from (
    select 'WALLET_TRANSFER_SENT' event_type union all select 'WALLET_TRANSFER_RECEIVED' union all
    select 'WALLET_ADJUSTMENT_CREDITED' union all select 'WALLET_ADJUSTMENT_DEBITED' union all
    select 'SIGNUP_REWARD_CREDITED' union all select 'REFERRAL_REWARD_CREDITED' union all
    select 'WALLET_CREDIT_REWARD_GRANTED' union all select 'PROMOTIONAL_REWARD_CREDITED' union all
    select 'DAILY_CHALLENGE_REWARD_CLAIMED'
) e cross join (
    select 'IN_APP' channel, true enabled union all select 'PUSH', true
) c
where true
on duplicate key update enabled=values(enabled), updated_at=values(updated_at);

create temporary table wallet_reward_template_defaults (
    event_type varchar(80) not null primary key,
    category varchar(32) not null,
    variables json not null,
    title_en varchar(160) not null, title_am varchar(160) not null, title_ti varchar(160) not null,
    body_en varchar(500) not null, body_am varchar(500) not null, body_ti varchar(500) not null,
    push_en varchar(500) not null, push_am varchar(500) not null, push_ti varchar(500) not null
);

insert into wallet_reward_template_defaults values
('WALLET_TRANSFER_SENT','WALLET',json_array('amount','currency','safeTransactionReference'),'Transfer sent','ዝውውር ተልኳል','ምትሕልላፍ ተላኢኹ','You sent {amount} {currency} from your wallet.','{amount} {currency} ከኪስ ቦርሳዎ ልከዋል።','{amount} {currency} ካብ ዋሌትካ ሰዲድካ።','A wallet transfer was completed.','የኪስ ቦርሳ ዝውውር ተፈጽሟል።','ምትሕልላፍ ዋሌት ተፈጺሙ።'),
('WALLET_TRANSFER_RECEIVED','WALLET',json_array('amount','currency','safeTransactionReference'),'Transfer received','ዝውውር ደርሷል','ምትሕልላፍ በጺሑ','You received {amount} {currency} in your wallet.','{amount} {currency} ወደ ኪስ ቦርሳዎ ደርሷል።','{amount} {currency} ናብ ዋሌትካ በጺሑ።','A wallet transfer was received.','የኪስ ቦርሳ ዝውውር ደርሷል።','ምትሕልላፍ ዋሌት በጺሑ።'),
('WALLET_ADJUSTMENT_CREDITED','WALLET',json_array('amount','currency'),'Wallet credited','የኪስ ቦርሳ ተጨምሯል','ዋሌት ተወሲኹ','{amount} {currency} was added to your wallet.','{amount} {currency} ወደ ኪስ ቦርሳዎ ተጨምሯል።','{amount} {currency} ናብ ዋሌትካ ተወሲኹ።','Your wallet was updated.','የኪስ ቦርሳዎ ተዘምኗል።','ዋሌትካ ተሓዲሱ።'),
('WALLET_ADJUSTMENT_DEBITED','WALLET',json_array('amount','currency'),'Wallet updated','የኪስ ቦርሳ ተዘምኗል','ዋሌት ተሓዲሱ','{amount} {currency} was deducted from your wallet.','{amount} {currency} ከኪስ ቦርሳዎ ተቀንሷል።','{amount} {currency} ካብ ዋሌትካ ተቐኒሱ።','Your wallet was updated.','የኪስ ቦርሳዎ ተዘምኗል።','ዋሌትካ ተሓዲሱ።'),
('SIGNUP_REWARD_CREDITED','REWARD',json_array('rewardName','rewardAmount','currency'),'Signup reward received','የምዝገባ ሽልማት ደርሷል','ሽልማት ምዝገባ በጺሑ','{rewardName}: {rewardAmount} {currency} was added to your promotional balance.','{rewardName}: {rewardAmount} {currency} ወደ የማስተዋወቂያ ቀሪ ሂሳብዎ ተጨምሯል።','{rewardName}: {rewardAmount} {currency} ናብ ሚዛን ማስተዋወቂኡ ተወሲኹ።','A promotional reward was added to your account.','የማስተዋወቂያ ሽልማት ወደ መለያዎ ተጨምሯል።','ሽልማት ማስተዋወቂኡ ናብ ሕሳብካ ተወሲኹ።'),
('REFERRAL_REWARD_CREDITED','REWARD',json_array('rewardName','rewardAmount','currency'),'Referral reward received','የሪፈራል ሽልማት ደርሷል','ሽልማት ሪፈራል በጺሑ','{rewardName}: {rewardAmount} {currency} was added to your promotional balance.','{rewardName}: {rewardAmount} {currency} ወደ የማስተዋወቂያ ቀሪ ሂሳብዎ ተጨምሯል።','{rewardName}: {rewardAmount} {currency} ናብ ሚዛን ማስተዋወቂኡ ተወሲኹ።','A promotional reward was added to your account.','የማስተዋወቂያ ሽልማት ወደ መለያዎ ተጨምሯል።','ሽልማት ማስተዋወቂኡ ናብ ሕሳብካ ተወሲኹ።'),
('WALLET_CREDIT_REWARD_GRANTED','REWARD',json_array('rewardName','rewardAmount','currency'),'Wallet credit reward received','የኪስ ቦርሳ ሽልማት ደርሷል','ሽልማት ዋሌት በጺሑ','{rewardName}: {rewardAmount} {currency} was added to your promotional balance.','{rewardName}: {rewardAmount} {currency} ወደ የማስተዋወቂያ ቀሪ ሂሳብዎ ተጨምሯል።','{rewardName}: {rewardAmount} {currency} ናብ ሚዛን ማስተዋወቂኡ ተወሲኹ።','A promotional reward was added to your account.','የማስተዋወቂያ ሽልማት ወደ መለያዎ ተጨምሯል።','ሽልማት ማስተዋወቂኡ ናብ ሕሳብካ ተወሲኹ።'),
('PROMOTIONAL_REWARD_CREDITED','REWARD',json_array('rewardName','rewardAmount','currency'),'Promotional reward received','የማስተዋወቂያ ሽልማት ደርሷል','ሽልማት ማስተዋወቂኡ በጺሑ','{rewardName}: {rewardAmount} {currency} was added to your promotional balance.','{rewardName}: {rewardAmount} {currency} ወደ የማስተዋወቂያ ቀሪ ሂሳብዎ ተጨምሯል።','{rewardName}: {rewardAmount} {currency} ናብ ሚዛን ማስተዋወቂኡ ተወሲኹ።','A promotional reward was added to your account.','የማስተዋወቂያ ሽልማት ወደ መለያዎ ተጨምሯል።','ሽልማት ማስተዋወቂኡ ናብ ሕሳብካ ተወሲኹ።'),
('DAILY_CHALLENGE_REWARD_CLAIMED','REWARD',json_array(),'Challenge reward claimed','የዕለት ተግዳሮት ሽልማት ተጠይቋል','ሽልማት ተግዳሮት ተሓቲቱ','Your daily challenge points were added to your community progress.','የዕለት ተግዳሮት ነጥቦችዎ ወደ ማህበረሰብ እድገትዎ ተጨምረዋል።','ነጥብ ተግዳሮትካ ናብ ምዕባለ ማሕበረሰብ ተወሲኹ።','A daily challenge reward was claimed.','የዕለት ተግዳሮት ሽልማት ተጠይቋል።','ሽልማት ተግዳሮት ተሓቲቱ።');

insert into notification_templates(template_key,event_type,category,locale,title_template,body_template,
    action_label_template,push_title_template,push_body_template,supported_variables,active,version,created_at,updated_at)
select concat(d.event_type,':',l.locale),d.event_type,d.category,l.locale,
    case l.locale when 'am' then d.title_am when 'ti' then d.title_ti else d.title_en end,
    case l.locale when 'am' then d.body_am when 'ti' then d.body_ti else d.body_en end,
    case l.locale when 'en' then 'View' else 'ክፈት' end,'Sunset Bingo',
    case l.locale when 'am' then d.push_am when 'ti' then d.push_ti else d.push_en end,
    d.variables,true,1,current_timestamp(6),current_timestamp(6)
from wallet_reward_template_defaults d
cross join (select 'en' locale union all select 'am' union all select 'ti') l
where true
on duplicate key update event_type=values(event_type), category=values(category),
    title_template=values(title_template), body_template=values(body_template),
    push_title_template=values(push_title_template), push_body_template=values(push_body_template),
    supported_variables=values(supported_variables), active=true;

drop temporary table wallet_reward_template_defaults;
