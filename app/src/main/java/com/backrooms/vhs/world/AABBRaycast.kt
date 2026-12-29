package com.backrooms.vhs.world

data class RaycastHit(
    val prop: WorldProp,
    val distance: Float
)

data class DoorRaycastHit(
    val door: DoorInstance,
    val distance: Float
)

object AABBRaycast {
    /**
     * Exact slab-method ray vs AABB intersection test.
     * Returns distance along ray if intersecting within [0, maxDist], or null otherwise.
     */
    fun intersectRayAABB(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        box: AABB,
        maxDist: Float
    ): Float? {
        var tMin = 0f
        var tMax = maxDist

        // X slab
        if (kotlin.math.abs(dx) < 1e-6f) {
            if (ox < box.minX || ox > box.maxX) return null
        } else {
            val inv = 1f / dx
            var t1 = (box.minX - ox) * inv
            var t2 = (box.maxX - ox) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            if (t1 > tMin) tMin = t1
            if (t2 < tMax) tMax = t2
            if (tMin > tMax) return null
        }

        // Y slab
        if (kotlin.math.abs(dy) < 1e-6f) {
            if (oy < box.minY || oy > box.maxY) return null
        } else {
            val inv = 1f / dy
            var t1 = (box.minY - oy) * inv
            var t2 = (box.maxY - oy) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            if (t1 > tMin) tMin = t1
            if (t2 < tMax) tMax = t2
            if (tMin > tMax) return null
        }

        // Z slab
        if (kotlin.math.abs(dz) < 1e-6f) {
            if (oz < box.minZ || oz > box.maxZ) return null
        } else {
            val inv = 1f / dz
            var t1 = (box.minZ - oz) * inv
            var t2 = (box.maxZ - oz) * inv
            if (t1 > t2) { val tmp = t1; t1 = t2; t2 = tmp }
            if (t1 > tMin) tMin = t1
            if (t2 < tMax) tMax = t2
            if (tMin > tMax) return null
        }

        return if (tMin in 0f..maxDist) tMin else null
    }

    fun pickProp(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        props: List<WorldProp>,
        maxDist: Float = 3.5f
    ): RaycastHit? {
        var bestProp: WorldProp? = null
        var bestDist = maxDist + 0.01f
        for (prop in props) {
            val dist = intersectRayAABB(ox, oy, oz, dx, dy, dz, prop.aabb, maxDist)
            if (dist != null && dist < bestDist) {
                bestDist = dist
                bestProp = prop
            }
        }
        return bestProp?.let { RaycastHit(it, bestDist) }
    }

    fun pickDoor(
        ox: Float, oy: Float, oz: Float,
        dx: Float, dy: Float, dz: Float,
        doors: List<DoorInstance>,
        maxDist: Float = 3.2f
    ): DoorRaycastHit? {
        var bestDoor: DoorInstance? = null
        var bestDist = maxDist + 0.01f
        for (door in doors) {
            val dist = intersectRayAABB(ox, oy, oz, dx, dy, dz, door.getRaycastAabb(), maxDist)
            if (dist != null && dist < bestDist) {
                bestDist = dist
                bestDoor = door
            }
        }
        return bestDoor?.let { DoorRaycastHit(it, bestDist) }
    }

    fun hasLineOfSight(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float,
        walls: List<AABB>
    ): Boolean {
        val vx = bx - ax
        val vy = by - ay
        val vz = bz - az
        val len = kotlin.math.sqrt(vx * vx + vy * vy + vz * vz)
        if (len < 0.05f) return true
        val dx = vx / len
        val dy = vy / len
        val dz = vz / len
        for (wall in walls) {
            if (intersectRayAABB(ax, ay, az, dx, dy, dz, wall, len - 0.1f) != null) {
                return false
            }
        }
        return true
    }
}
