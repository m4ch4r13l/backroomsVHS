package com.example

import com.backrooms.vhs.world.Level0MeshBuilder
import com.backrooms.vhs.world.Level0WorldGenerator
import com.backrooms.vhs.world.Level0Zone
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Level0WorldGeneratorTest {

    @Test
    fun spawnChunkBuildsCleanMeshesAndNonClippingDebris() {
        val gen = Level0WorldGenerator(seed = 199807L, minExitDist = 2)
        val chunk = gen.generateChunk(0, 0)
        assertTrue("Spawn chunk should have props", chunk.props.isNotEmpty())
        assertTrue("Spawn chunk should have lamps", chunk.lamps.isNotEmpty())

        for (d in chunk.debrisItems) {
            val hitsWall = chunk.wallColliders.any { wc ->
                d.x >= wc.minX - 0.10f && d.x <= wc.maxX + 0.10f &&
                    d.z >= wc.minZ - 0.10f && d.z <= wc.maxZ + 0.10f
            }
            assertFalse("Debris (${d.kind}) should not clip inside a wallCollider", hitsWall)
        }

        val batches = Level0MeshBuilder.buildChunkMeshes(chunk)
        assertTrue("Level0MeshBuilder should emit non-empty batches", batches.isNotEmpty())
    }

    @Test
    fun exitStairsAndNoclipCentersRemainAccessible() {
        val gen = Level0WorldGenerator(seed = 199807L, minExitDist = 2)
        var checkedExit = false
        for (cx in -12..12) {
            for (cz in -12..12) {
                val z = gen.classifyChunkZone(cx, cz)
                if (z == Level0Zone.EXIT_STAIRS || z == Level0Zone.NOCLIP) {
                    val chunk = gen.generateChunk(cx, cz)
                    val cxWorld = chunk.worldOriginX + 20f
                    val czWorld = chunk.worldOriginZ + 20f
                    val blockedCenter = chunk.wallColliders.any { wc ->
                        cxWorld >= wc.minX && cxWorld <= wc.maxX &&
                            czWorld >= wc.minZ && czWorld <= wc.maxZ
                    }
                    assertFalse("Center of $z at ($cx,$cz) should not be blocked by wallCollider", blockedCenter)
                    checkedExit = true
                    break
                }
            }
            if (checkedExit) break
        }
        assertTrue("Expected at least one EXIT_STAIRS or NOCLIP chunk in scan", checkedExit)
    }
}
