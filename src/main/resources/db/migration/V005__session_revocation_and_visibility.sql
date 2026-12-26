CREATE TABLE mp_revoked_session (
    id CHAR(36) PRIMARY KEY,
    expires_at DATETIME NOT NULL,
    INDEX mp_revocation_expiry (expires_at)
);
CREATE TABLE mp_profile_visibility (
    user_id BIGINT PRIMARY KEY,
    recruiter_visible BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
);
