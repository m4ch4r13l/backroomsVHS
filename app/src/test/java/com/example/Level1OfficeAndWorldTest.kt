package com.example

import com.backrooms.vhs.render.OfficeModuleMeshFactory
import com.backrooms.vhs.world.Level1PowerState
import com.backrooms.vhs.world.Level1WorldGenerator
import com.backrooms.vhs.world.Level1Zone
import com.backrooms.vhs.world.OfficeModuleType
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
    fun split3RoomsPopulatesModularOffices() {
        val gen = Level1WorldGenerator(seed = 199807L, minExitDist = 2)
        var foundOffice = false
        for (cx in -6..6) {
            for (cz in -6..6) {
                if (gen.getZone(cx, cz, 0) == Level1Zone.SPLIT_3_ROOMS) {
                    val chunk = gen.generateChunk(cx, cz, floor = 0, isPortalPreview = false, powerState = Level1PowerState.LIGHT_ON)
                    if (chunk.officePlacements.isNotEmpty()) {
                        foundOffice = true
                        break
                    }
                }
            }
            if (foundOffice) break
        }
        assertTrue("Expected at least one SPLIT_3_ROOMS chunk with modular officePlacements", foundOffice)
    }
}
