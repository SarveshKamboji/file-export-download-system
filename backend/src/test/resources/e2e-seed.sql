INSERT INTO invoice (
    invoice_no,
    customer_name,
    amount,
    currency,
    status,
    issued_on,
    due_on
)
SELECT
    'E2E-INV-' || g,
    'E2E Customer ' || g,
    1500.00 + g,
    'INR',
    'OVERDUE',
    DATE '2026-01-01',
    DATE '2026-01-31'
FROM generate_series(1, 100) g;