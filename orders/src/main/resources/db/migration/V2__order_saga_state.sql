-- Orders are one book each; the amount now comes from the books service.
ALTER TABLE orders DROP COLUMN quantity;
ALTER TABLE orders DROP COLUMN total_amount;
ALTER TABLE orders ADD COLUMN amount NUMERIC(12, 2);
ALTER TABLE orders ADD COLUMN failure_reason VARCHAR(255);
-- Toy card pin, kept so the saga can send the payment command from the order row alone.
ALTER TABLE orders ADD COLUMN payment_pin VARCHAR(255);

-- Orders created before the saga existed never completed.
UPDATE orders SET status = 'CANCELLED', failure_reason = 'Created before saga'
WHERE status IS NULL OR status = 'CREATED';
ALTER TABLE orders ALTER COLUMN status SET NOT NULL;
