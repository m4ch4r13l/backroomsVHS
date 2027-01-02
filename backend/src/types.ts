// Shared TypeScript types & interfaces for Backrooms VHS backend

export interface Env {
  DB: D1Database;
  SECTOR_ROOM: DurableObjectNamespace;
  JWT_SECRET: string;
  GOOGLE_WEB_CLIENT_ID: string;
  GLOBAL_SEED?: string;
  MIN_APP_VERSION?: string;
  RADIO_SALT?: string;
}

export interface SessionPayload {
  sub: string; // userId (UUID)
  name: string;
  linked: boolean;
  iat: number;
  exp: number;
}

export interface ItemStack {
  type: string;
  count: number;
  maxStack: number;
  batteryPct?: number;
}

export interface InventorySlot {
  index: number;
  item: ItemStack | null;
}

export interface InventoryState {
  slots: InventorySlot[];
  selectedHotbarIndex: number;
  hasInitializedRun?: boolean;
  hasCrowbar: boolean;
  vhsTapesFound: number[];
  vhsTapesPlayed: number[];
}

export interface StructureRecord {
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

export interface ChalkMarkRecord {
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

export interface WorldNoteRecord {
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

export interface ChunkDeltaData {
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

export interface UserRow {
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

export interface StorageBoxRow {
  box_id: string;
  owner_id: string;
  level: string;
  chunk_x: number;
  chunk_z: number;
  slots_json: string;
  version: number;
  updated_at: number;
}

export type L1PowerState = "LIGHT_ON" | "FLICKER" | "BLACKOUT";
export type L1Species = "FACELING" | "SKIN_STEALER" | "HOUND" | "SMILER";

export interface L1TradeOfferDef {
  id: string;
  inputs: Record<string, number>;
  outputs: Record<string, number>;
  stockPerCycle: number;
}

export interface ServerL1Entity {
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

export type RadioBand = "OPEN" | "PRIVATE";

export interface PeerMeta {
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

export interface RadioAuditStats {
  sentRadioFrames: number;
  sentProximityFrames: number;
  droppedFreqMismatch: number;
  dedupedAsProximity: number;
}

export interface ActiveFlare {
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

export interface ActiveCan {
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

export interface ActiveSmoke {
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

export interface ServerDoor {
  id: string;
  levelId: number;
  floor: number;
  mx: number;
  mz: number;
  open: boolean;
  breakHitsLeft: number;
}

export interface ServerNoise {
  x: number;
  z: number;
  radius: number;
  ttl: number;
}

export interface GridPt {
  gx: number;
  gz: number;
}

export interface ServerEntityState {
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

export type HowlerStateName = "PATROL" | "INVESTIGATE_NOISE" | "CHASE" | "BLINDED";

export interface ServerHowlerNoise {
  type: string;
  x: number;
  z: number;
  radius: number;
  priority: number;
  ts: number;
}

export interface ServerHowlerState {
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

export interface SectorSpawnTracker {
  evalTimerSec: number;
  cooldownSec: number;
}

