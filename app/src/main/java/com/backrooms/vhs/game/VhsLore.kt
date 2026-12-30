package com.backrooms.vhs.game

import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.Level0WorldGenerator
import com.backrooms.vhs.world.Level0Zone
import kotlin.math.atan2
import kotlin.math.hypot

data class VhsTapeRecord(
    val id: Int,
    val code: String,
    val title: String,
    val logText: String
)

data class ExitHint(
    val found: Boolean,
    val zoneLabel: String,
    val directionLabel: String,
    val distanceMeters: Int,
    val chunkX: Int,
    val chunkZ: Int,
    val angleRad: Float
)

object VhsLore {
    val tapes: List<VhsTapeRecord> = listOf(
        VhsTapeRecord(
            id = 0,
            code = "REC-01 / 1996",
            title = "ZUMBIENDO EN AMARILLO",
            logText = "Si encuentras una sala con luz cálida y una lámpara estable, quédate ahí. La alfombra húmeda no mata; la oscuridad sin batería sí."
        ),
        VhsTapeRecord(
            id = 1,
            code = "REC-02 / 1997",
            title = "NO MIRES LAS PUERTAS SUELTAS",
            logText = "Las puertas flotantes no llevan a oficinas. Forzarlas abre interferencias en la cinta y te arroja lejos de tu base."
        ),
        VhsTapeRecord(
            id = 2,
            code = "REC-03 / 1997",
            title = "PROTOCOLO DE SILENCIO",
            logText = "La cosa escucha pasos rápidos y puertas golpeadas. Apaga la linterna, agáchate junto a un escritorio o locker y lanza una lata al pasillo opuesto."
        ),
        VhsTapeRecord(
            id = 3,
            code = "REC-04 / 1998",
            title = "SEÑALES FALSAS DE EXIT",
            logText = "Ignora los letreros verdes pegados en muros cerrados. Solo las escaleras reales de servicio bajan al Nivel 1."
        ),
        VhsTapeRecord(
            id = 4,
            code = "REC-05 / 1998",
            title = "MURO QUE RESPIRA",
            logText = "Algunos objetos quedan incrustados en las paredes por fallos del espacio. Examínalos rápido y sal antes de que la estática suba."
        )
    )

    fun tapeForId(id: Int): VhsTapeRecord = tapes.firstOrNull { it.id == id } ?: tapes.first()

    /**
     * Scans deterministically around the player's chunk using Level0WorldGenerator.pickZone
     * to locate the closest EXIT_STAIRS or NOCLIP chunk beyond minExitDist.
     */
    fun findNearestExit(
        seed: Long,
        minExitDist: Int,
        playerX: Float,
        playerZ: Float
    ): ExitHint {
        val gen = Level0WorldGenerator(seed, minExitDist)
        val pcx = Chunk.worldToChunkCoord(playerX)
        val pcz = Chunk.worldToChunkCoord(playerZ)
        val startRing = maxOf(0, minExitDist - hypot(pcx.toDouble(), pcz.toDouble()).toInt() - 1)
        val maxRing = startRing + 38

        for (ring in startRing..maxRing) {
            var bestDist = Float.MAX_VALUE
            var bestCx = 0
            var bestCz = 0
            var bestZone: Level0Zone? = null
            for (dx in -ring..ring) {
                for (dz in -ring..ring) {
                    if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dz)) != ring) continue
                    val cx = pcx + dx
                    val cz = pcz + dz
                    val z = gen.classifyChunkZone(cx, cz)
                    if (z == Level0Zone.EXIT_STAIRS || z == Level0Zone.NOCLIP) {
                        val wx = (cx + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                        val wz = (cz + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                        val d = hypot(wx - playerX, wz - playerZ)
                        if (d < bestDist) {
                            bestDist = d
                            bestCx = cx
                            bestCz = cz
                            bestZone = z
                        }
                    }
                }
            }
            if (bestZone != null) {
                val wx = (bestCx + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                val wz = (bestCz + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                val vx = wx - playerX
                val vz = wz - playerZ
                val ang = atan2(vx, -vz)
                return ExitHint(
                    found = true,
                    zoneLabel = if (bestZone == Level0Zone.EXIT_STAIRS) "EXIT_STAIRS" else "NOCLIP",
                    directionLabel = cardinalFromVector(vx, vz),
                    distanceMeters = bestDist.toInt(),
                    chunkX = bestCx,
                    chunkZ = bestCz,
                    angleRad = ang
                )
            }
        }
        return ExitHint(false, "SIN SEÑAL", "---", 0, 0, 0, 0f)
    }

    /**
     * Locates the nearest genuine Level 0 EXIT_STAIRS chunk (→ Level 1) beyond minExitDist
     * so the Creative/Developer menu can teleport straight to it for transition testing.
     */
    fun findNearestLevel0ExitStairs(
        seed: Long,
        minExitDist: Int,
        playerX: Float,
        playerZ: Float
    ): ExitHint {
        val gen = Level0WorldGenerator(seed, minExitDist)
        val pcx = Chunk.worldToChunkCoord(playerX)
        val pcz = Chunk.worldToChunkCoord(playerZ)
        val startRing = maxOf(0, minExitDist - hypot(pcx.toDouble(), pcz.toDouble()).toInt() - 1)
        val maxRing = startRing + 64

        for (ring in startRing..maxRing) {
            var bestDist = Float.MAX_VALUE
            var bestCx = 0
            var bestCz = 0
            var found = false
            for (dx in -ring..ring) {
                for (dz in -ring..ring) {
                    if (maxOf(kotlin.math.abs(dx), kotlin.math.abs(dz)) != ring) continue
                    val cx = pcx + dx
                    val cz = pcz + dz
                    if (gen.classifyChunkZone(cx, cz) == Level0Zone.EXIT_STAIRS) {
                        val wx = (cx + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                        val wz = (cz + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                        val d = hypot(wx - playerX, wz - playerZ)
                        if (d < bestDist) {
                            bestDist = d
                            bestCx = cx
                            bestCz = cz
                            found = true
                        }
                    }
                }
            }
            if (found) {
                val wx = (bestCx + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                val wz = (bestCz + 0.5f) * Chunk.CHUNK_WORLD_SIZE
                val vx = wx - playerX
                val vz = wz - playerZ
                return ExitHint(
                    found = true,
                    zoneLabel = "EXIT_STAIRS",
                    directionLabel = cardinalFromVector(vx, vz),
                    distanceMeters = bestDist.toInt(),
                    chunkX = bestCx,
                    chunkZ = bestCz,
                    angleRad = atan2(vx, -vz)
                )
            }
        }
        return ExitHint(false, "SIN SEÑAL", "---", 0, 0, 0, 0f)
    }

    private fun cardinalFromVector(vx: Float, vz: Float): String {
        val deg = ((Math.toDegrees(atan2(vx.toDouble(), (-vz).toDouble())) + 360.0) % 360.0)
        return when {
            deg < 22.5 || deg >= 337.5 -> "N"
            deg < 67.5 -> "NE"
            deg < 112.5 -> "E"
            deg < 157.5 -> "SE"
            deg < 202.5 -> "S"
            deg < 247.5 -> "SO"
            deg < 292.5 -> "O"
            else -> "NO"
        }
    }
}
