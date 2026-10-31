-- When an order stopped waiting for approval (approved, rejected, expired or cancelled).
ALTER TABLE trade_order ADD COLUMN closed_at TIMESTAMPTZ;
