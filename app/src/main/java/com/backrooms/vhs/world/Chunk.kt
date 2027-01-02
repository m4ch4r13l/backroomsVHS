package com.backrooms.vhs.world

import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.WorldNote

enum class MaterialId(val id: Int) {
    CARPET(0),
    WALLPAPER(1),
    CEILING_TILE(2),
    BASEBOARD(3),
    WOOD_TRIM(4),
    CONCRETE(5),
    METAL(6),
    PIPE_RUST(7),
    LAMP_EMISSIVE(8),
    LAMP_AMBER(9),
    GLITCH_PORTAL(10),
    CRATE_WOOD(11),
    BARRICADE_WOOD(12),
    ENTITY_BODY(13),
    LAMP_RED(14),
    LAMP_STABLE(15),
    BEACON_GLOW(16),
    FLARE_SOFT(17),
    CARDBOARD(18),
    TOOLBOX_RED(19),
    HAZMAT_SUIT(20),
    HAZMAT_DARK(21),
    CONCRETE_DARK(22),
    CONCRETE_UPPER(23),
    FLOOR_L1_DARK(24),
    FLOOR_L1_MAIN(25),
    FLOOR_L1_UPPER(26),
    PUDDLE(27),
    PARK_STRIPE(28),
    DRIVE_ARROW(29),
    CRATE_BLUE(30),
    STAIR_SIGN_UP(31),
    STAIR_SIGN_DOWN(32),
    NPC_SUIT(33),
    NPC_SKIN(34),
    STAIR_PIT(35),
    HAZMAT_WORN(36),
    PAPER_MATTE(37),
    CLOTH_MATTE(38),
    CHEM_GREEN(39)
}

enum class OfficeModuleType {
    OFFICE_DESK_STRAIGHT,
    OFFICE_DESK_L,
    OFFICE_DESK_CORNER,
    OFFICE_DESK_BRIDGE,
    OFFICE_PEDESTAL,
    CHAIR_SEAT,
    DIVIDER_STRAIGHT,
    DIVIDER_L,
    DIVIDER_T,
    DIVIDER_X
}

enum class OfficeDeskPropKind {
    NONE,
    CRT_LAMP,
    CRT,
    PAPERS,
    BOX_VHS
}

data class OfficePlacement(
    val type: OfficeModuleType,
    val x: Float,
    val z: Float,
    val rotDeg: Float = 0f,
    val mirror: Boolean = false,
    val prop: OfficeDeskPropKind = OfficeDeskPropKind.NONE
)

data class NpcCorpseRenderPose(
    val corpseId: String,
    val x: Float,
    val y: Float,
    val z: Float,
    val yawRad: Float,
    val floor: Int
)

data class LampNode(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val radius: Float,
    val intensity: Float,
    val phase: Float,
    val speed: Float,
    val isRedAnomaly: Boolean = false,
    val isStableRefuge: Boolean = false,
    val flareScale: Float = 1.0f,
    val isBeacon: Boolean = false
)

class CpuMeshBatch(
    val material: MaterialId,
    val vertices: FloatArray,
    val vertexCount: Int
)

class GpuMeshBatch(
    val material: MaterialId,
    val vboId: Int,
    val vertexCount: Int
)

enum class Level0Zone {
    LIMINAL,
    SAFE,
    PILLARS,
    ANOMALY,
    DARK,
    ABANDONED,
    EXIT_STAIRS,
    NOCLIP
}

enum class FixtureState {
    ON,
    FLICKER,
    OFF
}

enum class FixtureKind {
    OFFICE,
    WARM,
    COLD,
    RED
}

enum class DecoPropKind {
    SOFA,
    ARMCHAIR,
    FRIDGE,
    COFFEE_TABLE,
    WATER_COOLER,
    COT,
    CABINET,
    RACK,
    LOCKER,
    DESK,
    CHAIR,
    CRATE,
    BARREL,
    EXTINGUISHER,
    BARRICADE,
    BEACON,
    FAKE_DOOR,
    PILLAR,
    STAIRCASE,
    ANOMALY,
    EXIT_SIGN_FAKE
}

enum class DebrisKind {
    PAPER,
    TRASH_BAG,
    CARDBOARD_FLAT,
    CEILING_TILE,
    CAN,
    STAIN
}

data class WarpedWallSegment(
    val ax: Float,
    val az: Float,
    val bx: Float,
    val bz: Float,
    val type: WallType,
    val height: Float,
    val isDiagonal: Boolean = false,
    val isNoClipWall: Boolean = false
)

data class CeilingFixture(
    val x: Float,
    val y: Float,
    val z: Float,
    val state: FixtureState,
    val kind: FixtureKind
)

data class DecoProp(
    val kind: DecoPropKind,
    val x: Float,
    val y: Float,
    val z: Float,
    val rotY: Float = 0f,
    val tiltX: Float = 0f,
    val tiltZ: Float = 0f,
    val width: Float = 2.4f,
    val height: Float = 2.16f,
    val isNoClip: Boolean = false
)

data class DebrisItem(
    val kind: DebrisKind,
    val x: Float,
    val y: Float,
    val z: Float,
    val rotY: Float,
    val tiltX: Float,
    val tiltZ: Float,
    val sx: Float,
    val sy: Float,
    val sz: Float
)

/**
 * 17x17 warped vertex positions in global world coordinates for seamless chunk borders.
 */
class WarpedFloorGrid(
    val vx: FloatArray,
    val vz: FloatArray
) {
    fun index(lx: Int, lz: Int): Int = lz * (Chunk.CHUNK_SIZE + 1) + lx
    fun xAt(lx: Int, lz: Int): Float = vx[index(lx, lz)]
    fun zAt(lx: Int, lz: Int): Float = vz[index(lx, lz)]
}

class Chunk(
    val chunkX: Int,
    val chunkZ: Int,
    val level: LevelType,
    val cells: Array<Array<ArchitectureCell>>
) {
    val key: Long = chunkKey(chunkX, chunkZ)
    val worldOriginX: Float = chunkX * CHUNK_WORLD_SIZE
    val worldOriginZ: Float = chunkZ * CHUNK_WORLD_SIZE

    val solidColliders: MutableList<AABB> = ArrayList(256)
    val wallColliders: MutableList<AABB> = ArrayList(256)
    val props: MutableList<WorldProp> = ArrayList(48)
    val doors: MutableList<DoorInstance> = ArrayList(24)
    val lamps: MutableList<LampNode> = ArrayList(24)

    // Level 0 warped BSP geometry & liminal dressing (empty for Levels 1 & 2)
    var useLevel0Geometry: Boolean = false
    var level0Zone: Level0Zone = Level0Zone.LIMINAL
    var warpedGrid: WarpedFloorGrid? = null
    val warpedWalls: MutableList<WarpedWallSegment> = ArrayList(256)
    val fixtures: MutableList<CeilingFixture> = ArrayList(12)
    val decoProps: MutableList<DecoProp> = ArrayList(48)
    val debrisItems: MutableList<DebrisItem> = ArrayList(64)

    // Level 1 multi-floor geometry, bidirectional stairs, settlement NPC, and entity spawn info
    var floor: Int = 0
    var isPortalPreview: Boolean = false
    var useLevel1Geometry: Boolean = false
    var level1Zone: Level1Zone? = null
    var level1FloorProfile: Level1FloorProfile? = null
    var stairPortal: StairPortal? = null
    var level1Npc: Level1Npc? = null
    val level1Decos: MutableList<Level1DecoItem> = ArrayList(64)
    val officePlacements: MutableList<OfficePlacement> = ArrayList(64)
    var level1EntitySpawn: Level1EntityKind? = null

    // Post-chunk deterministic TrailEvent marks, lore notes & fallen NPC explorer bodies
    val proceduralChalkMarks: MutableList<ChalkMark> = ArrayList(8)
    val proceduralLoreNotes: MutableList<WorldNote> = ArrayList(4)
    val proceduralNpcCorpses: MutableList<NpcCorpseRenderPose> = ArrayList(2)

    @Volatile
    var dirtyMesh: Boolean = true

    @Volatile
    var cpuBatches: List<CpuMeshBatch> = emptyList()

    var gpuBatches: List<GpuMeshBatch> = emptyList()

    fun rebuildColliders() {
        solidColliders.clear()
        solidColliders.addAll(wallColliders)
        val halfDoor = DoorInstance.DOOR_WIDTH * 0.5f
        for (prop in props) {
            if (prop.type == PropType.DOOR_WALL) {
                val a = prop.aabb
                if (prop.alongX) {
                    val leftMaxX = (a.centerX - halfDoor).coerceAtLeast(a.minX)
                    val rightMinX = (a.centerX + halfDoor).coerceAtMost(a.maxX)
                    solidColliders.add(AABB(a.minX, a.minY, a.minZ, leftMaxX, a.maxY, a.maxZ))
                    solidColliders.add(AABB(rightMinX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ))
                } else {
                    val topMaxZ = (a.centerZ - halfDoor).coerceAtLeast(a.minZ)
                    val botMinZ = (a.centerZ + halfDoor).coerceAtMost(a.maxZ)
                    solidColliders.add(AABB(a.minX, a.minY, a.minZ, a.maxX, a.maxY, topMaxZ))
                    solidColliders.add(AABB(a.minX, a.minY, botMinZ, a.maxX, a.maxY, a.maxZ))
                }
            } else if (prop.isSolid) {
                solidColliders.add(prop.aabb)
            }
        }
    }

    companion object {
        const val CHUNK_SIZE = 16
        const val CELL_SIZE = 2.5f
        const val WALL_THICKNESS = 0.20f
        const val HALF_WALL = WALL_THICKNESS * 0.5f
        const val CHUNK_WORLD_SIZE = CHUNK_SIZE * CELL_SIZE // 40m x 40m

        fun chunkKey(cx: Int, cz: Int): Long {
            return (cx.toLong() shl 32) or (cz.toLong() and 0xFFFFFFFFL)
        }

        fun worldToChunkCoord(value: Float): Int {
            return kotlin.math.floor(value / CHUNK_WORLD_SIZE).toInt()
        }

        fun worldToCellCoord(value: Float): Int {
            return kotlin.math.floor(value / CELL_SIZE).toInt()
        }
    }
}
