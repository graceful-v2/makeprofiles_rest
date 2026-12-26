CREATE TABLE mp_career_work (
    id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    category VARCHAR(32) NOT NULL,
    title VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX mp_career_work_owner (user_id, category, created_at)
);
CREATE TABLE mp_feature_entitlement (
    user_id BIGINT NOT NULL,
    feature VARCHAR(80) NOT NULL,
    expires_at DATETIME NULL,
    PRIMARY KEY (user_id, feature)
);
