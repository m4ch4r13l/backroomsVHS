package com.backrooms.vhs.network

import com.backrooms.vhs.game.InventorySlot
import com.backrooms.vhs.game.InventoryState

/**
 * Snapshot del estado autoritativo del jugador guardado en Cloudflare D1.
 */
data class CloudRespawnBase(
    val level: String,
    val x: Float,
    val z: Float
)

data class ServerPlayerState(
    val userId: String,
    val displayName: String,
    val isLinked: Boolean,
    val currentLevel: String,
    val posX: Float,
    val posY: Float,
    val posZ: Float,
    val respawnBase: CloudRespawnBase? = null,
    val inventory: InventoryState,
    val inventoryVersion: Int
)

/**
 * Respuesta de autenticación de Invitado o vinculación con Google.
 */
data class AuthSessionResponse(
    val token: String,
    val userId: String,
    val displayName: String,
    val isLinked: Boolean,
    val recovered: Boolean,
    val state: ServerPlayerState
)

/**
 * Estructura registrada en chunk_deltas con propietario (anti-cheat en servidor).
 */
data class ServerStructureEntry(
    val id: String,
    val ownerId: String,
    val type: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val rotY: Float,
    val alongX: Boolean
)

data class ServerStorageBoxEntry(
    val boxId: String,
    val ownerId: String,
    val slots: List<InventorySlot>,
    val version: Int
)

/**
 * Delta persistente de un chunk descargado desde Cloudflare D1.
 */
data class ChunkDeltaSnapshot(
    val level: String,
    val chunkX: Int,
    val chunkZ: Int,
    val structures: List<ServerStructureEntry> = emptyList(),
    val openDoors: Map<String, Boolean> = emptyMap(),
    val lootedProps: Set<String> = emptySet(),
    val storageBoxes: List<ServerStorageBoxEntry> = emptyList()
)

/**
 * Recompensa generada y validada por el Worker tras LOOT_PROP.
 */
data class ServerLootReward(
    val itemType: String,
    val amount: Int
)

/**
 * Intenciones enviadas a POST /inventory/action (nunca el estado final).
 */
sealed class InventoryActionIntent(val actionName: String) {
    abstract val level: String
    abstract val expectedVersion: Int

    data class LootProp(
        override val level: String,
        override val expectedVersion: Int,
        val chunkX: Int,
        val chunkZ: Int,
        val propId: String
    ) : InventoryActionIntent("LOOT_PROP")

    data class Craft(
        override val level: String,
        override val expectedVersion: Int,
        val recipeId: String
    ) : InventoryActionIntent("CRAFT")

    data class BuildStructure(
        override val level: String,
        override val expectedVersion: Int,
        val chunkX: Int,
        val chunkZ: Int,
        val structureId: String,
        val structureType: String,
        val x: Float,
        val y: Float,
        val z: Float,
        val rot: Float,
        val consumeMode: String = "ITEM" // "ITEM" o "RESOURCES"
    ) : InventoryActionIntent("BUILD_STRUCTURE")

    data class DismantleStructure(
        override val level: String,
        override val expectedVersion: Int,
        val chunkX: Int,
        val chunkZ: Int,
        val structureId: String
    ) : InventoryActionIntent("DISMANTLE_STRUCTURE")

    data class BoxTransfer(
        override val level: String,
        override val expectedVersion: Int,
        val boxId: String,
        val direction: String, // "TO_BOX" | "TO_PLAYER"
        val fromIdx: Int,
        val toIdx: Int?,
        val expectedBoxVersion: Int
    ) : InventoryActionIntent("BOX_TRANSFER")
}

/**
 * Respuesta autoritativa del Worker para operaciones de inventario.
 */
data class InventoryActionResult(
    val ok: Boolean,
    val code: String = if (ok) "OK" else "ERROR",
    val message: String = "",
    val inventory: InventoryState? = null,
    val inventoryVersion: Int? = null,
    val rewards: List<ServerLootReward> = emptyList(),
    val boxSlots: List<InventorySlot>? = null,
    val boxVersion: Int? = null,
    val structure: ServerStructureEntry? = null,
    val requiresUpdate: Boolean = false
)

/**
 * Listener para mensajes en tiempo real del Durable Object SectorRoom (4x4 chunks).
 */
interface SectorRoomListener {
    fun onSectorConnected(roomKey: String)
    fun onSectorMessage(jsonPayload: String)
    fun onSectorDisconnected(reason: String)
}

/**
 * Contrato agnóstico de sincronización con el backend (Cloudflare Worker real o Mock local).
 */
interface WorldSyncClient {
    val isRemoteConfigured: Boolean
    val backendLabel: String

    suspend fun createGuestSession(displayName: String): Result<AuthSessionResponse>
    suspend fun linkGoogleAccount(token: String, idToken: String): Result<AuthSessionResponse>
    suspend fun fetchMyState(token: String): Result<ServerPlayerState>
    suspend fun saveMyState(
        token: String,
        level: String,
        posX: Float,
        posY: Float,
        posZ: Float,
        respawnBase: CloudRespawnBase? = null
    ): Result<Boolean>
    suspend fun fetchChunkDelta(token: String, level: String, chunkX: Int, chunkZ: Int): Result<ChunkDeltaSnapshot>
    suspend fun saveDoorState(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        doorId: String,
        isOpen: Boolean
    ): Result<Boolean>
    suspend fun executeInventoryAction(token: String, intent: InventoryActionIntent): InventoryActionResult

    fun connectSectorRoom(
        token: String,
        level: String,
        chunkX: Int,
        chunkZ: Int,
        listener: SectorRoomListener
    )
    fun sendSectorMessage(jsonPayload: String)
    fun disconnectSectorRoom()
}

/**
 * Excepción específica cuando X-App-Version no cumple el requisito del nivel (HTTP 426).
 */
class AppVersionRequiredException(message: String) : Exception(message)
