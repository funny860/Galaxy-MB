CREATE TABLE products (
  id TEXT PRIMARY KEY, name TEXT NOT NULL, name_key TEXT NOT NULL,
  generic_name TEXT NOT NULL DEFAULT '', manufacturer TEXT NOT NULL DEFAULT '',
  hsn TEXT NOT NULL DEFAULT '', gst_bp INTEGER NOT NULL,
  pack_size INTEGER NOT NULL CHECK (pack_size > 0), unit TEXT NOT NULL,
  schedule TEXT NOT NULL, default_discount_bp INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL, UNIQUE (name_key, pack_size));
CREATE TABLE barcodes (code TEXT PRIMARY KEY, product_id TEXT NOT NULL REFERENCES products(id));
CREATE TABLE batches (
  id TEXT PRIMARY KEY, short_code TEXT NOT NULL UNIQUE,
  product_id TEXT NOT NULL REFERENCES products(id), batch_no TEXT NOT NULL,
  expiry TEXT NOT NULL, mrp_paise INTEGER NOT NULL, purchase_rate_paise INTEGER NOT NULL,
  units_in_stock INTEGER NOT NULL, updated_at TEXT NOT NULL,
  UNIQUE (product_id, batch_no));
CREATE TABLE customers (phone TEXT PRIMARY KEY, name TEXT NOT NULL, updated_at TEXT NOT NULL);
CREATE TABLE purchases (
  id TEXT PRIMARY KEY, distributor TEXT NOT NULL, distributor_key TEXT NOT NULL,
  invoice_no TEXT NOT NULL, invoice_date TEXT NOT NULL, imported_at TEXT NOT NULL,
  UNIQUE (distributor_key, invoice_no));
CREATE TABLE purchase_lines (
  purchase_id TEXT NOT NULL REFERENCES purchases(id), row_no INTEGER NOT NULL,
  batch_id TEXT NOT NULL REFERENCES batches(id), packs INTEGER NOT NULL,
  free_packs INTEGER NOT NULL, rate_paise INTEGER NOT NULL, PRIMARY KEY (purchase_id, row_no));
CREATE TABLE bills (
  id TEXT PRIMARY KEY, bill_no TEXT NOT NULL UNIQUE, created_at TEXT NOT NULL,
  customer_phone TEXT NOT NULL DEFAULT '', customer_name TEXT NOT NULL DEFAULT '',
  patient_name TEXT NOT NULL DEFAULT '', patient_address TEXT NOT NULL DEFAULT '',
  doctor_name TEXT NOT NULL DEFAULT '', doctor_address TEXT NOT NULL DEFAULT '',
  payable_paise INTEGER NOT NULL, cancelled INTEGER NOT NULL DEFAULT 0, cancelled_at TEXT);
CREATE INDEX bills_created_at ON bills (created_at);
CREATE TABLE bill_lines (
  bill_id TEXT NOT NULL REFERENCES bills(id), line_no INTEGER NOT NULL,
  product_id TEXT NOT NULL REFERENCES products(id), batch_id TEXT NOT NULL REFERENCES batches(id),
  product_name TEXT NOT NULL, hsn TEXT NOT NULL, batch_no TEXT NOT NULL, expiry TEXT NOT NULL,
  units INTEGER NOT NULL, pack_size INTEGER NOT NULL, unit TEXT NOT NULL,
  mrp_paise INTEGER NOT NULL, gst_bp INTEGER NOT NULL, discount_bp INTEGER NOT NULL,
  schedule TEXT NOT NULL, PRIMARY KEY (bill_id, line_no));
CREATE TABLE drafts (
  id TEXT PRIMARY KEY, created_at TEXT NOT NULL, updated_at TEXT NOT NULL,
  customer_phone TEXT NOT NULL DEFAULT '', customer_name TEXT NOT NULL DEFAULT '',
  patient_name TEXT NOT NULL DEFAULT '', patient_address TEXT NOT NULL DEFAULT '',
  doctor_name TEXT NOT NULL DEFAULT '', doctor_address TEXT NOT NULL DEFAULT '');
CREATE TABLE draft_lines (
  draft_id TEXT NOT NULL REFERENCES drafts(id) ON DELETE CASCADE, line_no INTEGER NOT NULL,
  product_id TEXT NOT NULL REFERENCES products(id), batch_id TEXT NOT NULL REFERENCES batches(id),
  units INTEGER NOT NULL, discount_bp INTEGER NOT NULL, PRIMARY KEY (draft_id, line_no));
CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT NOT NULL);
CREATE TABLE sequences (name TEXT PRIMARY KEY, next_value INTEGER NOT NULL);
CREATE TABLE changes (
  seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT NOT NULL UNIQUE, counter INTEGER NOT NULL,
  kind TEXT NOT NULL, entity TEXT NOT NULL, body TEXT NOT NULL, created_at TEXT NOT NULL);
CREATE INDEX changes_entity ON changes (kind, entity);
CREATE TABLE counters (number INTEGER PRIMARY KEY, name TEXT NOT NULL, joined_at TEXT NOT NULL, last_seen TEXT);
