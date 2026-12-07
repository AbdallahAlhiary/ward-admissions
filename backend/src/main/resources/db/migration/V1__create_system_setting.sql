-- Operational settings an administrator can change at run time (for example the
-- default planned length of stay offered on the admission form). Values are
-- validated by the application; the key list is fixed by later migrations.
CREATE TABLE system_setting (
    setting_key   varchar(64)  PRIMARY KEY CHECK (setting_key ~ '^[a-z][a-z0-9_.]*$'),
    setting_value varchar(512) NOT NULL,
    updated_at    timestamptz  NOT NULL DEFAULT now(),
    updated_by    varchar(64)  NOT NULL DEFAULT 'system'
);

COMMENT ON TABLE system_setting IS 'Administrator-editable operational settings';
