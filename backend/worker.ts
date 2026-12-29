/**
 * Backrooms VHS — Cloudflare Worker (Workers + D1 + Durable Objects)
 * Sin dependencias externas: usa Web Crypto API nativa (HMAC-SHA256), D1 y Durable Objects.
 *
 * Despliegue rápido:
 *   1. npx wrangler d1 create backrooms-vhs-db
 *   2. npx wrangler d1 execute backrooms-vhs-db --file=./schema.sql
 *   3. npx wrangler secret put JWT_SECRET
 *   4. npx wrangler secret put GOOGLE_WEB_CLIENT_ID
 *   5. npx wrangler deploy
 */

export interface Env {
  DB: D1Database;
  SECTOR_ROOM: DurableObjectNamespace;
  JWT_SECRET: string;
  GOOGLE_WEB_CLIENT_ID: string;
  GLOBAL_SEED?: string;
  MIN_APP_VERSION?: string;
  RADIO_SALT?: string;
}

interface SessionPayload {
  sub: string; // userId (UUID)
  name: string;
  linked: boolean;
  iat: number;
  exp: number;
}

interface ItemStack {
  type: string;
  count: number;
  maxStack: number;
}

interface InventorySlot {
  index: number;
  item: ItemStack | null;
}

interface InventoryState {
  slots: InventorySlot[];
  selectedHotbarIndex: number;
  hasCrowbar: boolean;
  vhsTapesFound: number[];
  vhsTapesPlayed: number[];
}

interface StructureRecord {
  id: string;
  ownerId: string;
  type: string;
  x: number;
  y: number;
  z: number;
  rotY: number;
  alongX: boolean;
  createdAt: number;
}

interface ChunkDeltaData {
  structures: StructureRecord[];
  doors: Record<string, boolean>;
  lootedProps: string[];
  stickers: Array<{
    id: string;
    authorId: string;
    worldX: number;
    worldZ: number;
    iconType: string;
    color: string;
    label?: string | null;
  }>;
}

interface UserRow {
  id: string;
  google_sub: string | null;
  display_name: string;
  current_level: string;
  pos_x: number;
  pos_y: number;
  pos_z: number;
  respawn_base_json: string | null;
  inventory_json: string;
  inventory_version: number;
  app_version: string;
  created_at: number;
  updated_at: number;
}

interface StorageBoxRow {
  box_id: string;
  owner_id: string;
  level: string;
  chunk_x: number;
  chunk_z: number;
  slots_json: string;
  version: number;
  updated_at: number;
}

// --- Constantes de juego espejadas con Android (Inventory.kt / CraftingRecipes.kt) ---

const TOTAL_PLAYER_SLOTS = 20;
const STORAGE_CRATE_SLOTS = 15;
const REGION_CHUNKS = 4; // 4x4 chunks por Durable Object SectorRoom

// Versión mínima por nivel (permite añadir niveles futuros sin migrar D1)
const LEVEL_MIN_VERSION: Record<string, string> = {
  "0": "1.0.0",
  "1": "1.0.0",
  "2": "1.0.0",
  // Ejemplo futuro: "3": "1.4.0"
};

const MAX_STACK: Record<string, number> = {
  RES_MAT: 64,
  RES_ELC: 64,
  RES_SUM: 64,
  WALL_PANEL: 16,
  DOOR_WALL: 16,
  BARRICADE: 16,
  STORAGE_CRATE: 16,
  COT_BED: 16,
  STABLE_LAMP: 16,
  CRT_DESK: 16,
  CRAFTING_BENCH: 16,
  MAP_BEACON: 16,
  EXTINGUISHER: 1,
  FLARE: 16,
  EMPTY_CAN: 16,
  CHALK: 16,
  ALMOND_WATER: 16,
  BATTERY: 16,
  BANDAGE: 16,
  CROWBAR: 1,
  VHS_TAPE: 1,
  RADIO: 1,
};

const RES_ITEM: Record<string, string> = {
  MAT: "RES_MAT",
  ELC: "RES_ELC",
  SUM: "RES_SUM",
};

const BUILD_COSTS: Record<string, Record<string, number>> = {
  WALL_PANEL: { MAT: 2 },
  DOOR_WALL: { MAT: 3 },
  BARRICADE: { MAT: 2 },
  WOOD_BARRICADE: { MAT: 2 },
  STORAGE_CRATE: { MAT: 2 },
  COT_BED: { MAT: 2, SUM: 1 },
  STABLE_LAMP: { ELC: 2 },
  CRT_DESK: { MAT: 3, ELC: 1 },
  CRAFTING_BENCH: { MAT: 3, ELC: 1 },
  MAP_BEACON: { MAT: 1, ELC: 1 },
};

const RECIPES: Record<
  string,
  { output: string; outputAmount: number; cost: Record<string, number> }
> = {
  wall_panel: { output: "WALL_PANEL", outputAmount: 1, cost: { MAT: 2 } },
  door_wall: { output: "DOOR_WALL", outputAmount: 1, cost: { MAT: 3 } },
  barricade: { output: "BARRICADE", outputAmount: 1, cost: { MAT: 2 } },
  storage_crate: { output: "STORAGE_CRATE", outputAmount: 1, cost: { MAT: 2 } },
  cot_bed: { output: "COT_BED", outputAmount: 1, cost: { MAT: 2, SUM: 1 } },
  stable_lamp: { output: "STABLE_LAMP", outputAmount: 1, cost: { ELC: 2 } },
  crt_desk: { output: "CRT_DESK", outputAmount: 1, cost: { MAT: 3, ELC: 1 } },
  crafting_bench: {
    output: "CRAFTING_BENCH",
    outputAmount: 1,
    cost: { MAT: 3, ELC: 1 },
  },
  map_beacon: { output: "MAP_BEACON", outputAmount: 2, cost: { MAT: 1, ELC: 1 } },
  flare: { output: "FLARE", outputAmount: 2, cost: { SUM: 1, ELC: 1 } },
  chalk: { output: "CHALK", outputAmount: 3, cost: { MAT: 1 } },
  battery: { output: "BATTERY", outputAmount: 1, cost: { ELC: 2 } },
  almond_water: { output: "ALMOND_WATER", outputAmount: 1, cost: { SUM: 2 } },
  bandage: { output: "BANDAGE", outputAmount: 1, cost: { SUM: 1, MAT: 1 } },
  crowbar: { output: "CROWBAR", outputAmount: 1, cost: { MAT: 4, ELC: 1 } },
  radio: { output: "RADIO", outputAmount: 1, cost: { ELC: 2, MAT: 1 } },
};

// --- Helpers de JSON y respuesta HTTP ---

function json(data: unknown, status = 200): Response {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function normalizeStructureType(raw: string): string {
  if (raw === "WOOD_BARRICADE") return "BARRICADE";
  return raw;
}

function compareVersions(a: string, b: string): number {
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

function checkLevelVersionGate(level: string, appVersion: string): string | null {
  const required = LEVEL_MIN_VERSION[level];
  if (required && compareVersions(appVersion, required) < 0) {
    return `El Nivel ${level} requiere Backrooms VHS v${required} o superior. Actualiza la app para entrar.`;
  }
  return null;
}

// --- Inventario puro espejado con SlotOps en Android ---

function emptySlots(count: number): InventorySlot[] {
  return Array.from({ length: count }, (_, index) => ({ index, item: null }));
}

function defaultStarterInventory(): InventoryState {
  const slots = emptySlots(TOTAL_PLAYER_SLOTS);
  const put = (idx: number, type: string, count: number) => {
    slots[idx] = { index: idx, item: { type, count, maxStack: MAX_STACK[type] ?? 16 } };
  };
  put(0, "FLARE", 2);
  put(1, "CHALK", 3);
  put(2, "EMPTY_CAN", 1);
  put(3, "STABLE_LAMP", 1);
  put(4, "WALL_PANEL", 2);
  put(5, "RES_MAT", 6);
  put(6, "RES_ELC", 3);
  put(7, "RES_SUM", 4);
  put(8, "ALMOND_WATER", 1);
  put(9, "DOOR_WALL", 1);
  put(10, "RADIO", 1);
  return {
    slots,
    selectedHotbarIndex: 0,
    hasCrowbar: false,
    vhsTapesFound: [],
    vhsTapesPlayed: [],
  };
}

function itemCount(slots: InventorySlot[], type: string): number {
  let total = 0;
  for (const s of slots) {
    if (s.item && s.item.type === type) total += s.item.count;
  }
  return total;
}

function canAfford(slots: InventorySlot[], cost: Record<string, number>): boolean {
  for (const [res, amount] of Object.entries(cost)) {
    const type = RES_ITEM[res] ?? res;
    if (itemCount(slots, type) < amount) return false;
  }
  return true;
}

function insertStackFirst(
  slots: InventorySlot[],
  type: string,
  amount: number
): InventorySlot[] {
  if (amount <= 0) return slots;
  const maxS = MAX_STACK[type] ?? 16;
  const out = slots.map((s) => ({
    index: s.index,
    item: s.item ? { ...s.item } : null,
  }));
  let remain = amount;

  for (const s of out) {
    if (remain <= 0) break;
    if (s.item && s.item.type === type && s.item.count < maxS) {
      const add = Math.min(remain, maxS - s.item.count);
      s.item.count += add;
      remain -= add;
    }
  }
  for (const s of out) {
    if (remain <= 0) break;
    if (!s.item) {
      const add = Math.min(remain, maxS);
      s.item = { type, count: add, maxStack: maxS };
      remain -= add;
    }
  }
  return out;
}

function removeAmount(
  slots: InventorySlot[],
  type: string,
  amount: number
): InventorySlot[] {
  if (amount <= 0) return slots;
  const out = slots.map((s) => ({
    index: s.index,
    item: s.item ? { ...s.item } : null,
  }));
  let remain = amount;
  for (let i = out.length - 1; i >= 0; i--) {
    if (remain <= 0) break;
    const st = out[i].item;
    if (st && st.type === type) {
      const take = Math.min(remain, st.count);
      const left = st.count - take;
      out[i].item = left > 0 ? { ...st, count: left } : null;
      remain -= take;
    }
  }
  return out;
}

function consumeCost(slots: InventorySlot[], cost: Record<string, number>): InventorySlot[] {
  let out = slots;
  for (const [res, amount] of Object.entries(cost)) {
    out = removeAmount(out, RES_ITEM[res] ?? res, amount);
  }
  return out;
}

function refundCost(slots: InventorySlot[], cost: Record<string, number>): InventorySlot[] {
  let out = slots;
  for (const [res, amount] of Object.entries(cost)) {
    if (amount > 0) out = insertStackFirst(out, RES_ITEM[res] ?? res, amount);
  }
  return out;
}

function transferSlot(
  from: InventorySlot[],
  to: InventorySlot[],
  fromIdx: number,
  preferredToIdx?: number | null
): { from: InventorySlot[]; to: InventorySlot[]; ok: boolean } {
  if (fromIdx < 0 || fromIdx >= from.length) return { from, to, ok: false };
  const src = from[fromIdx].item;
  if (!src) return { from, to, ok: false };

  const outFrom = from.map((s) => ({ index: s.index, item: s.item ? { ...s.item } : null }));
  const outTo = to.map((s) => ({ index: s.index, item: s.item ? { ...s.item } : null }));

  if (preferredToIdx !== undefined && preferredToIdx !== null && preferredToIdx >= 0 && preferredToIdx < outTo.length) {
    const dst = outTo[preferredToIdx].item;
    if (!dst) {
      outTo[preferredToIdx].item = { ...src };
      outFrom[fromIdx].item = null;
      return { from: outFrom, to: outTo, ok: true };
    }
    if (dst.type === src.type && dst.count < dst.maxStack) {
      const move = Math.min(src.count, dst.maxStack - dst.count);
      const left = src.count - move;
      outTo[preferredToIdx].item = { ...dst, count: dst.count + move };
      outFrom[fromIdx].item = left > 0 ? { ...src, count: left } : null;
      return { from: outFrom, to: outTo, ok: true };
    }
    outTo[preferredToIdx].item = { ...src };
    outFrom[fromIdx].item = { ...dst };
    return { from: outFrom, to: outTo, ok: true };
  }

  let remain = src.count;
  for (const s of outTo) {
    if (remain <= 0) break;
    if (s.item && s.item.type === src.type && s.item.count < s.item.maxStack) {
      const move = Math.min(remain, s.item.maxStack - s.item.count);
      s.item.count += move;
      remain -= move;
    }
  }
  for (const s of outTo) {
    if (remain <= 0) break;
    if (!s.item) {
      const move = Math.min(remain, src.maxStack);
      s.item = { type: src.type, count: move, maxStack: src.maxStack };
      remain -= move;
    }
  }
  outFrom[fromIdx].item = remain > 0 ? { ...src, count: remain } : null;
  return { from: outFrom, to: outTo, ok: true };
}

// Botín determinista en servidor (evita manipulación del cliente)
function hash32(input: string): number {
  let h = 2166136261 >>> 0;
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619) >>> 0;
  }
  return h >>> 0;
}

function rollServerLoot(
  seed: string,
  level: string,
  chunkX: number,
  chunkZ: number,
  propId: string
): Array<{ type: string; amount: number }> {
  let state = hash32(`${seed}|${level}|${chunkX}|${chunkZ}|${propId}`) || 1;
  const nextInt = (max: number) => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) % max;
  };
  const out: Array<{ type: string; amount: number }> = [];
  const p = nextInt(100);
  const b = nextInt(100);
  if (level === "1") {
    if (p < 36) out.push({ type: "RES_MAT", amount: 2 + nextInt(2) });
    else if (p < 72) out.push({ type: "RES_ELC", amount: 1 + nextInt(2) });
    else out.push({ type: "RES_SUM", amount: 1 + nextInt(2) });
    if (b < 22) out.push({ type: "FLARE", amount: 1 });
    else if (b < 38) out.push({ type: "BATTERY", amount: 1 });
    else if (b < 54) out.push({ type: "ALMOND_WATER", amount: 1 });
    else if (b < 66) out.push({ type: "EXTINGUISHER", amount: 1 });
  } else if (level === "2") {
    if (p < 48) out.push({ type: "RES_ELC", amount: 2 + nextInt(2) });
    else if (p < 78) out.push({ type: "RES_MAT", amount: 1 + nextInt(2) });
    else out.push({ type: "RES_SUM", amount: 1 + nextInt(2) });
    if (b < 28) out.push({ type: "BATTERY", amount: 1 });
    else if (b < 46) out.push({ type: "FLARE", amount: 2 });
    else if (b < 62) out.push({ type: "ALMOND_WATER", amount: 1 });
  } else {
    if (p < 42) out.push({ type: "RES_MAT", amount: 1 + nextInt(2) });
    else if (p < 70) out.push({ type: "RES_SUM", amount: 1 + nextInt(2) });
    else out.push({ type: "RES_ELC", amount: 1 });
    if (b < 16) out.push({ type: "FLARE", amount: 1 });
    else if (b < 30) out.push({ type: "EMPTY_CAN", amount: 1 });
    else if (b < 46) out.push({ type: "CHALK", amount: 2 });
    else if (b < 60) out.push({ type: "ALMOND_WATER", amount: 1 });
    else if (b < 72) out.push({ type: "BATTERY", amount: 1 });
    else if (b < 82) out.push({ type: "BANDAGE", amount: 1 });
  }
  return out;
}

// --- HMAC-SHA256 JWT minimal ---

const encoder = new TextEncoder();
const decoder = new TextDecoder();

function base64UrlEncode(bytes: Uint8Array): string {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}

function base64UrlDecode(input: string): Uint8Array {
  const pad = input.length % 4 === 0 ? "" : "=".repeat(4 - (input.length % 4));
  const raw = atob(input.replace(/-/g, "+").replace(/_/g, "/") + pad);
  const bytes = new Uint8Array(raw.length);
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

async function importHmacKey(secret: string): Promise<CryptoKey> {
  return crypto.subtle.importKey(
    "raw",
    encoder.encode(secret),
    { name: "HMAC", hash: "SHA-256" },
    false,
    ["sign", "verify"]
  );
}

async function signSessionToken(
  payload: Omit<SessionPayload, "iat" | "exp">,
  secret: string
): Promise<string> {
  const now = Math.floor(Date.now() / 1000);
  const full: SessionPayload = { ...payload, iat: now, exp: now + 60 * 60 * 24 * 30 };
  const header = base64UrlEncode(encoder.encode(JSON.stringify({ alg: "HS256", typ: "JWT" })));
  const body = base64UrlEncode(encoder.encode(JSON.stringify(full)));
  const key = await importHmacKey(secret);
  const sig = await crypto.subtle.sign("HMAC", key, encoder.encode(`${header}.${body}`));
  return `${header}.${body}.${base64UrlEncode(new Uint8Array(sig))}`;
}

async function verifySessionToken(
  token: string,
  secret: string
): Promise<SessionPayload | null> {
  const parts = token.split(".");
  if (parts.length !== 3) return null;
  const key = await importHmacKey(secret);
  const valid = await crypto.subtle.verify(
    "HMAC",
    key,
    base64UrlDecode(parts[2]),
    encoder.encode(`${parts[0]}.${parts[1]}`)
  );
  if (!valid) return null;
  try {
    const payload = JSON.parse(decoder.decode(base64UrlDecode(parts[1]))) as SessionPayload;
    if (payload.exp < Math.floor(Date.now() / 1000)) return null;
    return payload;
  } catch {
    return null;
  }
}

async function requireAuth(request: Request, env: Env): Promise<SessionPayload | null> {
  const header = request.headers.get("Authorization") ?? "";
  if (!header.startsWith("Bearer ")) return null;
  const token = header.slice(7).trim();
  if (!token || !env.JWT_SECRET) return null;
  return verifySessionToken(token, env.JWT_SECRET);
}

// --- Verificación de Google ID Token ---

async function verifyGoogleIdToken(
  idToken: string,
  expectedClientIdRaw: string
): Promise<{ profile?: { sub: string; name: string; email?: string }; error?: string }> {
  const expectedClientId = (expectedClientIdRaw ?? "").trim();
  if (!idToken) return { error: "Falta idToken de Google" };
  if (!expectedClientId) return { error: "GOOGLE_WEB_CLIENT_ID no está configurado en el servidor" };
  const resp = await fetch(
    `https://oauth2.googleapis.com/tokeninfo?id_token=${encodeURIComponent(idToken)}`
  );
  if (!resp.ok) return { error: "Google rechazó el token (expirado o inválido)" };
  const data = (await resp.json()) as Record<string, unknown>;
  const aud = String(data.aud ?? "").trim();
  if (aud !== expectedClientId) {
    return {
      error: `GOOGLE_WEB_CLIENT_ID no coincide en Cloudflare (app: ${aud.slice(0, 20)}..., servidor: ${expectedClientId.slice(0, 20)}...)`,
    };
  }
  const emailVerified = data.email_verified === true || String(data.email_verified) === "true";
  if (!emailVerified) return { error: "El correo de Google no está verificado" };
  const sub = String(data.sub ?? "");
  if (!sub) return { error: "El token de Google no incluye identificador de usuario" };
  const email = typeof data.email === "string" ? data.email : undefined;
  const rawName = String(data.name || data.given_name || email?.split("@")[0] || "Explorador");
  return { profile: { sub, name: rawName.slice(0, 32), email } };
}

// --- Helpers D1 ---

async function loadChunkDelta(
  env: Env,
  level: string,
  chunkX: number,
  chunkZ: number
): Promise<ChunkDeltaData> {
  const row = await env.DB.prepare(
    "SELECT data_json FROM chunk_deltas WHERE level = ? AND chunk_x = ? AND chunk_z = ?"
  )
    .bind(level, chunkX, chunkZ)
    .first<{ data_json: string }>();
  if (!row) {
    return { structures: [], doors: {}, lootedProps: [], stickers: [] };
  }
  try {
    const parsed = JSON.parse(row.data_json) as Partial<ChunkDeltaData>;
    return {
      structures: Array.isArray(parsed.structures) ? parsed.structures : [],
      doors: parsed.doors && typeof parsed.doors === "object" ? parsed.doors : {},
      lootedProps: Array.isArray(parsed.lootedProps) ? parsed.lootedProps : [],
      stickers: Array.isArray(parsed.stickers) ? parsed.stickers : [],
    };
  } catch {
    return { structures: [], doors: {}, lootedProps: [], stickers: [] };
  }
}

async function getUserRow(env: Env, userId: string): Promise<UserRow | null> {
  return env.DB.prepare("SELECT * FROM users WHERE id = ?").bind(userId).first<UserRow>();
}

function formatUserState(user: UserRow) {
  return {
    userId: user.id,
    displayName: user.display_name,
    isLinked: Boolean(user.google_sub),
    currentLevel: user.current_level,
    posX: user.pos_x,
    posY: user.pos_y,
    posZ: user.pos_z,
    respawnBase: user.respawn_base_json ? JSON.parse(user.respawn_base_json) : null,
    inventory: JSON.parse(user.inventory_json) as InventoryState,
    inventoryVersion: user.inventory_version,
  };
}

// --- Worker Principal ---

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    if (!env.JWT_SECRET) {
      return json({ error: "JWT_SECRET no configurado en el servidor" }, 500);
    }

    const url = new URL(request.url);
    const path = url.pathname;
    const appVersion = request.headers.get("X-App-Version") ?? "1.0.0";

    try {
      // 1. Salud del servicio
      if (request.method === "GET" && path === "/health") {
        return json({ ok: true, seed: env.GLOBAL_SEED ?? "199807" });
      }

      // 2. Autenticación sin fricción (Invitado)
      if (request.method === "POST" && path === "/auth/guest") {
        const body = (await request.json().catch(() => ({}))) as { displayName?: string };
        const rawName = (body.displayName ?? "").trim().replace(/[^a-zA-Z0-9áéíóúÁÉÍÓÚñÑ _-]/g, "");
        const id = crypto.randomUUID();
        const displayName = (rawName || `Explorador-${id.slice(0, 4).toUpperCase()}`).slice(0, 24);
        const now = Date.now();
        const starterInv = defaultStarterInventory();

        await env.DB.prepare(
          `INSERT INTO users (id, google_sub, display_name, current_level, pos_x, pos_y, pos_z,
             respawn_base_json, inventory_json, inventory_version, app_version, created_at, updated_at)
           VALUES (?, NULL, ?, '0', 20.0, 0.0, 20.0, NULL, ?, 1, ?, ?, ?)`
        )
          .bind(id, displayName, JSON.stringify(starterInv), appVersion, now, now)
          .run();

        const token = await signSessionToken({ sub: id, name: displayName, linked: false }, env.JWT_SECRET);
        return json({
          token,
          userId: id,
          displayName,
          isLinked: false,
          inventory: starterInv,
          inventoryVersion: 1,
        });
      }

      // 3. Vincular con Google (o recuperar progreso existente en otro teléfono)
      if (request.method === "POST" && path === "/auth/link-google") {
        const session = await requireAuth(request, env);
        if (!session) return json({ error: "No autenticado" }, 401);

        const body = (await request.json().catch(() => ({}))) as { idToken?: string };
        if (!body.idToken) return json({ error: "Falta idToken de Google" }, 400);

        const verification = await verifyGoogleIdToken(body.idToken, env.GOOGLE_WEB_CLIENT_ID);
        if (!verification.profile) {
          return json({ error: verification.error ?? "Token de Google inválido" }, 401);
        }
        const googleProfile = verification.profile;

        const existing = await env.DB.prepare("SELECT * FROM users WHERE google_sub = ?")
          .bind(googleProfile.sub)
          .first<UserRow>();

        const now = Date.now();
        if (existing) {
          // Ya existía una cuenta con ese Google: recuperar progreso
          await env.DB.prepare(
            "UPDATE users SET display_name = ?, app_version = ?, updated_at = ? WHERE id = ?"
          )
            .bind(googleProfile.name, appVersion, now, existing.id)
            .run();
          const token = await signSessionToken(
            { sub: existing.id, name: googleProfile.name, linked: true },
            env.JWT_SECRET
          );
          const refreshed = await getUserRow(env, existing.id);
          return json({
            token,
            recovered: true,
            state: refreshed ? formatUserState(refreshed) : null,
          });
        }

        // Vincular cuenta de Invitado actual con google_sub
        await env.DB.prepare(
          "UPDATE users SET google_sub = ?, display_name = ?, app_version = ?, updated_at = ? WHERE id = ?"
        )
          .bind(googleProfile.sub, googleProfile.name, appVersion, now, session.sub)
          .run();

        const token = await signSessionToken(
          { sub: session.sub, name: googleProfile.name, linked: true },
          env.JWT_SECRET
        );
        const refreshed = await getUserRow(env, session.sub);
        return json({
          token,
          recovered: false,
          state: refreshed ? formatUserState(refreshed) : null,
        });
      }

      // A partir de aquí se requiere sesión válida
      const session = await requireAuth(request, env);
      if (!session) return json({ error: "Sesión requerida" }, 401);

      // 4. Descargar o guardar estado del jugador (GET/POST /me/state)
      if (request.method === "GET" && path === "/me/state") {
        const user = await getUserRow(env, session.sub);
        if (!user) return json({ error: "Usuario no encontrado" }, 404);
        const gateErr = checkLevelVersionGate(user.current_level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        return json(formatUserState(user));
      }

      if (request.method === "POST" && path === "/me/state") {
        const body = (await request.json().catch(() => ({}))) as {
          level?: string | number;
          posX?: number;
          posY?: number;
          posZ?: number;
          respawnBase?: { level?: string | number; x?: number; z?: number } | null;
        };
        const user = await getUserRow(env, session.sub);
        if (!user) return json({ error: "Usuario no encontrado" }, 404);
        const level = body.level !== undefined ? String(body.level) : user.current_level;
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);

        const posX = Number.isFinite(Number(body.posX)) ? Number(body.posX) : user.pos_x;
        const posY = Number.isFinite(Number(body.posY)) ? Number(body.posY) : user.pos_y;
        const posZ = Number.isFinite(Number(body.posZ)) ? Number(body.posZ) : user.pos_z;
        const respawnJson =
          body.respawnBase &&
          Number.isFinite(Number(body.respawnBase.x)) &&
          Number.isFinite(Number(body.respawnBase.z))
            ? JSON.stringify({
                level: String(body.respawnBase.level ?? level),
                x: Number(body.respawnBase.x),
                z: Number(body.respawnBase.z),
              })
            : user.respawn_base_json;

        const now = Date.now();
        await env.DB.prepare(
          `UPDATE users
           SET current_level = ?, pos_x = ?, pos_y = ?, pos_z = ?, respawn_base_json = ?, app_version = ?, updated_at = ?
           WHERE id = ?`
        )
          .bind(level, posX, posY, posZ, respawnJson, appVersion, now, user.id)
          .run();

        const refreshed = await getUserRow(env, user.id);
        return json({ ok: true, state: refreshed ? formatUserState(refreshed) : null });
      }

      // 5. Leer o actualizar delta de un chunk (estructuras, puertas, props saqueados, cajas propias)
      if (request.method === "GET" && path === "/chunk/delta") {
        const level = url.searchParams.get("level") ?? "0";
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        const chunkX = parseInt(url.searchParams.get("chunkX") ?? "0", 10);
        const chunkZ = parseInt(url.searchParams.get("chunkZ") ?? "0", 10);
        if (!Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
          return json({ error: "Coordenadas de chunk inválidas" }, 400);
        }
        const delta = await loadChunkDelta(env, level, chunkX, chunkZ);
        const boxesRes = await env.DB.prepare(
          `SELECT box_id, owner_id, slots_json, version FROM storage_boxes
           WHERE level = ? AND chunk_x = ? AND chunk_z = ? AND owner_id = ?`
        )
          .bind(level, chunkX, chunkZ, session.sub)
          .all<{ box_id: string; owner_id: string; slots_json: string; version: number }>();

        const storageBoxes = (boxesRes.results ?? []).map((b) => ({
          boxId: b.box_id,
          ownerId: b.owner_id,
          slots: JSON.parse(b.slots_json),
          version: b.version,
        }));
        return json({ level, chunkX, chunkZ, delta, storageBoxes });
      }

      if (request.method === "POST" && path === "/chunk/delta") {
        const body = (await request.json().catch(() => ({}))) as {
          level?: string | number;
          chunkX?: number;
          chunkZ?: number;
          doorId?: string;
          isOpen?: boolean;
        };
        const level = String(body.level ?? "0");
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        const chunkX = Number(body.chunkX ?? 0);
        const chunkZ = Number(body.chunkZ ?? 0);
        if (!Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
          return json({ error: "Coordenadas de chunk inválidas" }, 400);
        }
        const delta = await loadChunkDelta(env, level, chunkX, chunkZ);
        if (typeof body.doorId === "string" && body.doorId.length > 0 && typeof body.isOpen === "boolean") {
          delta.doors[body.doorId] = body.isOpen;
        }
        const now = Date.now();
        await env.DB.prepare(
          `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
           VALUES (?, ?, ?, ?, ?)
           ON CONFLICT(level, chunk_x, chunk_z)
           DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
        )
          .bind(level, chunkX, chunkZ, JSON.stringify(delta), now)
          .run();
        return json({ ok: true, level, chunkX, chunkZ });
      }

      // 6. Acciones de inventario autoritativas (anti-cheat)
      if (request.method === "POST" && path === "/inventory/action") {
        return handleInventoryAction(request, env, session, appVersion);
      }

      // 7. WebSocket de nivel compartido (Durable Object SectorRoom)
      // Se agrupa por nivel para que ningún jugador desaparezca al cruzar el borde de x=0/z=0 o entre chunks vecinos.
      if (request.method === "GET" && path === "/sector/ws") {
        const level = url.searchParams.get("level") ?? "0";
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        const roomKey = `level:${level}`;
        const id = env.SECTOR_ROOM.idFromName(roomKey);
        const stub = env.SECTOR_ROOM.get(id);
        const forwardUrl = new URL(request.url);
        forwardUrl.searchParams.set("userId", session.sub);
        forwardUrl.searchParams.set("displayName", session.name);
        forwardUrl.searchParams.set("roomKey", roomKey);
        return stub.fetch(forwardUrl.toString(), request);
      }

      return json({ error: "Ruta no encontrada" }, 404);
    } catch (err) {
      return json(
        { error: "Error interno del servidor", detail: err instanceof Error ? err.message : "unknown" },
        500
      );
    }
  },
};

async function handleInventoryAction(
  request: Request,
  env: Env,
  session: SessionPayload,
  appVersion: string
): Promise<Response> {
  const user = await getUserRow(env, session.sub);
  if (!user) return json({ error: "Usuario no encontrado" }, 404);

  const body = (await request.json().catch(() => ({}))) as Record<string, unknown>;
  const action = String(body.action ?? "");
  const expectedVersion = Number(body.expectedVersion ?? user.inventory_version);
  const level = String(body.level ?? user.current_level);

  const gateErr = checkLevelVersionGate(level, appVersion);
  if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);

  const inv = JSON.parse(user.inventory_json) as InventoryState;
  const now = Date.now();

  if (expectedVersion !== user.inventory_version) {
    return json(
      {
        ok: false,
        code: "VERSION_CONFLICT",
        message: "Sincronizado con el servidor",
        state: formatUserState(user),
      },
      409
    );
  }

  // --- LOOT_PROP ---
  if (action === "LOOT_PROP") {
    const chunkX = Number(body.chunkX ?? 0);
    const chunkZ = Number(body.chunkZ ?? 0);
    const propId = String(body.propId ?? "").trim();
    if (!propId || !Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
      return json({ ok: false, message: "Datos de saqueo inválidos", state: formatUserState(user) }, 400);
    }

    const delta = await loadChunkDelta(env, level, chunkX, chunkZ);
    if (delta.lootedProps.includes(propId)) {
      return json(
        {
          ok: false,
          code: "ALREADY_LOOTED",
          message: "Sincronizado con el servidor",
          state: formatUserState(user),
        },
        409
      );
    }

    const rewards = rollServerLoot(env.GLOBAL_SEED ?? "199807", level, chunkX, chunkZ, propId);
    let nextSlots = inv.slots;
    for (const r of rewards) {
      nextSlots = insertStackFirst(nextSlots, r.type, r.amount);
    }
    const nextInv: InventoryState = { ...inv, slots: nextSlots };
    delta.lootedProps.push(propId);

    const nextVersion = user.inventory_version + 1;
    const results = await env.DB.batch([
      env.DB.prepare(
        `UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ?
         WHERE id = ? AND inventory_version = ?`
      ).bind(JSON.stringify(nextInv), nextVersion, now, user.id, user.inventory_version),
      env.DB.prepare(
        `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(level, chunk_x, chunk_z)
         DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
      ).bind(level, chunkX, chunkZ, JSON.stringify(delta), now),
    ]);

    if ((results[0].meta?.changes ?? 0) === 0) {
      const fresh = await getUserRow(env, user.id);
      return json(
        { ok: false, code: "VERSION_CONFLICT", message: "Sincronizado con el servidor", state: fresh ? formatUserState(fresh) : null },
        409
      );
    }

    return json({
      ok: true,
      rewards,
      inventory: nextInv,
      inventoryVersion: nextVersion,
    });
  }

  // --- CRAFT ---
  if (action === "CRAFT") {
    const recipeId = String(body.recipeId ?? "");
    const recipe = RECIPES[recipeId];
    if (!recipe) {
      return json({ ok: false, message: "Receta desconocida", state: formatUserState(user) }, 400);
    }
    if (recipe.output === "CROWBAR" && inv.hasCrowbar) {
      return json({ ok: false, message: "Ya llevas una Palanca", state: formatUserState(user) }, 409);
    }
    if (!canAfford(inv.slots, recipe.cost)) {
      return json(
        {
          ok: false,
          code: "INSUFFICIENT_RESOURCES",
          message: "Sincronizado con el servidor",
          state: formatUserState(user),
        },
        409
      );
    }

    const afterCost = consumeCost(inv.slots, recipe.cost);
    const nextInv: InventoryState =
      recipe.output === "CROWBAR"
        ? { ...inv, slots: afterCost, hasCrowbar: true }
        : { ...inv, slots: insertStackFirst(afterCost, recipe.output, recipe.outputAmount) };
    const nextVersion = user.inventory_version + 1;

    const res = await env.DB.prepare(
      `UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ?
       WHERE id = ? AND inventory_version = ?`
    )
      .bind(JSON.stringify(nextInv), nextVersion, now, user.id, user.inventory_version)
      .run();

    if ((res.meta?.changes ?? 0) === 0) {
      const fresh = await getUserRow(env, user.id);
      return json(
        { ok: false, code: "VERSION_CONFLICT", message: "Sincronizado con el servidor", state: fresh ? formatUserState(fresh) : null },
        409
      );
    }

    return json({ ok: true, inventory: nextInv, inventoryVersion: nextVersion });
  }

  // --- BUILD_STRUCTURE ---
  if (action === "BUILD_STRUCTURE") {
    const chunkX = Number(body.chunkX ?? 0);
    const chunkZ = Number(body.chunkZ ?? 0);
    const structureType = normalizeStructureType(String(body.structureType ?? ""));
    const cost = BUILD_COSTS[structureType];
    if (!cost || !Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
      return json({ ok: false, message: "Estructura inválida", state: formatUserState(user) }, 400);
    }

    const consumeItem = body.consumeMode === "ITEM";
    let nextSlots: InventorySlot[];
    if (consumeItem && itemCount(inv.slots, structureType) >= 1) {
      nextSlots = removeAmount(inv.slots, structureType, 1);
    } else if (canAfford(inv.slots, cost)) {
      nextSlots = consumeCost(inv.slots, cost);
    } else {
      return json(
        {
          ok: false,
          code: "INSUFFICIENT_RESOURCES",
          message: "Sincronizado con el servidor",
          state: formatUserState(user),
        },
        409
      );
    }

    const structureId = String(body.structureId ?? crypto.randomUUID());
    const x = Number(body.x ?? 0);
    const y = Number(body.y ?? 0);
    const z = Number(body.z ?? 0);
    const rotY = Number(body.rot ?? 0);
    const alongX = Math.abs(Math.cos((rotY * Math.PI) / 180)) >= 0.5;

    const delta = await loadChunkDelta(env, level, chunkX, chunkZ);
    const newRecord: StructureRecord = {
      id: structureId,
      ownerId: user.id,
      type: structureType,
      x,
      y,
      z,
      rotY,
      alongX,
      createdAt: now,
    };
    delta.structures.push(newRecord);

    const nextInv: InventoryState = { ...inv, slots: nextSlots };
    const nextVersion = user.inventory_version + 1;

    const stmts = [
      env.DB.prepare(
        `UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ?
         WHERE id = ? AND inventory_version = ?`
      ).bind(JSON.stringify(nextInv), nextVersion, now, user.id, user.inventory_version),
      env.DB.prepare(
        `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(level, chunk_x, chunk_z)
         DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
      ).bind(level, chunkX, chunkZ, JSON.stringify(delta), now),
    ];

    if (structureType === "STORAGE_CRATE") {
      stmts.push(
        env.DB.prepare(
          `INSERT INTO storage_boxes (box_id, owner_id, level, chunk_x, chunk_z, slots_json, version, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, 1, ?)`
        ).bind(structureId, user.id, level, chunkX, chunkZ, JSON.stringify(emptySlots(STORAGE_CRATE_SLOTS)), now)
      );
    }

    if (structureType === "COT_BED") {
      stmts.push(
        env.DB.prepare(
          `UPDATE users SET respawn_base_json = ?, updated_at = ? WHERE id = ?`
        ).bind(JSON.stringify({ level, x, z }), now, user.id)
      );
    }

    const results = await env.DB.batch(stmts);
    if ((results[0].meta?.changes ?? 0) === 0) {
      const fresh = await getUserRow(env, user.id);
      return json(
        { ok: false, code: "VERSION_CONFLICT", message: "Sincronizado con el servidor", state: fresh ? formatUserState(fresh) : null },
        409
      );
    }

    return json({ ok: true, structure: newRecord, inventory: nextInv, inventoryVersion: nextVersion });
  }

  // --- DISMANTLE_STRUCTURE (solo dueño, 100% reembolso) ---
  if (action === "DISMANTLE_STRUCTURE") {
    const chunkX = Number(body.chunkX ?? 0);
    const chunkZ = Number(body.chunkZ ?? 0);
    const structureId = String(body.structureId ?? "");
    const delta = await loadChunkDelta(env, level, chunkX, chunkZ);
    const idx = delta.structures.findIndex((s) => s.id === structureId);
    if (idx < 0) {
      return json({ ok: false, message: "Sincronizado con el servidor", state: formatUserState(user) }, 404);
    }
    const target = delta.structures[idx];
    if (target.ownerId !== user.id) {
      return json({ ok: false, code: "FORBIDDEN", message: "Solo el dueño puede desmontar esto", state: formatUserState(user) }, 403);
    }

    const refund = BUILD_COSTS[normalizeStructureType(target.type)] ?? {};
    const nextInv: InventoryState = { ...inv, slots: refundCost(inv.slots, refund) };
    delta.structures.splice(idx, 1);
    const nextVersion = user.inventory_version + 1;

    const stmts = [
      env.DB.prepare(
        `UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ?
         WHERE id = ? AND inventory_version = ?`
      ).bind(JSON.stringify(nextInv), nextVersion, now, user.id, user.inventory_version),
      env.DB.prepare(
        `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(level, chunk_x, chunk_z)
         DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
      ).bind(level, chunkX, chunkZ, JSON.stringify(delta), now),
      env.DB.prepare("DELETE FROM storage_boxes WHERE box_id = ? AND owner_id = ?").bind(
        structureId,
        user.id
      ),
    ];

    await env.DB.batch(stmts);
    return json({ ok: true, refund, inventory: nextInv, inventoryVersion: nextVersion });
  }

  // --- BOX_TRANSFER (solo dueño, transacción atómica con doble versión) ---
  if (action === "BOX_TRANSFER") {
    const boxId = String(body.boxId ?? "");
    const direction = String(body.direction ?? ""); // "TO_BOX" | "TO_PLAYER"
    const fromIdx = Number(body.fromIdx ?? -1);
    const toIdx = body.toIdx === null || body.toIdx === undefined ? null : Number(body.toIdx);
    const expectedBoxVersion = Number(body.expectedBoxVersion ?? 1);

    const box = await env.DB.prepare("SELECT * FROM storage_boxes WHERE box_id = ?")
      .bind(boxId)
      .first<StorageBoxRow>();

    if (!box) {
      return json({ ok: false, message: "Caja no encontrada", state: formatUserState(user) }, 404);
    }
    if (box.owner_id !== user.id) {
      return json({ ok: false, code: "FORBIDDEN", message: "Solo el dueño puede abrir esta caja", state: formatUserState(user) }, 403);
    }
    if (box.version !== expectedBoxVersion) {
      return json(
        {
          ok: false,
          code: "VERSION_CONFLICT",
          message: "Sincronizado con el servidor",
          state: formatUserState(user),
          boxSlots: JSON.parse(box.slots_json),
          boxVersion: box.version,
        },
        409
      );
    }

    const boxSlots = JSON.parse(box.slots_json) as InventorySlot[];
    const tx =
      direction === "TO_BOX"
        ? transferSlot(inv.slots, boxSlots, fromIdx, toIdx)
        : transferSlot(boxSlots, inv.slots, fromIdx, toIdx);

    if (!tx.ok) {
      return json({ ok: false, message: "Transferencia inválida", state: formatUserState(user) }, 400);
    }

    const nextPlayerSlots = direction === "TO_BOX" ? tx.from : tx.to;
    const nextBoxSlots = direction === "TO_BOX" ? tx.to : tx.from;
    const nextInv: InventoryState = { ...inv, slots: nextPlayerSlots };
    const nextInvVer = user.inventory_version + 1;
    const nextBoxVer = box.version + 1;

    const results = await env.DB.batch([
      env.DB.prepare(
        `UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ?
         WHERE id = ? AND inventory_version = ?`
      ).bind(JSON.stringify(nextInv), nextInvVer, now, user.id, user.inventory_version),
      env.DB.prepare(
        `UPDATE storage_boxes SET slots_json = ?, version = ?, updated_at = ?
         WHERE box_id = ? AND owner_id = ? AND version = ?`
      ).bind(JSON.stringify(nextBoxSlots), nextBoxVer, now, boxId, user.id, box.version),
    ]);

    if ((results[0].meta?.changes ?? 0) === 0 || (results[1].meta?.changes ?? 0) === 0) {
      const freshUser = await getUserRow(env, user.id);
      const freshBox = await env.DB.prepare("SELECT * FROM storage_boxes WHERE box_id = ?")
        .bind(boxId)
        .first<StorageBoxRow>();
      return json(
        {
          ok: false,
          code: "VERSION_CONFLICT",
          message: "Sincronizado con el servidor",
          state: freshUser ? formatUserState(freshUser) : null,
          boxSlots: freshBox ? JSON.parse(freshBox.slots_json) : null,
          boxVersion: freshBox?.version ?? 1,
        },
        409
      );
    }

    return json({
      ok: true,
      inventory: nextInv,
      inventoryVersion: nextInvVer,
      boxSlots: nextBoxSlots,
      boxVersion: nextBoxVer,
    });
  }

  return json({ ok: false, message: `Acción desconocida: ${action}` }, 400);
}

// --- Durable Object: SectorRoom ("level:$level", filtrado estricto de radio en servidor) ---

const PROXIMITY_RADIUS = 24.0;
const PROXIMITY_HYSTERESIS_EXIT = 25.5; // +1.5 m para evitar parpadeo en el borde
const MAX_VOICE_RAW_LEN = 4096;
const MAX_VOICE_B64_LEN = 1600;
const FLAG_RADIO_TX = 64;
const OPEN_MIN_MHZ = 88.0;
const OPEN_MAX_MHZ = 108.0;
const OPEN_STEP_MHZ = 0.5;
const OPEN_TUNE_MIN_INTERVAL_MS = 250;
const OPEN_TUNE_WINDOW_MS = 5000;
const OPEN_TUNE_MAX_PER_WINDOW = 8;
const PRIVATE_TUNE_MIN_INTERVAL_MS = 1000;
const PRIVATE_TUNE_WINDOW_MS = 15000;
const PRIVATE_TUNE_MAX_PER_WINDOW = 4;
const BASE64_RE = /^[A-Za-z0-9+/=]+$/;
const PRIVATE_CODE_RE = /^\d{6}$/;

type RadioBand = "OPEN" | "PRIVATE";

interface PeerMeta {
  userId: string;
  displayName: string;
  levelId: number;
  x: number;
  z: number;
  lastPose?: Record<string, unknown>;
  radioEnabled: boolean;
  band: RadioBand;
  channelKey: string; // SHA-256 con salt de servidor; jamás se envía a clientes
  lastTuneOpenMs: number;
  openTuneWindowStartMs: number;
  openTuneCount: number;
  lastTunePrivateMs: number;
  privateTuneWindowStartMs: number;
  privateTuneCount: number;
}

interface RadioAuditStats {
  sentRadioFrames: number;
  sentProximityFrames: number;
  droppedFreqMismatch: number;
  dedupedAsProximity: number;
}

function normalizeOpenMhz(raw: number): number {
  const clamped = Math.min(OPEN_MAX_MHZ, Math.max(OPEN_MIN_MHZ, raw));
  const steps = Math.round((clamped - OPEN_MIN_MHZ) / OPEN_STEP_MHZ);
  return Math.round((OPEN_MIN_MHZ + steps * OPEN_STEP_MHZ) * 10) / 10;
}

function stripRadioTxFlag(pose: Record<string, unknown>): Record<string, unknown> {
  const rawFlags = Number(pose.flags ?? 0);
  if (!Number.isFinite(rawFlags) || (rawFlags & FLAG_RADIO_TX) === 0) return pose;
  return { ...pose, flags: rawFlags & ~FLAG_RADIO_TX };
}

export class SectorRoom {
  private sessions = new Map<WebSocket, PeerMeta>();
  private pairProximityMode = new Map<string, boolean>();
  private entityState: Record<string, unknown> | null = null;
  private radioSalt: string | null = null;
  private radioSaltPromise: Promise<string> | null = null;
  private stats: RadioAuditStats = {
    sentRadioFrames: 0,
    sentProximityFrames: 0,
    droppedFreqMismatch: 0,
    dedupedAsProximity: 0,
  };

  constructor(private state: DurableObjectState, private env: Env) {}

  private async ensureRadioSalt(): Promise<string> {
    if (this.radioSalt) return this.radioSalt;
    if (this.radioSaltPromise) return this.radioSaltPromise;
    this.radioSaltPromise = (async () => {
      const envSalt = (this.env.RADIO_SALT ?? "").trim();
      if (envSalt.length >= 8) {
        this.radioSalt = envSalt;
        return envSalt;
      }
      const stored = await this.state.storage.get<string>("radio_salt");
      if (stored && stored.length >= 16) {
        this.radioSalt = stored;
        return stored;
      }
      const bytes = new Uint8Array(24);
      crypto.getRandomValues(bytes);
      const generated = Array.from(bytes, (b) => b.toString(16).padStart(2, "0")).join("");
      await this.state.storage.put("radio_salt", generated);
      this.radioSalt = generated;
      return generated;
    })();
    return this.radioSaltPromise;
  }

  private async computeChannelKey(band: RadioBand, canonicalValue: string): Promise<string> {
    const salt = await this.ensureRadioSalt();
    const digest = await crypto.subtle.digest(
      "SHA-256",
      encoder.encode(`${salt}|${band}|${canonicalValue}`)
    );
    return Array.from(new Uint8Array(digest), (b) => b.toString(16).padStart(2, "0")).join("");
  }

  private persistAttachment(ws: WebSocket, meta: PeerMeta) {
    try {
      const maybeWs = ws as WebSocket & { serializeAttachment?: (v: unknown) => void };
      maybeWs.serializeAttachment?.({
        userId: meta.userId,
        displayName: meta.displayName,
        levelId: meta.levelId,
        x: meta.x,
        z: meta.z,
        radioEnabled: meta.radioEnabled,
        band: meta.band,
        channelKey: meta.channelKey,
      });
    } catch {
      // Compatible con runtimes sin Hibernation attachment API
    }
  }

  private restoreMetaFromAttachment(ws: WebSocket, fallbackId: string, fallbackName: string, levelId: number): PeerMeta {
    try {
      const maybeWs = ws as WebSocket & { deserializeAttachment?: () => unknown };
      const att = maybeWs.deserializeAttachment?.() as Partial<PeerMeta> | undefined;
      if (att && typeof att.userId === "string") {
        return {
          userId: att.userId,
          displayName: typeof att.displayName === "string" ? att.displayName : fallbackName,
          levelId: Number.isFinite(Number(att.levelId)) ? Number(att.levelId) : levelId,
          x: Number.isFinite(Number(att.x)) ? Number(att.x) : 0,
          z: Number.isFinite(Number(att.z)) ? Number(att.z) : 0,
          radioEnabled: Boolean(att.radioEnabled),
          band: att.band === "PRIVATE" ? "PRIVATE" : "OPEN",
          channelKey: typeof att.channelKey === "string" ? att.channelKey : "",
          lastTuneOpenMs: 0,
          openTuneWindowStartMs: 0,
          openTuneCount: 0,
          lastTunePrivateMs: 0,
          privateTuneWindowStartMs: 0,
          privateTuneCount: 0,
        };
      }
    } catch {
      // Ignorar si no existe attachment previo
    }
    return {
      userId: fallbackId,
      displayName: fallbackName,
      levelId,
      x: 0,
      z: 0,
      radioEnabled: false,
      band: "OPEN",
      channelKey: "",
      lastTuneOpenMs: 0,
      openTuneWindowStartMs: 0,
      openTuneCount: 0,
      lastTunePrivateMs: 0,
      privateTuneWindowStartMs: 0,
      privateTuneCount: 0,
    };
  }

  private clearPairStatesFor(userId: string) {
    const prefix = `${userId}->`;
    const suffix = `->${userId}`;
    for (const key of this.pairProximityMode.keys()) {
      if (key.startsWith(prefix) || key.endsWith(suffix)) {
        this.pairProximityMode.delete(key);
      }
    }
  }

  async fetch(request: Request): Promise<Response> {
    if (request.headers.get("Upgrade") !== "websocket") {
      return new Response("Expected WebSocket", { status: 426 });
    }
    const url = new URL(request.url);
    const userId = url.searchParams.get("userId") ?? crypto.randomUUID();
    const displayName = url.searchParams.get("displayName") ?? "Explorador";
    const levelParam = Number(url.searchParams.get("level") ?? 0);
    const initialLevel = Number.isFinite(levelParam) ? levelParam : 0;

    // Inicializar salt persistente antes de recibir mensajes de sintonía
    const defaultChannelKey = await this.computeChannelKey("OPEN", "92.5");

    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);

    server.accept();
    const meta = this.restoreMetaFromAttachment(server, userId, displayName, initialLevel);
    if (!meta.channelKey) {
      meta.channelKey = defaultChannelKey;
    }
    this.sessions.set(server, meta);
    this.persistAttachment(server, meta);

    // Enviar estado actual de compañeros y entidad local del nivel (sin channelKey ni PIN)
    server.send(
      JSON.stringify({
        type: "sector_welcome",
        peers: Array.from(this.sessions.values())
          .filter((p) => p.userId !== userId)
          .map((p) => ({
            userId: p.userId,
            displayName: p.displayName,
            pose: p.lastPose ? stripRadioTxFlag(p.lastPose) : undefined,
          })),
        entity: this.entityState,
      })
    );
    this.broadcast({ type: "peer_joined", userId, displayName }, server);

    server.addEventListener("message", (event) => {
      try {
        const raw = String(event.data);
        if (raw.length > MAX_VOICE_RAW_LEN) return;
        const msg = JSON.parse(raw) as Record<string, unknown>;
        const msgType = String(msg.type ?? "");
        if (msgType === "ping") {
          server.send(JSON.stringify({ type: "pong" }));
        } else if (msgType === "radio_stats") {
          server.send(JSON.stringify({ type: "radio_stats", ...this.stats }));
        } else if (msgType === "radio_tune") {
          void this.handleRadioTune(server, meta, msg);
        } else if (msgType === "pose") {
          const safePose = stripRadioTxFlag(msg);
          const lx = Number(msg.x);
          const lz = Number(msg.z);
          const lvl = Number(msg.levelId);
          if (Number.isFinite(lx)) meta.x = lx;
          if (Number.isFinite(lz)) meta.z = lz;
          if (Number.isFinite(lvl)) meta.levelId = lvl;
          meta.lastPose = safePose;
          this.broadcast({ ...safePose, userId, displayName }, server);
        } else if (msgType === "entity_state") {
          this.entityState = msg;
          this.broadcast({ ...msg, from: userId }, server);
        } else if (msgType === "radio_activity") {
          this.handleRadioActivity(server, meta, msg);
        } else if (msgType === "voice_event") {
          this.broadcast({ ...msg, userId, displayName }, server);
        } else if (msgType === "voice_frame") {
          this.handleVoiceFrame(server, meta, msg);
        } else if (
          msgType === "structure_placed" ||
          msgType === "structure_removed" ||
          msgType === "door_state" ||
          msgType === "container_looted"
        ) {
          this.broadcast({ ...msg, userId, displayName }, server);
        }
      } catch {
        // Ignorar paquetes malformados
      }
    });

    const cleanup = () => {
      this.sessions.delete(server);
      this.clearPairStatesFor(userId);
      this.broadcast({ type: "peer_left", userId }, server);
    };
    server.addEventListener("close", cleanup);
    server.addEventListener("error", cleanup);

    return new Response(null, { status: 101, webSocket: client });
  }

  private async handleRadioTune(ws: WebSocket, meta: PeerMeta, msg: Record<string, unknown>) {
    const now = Date.now();
    const enabled = Boolean(msg.enabled);
    const band: RadioBand = msg.band === "PRIVATE" ? "PRIVATE" : "OPEN";

    // Rate limit más estricto en banda PRIVATE para frenar fuerza bruta sobre 6 dígitos
    if (band === "PRIVATE" && enabled) {
      if (now - meta.lastTunePrivateMs < PRIVATE_TUNE_MIN_INTERVAL_MS) {
        ws.send(
          JSON.stringify({
            type: "radio_tune_ack",
            ok: false,
            code: "RATE_LIMITED",
            retryAfterMs: PRIVATE_TUNE_MIN_INTERVAL_MS - (now - meta.lastTunePrivateMs),
          })
        );
        return;
      }
      if (now - meta.privateTuneWindowStartMs > PRIVATE_TUNE_WINDOW_MS) {
        meta.privateTuneWindowStartMs = now;
        meta.privateTuneCount = 0;
      }
      if (meta.privateTuneCount >= PRIVATE_TUNE_MAX_PER_WINDOW) {
        ws.send(
          JSON.stringify({
            type: "radio_tune_ack",
            ok: false,
            code: "RATE_LIMITED",
            retryAfterMs: PRIVATE_TUNE_WINDOW_MS - (now - meta.privateTuneWindowStartMs),
          })
        );
        return;
      }
      meta.lastTunePrivateMs = now;
      meta.privateTuneCount++;
    } else {
      if (now - meta.lastTuneOpenMs < OPEN_TUNE_MIN_INTERVAL_MS) {
        ws.send(
          JSON.stringify({
            type: "radio_tune_ack",
            ok: false,
            code: "RATE_LIMITED",
            retryAfterMs: OPEN_TUNE_MIN_INTERVAL_MS - (now - meta.lastTuneOpenMs),
          })
        );
        return;
      }
      if (now - meta.openTuneWindowStartMs > OPEN_TUNE_WINDOW_MS) {
        meta.openTuneWindowStartMs = now;
        meta.openTuneCount = 0;
      }
      if (meta.openTuneCount >= OPEN_TUNE_MAX_PER_WINDOW) {
        ws.send(
          JSON.stringify({
            type: "radio_tune_ack",
            ok: false,
            code: "RATE_LIMITED",
            retryAfterMs: OPEN_TUNE_WINDOW_MS - (now - meta.openTuneWindowStartMs),
          })
        );
        return;
      }
      meta.lastTuneOpenMs = now;
      meta.openTuneCount++;
    }

    if (!enabled) {
      meta.radioEnabled = false;
      this.persistAttachment(ws, meta);
      ws.send(JSON.stringify({ type: "radio_tune_ack", ok: true, enabled: false, band: meta.band }));
      return;
    }

    if (band === "PRIVATE") {
      const code = String(msg.privateCode ?? "").trim();
      if (!PRIVATE_CODE_RE.test(code)) {
        ws.send(JSON.stringify({ type: "radio_tune_ack", ok: false, code: "INVALID_CODE" }));
        return;
      }
      meta.band = "PRIVATE";
      meta.radioEnabled = true;
      meta.channelKey = await this.computeChannelKey("PRIVATE", code);
      this.persistAttachment(ws, meta);
      ws.send(JSON.stringify({ type: "radio_tune_ack", ok: true, enabled: true, band: "PRIVATE" }));
      return;
    }

    const rawMhz = Number(msg.openMhz ?? 92.5);
    if (!Number.isFinite(rawMhz)) {
      ws.send(JSON.stringify({ type: "radio_tune_ack", ok: false, code: "INVALID_FREQ" }));
      return;
    }
    const normalizedMhz = normalizeOpenMhz(rawMhz);
    meta.band = "OPEN";
    meta.radioEnabled = true;
    meta.channelKey = await this.computeChannelKey("OPEN", normalizedMhz.toFixed(1));
    this.persistAttachment(ws, meta);
    ws.send(
      JSON.stringify({
        type: "radio_tune_ack",
        ok: true,
        enabled: true,
        band: "OPEN",
        openMhz: normalizedMhz,
      })
    );
  }

  private handleRadioActivity(senderWs: WebSocket, sender: PeerMeta, msg: Record<string, unknown>) {
    // Filtrado estricto: jamás revelar quién está hablando en un canal privado a otros canales
    if (!sender.radioEnabled || !sender.channelKey) return;
    const talking = Boolean(msg.isSpeakingOnRadio);
    const payload = JSON.stringify({
      type: "radio_activity",
      userId: sender.userId,
      displayName: sender.displayName,
      isSpeakingOnRadio: talking,
    });
    for (const [rxWs, rxMeta] of this.sessions.entries()) {
      if (rxWs === senderWs || rxMeta.userId === sender.userId) continue;
      if (!rxMeta.radioEnabled || rxMeta.channelKey !== sender.channelKey) continue;
      try {
        rxWs.send(payload);
      } catch {
        this.sessions.delete(rxWs);
      }
    }
  }

  private handleVoiceFrame(senderWs: WebSocket, sender: PeerMeta, msg: Record<string, unknown>) {
    const data = typeof msg.data === "string" ? msg.data : "";
    if (data.length === 0 || data.length > MAX_VOICE_B64_LEN || !BASE64_RE.test(data)) return;

    const levelId = Number(msg.levelId ?? sender.levelId);
    const x = Number(msg.x ?? sender.x);
    const z = Number(msg.z ?? sender.z);
    const seq = Number(msg.seq ?? 0);
    const timestampMs = Number(msg.timestampMs ?? Date.now());
    if (
      !Number.isFinite(levelId) ||
      !Number.isFinite(x) ||
      !Number.isFinite(z) ||
      !Number.isFinite(seq) ||
      !Number.isFinite(timestampMs)
    ) {
      return;
    }

    sender.levelId = levelId;
    sender.x = x;
    sender.z = z;

    // TODO: Validar hasRadioItem contra el inventario autoritativo de D1 cuando SectorRoom cargue inventario por sesión.
    const isRadioTx = Boolean(msg.isRadio) && sender.radioEnabled && sender.channelKey.length > 0;
    const inAnomaly = Boolean(msg.inAnomaly);
    const normalizedSeq = ((Math.trunc(seq) % 65536) + 65536) % 65536;

    for (const [rxWs, rxMeta] of this.sessions.entries()) {
      // Sin loopback hacia el propio emisor
      if (rxWs === senderWs || rxMeta.userId === sender.userId) continue;

      const sameLevel = rxMeta.levelId === levelId;
      const pairKey = `${sender.userId}->${rxMeta.userId}`;
      const wasInProx = this.pairProximityMode.get(pairKey) ?? false;

      let inProximity = false;
      if (sameLevel) {
        const dx = rxMeta.x - x;
        const dz = rxMeta.z - z;
        const dist = Math.hypot(dx, dz);
        inProximity = wasInProx ? dist <= PROXIMITY_HYSTERESIS_EXIT : dist <= PROXIMITY_RADIUS;
      }
      this.pairProximityMode.set(pairKey, inProximity);

      const sameFreq =
        isRadioTx &&
        rxMeta.radioEnabled &&
        rxMeta.channelKey.length > 0 &&
        rxMeta.channelKey === sender.channelKey;

      if (inProximity) {
        // Prioridad proximidad: UN solo frame PROXIMITY (sin segundo frame RADIO)
        // No se envía channel, band, freq, pin ni channelKey.
        const out = JSON.stringify({
          type: "voice_frame",
          userId: sender.userId,
          displayName: sender.displayName,
          levelId,
          x,
          z,
          isRadio: false,
          delivery: "PROXIMITY",
          alsoOnRadio: sameFreq,
          inAnomaly,
          seq: normalizedSeq,
          timestampMs,
          data,
        });
        try {
          rxWs.send(out);
          this.stats.sentProximityFrames++;
          if (isRadioTx) this.stats.dedupedAsProximity++;
        } catch {
          this.sessions.delete(rxWs);
        }
      } else if (isRadioTx) {
        // Alcance por nivel en SectorRoom; solo reenviar RADIO si coinciden radioEnabled y channelKey
        if (sameFreq && sameLevel) {
          const out = JSON.stringify({
            type: "voice_frame",
            userId: sender.userId,
            displayName: sender.displayName,
            levelId,
            x,
            z,
            isRadio: true,
            delivery: "RADIO",
            alsoOnRadio: false,
            inAnomaly,
            seq: normalizedSeq,
            timestampMs,
            data,
          });
          try {
            rxWs.send(out);
            this.stats.sentRadioFrames++;
          } catch {
            this.sessions.delete(rxWs);
          }
        } else {
          this.stats.droppedFreqMismatch++;
        }
      }
    }
  }

  private broadcast(payload: unknown, exclude?: WebSocket) {
    const data = JSON.stringify(payload);
    for (const ws of this.sessions.keys()) {
      if (ws === exclude) continue;
      try {
        ws.send(data);
      } catch {
        this.sessions.delete(ws);
      }
    }
  }
}
