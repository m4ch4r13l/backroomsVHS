package com.example

import com.backrooms.vhs.render.FurnitureMeshFactory
import com.backrooms.vhs.render.FurnitureModelId
import com.backrooms.vhs.render.OfficeModuleMeshFactory
import com.backrooms.vhs.world.OfficeModuleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class FurnitureMeshFactoryTest {

    @Test
    fun allSixRedesignedFurnitureModelsAreGroundedValidAndWithinMobileBudget() {
        for (id in FurnitureModelId.entries) {
            val stats = FurnitureMeshFactory.buildCpuStats(id)
            assertTrue("minY must be 0.0 for ${id.name}, got ${stats.minY}", abs(stats.minY) < 0.0005f)
            assertTrue("maxY must be positive for ${id.name}", stats.maxY > 0.04f)
            assertEquals("All triangles must have unit finite face normals for ${id.name}", 0, stats.invalidNormalCount)
            assertTrue("partCount must be > 0 for ${id.name}", stats.partCount > 0)

            val (minTris, maxTris) = if (id == FurnitureModelId.GURNEY) {
                320 to 460
            } else {
                120 to 380
            }
            assertTrue(
                "Triangle count for ${id.name} (${stats.triangleCount}) must stay within [$minTris..$maxTris]",
                stats.triangleCount in minTris..maxTris
            )
        }
    }

    @Test
    fun dimensionsMatchExistingWorldCollidersAndFlatTops() {
        val sofa = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.SOFA_SEAT)
        assertTrue("SOFA_SEAT width ~1.64m", (sofa.maxX - sofa.minX) in 1.55f..1.70f)
        assertTrue("SOFA_SEAT depth ~0.80m", (sofa.maxZ - sofa.minZ) in 0.72f..0.90f)
        assertTrue("SOFA_SEAT height ~0.88m", sofa.maxY in 0.80f..0.95f)

        val armchair = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.ARMCHAIR_SEAT)
        assertTrue("ARMCHAIR_SEAT width ~0.90m", (armchair.maxX - armchair.minX) in 0.84f..0.96f)
        assertTrue("ARMCHAIR_SEAT depth ~0.78m", (armchair.maxZ - armchair.minZ) in 0.72f..0.88f)
        assertTrue("ARMCHAIR_SEAT height ~0.88m", armchair.maxY in 0.80f..0.95f)

        val chair = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.CHAIR_SEAT)
        assertTrue("CHAIR_SEAT width ~0.48m", (chair.maxX - chair.minX) in 0.40f..0.54f)
        assertTrue("CHAIR_SEAT depth ~0.50m", (chair.maxZ - chair.minZ) in 0.40f..0.56f)
        assertTrue("CHAIR_SEAT height ~0.86m", chair.maxY in 0.78f..0.94f)

        val gurney = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.GURNEY)
        assertTrue("GURNEY length ~1.80m", (gurney.maxX - gurney.minX) in 1.68f..1.90f)
        assertTrue("GURNEY width ~0.78m", (gurney.maxZ - gurney.minZ) in 0.70f..0.86f)
        assertTrue("GURNEY raised head height ~1.00m", gurney.maxY in 0.88f..1.08f)

        val table = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.CAMP_TABLE)
        assertTrue("CAMP_TABLE width ~1.76m", (table.maxX - table.minX) in 1.68f..1.84f)
        assertTrue("CAMP_TABLE depth ~0.84m", (table.maxZ - table.minZ) in 0.78f..0.94f)
        assertTrue("CAMP_TABLE flat top height ~0.82m", table.maxY in 0.78f..0.86f)

        val mat = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.CAMP_MAT)
        assertTrue("CAMP_MAT length ~1.9-2.0m with flat straps", (mat.maxX - mat.minX) in 1.80f..2.10f)
        assertTrue("CAMP_MAT width ~0.86m", (mat.maxZ - mat.minZ) in 0.78f..0.94f)
        assertTrue("CAMP_MAT pillow height ~0.15m", mat.maxY in 0.10f..0.20f)
    }

    @Test
    fun officeModuleChairSharesExactFurnitureMeshFactoryChair() {
        val shared = FurnitureMeshFactory.buildCpuStats(FurnitureModelId.CHAIR_SEAT)
        val officeChair = OfficeModuleMeshFactory().buildCpuStats(OfficeModuleType.CHAIR_SEAT)
        assertEquals(shared.triangleCount, officeChair.triangleCount)
        assertEquals(shared.minY, officeChair.minY, 0.0001f)
        assertEquals(shared.maxY, officeChair.maxY, 0.0001f)
        assertEquals(shared.partCount, officeChair.partCount)
    }
}
