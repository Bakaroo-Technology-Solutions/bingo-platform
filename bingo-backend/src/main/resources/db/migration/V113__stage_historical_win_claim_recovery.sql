CREATE TABLE bingo_historical_claim_recovery_sessions (
    session_id BIGINT NOT NULL PRIMARY KEY,
    status VARCHAR(32) NOT NULL,
    latest_assessment_id BIGINT NULL,
    processed_by_user_id BIGINT NULL,
    processed_at TIMESTAMP(6) NULL,
    updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    CONSTRAINT fk_historical_claim_recovery_session
        FOREIGN KEY (session_id) REFERENCES bingo_sessions (id),
    CONSTRAINT fk_historical_claim_recovery_processor
        FOREIGN KEY (processed_by_user_id) REFERENCES users (id),
    INDEX idx_historical_claim_recovery_status_session (status, session_id)
);

CREATE TABLE bingo_historical_claim_recovery_assessments (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    session_id BIGINT NOT NULL,
    assessed_by_user_id BIGINT NOT NULL,
    assessed_at TIMESTAMP(6) NOT NULL,
    processed_by_user_id BIGINT NULL,
    status VARCHAR(32) NOT NULL,
    report_sha256 CHAR(64) NOT NULL,
    report_json LONGTEXT NOT NULL,
    final_report_json LONGTEXT NULL,
    processed_at TIMESTAMP(6) NULL,
    claims_created INT NOT NULL DEFAULT 0,
    CONSTRAINT fk_historical_claim_recovery_assessment_session
        FOREIGN KEY (session_id) REFERENCES bingo_sessions (id),
    CONSTRAINT fk_historical_claim_recovery_assessment_user
        FOREIGN KEY (assessed_by_user_id) REFERENCES users (id),
    CONSTRAINT fk_historical_claim_recovery_assessment_processor
        FOREIGN KEY (processed_by_user_id) REFERENCES users (id),
    INDEX idx_historical_claim_recovery_assessment_session (session_id, id)
);

INSERT INTO bingo_historical_claim_recovery_sessions (session_id, status)
SELECT id, 'ASSESSMENT_REQUIRED'
FROM bingo_sessions
WHERE state = 'CLOSED';
