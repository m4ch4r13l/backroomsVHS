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
  batteryPct?: number;
}

interface InventorySlot {
  index: number;
  item: ItemStack | null;
}

interface InventoryState {
  slots: InventorySlot[];
  selectedHotbarIndex: number;
  hasInitializedRun?: boolean;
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

interface ChalkMarkRecord {
  id: string;
  levelId: number;
  floor?: number;
  x: number;
  y: number;
  z: number;
  yaw: number;
  onWall: boolean;
  nx?: number;
  ny?: number;
  nz?: number;
  rotDeg?: number;
  stickerId?: string;
  colorId?: string;
  text?: string;
  authorId?: string;
  createdAt?: number;
}

interface WorldNoteRecord {
  id: string;
  levelId: number;
  floor: number;
  x: number;
  y: number;
  z: number;
  nx: number;
  ny: number;
  nz: number;
  rotDeg: number;
  text: string;
  authorTag: string;
  authorId?: string;
  isLore: boolean;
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
  chalkMarks?: ChalkMarkRecord[];
  worldNotes?: WorldNoteRecord[];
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
const SERVER_APP_VERSION = "1.8.2";
const GLOBAL_EXIT_CHUNK_DISTANCE = 100;

type L1PowerState = "LIGHT_ON" | "FLICKER" | "BLACKOUT";
type L1Species = "FACELING" | "SKIN_STEALER" | "HOUND" | "SMILER";

interface L1TradeOfferDef {
  id: string;
  inputs: Record<string, number>;
  outputs: Record<string, number>;
  stockPerCycle: number;
}

const LEVEL1_TRADE_OFFERS: Record<string, L1TradeOfferDef> = {
  trade_almond_water: {
    id: "trade_almond_water",
    inputs: { SCRAP_METAL: 3 },
    outputs: { ALMOND_WATER: 1 },
    stockPerCycle: 3,
  },
  trade_bandage: {
    id: "trade_bandage",
    inputs: { EMPTY_CAN: 2, DUCT_TAPE: 1 },
    outputs: { BANDAGE: 1 },
    stockPerCycle: 3,
  },
  trade_battery: {
    id: "trade_battery",
    inputs: { WIRE_PART: 2 },
    outputs: { BATTERY_CELL: 1 },
    stockPerCycle: 4,
  },
  trade_flare: {
    id: "trade_flare",
    inputs: { WOOD_PLANK: 2, SCRAP_METAL: 1 },
    outputs: { FLARE: 2 },
    stockPerCycle: 3,
  },
  trade_vhs_bundle: {
    id: "trade_vhs_bundle",
    inputs: { VHS_TAPE: 1 },
    outputs: { ALMOND_WATER: 1, BATTERY_CELL: 1 },
    stockPerCycle: 2,
  },
};

interface ServerL1Entity {
  id: string;
  kind: L1Species;
  floor: number;
  x: number;
  z: number;
  yaw: number;
  state: string;
  speed: number;
  targetX: number;
  targetZ: number;
  stateTimer: number;
  attackCooldown: number;
  blindedUntilMs: number;
  stunnedUntilMs: number;
  noLosTimer: number;
  doorBreak: number;
}

// Versión mínima por nivel (permite añadir niveles futuros sin migrar D1)
const LEVEL_MIN_VERSION: Record<string, string> = {
  "0": "1.0.0",
  "1": "1.0.0",
  "2": "1.0.0",
  // Ejemplo futuro: "3": "1.4.0"
};

const HOTBAR_SLOT_COUNT = 5;

const MAX_STACK: Record<string, number> = {
  // A. Recursos base (64)
  WOOD_PLANK: 64,
  SCRAP_METAL: 64,
  DUCT_TAPE: 64,
  OLD_CELL: 64,
  WIRE_PART: 64,
  RAG_CLEAN: 64,
  CHEM_TUBE: 64,
  PAPER_SHEET: 32,
  // B. Equipo de iluminación (1)
  FLASHLIGHT: 1,
  // C. Estructuras construibles (16)
  WALL_MODULAR: 16,
  WALL_DOOR: 16,
  BARRICADE_HIGH: 16,
  BASE_CRATE: 16,
  REFUGE_COT: 16,
  STABLE_LAMP: 16,
  CRT_DESK: 16,
  CRAFTING_TABLE: 16,
  TAPE_BEACON: 16,
  // D. Tácticos y consumibles
  FLARE: 16,
  EMPTY_CAN: 16,
  CHALK_TAPE: 16,
  NOTE_ITEM: 16,
  ALMOND_WATER: 16,
  BATTERY_CELL: 16,
  BANDAGE: 16,
  WALKIE_RADIO: 1,
  // E. Herramientas y coleccionables únicos (1)
  EXTINGUISHER: 1,
  CROWBAR: 1,
  VHS_TAPE: 1,
};

const BUILD_COSTS: Record<string, Record<string, number>> = {
  WALL_MODULAR: { WOOD_PLANK: 2, SCRAP_METAL: 1 },
  WALL_DOOR: { WOOD_PLANK: 2, SCRAP_METAL: 2 },
  BARRICADE_HIGH: { WOOD_PLANK: 2, DUCT_TAPE: 1 },
  BASE_CRATE: { WOOD_PLANK: 3, SCRAP_METAL: 1 },
  REFUGE_COT: { WOOD_PLANK: 2, RAG_CLEAN: 2, DUCT_TAPE: 1 },
  STABLE_LAMP: { WIRE_PART: 2, OLD_CELL: 1, SCRAP_METAL: 1 },
  CRT_DESK: { WOOD_PLANK: 3, WIRE_PART: 2, OLD_CELL: 1 },
  CRAFTING_TABLE: { WOOD_PLANK: 3, SCRAP_METAL: 2, DUCT_TAPE: 1 },
  TAPE_BEACON: { DUCT_TAPE: 1, WIRE_PART: 1 },
};

const RECIPES: Record<
  string,
  { output: string; outputAmount: number; cost: Record<string, number>; isFlashlightRecharge?: boolean }
> = {
  // Básico (Bolsillo)
  recharge_flashlight: {
    output: "FLASHLIGHT",
    outputAmount: 1,
    cost: { FLASHLIGHT: 1, BATTERY_CELL: 1 },
    isFlashlightRecharge: true,
  },
  bandage: { output: "BANDAGE", outputAmount: 1, cost: { RAG_CLEAN: 1, DUCT_TAPE: 1 } },
  chalk_tape: { output: "CHALK_TAPE", outputAmount: 3, cost: { DUCT_TAPE: 1 } },
  note_item: { output: "NOTE_ITEM", outputAmount: 1, cost: { PAPER_SHEET: 1, CHALK_TAPE: 1 } },
  flare: { output: "FLARE", outputAmount: 2, cost: { CHEM_TUBE: 1, SCRAP_METAL: 1 } },
  crafting_table: {
    output: "CRAFTING_TABLE",
    outputAmount: 1,
    cost: { WOOD_PLANK: 3, SCRAP_METAL: 2, DUCT_TAPE: 1 },
  },
  // Estructuras (Mesa de Crafteo)
  wall_modular: { output: "WALL_MODULAR", outputAmount: 1, cost: { WOOD_PLANK: 2, SCRAP_METAL: 1 } },
  wall_door: { output: "WALL_DOOR", outputAmount: 1, cost: { WOOD_PLANK: 2, SCRAP_METAL: 2 } },
  barricade_high: { output: "BARRICADE_HIGH", outputAmount: 1, cost: { WOOD_PLANK: 2, DUCT_TAPE: 1 } },
  base_crate: { output: "BASE_CRATE", outputAmount: 1, cost: { WOOD_PLANK: 3, SCRAP_METAL: 1 } },
  tape_beacon: { output: "TAPE_BEACON", outputAmount: 2, cost: { DUCT_TAPE: 1, WIRE_PART: 1 } },
  // Refugio (Mesa de Crafteo)
  refuge_cot: {
    output: "REFUGE_COT",
    outputAmount: 1,
    cost: { WOOD_PLANK: 2, RAG_CLEAN: 2, DUCT_TAPE: 1 },
  },
  stable_lamp: {
    output: "STABLE_LAMP",
    outputAmount: 1,
    cost: { WIRE_PART: 2, OLD_CELL: 1, SCRAP_METAL: 1 },
  },
  crt_desk: {
    output: "CRT_DESK",
    outputAmount: 1,
    cost: { WOOD_PLANK: 3, WIRE_PART: 2, OLD_CELL: 1 },
  },
  // Equipo (Mesa de Crafteo)
  battery_cell: { output: "BATTERY_CELL", outputAmount: 1, cost: { OLD_CELL: 1, DUCT_TAPE: 1 } },
  crowbar: { output: "CROWBAR", outputAmount: 1, cost: { SCRAP_METAL: 3, DUCT_TAPE: 1 } },
  walkie_radio: {
    output: "WALKIE_RADIO",
    outputAmount: 1,
    cost: { WIRE_PART: 2, SCRAP_METAL: 1, OLD_CELL: 1 },
  },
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

function normalizeItemType(raw: string): string | null {
  if (!raw) return null;
  const upper = raw.trim().toUpperCase();
  if (MAX_STACK[upper] !== undefined) return upper;
  switch (upper) {
    case "WALL_PANEL":
      return "WALL_MODULAR";
    case "DOOR_WALL":
      return "WALL_DOOR";
    case "BARRICADE":
    case "WOOD_BARRICADE":
      return "BARRICADE_HIGH";
    case "STORAGE_CRATE":
      return "BASE_CRATE";
    case "COT_BED":
      return "REFUGE_COT";
    case "CRAFTING_BENCH":
      return "CRAFTING_TABLE";
    case "MAP_BEACON":
      return "TAPE_BEACON";
    case "CHALK":
      return "CHALK_TAPE";
    case "BATTERY":
      return "BATTERY_CELL";
    case "RADIO":
      return "WALKIE_RADIO";
    case "RES_MAT":
    case "RES_ELC":
    case "RES_SUM":
    case "MAT":
    case "ELC":
    case "SUM":
      return null;
    default:
      return null;
  }
}

function normalizeStructureType(raw: string): string {
  return normalizeItemType(raw) ?? raw.trim().toUpperCase();
}

function sanitizeSlots(rawSlots: unknown, expectedSize: number): InventorySlot[] {
  const out = emptySlots(expectedSize);
  if (!Array.isArray(rawSlots)) return out;
  for (let i = 0; i < rawSlots.length; i++) {
    const entry = rawSlots[i] as Partial<InventorySlot> | null;
    if (!entry) continue;
    const idx = typeof entry.index === "number" ? entry.index : i;
    if (idx < 0 || idx >= expectedSize) continue;
    const st = entry.item;
    if (!st || typeof st !== "object") {
      out[idx] = { index: idx, item: null };
      continue;
    }
    const norm = normalizeItemType(String(st.type ?? ""));
    if (!norm) {
      out[idx] = { index: idx, item: null };
      continue;
    }
    const maxStack = MAX_STACK[norm] ?? 16;
    const count = Math.max(1, Math.min(maxStack, Number(st.count ?? 1) || 1));
    const item: ItemStack = { type: norm, count, maxStack };
    if (norm === "FLASHLIGHT") {
      const bat = Number(st.batteryPct ?? 100);
      item.batteryPct = Number.isFinite(bat) ? Math.max(0, Math.min(100, bat)) : 100;
    }
    out[idx] = { index: idx, item };
  }
  return out;
}

function sanitizeInventory(raw: unknown): InventoryState {
  const parsed = (raw && typeof raw === "object" ? raw : {}) as Partial<InventoryState>;
  const slots = sanitizeSlots(parsed.slots, TOTAL_PLAYER_SLOTS);
  const selectedHotbarIndex = Math.max(
    0,
    Math.min(HOTBAR_SLOT_COUNT - 1, Number(parsed.selectedHotbarIndex ?? 0) || 0)
  );
  const hasCrowbar = slots.some((s) => s.item?.type === "CROWBAR");
  return {
    slots,
    selectedHotbarIndex,
    hasInitializedRun: parsed.hasInitializedRun ?? true,
    hasCrowbar,
    vhsTapesFound: Array.isArray(parsed.vhsTapesFound) ? parsed.vhsTapesFound : [],
    vhsTapesPlayed: Array.isArray(parsed.vhsTapesPlayed) ? parsed.vhsTapesPlayed : [],
  };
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
  slots[0] = {
    index: 0,
    item: { type: "FLASHLIGHT", count: 1, maxStack: 1, batteryPct: 100 },
  };
  return {
    slots,
    selectedHotbarIndex: 0,
    hasInitializedRun: true,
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
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (!type || itemCount(slots, type) < amount) return false;
  }
  return true;
}

function insertionOrder(size: number, preferBackpack: boolean): number[] {
  const order: number[] = [];
  if (preferBackpack && size === TOTAL_PLAYER_SLOTS) {
    for (let i = HOTBAR_SLOT_COUNT; i < size; i++) order.push(i);
    for (let i = 0; i < HOTBAR_SLOT_COUNT; i++) order.push(i);
  } else {
    for (let i = 0; i < size; i++) order.push(i);
  }
  return order;
}

function insertStackFirst(
  slots: InventorySlot[],
  type: string,
  amount: number,
  batteryPct?: number,
  preferBackpack = false
): InventorySlot[] {
  if (amount <= 0) return slots;
  const maxS = MAX_STACK[type] ?? 16;
  const out = slots.map((s) => ({
    index: s.index,
    item: s.item ? { ...s.item } : null,
  }));
  let remain = amount;
  const order = insertionOrder(out.length, preferBackpack);

  if (maxS > 1) {
    for (const i of order) {
      if (remain <= 0) break;
      const st = out[i].item;
      if (st && st.type === type && st.count < maxS) {
        const add = Math.min(remain, maxS - st.count);
        st.count += add;
        remain -= add;
      }
    }
  }
  for (const i of order) {
    if (remain <= 0) break;
    if (!out[i].item) {
      const add = Math.min(remain, maxS);
      const created: ItemStack = { type, count: add, maxStack: maxS };
      if (type === "FLASHLIGHT") {
        created.batteryPct =
          batteryPct !== undefined ? Math.max(0, Math.min(100, batteryPct)) : 100;
      }
      out[i].item = created;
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
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (type && amount > 0) out = removeAmount(out, type, amount);
  }
  return out;
}

function refundCost(slots: InventorySlot[], cost: Record<string, number>): InventorySlot[] {
  let out = slots;
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (type && amount > 0) out = insertStackFirst(out, type, amount, undefined, false);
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
    if (dst.type === src.type && dst.maxStack > 1 && dst.count < dst.maxStack) {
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

  const order = insertionOrder(outTo.length, false);
  let remain = src.count;
  if (src.maxStack > 1) {
    for (const i of order) {
      if (remain <= 0) break;
      const dst = outTo[i].item;
      if (dst && dst.type === src.type && dst.count < dst.maxStack) {
        const move = Math.min(remain, dst.maxStack - dst.count);
        dst.count += move;
        remain -= move;
      }
    }
  }
  for (const i of order) {
    if (remain <= 0) break;
    if (!outTo[i].item) {
      const move = Math.min(remain, src.maxStack);
      const created: ItemStack = { type: src.type, count: move, maxStack: src.maxStack };
      if (src.batteryPct !== undefined) created.batteryPct = src.batteryPct;
      outTo[i].item = created;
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
  propId: string,
  floor = 0
): Array<{ type: string; amount: number; batteryPct?: number }> {
  let state = hash32(`${seed}|${level}|${floor}|${chunkX}|${chunkZ}|${propId}`) || 1;
  const nextInt = (max: number) => {
    state ^= state << 13;
    state ^= state >>> 17;
    state ^= state << 5;
    return (state >>> 0) % max;
  };
  const out: Array<{ type: string; amount: number; batteryPct?: number }> = [];
  const p = nextInt(100);
  const b = nextInt(100);
  if (level === "1") {
    const emptyPct = floor >= 1 ? 45 : floor <= -1 ? 30 : 40;
    if (nextInt(100) < emptyPct) return out;
    if (floor <= -1) {
      // Sótano -1: mayor probabilidad de electrónica, químicos, linterna, extintor y VHS
      if (p < 20) out.push({ type: "OLD_CELL", amount: 1 + nextInt(2) });
      else if (p < 38) out.push({ type: "WIRE_PART", amount: 1 + nextInt(2) });
      else if (p < 54) out.push({ type: "CHEM_TUBE", amount: 1 + nextInt(2) });
      else if (p < 72) out.push({ type: "SCRAP_METAL", amount: 2 + nextInt(2) });
      else if (p < 86) out.push({ type: "DUCT_TAPE", amount: 1 + nextInt(2) });
      else out.push({ type: "RAG_CLEAN", amount: 1 + nextInt(2) });

      if (b < 16) out.push({ type: "FLASHLIGHT", amount: 1, batteryPct: 40 + nextInt(55) });
      else if (b < 30) out.push({ type: "EXTINGUISHER", amount: 1 });
      else if (b < 42) out.push({ type: "VHS_TAPE", amount: 1 });
      else if (b < 58) out.push({ type: "BATTERY_CELL", amount: 1 });
      else if (b < 72) out.push({ type: "FLARE", amount: 1 });
      else if (b < 84) out.push({ type: "ALMOND_WATER", amount: 1 });
    } else {
      if (p < (floor >= 1 ? 30 : 20)) out.push({ type: "WOOD_PLANK", amount: 2 + nextInt(2) });
      else if (p < 46) out.push({ type: "SCRAP_METAL", amount: 2 + nextInt(2) });
      else if (p < 62) out.push({ type: "DUCT_TAPE", amount: 1 + nextInt(2) });
      else if (p < 75) out.push({ type: "WIRE_PART", amount: 1 + nextInt(2) });
      else if (p < 86) out.push({ type: "OLD_CELL", amount: 1 + nextInt(2) });
      else out.push({ type: "RAG_CLEAN", amount: 1 + nextInt(2) });

      if (b < 18) out.push({ type: "FLARE", amount: 1 });
      else if (b < 34) out.push({ type: "BATTERY_CELL", amount: 1 });
      else if (b < 48) out.push({ type: "ALMOND_WATER", amount: 1 });
      else if (b < 58) out.push({ type: "EXTINGUISHER", amount: 1 });
      else if (b < 66) out.push({ type: "EMPTY_CAN", amount: 1 });
      else if (b < 73) out.push({ type: "BANDAGE", amount: 1 });
      else if (b < 79) out.push({ type: "FLASHLIGHT", amount: 1, batteryPct: 30 + nextInt(60) });
      else if (b < 84) out.push({ type: "WALKIE_RADIO", amount: 1 });
      else if (b < 93) out.push({ type: "PAPER_SHEET", amount: 1 + nextInt(2) });
    }
  } else if (level === "2") {
    if (p < 24) out.push({ type: "WIRE_PART", amount: 2 + nextInt(2) });
    else if (p < 46) out.push({ type: "OLD_CELL", amount: 1 + nextInt(2) });
    else if (p < 66) out.push({ type: "CHEM_TUBE", amount: 1 + nextInt(2) });
    else if (p < 82) out.push({ type: "SCRAP_METAL", amount: 1 + nextInt(2) });
    else if (p < 92) out.push({ type: "DUCT_TAPE", amount: 1 + nextInt(2) });
    else out.push({ type: "RAG_CLEAN", amount: 1 + nextInt(2) });

    if (b < 24) out.push({ type: "BATTERY_CELL", amount: 1 });
    else if (b < 42) out.push({ type: "FLARE", amount: 2 });
    else if (b < 56) out.push({ type: "ALMOND_WATER", amount: 1 });
    else if (b < 66) out.push({ type: "BANDAGE", amount: 1 });
    else if (b < 74) out.push({ type: "EXTINGUISHER", amount: 1 });
    else if (b < 80) out.push({ type: "FLASHLIGHT", amount: 1, batteryPct: 40 + nextInt(60) });
    else if (b < 85) out.push({ type: "WALKIE_RADIO", amount: 1 });
  } else {
    // Nivel 0: ~87% contenedores vacíos, orientado a supervivencia básica y orientación
    if (nextInt(100) < 87) return out;
    const roll = nextInt(100);
    if (roll < 72) {
      const common = nextInt(100);
      if (common < 26) out.push({ type: "DUCT_TAPE", amount: 1 + nextInt(2) });
      else if (common < 54) out.push({ type: "CHALK_TAPE", amount: 1 + nextInt(2) });
      else if (common < 72) out.push({ type: "PAPER_SHEET", amount: 1 + nextInt(2) });
      else if (common < 86) out.push({ type: "RAG_CLEAN", amount: 1 });
      else out.push({ type: "EMPTY_CAN", amount: 1 });
    } else if (roll < 95) {
      const rare = nextInt(100);
      if (rare < 28) out.push({ type: "BATTERY_CELL", amount: 1 });
      else if (rare < 56) out.push({ type: "ALMOND_WATER", amount: 1 });
      else if (rare < 80) out.push({ type: "BANDAGE", amount: 1 });
      else out.push({ type: "OLD_CELL", amount: 1 });
    } else {
      out.push({ type: "VHS_TAPE", amount: 1 });
    }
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

async function saveChunkDelta(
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
    inventory: sanitizeInventory(JSON.parse(user.inventory_json)),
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
        return json({
          ok: true,
          version: SERVER_APP_VERSION,
          seed: env.GLOBAL_SEED ?? "199807",
          globalExitChunkDistance: GLOBAL_EXIT_CHUNK_DISTANCE,
        });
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

      // 5. Leer o actualizar delta de un chunk (clave compuesta level, floor, chunkX, chunkZ)
      if (request.method === "GET" && path === "/chunk/delta") {
        const level = url.searchParams.get("level") ?? "0";
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        const floor = parseInt(url.searchParams.get("floor") ?? "0", 10) || 0;
        const chunkX = parseInt(url.searchParams.get("chunkX") ?? "0", 10);
        const chunkZ = parseInt(url.searchParams.get("chunkZ") ?? "0", 10);
        if (!Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
          return json({ error: "Coordenadas de chunk inválidas" }, 400);
        }
        const delta = await loadChunkDelta(env, level, chunkX, chunkZ, floor);
        let boxesRes: { results?: Array<{ box_id: string; owner_id: string; slots_json: string; version: number }> };
        try {
          boxesRes = await env.DB.prepare(
            `SELECT box_id, owner_id, slots_json, version FROM storage_boxes
             WHERE level = ? AND floor = ? AND chunk_x = ? AND chunk_z = ? AND owner_id = ?`
          )
            .bind(level, floor, chunkX, chunkZ, session.sub)
            .all<{ box_id: string; owner_id: string; slots_json: string; version: number }>();
        } catch {
          boxesRes = await env.DB.prepare(
            `SELECT box_id, owner_id, slots_json, version FROM storage_boxes
             WHERE level = ? AND chunk_x = ? AND chunk_z = ? AND owner_id = ?`
          )
            .bind(level, chunkX, chunkZ, session.sub)
            .all<{ box_id: string; owner_id: string; slots_json: string; version: number }>();
        }

        const storageBoxes = (boxesRes.results ?? []).map((b) => ({
          boxId: b.box_id,
          ownerId: b.owner_id,
          slots: sanitizeSlots(JSON.parse(b.slots_json), STORAGE_CRATE_SLOTS),
          version: b.version,
        }));
        return json({ level, floor, chunkX, chunkZ, delta, storageBoxes });
      }

      if (request.method === "POST" && path === "/chunk/delta") {
        const body = (await request.json().catch(() => ({}))) as {
          level?: string | number;
          floor?: number;
          chunkX?: number;
          chunkZ?: number;
          doorId?: string;
          isOpen?: boolean;
        };
        const level = String(body.level ?? "0");
        const gateErr = checkLevelVersionGate(level, appVersion);
        if (gateErr) return json({ error: gateErr, code: "UPDATE_REQUIRED" }, 426);
        const floor = Math.trunc(Number(body.floor ?? 0) || 0);
        const chunkX = Number(body.chunkX ?? 0);
        const chunkZ = Number(body.chunkZ ?? 0);
        if (!Number.isFinite(chunkX) || !Number.isFinite(chunkZ)) {
          return json({ error: "Coordenadas de chunk inválidas" }, 400);
        }
        const delta = await loadChunkDelta(env, level, chunkX, chunkZ, floor);
        if (typeof body.doorId === "string" && body.doorId.length > 0 && typeof body.isOpen === "boolean") {
          delta.doors[body.doorId] = body.isOpen;
        }
        await saveChunkDelta(env, level, chunkX, chunkZ, delta, Date.now(), floor);
        return json({ ok: true, level, floor, chunkX, chunkZ });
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

  const inv = sanitizeInventory(JSON.parse(user.inventory_json));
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
      nextSlots = insertStackFirst(nextSlots, r.type, r.amount, r.batteryPct, false);
    }
    const nextInv: InventoryState = {
      ...inv,
      slots: nextSlots,
      hasCrowbar: nextSlots.some((s) => s.item?.type === "CROWBAR"),
    };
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

    let nextInv: InventoryState;
    if (recipe.isFlashlightRecharge) {
      const flashIdx = inv.slots.findIndex(
        (s) => s.item?.type === "FLASHLIGHT" && (s.item.batteryPct ?? 100) < 99.9
      );
      if (flashIdx < 0 || itemCount(inv.slots, "BATTERY_CELL") < 1) {
        return json(
          {
            ok: false,
            code: "INSUFFICIENT_RESOURCES",
            message: "Necesitas una Lámpara descargada y 1× Pila / Celda",
            state: formatUserState(user),
          },
          409
        );
      }
      const afterBat = removeAmount(inv.slots, "BATTERY_CELL", 1);
      const target = afterBat[flashIdx].item;
      if (target && target.type === "FLASHLIGHT") {
        target.batteryPct = Math.min(100, (target.batteryPct ?? 0) + 70);
      }
      nextInv = { ...inv, slots: afterBat };
    } else {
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
      const finalSlots = insertStackFirst(afterCost, recipe.output, recipe.outputAmount, undefined, false);
      nextInv = {
        ...inv,
        slots: finalSlots,
        hasCrowbar: finalSlots.some((s) => s.item?.type === "CROWBAR"),
      };
    }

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

    if (structureType === "BASE_CRATE") {
      stmts.push(
        env.DB.prepare(
          `INSERT INTO storage_boxes (box_id, owner_id, level, chunk_x, chunk_z, slots_json, version, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, 1, ?)`
        ).bind(structureId, user.id, level, chunkX, chunkZ, JSON.stringify(emptySlots(STORAGE_CRATE_SLOTS)), now)
      );
    }

    if (structureType === "REFUGE_COT") {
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

    const boxSlots = sanitizeSlots(JSON.parse(box.slots_json), STORAGE_CRATE_SLOTS);
    const tx =
      direction === "TO_BOX"
        ? transferSlot(inv.slots, boxSlots, fromIdx, toIdx)
        : transferSlot(boxSlots, inv.slots, fromIdx, toIdx);

    if (!tx.ok) {
      return json({ ok: false, message: "Transferencia inválida", state: formatUserState(user) }, 400);
    }

    const nextPlayerSlots = direction === "TO_BOX" ? tx.from : tx.to;
    const nextBoxSlots = direction === "TO_BOX" ? tx.to : tx.from;
    const nextInv: InventoryState = {
      ...inv,
      slots: nextPlayerSlots,
      hasCrowbar: nextPlayerSlots.some((s) => s.item?.type === "CROWBAR"),
    };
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

// --- Durable Object: SectorRoom ("level:$level", simulación autoritativa 10 Hz + radio estricta) ---

const PROXIMITY_RADIUS = 24.0;
const PROXIMITY_HYSTERESIS_EXIT = 25.5; // +1.5 m para evitar parpadeo en el borde
const MAX_WS_RAW_LEN = 6144;
const MAX_VOICE_B64_LEN = 1600;
const FLAG_RUNNING = 2;
const FLAG_CROUCHING = 4;
const FLAG_FLASHLIGHT = 16;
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

// Constantes de simulación autoritativa (espejadas con EntityAI.kt / Chunk.kt / BackroomsRenderer.kt)
const CELL_SIZE = 2.5;
const CHUNK_SIZE = 16;
const CHUNK_WORLD_SIZE = CELL_SIZE * CHUNK_SIZE; // 40m
const TICK_INTERVAL_MS = 100; // 10 Hz
const MAX_ACTIVE_FLARES = 32;
const MAX_ACTIVE_CANS = 32;
const MAX_ACTIVE_SMOKE = 36;
const MAX_CHALK_MARKS = 300;
const MAX_NAV_CHUNKS = 160;
const MAX_NOISE_EVENTS = 32;

const NAV_BLOCK_N = 1;
const NAV_BLOCK_S = 2;
const NAV_BLOCK_E = 4;
const NAV_BLOCK_W = 8;
const NAV_SAFE = 16;

// Ordinals espejados con EntityBehavior en EntityAI.kt
const BEH_PATROL = 0;
const BEH_INVESTIGATE = 1;
const BEH_CHASE = 2;
const BEH_SEARCH_LAST_SEEN = 3;
const BEH_BREAK_DOOR = 4;
const BEH_STUNNED = 5;

const DOOR_HIT_INTERVAL_SEC = 1.35;

type RadioBand = "OPEN" | "PRIVATE";

interface PeerMeta {
  userId: string;
  displayName: string;
  levelId: number;
  floor: number;
  x: number;
  y: number;
  z: number;
  yaw: number;
  flags: number;
  hidden: boolean;
  inDark: boolean;
  creative: boolean;
  lastNoiseMs: number;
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

interface ActiveFlare {
  id: string;
  levelId: number;
  x: number;
  y: number;
  z: number;
  vx: number;
  vy: number;
  vz: number;
  lifeLeft: number;
  grounded: boolean;
}

interface ActiveCan {
  id: string;
  levelId: number;
  x: number;
  y: number;
  z: number;
  vx: number;
  vy: number;
  vz: number;
  lifeLeft: number;
  bounced: boolean;
}

interface ActiveSmoke {
  id: string;
  levelId: number;
  x: number;
  y: number;
  z: number;
  radius: number;
  maxRadius: number;
  lifeLeft: number;
  maxLife: number;
}

interface ServerDoor {
  id: string;
  levelId: number;
  floor: number;
  mx: number;
  mz: number;
  open: boolean;
  breakHitsLeft: number;
}

interface ServerNoise {
  x: number;
  z: number;
  radius: number;
  ttl: number;
}

interface GridPt {
  gx: number;
  gz: number;
}

interface ServerEntityState {
  levelId: number;
  floor: number;
  x: number;
  z: number;
  yaw: number;
  speed: number;
  headDeg: number;
  doorBreak: number;
  behavior: number;
  blindedTimer: number;
  l1Kind: number; // -1 si no aplica
  patrolX: number;
  patrolZ: number;
  investigateX: number;
  investigateZ: number;
  hasLastKnown: boolean;
  lastKnownX: number;
  lastKnownZ: number;
  stateTimer: number;
  attackCooldown: number;
  doorHitCooldown: number;
  repathTimer: number;
  stuckTimer: number;
  lastCheckX: number;
  lastCheckZ: number;
  breakResumeBehavior: number;
  targetDoorId: string | null;
  targetUserId: string | null;
  path: GridPt[];
  pathGoalGx: number;
  pathGoalGz: number;
}

const HOWLER_CONFIG = {
  PATROL_SPEED: 1.8,
  INVESTIGATE_SPEED: 3.0,
  CHASE_SPEED: 4.6,
  BLINDED_SPEED: 0.6,
  LOS_LIT_RANGE: 11.0,
  LOS_STEALTH_RANGE: 5.5,
  PATROL_PAUSE_MIN: 1.0,
  PATROL_PAUSE_MAX: 2.0,
  SCAN_DURATION_SEC: 4.0,
  CHASE_HOLD_SEC: 5.0,
  CAN_DISTRACT_RADIUS: 29.0,
  BLIND_DURATION_SEC: 5.0,
  BLIND_RECOVERY_SEC: 1.5,
  EXTINGUISHER_MAX_DIST: 5.5,
  EXTINGUISHER_FRONTAL_DOT: 0.45,
  SAFE_RING_CHUNKS: 4,
  SECTOR_CHUNKS: 4,
  SPAWN_EVAL_INTERVAL_SEC: 50.0,
  SPAWN_PROBABILITY: 0.24,
  DESPAWN_COOLDOWN_SEC: 240.0,
  SPAWN_DIST_MIN: 24.0,
  SPAWN_DIST_MAX: 42.0,
  DESPAWN_DIST: 64.0,
  DESPAWN_TIMEOUT_SEC: 30.0,
  ATTACK_RANGE: 1.55,
  ATTACK_DAMAGE: 55,
  ATTACK_COOLDOWN_SEC: 1.45,
} as const;

const HOWLER_NOISE_SPEC: Record<string, { radius: number; priority: number; minIntervalMs: number }> = {
  stealth: { radius: 2.5, priority: 1, minIntervalMs: 300 },
  walk: { radius: 8.0, priority: 2, minIntervalMs: 240 },
  sprint: { radius: 18.0, priority: 3, minIntervalMs: 200 },
  dismantle: { radius: 22.0, priority: 4, minIntervalMs: 120 },
  empty_can: { radius: 29.0, priority: 5, minIntervalMs: 90 },
};

type HowlerStateName = "PATROL" | "INVESTIGATE_NOISE" | "CHASE" | "BLINDED";

interface ServerHowlerNoise {
  type: string;
  x: number;
  z: number;
  radius: number;
  priority: number;
  ts: number;
}

interface ServerHowlerState {
  id: string;
  kind: "howler";
  sectorKey: string;
  sx: number;
  sz: number;
  levelId: 0;
  floor: 0;
  state: HowlerStateName;
  x: number;
  z: number;
  yaw: number;
  targetX: number;
  targetZ: number;
  patrolX: number;
  patrolZ: number;
  patrolPauseSec: number;
  investigateX: number;
  investigateZ: number;
  investigatePriority: number;
  scanTimerSec: number;
  scanning: boolean;
  chaseNoLosSec: number;
  hasLastKnown: boolean;
  lastKnownX: number;
  lastKnownZ: number;
  targetUserId: string | null;
  blindedUntil: number;
  blindRecoverySec: number;
  erraticYawOffset: number;
  erraticTimerSec: number;
  attackCooldownSec: number;
  farTimerSec: number;
  repathTimerSec: number;
  stuckTimerSec: number;
  lastCheckX: number;
  lastCheckZ: number;
  path: GridPt[];
  pathGoalGx: number;
  pathGoalGz: number;
  lastSentSig: string;
  lastSentMs: number;
}

interface SectorSpawnTracker {
  evalTimerSec: number;
  cooldownSec: number;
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

function worldToCell(v: number): number {
  return Math.floor(v / CELL_SIZE);
}

function worldToChunk(v: number): number {
  return Math.floor(v / CHUNK_WORLD_SIZE);
}

function wrapAngleRad(a: number): number {
  let r = a;
  const twoPi = Math.PI * 2;
  while (r > Math.PI) r -= twoPi;
  while (r < -Math.PI) r += twoPi;
  return r;
}

function rotateToward(current: number, target: number, maxDelta: number): number {
  const diff = wrapAngleRad(target - current);
  if (Math.abs(diff) <= maxDelta) return target;
  return current + (diff > 0 ? maxDelta : -maxDelta);
}

function clampNum(v: unknown, fallback: number, min: number, max: number): number {
  const n = Number(v);
  if (!Number.isFinite(n)) return fallback;
  return Math.min(max, Math.max(min, n));
}

function sanitizeId(raw: unknown, maxLen = 64): string {
  if (typeof raw !== "string") return "";
  return raw.trim().replace(/[^a-zA-Z0-9_.:-]/g, "").slice(0, maxLen);
}

export class SectorRoom {
  private sessions = new Map<WebSocket, PeerMeta>();
  private pairProximityMode = new Map<string, boolean>();
  private roomLevelId = 0;
  private hydrated = false;
  private hydratePromise: Promise<void> | null = null;
  private tickHandle: ReturnType<typeof setInterval> | null = null;
  private lastTickMs = 0;
  private eventSeq = 1;

  // Estado autoritativo del mundo en memoria (+ respaldo D1/storage para tizas y puertas)
  private navChunks = new Map<string, Uint8Array>();
  private doors = new Map<string, ServerDoor>();
  private activeFlares: ActiveFlare[] = [];
  private activeCans: ActiveCan[] = [];
  private activeSmoke: ActiveSmoke[] = [];
  private noiseEvents: ServerNoise[] = [];
  private chalkMarks: ChalkMarkRecord[] = [];
  private worldNotes: WorldNoteRecord[] = [];
  // Nivel 0: Howler (Bacteria) autoritativo por sector 4x4 (máx. 1 por sector; sin alucinaciones en servidor)
  private howlersBySector = new Map<string, ServerHowlerState>();
  private sectorSpawnTrackers = new Map<string, SectorSpawnTracker>();
  private peerHighNoiseMs = new Map<string, number>();
  private peerLastHowlerActive = new WeakMap<WebSocket, boolean>();
  // Nivel 1: Ciclo de energía autoritativo + 4 entidades independientes por piso + trueque por ciclo
  private l1PowerState: L1PowerState = "LIGHT_ON";
  private l1PowerCycleId = 1;
  private l1PowerRemainingSec = 360;
  private l1PowerBroadcastAccum = 0;
  private l1Entities: ServerL1Entity[] = [];
  private l1EntitySeq = 1;
  private l1SpawnEvalAccum = 0;
  private traderStockByOutpost = new Map<string, { cycleId: number; stock: Record<string, number> }>();

  // Nivel 1: entidad legacy de respaldo (compatibilidad clientes anteriores)
  private entity: ServerEntityState = {
    levelId: 0,
    floor: 0,
    x: 32,
    z: -18,
    yaw: 0,
    speed: 0,
    headDeg: 0,
    doorBreak: 0,
    behavior: BEH_PATROL,
    blindedTimer: 0,
    l1Kind: -1,
    patrolX: 24,
    patrolZ: -8,
    investigateX: 24,
    investigateZ: -8,
    hasLastKnown: false,
    lastKnownX: 0,
    lastKnownZ: 0,
    stateTimer: 0,
    attackCooldown: 0,
    doorHitCooldown: 0,
    repathTimer: 0,
    stuckTimer: 0,
    lastCheckX: 32,
    lastCheckZ: -18,
    breakResumeBehavior: BEH_CHASE,
    targetDoorId: null,
    targetUserId: null,
    path: [],
    pathGoalGx: 1e9,
    pathGoalGz: 1e9,
  };

  private radioSalt: string | null = null;
  private radioSaltPromise: Promise<string> | null = null;
  private stats: RadioAuditStats = {
    sentRadioFrames: 0,
    sentProximityFrames: 0,
    droppedFreqMismatch: 0,
    dedupedAsProximity: 0,
  };

  constructor(private state: DurableObjectState, private env: Env) {}

  private sanitizeNoteText(raw: unknown): string {
    if (typeof raw !== "string") return "";
    const stripped = raw
      .replace(/<[^>]*>/g, "")
      .replace(/[\u0000-\u0008\u000B\u000C\u000E-\u001F\u007F]/g, "")
      .replace(/\r\n/g, "\n")
      .replace(/\r/g, "\n");
    const lines = stripped
      .split("\n")
      .map((line) => line.replace(/[ \t]+/g, " ").trim())
      .filter((line) => line.length > 0)
      .slice(0, 4);
    return lines.join("\n").trim().slice(0, 160);
  }

  private pruneExpiredPlayerNotes(nowMs = Date.now()): void {
    const ttlMs = 7 * 24 * 60 * 60 * 1000;
    this.worldNotes = this.worldNotes.filter((n) => n.isLore || nowMs - n.createdAt < ttlMs);
  }

  private async ensureHydrated(levelId: number): Promise<void> {
    if (this.hydrated) return;
    if (this.hydratePromise) return this.hydratePromise;
    this.roomLevelId = levelId;
    this.entity.levelId = levelId;
    this.hydratePromise = (async () => {
      // 1. Restaurar estado de entidad (Nivel 1) o limpiar estados heredados de entidad previa en Nivel 0
      try {
        const savedEnt = await this.state.storage.get<Record<string, unknown>>("entity_snap");
        if (levelId === 0) {
          // Reemplazo obligatorio en Nivel 0: purgar cualquier snapshot heredado de la entidad anterior
          if (savedEnt && savedEnt.kind !== "howler") {
            await this.state.storage.delete("entity_snap");
          }
          this.howlersBySector.clear();
          this.sectorSpawnTrackers.clear();
        } else if (savedEnt && Number.isFinite(Number(savedEnt.x)) && Number.isFinite(Number(savedEnt.z))) {
          this.entity.x = Number(savedEnt.x);
          this.entity.z = Number(savedEnt.z);
          this.entity.yaw = Number(savedEnt.yaw ?? 0);
          this.entity.floor = Number(savedEnt.floor ?? 0);
          this.entity.l1Kind = Number.isFinite(Number(savedEnt.l1Kind)) ? Number(savedEnt.l1Kind) : -1;
        }
      } catch {
        // Continuar con valores por defecto
      }

      // 2. Cargar marcas de tiza y notas persistentes desde D1 chunk_deltas (sin requerir nueva tabla)
      try {
        const rows = await this.env.DB.prepare(
          "SELECT data_json FROM chunk_deltas WHERE level = ? ORDER BY updated_at DESC LIMIT 80"
        )
          .bind(String(levelId))
          .all<{ data_json: string }>();

        const seen = new Set<string>();
        const seenNotes = new Set<string>();
        const loaded: ChalkMarkRecord[] = [];
        const loadedNotes: WorldNoteRecord[] = [];
        const nowMs = Date.now();
        const noteTtlMs = 7 * 24 * 60 * 60 * 1000;
        for (const row of rows.results ?? []) {
          try {
            const parsed = JSON.parse(row.data_json) as Partial<ChunkDeltaData>;
            if (Array.isArray(parsed.chalkMarks)) {
              for (const m of parsed.chalkMarks) {
                if (m && typeof m.id === "string" && m.id.length > 0 && !seen.has(m.id)) {
                  seen.add(m.id);
                  loaded.push({
                    id: m.id,
                    levelId: Number.isFinite(Number(m.levelId)) ? Number(m.levelId) : levelId,
                    floor: Number.isFinite(Number(m.floor)) ? Math.trunc(Number(m.floor)) : 0,
                    x: Number(m.x ?? 0),
                    y: Number(m.y ?? 0.04),
                    z: Number(m.z ?? 0),
                    yaw: Number(m.yaw ?? 0),
                    onWall: Boolean(m.onWall),
                    nx: Number.isFinite(Number(m.nx)) ? Number(m.nx) : 0,
                    ny: Number.isFinite(Number(m.ny)) ? Number(m.ny) : (Boolean(m.onWall) ? 0 : 1),
                    nz: Number.isFinite(Number(m.nz)) ? Number(m.nz) : 0,
                    rotDeg: Number.isFinite(Number(m.rotDeg)) ? Number(m.rotDeg) : 0,
                    stickerId: typeof m.stickerId === "string" && m.stickerId.length <= 24 ? m.stickerId : "arrow",
                    colorId: typeof m.colorId === "string" && m.colorId.length <= 16 ? m.colorId : "white",
                    text: typeof m.text === "string" ? m.text.slice(0, 22) : "",
                    authorId: typeof m.authorId === "string" ? m.authorId : undefined,
                    createdAt: Number.isFinite(Number(m.createdAt)) ? Number(m.createdAt) : nowMs,
                  });
                }
              }
            }
            if (Array.isArray(parsed.worldNotes)) {
              for (const n of parsed.worldNotes) {
                if (!n || typeof n.id !== "string" || n.id.length === 0 || seenNotes.has(n.id)) continue;
                const isLore = Boolean(n.isLore);
                const createdAt = Number.isFinite(Number(n.createdAt)) ? Number(n.createdAt) : nowMs;
                if (!isLore && nowMs - createdAt >= noteTtlMs) continue;
                const text = this.sanitizeNoteText(n.text);
                if (!text) continue;
                seenNotes.add(n.id);
                loadedNotes.push({
                  id: n.id,
                  levelId: Number.isFinite(Number(n.levelId)) ? Number(n.levelId) : levelId,
                  floor: Number.isFinite(Number(n.floor)) ? Math.trunc(Number(n.floor)) : 0,
                  x: Number(n.x ?? 0),
                  y: Number(n.y ?? 0.02),
                  z: Number(n.z ?? 0),
                  nx: Number.isFinite(Number(n.nx)) ? Number(n.nx) : 0,
                  ny: Number.isFinite(Number(n.ny)) ? Number(n.ny) : 1,
                  nz: Number.isFinite(Number(n.nz)) ? Number(n.nz) : 0,
                  rotDeg: Number.isFinite(Number(n.rotDeg)) ? Number(n.rotDeg) : 0,
                  text,
                  authorTag: typeof n.authorTag === "string" ? n.authorTag.slice(0, 20) : "",
                  authorId: typeof n.authorId === "string" ? n.authorId : undefined,
                  isLore,
                  createdAt,
                });
              }
            }
          } catch {
            // Ignorar fila corrupta
          }
        }
        loaded.sort((a, b) => (a.createdAt ?? 0) - (b.createdAt ?? 0));
        this.chalkMarks = loaded.slice(-MAX_CHALK_MARKS);
        loadedNotes.sort((a, b) => a.createdAt - b.createdAt);
        this.worldNotes = loadedNotes.slice(-240);
      } catch {
        // Si D1 no responde temporalmente, seguimos en memoria
      }

      this.hydrated = true;
    })();
    return this.hydratePromise;
  }

  private async persistChalkToD1(mark: ChalkMarkRecord): Promise<void> {
    try {
      const cx = worldToChunk(mark.x);
      const cz = worldToChunk(mark.z);
      const lvlStr = String(mark.levelId);
      const delta = await loadChunkDelta(this.env, lvlStr, cx, cz);
      const list = Array.isArray(delta.chalkMarks) ? delta.chalkMarks : [];
      if (!list.some((m) => m.id === mark.id)) {
        list.push(mark);
        if (list.length > 64) list.shift();
        delta.chalkMarks = list;
        await this.env.DB.prepare(
          `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
           VALUES (?, ?, ?, ?, ?)
           ON CONFLICT(level, chunk_x, chunk_z)
           DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
        )
          .bind(lvlStr, cx, cz, JSON.stringify(delta), Date.now())
          .run();
      }
    } catch {
      // No romper el bucle en tiempo real si D1 falla momentáneamente
    }
  }

  private async persistNoteToD1(note: WorldNoteRecord): Promise<void> {
    try {
      const cx = worldToChunk(note.x);
      const cz = worldToChunk(note.z);
      const lvlStr = String(note.levelId);
      const nowMs = Date.now();
      const ttlMs = 7 * 24 * 60 * 60 * 1000;
      const delta = await loadChunkDelta(this.env, lvlStr, cx, cz);
      const list = (Array.isArray(delta.worldNotes) ? delta.worldNotes : []).filter(
        (n) => n.isLore || nowMs - (n.createdAt ?? nowMs) < ttlMs
      );
      if (!list.some((n) => n.id === note.id)) {
        const chunkPlayerCount = list.filter((n) => !n.isLore && n.floor === note.floor).length;
        if (!note.isLore && chunkPlayerCount >= 8) return;
        list.push(note);
        delta.worldNotes = list;
        await this.env.DB.prepare(
          `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
           VALUES (?, ?, ?, ?, ?)
           ON CONFLICT(level, chunk_x, chunk_z)
           DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
        )
          .bind(lvlStr, cx, cz, JSON.stringify(delta), nowMs)
          .run();
      }
    } catch {
      // No romper el bucle en tiempo real si D1 falla momentáneamente
    }
  }

  private async removeNoteFromD1(note: WorldNoteRecord): Promise<void> {
    try {
      const cx = worldToChunk(note.x);
      const cz = worldToChunk(note.z);
      const lvlStr = String(note.levelId);
      const delta = await loadChunkDelta(this.env, lvlStr, cx, cz);
      const list = Array.isArray(delta.worldNotes) ? delta.worldNotes : [];
      const next = list.filter((n) => n.id !== note.id);
      if (next.length !== list.length) {
        delta.worldNotes = next;
        await this.env.DB.prepare(
          `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
           VALUES (?, ?, ?, ?, ?)
           ON CONFLICT(level, chunk_x, chunk_z)
           DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
        )
          .bind(lvlStr, cx, cz, JSON.stringify(delta), Date.now())
          .run();
      }
    } catch {
      // Ignorar fallo transitorio de D1
    }
  }

  private async persistDoorToD1(levelId: number, x: number, z: number, doorId: string, isOpen: boolean): Promise<void> {
    try {
      const cx = worldToChunk(x);
      const cz = worldToChunk(z);
      const lvlStr = String(levelId);
      const delta = await loadChunkDelta(this.env, lvlStr, cx, cz);
      delta.doors[doorId] = isOpen;
      await this.env.DB.prepare(
        `INSERT INTO chunk_deltas (level, chunk_x, chunk_z, data_json, updated_at)
         VALUES (?, ?, ?, ?, ?)
         ON CONFLICT(level, chunk_x, chunk_z)
         DO UPDATE SET data_json = excluded.data_json, updated_at = excluded.updated_at`
      )
        .bind(lvlStr, cx, cz, JSON.stringify(delta), Date.now())
        .run();
    } catch {
      // Ignorar fallo transitorio de D1
    }
  }

  private startTickLoop() {
    if (this.tickHandle !== null) return;
    this.lastTickMs = Date.now();
    this.tickHandle = setInterval(() => {
      if (this.sessions.size === 0) {
        this.stopTickLoop();
        return;
      }
      const now = Date.now();
      const dt = Math.min(0.2, Math.max(0.02, (now - this.lastTickMs) / 1000));
      this.lastTickMs = now;
      this.stepSimulation(dt);
    }, TICK_INTERVAL_MS);
  }

  private stopTickLoop() {
    if (this.tickHandle !== null) {
      clearInterval(this.tickHandle);
      this.tickHandle = null;
    }
    if (this.roomLevelId === 0) {
      // Nivel 0 no persiste entidad heredada ni alucinaciones; limpia snapshot si quedó obsoleto
      this.state.waitUntil(
        this.state.storage
          .put("entity_snap", { kind: "howler", updatedAt: Date.now() })
          .catch(() => {})
      );
      return;
    }
    this.state.waitUntil(
      this.state.storage
        .put("entity_snap", {
          x: this.entity.x,
          z: this.entity.z,
          yaw: this.entity.yaw,
          floor: this.entity.floor,
          l1Kind: this.entity.l1Kind,
        })
        .catch(() => {})
    );
  }

  private formatEntityPayload() {
    return {
      type: "entity_state",
      serverAuth: true,
      levelId: this.entity.levelId,
      floor: this.entity.floor,
      x: Math.round(this.entity.x * 1000) / 1000,
      z: Math.round(this.entity.z * 1000) / 1000,
      yaw: Math.round(this.entity.yaw * 1000) / 1000,
      speed: Math.round(this.entity.speed * 100) / 100,
      headDeg: Math.round(this.entity.headDeg * 10) / 10,
      doorBreak: Math.round(this.entity.doorBreak * 100) / 100,
      behavior: this.entity.behavior,
      blinded: this.entity.blindedTimer > 0,
      l1Kind: this.entity.l1Kind,
    };
  }

  private navKey(levelId: number, floor: number, cx: number, cz: number): string {
    return `${levelId}:${floor}:${cx}:${cz}`;
  }

  private getCellMask(levelId: number, floor: number, gx: number, gz: number): number | null {
    const cx = Math.floor(gx / CHUNK_SIZE);
    const cz = Math.floor(gz / CHUNK_SIZE);
    const grid = this.navChunks.get(this.navKey(levelId, floor, cx, cz));
    if (!grid) return null;
    const lx = gx - cx * CHUNK_SIZE;
    const lz = gz - cz * CHUNK_SIZE;
    if (lx < 0 || lx >= CHUNK_SIZE || lz < 0 || lz >= CHUNK_SIZE) return null;
    return grid[lz * CHUNK_SIZE + lx];
  }

  private isSafeCellFor(levelId: number, floor: number, x: number, z: number): boolean {
    const mask = this.getCellMask(levelId, floor, worldToCell(x), worldToCell(z));
    return mask !== null && (mask & NAV_SAFE) !== 0;
  }

  private isSafeCell(x: number, z: number): boolean {
    return this.isSafeCellFor(this.entity.levelId, this.entity.floor, x, z);
  }

  private isEdgeBlockedByWallFor(levelId: number, floor: number, gx: number, gz: number, dx: number, dz: number): boolean {
    const mA = this.getCellMask(levelId, floor, gx, gz);
    const mB = this.getCellMask(levelId, floor, gx + dx, gz + dz);
    if (mA === null || mB === null) return false; // sin navGrid aún: no trabar permanentemente
    if (dz === -1) return (mA & NAV_BLOCK_N) !== 0 || (mB & NAV_BLOCK_S) !== 0;
    if (dz === 1) return (mA & NAV_BLOCK_S) !== 0 || (mB & NAV_BLOCK_N) !== 0;
    if (dx === 1) return (mA & NAV_BLOCK_E) !== 0 || (mB & NAV_BLOCK_W) !== 0;
    if (dx === -1) return (mA & NAV_BLOCK_W) !== 0 || (mB & NAV_BLOCK_E) !== 0;
    return false;
  }

  private isEdgeBlockedByWall(gx: number, gz: number, dx: number, dz: number): boolean {
    return this.isEdgeBlockedByWallFor(this.entity.levelId, this.entity.floor, gx, gz, dx, dz);
  }

  private getClosedDoorAtMidFor(levelId: number, floor: number, mx: number, mz: number, maxDist = 1.08): ServerDoor | null {
    const rSq = maxDist * maxDist;
    let best: ServerDoor | null = null;
    let bestDSq = rSq;
    for (const d of this.doors.values()) {
      if (d.open || d.levelId !== levelId || d.floor !== floor) continue;
      const dx = d.mx - mx;
      const dz = d.mz - mz;
      const dSq = dx * dx + dz * dz;
      if (dSq < bestDSq) {
        bestDSq = dSq;
        best = d;
      }
    }
    return best;
  }

  private getClosedDoorAtMid(mx: number, mz: number, maxDist = 1.08): ServerDoor | null {
    return this.getClosedDoorAtMidFor(this.entity.levelId, this.entity.floor, mx, mz, maxDist);
  }

  private hasGridLineOfSightFor(levelId: number, floor: number, ax: number, az: number, bx: number, bz: number): boolean {
    const dist = Math.hypot(bx - ax, bz - az);
    const steps = Math.max(1, Math.ceil(dist / 0.65));
    let prevGx = worldToCell(ax);
    let prevGz = worldToCell(az);
    for (let i = 1; i <= steps; i++) {
      const t = i / steps;
      const sx = ax + (bx - ax) * t;
      const sz = az + (bz - az) * t;
      const gx = worldToCell(sx);
      const gz = worldToCell(sz);
      if (gx !== prevGx || gz !== prevGz) {
        const ddx = gx - prevGx;
        const ddz = gz - prevGz;
        if (Math.abs(ddx) + Math.abs(ddz) === 1) {
          if (this.isEdgeBlockedByWallFor(levelId, floor, prevGx, prevGz, ddx, ddz)) return false;
          const midX = ((prevGx + gx + 1) * 0.5) * CELL_SIZE;
          const midZ = ((prevGz + gz + 1) * 0.5) * CELL_SIZE;
          if (this.getClosedDoorAtMidFor(levelId, floor, midX, midZ, 1.05)) return false;
        } else {
          // Paso diagonal: comprobar ambos caminos cardinales
          const b1 =
            this.isEdgeBlockedByWallFor(levelId, floor, prevGx, prevGz, ddx, 0) ||
            this.isEdgeBlockedByWallFor(levelId, floor, prevGx + ddx, prevGz, 0, ddz);
          const b2 =
            this.isEdgeBlockedByWallFor(levelId, floor, prevGx, prevGz, 0, ddz) ||
            this.isEdgeBlockedByWallFor(levelId, floor, prevGx, prevGz + ddz, ddx, 0);
          if (b1 && b2) return false;
        }
        prevGx = gx;
        prevGz = gz;
      }
    }
    return true;
  }

  private hasGridLineOfSight(ax: number, az: number, bx: number, bz: number): boolean {
    return this.hasGridLineOfSightFor(this.entity.levelId, this.entity.floor, ax, az, bx, bz);
  }

  private canPointMoveToFor(levelId: number, floor: number, fromX: number, fromZ: number, nx: number, nz: number): boolean {
    const curGx = worldToCell(fromX);
    const curGz = worldToCell(fromZ);
    const nextGx = worldToCell(nx);
    const nextGz = worldToCell(nz);
    if (curGx === nextGx && curGz === nextGz) return true;
    const dx = nextGx - curGx;
    const dz = nextGz - curGz;
    if (Math.abs(dx) === 1 && Math.abs(dz) === 0) {
      if (this.isEdgeBlockedByWallFor(levelId, floor, curGx, curGz, dx, 0)) return false;
      const midX = ((curGx + nextGx + 1) * 0.5) * CELL_SIZE;
      const midZ = (curGz + 0.5) * CELL_SIZE;
      if (this.getClosedDoorAtMidFor(levelId, floor, midX, midZ, 1.05)) return false;
    } else if (Math.abs(dx) === 0 && Math.abs(dz) === 1) {
      if (this.isEdgeBlockedByWallFor(levelId, floor, curGx, curGz, 0, dz)) return false;
      const midX = (curGx + 0.5) * CELL_SIZE;
      const midZ = ((curGz + nextGz + 1) * 0.5) * CELL_SIZE;
      if (this.getClosedDoorAtMidFor(levelId, floor, midX, midZ, 1.05)) return false;
    } else if (Math.abs(dx) === 1 && Math.abs(dz) === 1) {
      if (
        this.isEdgeBlockedByWallFor(levelId, floor, curGx, curGz, dx, 0) ||
        this.isEdgeBlockedByWallFor(levelId, floor, curGx, curGz, 0, dz)
      ) {
        return false;
      }
    }
    return true;
  }

  private canEntityMoveTo(nx: number, nz: number): boolean {
    return this.canPointMoveToFor(this.entity.levelId, this.entity.floor, this.entity.x, this.entity.z, nx, nz);
  }

  private emitNoise(x: number, z: number, radius: number) {
    if (this.noiseEvents.length >= MAX_NOISE_EVENTS) this.noiseEvents.shift();
    this.noiseEvents.push({ x, z, radius: Math.min(30, Math.max(1, radius)), ttl: 1.0 });
  }

  private blindEntity(durationSec: number) {
    const dur = Math.min(8, Math.max(0.5, durationSec));
    this.entity.blindedTimer = Math.max(this.entity.blindedTimer, dur);
    this.entity.behavior = BEH_STUNNED;
    this.entity.targetDoorId = null;
    this.entity.doorBreak = 0;
    this.entity.path = [];
    this.entity.stateTimer = 0;
  }

  private resetEntityAround(px: number, pz: number) {
    for (let i = 0; i < 8; i++) {
      const ang = Math.random() * Math.PI * 2;
      const dist = 24 + Math.random() * 12;
      const cx = px + Math.cos(ang) * dist;
      const cz = pz + Math.sin(ang) * dist;
      if (!this.isSafeCell(cx, cz)) {
        this.entity.x = cx;
        this.entity.z = cz;
        break;
      }
    }
    this.entity.behavior = BEH_PATROL;
    this.entity.blindedTimer = 0;
    this.entity.hasLastKnown = false;
    this.entity.path = [];
    this.entity.stateTimer = 0;
    this.entity.attackCooldown = 1.5;
    this.entity.doorHitCooldown = 0;
    this.entity.doorBreak = 0;
    this.entity.targetDoorId = null;
    this.entity.targetUserId = null;
    this.entity.speed = 0;
    this.entity.lastCheckX = this.entity.x;
    this.entity.lastCheckZ = this.entity.z;
    this.pickNewPatrolPoint(px, pz);
  }

  private pickNewPatrolPoint(px: number, pz: number) {
    for (let i = 0; i < 8; i++) {
      const ang = Math.random() * Math.PI * 2;
      const dist = 10 + Math.random() * 18;
      const cx = px + Math.cos(ang) * dist;
      const cz = pz + Math.sin(ang) * dist;
      if (!this.isSafeCell(cx, cz)) {
        this.entity.patrolX = cx;
        this.entity.patrolZ = cz;
        return;
      }
    }
    const ang = Math.random() * Math.PI * 2;
    this.entity.patrolX = px + Math.cos(ang) * 16;
    this.entity.patrolZ = pz + Math.sin(ang) * 16;
  }

  private computeAStarPath(startGx: number, startGz: number, goalGx: number, goalGz: number, allowDoors: boolean, allowSafe: boolean) {
    const e = this.entity;
    e.path = [];
    if (startGx === goalGx && startGz === goalGz) return;

    const key = (gx: number, gz: number) => `${gx},${gz}`;
    const h = (gx: number, gz: number) => Math.abs(goalGx - gx) + Math.abs(goalGz - gz);

    const open: Array<{ gx: number; gz: number; g: number; f: number }> = [
      { gx: startGx, gz: startGz, g: 0, f: h(startGx, startGz) },
    ];
    const gScore = new Map<string, number>([[key(startGx, startGz), 0]]);
    const cameFrom = new Map<string, GridPt>();
    const closed = new Set<string>();

    let bestNode: GridPt = { gx: startGx, gz: startGz };
    let bestH = h(startGx, startGz);
    let expansions = 0;
    const maxExpansions = 180;
    const maxRadius = 14;
    const dirs = [
      [0, -1],
      [0, 1],
      [1, 0],
      [-1, 0],
    ];

    while (open.length > 0 && expansions < maxExpansions) {
      let bestIdx = 0;
      for (let i = 1; i < open.length; i++) {
        if (open[i].f < open[bestIdx].f) bestIdx = i;
      }
      const cur = open.splice(bestIdx, 1)[0];
      const ck = key(cur.gx, cur.gz);
      if (closed.has(ck)) continue;
      closed.add(ck);
      expansions++;

      const hCur = h(cur.gx, cur.gz);
      if (hCur < bestH) {
        bestH = hCur;
        bestNode = { gx: cur.gx, gz: cur.gz };
      }
      if (cur.gx === goalGx && cur.gz === goalGz) {
        bestNode = { gx: cur.gx, gz: cur.gz };
        break;
      }

      // Solo expandir vecinos cuando tengamos navGrid (o hasta radio corto)
      for (const [dx, dz] of dirs) {
        const ngx = cur.gx + dx;
        const ngz = cur.gz + dz;
        if (Math.abs(ngx - startGx) > maxRadius || Math.abs(ngz - startGz) > maxRadius) continue;
        const nk = key(ngx, ngz);
        if (closed.has(nk)) continue;

        if (this.isEdgeBlockedByWall(cur.gx, cur.gz, dx, dz)) continue;

        let stepCost = 1.0;
        const bx = (ngx + 0.5) * CELL_SIZE;
        const bz = (ngz + 0.5) * CELL_SIZE;
        if (this.isSafeCell(bx, bz)) {
          stepCost += allowSafe ? 10 : 48;
        }
        const midX = ((cur.gx + ngx + 1) * 0.5) * CELL_SIZE;
        const midZ = ((cur.gz + ngz + 1) * 0.5) * CELL_SIZE;
        if (this.getClosedDoorAtMid(midX, midZ, 1.05)) {
          stepCost += allowDoors ? 3.8 : 18;
        }

        const tentativeG = cur.g + stepCost;
        const prevG = gScore.get(nk);
        if (prevG === undefined || tentativeG < prevG) {
          gScore.set(nk, tentativeG);
          cameFrom.set(nk, { gx: cur.gx, gz: cur.gz });
          open.push({ gx: ngx, gz: ngz, g: tentativeG, f: tentativeG + h(ngx, ngz) });
        }
      }
    }

    const rev: GridPt[] = [];
    let trace: GridPt = bestNode;
    let guard = 0;
    while ((trace.gx !== startGx || trace.gz !== startGz) && guard < 100) {
      rev.push(trace);
      const prev = cameFrom.get(key(trace.gx, trace.gz));
      if (!prev) break;
      trace = prev;
      guard++;
    }
    e.path = rev.reverse();
  }

  private stepSimulation(dt: number) {
    // 1. Bengalas activas
    for (let i = this.activeFlares.length - 1; i >= 0; i--) {
      const fl = this.activeFlares[i];
      fl.lifeLeft -= dt;
      if (!fl.grounded) {
        fl.vy += -11.5 * dt;
        const nx = fl.x + fl.vx * dt;
        const nz = fl.z + fl.vz * dt;
        const ny = fl.y + fl.vy * dt;
        const cgx = worldToCell(fl.x);
        const cgz = worldToCell(fl.z);
        const ngx = worldToCell(nx);
        const ngz = worldToCell(nz);
        if ((ngx !== cgx || ngz !== cgz) && this.isEdgeBlockedByWall(cgx, cgz, ngx - cgx, ngz - cgz)) {
          fl.vx *= -0.3;
          fl.vz *= -0.3;
        } else {
          fl.x = nx;
          fl.z = nz;
        }
        if (ny <= 0.08) {
          fl.y = 0.08;
          fl.vx = 0;
          fl.vy = 0;
          fl.vz = 0;
          fl.grounded = true;
        } else {
          fl.y = ny;
        }
      }
      if (fl.lifeLeft <= 0) this.activeFlares.splice(i, 1);
    }

    // 2. Latas lanzadas (emiten ruido autoritativo al caer)
    for (let i = this.activeCans.length - 1; i >= 0; i--) {
      const c = this.activeCans[i];
      c.lifeLeft -= dt;
      if (!c.bounced) {
        c.vy += -12.0 * dt;
        const nx = c.x + c.vx * dt;
        const nz = c.z + c.vz * dt;
        const ny = c.y + c.vy * dt;
        const cgx = worldToCell(c.x);
        const cgz = worldToCell(c.z);
        const ngx = worldToCell(nx);
        const ngz = worldToCell(nz);
        const hitWall = (ngx !== cgx || ngz !== cgz) && this.isEdgeBlockedByWall(cgx, cgz, ngx - cgx, ngz - cgz);
        if (hitWall || ny <= 0.08) {
          c.bounced = true;
          c.y = Math.max(0.08, ny);
          c.vx = 0;
          c.vy = 0;
          c.vz = 0;
          if (this.roomLevelId === 0) {
            this.applyNoiseToHowlers({
              type: "empty_can",
              x: c.x,
              z: c.z,
              radius: HOWLER_CONFIG.CAN_DISTRACT_RADIUS,
              priority: 5,
              ts: Date.now(),
            });
          } else {
            this.emitNoise(c.x, c.z, 26);
          }
        } else {
          c.x = nx;
          c.y = ny;
          c.z = nz;
        }
      }
      if (c.lifeLeft <= 0) this.activeCans.splice(i, 1);
    }

    // 3. Nubes de humo de extintor
    for (let i = this.activeSmoke.length - 1; i >= 0; i--) {
      const s = this.activeSmoke[i];
      s.lifeLeft -= dt;
      s.radius = Math.min(s.maxRadius, s.radius + dt * 1.4);
      if (this.roomLevelId === 0) {
        const nowMs = Date.now();
        for (const h of this.howlersBySector.values()) {
          if (nowMs < h.blindedUntil) continue;
          if (Math.hypot(h.x - s.x, h.z - s.z) < s.radius + 0.55) {
            this.blindHowlerState(h, HOWLER_CONFIG.BLIND_DURATION_SEC);
            this.broadcast({ type: "entity_event", kind: "blinded", levelId: 0, durationSec: HOWLER_CONFIG.BLIND_DURATION_SEC });
          }
        }
      } else if (Math.hypot(this.entity.x - s.x, this.entity.z - s.z) < s.radius + 0.6) {
        this.blindEntity(2.0);
      }
      if (s.lifeLeft <= 0) this.activeSmoke.splice(i, 1);
    }

    // 4 & 5. Simulación autoritativa: Nivel 0 usa exclusivamente Howler por sector 4x4; Nivel 1 usa ciclo de apagón + 4 especies
    if (this.roomLevelId === 0) {
      this.noiseEvents.length = 0;
      this.tickServerHowlers(dt);
      return;
    }

    if (this.roomLevelId === 1) {
      this.tickLevel1PowerCycle(dt);
      this.tickLevel1Entities(dt);
      this.noiseEvents.length = 0;
      return;
    }

    // Ruidos → entidad autoritativa (otros niveles)
    for (let i = this.noiseEvents.length - 1; i >= 0; i--) {
      const nv = this.noiseEvents[i];
      const e = this.entity;
      if (e.behavior !== BEH_STUNNED && e.blindedTimer <= 0 && e.behavior !== BEH_CHASE) {
        if (Math.hypot(nv.x - e.x, nv.z - e.z) <= nv.radius) {
          e.investigateX = nv.x;
          e.investigateZ = nv.z;
          e.hasLastKnown = true;
          e.lastKnownX = nv.x;
          e.lastKnownZ = nv.z;
          if (e.behavior !== BEH_BREAK_DOOR) {
            e.behavior = BEH_INVESTIGATE;
            e.stateTimer = 0;
          } else {
            e.breakResumeBehavior = BEH_INVESTIGATE;
          }
          e.repathTimer = 0;
        }
      }
      nv.ttl -= dt;
      if (nv.ttl <= 0) this.noiseEvents.splice(i, 1);
    }

    // Simulación autoritativa de la entidad (otros niveles)
    this.tickServerEntity(dt);
    this.broadcast(this.formatEntityPayload());
  }

  private rollL1PowerDuration(state: L1PowerState): number {
    if (state === "LIGHT_ON") return 300 + Math.random() * 180; // 5-8 min
    if (state === "FLICKER") return 40 + Math.random() * 20; // 40-60 s
    return 120 + Math.random() * 90; // 2-3.5 min
  }

  private tickLevel1PowerCycle(dt: number) {
    this.l1PowerRemainingSec -= dt;
    this.l1PowerBroadcastAccum += dt;
    if (this.l1PowerRemainingSec <= 0) {
      const prev = this.l1PowerState;
      this.l1PowerState = prev === "LIGHT_ON" ? "FLICKER" : prev === "FLICKER" ? "BLACKOUT" : "LIGHT_ON";
      this.l1PowerRemainingSec = this.rollL1PowerDuration(this.l1PowerState);
      if (prev === "BLACKOUT" && this.l1PowerState === "LIGHT_ON") {
        this.l1PowerCycleId += 1;
        this.traderStockByOutpost.clear();
      }
      this.l1PowerBroadcastAccum = 0;
      this.broadcast({
        type: "power_cycle",
        state: this.l1PowerState,
        cycleId: this.l1PowerCycleId,
        remainingSec: Math.round(this.l1PowerRemainingSec),
      });
    } else if (this.l1PowerBroadcastAccum >= 10) {
      this.l1PowerBroadcastAccum = 0;
      this.broadcast({
        type: "power_cycle",
        state: this.l1PowerState,
        cycleId: this.l1PowerCycleId,
        remainingSec: Math.round(this.l1PowerRemainingSec),
      });
    }
  }

  private pickL1SpeciesByPower(): L1Species {
    const r = Math.random();
    if (this.l1PowerState === "LIGHT_ON") {
      return r < 0.45 ? "FACELING" : r < 0.75 ? "SKIN_STEALER" : r < 0.90 ? "HOUND" : "SMILER";
    }
    if (this.l1PowerState === "FLICKER") {
      return r < 0.15 ? "FACELING" : r < 0.50 ? "SKIN_STEALER" : r < 0.75 ? "HOUND" : "SMILER";
    }
    return r < 0.05 ? "FACELING" : r < 0.20 ? "SKIN_STEALER" : r < 0.55 ? "HOUND" : "SMILER";
  }

  private floorCapL1(floor: number): number {
    if (floor >= 1) return 2;
    if (floor <= -1) return 4;
    return 3;
  }

  private tickLevel1Entities(dt: number) {
    const nowMs = Date.now();
    const peers = Array.from(this.sessions.values()).filter(
      (p) => p.levelId === 1 && p.lastPose !== undefined && !p.creative
    );

    // Evaluar spawns por piso respetando caps (+1:2, 0:3, -1:4) y anillo seguro inicial (<2 chunks en piso 0)
    this.l1SpawnEvalAccum += dt;
    if (this.l1SpawnEvalAccum >= 12 && peers.length > 0) {
      this.l1SpawnEvalAccum = 0;
      const floorsActive = new Set(peers.map((p) => p.floor));
      for (const flr of floorsActive) {
        const cap = this.floorCapL1(flr);
        const onFloor = this.l1Entities.filter((e) => e.floor === flr);
        if (onFloor.length >= cap) continue;
        const floorPeers = peers.filter((p) => p.floor === flr);
        const anchor = floorPeers[Math.floor(Math.random() * floorPeers.length)];
        if (!anchor) continue;
        const angle = Math.random() * Math.PI * 2;
        const dist = 18 + Math.random() * 14;
        const sx = anchor.x + Math.cos(angle) * dist;
        const sz = anchor.z + Math.sin(angle) * dist;
        // Respetar anillo seguro de llegada (<2 chunks en piso 0) y zonas SAFE (lámparas / puestos de comerciante)
        if (flr === 0 && Math.hypot(worldToChunk(sx), worldToChunk(sz)) < 2) continue;
        if (this.isSafeCellFor(1, flr, sx, sz)) continue;
        const kind = this.pickL1SpeciesByPower();
        const defState =
          kind === "FACELING" ? "PASSIVE" : kind === "SKIN_STEALER" ? "STALK" : kind === "HOUND" ? "PATROL" : "LURK_DARK";
        this.l1Entities.push({
          id: `l1_${kind.toLowerCase()}_${this.l1EntitySeq++}`,
          kind,
          floor: flr,
          x: sx,
          z: sz,
          yaw: Math.random() * Math.PI * 2,
          state: defState,
          speed: 0,
          targetX: sx,
          targetZ: sz,
          stateTimer: 0,
          attackCooldown: 1.0,
          blindedUntilMs: 0,
          stunnedUntilMs: 0,
          noLosTimer: 0,
          doorBreak: 0,
        });
      }
    }

    // Reacción a nubes de extintor en Nivel 1
    for (const s of this.activeSmoke) {
      for (const e of this.l1Entities) {
        if (Math.hypot(e.x - s.x, e.z - s.z) < s.radius + 0.75) {
          e.blindedUntilMs = Math.max(e.blindedUntilMs, nowMs + 4500);
          e.state = e.kind === "HOUND" ? "STUNNED" : e.kind === "SMILER" ? "RETREAT_LIGHT" : "PATROL";
        }
      }
    }

    // Ruidos → Hound / Skin-Stealer
    for (const nv of this.noiseEvents) {
      for (const e of this.l1Entities) {
        if (e.kind === "FACELING" || e.kind === "SMILER") continue;
        if (nowMs < e.blindedUntilMs || nowMs < e.stunnedUntilMs) continue;
        const d = Math.hypot(nv.x - e.x, nv.z - e.z);
        if (d <= nv.radius) {
          e.targetX = nv.x;
          e.targetZ = nv.z;
          if (e.kind === "HOUND" && e.state !== "CHARGE") e.state = "INVESTIGATE_NOISE";
          if (e.kind === "SKIN_STEALER" && e.state !== "CHASE") e.state = "STALK";
        }
      }
    }

    // Avanzar cada entidad de Nivel 1
    for (let i = this.l1Entities.length - 1; i >= 0; i--) {
      const e = this.l1Entities[i];
      e.stateTimer += dt;
      if (e.attackCooldown > 0) e.attackCooldown = Math.max(0, e.attackCooldown - dt);

      const floorPeers = peers.filter((p) => p.floor === e.floor && !p.hidden && !this.isSafeCellFor(1, e.floor, p.x, p.z));
      let nearest: PeerMeta | null = null;
      let nearestDist = Infinity;
      for (const p of floorPeers) {
        const d = Math.hypot(p.x - e.x, p.z - e.z);
        if (d < nearestDist) {
          nearestDist = d;
          nearest = p;
        }
      }

      if (!nearest || nearestDist > 64) {
        if (e.stateTimer > 45) {
          this.l1Entities.splice(i, 1);
        }
        continue;
      }

      if (nowMs < e.blindedUntilMs || nowMs < e.stunnedUntilMs) {
        e.speed = 0.4;
        continue;
      }

      const hasLos = nearestDist <= 17 && this.hasGridLineOfSightFor(1, e.floor, e.x, e.z, nearest.x, nearest.z);
      const flashOn = (nearest.flags & 1) !== 0;

      let moveSpeed = 1.6;
      if (e.kind === "FACELING") {
        if (nearestDist < 2.2) {
          e.state = "DEFENSIVE_CHASE";
          e.targetX = nearest.x;
          e.targetZ = nearest.z;
          moveSpeed = 3.2;
        } else if (nearestDist < 9.5 && hasLos) {
          e.state = "STARE";
          moveSpeed = 0;
        } else {
          e.state = "PASSIVE";
          moveSpeed = 1.4;
        }
      } else if (e.kind === "SKIN_STEALER") {
        if (hasLos && nearestDist < 12.5) {
          e.state = "CHASE";
          e.targetX = nearest.x;
          e.targetZ = nearest.z;
          moveSpeed = 3.6;
        } else if (nearestDist < 18) {
          e.state = "STALK";
          e.targetX = nearest.x;
          e.targetZ = nearest.z;
          moveSpeed = 2.1;
        } else {
          e.state = "IMITATE";
          moveSpeed = 1.7;
        }
      } else if (e.kind === "HOUND") {
        if (hasLos && nearestDist < 14) {
          if (flashOn && nearestDist < 6.5) {
            e.stunnedUntilMs = nowMs + 2800;
            e.state = "STUNNED";
            moveSpeed = 0;
          } else {
            e.state = "CHARGE";
            e.targetX = nearest.x;
            e.targetZ = nearest.z;
            moveSpeed = 4.6;
          }
        } else if (e.state === "INVESTIGATE_NOISE") {
          moveSpeed = 3.1;
        } else {
          e.state = "PATROL";
          moveSpeed = 2.0;
        }
      } else {
        // SMILER
        const darkEnv = this.l1PowerState === "BLACKOUT" || nearest.inDark;
        if (!darkEnv && !hasLos) {
          e.state = "LURK_DARK";
          moveSpeed = 0;
        } else if (hasLos && nearestDist < 12 && (darkEnv || flashOn)) {
          e.state = "LUNGE";
          e.targetX = nearest.x;
          e.targetZ = nearest.z;
          moveSpeed = 4.1;
        } else {
          e.state = "TRACK_LIGHT";
          e.targetX = nearest.x;
          e.targetZ = nearest.z;
          moveSpeed = 2.4;
        }
      }

      const dx = e.targetX - e.x;
      const dz = e.targetZ - e.z;
      const distGoal = Math.hypot(dx, dz);
      if (moveSpeed > 0.05 && distGoal > 0.35) {
        const nx = e.x + (dx / distGoal) * moveSpeed * dt;
        const nz = e.z + (dz / distGoal) * moveSpeed * dt;
        if (!this.isSafeCellFor(1, e.floor, nx, nz)) {
          e.x = nx;
          e.z = nz;
        }
        e.yaw = Math.atan2(dx, -dz);
        e.speed = moveSpeed;
      } else {
        e.speed = 0;
        if (distGoal <= 0.6) {
          const ang = Math.random() * Math.PI * 2;
          e.targetX = e.x + Math.cos(ang) * 7.5;
          e.targetZ = e.z + Math.sin(ang) * 7.5;
        }
      }

      // Contacto / daño autoritativo
      const hitDist = Math.hypot(nearest.x - e.x, nearest.z - e.z);
      if (hitDist < 1.35 && e.attackCooldown <= 0 && e.state !== "PASSIVE" && e.state !== "STARE") {
        e.attackCooldown = 1.65;
        const damage = e.kind === "FACELING" ? 18 : e.kind === "HOUND" ? 30 : e.kind === "SMILER" ? 32 : 34;
        const sanityDrain = e.kind === "SMILER" ? 16 : 8;
        this.broadcast({
          type: "l1_hit",
          targetUserId: nearest.userId,
          kind: e.kind,
          damage,
          sanityDrain,
          x: e.x,
          z: e.z,
        });
      }
    }

    this.broadcast({
      type: "l1_entities",
      entities: this.formatL1EntitiesPayload(),
    });
  }

  private formatL1EntitiesPayload() {
    return this.l1Entities.map((e) => ({
      id: e.id,
      kind: e.kind,
      floor: e.floor,
      x: Math.round(e.x * 100) / 100,
      z: Math.round(e.z * 100) / 100,
      yaw: Math.round(e.yaw * 100) / 100,
      state: e.state,
      speed: Math.round(e.speed * 100) / 100,
      blindedUntilMs: e.blindedUntilMs,
      stunnedUntilMs: e.stunnedUntilMs,
      doorBreak: Math.round(e.doorBreak * 100) / 100,
    }));
  }

  private getOrInitOutpostStock(outpostKey: string): Record<string, number> {
    const existing = this.traderStockByOutpost.get(outpostKey);
    if (existing && existing.cycleId === this.l1PowerCycleId) {
      return existing.stock;
    }
    const fresh: Record<string, number> = {};
    for (const [id, def] of Object.entries(LEVEL1_TRADE_OFFERS)) {
      fresh[id] = def.stockPerCycle;
    }
    this.traderStockByOutpost.set(outpostKey, { cycleId: this.l1PowerCycleId, stock: fresh });
    return fresh;
  }

  private async handleTradeRequest(ws: WebSocket, meta: PeerMeta, msg: Record<string, unknown>) {
    const outpostKey = sanitizeId(msg.outpostKey, 80);
    const offerId = sanitizeId(msg.offerId, 48);
    const offer = LEVEL1_TRADE_OFFERS[offerId];
    if (!outpostKey || !offer) {
      ws.send(JSON.stringify({ type: "trade_result", outpostKey, offerId, ok: false, message: "Oferta inválida", remainingStock: 0, cycleId: this.l1PowerCycleId }));
      return;
    }
    const stock = this.getOrInitOutpostStock(outpostKey);
    const rem = stock[offerId] ?? 0;
    if (rem <= 0) {
      ws.send(JSON.stringify({
        type: "trade_result",
        outpostKey,
        offerId,
        ok: false,
        message: "Sin stock hasta el próximo ciclo de apagón",
        remainingStock: 0,
        cycleId: this.l1PowerCycleId,
        stock,
      }));
      return;
    }

    // Validar y aplicar el intercambio en D1 si existe registro del usuario
    try {
      const user = await getUserRow(this.env, meta.userId);
      if (user) {
        const inv = sanitizeInventory(JSON.parse(user.inventory_json));
        if (!canAfford(inv.slots, offer.inputs)) {
          ws.send(JSON.stringify({
            type: "trade_result",
            outpostKey,
            offerId,
            ok: false,
            message: "Materiales insuficientes en servidor",
            remainingStock: rem,
            cycleId: this.l1PowerCycleId,
            stock,
          }));
          return;
        }
        let nextSlots = consumeCost(inv.slots, offer.inputs);
        for (const [outType, outAmt] of Object.entries(offer.outputs)) {
          nextSlots = insertStackFirst(nextSlots, outType, outAmt, undefined, false);
        }
        const nextInv: InventoryState = {
          ...inv,
          slots: nextSlots,
          hasCrowbar: nextSlots.some((s) => s.item?.type === "CROWBAR"),
        };
        const nextVersion = user.inventory_version + 1;
        await this.env.DB.prepare(
          "UPDATE users SET inventory_json = ?, inventory_version = ?, updated_at = ? WHERE id = ?"
        )
          .bind(JSON.stringify(nextInv), nextVersion, Date.now(), user.id)
          .run();
      }
    } catch {
      // Continuar con validación de stock si D1 falla transitoriamente
    }

    const nextRem = Math.max(0, rem - 1);
    stock[offerId] = nextRem;
    ws.send(JSON.stringify({
      type: "trade_result",
      outpostKey,
      offerId,
      ok: true,
      message: "Trueque validado por el servidor",
      remainingStock: nextRem,
      cycleId: this.l1PowerCycleId,
      stock,
    }));
    this.broadcast({
      type: "trade_stock_sync",
      outpostKey,
      cycleId: this.l1PowerCycleId,
      stock,
    }, ws);
  }

  private tickServerEntity(dt: number) {
    const e = this.entity;
    const prevX = e.x;
    const prevZ = e.z;

    if (e.attackCooldown > 0) e.attackCooldown = Math.max(0, e.attackCooldown - dt);
    if (e.doorHitCooldown > 0) e.doorHitCooldown = Math.max(0, e.doorHitCooldown - dt);
    if (e.repathTimer > 0) e.repathTimer = Math.max(0, e.repathTimer - dt);
    e.stateTimer += dt;

    // Seleccionar jugadores activos en el mismo nivel
    const peers = Array.from(this.sessions.values()).filter(
      (p) => p.levelId === this.roomLevelId && p.lastPose !== undefined && !p.creative
    );
    if (peers.length === 0) {
      e.speed = 0;
      return;
    }

    // Sincronizar piso con el primer jugador más cercano si la entidad está en Nivel 1
    let nearestPeer = peers[0];
    let nearestDist = Math.hypot(nearestPeer.x - e.x, nearestPeer.z - e.z);
    for (let i = 1; i < peers.length; i++) {
      const p = peers[i];
      const d = Math.hypot(p.x - e.x, p.z - e.z);
      if (d < nearestDist) {
        nearestDist = d;
        nearestPeer = p;
      }
    }

    if (nearestDist > 54) {
      e.floor = nearestPeer.floor;
      this.resetEntityAround(nearestPeer.x, nearestPeer.z);
      return;
    }

    // Estado STUNNED (extintor)
    if (e.blindedTimer > 0) {
      e.blindedTimer = Math.max(0, e.blindedTimer - dt);
      e.behavior = BEH_STUNNED;
      e.doorBreak = 0;
      if (nearestDist > 0.2 && nearestDist < 8) {
        const sx = e.x - ((nearestPeer.x - e.x) / nearestDist) * 0.42 * dt;
        const sz = e.z - ((nearestPeer.z - e.z) / nearestDist) * 0.42 * dt;
        if (this.canEntityMoveTo(sx, e.z)) e.x = sx;
        if (this.canEntityMoveTo(e.x, sz)) e.z = sz;
      }
      if (e.blindedTimer <= 0) {
        e.behavior = BEH_SEARCH_LAST_SEEN;
        e.stateTimer = 0;
      }
      e.speed = Math.hypot(e.x - prevX, e.z - prevZ) / Math.max(0.01, dt);
      return;
    } else if (e.behavior === BEH_STUNNED) {
      e.behavior = BEH_SEARCH_LAST_SEEN;
      e.stateTimer = 0;
    }

    // Evaluar visibilidad contra TODOS los jugadores en este nivel y piso
    let seenPeer: PeerMeta | null = null;
    let seenDist = Infinity;
    for (const p of peers) {
      if (p.floor !== e.floor) continue;
      const dx = p.x - e.x;
      const dz = p.z - e.z;
      const dist = Math.hypot(dx, dz);
      const flashlight = (p.flags & FLAG_FLASHLIGHT) !== 0;
      const sprinting = (p.flags & FLAG_RUNNING) !== 0;
      const crouching = (p.flags & FLAG_CROUCHING) !== 0;
      const hidden = p.hidden && !flashlight;
      const detectRange = hidden
        ? 0.75
        : flashlight
        ? 20.0
        : sprinting
        ? 16.0
        : p.inDark
        ? 3.0
        : crouching
        ? 4.6
        : 9.5;
      if (dist >= detectRange || hidden) continue;

      const angleToP = Math.atan2(dx, dz);
      const angleDiff = Math.abs(wrapAngleRad(angleToP - e.yaw));
      const inFov = e.behavior === BEH_CHASE || e.behavior === BEH_BREAK_DOOR || flashlight || sprinting || dist < 3.6 || angleDiff < 1.35;
      if (!inFov) continue;
      if (this.isSafeCell(p.x, p.z) && dist > 6.5 && e.behavior !== BEH_CHASE) continue;
      if (!this.hasGridLineOfSight(e.x, e.z, p.x, p.z)) continue;

      if (dist < seenDist) {
        seenDist = dist;
        seenPeer = p;
      }
    }

    const canSee = seenPeer !== null;
    if (seenPeer) {
      e.targetUserId = seenPeer.userId;
      e.hasLastKnown = true;
      e.lastKnownX = seenPeer.x;
      e.lastKnownZ = seenPeer.z;
      const ang = Math.atan2(seenPeer.x - e.x, seenPeer.z - e.z);
      e.headDeg = Math.max(-45, Math.min(45, (wrapAngleRad(ang - e.yaw) * 180) / Math.PI));
    } else if (e.behavior === BEH_INVESTIGATE) {
      const ang = Math.atan2(e.investigateX - e.x, e.investigateZ - e.z);
      e.headDeg = Math.max(-45, Math.min(45, (wrapAngleRad(ang - e.yaw) * 180) / Math.PI));
    } else {
      e.headDeg = 0;
    }

    // Transiciones FSM
    if (e.behavior === BEH_PATROL) {
      if (canSee || (nearestDist < 2.1 && !nearestPeer.hidden && !this.isSafeCell(nearestPeer.x, nearestPeer.z))) {
        e.behavior = BEH_CHASE;
        e.targetUserId = seenPeer?.userId ?? nearestPeer.userId;
        e.stateTimer = 0;
        e.repathTimer = 0;
      }
    } else if (e.behavior === BEH_INVESTIGATE) {
      if (canSee) {
        e.behavior = BEH_CHASE;
        e.stateTimer = 0;
        e.repathTimer = 0;
      } else if (Math.hypot(e.investigateX - e.x, e.investigateZ - e.z) < 1.45 || e.stateTimer > 14) {
        e.behavior = BEH_SEARCH_LAST_SEEN;
        e.stateTimer = 0;
        e.path = [];
      }
    } else if (e.behavior === BEH_CHASE) {
      if (canSee) {
        e.stateTimer = 0;
      } else if (e.hasLastKnown && Math.hypot(e.lastKnownX - e.x, e.lastKnownZ - e.z) < 1.45) {
        e.behavior = BEH_SEARCH_LAST_SEEN;
        e.stateTimer = 0;
        e.path = [];
      } else if (e.stateTimer > 11) {
        e.behavior = BEH_SEARCH_LAST_SEEN;
        e.stateTimer = 0;
        e.path = [];
      }
    } else if (e.behavior === BEH_SEARCH_LAST_SEEN) {
      if (canSee) {
        e.behavior = BEH_CHASE;
        e.stateTimer = 0;
        e.repathTimer = 0;
      } else if (e.stateTimer > 5.5) {
        e.behavior = BEH_PATROL;
        e.stateTimer = 0;
        e.hasLastKnown = false;
        this.pickNewPatrolPoint(nearestPeer.x, nearestPeer.z);
        e.repathTimer = 0;
      }
    } else if (e.behavior === BEH_BREAK_DOOR) {
      const door = e.targetDoorId ? this.doors.get(e.targetDoorId) : undefined;
      if (!door || door.open) {
        e.targetDoorId = null;
        e.behavior = e.breakResumeBehavior;
        e.stateTimer = 0;
        e.doorBreak = 0;
      }
    }

    // Ejecutar comportamiento activo
    if (e.behavior === BEH_BREAK_DOOR) {
      const door = e.targetDoorId ? this.doors.get(e.targetDoorId) : undefined;
      if (door && !door.open) {
        const targetYaw = Math.atan2(door.mx - e.x, door.mz - e.z);
        e.yaw = rotateToward(e.yaw, targetYaw, dt * 8);
        e.doorBreak = Math.min(1, Math.max(0, (DOOR_HIT_INTERVAL_SEC - e.doorHitCooldown) / DOOR_HIT_INTERVAL_SEC));
        if (e.doorHitCooldown <= 0) {
          e.doorHitCooldown = DOOR_HIT_INTERVAL_SEC;
          e.doorBreak = 0;
          door.breakHitsLeft -= 1;
          this.broadcast({ type: "entity_event", kind: "door_bang", levelId: e.levelId, x: door.mx, z: door.mz });
          if (door.breakHitsLeft <= 0) {
            door.open = true;
            e.targetDoorId = null;
            e.behavior = e.breakResumeBehavior;
            e.stateTimer = 0;
            e.repathTimer = 0;
            this.broadcast({ type: "door_state", levelId: door.levelId, doorId: door.id, isOpen: true, forced: true });
            this.state.waitUntil(this.persistDoorToD1(door.levelId, door.mx, door.mz, door.id, true));
          }
        }
      }
      e.speed = 0;
      return;
    }

    if (e.behavior === BEH_SEARCH_LAST_SEEN) {
      e.doorBreak = 0;
      e.yaw = wrapAngleRad(e.yaw + Math.sin(e.stateTimer * 1.45) * 0.55 * dt);
      e.speed = 0;
      return;
    }

    let goalX = e.patrolX;
    let goalZ = e.patrolZ;
    let speed = 1.25;
    let allowDoors = false;
    let allowSafe = false;

    if (e.behavior === BEH_PATROL) {
      e.doorBreak = 0;
      if (Math.hypot(e.patrolX - e.x, e.patrolZ - e.z) < 1.5 || e.stateTimer > 18) {
        e.stateTimer = 0;
        this.pickNewPatrolPoint(nearestPeer.x, nearestPeer.z);
        e.repathTimer = 0;
      }
      goalX = e.patrolX;
      goalZ = e.patrolZ;
      speed = 1.25;
    } else if (e.behavior === BEH_INVESTIGATE) {
      e.doorBreak = 0;
      goalX = e.investigateX;
      goalZ = e.investigateZ;
      speed = 1.95;
      allowDoors = true;
    } else if (e.behavior === BEH_CHASE) {
      e.doorBreak = 0;
      goalX = seenPeer ? seenPeer.x : e.hasLastKnown ? e.lastKnownX : nearestPeer.x;
      goalZ = seenPeer ? seenPeer.z : e.hasLastKnown ? e.lastKnownZ : nearestPeer.z;
      speed = seenPeer ? 2.75 : 2.35;
      allowDoors = true;
      allowSafe = seenPeer !== null && seenDist < 5.5;
    }

    const goalGx = worldToCell(goalX);
    const goalGz = worldToCell(goalZ);
    const startGx = worldToCell(e.x);
    const startGz = worldToCell(e.z);
    if (e.path.length === 0 || goalGx !== e.pathGoalGx || goalGz !== e.pathGoalGz || e.repathTimer <= 0) {
      e.repathTimer = e.behavior === BEH_CHASE ? 0.55 : e.behavior === BEH_INVESTIGATE ? 0.95 : 1.45;
      e.pathGoalGx = goalGx;
      e.pathGoalGz = goalGz;
      this.computeAStarPath(startGx, startGz, goalGx, goalGz, allowDoors, allowSafe);
    }

    while (e.path.length > 0) {
      const wp = e.path[0];
      const wx = (wp.gx + 0.5) * CELL_SIZE;
      const wz = (wp.gz + 0.5) * CELL_SIZE;
      if (Math.hypot(wx - e.x, wz - e.z) < 0.85) e.path.shift();
      else break;
    }

    const tx = e.path.length > 0 ? (e.path[0].gx + 0.5) * CELL_SIZE : goalX;
    const tz = e.path.length > 0 ? (e.path[0].gz + 0.5) * CELL_SIZE : goalZ;
    const vx = tx - e.x;
    const vz = tz - e.z;
    const vLen = Math.hypot(vx, vz);
    if (vLen > 0.05) {
      const dirX = vx / vLen;
      const dirZ = vz / vLen;
      e.yaw = rotateToward(e.yaw, Math.atan2(dirX, dirZ), dt * (e.behavior === BEH_CHASE ? 9.5 : 5.2));
      const nx = e.x + dirX * speed * dt;
      const nz = e.z + dirZ * speed * dt;
      const movedX = this.canEntityMoveTo(nx, e.z);
      const movedZ = this.canEntityMoveTo(e.x, nz);
      if (movedX) e.x = nx;
      if (movedZ) e.z = nz;

      if (allowDoors && (!movedX || !movedZ || Math.hypot(tx - e.x, tz - e.z) < 1.85)) {
        const door = this.getClosedDoorAtMid(e.x + dirX * 0.65, e.z + dirZ * 0.65, 1.55);
        if (door) {
          const dLen = Math.max(0.001, Math.hypot(door.mx - e.x, door.mz - e.z));
          const dot = ((door.mx - e.x) / dLen) * dirX + ((door.mz - e.z) / dLen) * dirZ;
          if (dot > 0.25) {
            e.breakResumeBehavior = e.behavior;
            e.behavior = BEH_BREAK_DOOR;
            e.targetDoorId = door.id;
            e.doorHitCooldown = 0.35;
            e.doorBreak = 0;
            e.stateTimer = 0;
            e.speed = 0;
            return;
          }
        }
      }

      e.stuckTimer += dt;
      if (e.stuckTimer > 0.65) {
        const moved = Math.hypot(e.x - e.lastCheckX, e.z - e.lastCheckZ);
        e.lastCheckX = e.x;
        e.lastCheckZ = e.z;
        e.stuckTimer = 0;
        if (moved < 0.25) {
          if (e.behavior === BEH_PATROL) this.pickNewPatrolPoint(nearestPeer.x, nearestPeer.z);
          e.repathTimer = 0;
        }
      }
    }

    e.speed = Math.hypot(e.x - prevX, e.z - prevZ) / Math.max(0.01, dt);

    // Captura de jugador
    if (e.behavior === BEH_CHASE && e.attackCooldown <= 0) {
      for (const p of peers) {
        if (p.floor !== e.floor) continue;
        const flashlight = (p.flags & FLAG_FLASHLIGHT) !== 0;
        if (p.hidden && !flashlight) continue;
        if (Math.hypot(p.x - e.x, p.z - e.z) < 1.25) {
          e.attackCooldown = 3.5;
          e.stateTimer = 0;
          this.broadcast({
            type: "entity_event",
            kind: "player_caught",
            levelId: e.levelId,
            targetUserId: p.userId,
            x: p.x,
            z: p.z,
          });
          this.resetEntityAround(p.x, p.z);
          break;
        }
      }
    }
  }

  // ==================== NIVEL 0: HOWLER (BACTERIA) AUTORITATIVO ====================

  private howlerSectorForWorld(x: number, z: number): { sx: number; sz: number; key: string } {
    const cx = worldToChunk(x);
    const cz = worldToChunk(z);
    const sx = Math.floor(cx / HOWLER_CONFIG.SECTOR_CHUNKS);
    const sz = Math.floor(cz / HOWLER_CONFIG.SECTOR_CHUNKS);
    return { sx, sz, key: `${sx}:${sz}` };
  }

  private isInHowlerSafeRing(x: number, z: number): boolean {
    const cx = worldToChunk(x);
    const cz = worldToChunk(z);
    return Math.hypot(cx, cz) < HOWLER_CONFIG.SAFE_RING_CHUNKS;
  }

  private formatHowlerPayload(h: ServerHowlerState) {
    return {
      type: "howler_state",
      serverAuth: true,
      active: true,
      id: h.id,
      kind: "howler",
      levelId: 0,
      floor: 0,
      state: h.state,
      x: Math.round(h.x * 1000) / 1000,
      z: Math.round(h.z * 1000) / 1000,
      yaw: Math.round(h.yaw * 1000) / 1000,
      targetX: Math.round(h.targetX * 1000) / 1000,
      targetZ: Math.round(h.targetZ * 1000) / 1000,
      blindedUntil: h.blindedUntil,
    };
  }

  private findNearestHowlerFor(x: number, z: number): ServerHowlerState | null {
    const sec = this.howlerSectorForWorld(x, z);
    const inSec = this.howlersBySector.get(sec.key);
    if (inSec) return inSec;
    let best: ServerHowlerState | null = null;
    let bestDist = HOWLER_CONFIG.DESPAWN_DIST;
    for (const h of this.howlersBySector.values()) {
      const d = Math.hypot(h.x - x, h.z - z);
      if (d < bestDist) {
        bestDist = d;
        best = h;
      }
    }
    return best;
  }

  private computeHowlerPath(startGx: number, startGz: number, goalGx: number, goalGz: number): GridPt[] {
    if (startGx === goalGx && startGz === goalGz) return [];
    const key = (gx: number, gz: number) => `${gx},${gz}`;
    const hFn = (gx: number, gz: number) => Math.abs(goalGx - gx) + Math.abs(goalGz - gz);
    const open: Array<{ gx: number; gz: number; g: number; f: number }> = [
      { gx: startGx, gz: startGz, g: 0, f: hFn(startGx, startGz) },
    ];
    const gScore = new Map<string, number>([[key(startGx, startGz), 0]]);
    const cameFrom = new Map<string, GridPt>();
    const closed = new Set<string>();

    let bestNode: GridPt = { gx: startGx, gz: startGz };
    let bestH = hFn(startGx, startGz);
    let expansions = 0;
    const maxExpansions = 180;
    const maxRadius = 15;
    const dirs = [
      [0, -1],
      [0, 1],
      [1, 0],
      [-1, 0],
    ];

    while (open.length > 0 && expansions < maxExpansions) {
      let bestIdx = 0;
      for (let i = 1; i < open.length; i++) {
        if (open[i].f < open[bestIdx].f) bestIdx = i;
      }
      const cur = open.splice(bestIdx, 1)[0];
      const ck = key(cur.gx, cur.gz);
      if (closed.has(ck)) continue;
      closed.add(ck);
      expansions++;

      const hCur = hFn(cur.gx, cur.gz);
      if (hCur < bestH) {
        bestH = hCur;
        bestNode = { gx: cur.gx, gz: cur.gz };
      }
      if (cur.gx === goalGx && cur.gz === goalGz) {
        bestNode = { gx: cur.gx, gz: cur.gz };
        break;
      }

      for (const [dx, dz] of dirs) {
        const ngx = cur.gx + dx;
        const ngz = cur.gz + dz;
        if (Math.abs(ngx - startGx) > maxRadius || Math.abs(ngz - startGz) > maxRadius) continue;
        const nk = key(ngx, ngz);
        if (closed.has(nk)) continue;
        if (this.isEdgeBlockedByWallFor(0, 0, cur.gx, cur.gz, dx, dz)) continue;

        const bx = (ngx + 0.5) * CELL_SIZE;
        const bz = (ngz + 0.5) * CELL_SIZE;
        if (this.isInHowlerSafeRing(bx, bz)) continue;
        let stepCost = 1.0;
        if (this.isSafeCellFor(0, 0, bx, bz)) stepCost += 48;
        const midX = ((cur.gx + ngx + 1) * 0.5) * CELL_SIZE;
        const midZ = ((cur.gz + ngz + 1) * 0.5) * CELL_SIZE;
        if (this.getClosedDoorAtMidFor(0, 0, midX, midZ, 1.05)) stepCost += 24;

        const tentativeG = cur.g + stepCost;
        const prevG = gScore.get(nk);
        if (prevG === undefined || tentativeG < prevG) {
          gScore.set(nk, tentativeG);
          cameFrom.set(nk, { gx: cur.gx, gz: cur.gz });
          open.push({ gx: ngx, gz: ngz, g: tentativeG, f: tentativeG + hFn(ngx, ngz) });
        }
      }
    }

    const rev: GridPt[] = [];
    let trace: GridPt = bestNode;
    let guard = 0;
    while ((trace.gx !== startGx || trace.gz !== startGz) && guard < 100) {
      rev.push(trace);
      const prev = cameFrom.get(key(trace.gx, trace.gz));
      if (!prev) break;
      trace = prev;
      guard++;
    }
    return rev.reverse();
  }

  private pickHowlerPatrolPoint(h: ServerHowlerState) {
    const minX = h.sx * HOWLER_CONFIG.SECTOR_CHUNKS * CHUNK_WORLD_SIZE + 2.0;
    const maxX = (h.sx + 1) * HOWLER_CONFIG.SECTOR_CHUNKS * CHUNK_WORLD_SIZE - 2.0;
    const minZ = h.sz * HOWLER_CONFIG.SECTOR_CHUNKS * CHUNK_WORLD_SIZE + 2.0;
    const maxZ = (h.sz + 1) * HOWLER_CONFIG.SECTOR_CHUNKS * CHUNK_WORLD_SIZE - 2.0;

    for (let i = 0; i < 16; i++) {
      const ang = Math.random() * Math.PI * 2;
      const dist = 10 + Math.random() * 20;
      const cx = Math.min(maxX, Math.max(minX, h.x + Math.cos(ang) * dist));
      const cz = Math.min(maxZ, Math.max(minZ, h.z + Math.sin(ang) * dist));
      if (this.isInHowlerSafeRing(cx, cz)) continue;
      if (this.isSafeCellFor(0, 0, cx, cz)) continue;
      h.patrolX = cx;
      h.patrolZ = cz;
      h.targetX = cx;
      h.targetZ = cz;
      return;
    }
    h.patrolX = h.x;
    h.patrolZ = h.z;
    h.targetX = h.x;
    h.targetZ = h.z;
  }

  private trySpawnHowlerInSector(sectorKey: string, sx: number, sz: number, sectorPeers: PeerMeta[]): ServerHowlerState | null {
    if (this.howlersBySector.has(sectorKey) || sectorPeers.length === 0) return null;
    const anchor = sectorPeers[Math.floor(Math.random() * sectorPeers.length)];
    for (let attempt = 0; attempt < 28; attempt++) {
      const ang = Math.random() * Math.PI * 2;
      const dist =
        HOWLER_CONFIG.SPAWN_DIST_MIN +
        Math.random() * (HOWLER_CONFIG.SPAWN_DIST_MAX - HOWLER_CONFIG.SPAWN_DIST_MIN);
      const rawX = anchor.x + Math.cos(ang) * dist;
      const rawZ = anchor.z + Math.sin(ang) * dist;
      const cx = (worldToCell(rawX) + 0.5) * CELL_SIZE;
      const cz = (worldToCell(rawZ) + 0.5) * CELL_SIZE;
      if (this.isInHowlerSafeRing(cx, cz)) continue;
      if (this.isSafeCellFor(0, 0, cx, cz)) continue;

      // Garantizar sin línea de visión directa frente a ningún jugador del sector
      let visibleByAny = false;
      let tooClose = false;
      for (const p of sectorPeers) {
        const pd = Math.hypot(p.x - cx, p.z - cz);
        if (pd < HOWLER_CONFIG.SPAWN_DIST_MIN - 2.0) {
          tooClose = true;
          break;
        }
        if (this.hasGridLineOfSightFor(0, 0, cx, cz, p.x, p.z)) {
          visibleByAny = true;
          break;
        }
      }
      if (tooClose || visibleByAny) continue;

      const h: ServerHowlerState = {
        id: `howler_${sectorKey}_${Date.now().toString(36)}`,
        kind: "howler",
        sectorKey,
        sx,
        sz,
        levelId: 0,
        floor: 0,
        state: "PATROL",
        x: cx,
        z: cz,
        yaw: Math.atan2(anchor.x - cx, anchor.z - cz),
        targetX: cx,
        targetZ: cz,
        patrolX: cx,
        patrolZ: cz,
        patrolPauseSec: 0,
        investigateX: cx,
        investigateZ: cz,
        investigatePriority: 0,
        scanTimerSec: 0,
        scanning: false,
        chaseNoLosSec: 0,
        hasLastKnown: false,
        lastKnownX: cx,
        lastKnownZ: cz,
        targetUserId: null,
        blindedUntil: 0,
        blindRecoverySec: 0,
        erraticYawOffset: 0,
        erraticTimerSec: 0,
        attackCooldownSec: 1.0,
        farTimerSec: 0,
        repathTimerSec: 0,
        stuckTimerSec: 0,
        lastCheckX: cx,
        lastCheckZ: cz,
        path: [],
        pathGoalGx: 1e9,
        pathGoalGz: 1e9,
        lastSentSig: "",
        lastSentMs: 0,
      };
      this.pickHowlerPatrolPoint(h);
      this.howlersBySector.set(sectorKey, h);
      return h;
    }
    return null;
  }

  private blindHowlerState(h: ServerHowlerState, durationSec: number) {
    const dur = Math.min(6.0, Math.max(4.5, durationSec));
    const until = Date.now() + Math.round(dur * 1000);
    h.state = "BLINDED";
    h.blindedUntil = Math.max(h.blindedUntil, until);
    h.blindRecoverySec = HOWLER_CONFIG.BLIND_RECOVERY_SEC;
    h.targetUserId = null;
    h.scanning = false;
    h.path = [];
    h.repathTimerSec = 0;
    h.lastSentSig = "";
  }

  private handleHowlerBlind(sender: PeerMeta, entityId: string, ox: number, oz: number, dirX: number, dirZ: number): boolean {
    if (this.roomLevelId !== 0 || sender.levelId !== 0 || sender.floor !== 0) return false;
    const fLen = Math.hypot(dirX, dirZ);
    const fx = fLen > 0.01 ? dirX / fLen : Math.sin(sender.yaw);
    const fz = fLen > 0.01 ? dirZ / fLen : -Math.cos(sender.yaw);

    let target: ServerHowlerState | null = null;
    if (entityId) {
      for (const h of this.howlersBySector.values()) {
        if (h.id === entityId) {
          target = h;
          break;
        }
      }
    }
    if (!target) {
      target = this.findNearestHowlerFor(ox, oz);
    }
    if (!target) return false;

    const dx = target.x - ox;
    const dz = target.z - oz;
    const dist = Math.hypot(dx, dz);
    if (dist > HOWLER_CONFIG.EXTINGUISHER_MAX_DIST) return false;
    const inv = dist > 0.01 ? 1 / dist : 1;
    const dot = (dx * inv) * fx + (dz * inv) * fz;
    if (dist > 1.85 && dot < HOWLER_CONFIG.EXTINGUISHER_FRONTAL_DOT) return false;

    this.blindHowlerState(target, HOWLER_CONFIG.BLIND_DURATION_SEC);
    this.broadcast(this.formatHowlerPayload(target));
    this.broadcast({
      type: "entity_event",
      kind: "blinded",
      levelId: 0,
      durationSec: HOWLER_CONFIG.BLIND_DURATION_SEC,
    });
    return true;
  }

  private canHowlerSeePeer(h: ServerHowlerState, p: PeerMeta): boolean {
    if (p.levelId !== 0 || p.floor !== 0 || p.creative || !p.lastPose) return false;
    const flashlight = (p.flags & FLAG_FLASHLIGHT) !== 0;
    const crouching = (p.flags & FLAG_CROUCHING) !== 0;
    if (p.hidden && !flashlight) return false;
    if (this.isInHowlerSafeRing(p.x, p.z)) return false;

    const dx = p.x - h.x;
    const dz = p.z - h.z;
    const dist = Math.hypot(dx, dz);
    const maxRange =
      flashlight || !p.inDark
        ? crouching && !flashlight
          ? HOWLER_CONFIG.LOS_STEALTH_RANGE
          : HOWLER_CONFIG.LOS_LIT_RANGE
        : HOWLER_CONFIG.LOS_STEALTH_RANGE;
    if (dist > maxRange) return false;

    const angleToP = Math.atan2(dx, dz);
    const angleDiff = Math.abs(wrapAngleRad(angleToP - h.yaw));
    const inFov = h.state === "CHASE" || flashlight || dist < 3.0 || angleDiff < 1.38;
    if (!inFov) return false;
    return this.hasGridLineOfSightFor(0, 0, h.x, h.z, p.x, p.z);
  }

  private applyNoiseToHowlers(noise: ServerHowlerNoise) {
    if (this.roomLevelId !== 0) return;
    if (this.isInHowlerSafeRing(noise.x, noise.z)) return;
    const nowMs = Date.now();
    const peers = Array.from(this.sessions.values()).filter(
      (p) => p.levelId === 0 && p.floor === 0 && p.lastPose !== undefined && !p.creative
    );

    for (const h of this.howlersBySector.values()) {
      if (h.state === "BLINDED" || nowMs < h.blindedUntil) continue;
      const dist = Math.hypot(noise.x - h.x, noise.z - h.z);
      if (dist > noise.radius) continue;

      if (h.state === "CHASE") {
        // empty_can en radio (29 m) sin LoS directa con el jugador distrae del CHASE
        if (noise.type === "empty_can" && dist <= HOWLER_CONFIG.CAN_DISTRACT_RADIUS) {
          let hasDirectLos = false;
          for (const p of peers) {
            if (this.canHowlerSeePeer(h, p)) {
              hasDirectLos = true;
              break;
            }
          }
          if (!hasDirectLos) {
            h.state = "INVESTIGATE_NOISE";
            h.investigateX = noise.x;
            h.investigateZ = noise.z;
            h.targetX = noise.x;
            h.targetZ = noise.z;
            h.investigatePriority = noise.priority;
            h.scanning = false;
            h.scanTimerSec = 0;
            h.repathTimerSec = 0;
            h.lastSentSig = "";
          }
        }
        continue;
      }

      if (h.state === "INVESTIGATE_NOISE") {
        if (noise.priority >= h.investigatePriority || h.scanning) {
          h.investigateX = noise.x;
          h.investigateZ = noise.z;
          h.targetX = noise.x;
          h.targetZ = noise.z;
          h.investigatePriority = noise.priority;
          h.scanning = false;
          h.scanTimerSec = 0;
          h.repathTimerSec = 0;
          h.lastSentSig = "";
        }
      } else if (h.state === "PATROL") {
        h.state = "INVESTIGATE_NOISE";
        h.investigateX = noise.x;
        h.investigateZ = noise.z;
        h.targetX = noise.x;
        h.targetZ = noise.z;
        h.investigatePriority = noise.priority;
        h.scanning = false;
        h.scanTimerSec = 0;
        h.repathTimerSec = 0;
        h.lastSentSig = "";
      }
    }
  }

  private tickServerHowlers(dt: number) {
    const nowMs = Date.now();
    const activePeers = Array.from(this.sessions.values()).filter(
      (p) => p.levelId === 0 && p.floor === 0 && p.lastPose !== undefined && !p.creative
    );

    // 1. Evaluar spawn por sector 4x4 (máx. 1 Howler por sector, fuera del anillo seguro < 4 chunks)
    const peersBySector = new Map<string, { sx: number; sz: number; peers: PeerMeta[] }>();
    for (const p of activePeers) {
      if (this.isInHowlerSafeRing(p.x, p.z)) continue;
      const sec = this.howlerSectorForWorld(p.x, p.z);
      let bucket = peersBySector.get(sec.key);
      if (!bucket) {
        bucket = { sx: sec.sx, sz: sec.sz, peers: [] };
        peersBySector.set(sec.key, bucket);
      }
      bucket.peers.push(p);
    }

    for (const [sectorKey, bucket] of peersBySector.entries()) {
      if (this.howlersBySector.has(sectorKey)) continue;
      let tracker = this.sectorSpawnTrackers.get(sectorKey);
      if (!tracker) {
        tracker = { evalTimerSec: 0, cooldownSec: 0 };
        this.sectorSpawnTrackers.set(sectorKey, tracker);
      }
      if (tracker.cooldownSec > 0) {
        tracker.cooldownSec = Math.max(0, tracker.cooldownSec - dt);
        continue;
      }
      tracker.evalTimerSec += dt;
      if (tracker.evalTimerSec >= HOWLER_CONFIG.SPAWN_EVAL_INTERVAL_SEC) {
        tracker.evalTimerSec = 0;
        if (Math.random() < HOWLER_CONFIG.SPAWN_PROBABILITY) {
          this.trySpawnHowlerInSector(sectorKey, bucket.sx, bucket.sz, bucket.peers);
        }
      }
    }

    // 2. Simular cada Howler activo
    const despawnedSectors: string[] = [];
    for (const [sectorKey, h] of this.howlersBySector.entries()) {
      if (h.attackCooldownSec > 0) h.attackCooldownSec = Math.max(0, h.attackCooldownSec - dt);
      if (h.repathTimerSec > 0) h.repathTimerSec = Math.max(0, h.repathTimerSec - dt);

      // Comprobar despawn si ningún jugador está a < 64 m durante 30 s
      let nearestPeer: PeerMeta | null = null;
      let nearestDist = Infinity;
      for (const p of activePeers) {
        const d = Math.hypot(p.x - h.x, p.z - h.z);
        if (d < nearestDist) {
          nearestDist = d;
          nearestPeer = p;
        }
      }
      if (!nearestPeer || nearestDist >= HOWLER_CONFIG.DESPAWN_DIST) {
        h.farTimerSec += dt;
        if (h.farTimerSec >= HOWLER_CONFIG.DESPAWN_TIMEOUT_SEC) {
          despawnedSectors.push(sectorKey);
          continue;
        }
      } else {
        h.farTimerSec = 0;
      }

      // Estado BLINDED (visión y audición desactivadas, retroceso errático a 0.6 m/s)
      if (h.state === "BLINDED") {
        if (nowMs < h.blindedUntil) {
          h.erraticTimerSec -= dt;
          if (h.erraticTimerSec <= 0) {
            h.erraticTimerSec = 0.5 + Math.random() * 0.45;
            h.erraticYawOffset = (Math.random() - 0.5) * 2.2;
          }
          const awayYaw = nearestPeer
            ? Math.atan2(h.x - nearestPeer.x, h.z - nearestPeer.z) + h.erraticYawOffset
            : h.yaw + h.erraticYawOffset;
          h.yaw = rotateToward(h.yaw, awayYaw, dt * 4.2);
          const nx = h.x + Math.sin(h.yaw) * HOWLER_CONFIG.BLINDED_SPEED * dt;
          const nz = h.z + Math.cos(h.yaw) * HOWLER_CONFIG.BLINDED_SPEED * dt;
          if (!this.isInHowlerSafeRing(nx, h.z) && this.canPointMoveToFor(0, 0, h.x, h.z, nx, h.z)) h.x = nx;
          if (!this.isInHowlerSafeRing(h.x, nz) && this.canPointMoveToFor(0, 0, h.x, h.z, h.x, nz)) h.z = nz;
          h.targetX = h.x;
          h.targetZ = h.z;
          continue;
        }
        // Breve recuperación de 1.5 s antes de pasar a INVESTIGATE_NOISE o PATROL
        h.blindRecoverySec -= dt;
        h.yaw = wrapAngleRad(h.yaw + Math.sin(nowMs * 0.004) * 0.85 * dt);
        if (h.blindRecoverySec <= 0) {
          if (h.hasLastKnown && !this.isInHowlerSafeRing(h.lastKnownX, h.lastKnownZ)) {
            h.state = "INVESTIGATE_NOISE";
            h.investigateX = h.lastKnownX;
            h.investigateZ = h.lastKnownZ;
            h.targetX = h.lastKnownX;
            h.targetZ = h.lastKnownZ;
            h.investigatePriority = 2;
            h.scanning = false;
            h.scanTimerSec = 0;
          } else {
            h.state = "PATROL";
            this.pickHowlerPatrolPoint(h);
          }
          h.repathTimerSec = 0;
        }
        continue;
      }

      // Evaluar LoS contra todos los jugadores del Nivel 0 piso 0
      let seenPeer: PeerMeta | null = null;
      let seenDist = Infinity;
      for (const p of activePeers) {
        if (!this.canHowlerSeePeer(h, p)) continue;
        const d = Math.hypot(p.x - h.x, p.z - h.z);
        if (d < seenDist) {
          seenDist = d;
          seenPeer = p;
        }
      }

      if (seenPeer) {
        h.targetUserId = seenPeer.userId;
        h.hasLastKnown = true;
        h.lastKnownX = seenPeer.x;
        h.lastKnownZ = seenPeer.z;
        h.chaseNoLosSec = 0;
        if (h.state !== "CHASE") {
          h.state = "CHASE";
          h.scanning = false;
          h.repathTimerSec = 0;
        }
      }

      let moveSpeed = HOWLER_CONFIG.PATROL_SPEED;
      let goalX = h.patrolX;
      let goalZ = h.patrolZ;
      let shouldMove = true;

      if (h.state === "PATROL") {
        moveSpeed = HOWLER_CONFIG.PATROL_SPEED;
        if (h.patrolPauseSec > 0) {
          h.patrolPauseSec = Math.max(0, h.patrolPauseSec - dt);
          h.yaw = wrapAngleRad(h.yaw + Math.sin(nowMs * 0.002) * 0.45 * dt);
          shouldMove = false;
          if (h.patrolPauseSec <= 0) {
            this.pickHowlerPatrolPoint(h);
            h.repathTimerSec = 0;
          }
        } else if (Math.hypot(h.patrolX - h.x, h.patrolZ - h.z) < 1.35) {
          h.patrolPauseSec =
            HOWLER_CONFIG.PATROL_PAUSE_MIN +
            Math.random() * (HOWLER_CONFIG.PATROL_PAUSE_MAX - HOWLER_CONFIG.PATROL_PAUSE_MIN);
          shouldMove = false;
        }
        goalX = h.patrolX;
        goalZ = h.patrolZ;
      } else if (h.state === "INVESTIGATE_NOISE") {
        moveSpeed = HOWLER_CONFIG.INVESTIGATE_SPEED;
        goalX = h.investigateX;
        goalZ = h.investigateZ;
        if (!h.scanning) {
          if (Math.hypot(h.investigateX - h.x, h.investigateZ - h.z) < 1.45) {
            h.scanning = true;
            h.scanTimerSec = HOWLER_CONFIG.SCAN_DURATION_SEC;
            shouldMove = false;
          }
        } else {
          shouldMove = false;
          h.scanTimerSec -= dt;
          h.yaw = wrapAngleRad(h.yaw + Math.sin(h.scanTimerSec * 2.1) * 1.15 * dt);
          if (h.scanTimerSec <= 0) {
            h.scanning = false;
            h.investigatePriority = 0;
            h.state = "PATROL";
            this.pickHowlerPatrolPoint(h);
            h.repathTimerSec = 0;
          }
        }
      } else if (h.state === "CHASE") {
        moveSpeed = HOWLER_CONFIG.CHASE_SPEED;
        if (seenPeer) {
          goalX = seenPeer.x;
          goalZ = seenPeer.z;
        } else {
          h.chaseNoLosSec += dt;
          goalX = h.lastKnownX;
          goalZ = h.lastKnownZ;
          if (h.chaseNoLosSec >= HOWLER_CONFIG.CHASE_HOLD_SEC) {
            h.state = "INVESTIGATE_NOISE";
            h.investigateX = h.lastKnownX;
            h.investigateZ = h.lastKnownZ;
            h.investigatePriority = 2;
            h.scanning = false;
            h.scanTimerSec = 0;
            h.repathTimerSec = 0;
          }
        }
      }

      h.targetX = goalX;
      h.targetZ = goalZ;

      if (shouldMove) {
        const startGx = worldToCell(h.x);
        const startGz = worldToCell(h.z);
        const goalGx = worldToCell(goalX);
        const goalGz = worldToCell(goalZ);
        if (h.path.length === 0 || goalGx !== h.pathGoalGx || goalGz !== h.pathGoalGz || h.repathTimerSec <= 0) {
          h.repathTimerSec = h.state === "CHASE" ? 0.45 : h.state === "INVESTIGATE_NOISE" ? 0.85 : 1.35;
          h.pathGoalGx = goalGx;
          h.pathGoalGz = goalGz;
          h.path = this.computeHowlerPath(startGx, startGz, goalGx, goalGz);
        }
        while (h.path.length > 0) {
          const wp = h.path[0];
          const wx = (wp.gx + 0.5) * CELL_SIZE;
          const wz = (wp.gz + 0.5) * CELL_SIZE;
          if (Math.hypot(wx - h.x, wz - h.z) < 0.85) h.path.shift();
          else break;
        }
        const tx = h.path.length > 0 ? (h.path[0].gx + 0.5) * CELL_SIZE : goalX;
        const tz = h.path.length > 0 ? (h.path[0].gz + 0.5) * CELL_SIZE : goalZ;
        const vx = tx - h.x;
        const vz = tz - h.z;
        const vLen = Math.hypot(vx, vz);
        if (vLen > 0.05) {
          const dirX = vx / vLen;
          const dirZ = vz / vLen;
          h.yaw = rotateToward(h.yaw, Math.atan2(dirX, dirZ), dt * (h.state === "CHASE" ? 9.5 : 5.5));
          const nx = h.x + dirX * moveSpeed * dt;
          const nz = h.z + dirZ * moveSpeed * dt;
          if (!this.isInHowlerSafeRing(nx, h.z) && this.canPointMoveToFor(0, 0, h.x, h.z, nx, h.z)) h.x = nx;
          if (!this.isInHowlerSafeRing(h.x, nz) && this.canPointMoveToFor(0, 0, h.x, h.z, h.x, nz)) h.z = nz;
        }

        h.stuckTimerSec += dt;
        if (h.stuckTimerSec >= 0.75) {
          const moved = Math.hypot(h.x - h.lastCheckX, h.z - h.lastCheckZ);
          h.lastCheckX = h.x;
          h.lastCheckZ = h.z;
          h.stuckTimerSec = 0;
          if (moved < 0.22) {
            if (h.state === "PATROL") this.pickHowlerPatrolPoint(h);
            h.repathTimerSec = 0;
          }
        }
      }

      // Ataque fuerte en CHASE (55 HP con cooldown 1.45 s para permitir aguantar 1 golpe y huir)
      if (h.state === "CHASE" && h.attackCooldownSec <= 0) {
        for (const p of activePeers) {
          const flashlight = (p.flags & FLAG_FLASHLIGHT) !== 0;
          if (p.hidden && !flashlight) continue;
          if (this.isInHowlerSafeRing(p.x, p.z)) continue;
          if (Math.hypot(p.x - h.x, p.z - h.z) <= HOWLER_CONFIG.ATTACK_RANGE) {
            h.attackCooldownSec = HOWLER_CONFIG.ATTACK_COOLDOWN_SEC;
            this.broadcast({
              type: "entity_event",
              kind: "howler_hit",
              levelId: 0,
              targetUserId: p.userId,
              damage: HOWLER_CONFIG.ATTACK_DAMAGE,
              x: p.x,
              z: p.z,
            });
            break;
          }
        }
      }
    }

    for (const key of despawnedSectors) {
      this.howlersBySector.delete(key);
      const tracker = this.sectorSpawnTrackers.get(key) ?? { evalTimerSec: 0, cooldownSec: 0 };
      tracker.cooldownSec = HOWLER_CONFIG.DESPAWN_COOLDOWN_SEC;
      tracker.evalTimerSec = 0;
      this.sectorSpawnTrackers.set(key, tracker);
    }

    // 3. Emitir estado autoritativo ligero a cada peer (solo cambios relevantes o interpolación activa)
    for (const [ws, meta] of this.sessions.entries()) {
      if (meta.levelId !== 0) continue;
      const h = this.findNearestHowlerFor(meta.x, meta.z);
      if (h) {
        const sig = `${h.id}|${h.state}|${Math.round(h.x * 20)}|${Math.round(h.z * 20)}|${Math.round(h.targetX * 4)}|${Math.round(h.targetZ * 4)}|${h.blindedUntil}`;
        const prevActive = this.peerLastHowlerActive.get(ws) ?? false;
        if (!prevActive || sig !== h.lastSentSig || nowMs - h.lastSentMs >= 450) {
          try {
            ws.send(JSON.stringify(this.formatHowlerPayload(h)));
            this.peerLastHowlerActive.set(ws, true);
          } catch {
            // socket cerrado
          }
        }
      } else {
        const prevActive = this.peerLastHowlerActive.get(ws) ?? false;
        if (prevActive) {
          try {
            ws.send(JSON.stringify({ type: "howler_state", serverAuth: true, active: false, levelId: 0 }));
            this.peerLastHowlerActive.set(ws, false);
          } catch {
            // socket cerrado
          }
        }
      }
    }
    for (const h of this.howlersBySector.values()) {
      const sig = `${h.id}|${h.state}|${Math.round(h.x * 20)}|${Math.round(h.z * 20)}|${Math.round(h.targetX * 4)}|${Math.round(h.targetZ * 4)}|${h.blindedUntil}`;
      if (sig !== h.lastSentSig || nowMs - h.lastSentMs >= 450) {
        h.lastSentSig = sig;
        h.lastSentMs = nowMs;
      }
    }
  }

  private handleNavGrid(msg: Record<string, unknown>) {
    const levelId = Math.trunc(clampNum(msg.levelId, this.roomLevelId, 0, 99));
    const floor = Math.trunc(clampNum(msg.floor, 0, -4, 4));
    const cx = Math.trunc(clampNum(msg.cx, 0, -5000, 5000));
    const cz = Math.trunc(clampNum(msg.cz, 0, -5000, 5000));
    const bitsB64 = typeof msg.bits === "string" ? msg.bits : "";
    if (bitsB64.length < 300 || bitsB64.length > 420 || !BASE64_RE.test(bitsB64)) return;

    const raw = base64UrlDecode(bitsB64.replace(/\+/g, "-").replace(/\//g, "_"));
    if (raw.length !== CHUNK_SIZE * CHUNK_SIZE) return;

    const key = this.navKey(levelId, floor, cx, cz);
    if (!this.navChunks.has(key) && this.navChunks.size >= MAX_NAV_CHUNKS) {
      const oldestKey = this.navChunks.keys().next().value;
      if (oldestKey) this.navChunks.delete(oldestKey);
    }
    // Actualizar grid (si force=true o aún no existe) para reflejar muros construidos por jugadores
    if (!this.navChunks.has(key) || msg.force === true) {
      this.navChunks.set(key, raw);
    }

    if (Array.isArray(msg.doors)) {
      const limit = Math.min(32, msg.doors.length);
      for (let i = 0; i < limit; i++) {
        const d = msg.doors[i] as Record<string, unknown> | null;
        if (!d) continue;
        const id = sanitizeId(d.id, 64);
        if (!id) continue;
        const mx = Number(d.mx);
        const mz = Number(d.mz);
        if (!Number.isFinite(mx) || !Number.isFinite(mz)) continue;
        const existing = this.doors.get(id);
        if (!existing) {
          this.doors.set(id, {
            id,
            levelId,
            floor,
            mx,
            mz,
            open: Boolean(d.open),
            breakHitsLeft: 3,
          });
        }
      }
    }
  }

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
        floor: meta.floor,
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
          floor: Number.isFinite(Number(att.floor)) ? Number(att.floor) : 0,
          x: Number.isFinite(Number(att.x)) ? Number(att.x) : 0,
          y: 0,
          z: Number.isFinite(Number(att.z)) ? Number(att.z) : 0,
          yaw: 0,
          flags: 0,
          hidden: false,
          inDark: false,
          creative: false,
          lastNoiseMs: 0,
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
      floor: 0,
      x: 0,
      y: 0,
      z: 0,
      yaw: 0,
      flags: 0,
      hidden: false,
      inDark: false,
      creative: false,
      lastNoiseMs: 0,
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

    await this.ensureHydrated(initialLevel);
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
    this.startTickLoop();

    // Enviar snapshot autoritativo completo al conectarse (compañeros, Howler Nivel 0 o entidad Nivel 1, tizas, bengalas, latas, humo, puertas)
    const initialHowler = this.roomLevelId === 0 ? this.findNearestHowlerFor(meta.x, meta.z) : null;
    if (this.roomLevelId === 0) {
      this.peerLastHowlerActive.set(server, initialHowler !== null);
    }
    server.send(
      JSON.stringify({
        type: "sector_welcome",
        serverAuth: true,
        peers: Array.from(this.sessions.values())
          .filter((p) => p.userId !== userId)
          .map((p) => ({
            userId: p.userId,
            displayName: p.displayName,
            pose: p.lastPose ? stripRadioTxFlag(p.lastPose) : undefined,
          })),
        ...(this.roomLevelId === 0
          ? {
              howler: initialHowler
                ? this.formatHowlerPayload(initialHowler)
                : { type: "howler_state", serverAuth: true, active: false, levelId: 0 },
            }
          : this.roomLevelId === 1
          ? {
              powerCycle: {
                state: this.l1PowerState,
                cycleId: this.l1PowerCycleId,
                remainingSec: Math.round(this.l1PowerRemainingSec),
              },
              l1Entities: this.formatL1EntitiesPayload(),
            }
          : { entity: this.formatEntityPayload() }),
        chalkMarks: this.chalkMarks.map((m) => ({
          eventKind: "chalk",
          ...m,
        })),
        worldNotes: (() => {
          this.pruneExpiredPlayerNotes();
          return this.worldNotes.map((n) => ({
            eventKind: "note_placed",
            ...n,
          }));
        })(),
        activeFlares: this.activeFlares,
        activeCans: this.activeCans,
        activeSmoke: this.activeSmoke,
        doors: Array.from(this.doors.values())
          .filter((d) => d.open)
          .slice(0, 120)
          .map((d) => ({ doorId: d.id, levelId: d.levelId, isOpen: d.open })),
      })
    );
    this.broadcast({ type: "peer_joined", userId, displayName }, server);

    server.addEventListener("message", (event) => {
      try {
        const raw = String(event.data);
        if (raw.length > MAX_WS_RAW_LEN) return;
        const msg = JSON.parse(raw) as Record<string, unknown>;
        const msgType = String(msg.type ?? "");
        // Seguridad: rechazar estrictamente cualquier comando debug en servidor global Online
        if (msgType.startsWith("debug_") || msgType === "force_power" || msgType === "spawn_entity") {
          return;
        }
        if (msgType === "ping") {
          server.send(JSON.stringify({ type: "pong" }));
        } else if (msgType === "trade_stock_query") {
          const outpostKey = sanitizeId(msg.outpostKey, 80);
          if (outpostKey) {
            const stock = this.getOrInitOutpostStock(outpostKey);
            server.send(JSON.stringify({
              type: "trade_stock_sync",
              outpostKey,
              cycleId: this.l1PowerCycleId,
              stock,
            }));
          }
        } else if (msgType === "trade_request") {
          void this.handleTradeRequest(server, meta, msg);
        } else if (msgType === "barricade_state") {
          const structureId = sanitizeId(msg.structureId, 80);
          if (structureId) {
            const hp = clampNum(msg.hp, 100, 0, 200);
            const maxHp = clampNum(msg.maxHp, 100, 20, 200);
            const destroyed = Boolean(msg.destroyed) || hp <= 0.1;
            this.broadcast({ type: "barricade_state", structureId, hp, maxHp, destroyed, userId }, server);
          }
        } else if (msgType === "radio_stats") {
          server.send(JSON.stringify({ type: "radio_stats", ...this.stats }));
        } else if (msgType === "radio_tune") {
          void this.handleRadioTune(server, meta, msg);
        } else if (msgType === "pose") {
          const safePose = stripRadioTxFlag(msg);
          const lx = Number(msg.x);
          const ly = Number(msg.y);
          const lz = Number(msg.z);
          const yaw = Number(msg.yaw);
          const lvl = Number(msg.levelId);
          const flr = Number(msg.floor);
          const flg = Number(msg.flags);
          if (Number.isFinite(lx)) meta.x = lx;
          if (Number.isFinite(ly)) meta.y = ly;
          if (Number.isFinite(lz)) meta.z = lz;
          if (Number.isFinite(yaw)) meta.yaw = yaw;
          if (Number.isFinite(lvl)) meta.levelId = lvl;
          if (Number.isFinite(flr)) meta.floor = flr;
          if (Number.isFinite(flg)) meta.flags = Math.trunc(flg);
          meta.hidden = Boolean(msg.hidden);
          meta.inDark = Boolean(msg.inDark);
          meta.creative = Boolean(msg.creative);
          meta.lastPose = safePose;
          this.broadcast({ ...safePose, userId, displayName }, server);
        } else if (msgType === "nav_grid") {
          this.handleNavGrid(msg);
        } else if (msgType === "noise_event") {
          const rawKind = typeof msg.noiseType === "string" ? msg.noiseType.trim().toLowerCase() : "walk";
          const spec = HOWLER_NOISE_SPEC[rawKind] ?? HOWLER_NOISE_SPEC.walk;
          const now = Date.now();
          const lastMs = spec.priority >= 4 ? (this.peerHighNoiseMs.get(meta.userId) ?? 0) : meta.lastNoiseMs;
          if (now - lastMs >= spec.minIntervalMs) {
            if (spec.priority >= 4) {
              this.peerHighNoiseMs.set(meta.userId, now);
            } else {
              meta.lastNoiseMs = now;
            }
            const nx = clampNum(msg.x, meta.x, -100000, 100000);
            const nz = clampNum(msg.z, meta.z, -100000, 100000);
            const r = Math.min(spec.radius, Math.max(1, clampNum(msg.radius, spec.radius, 1, spec.radius)));
            if (this.roomLevelId === 0) {
              this.applyNoiseToHowlers({
                type: rawKind in HOWLER_NOISE_SPEC ? rawKind : "walk",
                x: nx,
                z: nz,
                radius: r,
                priority: spec.priority,
                ts: now,
              });
            } else {
              this.emitNoise(nx, nz, r);
            }
          }
        } else if (msgType === "entity_blind") {
          if (this.roomLevelId === 0 && String(msg.source ?? "extinguisher") === "extinguisher") {
            const entityId = sanitizeId(msg.entityId, 64);
            const ox = clampNum(msg.x, meta.x, -100000, 100000);
            const oz = clampNum(msg.z, meta.z, -100000, 100000);
            const dx = clampNum(msg.dirX, Math.sin(meta.yaw), -1.5, 1.5);
            const dz = clampNum(msg.dirZ, -Math.cos(meta.yaw), -1.5, 1.5);
            this.handleHowlerBlind(meta, entityId, ox, oz, dx, dz);
          }
        } else if (msgType === "noise") {
          const now = Date.now();
          if (now - meta.lastNoiseMs >= 220) {
            meta.lastNoiseMs = now;
            const nx = clampNum(msg.x, meta.x, -100000, 100000);
            const nz = clampNum(msg.z, meta.z, -100000, 100000);
            const r = clampNum(msg.radius, 8, 1, 29);
            if (this.roomLevelId === 0) {
              const inferredType = r >= 25 ? "empty_can" : r >= 20 ? "dismantle" : r >= 14 ? "sprint" : r >= 5 ? "walk" : "stealth";
              const spec = HOWLER_NOISE_SPEC[inferredType];
              this.applyNoiseToHowlers({
                type: inferredType,
                x: nx,
                z: nz,
                radius: Math.min(r, spec.radius),
                priority: spec.priority,
                ts: now,
              });
            } else {
              this.emitNoise(nx, nz, r);
            }
          }
        } else if (msgType === "entity_state") {
          // Modo autoritativo en servidor: el servidor ignora estados de entidad enviados por clientes
          return;
        } else if (msgType === "radio_activity") {
          this.handleRadioActivity(server, meta, msg);
        } else if (msgType === "voice_event" || msgType === "world_event") {
          this.handleWorldEvent(server, meta, msg);
        } else if (msgType === "voice_frame") {
          this.handleVoiceFrame(server, meta, msg);
        } else if (msgType === "door_state") {
          const doorId = sanitizeId(msg.doorId, 64);
          const lvlId = Math.trunc(clampNum(msg.levelId, meta.levelId, 0, 99));
          const isOpen = Boolean(msg.isOpen);
          if (doorId) {
            const existing = this.doors.get(doorId);
            if (existing) {
              existing.open = isOpen;
              existing.breakHitsLeft = isOpen ? 0 : 3;
              this.state.waitUntil(this.persistDoorToD1(lvlId, existing.mx, existing.mz, doorId, isOpen));
            } else {
              this.state.waitUntil(this.persistDoorToD1(lvlId, meta.x, meta.z, doorId, isOpen));
            }
            this.broadcast({ ...msg, doorId, levelId: lvlId, isOpen, userId, displayName }, server);
          }
        } else if (
          msgType === "structure_placed" ||
          msgType === "structure_removed" ||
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
      this.peerHighNoiseMs.delete(userId);
      this.clearPairStatesFor(userId);
      this.broadcast({ type: "peer_left", userId }, server);
      if (this.sessions.size === 0) {
        this.stopTickLoop();
      }
    };
    server.addEventListener("close", cleanup);
    server.addEventListener("error", cleanup);

    return new Response(null, { status: 101, webSocket: client });
  }

  private handleWorldEvent(senderWs: WebSocket, sender: PeerMeta, msg: Record<string, unknown>) {
    const kind = String(msg.eventKind ?? "");
    const lvlId = Math.trunc(clampNum(msg.levelId, sender.levelId, 0, 99));

    if (kind === "flare") {
      const fl: ActiveFlare = {
        id: `fl_${Date.now()}_${this.eventSeq++}`,
        levelId: lvlId,
        x: clampNum(msg.x, sender.x, -100000, 100000),
        y: clampNum(msg.y, 1.2, 0.05, 8),
        z: clampNum(msg.z, sender.z, -100000, 100000),
        vx: clampNum(msg.vx, 0, -25, 25),
        vy: clampNum(msg.vy, 2, -20, 20),
        vz: clampNum(msg.vz, 0, -25, 25),
        lifeLeft: clampNum(msg.life, 28, 1, 35),
        grounded: false,
      };
      if (this.activeFlares.length >= MAX_ACTIVE_FLARES) this.activeFlares.shift();
      this.activeFlares.push(fl);
      this.broadcast({ ...msg, eventKind: "flare", id: fl.id, levelId: lvlId, userId: sender.userId, displayName: sender.displayName }, senderWs);
      return;
    }

    if (kind === "can") {
      const c: ActiveCan = {
        id: `cn_${Date.now()}_${this.eventSeq++}`,
        levelId: lvlId,
        x: clampNum(msg.x, sender.x, -100000, 100000),
        y: clampNum(msg.y, 1.2, 0.05, 8),
        z: clampNum(msg.z, sender.z, -100000, 100000),
        vx: clampNum(msg.vx, 0, -25, 25),
        vy: clampNum(msg.vy, 2.5, -20, 20),
        vz: clampNum(msg.vz, 0, -25, 25),
        lifeLeft: 18,
        bounced: false,
      };
      if (this.activeCans.length >= MAX_ACTIVE_CANS) this.activeCans.shift();
      this.activeCans.push(c);
      this.broadcast({ ...msg, eventKind: "can", id: c.id, levelId: lvlId, userId: sender.userId, displayName: sender.displayName }, senderWs);
      return;
    }

    if (kind === "smoke") {
      const ox = clampNum(msg.ox, sender.x, -100000, 100000);
      const oy = clampNum(msg.oy, 1.0, 0.2, 8);
      const oz = clampNum(msg.oz, sender.z, -100000, 100000);
      const fx = clampNum(msg.fx, 0, -1.5, 1.5);
      const fz = clampNum(msg.fz, -1, -1.5, 1.5);
      for (let i = 0; i <= 3; i++) {
        const d = i * 0.85;
        if (this.activeSmoke.length >= MAX_ACTIVE_SMOKE) this.activeSmoke.shift();
        this.activeSmoke.push({
          id: `sm_${Date.now()}_${this.eventSeq++}`,
          levelId: lvlId,
          x: ox + fx * d,
          y: Math.max(0.45, oy - 0.08 * i + (i % 2) * 0.16),
          z: oz + fz * d,
          radius: 0.75,
          maxRadius: 3.1,
          lifeLeft: 6.5,
          maxLife: 6.5,
        });
      }
      // Validación autoritativa de ceguera en el servidor (Howler en Nivel 0, entidad existente en Nivel 1)
      let blindedByServer = false;
      if (this.roomLevelId === 0) {
        blindedByServer = this.handleHowlerBlind(sender, "", ox, oz, fx, fz);
      } else {
        const hitDist = Math.hypot(this.entity.x - (ox + fx * 2.4), this.entity.z - (oz + fz * 2.4));
        const senderDist = Math.hypot(this.entity.x - sender.x, this.entity.z - sender.z);
        blindedByServer = hitDist < 7.2 || senderDist < 6.0;
        if (blindedByServer) {
          this.blindEntity(5.5);
          this.broadcast({ type: "entity_event", kind: "blinded", levelId: lvlId, durationSec: 5.5 });
        }
      }
      this.broadcast(
        { ...msg, eventKind: "smoke", levelId: lvlId, blind: blindedByServer, userId: sender.userId, displayName: sender.displayName },
        senderWs
      );
      return;
    }

    if (kind === "chalk") {
      const id = sanitizeId(msg.id, 64) || `chk_${Date.now()}_${this.eventSeq++}`;
      const onWall = Boolean(msg.onWall);
      const rawSticker = typeof msg.stickerId === "string" ? msg.stickerId.trim().toLowerCase() : "arrow";
      const allowedStickers = new Set(["arrow", "cross", "alert", "exit", "refuge", "dot", "text"]);
      const stickerId = allowedStickers.has(rawSticker) ? rawSticker : "arrow";
      const rawColor = typeof msg.colorId === "string" ? msg.colorId.trim().toLowerCase() : "white";
      const allowedColors = new Set(["white", "yellow", "red"]);
      const colorId = allowedColors.has(rawColor) ? rawColor : "white";
      const rawText = typeof msg.text === "string" ? msg.text.replace(/[\r\n\t]+/g, " ").trim().slice(0, 22) : "";
      const mark: ChalkMarkRecord = {
        id,
        levelId: lvlId,
        floor: Math.trunc(clampNum(msg.floor, sender.floor, -10, 20)),
        x: clampNum(msg.x, sender.x, -100000, 100000),
        y: clampNum(msg.y, 0.04, -20, 60),
        z: clampNum(msg.z, sender.z, -100000, 100000),
        yaw: clampNum(msg.yaw, 0, -Math.PI * 4, Math.PI * 4),
        onWall,
        nx: clampNum(msg.nx, 0, -1, 1),
        ny: clampNum(msg.ny, onWall ? 0 : 1, -1, 1),
        nz: clampNum(msg.nz, 0, -1, 1),
        rotDeg: clampNum(msg.rotDeg, 0, -360, 360),
        stickerId,
        colorId,
        text: rawText,
        authorId: sender.userId,
        createdAt: Date.now(),
      };
      if (!this.chalkMarks.some((m) => m.id === id)) {
        this.chalkMarks.push(mark);
        if (this.chalkMarks.length > MAX_CHALK_MARKS) this.chalkMarks.shift();
        this.state.waitUntil(this.persistChalkToD1(mark));
      }
      this.broadcast({ eventKind: "chalk", ...mark, userId: sender.userId, displayName: sender.displayName }, senderWs);
      return;
    }

    if (kind === "note_placed") {
      const cleanText = this.sanitizeNoteText(msg.text);
      if (!cleanText) return;
      const nowMs = Date.now();
      this.pruneExpiredPlayerNotes(nowMs);
      const id = sanitizeId(msg.id, 64) || `note_${nowMs}_${this.eventSeq++}`;
      const x = clampNum(msg.x, sender.x, -100000, 100000);
      const y = clampNum(msg.y, 0.02, -20, 60);
      const z = clampNum(msg.z, sender.z, -100000, 100000);
      const floor = Math.trunc(clampNum(msg.floor, sender.floor, -10, 20));
      const cx = worldToChunk(x);
      const cz = worldToChunk(z);
      const chunkCount = this.worldNotes.filter(
        (n) => !n.isLore && n.levelId === lvlId && n.floor === floor && worldToChunk(n.x) === cx && worldToChunk(n.z) === cz
      ).length;
      if (chunkCount >= 8) {
        return;
      }
      const note: WorldNoteRecord = {
        id,
        levelId: lvlId,
        floor,
        x,
        y,
        z,
        nx: clampNum(msg.nx, 0, -1, 1),
        ny: clampNum(msg.ny, 1, -1, 1),
        nz: clampNum(msg.nz, 0, -1, 1),
        rotDeg: clampNum(msg.rotDeg, 0, -360, 360),
        text: cleanText,
        authorTag: (typeof msg.authorTag === "string" ? msg.authorTag : sender.displayName || "EXPLORADOR")
          .replace(/<[^>]*>/g, "")
          .trim()
          .slice(0, 20),
        authorId: sender.userId,
        isLore: false,
        createdAt: nowMs,
      };
      if (!this.worldNotes.some((n) => n.id === id)) {
        this.worldNotes.push(note);
        if (this.worldNotes.length > 240) this.worldNotes.shift();
        this.state.waitUntil(this.persistNoteToD1(note));
      }
      this.broadcast({ eventKind: "note_placed", ...note, userId: sender.userId, displayName: sender.displayName }, senderWs);
      return;
    }

    if (kind === "note_removed") {
      const id = sanitizeId(msg.id, 64);
      if (!id) return;
      const idx = this.worldNotes.findIndex((n) => n.id === id && !n.isLore);
      if (idx >= 0) {
        const [removed] = this.worldNotes.splice(idx, 1);
        this.state.waitUntil(this.removeNoteFromD1(removed));
      }
      this.broadcast({ eventKind: "note_removed", id, levelId: lvlId, userId: sender.userId, displayName: sender.displayName }, senderWs);
      return;
    }

    if (kind === "blind") {
      if (this.roomLevelId === 0) {
        this.handleHowlerBlind(sender, "", sender.x, sender.z, Math.sin(sender.yaw), -Math.cos(sender.yaw));
        return;
      }
      // Comprobar distancia real antes de permitir ceguera manual (Nivel 1)
      const senderDist = Math.hypot(this.entity.x - sender.x, this.entity.z - sender.z);
      if (senderDist < 9.5) {
        const dur = clampNum(msg.dur, 5.5, 0.5, 8);
        this.blindEntity(dur);
        this.broadcast({ type: "entity_event", kind: "blinded", levelId: lvlId, durationSec: dur });
      }
      return;
    }

    this.broadcast({ ...msg, userId: sender.userId, displayName: sender.displayName }, senderWs);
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

    const isRadioTx = Boolean(msg.isRadio) && sender.radioEnabled && sender.channelKey.length > 0;
    const inAnomaly = Boolean(msg.inAnomaly);
    const normalizedSeq = ((Math.trunc(seq) % 65536) + 65536) % 65536;

    // La voz también atrae a la entidad en el servidor
    if (Date.now() - sender.lastNoiseMs >= 650) {
      sender.lastNoiseMs = Date.now();
      this.emitNoise(x, z, isRadioTx ? 12 : 15);
    }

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
