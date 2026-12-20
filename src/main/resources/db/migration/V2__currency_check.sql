UPDATE transactions SET currency = UPPER(BTRIM(currency));
UPDATE invoices SET currency = UPPER(BTRIM(currency));

ALTER TABLE transactions
    ADD CONSTRAINT transactions_currency_check CHECK (BTRIM(currency) ~ '^[A-Z]{3}$');

ALTER TABLE invoices
    ADD CONSTRAINT invoices_currency_check CHECK (BTRIM(currency) ~ '^[A-Z]{3}$');
