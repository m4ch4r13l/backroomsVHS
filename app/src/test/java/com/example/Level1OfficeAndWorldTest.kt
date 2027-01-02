package com.example

import com.backrooms.vhs.render.OfficeModuleMeshFactory
import com.backrooms.vhs.world.Chunk
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.Level1WorldGenerator
import com.backrooms.vhs.world.Level1Zone
import com.backrooms.vhs.world.OfficeModuleType
import com.backrooms.vhs.world.WallType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class Level1OfficeAndWorldTest {

    @Test
    fun officeModuleMeshesAreGroundedAndValid() {
        val factory = OfficeModuleMeshFactory()
        for (type in OfficeModuleType.entries) {
            val stats = factory.buildCpuStats(type, mirror = false)
            assertTrue("minY must be 0.0 for ${type.name}, got ${stats.minY}", abs(stats.minY) < 0.0005f)
            assertTrue("maxY must be positive for ${type.name}", stats.maxY > 0.1f)
            assertTrue("triangleCount must be > 0 for ${type.name}", stats.triangleCount > 0)
        }
        val mirroredL = factory.buildCpuStats(OfficeModuleType.OFFICE_DESK_L, mirror = true)
        assertTrue("Mirrored L desk minY must be 0.0", abs(mirroredL.minY) < 0.0005f)
        assertTrue("Mirrored L desk tris > 0", mirroredL.triangleCount > 0)
    }

    @Test
    fun level1StairsAreStrictlyBidirectionalWithoutFloorCollisions() {
        val gen = Level1WorldGenerator(seed = 199807L, minExitDist = 2)
        for (cx in -12..12) {
            for (cz in -12..12) {
                val c0 = gen.getStairConnection(cx, cz, 0)
                val c1 = gen.getStairConnection(cx, cz, 1)
                val cm1 = gen.getStairConnection(cx, cz, -1)

                if (c0 != null && c0.targetFloor == 1) {
                    assertNotNull("Floor +1 missing return stair at ($cx,$cz)", c1)
                    assertEquals(0, c1!!.targetFloor)
                }
                if (c0 != null && c0.targetFloor == -1) {
                    assertNotNull("Floor -1 missing return stair at ($cx,$cz)", cm1)
                    assertEquals(0, cm1!!.targetFloor)
                }
                if (cm1 != null) {
                    assertNotNull("Floor 0 missing downward stair at ($cx,$cz)", c0)
                    assertEquals(-1, c0!!.targetFloor)
                }
                if (c1 != null) {
                    assertNotNull("Floor 0 missing upward stair at ($cx,$cz)", c0)
                    assertEquals(1, c0!!.targetFloor)
                }
            }
        }
    }

    @Test
    fun split3RoomsHasVariedTopologiesSizesOfficeModulesAndFullConnectivity() {
        val gen = Level1WorldGenerator(seed = 199807L, minExitDist = 2)
        val seenTopologies = HashSet<Int>()
        val seenRoomShapes = HashSet<String>()
        val seenOfficeModules = HashSet<OfficeModuleType>()
        var splitChunksChecked = 0

        for (cx in -12..12) {
            for (cz in -12..12) {
                if (gen.getZone(cx, cz, 0) != Level1Zone.SPLIT_3_ROOMS) continue
                splitChunksChecked++

                val layout = gen.computeSplit3RoomsLayout(cx, cz, 0)
                seenTopologies.add(layout.topology)
                assertEquals(3, layout.rooms.size)

                // Exact 256-cell partition (zero gaps, zero overlap)
                val covered = BooleanArray(Chunk.CHUNK_SIZE * Chunk.CHUNK_SIZE)
                for (r in layout.rooms) {
                    seenRoomShapes.add("${r.widthCells}x${r.depthCells}")
                    for (lx in r.x0 until r.x1) {
                        for (lz in r.z0 until r.z1) {
                            val idx = lz * Chunk.CHUNK_SIZE + lx
                            assertTrue("Overlapping room cell ($lx,$lz) at chunk ($cx,$cz)", !covered[idx])
                            covered[idx] = true
                        }
                    }
                }
                assertTrue("Uncovered cells in SPLIT_3_ROOMS at ($cx,$cz)", covered.all { it })

                // Generate full chunk and verify BFS connectivity across all 256 cells
                val chunk = gen.generateChunk(cx, cz, floor = 0, isPortalPreview = false, powerState = Level1PowerState.LIGHT_ON)
                for (op in chunk.officePlacements) {
                    assertTrue("Office placement coordinates must be finite", op.x.isFinite() && op.z.isFinite() && op.rotDeg.isFinite())
                    seenOfficeModules.add(op.type)
                }

                val visited = BooleanArray(Chunk.CHUNK_SIZE * Chunk.CHUNK_SIZE)
                val queue = ArrayDeque<Pair<Int, Int>>()
                queue.add(0 to 0)
                visited[0] = true
                var reached = 0
                while (queue.isNotEmpty()) {
                    val (lx, lz) = queue.removeFirst()
                    reached++
                    val cell = chunk.cells[lx][lz]
                    if (lx + 1 < Chunk.CHUNK_SIZE && cell.east != WallType.SOLID) {
                        val nIdx = lz * Chunk.CHUNK_SIZE + (lx + 1)
                        if (!visited[nIdx]) { visited[nIdx] = true; queue.add((lx + 1) to lz) }
                    }
                    if (lx - 1 >= 0 && cell.west != WallType.SOLID) {
                        val nIdx = lz * Chunk.CHUNK_SIZE + (lx - 1)
                        if (!visited[nIdx]) { visited[nIdx] = true; queue.add((lx - 1) to lz) }
                    }
                    if (lz + 1 < Chunk.CHUNK_SIZE && cell.south != WallType.SOLID) {
                        val nIdx = (lz + 1) * Chunk.CHUNK_SIZE + lx
                        if (!visited[nIdx]) { visited[nIdx] = true; queue.add(lx to (lz + 1)) }
                    }
                    if (lz - 1 >= 0 && cell.north != WallType.SOLID) {
                        val nIdx = (lz - 1) * Chunk.CHUNK_SIZE + lx
                        if (!visited[nIdx]) { visited[nIdx] = true; queue.add(lx to (lz - 1)) }
                    }
                }
                assertEquals("All 256 cells must be mutually reachable in SPLIT_3_ROOMS ($cx,$cz)", 256, reached)
            }
        }

        assertTrue("Expected >= 25 SPLIT_3_ROOMS chunks in scan, got $splitChunksChecked", splitChunksChecked >= 25)
        assertTrue("Expected all 6 topologies, got ${seenTopologies.size}", seenTopologies.size == 6)
        assertTrue("Expected >= 12 distinct room dimensions, got ${seenRoomShapes.size}", seenRoomShapes.size >= 12)
        assertTrue("Expected OFFICE_DESK_L to appear", OfficeModuleType.OFFICE_DESK_L in seenOfficeModules)
        assertTrue("Expected OFFICE_DESK_BRIDGE to appear", OfficeModuleType.OFFICE_DESK_BRIDGE in seenOfficeModules)
        assertTrue("Expected OFFICE_DESK_CORNER to appear", OfficeModuleType.OFFICE_DESK_CORNER in seenOfficeModules)
        assertTrue("Expected OFFICE_DESK_STRAIGHT to appear", OfficeModuleType.OFFICE_DESK_STRAIGHT in seenOfficeModules)
    }
}
