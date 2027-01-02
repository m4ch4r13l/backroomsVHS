package com.example

import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.render.ItemMeshFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ItemMeshFactoryStatsTest {

    @Test
    fun verifyAll20ItemsCountsAndGrounding() {
        val expectedPass1 = listOf(
            ItemType.WOOD_PLANK,
            ItemType.SCRAP_METAL,
            ItemType.DUCT_TAPE,
            ItemType.OLD_CELL,
            ItemType.WIRE_PART,
            ItemType.RAG_CLEAN,
            ItemType.CHEM_TUBE,
            ItemType.PAPER_SHEET,
            ItemType.ALMOND_WATER,
            ItemType.BATTERY_CELL,
            ItemType.BANDAGE
        )
        val expectedPass2 = listOf(
            ItemType.FLARE,
            ItemType.EMPTY_CAN,
            ItemType.CHALK_TAPE,
            ItemType.NOTE_ITEM,
            ItemType.FLASHLIGHT,
            ItemType.WALKIE_RADIO,
            ItemType.EXTINGUISHER,
            ItemType.CROWBAR,
            ItemType.VHS_TAPE
        )
        val allExpected = expectedPass1 + expectedPass2
        assertEquals(20, ItemMeshFactory.REDESIGNED_ITEMS.size)
        val factory = ItemMeshFactory()
        for (item in allExpected) {
            assertTrue("Missing $item", ItemMeshFactory.isRedesigned(item))
            val stats = factory.buildCpuStats(item)
            val passLabel = if (item in expectedPass1) "P1" else "P2"
            println("ITEM_STATS [$passLabel] ${item.name} tris=${stats.triangleCount} minY=${stats.minY} maxY=${stats.maxY} parts=${stats.partCount}")
            assertTrue("minY must be 0.0 for ${item.name}, got ${stats.minY}", abs(stats.minY) < 0.0005f)
            assertTrue("maxY must be positive for ${item.name}", stats.maxY > 0.005f)
            assertTrue("triangleCount too low for ${item.name}: ${stats.triangleCount}", stats.triangleCount >= 40)
            assertTrue("triangleCount too high for mobile for ${item.name}: ${stats.triangleCount}", stats.triangleCount <= 420)
        }
    }
}
