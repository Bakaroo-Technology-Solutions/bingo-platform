create table private_game_invite_groups (
    id bigint not null auto_increment primary key,
    owner_id bigint not null,
    name varchar(80) not null,
    created_at timestamp(6) not null,
    constraint fk_private_game_invite_group_owner
        foreign key (owner_id) references users(id),
    constraint uk_private_game_invite_group_name
        unique (owner_id, name)
);

create index idx_private_game_invite_group_owner
    on private_game_invite_groups(owner_id, created_at, id);

create table private_game_invite_group_members (
    group_id bigint not null,
    player_id bigint not null,
    added_at timestamp(6) not null,
    primary key (group_id, player_id),
    constraint fk_private_game_invite_group_member_group
        foreign key (group_id) references private_game_invite_groups(id) on delete cascade,
    constraint fk_private_game_invite_group_member_player
        foreign key (player_id) references users(id)
);

create index idx_private_game_invite_group_member_player
    on private_game_invite_group_members(player_id, group_id);
