import type { Env, InventorySlot, InventoryState, ItemStack, StorageBoxRow, UserRow } from "./types";
import {
  BUILD_COSTS, HOTBAR_SLOT_COUNT, MAX_STACK, RECIPES,
  STORAGE_CRATE_SLOTS, TOTAL_PLAYER_SLOTS
} from "./constants";
import { getUserRow, json, loadChunkDelta, saveChunkDelta } from "./db";

export function normalizeItemType(raw: string): string | null {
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

export function normalizeStructureType(raw: string): string {
  return normalizeItemType(raw) ?? raw.trim().toUpperCase();
}

export function sanitizeSlots(rawSlots: unknown, expectedSize: number): InventorySlot[] {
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

export function sanitizeInventory(raw: unknown): InventoryState {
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

// --- Inventario puro espejado con SlotOps en Android ---

export function emptySlots(count: number): InventorySlot[] {
  return Array.from({ length: count }, (_, index) => ({ index, item: null }));
}

export function defaultStarterInventory(): InventoryState {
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

export function itemCount(slots: InventorySlot[], type: string): number {
  let total = 0;
  for (const s of slots) {
    if (s.item && s.item.type === type) total += s.item.count;
  }
  return total;
}

export function canAfford(slots: InventorySlot[], cost: Record<string, number>): boolean {
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (!type || itemCount(slots, type) < amount) return false;
  }
  return true;
}

export function insertionOrder(size: number, preferBackpack: boolean): number[] {
  const order: number[] = [];
  if (preferBackpack && size === TOTAL_PLAYER_SLOTS) {
    for (let i = HOTBAR_SLOT_COUNT; i < size; i++) order.push(i);
    for (let i = 0; i < HOTBAR_SLOT_COUNT; i++) order.push(i);
  } else {
    for (let i = 0; i < size; i++) order.push(i);
  }
  return order;
}

export function insertStackFirst(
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

export function removeAmount(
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

export function consumeCost(slots: InventorySlot[], cost: Record<string, number>): InventorySlot[] {
  let out = slots;
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (type && amount > 0) out = removeAmount(out, type, amount);
  }
  return out;
}

export function refundCost(slots: InventorySlot[], cost: Record<string, number>): InventorySlot[] {
  let out = slots;
  for (const [rawType, amount] of Object.entries(cost)) {
    const type = normalizeItemType(rawType);
    if (type && amount > 0) out = insertStackFirst(out, type, amount, undefined, false);
  }
  return out;
}

export function transferSlot(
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
export function hash32(input: string): number {
  let h = 2166136261 >>> 0;
  for (let i = 0; i < input.length; i++) {
    h ^= input.charCodeAt(i);
    h = Math.imul(h, 16777619) >>> 0;
  }
  return h >>> 0;
}

export function rollServerLoot(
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

export async function handleInventoryAction(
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

