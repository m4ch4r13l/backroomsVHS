package com.example

import com.backrooms.vhs.render.ContainerMeshFactory
import com.backrooms.vhs.world.AABB
import com.backrooms.vhs.world.PropType
import com.backrooms.vhs.world.WorldProp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class ContainerMeshFactoryStatsTest {

    @Test
    fun verifyAll13ContainersAnd3VisualStates() {
        val factory = ContainerMeshFactory()
        val closable = listOf(
            PropType.WOOD_CRATE,
            PropType.SMALL_BOX,
            PropType.SUPPLY_CACHE,
            PropType.CARDBOARD_BOX,
            PropType.BLUE_CRATE,
            PropType.TOOLBOX,
            PropType.FILING_CABINET,
            PropType.METAL_LOCKER,
            PropType.CORPSE_BACKPACK
        )
        val openSurface = listOf(
            PropType.METAL_SHELF,
            PropType.SUPPLY_SHELF,
            PropType.RACK,
            PropType.PALLET
        )
        val all13 = closable + openSurface
        assertEquals(13, ContainerMeshFactory.REDESIGNED_CONTAINERS.size)
        assertEquals(all13.toSet(), ContainerMeshFactory.REDESIGNED_CONTAINERS)

        for (type in all13) {
            val s = factory.buildCpuStats(type)
            println(
                "CONTAINER_STATS ${type.name} openSurface=${s.isOpenSurface} " +
                    "s0=${s.state0Tris} s1=${s.state1Tris} s2=${s.state2Tris} " +
                    "minY=${s.minY} maxY=${s.maxY} " +
                    "s0Items=${s.state0ReusedItems} s1Items=${s.state1ReusedItems}"
            )
            assertTrue("minY must be 0.0 for $type, got ${s.minY}", abs(s.minY) < 0.0005f)
            assertTrue("maxY must be positive for $type", s.maxY > 0.1f)
            assertTrue("state0Tris must be > 0 for $type", s.state0Tris > 0)
            assertTrue("state1Tris must be > 0 for $type", s.state1Tris > 0)
            assertTrue("state2Tris must be > 0 for $type", s.state2Tris > 0)

            val prop = WorldProp(
                id = 1,
                chunkKey = 0L,
                aabb = AABB.fromCenter(0f, 0f, 0f, 1.0f, 1.0f, 1.0f),
                type = type,
                label = type.name,
                isContainer = true
            )
            assertTrue("shouldUseRedesignedMesh must be true for $type", ContainerMeshFactory.shouldUseRedesignedMesh(prop))

            if (s.isOpenSurface) {
                assertTrue("Open shelf/pallet $type should show cargo in State 0", s.state0ReusedItems > 0 || s.state0Tris > s.state2Tris)
                assertTrue("Open shelf/pallet $type State 0 must have >= State 1 tris+items", s.state0Tris + s.state0ReusedItems >= s.state1Tris + s.state1ReusedItems)
                assertTrue("Open shelf/pallet $type State 2 must be bare (0 items)", s.state2Tris < s.state0Tris)
            } else {
                assertEquals("Closable $type must reuse ZERO interior items when closed (State 0)", 0, s.state0ReusedItems)
                assertTrue("Closable $type must show interior content in State 1", s.state1ReusedItems > 0 || s.state1Tris > s.state2Tris)
            }
        }

        // Verify WorldProp 3-state transition cycle: 0 -> 1 -> 2 -> 1
        val crate = WorldProp(
            id = 42, chunkKey = 0L, aabb = AABB.fromCenter(0f, 0f, 0f, 0.8f, 0.6f, 0.6f),
            type = PropType.WOOD_CRATE, label = "Caja", isContainer = true
        )
        assertEquals(0, crate.visualContainerState())
        crate.isOpened = true
        assertEquals(1, crate.visualContainerState())
        crate.isLooted = true
        assertEquals(2, crate.visualContainerState())
        // Putting an item back transitions 2 -> 1
        crate.isLooted = false
        crate.isInspectedEmpty = false
        assertEquals(1, crate.visualContainerState())
        // Inspected empty jumps directly to 2
        crate.isInspectedEmpty = true
        assertEquals(2, crate.visualContainerState())
    }
}
