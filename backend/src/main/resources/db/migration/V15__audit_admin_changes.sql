-- Admin changes join the chain: they concern no request, and they record the values before and after.
ALTER TABLE audit_entry ALTER COLUMN request_id DROP NOT NULL, ADD COLUMN changes TEXT;
