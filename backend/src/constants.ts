import type { L1TradeOfferDef } from "./types";

// --- Constantes de juego espejadas con Android (Inventory.kt / CraftingRecipes.kt) ---

export const TOTAL_PLAYER_SLOTS = 20;
export const STORAGE_CRATE_SLOTS = 15;
export const REGION_CHUNKS = 4; // 4x4 chunks por Durable Object SectorRoom
export const SERVER_APP_VERSION = "1.8.9";
export const GLOBAL_EXIT_CHUNK_DISTANCE = 100;

export const LEVEL1_TRADE_OFFERS: Record<string, L1TradeOfferDef> = {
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

// Versión mínima por nivel (permite añadir niveles futuros sin migrar D1)
export const LEVEL_MIN_VERSION: Record<string, string> = {
  "0": "1.0.0",
  "1": "1.0.0",
  "2": "1.0.0",
  // Ejemplo futuro: "3": "1.4.0"
};

export const HOTBAR_SLOT_COUNT = 5;

export const MAX_STACK: Record<string, number> = {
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

export const BUILD_COSTS: Record<string, Record<string, number>> = {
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

export const RECIPES: Record<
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

export const PROXIMITY_RADIUS = 24.0;
export const PROXIMITY_HYSTERESIS_EXIT = 25.5; // +1.5 m para evitar parpadeo en el borde
export const MAX_WS_RAW_LEN = 6144;
export const MAX_VOICE_B64_LEN = 1600;
export const FLAG_RUNNING = 2;
export const FLAG_CROUCHING = 4;
export const FLAG_FLASHLIGHT = 16;
export const FLAG_RADIO_TX = 64;
export const OPEN_MIN_MHZ = 88.0;
export const OPEN_MAX_MHZ = 108.0;
export const OPEN_STEP_MHZ = 0.5;
export const OPEN_TUNE_MIN_INTERVAL_MS = 250;
export const OPEN_TUNE_WINDOW_MS = 5000;
export const OPEN_TUNE_MAX_PER_WINDOW = 8;
export const PRIVATE_TUNE_MIN_INTERVAL_MS = 1000;
export const PRIVATE_TUNE_WINDOW_MS = 15000;
export const PRIVATE_TUNE_MAX_PER_WINDOW = 4;
export const BASE64_RE = /^[A-Za-z0-9+/=]+$/;
export const PRIVATE_CODE_RE = /^\d{6}$/;

// Constantes de simulación autoritativa (espejadas con EntityAI.kt / Chunk.kt / BackroomsRenderer.kt)
export const CELL_SIZE = 2.5;
export const CHUNK_SIZE = 16;
export const CHUNK_WORLD_SIZE = CELL_SIZE * CHUNK_SIZE; // 40m
export const TICK_INTERVAL_MS = 100; // 10 Hz
export const MAX_ACTIVE_FLARES = 32;
export const MAX_ACTIVE_CANS = 32;
export const MAX_ACTIVE_SMOKE = 36;
export const MAX_CHALK_MARKS = 300;
export const MAX_NAV_CHUNKS = 160;
export const MAX_NOISE_EVENTS = 32;

export const NAV_BLOCK_N = 1;
export const NAV_BLOCK_S = 2;
export const NAV_BLOCK_E = 4;
export const NAV_BLOCK_W = 8;
export const NAV_SAFE = 16;

// Ordinals espejados con EntityBehavior en EntityAI.kt
export const BEH_PATROL = 0;
export const BEH_INVESTIGATE = 1;
export const BEH_CHASE = 2;
export const BEH_SEARCH_LAST_SEEN = 3;
export const BEH_BREAK_DOOR = 4;
export const BEH_STUNNED = 5;

export const DOOR_HIT_INTERVAL_SEC = 1.35;

export const HOWLER_CONFIG = {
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

export const HOWLER_NOISE_SPEC: Record<string, { radius: number; priority: number; minIntervalMs: number }> = {
  stealth: { radius: 2.5, priority: 1, minIntervalMs: 300 },
  walk: { radius: 8.0, priority: 2, minIntervalMs: 240 },
  sprint: { radius: 18.0, priority: 3, minIntervalMs: 200 },
  dismantle: { radius: 22.0, priority: 4, minIntervalMs: 120 },
  empty_can: { radius: 29.0, priority: 5, minIntervalMs: 90 },
};

