-- Passkey roles, a recovery that waits before it takes the account over, and the account's security log.

-- An OWNER passkey manages the account. A GUEST passkey only plays, and stops working at expires_at.
ALTER TABLE webauthn_credential
    ADD COLUMN role       VARCHAR(16) NOT NULL DEFAULT 'OWNER',
    ADD COLUMN expires_at DATETIME(6) NULL;

-- What the page was opened for, and which passkey signed the session in: the security endpoints only
-- answer an OWNER passkey.
ALTER TABLE login_session
    ADD COLUMN intent        VARCHAR(16) NOT NULL DEFAULT 'LOGIN',
    ADD COLUMN credential_id BIGINT      NULL;

-- At most one per account. Until completes_at the passkey made during the recovery signs nobody in and the
-- account's other passkeys still work, so an owner who only lost the recovery code can cancel it.
CREATE TABLE account_recovery
(
    account_id    BIGINT      NOT NULL,
    credential_id BIGINT      NOT NULL,
    started_at    DATETIME(6) NOT NULL,
    completes_at  DATETIME(6) NOT NULL,
    PRIMARY KEY (account_id),
    CONSTRAINT uq_account_recovery_credential UNIQUE (credential_id),
    CONSTRAINT fk_account_recovery_account FOREIGN KEY (account_id) REFERENCES account (id),
    CONSTRAINT fk_account_recovery_credential FOREIGN KEY (credential_id) REFERENCES webauthn_credential (id)
        ON DELETE CASCADE
) ENGINE = InnoDB;

CREATE INDEX idx_account_recovery_completes ON account_recovery (completes_at);

-- What the owner is shown instead of an email: sign-ins, passkey changes and every step of a recovery.
CREATE TABLE account_security_event
(
    id            BIGINT      NOT NULL AUTO_INCREMENT,
    account_id    BIGINT      NOT NULL,
    event_type    VARCHAR(32) NOT NULL,
    -- No foreign key: the log outlives the passkeys it names.
    credential_id BIGINT      NULL,
    client        VARCHAR(16) NULL,
    created_at    DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_account_security_event_account FOREIGN KEY (account_id) REFERENCES account (id)
) ENGINE = InnoDB;

CREATE INDEX idx_account_security_event_account ON account_security_event (account_id, created_at);
CREATE INDEX idx_account_security_event_created ON account_security_event (created_at);
