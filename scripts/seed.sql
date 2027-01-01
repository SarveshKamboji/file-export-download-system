-- Replaces ALL invoice and export data. Local use only.
BEGIN;
TRUNCATE export_job, export_definition, invoice RESTART IDENTITY CASCADE;

INSERT INTO invoice (invoice_no, customer_name, amount, currency, status, issued_on, due_on)
SELECT 'INV-' || lpad(g::text, 7, '0'),
       (ARRAY['Acme Ltd','Globex, Inc.','Initech "India"','Zoë Traders','=Formula Co'])[1 + g % 5],
       round((random() * 100000)::numeric, 2),
       (ARRAY['INR','USD','GBP'])[1 + g % 3],
       (ARRAY['DRAFT','SENT','PAID','OVERDUE'])[1 + floor(random() * 4)::int],
       d, d + 30
FROM generate_series(1, 350000) g
CROSS JOIN LATERAL (SELECT DATE '2025-01-01' + (g % 700) AS d) x;

INSERT INTO export_definition (owner, name, columns, filters)
VALUES
  ('demo-user', 'All invoices',
   '["invoiceNo","customerName","amount","currency","status","issuedOn","dueOn"]', '{}'),
  ('viewer-user', 'Overdue invoices',
   '["invoiceNo","customerName","amount","status","issuedOn"]', '{"status":["OVERDUE"]}');

INSERT INTO export_job (definition_id, owner, columns, filters, status, attempts,
                        row_count, file_size, expires_at, last_error, created_at, finished_at)
SELECT 1, 'demo-user', d.columns, d.filters,
       CASE WHEN g % 10 = 0 THEN 'FAILED' ELSE 'EXPIRED' END,
       CASE WHEN g % 10 = 0 THEN 3 ELSE 1 END,
       CASE WHEN g % 10 <> 0 THEN g % 5000 END,
       CASE WHEN g % 10 <> 0 THEN (g % 5000) * 20 END,
       CASE WHEN g % 10 <> 0 THEN t + interval '7 days' END,
       CASE WHEN g % 10 = 0 THEN 'Seeded failure' END,
       t, t + interval '1 minute'
FROM generate_series(1, 100000) g
JOIN export_definition d ON d.id = 1
CROSS JOIN LATERAL (SELECT now() - interval '8 days' - g * interval '5 minutes' AS t) x;

INSERT INTO export_job (definition_id, owner, columns, filters, status, attempts,
                        row_count, file_size, expires_at, last_error, created_at, finished_at)
SELECT 2, 'viewer-user', d.columns, d.filters,
       CASE WHEN g % 10 = 0 THEN 'FAILED' ELSE 'EXPIRED' END,
       CASE WHEN g % 10 = 0 THEN 3 ELSE 1 END,
       CASE WHEN g % 10 <> 0 THEN g % 500 END,
       CASE WHEN g % 10 <> 0 THEN (g % 500) * 20 END,
       CASE WHEN g % 10 <> 0 THEN t + interval '7 days' END,
       CASE WHEN g % 10 = 0 THEN 'Seeded failure' END,
       t, t + interval '1 minute'
FROM generate_series(1, 50) g
JOIN export_definition d ON d.id = 2
CROSS JOIN LATERAL (SELECT now() - interval '8 days' - g * interval '1 hour' AS t) x;
COMMIT;
ANALYZE;
