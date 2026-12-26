CREATE TABLE mp_legacy_pdf_job (
    id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    purchased_at TIMESTAMP NULL,
    INDEX mp_legacy_pdf_owner (user_id, created_at)
);
