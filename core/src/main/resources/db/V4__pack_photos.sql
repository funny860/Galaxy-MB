CREATE TABLE pack_photos (
  id TEXT PRIMARY KEY, product_id TEXT NOT NULL REFERENCES products(id),
  jpeg BLOB NOT NULL, created_at TEXT NOT NULL);
CREATE INDEX pack_photos_product ON pack_photos (product_id);
