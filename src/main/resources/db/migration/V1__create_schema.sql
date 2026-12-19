CREATE TABLE transactions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    external_id VARCHAR(255) NOT NULL,
    type VARCHAR(32) NOT NULL,
    currency CHAR(3) NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    total NUMERIC(19, 4) NOT NULL,
    metadata JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT transactions_type_check CHECK (type IN ('flight', 'hotel', 'rail', 'navan_fee')),
    CONSTRAINT transactions_external_id_key UNIQUE (external_id)
);

CREATE INDEX transactions_occurred_at_id_idx ON transactions (occurred_at DESC, id DESC);

CREATE TABLE transaction_tax_lines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id UUID NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    line_order INT NOT NULL,
    name VARCHAR(255) NOT NULL,
    rate NUMERIC(12, 6),
    amount NUMERIC(19, 4) NOT NULL,
    CONSTRAINT transaction_tax_lines_order_key UNIQUE (transaction_id, line_order)
);

CREATE TABLE transaction_fee_lines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    transaction_id UUID NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    line_order INT NOT NULL,
    name VARCHAR(255) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    CONSTRAINT transaction_fee_lines_order_key UNIQUE (transaction_id, line_order)
);

CREATE TABLE invoices (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    currency CHAR(3) NOT NULL,
    total NUMERIC(19, 4) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX invoices_created_at_id_idx ON invoices (created_at DESC, id DESC);

CREATE TABLE invoice_transaction_snapshots (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    invoice_id UUID NOT NULL REFERENCES invoices (id) ON DELETE CASCADE,
    transaction_id UUID NOT NULL REFERENCES transactions (id) ON DELETE RESTRICT,
    position INT NOT NULL,
    type VARCHAR(32) NOT NULL,
    total NUMERIC(19, 4) NOT NULL,
    metadata JSONB NOT NULL,
    CONSTRAINT invoice_transaction_snapshots_type_check CHECK (type IN ('flight', 'hotel', 'rail', 'navan_fee')),
    CONSTRAINT invoice_transaction_snapshots_position_key UNIQUE (invoice_id, position)
);

CREATE INDEX invoice_transaction_snapshots_transaction_id_idx ON invoice_transaction_snapshots (transaction_id);

CREATE TABLE invoice_tax_lines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    snapshot_id UUID NOT NULL REFERENCES invoice_transaction_snapshots (id) ON DELETE CASCADE,
    line_order INT NOT NULL,
    name VARCHAR(255) NOT NULL,
    rate NUMERIC(12, 6),
    amount NUMERIC(19, 4) NOT NULL,
    CONSTRAINT invoice_tax_lines_order_key UNIQUE (snapshot_id, line_order)
);

CREATE TABLE invoice_fee_lines (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    snapshot_id UUID NOT NULL REFERENCES invoice_transaction_snapshots (id) ON DELETE CASCADE,
    line_order INT NOT NULL,
    name VARCHAR(255) NOT NULL,
    amount NUMERIC(19, 4) NOT NULL,
    CONSTRAINT invoice_fee_lines_order_key UNIQUE (snapshot_id, line_order)
);
