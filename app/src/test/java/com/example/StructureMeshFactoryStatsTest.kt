package com.example

import com.backrooms.vhs.render.ItemMeshFactory
import com.backrooms.vhs.render.StructureMeshFactory
import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.DoorInstance
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StructureMeshFactoryStatsTest {

    @Test
    fun verifyAll9StructuresDoorLeafAndFilters() {
        val factory = StructureMeshFactory()
        val itemFactory = ItemMeshFactory()
        val expected = listOf(
            PropType.WALL_PANEL,
            PropType.DOOR_WALL,
            PropType.WOOD_BARRICADE,
            PropType.STORAGE_CRATE,
            PropType.COT_BED,
            PropType.STABLE_LAMP,
            PropType.CRT_DESK,
            PropType.CRAFTING_BENCH,
            PropType.MAP_BEACON
        )
        assertEquals(9, StructureMeshFactory.REDESIGNED_STRUCTURES.size)
        for (type in expected) {
            val stats = factory.buildCpuStats(type)
            println("STRUCT_STATS ${type.name} baseTris=${stats.triangleCount} minY=${stats.minY} maxY=${stats.maxY} parts=${stats.partCount} reusedItems=${stats.attachedItemCount}")
            assertTrue("minY must be 0.0 for $type, got ${stats.minY}", abs(stats.minY) < 0.0005f)
            assertTrue("maxY must be positive for $type", stats.maxY > 0.4f)
            assertTrue("triangleCount too low for $type: ${stats.triangleCount}", stats.triangleCount >= 60)
            // Confirm ghost preview vertex generation succeeds for every structure
            val ghost = factory.buildGhostVertices(type, itemFactory)
            assertTrue("ghost must be non-empty for $type", ghost.isNotEmpty() && ghost.size % 18 == 0)
        }

        val leafStats = factory.buildDoorLeafCpuStats()
        println("STRUCT_STATS DOOR_LEAF baseTris=${leafStats.triangleCount} minY=${leafStats.minY} maxY=${leafStats.maxY} parts=${leafStats.partCount}")
        assertTrue("minY must be 0.0 for door leaf", abs(leafStats.minY) < 0.0005f)
        assertEquals(DoorInstance.DOOR_HEIGHT, leafStats.maxY, 0.02f)

        // Verify world-prop compatibility filters
        val columnProp = WorldProp(
            id = 1, chunkKey = 0L, aabb = AABB.fromCenter(0f, 0f, 0f, 0.8f, 2.8f, 0.8f),
            type = PropType.WOOD_BARRICADE, label = "Columna de estacionamiento", isPlayerStructure = false
        )
        assertFalse("Columns must NEVER use barricade mesh", StructureMeshFactory.shouldUseRedesignedMesh(columnProp))

        val fridgeProp = WorldProp(
            id = 2, chunkKey = 0L, aabb = AABB.fromCenter(0f, 0f, 0f, 0.68f, 1.38f, 0.64f),
            type = PropType.STORAGE_CRATE, label = "Minirefrigerador", isPlayerStructure = false
        )
        assertFalse("Minirefrigerador must NEVER use crate mesh", StructureMeshFactory.shouldUseRedesignedMesh(fridgeProp))

        val playerBarricade = columnProp.copy(isPlayerStructure = true, label = "Barricada Alta")
        assertTrue(StructureMeshFactory.shouldUseRedesignedMesh(playerBarricade))

        val worldCrt = WorldProp(
            id = 3, chunkKey = 0L, aabb = AABB.fromCenter(0f, 0f, 0f, 1.32f, 1.22f, 0.72f),
            type = PropType.CRT_DESK, label = "Escritorio CRT", isPlayerStructure = false, isCrtDesk = true
        )
        assertTrue(StructureMeshFactory.shouldUseRedesignedMesh(worldCrt))

        val worldDoor = DoorInstance("door_0_1", 0L, 0, 0, 0f, 0f, true, isMetal = false, swingSign = 1f, isOpen = false, openAngleRad = 0f, targetAngleRad = 0f)
        val metalDoor = DoorInstance("bdoor_99", 0L, 0, 0, 0f, 0f, true, isMetal = true, swingSign = 1f, isOpen = false, openAngleRad = 0f, targetAngleRad = 0f)
        val playerDoor = DoorInstance("bdoor_100", 0L, 0, 0, 0f, 0f, true, isMetal = false, swingSign = 1f, isOpen = false, openAngleRad = 0f, targetAngleRad = 0f)
        assertFalse(StructureMeshFactory.isPlayerBuiltDoor(worldDoor))
        assertFalse(StructureMeshFactory.isPlayerBuiltDoor(metalDoor))
        assertTrue(StructureMeshFactory.isPlayerBuiltDoor(playerDoor))
    }
}
