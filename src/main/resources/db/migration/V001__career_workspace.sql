CREATE TABLE mp_resume (
    id CHAR(36) PRIMARY KEY,
    user_id BIGINT NOT NULL,
    title VARCHAR(120) NOT NULL,
    draft JSON NOT NULL,
    revision BIGINT NOT NULL DEFAULT 0,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    INDEX mp_resume_owner (user_id, updated_at)
);
CREATE TABLE mp_resume_version (
    id CHAR(36) PRIMARY KEY,
    resume_id CHAR(36) NOT NULL,
    revision BIGINT NOT NULL,
    snapshot JSON NOT NULL,
    template_name VARCHAR(100) NOT NULL,
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY mp_resume_revision (resume_id, revision),
    FOREIGN KEY (resume_id) REFERENCES mp_resume(id)
);
CREATE TABLE mp_pdf_job (
    id CHAR(36) PRIMARY KEY,
    version_id CHAR(36) NOT NULL,
    state VARCHAR(16) NOT NULL,
    pages INT,
    failure_reason VARCHAR(30),
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    UNIQUE KEY mp_pdf_version (version_id),
    INDEX mp_pdf_state (state, updated_at),
    FOREIGN KEY (version_id) REFERENCES mp_resume_version(id)
);
CREATE TABLE mp_resume_purchase (
    version_id CHAR(36) PRIMARY KEY,
    purchased_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    FOREIGN KEY (version_id) REFERENCES mp_resume_version(id)
);
CREATE TABLE mp_resume_download (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    version_id CHAR(36) NOT NULL,
    downloaded_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX mp_download_version (version_id, downloaded_at),
    FOREIGN KEY (version_id) REFERENCES mp_resume_version(id)
);
