import type { ChunkDeltaData, Env, UserRow } from "./types";
import { LEVEL_MIN_VERSION } from "./constants";
import { sanitizeInventory } from "./inventory";

// --- Helpers de JSON y respuesta HTTP ---

export function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

export function compareVersions(a: string, b: string): number {
  const pa = a.split(".").map((n) => parseInt(n, 10) || 0);
  const pb = b.split(".").map((n) => parseInt(n, 10) || 0);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const va = pa[i] ?? 0;
    const vb = pb[i] ?? 0;
    if (va !== vb) return va < vb ? -1 : 1;
  }
  return 0;
}

export function checkLevelVersionGate(level: string, appVersion: string): string | null {
  const required = LEVEL_MIN_VERSION[level];
  if (required && compareVersions(appVersion, required) < 0) {
    return `El Nivel ${level} requiere Backrooms VHS v${required} o superior. Actualiza la app para entrar.`;
  }
  return null;
}

// --- Helpers D1 ---

export async function loadChunkDelta(
  env: Env,
  level: string,
  chunkX: number,
  chunkZ: number,
  floor = 0
): Promise<ChunkDeltaData> {
  const safeFloor = Number.isFinite(floor) ? Math.trunc(floor) : 0;
  let row: { data_json: string } | null = null;
  try {
    row = await env.DB.prepare(
      "SELECT data_json FROM chunk_deltas WHERE level = ? AND floor = ? AND chunk_x = ? AND chunk_z = ?"
    )
      .bind(level, safeFloor, chunkX, chunkZ)
      .first<{ data_json: string }>();
  } catch {
    // Compatibilidad hacia atrás si la base D1 aún no ejecutó la migración de columna `floor`
    row = await env.DB.prepare(
      "SELECT data_json FROM chunk_deltas WHERE level = ? AND chunk_x = ? AND chunk_z = ?"
    )
      .bind(level, chunkX, chunkZ)
      .first<{ data_json: string }>();
  }
  if (!row) {
    return { structures: [], doors: {}, lootedProps: [], stickers: [], chalkMarks: [], worldNotes: [] };
  }
  try {
    const parsed = JSON.parse(row.data_json) as Partial<ChunkDeltaData>;
    return {
      structures: Array.isArray(parsed.structures) ? parsed.structures : [],
      doors: parsed.doors && typeof parsed.doors === "object" ? parsed.doors : {},
      lootedProps: Array.isArray(parsed.lootedProps) ? parsed.lootedProps : [],
      stickers: Array.isArray(parsed.stickers) ? parsed.stickers : [],
      chalkMarks: Array.isArray(parsed.chalkMarks) ? parsed.chalkMarks : [],
      worldNotes: Array.isArray(parsed.worldNotes) ? parsed.worldNotes : [],
    };
  } catch {
    return { structures: [], doors: {}, lootedProps: [], stickers: [], chalkMarks: [], worldNotes: [] };
  }
}

export async function saveChunkDelta(
  env: Env,
  level: string,
  chunkX: number,
  chunkZ: number,
  delta: ChunkDeltaData,
  now: number,
  floor = 0
): Promise<void> {
  const safeFloor = Number.isFinite(floor) ? Math.trunc(floor) : 0;
  const serialized = JSON.stringify(delta);
  try {
    await env.DB.prepare(
      `INSERT INTO chunk_deltas (level, floor, chunk_x, chunk_z, data_json, updated_at)
       VALUES (?, ?, ?, ?, ?, ?)
       ON CONFLICT(level, floor, chunk_x, chunk_z)
       DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
    )
      .bind(level, safeFloor, chunkX, chunkZ, serialized, now)
      .run();
  } catch {
    await env.DB.prepare(
      `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(level, chunk_x, chunk_z)
       DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
    )
      .bind(level, chunkX, chunkZ, serialized, now)
      .run();
  }
}

export async function getUserRow(env: Env, userId: string): Promise<UserRow | null> {
  return env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(userId).first<UserRow>();
}

export function formatUserState(user: UserRow) {
  return {
    userId: user.id,
    displayName: user.display_name,
    isLinked: Boolean(user.google_sub),
    currentLevel: user.current_level,
    posX: user.pos_x,
    posY: user.pos_y,
    posZ: user.pos_z,
    respawnBase: user.respawn_base_json ? JSON.parse(user.respawn_base_json) : null,
    inventory: sanitizeInventory(JSON.parse(user.inventory_json)),
    inventoryVersion: user.inventory_version,
  };
}

