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


import type { Env, UserRow } from "./src/types";
import { GLOBAL_EXIT_CHUNK_DISTANCE, SERVER_APP_VERSION, STORAGE_CRATE_SLOTS } from "./src/constants";
import { requireAuth, signSessionToken, verifyGoogleIdToken } from "./src/auth";
import { checkLevelVersionGate, formatUserState, getUserRow, json, loadChunkDelta, saveChunkDelta } from "./src/db";
import { defaultStarterInventory, handleInventoryAction, sanitizeSlots } from "./src/inventory";

export type { Env } from "./src/types";
export { SectorRoom } from "./src/sectorRoom";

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

