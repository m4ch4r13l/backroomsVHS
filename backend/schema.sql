-- Backrooms VHS — Esquema Cloudflare D1 (agnóstico a niveles)
-- Agregar un nivel nuevo en el futuro NO requiere migraciones de esquema.

CREATE TABLE IF NOT EXISTS users (
    id TEXT PRIMARY KEY,
    google_sub TEXT UNIQUE,
    display_name TEXT NOT NULL,
    current_level TEXT NOT NULL DEFAULT '0',
    pos_x REAL NOT NULL DEFAULT 20.0,
    pos_y REAL NOT NULL DEFAULT 0.0,
    pos_z REAL NOT NULL DEFAULT 20.0,
    respawn_base_json TEXT,
    inventory_json TEXT NOT NULL,
    inventory_version INTEGER NOT NULL DEFAULT 1,
    app_version TEXT NOT NULL DEFAULT '1.3.0',
    created_at INTEGER NOT NULL,
    updated_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_users_google_sub ON users(google_sub);
CREATE INDEX IF NOT EXISTS idx_users_level ON users(current_level);

CREATE TABLE IF NOT EXISTS chunk_deltas (
    level TEXT NOT NULL,
    chunk_x INTEGER NOT NULL,
    chunk_z INTEGER NOT NULL,
    data_json TEXT NOT NULL DEFAULT '{"structures":[],"doors":{},"lootedProps":[],"stickers":[],"chalkMarks":[]}',
    updated_at INTEGER NOT NULL,
    PRIMARY KEY (level, chunk_x, chunk_z)
);

CREATE TABLE IF NOT EXISTS storage_boxes (
    box_id TEXT PRIMARY KEY,
    owner_id TEXT NOT NULL,
    level TEXT NOT NULL,
    chunk_x INTEGER NOT NULL,
    chunk_z INTEGER NOT NULL,
    slots_json TEXT NOT NULL,
    version INTEGER NOT NULL DEFAULT 1,
    updated_at INTEGER NOT NULL,
    FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_storage_boxes_owner ON storage_boxes(owner_id);
CREATE INDEX IF NOT EXISTS idx_storage_boxes_chunk ON storage_boxes(level, chunk_x, chunk_z);
