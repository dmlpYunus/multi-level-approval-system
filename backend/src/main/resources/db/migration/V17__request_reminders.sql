-- When each reminder went out: a request is reminded once at half of its time, and once at 90%.
ALTER TABLE approval_request ADD COLUMN first_reminded_at TIMESTAMPTZ, ADD COLUMN second_reminded_at TIMESTAMPTZ;
