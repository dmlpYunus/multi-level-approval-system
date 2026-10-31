-- An approver may explain a decision; optional, at most 500 characters.
ALTER TABLE approval_decision ADD COLUMN reason TEXT;
