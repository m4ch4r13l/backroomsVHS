package com.example

import com.backrooms.vhs.game.InventoryState
import com.backrooms.vhs.game.ItemType
import com.backrooms.vhs.game.TOTAL_PLAYER_SLOTS
import com.backrooms.vhs.network.NetworkProtocol
import com.backrooms.vhs.world.AABB
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameLogicUnitTest {

    @Test
    fun inventoryAddConsumeAndRefundRoundTrip() {
        val empty = InventoryState.emptyForRespawn()
        assertEquals(TOTAL_PLAYER_SLOTS, empty.slots.size)

        val withMats = empty
            .addItem(ItemType.WOOD_PLANK, 5)
            .addItem(ItemType.SCRAP_METAL, 3)

        assertEquals(5, withMats.itemCount(ItemType.WOOD_PLANK))
        assertEquals(3, withMats.itemCount(ItemType.SCRAP_METAL))

        val cost = ItemType.WALL_MODULAR.buildCost
        assertTrue(withMats.canAfford(cost))

        val afterBuild = withMats.consumeItems(cost)
        assertEquals(3, afterBuild.itemCount(ItemType.WOOD_PLANK))
        assertEquals(2, afterBuild.itemCount(ItemType.SCRAP_METAL))

        val afterDismantle = afterBuild.refundItems(cost)
        assertEquals(5, afterDismantle.itemCount(ItemType.WOOD_PLANK))
        assertEquals(3, afterDismantle.itemCount(ItemType.SCRAP_METAL))
    }

    @Test
    fun inventoryMoveAndSplitStackBehavePredictably() {
        val start = InventoryState.emptyForRespawn().addItem(ItemType.DUCT_TAPE, 10)
        val firstIdx = start.firstIndexOf(ItemType.DUCT_TAPE)
        assertTrue(firstIdx >= 0)

        val split = start.splitStack(firstIdx)
        assertEquals(10, split.itemCount(ItemType.DUCT_TAPE))
        assertEquals(5, split.slotAt(firstIdx)?.item?.count)

        val targetIdx = if (firstIdx == 0) 1 else 0
        val moved = split.moveOrSwap(firstIdx, targetIdx)
        assertEquals(5, moved.slotAt(targetIdx)?.item?.count)
    }

    @Test
    fun aabbIntersectsAndExpandedXzWorkCorrectly() {
        val a = AABB.fromCenter(cx = 0f, bottomY = 0f, cz = 0f, sx = 2f, sy = 2f, sz = 2f)
        val b = AABB.fromCenter(cx = 1.5f, bottomY = 0f, cz = 0f, sx = 2f, sy = 2f, sz = 2f)
        val far = AABB.fromCenter(cx = 5f, bottomY = 0f, cz = 0f, sx = 1f, sy = 2f, sz = 1f)

        assertTrue(a.intersects(b))
        assertTrue(a.intersectsXZ(b))
        assertFalse(a.intersects(far))
        assertFalse(a.intersectsXZ(far))

        val expanded = a.expandedXZ(0.5f)
        assertEquals(-1.5f, expanded.minX, 0.0001f)
        assertEquals(1.5f, expanded.maxX, 0.0001f)
    }

    @Test
    fun networkProtocolRoomCodeRoundTrip() {
        val code = NetworkProtocol.encodeRoomCode("192.168.1.42", 49321)
        val decoded = NetworkProtocol.decodeAddressOrRoomCode(code)
        assertNotNull(decoded)
        assertEquals("192.168.1.42", decoded?.first)
        assertEquals(49321, decoded?.second)

        assertNull(NetworkProtocol.decodeAddressOrRoomCode("INVALID"))
    }
}
