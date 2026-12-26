alter table user_roles
    add constraint chk_user_roles_player_only
        check (role = 'PLAYER');
