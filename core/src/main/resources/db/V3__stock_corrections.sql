CREATE TABLE stock_corrections (
  id TEXT PRIMARY KEY, batch_id TEXT NOT NULL REFERENCES batches(id),
  units_before INTEGER NOT NULL, delta INTEGER NOT NULL, reason TEXT NOT NULL,
  note TEXT NOT NULL DEFAULT '', created_at TEXT NOT NULL);
CREATE INDEX stock_corrections_batch ON stock_corrections (batch_id, created_at);
