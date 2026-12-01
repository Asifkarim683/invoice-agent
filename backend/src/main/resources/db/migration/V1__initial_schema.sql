CREATE TABLE users (
    id CHAR(36) NOT NULL,
    email VARCHAR(255) NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    full_name VARCHAR(120) NOT NULL,
    role ENUM('USER', 'REVIEWER', 'ADMIN') NOT NULL DEFAULT 'USER',
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    failed_login_count INT NOT NULL DEFAULT 0,
    locked_until DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_users_email UNIQUE (email)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE refresh_tokens (
    id CHAR(36) NOT NULL,
    user_id CHAR(36) NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    revoked_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_refresh_tokens_token_hash UNIQUE (token_hash),
    CONSTRAINT fk_refresh_tokens_user FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE,
    INDEX idx_refresh_tokens_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE categories (
    id CHAR(36) NOT NULL,
    name VARCHAR(60) NOT NULL,
    description VARCHAR(255) NULL,
    is_active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_categories_name UNIQUE (name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invoices (
    id CHAR(36) NOT NULL,
    uploaded_by CHAR(36) NOT NULL,
    original_filename VARCHAR(255) NOT NULL,
    stored_filename VARCHAR(80) NOT NULL,
    mime_type VARCHAR(100) NOT NULL,
    file_size_bytes BIGINT NOT NULL,
    file_sha256 CHAR(64) NOT NULL,
    status ENUM('UPLOADED', 'PROCESSING', 'NEEDS_REVIEW', 'AUTO_APPROVED', 'APPROVED', 'REJECTED', 'FAILED') NOT NULL,
    status_reason VARCHAR(255) NULL,
    overall_confidence DECIMAL(4, 3) NULL,
    reviewed_by CHAR(36) NULL,
    reviewed_at DATETIME(3) NULL,
    version INT NOT NULL DEFAULT 0,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_invoices_stored_filename UNIQUE (stored_filename),
    CONSTRAINT fk_invoices_uploaded_by FOREIGN KEY (uploaded_by) REFERENCES users (id),
    CONSTRAINT fk_invoices_reviewed_by FOREIGN KEY (reviewed_by) REFERENCES users (id),
    INDEX idx_invoices_uploaded_by_created_at (uploaded_by, created_at),
    INDEX idx_invoices_status_created_at (status, created_at),
    INDEX idx_invoices_file_sha256 (file_sha256)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE invoice_data (
    invoice_id CHAR(36) NOT NULL,
    vendor_name VARCHAR(255) NULL,
    vendor_normalized VARCHAR(255) NULL,
    invoice_number VARCHAR(100) NULL,
    invoice_date DATE NULL,
    due_date DATE NULL,
    currency CHAR(3) NULL,
    subtotal DECIMAL(14, 2) NULL,
    tax_amount DECIMAL(14, 2) NULL,
    total_amount DECIMAL(14, 2) NULL,
    category_id CHAR(36) NULL,
    extraction_confidence DECIMAL(4, 3) NULL,
    field_confidence JSON NULL,
    is_user_corrected BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    PRIMARY KEY (invoice_id),
    CONSTRAINT fk_invoice_data_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_invoice_data_category FOREIGN KEY (category_id) REFERENCES categories (id),
    INDEX idx_invoice_data_duplicate (vendor_normalized, invoice_number, total_amount),
    INDEX idx_invoice_data_invoice_date (invoice_date),
    INDEX idx_invoice_data_category_id (category_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE line_items (
    id CHAR(36) NOT NULL,
    invoice_id CHAR(36) NOT NULL,
    line_no INT NOT NULL,
    description VARCHAR(500) NOT NULL,
    quantity DECIMAL(12, 3) NULL,
    unit_price DECIMAL(14, 2) NULL,
    line_total DECIMAL(14, 2) NOT NULL,
    category_id CHAR(36) NULL,
    category_confidence DECIMAL(4, 3) NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_line_items_invoice_line_no UNIQUE (invoice_id, line_no),
    CONSTRAINT fk_line_items_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_line_items_category FOREIGN KEY (category_id) REFERENCES categories (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE validation_results (
    id CHAR(36) NOT NULL,
    invoice_id CHAR(36) NOT NULL,
    rule_code VARCHAR(50) NOT NULL,
    severity ENUM('BLOCKING', 'WARNING', 'INFO') NOT NULL,
    passed BOOLEAN NOT NULL,
    message VARCHAR(500) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT fk_validation_results_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    INDEX idx_validation_results_invoice_id (invoice_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE agent_runs (
    id CHAR(36) NOT NULL,
    invoice_id CHAR(36) NULL,
    agent_name ENUM('EXTRACTION', 'CATEGORIZATION', 'VALIDATION', 'REPORT') NOT NULL,
    status ENUM('SUCCESS', 'FAILED') NOT NULL,
    duration_ms INT NOT NULL,
    error_code VARCHAR(50) NULL,
    model VARCHAR(100) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT fk_agent_runs_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE SET NULL,
    INDEX idx_agent_runs_invoice_created_at (invoice_id, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE corrections (
    id CHAR(36) NOT NULL,
    invoice_id CHAR(36) NOT NULL,
    field_name VARCHAR(60) NOT NULL,
    old_value VARCHAR(500) NULL,
    new_value VARCHAR(500) NULL,
    corrected_by CHAR(36) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT fk_corrections_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE CASCADE,
    CONSTRAINT fk_corrections_user FOREIGN KEY (corrected_by) REFERENCES users (id),
    INDEX idx_corrections_field_created_at (field_name, created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE monthly_reports (
    id CHAR(36) NOT NULL,
    period CHAR(7) NOT NULL,
    summary_json JSON NOT NULL,
    narrative TEXT NULL,
    generated_by CHAR(36) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    CONSTRAINT uk_monthly_reports_period UNIQUE (period),
    CONSTRAINT fk_monthly_reports_user FOREIGN KEY (generated_by) REFERENCES users (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE audit_log (
    id BIGINT NOT NULL AUTO_INCREMENT,
    actor_type ENUM('USER', 'AGENT', 'SYSTEM') NOT NULL,
    actor_id CHAR(36) NULL,
    action VARCHAR(60) NOT NULL,
    entity_type VARCHAR(40) NULL,
    entity_id CHAR(36) NULL,
    details JSON NULL,
    ip_address VARCHAR(45) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (id),
    INDEX idx_audit_log_created_at (created_at),
    INDEX idx_audit_log_entity (entity_type, entity_id),
    INDEX idx_audit_log_actor_id (actor_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
