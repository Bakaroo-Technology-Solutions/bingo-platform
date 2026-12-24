create table signup_reward_eligibilities (
    id bigint not null auto_increment primary key,
    player_id bigint not null,
    policy_id bigint not null,
    reward_amount decimal(19,2) not null,
    currency varchar(3) not null,
    created_at timestamp(6) not null,
    constraint uk_signup_reward_eligibilities_policy_player unique (policy_id, player_id),
    constraint fk_signup_reward_eligibilities_player foreign key (player_id) references users (id),
    constraint fk_signup_reward_eligibilities_policy foreign key (policy_id) references signup_reward_policies (id),
    index idx_signup_reward_eligibilities_player (player_id)
);
