package com.backrooms.vhs.world

enum class WallType {
    OPEN,
    SOLID,
    DOORWAY,
    WINDOW_GRATE,
    GLITCH_PORTAL,
    ARMORED_EXIT
}

enum class Direction(val dx: Int, val dz: Int) {
    NORTH(0, -1),
    SOUTH(0, 1),
    EAST(1, 0),
    WEST(-1, 0)
}

enum class RoomType {
    SOLID_VOID,
    CORRIDOR,
    OFFICE_HALL,
    SUPPLY_ROOM,
    MAINTENANCE,
    STORAGE,
    TRANSITION_ROOM,
    PIPE_TUNNEL,
    OUTPOST,
    DARK_VAULT,
    ANOMALY_CHAMBER
}

class ArchitectureCell(
    val localX: Int,
    val localZ: Int,
    var north: WallType = WallType.OPEN,
    var south: WallType = WallType.OPEN,
    var east: WallType = WallType.OPEN,
    var west: WallType = WallType.OPEN,
    var ceilingHeight: Float = 3.10f,
    var hasColumn: Boolean = false,
    var columnHalfSize: Float = 0.22f,
    var hasCeilingLamp: Boolean = false,
    var isRedAnomalyLamp: Boolean = false,
    var isStableLamp: Boolean = false,
    var lampFlickerPhase: Float = 0f,
    var lampFlickerSpeed: Float = 0.0f,
    var isDarkZone: Boolean = false,
    var zoneType: ZoneType = ZoneType.LIMINAL,
    var hasBeamX: Boolean = false,
    var hasBeamZ: Boolean = false,
    var hasPipesNorth: Boolean = false,
    var hasPipesSouth: Boolean = false,
    var hasPipesEast: Boolean = false,
    var hasPipesWest: Boolean = false,
    var hasCeilingPipe: Boolean = false,
    var hasSupplyContainer: Boolean = false,
    var hasDoorFrame: Boolean = false,
    var roomType: RoomType = RoomType.CORRIDOR
) {
    fun getWall(dir: Direction): WallType = when (dir) {
        Direction.NORTH -> north
        Direction.SOUTH -> south
        Direction.EAST -> east
        Direction.WEST -> west
    }
}
