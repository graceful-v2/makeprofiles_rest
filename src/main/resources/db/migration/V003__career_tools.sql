CREATE TABLE mp_job_listing (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    external_id VARCHAR(150) NOT NULL,
    source VARCHAR(80) NOT NULL,
    title VARCHAR(240) NOT NULL,
    company VARCHAR(180) NOT NULL,
    location VARCHAR(220) NOT NULL,
    skills TEXT NOT NULL,
    application_url VARCHAR(1800) NOT NULL,
    verified_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at DATETIME NOT NULL,
    UNIQUE KEY mp_job_source (source, external_id),
    INDEX mp_job_active (expires_at, verified_at)
);
CREATE TABLE mp_saved_job (
    user_id BIGINT NOT NULL,
    job_id BIGINT NOT NULL,
    PRIMARY KEY (user_id,job_id),
    FOREIGN KEY (job_id) REFERENCES mp_job_listing(id)
);
CREATE TABLE mp_job_application (
    user_id BIGINT NOT NULL,
    job_id BIGINT NOT NULL,
    status VARCHAR(20) NOT NULL,
    updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id,job_id),
    FOREIGN KEY (job_id) REFERENCES mp_job_listing(id)
);
CREATE TABLE mp_ai_usage (
    user_id BIGINT NOT NULL,
    usage_day DATE NOT NULL,
    requests INT NOT NULL,
    PRIMARY KEY (user_id,usage_day)
);
