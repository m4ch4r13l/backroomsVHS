package com.backrooms.vhs.network

import com.backrooms.vhs.game.CraftingRecipes
import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.LootTable
import com.backrooms.vhs.game.STORAGE_CRATE_SLOTS
import com.backrooms.vhs.game.SlotOps
import com.backrooms.vhs.game.fromCloudJson
import com.backrooms.vhs.world.LevelType
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor

/**
 * Fábrica que elige automáticamente el cliente Cloudflare real cuando BuildConfig.CLOUDFLARE_WORKER_URL
 * está configurado en .env / Secrets, o el respaldo local sin fricción si aún no se ha desplegado.
 */
object WorldSyncClientFactory {
    val BASE_URL: String = BuildConfig.CLOUDFLARE_WORKER_URL

    fun create(): WorldSyncClient {
        val cleaned = BASE_URL.trim().trimEnd('/')
        val configured = cleaned.isNotEmpty() &&
            !cleaned.equals("UNCONFIGURED", ignoreCase = true) &&
            (cleaned.startsWith("https://") || cleaned.startsWith("http://"))
        return if (configured) {
            CloudflareSyncClient(baseUrl = cleaned)
        } else {
            LocalMockSyncClient()
        }
    }
}

/**
 * Cliente real conectado a Cloudflare Workers + D1 + Durable Objects (SectorRoom 4×4 chunks)
 * usando OkHttp (REST + WebSocket) con fallback transparente si el servidor no está accesible.
 */
class CloudflareSyncClient(
    private val baseUrl: String,
    private val appVersion: String = BuildConfig.VERSION_NAME,
    private val fallback: LocalMockSyncClient = LocalMockSyncClient()
) : WorldSyncClient {

    override val isRemoteConfigured: Boolean = true
    override val backendLabel: String = "Nube sincronizada"

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var sectorWs: WebSocket? = null

    private fun buildHeaders(token: String?): Request.Builder {
        val b = Request.Builder()
            .header("X-App-Version", appVersion)
            .header("Accept", "application/json")
        if (!token.isNullOrBlank()) {
            b.header("Authorization", "Bearer $token")
        }
        return b
    }

    override suspend fun createGuestSession(displayName: String): Result<AuthSessionResponse> =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("displayName", displayName)
                val req = buildHeaders(null)
                    .url("$baseUrl/auth/guest")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception(parseErrorMessage(raw, "Error al iniciar sesión (${resp.code})")))
                    }
                    val obj = JSONObject(raw)
                    val inv = InventoryState.fromCloudJson(obj.optJSONObject("inventory"))
                    val userId = obj.getString("userId")
                    val name = obj.optString("displayName", displayName)
                    val version = obj.optInt("inventoryVersion", 1)
                    Result.success(
                        AuthSessionResponse(
                            token = obj.getString("token"),
                            userId = userId,
                            displayName = name,
                            isLinked = obj.optBoolean("isLinked", false),
                            recovered = false,
                            state = ServerPlayerState(
                                userId = userId,
                                displayName = name,
                                isLinked = false,
                                currentLevel = "0",
                                posX = 20f,
                                posY = 0f,
                                posZ = 20f,
                                inventory = inv,
                                inventoryVersion = version
                            )
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(Exception("Sin conexión con Cloudflare: ${e.message ?: "verifica tu internet"}"))
            }
        }

    override suspend fun linkGoogleAccount(token: String, idToken: String): Result<AuthSessionResponse> =
        withContext(Dispatchers.IO) {
            try {
                val payload = JSONObject().put("idToken", idToken)
                val req = buildHeaders(token)
                    .url("$baseUrl/auth/link-google")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .build()
                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception(parseErrorMessage(raw, "No se pudo vincular con Google (${resp.code})")))
                    }
                    val obj = JSONObject(raw)
                    val stateObj = obj.optJSONObject("state") ?: JSONObject()
                    val playerState = parsePlayerState(stateObj)
                    Result.success(
                        AuthSessionResponse(
                            token = obj.getString("token"),
                            userId = playerState.userId,
                            displayName = playerState.displayName,
                            isLinked = true,
                            recovered = obj.optBoolean("recovered", false),
                            state = playerState
                        )
                    )
                }
            } catch (e: Exception) {
                Result.failure(Exception("Sin conexión con el servidor para vincular Google"))
            }
        }

    override suspend fun fetchMyState(token: String): Result<ServerPlayerState> =
        withContext(Dispatchers.IO) {
            try {
                val req = buildHeaders(token)
                    .url("$baseUrl/me/state")
                    .get()
                    .build()
                http.newCall(req).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (resp.code == 426) {
                        return@withContext Result.failure(
                            AppVersionRequiredException(parseErrorMessage(raw, "Actualiza la app para continuar"))
                        )
                    }
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(Exception(parseErrorMessage(raw, "Error al sincronizar (${resp.code})")))
                    }
                    Result.success(parsePlayerState(JSONObject(raw)))
                }
            } catch (e: Exception) {
                Result.failure(Exception("Sin conexión con Cloudflare: ${e.message ?: "verifica tu internet"}"))
            }
        }

    override suspend fun saveMyState(
        token: String,
        level: String,
        posX: Float,
        posY: Float,
        posZ: Float,
        respawnBase: CloudRespawnBase?
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("level", level)
                .put("posX", posX.toDouble())
                .put("posY", posY.toDouble())
                .put("posZ", posZ.toDouble())
            if (respawnBase != null) {
                payload.put(
                    "respawnBase",
                    JSONObject()
                        .put("level", respawnBase.level)
                        .put("x", respawnBase.x.toDouble())
                        .put("z", respawnBase.z.toDouble())
                )
            }
            val req = buildHeaders(token)
                .url("$baseUrl/me/state")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) Result.success(true)
                else Result.failure(Exception("No se pudo guardar posición (${resp.code})"))
            }
        } catch (e: Exception) {
            fallback.saveMyState(token, level, posX, posY, posZ, respawnBase)
        }
    }

    override suspend fun fetchChunkDelta(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int
    ): Result<ChunkDeltaSnapshot> = withContext(Dispatchers.IO) {
        try {
            val req = buildHeaders(token)
                .url("$baseUrl/chunk/delta?level=$level&chunkX=$chunkX&chunkZ=$chunkZ")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 426) {
                    return@withContext Result.failure(
                        AppVersionRequiredException(parseErrorMessage(raw, "Actualiza la app para entrar a este nivel"))
                    )
                }
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(Exception(parseErrorMessage(raw, "Error de delta (${resp.code})")))
                }
                val root = JSONObject(raw)
                val delta = root.optJSONObject("delta") ?: JSONObject()
                val structures = ArrayList<ServerStructureEntry>()
                val structArr = delta.optJSONArray("structures")
                if (structArr != null) {
                    for (i in 0 until structArr.length()) {
                        val s = structArr.optJSONObject(i) ?: continue
                        structures.add(
                            ServerStructureEntry(
                                id = s.optString("id"),
                                ownerId = s.optString("ownerId"),
                                type = s.optString("type"),
                                x = s.optDouble("x", 0.0).toFloat(),
                                y = s.optDouble("y", 0.0).toFloat(),
                                z = s.optDouble("z", 0.0).toFloat(),
                                rotY = s.optDouble("rotY", 0.0).toFloat(),
                                alongX = s.optBoolean("alongX", true)
                            )
                        )
                    }
                }
                val doors = HashMap<String, Boolean>()
                val doorsObj = delta.optJSONObject("doors")
                if (doorsObj != null) {
                    val keys = doorsObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        doors[k] = doorsObj.optBoolean(k, false)
                    }
                }
                val looted = HashSet<String>()
                val lootArr = delta.optJSONArray("lootedProps")
                if (lootArr != null) {
                    for (i in 0 until lootArr.length()) looted.add(lootArr.optString(i))
                }
                val boxes = ArrayList<ServerStorageBoxEntry>()
                val boxesArr = root.optJSONArray("storageBoxes")
                if (boxesArr != null) {
                    for (i in 0 until boxesArr.length()) {
                        val b = boxesArr.optJSONObject(i) ?: continue
                        boxes.add(
                            ServerStorageBoxEntry(
                                boxId = b.optString("boxId"),
                                ownerId = b.optString("ownerId"),
                                slots = SlotOps.slotsFromJsonArray(b.optJSONArray("slots"), STORAGE_CRATE_SLOTS),
                                version = b.optInt("version", 1)
                            )
                        )
                    }
                }
                Result.success(ChunkDeltaSnapshot(level, chunkX, chunkZ, structures, doors, looted, boxes))
            }
        } catch (e: Exception) {
            fallback.fetchChunkDelta(token, level, chunkX, chunkZ)
        }
    }

    override suspend fun saveDoorState(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        doorId: String,
        isOpen: Boolean
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val payload = JSONObject()
                .put("level", level)
                .put("chunkX", chunkX)
                .put("chunkZ", chunkZ)
                .put("doorId", doorId)
                .put("isOpen", isOpen)
            val req = buildHeaders(token)
                .url("$baseUrl/chunk/delta")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) Result.success(true)
                else Result.failure(Exception("No se pudo guardar puerta (${resp.code})"))
            }
        } catch (e: Exception) {
            fallback.saveDoorState(token, level, chunkX, chunkZ, doorId, isOpen)
        }
    }

    override suspend fun executeInventoryAction(
        token: String,
        intent: InventoryActionIntent
    ): InventoryActionResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject()
                .put("action", intent.actionName)
                .put("level", intent.level)
                .put("expectedVersion", intent.expectedVersion)

            when (intent) {
                is InventoryActionIntent.LootProp -> {
                    body.put("chunkX", intent.chunkX)
                        .put("chunkZ", intent.chunkZ)
                        .put("propId", intent.propId)
                }
                is InventoryActionIntent.Craft -> {
                    body.put("recipeId", intent.recipeId)
                }
                is InventoryActionIntent.BuildStructure -> {
                    body.put("chunkX", intent.chunkX)
                        .put("chunkZ", intent.chunkZ)
                        .put("structureId", intent.structureId)
                        .put("structureType", intent.structureType)
                        .put("x", intent.x.toDouble())
                        .put("y", intent.y.toDouble())
                        .put("z", intent.z.toDouble())
                        .put("rot", intent.rot.toDouble())
                        .put("consumeMode", intent.consumeMode)
                }
                is InventoryActionIntent.DismantleStructure -> {
                    body.put("chunkX", intent.chunkX)
                        .put("chunkZ", intent.chunkZ)
                        .put("structureId", intent.structureId)
                }
                is InventoryActionIntent.BoxTransfer -> {
                    body.put("boxId", intent.boxId)
                        .put("direction", intent.direction)
                        .put("fromIdx", intent.fromIdx)
                        .put("toIdx", intent.toIdx ?: JSONObject.NULL)
                        .put("expectedBoxVersion", intent.expectedBoxVersion)
                }
            }

            val req = buildHeaders(token)
                .url("$baseUrl/inventory/action")
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()

            http.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (resp.code == 426) {
                    return@withContext InventoryActionResult(
                        ok = false,
                        code = "UPDATE_REQUIRED",
                        message = parseErrorMessage(raw, "Actualiza la app para continuar"),
                        requiresUpdate = true
                    )
                }
                val obj = if (raw.isNotBlank()) JSONObject(raw) else JSONObject()
                val stateObj = obj.optJSONObject("state")
                val invObj = obj.optJSONObject("inventory") ?: stateObj?.optJSONObject("inventory")
                val inv = if (invObj != null) InventoryState.fromCloudJson(invObj) else null
                val invVer = when {
                    obj.has("inventoryVersion") -> obj.optInt("inventoryVersion")
                    stateObj != null && stateObj.has("inventoryVersion") -> stateObj.optInt("inventoryVersion")
                    else -> null
                }
                val rewards = ArrayList<ServerLootReward>()
                val rewardsArr = obj.optJSONArray("rewards")
                if (rewardsArr != null) {
                    for (i in 0 until rewardsArr.length()) {
                        val r = rewardsArr.optJSONObject(i) ?: continue
                        rewards.add(ServerLootReward(r.optString("type"), r.optInt("amount", 1)))
                    }
                }
                val boxSlotsArr = obj.optJSONArray("boxSlots")
                val boxSlots = if (boxSlotsArr != null) {
                    SlotOps.slotsFromJsonArray(boxSlotsArr, STORAGE_CRATE_SLOTS)
                } else null
                val boxVer = if (obj.has("boxVersion")) obj.optInt("boxVersion") else null

                val structObj = obj.optJSONObject("structure")
                val structure = structObj?.let { s ->
                    ServerStructureEntry(
                        id = s.optString("id"),
                        ownerId = s.optString("ownerId"),
                        type = s.optString("type"),
                        x = s.optDouble("x", 0.0).toFloat(),
                        y = s.optDouble("y", 0.0).toFloat(),
                        z = s.optDouble("z", 0.0).toFloat(),
                        rotY = s.optDouble("rotY", 0.0).toFloat(),
                        alongX = s.optBoolean("alongX", true)
                    )
                }

                InventoryActionResult(
                    ok = resp.isSuccessful && obj.optBoolean("ok", false),
                    code = obj.optString("code", if (resp.isSuccessful) "OK" else "CONFLICT"),
                    message = obj.optString("message", if (resp.isSuccessful) "" else "Sincronizado con el servidor"),
                    inventory = inv,
                    inventoryVersion = invVer,
                    rewards = rewards,
                    boxSlots = boxSlots,
                    boxVersion = boxVer,
                    structure = structure
                )
            }
        } catch (e: Exception) {
            InventoryActionResult(
                ok = false,
                code = "NETWORK_ERROR",
                message = "Sin conexión con el servidor"
            )
        }
    }

    override fun connectSectorRoom(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        listener: SectorRoomListener
    ) {
        disconnectSectorRoom()
        val roomKey = "level:$level"
        val wsScheme = if (baseUrl.startsWith("https://")) "wss://" else "ws://"
        val hostPart = baseUrl.removePrefix("https://").removePrefix("http://")
        val wsUrl = "$wsScheme$hostPart/sector/ws?level=$level&chunkX=$chunkX&chunkZ=$chunkZ"
        val req = buildHeaders(token).url(wsUrl).build()

        sectorWs = http.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                listener.onSectorConnected(roomKey)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                listener.onSectorMessage(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                listener.onSectorDisconnected(reason.ifBlank { "Sala cerrada" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                listener.onSectorDisconnected(t.message ?: "Error de conexión de sector")
            }
        })
    }

    override fun sendSectorMessage(jsonPayload: String) {
        sectorWs?.send(jsonPayload)
    }

    override fun disconnectSectorRoom() {
        sectorWs?.close(1000, "Leaving sector")
        sectorWs = null
    }

    private fun parsePlayerState(obj: JSONObject): ServerPlayerState {
        val respawnObj = obj.optJSONObject("respawnBase")
        val respawnBase = if (respawnObj != null && respawnObj.has("x") && respawnObj.has("z")) {
            CloudRespawnBase(
                level = respawnObj.optString("level", obj.optString("currentLevel", "0")),
                x = respawnObj.optDouble("x", 20.0).toFloat(),
                z = respawnObj.optDouble("z", 20.0).toFloat()
            )
        } else null
        return ServerPlayerState(
            userId = obj.optString("userId"),
            displayName = obj.optString("displayName", "Explorador"),
            isLinked = obj.optBoolean("isLinked", false),
            currentLevel = obj.optString("currentLevel", "0"),
            posX = obj.optDouble("posX", 20.0).toFloat(),
            posY = obj.optDouble("posY", 0.0).toFloat(),
            posZ = obj.optDouble("posZ", 20.0).toFloat(),
            respawnBase = respawnBase,
            inventory = InventoryState.fromCloudJson(obj.optJSONObject("inventory")),
            inventoryVersion = obj.optInt("inventoryVersion", 1)
        )
    }

    private fun parseErrorMessage(raw: String, fallback: String): String {
        return try {
            JSONObject(raw).optString("error").ifBlank {
                JSONObject(raw).optString("message").ifBlank { fallback }
            }
        } catch (_: Exception) {
            fallback
        }
    }
}

/**
 * Respaldo local con las mismas reglas anti-cheat en memoria (dueño único en cofres,
 * 100% de reembolso al desmontar y control de versión) para que el juego funcione
 * sin errores mientras se despliega el Worker de Cloudflare o sin conexión.
 */
class LocalMockSyncClient : WorldSyncClient {
    override val isRemoteConfigured: Boolean = false
    override val backendLabel: String = "Respaldo Local"

    private var userId: String = "local-${UUID.randomUUID().toString().take(8)}"
    private var displayName: String = "Explorador"
    private var isLinked: Boolean = false
    private var inventory: InventoryState = InventoryState()
    private var inventoryVersion: Int = 1

    private var currentLevel: String = "0"
    private var posX: Float = 20f
    private var posY: Float = 0f
    private var posZ: Float = 20f
    private var respawnBase: CloudRespawnBase? = null
    private val doorsByChunk = ConcurrentHashMap<String, MutableMap<String, Boolean>>()

    private val lootedByChunk = ConcurrentHashMap<String, MutableSet<String>>()
    private val structuresByChunk = ConcurrentHashMap<String, MutableList<ServerStructureEntry>>()
    private val boxSlotsById = ConcurrentHashMap<String, Pair<String, MutableList<InventorySlot>>>()
    private val boxVersions = ConcurrentHashMap<String, Int>()
    private val actionMutex = kotlinx.coroutines.sync.Mutex()

    private fun chunkKey(level: String, cx: Int, cz: Int) = "$level:$cx:$cz"

    private fun snapshotState() = ServerPlayerState(
        userId = userId,
        displayName = displayName,
        isLinked = isLinked,
        currentLevel = currentLevel,
        posX = posX,
        posY = posY,
        posZ = posZ,
        respawnBase = respawnBase,
        inventory = inventory,
        inventoryVersion = inventoryVersion
    )

    override suspend fun createGuestSession(displayName: String): Result<AuthSessionResponse> {
        val name = displayName.trim().ifBlank { "Explorador-${userId.takeLast(4).uppercase()}" }
        this.displayName = name
        val state = snapshotState()
        return Result.success(
            AuthSessionResponse(
                token = "local-guest-token",
                userId = userId,
                displayName = name,
                isLinked = false,
                recovered = false,
                state = state
            )
        )
    }

    override suspend fun linkGoogleAccount(token: String, idToken: String): Result<AuthSessionResponse> {
        return Result.failure(
            Exception("Configura CLOUDFLARE_WORKER_URL en Secrets (.env) para vincular tu cuenta con Google.")
        )
    }

    override suspend fun fetchMyState(token: String): Result<ServerPlayerState> {
        return Result.success(snapshotState())
    }

    override suspend fun saveMyState(
        token: String,
        level: String,
        posX: Float,
        posY: Float,
        posZ: Float,
        respawnBase: CloudRespawnBase?
    ): Result<Boolean> {
        this.currentLevel = level
        this.posX = posX
        this.posY = posY
        this.posZ = posZ
        if (respawnBase != null) this.respawnBase = respawnBase
        return Result.success(true)
    }

    override suspend fun fetchChunkDelta(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int
    ): Result<ChunkDeltaSnapshot> {
        val key = chunkKey(level, chunkX, chunkZ)
        return Result.success(
            ChunkDeltaSnapshot(
                level = level,
                chunkX = chunkX,
                chunkZ = chunkZ,
                structures = structuresByChunk[key]?.toList().orEmpty(),
                openDoors = doorsByChunk[key]?.toMap().orEmpty(),
                lootedProps = lootedByChunk[key]?.toSet().orEmpty()
            )
        )
    }

    override suspend fun saveDoorState(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        doorId: String,
        isOpen: Boolean
    ): Result<Boolean> {
        val key = chunkKey(level, chunkX, chunkZ)
        doorsByChunk.getOrPut(key) { ConcurrentHashMap() }[doorId] = isOpen
        return Result.success(true)
    }

    override suspend fun executeInventoryAction(
        token: String,
        intent: InventoryActionIntent
    ): InventoryActionResult {
        actionMutex.lock()
        try {
            if (intent.expectedVersion != inventoryVersion) {
                return InventoryActionResult(
                    ok = false,
                    code = "VERSION_CONFLICT",
                    message = "Sincronizado con el servidor",
                    inventory = inventory,
                    inventoryVersion = inventoryVersion
                )
            }

            return when (intent) {
            is InventoryActionIntent.LootProp -> {
                val key = chunkKey(intent.level, intent.chunkX, intent.chunkZ)
                val set = lootedByChunk.getOrPut(key) { mutableSetOf() }
                if (!set.add(intent.propId)) {
                    return InventoryActionResult(
                        ok = false,
                        code = "ALREADY_LOOTED",
                        message = "Sincronizado con el servidor",
                        inventory = inventory,
                        inventoryVersion = inventoryVersion
                    )
                }
                val lvl = LevelType.entries.firstOrNull { it.id.toString() == intent.level } ?: LevelType.LEVEL_0
                val entries = LootTable.roll(lvl, intent.propId.hashCode().toLong() xor 199807L)
                var next = inventory
                val rewards = ArrayList<ServerLootReward>()
                for (e in entries) {
                    next = next.addItem(e.item, e.amount, e.batteryPct)
                    rewards.add(ServerLootReward(e.item.name, e.amount))
                }
                inventory = next
                inventoryVersion++
                InventoryActionResult(true, "OK", "", inventory, inventoryVersion, rewards)
            }

            is InventoryActionIntent.Craft -> {
                val recipe = CraftingRecipes.findById(intent.recipeId)
                    ?: return InventoryActionResult(false, "UNKNOWN_RECIPE", "Receta desconocida", inventory, inventoryVersion)
                if (recipe.isFlashlightRecharge) {
                    val result = inventory.rechargeFlashlight()
                        ?: return InventoryActionResult(
                            false,
                            "INSUFFICIENT_RESOURCES",
                            "Necesitas una Lámpara descargada y 1× Pila / Celda",
                            inventory,
                            inventoryVersion
                        )
                    inventory = result.first
                    inventoryVersion++
                    return InventoryActionResult(true, "OK", "", inventory, inventoryVersion)
                }
                if (recipe.output == ItemType.CROWBAR && inventory.hasCrowbar) {
                    return InventoryActionResult(false, "ALREADY_OWNED", "Ya llevas una Palanca", inventory, inventoryVersion)
                }
                if (!inventory.canAfford(recipe.cost)) {
                    return InventoryActionResult(false, "INSUFFICIENT_RESOURCES", "Sincronizado con el servidor", inventory, inventoryVersion)
                }
                inventory = inventory.consumeItems(recipe.cost).addItem(recipe.output, recipe.outputAmount)
                inventoryVersion++
                InventoryActionResult(true, "OK", "", inventory, inventoryVersion)
            }

            is InventoryActionIntent.BuildStructure -> {
                val item = ItemType.fromIdOrLegacy(intent.structureType)
                    ?: return InventoryActionResult(false, "INVALID", "Estructura inválida", inventory, inventoryVersion)
                val nextInv = when {
                    intent.consumeMode == "ITEM" && inventory.itemCount(item) >= 1 -> inventory.consumeItem(item, 1)
                    inventory.canAfford(item.buildCost) -> inventory.consumeItems(item.buildCost)
                    else -> return InventoryActionResult(false, "INSUFFICIENT_RESOURCES", "Sincronizado con el servidor", inventory, inventoryVersion)
                }
                val alongX = abs(cos(Math.toRadians(intent.rot.toDouble()))) >= 0.5
                val rec = ServerStructureEntry(
                    id = intent.structureId,
                    ownerId = userId,
                    type = item.name,
                    x = intent.x,
                    y = intent.y,
                    z = intent.z,
                    rotY = intent.rot,
                    alongX = alongX
                )
                val key = chunkKey(intent.level, intent.chunkX, intent.chunkZ)
                structuresByChunk.getOrPut(key) { mutableListOf() }.add(rec)
                if (item == ItemType.BASE_CRATE) {
                    boxSlotsById[rec.id] = userId to InventoryState.emptySlotList(STORAGE_CRATE_SLOTS).toMutableList()
                    boxVersions[rec.id] = 1
                }
                inventory = nextInv
                inventoryVersion++
                InventoryActionResult(true, "OK", "", inventory, inventoryVersion, structure = rec)
            }

            is InventoryActionIntent.DismantleStructure -> {
                val key = chunkKey(intent.level, intent.chunkX, intent.chunkZ)
                val list = structuresByChunk[key]
                val idx = list?.indexOfFirst { it.id == intent.structureId } ?: -1
                if (list == null || idx < 0) {
                    return InventoryActionResult(false, "NOT_FOUND", "Sincronizado con el servidor", inventory, inventoryVersion)
                }
                val target = list[idx]
                if (target.ownerId != userId) {
                    return InventoryActionResult(false, "FORBIDDEN", "Solo el dueño puede desmontar esto", inventory, inventoryVersion)
                }
                val item = ItemType.fromIdOrLegacy(target.type)
                val cost = item?.buildCost.orEmpty()
                list.removeAt(idx)
                boxSlotsById.remove(target.id)
                boxVersions.remove(target.id)
                inventory = inventory.refundItems(cost)
                inventoryVersion++
                InventoryActionResult(true, "OK", "", inventory, inventoryVersion)
            }

            is InventoryActionIntent.BoxTransfer -> {
                val entry = boxSlotsById[intent.boxId]
                    ?: return InventoryActionResult(false, "NOT_FOUND", "Caja no encontrada", inventory, inventoryVersion)
                if (entry.first != userId) {
                    return InventoryActionResult(false, "FORBIDDEN", "Solo el dueño puede abrir esta caja", inventory, inventoryVersion)
                }
                val curBoxVer = boxVersions[intent.boxId] ?: 1
                if (curBoxVer != intent.expectedBoxVersion) {
                    return InventoryActionResult(
                        ok = false,
                        code = "VERSION_CONFLICT",
                        message = "Sincronizado con el servidor",
                        inventory = inventory,
                        inventoryVersion = inventoryVersion,
                        boxSlots = entry.second.toList(),
                        boxVersion = curBoxVer
                    )
                }
                val (nextFrom, nextTo) = if (intent.direction == "TO_BOX") {
                    SlotOps.transferSlot(inventory.slots, entry.second, intent.fromIdx, intent.toIdx)
                } else {
                    SlotOps.transferSlot(entry.second, inventory.slots, intent.fromIdx, intent.toIdx)
                }
                val nextPlayer = if (intent.direction == "TO_BOX") nextFrom else nextTo
                val nextBox = (if (intent.direction == "TO_BOX") nextTo else nextFrom).toMutableList()
                boxSlotsById[intent.boxId] = entry.first to nextBox
                val nextBoxVer = curBoxVer + 1
                boxVersions[intent.boxId] = nextBoxVer
                inventory = inventory.copy(slots = nextPlayer)
                inventoryVersion++
                InventoryActionResult(true, "OK", "", inventory, inventoryVersion, boxSlots = nextBox.toList(), boxVersion = nextBoxVer)
            }
            }
        } finally {
            actionMutex.unlock()
        }
    }

    override fun connectSectorRoom(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        listener: SectorRoomListener
    ) {
        listener.onSectorConnected("level:$level (local)")
    }

    override fun sendSectorMessage(jsonPayload: String) = Unit
    override fun disconnectSectorRoom() = Unit
}
