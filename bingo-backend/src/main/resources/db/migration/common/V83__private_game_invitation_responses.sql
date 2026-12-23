ALTER TABLE private_game_invited_players
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT 'INVITED',
    ADD COLUMN responded_at TIMESTAMP(6) NULL,
    ADD CONSTRAINT ck_private_game_invited_status
        CHECK (status IN ('INVITED', 'ACCEPTED', 'DECLINED'));
