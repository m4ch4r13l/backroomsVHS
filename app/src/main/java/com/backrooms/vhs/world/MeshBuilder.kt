package com.backrooms.vhs.world

import java.util.EnumMap

/**
 * Builds composite non-cubic architectural meshes per chunk grouped by MaterialId.
 * Vertex layout (9 floats = 36 bytes): pos(3), normal(3), uv(2), ao(1).
 */
object MeshBuilder {
    const val FLOATS_PER_VERTEX = 9

    internal class VertexBuffer(initialFloats: Int = 1024) {
        var data = FloatArray(initialFloats)
        var size = 0

        fun ensure(extra: Int) {
            if (size + extra > data.size) {
                var newCap = data.size * 2
                while (newCap < size + extra) newCap *= 2
                data = data.copyOf(newCap)
            }
        }

        fun vertex(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, v: Float, ao: Float) {
            ensure(FLOATS_PER_VERTEX)
            data[size++] = x; data[size++] = y; data[size++] = z
            data[size++] = nx; data[size++] = ny; data[size++] = nz
            data[size++] = u; data[size++] = v; data[size++] = ao
        }

        fun quad(
            x0: Float, y0: Float, z0: Float, u0: Float, v0: Float, ao0: Float,
            x1: Float, y1: Float, z1: Float, u1: Float, v1: Float, ao1: Float,
            x2: Float, y2: Float, z2: Float, u2: Float, v2: Float, ao2: Float,
            x3: Float, y3: Float, z3: Float, u3: Float, v3: Float, ao3: Float,
            nx: Float, ny: Float, nz: Float
        ) {
            vertex(x0, y0, z0, nx, ny, nz, u0, v0, ao0)
            vertex(x1, y1, z1, nx, ny, nz, u1, v1, ao1)
            vertex(x2, y2, z2, nx, ny, nz, u2, v2, ao2)
            vertex(x0, y0, z0, nx, ny, nz, u0, v0, ao0)
            vertex(x2, y2, z2, nx, ny, nz, u2, v2, ao2)
            vertex(x3, y3, z3, nx, ny, nz, u3, v3, ao3)
        }

        fun toBatch(mat: MaterialId) = CpuMeshBatch(mat, data.copyOf(size), size / FLOATS_PER_VERTEX)
    }

    fun buildChunkMeshes(chunk: Chunk): List<CpuMeshBatch> {
        if (chunk.useLevel0Geometry || chunk.useLevel1Geometry) {
            val baseBatches = if (chunk.useLevel1Geometry) {
                Level1MeshBuilder.buildChunkMeshes(chunk)
            } else {
                Level0MeshBuilder.buildChunkMeshes(chunk)
            }
            if (chunk.props.isEmpty()) return baseBatches
            val propBufs = EnumMap<MaterialId, VertexBuffer>(MaterialId::class.java)
            for (wp in chunk.props) {
                if (chunk.useLevel1Geometry &&
                    !wp.isPlayerStructure &&
                    wp.type != PropType.CORPSE_BACKPACK &&
                    wp.type != PropType.DROPPED_ITEM &&
                    wp.persistentPropId?.startsWith("trail_") != true
                ) continue
                buildPropMesh(propBufs, wp)
            }
            if (propBufs.isEmpty()) return baseBatches

            val grouped = EnumMap<MaterialId, ArrayList<CpuMeshBatch>>(MaterialId::class.java)
            for (b in baseBatches) {
                if (b.vertexCount > 0) grouped.getOrPut(b.material) { ArrayList() }.add(b)
            }
            for ((mat, vb) in propBufs) {
                if (vb.size > 0) grouped.getOrPut(mat) { ArrayList() }.add(vb.toBatch(mat))
            }

            val merged = ArrayList<CpuMeshBatch>(grouped.size)
            for ((mat, list) in grouped) {
                if (list.size == 1) {
                    merged.add(list[0])
                } else {
                    var totalFloats = 0
                    var totalVerts = 0
                    for (b in list) {
                        totalFloats += b.vertices.size
                        totalVerts += b.vertexCount
                    }
                    val combined = FloatArray(totalFloats)
                    var offset = 0
                    for (b in list) {
                        System.arraycopy(b.vertices, 0, combined, offset, b.vertices.size)
                        offset += b.vertices.size
                    }
                    merged.add(CpuMeshBatch(mat, combined, totalVerts))
                }
            }
            return merged
        }
        val buffers = EnumMap<MaterialId, VertexBuffer>(MaterialId::class.java)
        fun buf(mat: MaterialId) = buffers.getOrPut(mat) { VertexBuffer(2048) }

        val level = chunk.level
        val floorMat = if (level == LevelType.LEVEL_0) MaterialId.CARPET else MaterialId.CONCRETE
        val wallMat = if (level == LevelType.LEVEL_0) MaterialId.WALLPAPER else MaterialId.CONCRETE
        val ceilMat = if (level == LevelType.LEVEL_0) MaterialId.CEILING_TILE else MaterialId.CONCRETE
        val trimMat = if (level == LevelType.LEVEL_0) MaterialId.WOOD_TRIM else MaterialId.METAL
        val baseboardMat = if (level == LevelType.LEVEL_0) MaterialId.BASEBOARD else MaterialId.METAL

        val ox = chunk.worldOriginX
        val oz = chunk.worldOriginZ
        val cs = Chunk.CELL_SIZE
        val hw = Chunk.HALF_WALL
        val wallThick = Chunk.WALL_THICKNESS
        val doorWidth = DoorInstance.DOOR_WIDTH
        val doorHeight = 2.20f
        val size = Chunk.CHUNK_SIZE

        for (lx in 0 until size) {
            for (lz in 0 until size) {
                val cell = chunk.cells[lx][lz]
                val x0 = ox + lx * cs
                val z0 = oz + lz * cs
                val x1 = x0 + cs
                val z1 = z0 + cs

                val isSolidVoid = (cell.roomType == RoomType.SOLID_VOID)
                val northCell = if (lz > 0) chunk.cells[lx][lz - 1] else null
                val westCell = if (lx > 0) chunk.cells[lx - 1][lz] else null
                val eastCell = if (lx < size - 1) chunk.cells[lx + 1][lz] else null
                val southCell = if (lz < size - 1) chunk.cells[lx][lz + 1] else null

                if (!isSolidVoid) {
                    val h = cell.ceilingHeight

                    // Floor & ceiling quads (exact outward normals: floor +Y, ceiling -Y)
                    buf(floorMat).quad(
                        x0, 0f, z1, 0f, cs * 0.55f, 0.94f,
                        x1, 0f, z1, cs * 0.55f, cs * 0.55f, 0.94f,
                        x1, 0f, z0, cs * 0.55f, 0f, 0.94f,
                        x0, 0f, z0, 0f, 0f, 0.94f,
                        0f, 1f, 0f
                    )
                    buf(ceilMat).quad(
                        x0, h, z0, 0f, 0f, 0.88f,
                        x1, h, z0, cs * 0.6f, 0f, 0.88f,
                        x1, h, z1, cs * 0.6f, cs * 0.6f, 0.88f,
                        x0, h, z1, 0f, cs * 0.6f, 0.88f,
                        0f, -1f, 0f
                    )

                    // Clean single-sided vertical ceiling-step soffits facing strictly into the taller room
                    if (eastCell != null && eastCell.roomType != RoomType.SOLID_VOID) {
                        val nh = eastCell.ceilingHeight
                        if (nh > h + 0.02f) {
                            // East cell is taller: face points +X
                            buf(wallMat).quad(
                                x1, h, z1, 0f, (nh - h) * 0.55f, 0.88f,
                                x1, h, z0, cs * 0.55f, (nh - h) * 0.55f, 0.88f,
                                x1, nh, z0, cs * 0.55f, 0f, 0.94f,
                                x1, nh, z1, 0f, 0f, 0.94f,
                                1f, 0f, 0f
                            )
                        } else if (nh < h - 0.02f) {
                            // Current cell is taller: face points -X
                            buf(wallMat).quad(
                                x1, nh, z0, 0f, (h - nh) * 0.55f, 0.88f,
                                x1, nh, z1, cs * 0.55f, (h - nh) * 0.55f, 0.88f,
                                x1, h, z1, cs * 0.55f, 0f, 0.94f,
                                x1, h, z0, 0f, 0f, 0.94f,
                                -1f, 0f, 0f
                            )
                        }
                    }
                    if (southCell != null && southCell.roomType != RoomType.SOLID_VOID) {
                        val nh = southCell.ceilingHeight
                        if (nh > h + 0.02f) {
                            // South cell is taller: face points +Z
                            buf(wallMat).quad(
                                x0, h, z1, 0f, (nh - h) * 0.55f, 0.88f,
                                x1, h, z1, cs * 0.55f, (nh - h) * 0.55f, 0.88f,
                                x1, nh, z1, cs * 0.55f, 0f, 0.94f,
                                x0, nh, z1, 0f, 0f, 0.94f,
                                0f, 0f, 1f
                            )
                        } else if (nh < h - 0.02f) {
                            // Current cell is taller: face points -Z
                            buf(wallMat).quad(
                                x1, nh, z1, 0f, (h - nh) * 0.55f, 0.88f,
                                x0, nh, z1, cs * 0.55f, (h - nh) * 0.55f, 0.88f,
                                x0, h, z1, cs * 0.55f, 0f, 0.94f,
                                x1, h, z1, 0f, 0f, 0.94f,
                                0f, 0f, -1f
                            )
                        }
                    }

                    // Overhead beams
                    if (cell.hasBeamX) {
                        val cz = z0 + cs * 0.5f
                        addBox(buf(trimMat), x0, h - 0.22f, cz - 0.09f, x1, h, cz + 0.09f, 0.6f, 0.84f)
                    }
                    if (cell.hasBeamZ) {
                        val cx = x0 + cs * 0.5f
                        addBox(buf(trimMat), cx - 0.09f, h - 0.20f, z0, cx + 0.09f, h, z1, 0.6f, 0.84f)
                    }

                    // Recessed ceiling light fixture
                    if (cell.hasCeilingLamp) {
                        val cx = x0 + cs * 0.5f
                        val cz = z0 + cs * 0.5f
                        val lampMat = when {
                            cell.isRedAnomalyLamp -> MaterialId.LAMP_RED
                            cell.isStableLamp -> MaterialId.LAMP_STABLE
                            level == LevelType.LEVEL_2 -> MaterialId.LAMP_AMBER
                            else -> MaterialId.LAMP_EMISSIVE
                        }
                        val lw = if (level == LevelType.LEVEL_0) 0.56f else 0.72f
                        val ld = if (level == LevelType.LEVEL_0) 0.26f else 0.17f
                        addBox(buf(MaterialId.METAL), cx - lw - 0.05f, h - 0.06f, cz - ld - 0.05f, cx + lw + 0.05f, h, cz + ld + 0.05f, 1.0f, 0.85f)
                        buf(lampMat).quad(
                            cx - lw, h - 0.066f, cz - ld, 0f, 0f, 1.0f,
                            cx + lw, h - 0.066f, cz - ld, 1f, 0f, 1.0f,
                            cx + lw, h - 0.066f, cz + ld, 1f, 1f, 1.0f,
                            cx - lw, h - 0.066f, cz + ld, 0f, 1f, 1.0f,
                            0f, -1f, 0f
                        )
                    }

                    // Slender column with plinth & capital
                    if (cell.hasColumn) {
                        val cx = x0 + cs * 0.5f
                        val cz = z0 + cs * 0.5f
                        val r = cell.columnHalfSize
                        addBox(buf(wallMat), cx - r, 0.16f, cz - r, cx + r, h - 0.14f, cz + r, 0.65f, 0.94f)
                        addBox(buf(baseboardMat), cx - r - 0.035f, 0f, cz - r - 0.035f, cx + r + 0.035f, 0.16f, cz + r + 0.035f, 0.8f, 0.80f)
                        addBox(buf(baseboardMat), cx - r - 0.03f, h - 0.14f, cz - r - 0.03f, cx + r + 0.03f, h, cz + r + 0.03f, 0.8f, 0.82f)
                    }

                    // Pipes for Level 1 & Level 2
                    if (cell.hasPipesNorth && cell.north == WallType.SOLID) {
                        addPipeRun(buf(MaterialId.PIPE_RUST), x0 + 0.08f, x1 - 0.08f, z0 + hw + 0.11f, 1.55f, true)
                        if (level == LevelType.LEVEL_2) {
                            addPipeRun(buf(MaterialId.METAL), x0 + 0.08f, x1 - 0.08f, z0 + hw + 0.10f, 1.88f, true)
                        }
                    }
                    if (cell.hasPipesSouth && cell.south == WallType.SOLID) {
                        addPipeRun(buf(MaterialId.PIPE_RUST), x0 + 0.08f, x1 - 0.08f, z1 - hw - 0.11f, 1.55f, true)
                    }
                    if (cell.hasPipesWest && cell.west == WallType.SOLID) {
                        addPipeRun(buf(MaterialId.PIPE_RUST), z0 + 0.08f, z1 - 0.08f, x0 + hw + 0.11f, 1.62f, false)
                    }
                    if (cell.hasPipesEast && cell.east == WallType.SOLID) {
                        addPipeRun(buf(MaterialId.PIPE_RUST), z0 + 0.08f, z1 - 0.08f, x1 - hw - 0.11f, 1.62f, false)
                    }
                    if (cell.hasCeilingPipe) {
                        val py = h - 0.22f
                        addBox(buf(MaterialId.PIPE_RUST), x0, py - 0.07f, z0 + 0.35f, x1, py + 0.07f, z0 + 0.49f, 0.9f, 0.85f)
                    }
                }

                // Shared north & west wall edges (emit whenever EITHER adjacent cell is carved)
                val northCarved = northCell != null && northCell.roomType != RoomType.SOLID_VOID
                if (!isSolidVoid || northCarved) {
                    val hNorth = when {
                        !isSolidVoid && northCarved -> maxOf(cell.ceilingHeight, northCell!!.ceilingHeight)
                        !isSolidVoid -> cell.ceilingHeight
                        else -> northCell!!.ceilingHeight
                    }
                    buildWallEdge(buffers, cell.north, wallMat, baseboardMat, trimMat, x0, z0, x1, z0, hNorth, wallThick, doorWidth, doorHeight, true)
                }
                val westCarved = westCell != null && westCell.roomType != RoomType.SOLID_VOID
                if (!isSolidVoid || westCarved) {
                    val hWest = when {
                        !isSolidVoid && westCarved -> maxOf(cell.ceilingHeight, westCell!!.ceilingHeight)
                        !isSolidVoid -> cell.ceilingHeight
                        else -> westCell!!.ceilingHeight
                    }
                    buildWallEdge(buffers, cell.west, wallMat, baseboardMat, trimMat, x0, z0, x0, z1, hWest, wallThick, doorWidth, doorHeight, false)
                }
                if (lz == size - 1 && !isSolidVoid) {
                    buildWallEdge(buffers, cell.south, wallMat, baseboardMat, trimMat, x0, z1, x1, z1, cell.ceilingHeight, wallThick, doorWidth, doorHeight, true)
                }
                if (lx == size - 1 && !isSolidVoid) {
                    buildWallEdge(buffers, cell.east, wallMat, baseboardMat, trimMat, x1, z0, x1, z1, cell.ceilingHeight, wallThick, doorWidth, doorHeight, false)
                }
            }
        }

        for (prop in chunk.props) {
            buildPropMesh(buffers, prop)
        }

        return buffers.entries.filter { it.value.size > 0 }.map { it.value.toBatch(it.key) }
    }

    private fun buildWallEdge(
        buffers: EnumMap<MaterialId, VertexBuffer>,
        type: WallType, wallMat: MaterialId, baseboardMat: MaterialId, trimMat: MaterialId,
        x0: Float, z0: Float, x1: Float, z1: Float,
        h: Float, thick: Float, doorWidth: Float, doorHeight: Float, horizontal: Boolean
    ) {
        if (type == WallType.OPEN) return
        fun buf(m: MaterialId) = buffers.getOrPut(m) { VertexBuffer(1024) }
        val hw = thick * 0.5f
        val baseH = 0.14f
        val baseOut = hw + 0.028f

        when (type) {
            WallType.SOLID -> {
                if (horizontal) {
                    addBox(buf(wallMat), x0, 0f, z0 - hw, x1, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0, 0f, z0 - baseOut, x1, baseH, z0 + baseOut, 0.7f, 0.85f)
                    addBox(buf(baseboardMat), x0, h - 0.08f, z0 - baseOut, x1, h, z0 + baseOut, 0.7f, 0.82f)
                } else {
                    addBox(buf(wallMat), x0 - hw, 0f, z0, x0 + hw, h, z1, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0 - baseOut, 0f, z0, x0 + baseOut, baseH, z1, 0.7f, 0.85f)
                    addBox(buf(baseboardMat), x0 - baseOut, h - 0.08f, z0, x0 + baseOut, h, z1, 0.7f, 0.82f)
                }
            }

            WallType.DOORWAY -> {
                val side = (Chunk.CELL_SIZE - doorWidth) * 0.5f
                val actualDoorH = doorHeight.coerceAtMost(h - 0.16f)
                val frameOut = hw + 0.042f
                val frameW = 0.08f
                if (horizontal) {
                    addBox(buf(wallMat), x0, 0f, z0 - hw, x0 + side, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(wallMat), x1 - side, 0f, z0 - hw, x1, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(wallMat), x0 + side, actualDoorH, z0 - hw, x1 - side, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0, 0f, z0 - baseOut, x0 + side, baseH, z0 + baseOut, 0.7f, 0.85f)
                    addBox(buf(baseboardMat), x1 - side, 0f, z0 - baseOut, x1, baseH, z0 + baseOut, 0.7f, 0.85f)
                    addBox(buf(trimMat), x0 + side - frameW * 0.5f, 0f, z0 - frameOut, x0 + side + frameW * 0.5f, actualDoorH, z0 + frameOut, 0.9f, 0.9f)
                    addBox(buf(trimMat), x1 - side - frameW * 0.5f, 0f, z0 - frameOut, x1 - side + frameW * 0.5f, actualDoorH, z0 + frameOut, 0.9f, 0.9f)
                    addBox(buf(trimMat), x0 + side - frameW * 0.5f, actualDoorH - 0.04f, z0 - frameOut, x1 - side + frameW * 0.5f, actualDoorH + 0.08f, z0 + frameOut, 0.9f, 0.88f)
                } else {
                    addBox(buf(wallMat), x0 - hw, 0f, z0, x0 + hw, h, z0 + side, 0.55f, 1f)
                    addBox(buf(wallMat), x0 - hw, 0f, z1 - side, x0 + hw, h, z1, 0.55f, 1f)
                    addBox(buf(wallMat), x0 - hw, actualDoorH, z0 + side, x0 + hw, h, z1 - side, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0 - baseOut, 0f, z0, x0 + baseOut, baseH, z0 + side, 0.7f, 0.85f)
                    addBox(buf(baseboardMat), x0 - baseOut, 0f, z1 - side, x0 + baseOut, baseH, z1, 0.7f, 0.85f)
                    addBox(buf(trimMat), x0 - frameOut, 0f, z0 + side - frameW * 0.5f, x0 + frameOut, actualDoorH, z0 + side + frameW * 0.5f, 0.9f, 0.9f)
                    addBox(buf(trimMat), x0 - frameOut, 0f, z1 - side - frameW * 0.5f, x0 + frameOut, actualDoorH, z1 - side + frameW * 0.5f, 0.9f, 0.9f)
                    addBox(buf(trimMat), x0 - frameOut, actualDoorH - 0.04f, z0 + side - frameW * 0.5f, x0 + frameOut, actualDoorH + 0.08f, z1 - side + frameW * 0.5f, 0.9f, 0.88f)
                }
            }

            WallType.WINDOW_GRATE -> {
                val sillH = 0.95f
                val topH = (2.10f).coerceAtMost(h - 0.2f)
                val side = 0.52f
                val sillOut = hw + 0.05f
                if (horizontal) {
                    addBox(buf(wallMat), x0, 0f, z0 - hw, x0 + side, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(wallMat), x1 - side, 0f, z0 - hw, x1, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(wallMat), x0 + side, 0f, z0 - hw, x1 - side, sillH, z0 + hw, 0.55f, 1f)
                    addBox(buf(wallMat), x0 + side, topH, z0 - hw, x1 - side, h, z0 + hw, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0, 0f, z0 - baseOut, x1, baseH, z0 + baseOut, 0.7f, 0.85f)
                    addBox(buf(trimMat), x0 + side - 0.03f, sillH - 0.04f, z0 - sillOut, x1 - side + 0.03f, sillH + 0.04f, z0 + sillOut, 1f, 0.9f)
                    addBox(buf(trimMat), x0 + side - 0.03f, topH - 0.04f, z0 - sillOut, x1 - side + 0.03f, topH + 0.04f, z0 + sillOut, 1f, 0.9f)
                    val span = (x1 - side) - (x0 + side)
                    for (i in 1..4) {
                        val bx = x0 + side + span * (i / 5f)
                        addBox(buf(MaterialId.METAL), bx - 0.022f, sillH, z0 - 0.022f, bx + 0.022f, topH, z0 + 0.022f, 1f, 0.84f)
                    }
                } else {
                    addBox(buf(wallMat), x0 - hw, 0f, z0, x0 + hw, h, z0 + side, 0.55f, 1f)
                    addBox(buf(wallMat), x0 - hw, 0f, z1 - side, x0 + hw, h, z1, 0.55f, 1f)
                    addBox(buf(wallMat), x0 - hw, 0f, z0 + side, x0 + hw, sillH, z1 - side, 0.55f, 1f)
                    addBox(buf(wallMat), x0 - hw, topH, z0 + side, x0 + hw, h, z1 - side, 0.55f, 1f)
                    addBox(buf(baseboardMat), x0 - baseOut, 0f, z0, x0 + baseOut, baseH, z1, 0.7f, 0.85f)
                    addBox(buf(trimMat), x0 - sillOut, sillH - 0.04f, z0 + side - 0.03f, x0 + sillOut, sillH + 0.04f, z1 - side + 0.03f, 1f, 0.9f)
                    addBox(buf(trimMat), x0 - sillOut, topH - 0.04f, z0 + side - 0.03f, x0 + sillOut, topH + 0.04f, z1 - side + 0.03f, 1f, 0.9f)
                    val span = (z1 - side) - (z0 + side)
                    for (i in 1..4) {
                        val bz = z0 + side + span * (i / 5f)
                        addBox(buf(MaterialId.METAL), x0 - 0.022f, sillH, bz - 0.022f, x0 + 0.022f, topH, bz + 0.022f, 1f, 0.84f)
                    }
                }
            }

            WallType.GLITCH_PORTAL -> {
                val side = 0.42f
                val topH = 2.25f.coerceAtMost(h - 0.1f)
                val frameOut = hw + 0.07f
                if (horizontal) {
                    addBox(buf(wallMat), x0, 0f, z0 - hw, x0 + side, h, z0 + hw, 0.55f, 0.82f)
                    addBox(buf(wallMat), x1 - side, 0f, z0 - hw, x1, h, z0 + hw, 0.55f, 0.82f)
                    addBox(buf(wallMat), x0 + side, topH, z0 - hw, x1 - side, h, z0 + hw, 0.55f, 0.82f)
                    addBox(buf(baseboardMat), x0 + side - 0.05f, 0f, z0 - frameOut, x0 + side + 0.05f, topH, z0 + frameOut, 0.9f, 0.72f)
                    addBox(buf(baseboardMat), x1 - side - 0.05f, 0f, z0 - frameOut, x1 - side + 0.05f, topH, z0 + frameOut, 0.9f, 0.72f)
                    addBox(buf(MaterialId.GLITCH_PORTAL), x0 + side + 0.04f, 0.02f, z0 - 0.05f, x1 - side - 0.04f, topH - 0.04f, z0 + 0.05f, 1f, 1f)
                } else {
                    addBox(buf(wallMat), x0 - hw, 0f, z0, x0 + hw, h, z0 + side, 0.55f, 0.82f)
                    addBox(buf(wallMat), x0 - hw, 0f, z1 - side, x0 + hw, h, z1, 0.55f, 0.82f)
                    addBox(buf(wallMat), x0 - hw, topH, z0 + side, x0 + hw, h, z1 - side, 0.55f, 0.82f)
                    addBox(buf(MaterialId.GLITCH_PORTAL), x0 - 0.05f, 0.02f, z0 + side + 0.04f, x0 + 0.05f, topH - 0.04f, z1 - side - 0.04f, 1f, 1f)
                }
            }

            WallType.ARMORED_EXIT -> {
                val side = 0.42f
                val topH = 2.30f.coerceAtMost(h - 0.1f)
                val frameOut = hw + 0.09f
                if (horizontal) {
                    addBox(buf(MaterialId.CONCRETE), x0, 0f, z0 - hw, x0 + side, h, z0 + hw, 0.6f, 0.85f)
                    addBox(buf(MaterialId.CONCRETE), x1 - side, 0f, z0 - hw, x1, h, z0 + hw, 0.6f, 0.85f)
                    addBox(buf(MaterialId.CONCRETE), x0 + side, topH, z0 - hw, x1 - side, h, z0 + hw, 0.6f, 0.85f)
                    addBox(buf(MaterialId.PIPE_RUST), x0 + side - 0.08f, 0f, z0 - frameOut, x0 + side + 0.08f, topH + 0.08f, z0 + frameOut, 0.8f, 0.82f)
                    addBox(buf(MaterialId.PIPE_RUST), x1 - side - 0.08f, 0f, z0 - frameOut, x1 - side + 0.08f, topH + 0.08f, z0 + frameOut, 0.8f, 0.82f)
                    addBox(buf(MaterialId.METAL), x0 + side + 0.06f, 0f, z0 - 0.06f, x1 - side - 0.06f, topH - 0.04f, z0 + 0.06f, 0.9f, 0.9f)
                    addBox(buf(MaterialId.LAMP_AMBER), (x0 + x1) * 0.5f - 0.24f, topH + 0.14f, z0 - hw - 0.06f, (x0 + x1) * 0.5f + 0.24f, topH + 0.28f, z0 + hw + 0.06f, 1f, 1f)
                } else {
                    addBox(buf(MaterialId.CONCRETE), x0 - hw, 0f, z0, x0 + hw, h, z0 + side, 0.6f, 0.85f)
                    addBox(buf(MaterialId.CONCRETE), x0 - hw, 0f, z1 - side, x0 + hw, h, z1, 0.6f, 0.85f)
                    addBox(buf(MaterialId.CONCRETE), x0 - hw, topH, z0 + side, x0 + hw, h, z1 - side, 0.6f, 0.85f)
                    addBox(buf(MaterialId.METAL), x0 - 0.06f, 0f, z0 + side + 0.06f, x0 + 0.06f, topH - 0.04f, z1 - side - 0.06f, 0.9f, 0.9f)
                }
            }
        }
    }

    private fun buildPropMesh(buffers: EnumMap<MaterialId, VertexBuffer>, prop: WorldProp) {
        if (prop.isDecoHitbox) return
        fun buf(m: MaterialId) = buffers.getOrPut(m) { VertexBuffer(512) }
        val a = prop.aabb

        when (prop.type) {
            PropType.NPC_GUIDE -> Unit // Drawn by Level1MeshBuilder
            PropType.BLUE_CRATE, PropType.RACK, PropType.PALLET -> Unit // Drawn by ContainerMeshFactory
            PropType.WOOD_CRATE -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.CRATE_WOOD), a.minX + 0.03f, a.minY, a.minZ + 0.03f, a.maxX - 0.03f, a.maxY, a.maxZ - 0.03f, 1.2f, 0.95f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX, a.minY, a.minZ, a.maxX, a.minY + 0.06f, a.maxZ, 1.2f, 0.80f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX, a.maxY - 0.06f, a.minZ, a.maxX, a.maxY, a.maxZ, 1.2f, 0.92f)
            }

            PropType.SMALL_BOX, PropType.SUPPLY_CACHE -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.CRATE_WOOD), a.minX, a.minY, a.minZ, a.maxX, a.maxY - 0.05f, a.maxZ, 1.4f, 0.94f)
                addBox(buf(MaterialId.BARRICADE_WOOD), a.minX - 0.02f, a.maxY - 0.07f, a.minZ - 0.02f, a.maxX + 0.02f, a.maxY, a.maxZ + 0.02f, 1.4f, 1.0f)
            }

            PropType.CARDBOARD_BOX -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                val rim = 0.04f
                addBox(buf(MaterialId.CARDBOARD), a.minX, a.minY, a.minZ, a.maxX, a.maxY - 0.04f, a.maxZ, 1.1f, 0.95f)
                if (!prop.isLooted) {
                    // Sealed top flaps + tape strip
                    addBox(buf(MaterialId.CARDBOARD), a.minX - 0.01f, a.maxY - 0.05f, a.minZ - 0.01f, a.maxX + 0.01f, a.maxY, a.maxZ + 0.01f, 1.2f, 1.0f)
                    addBox(buf(MaterialId.BASEBOARD), a.minX, a.maxY - 0.005f, a.centerZ - 0.04f, a.maxX, a.maxY + 0.015f, a.centerZ + 0.04f, 1f, 0.92f)
                } else {
                    // Opened flaps folded outward + dark hollow cavity top
                    addBox(buf(MaterialId.BASEBOARD), a.minX + rim, a.maxY - 0.08f, a.minZ + rim, a.maxX - rim, a.maxY - 0.03f, a.maxZ - rim, 1f, 0.35f)
                    addBox(buf(MaterialId.CARDBOARD), a.minX - 0.14f, a.maxY - 0.02f, a.minZ, a.minX + 0.02f, a.maxY + 0.12f, a.maxZ, 1f, 0.90f)
                    addBox(buf(MaterialId.CARDBOARD), a.maxX - 0.02f, a.maxY - 0.02f, a.minZ, a.maxX + 0.14f, a.maxY + 0.12f, a.maxZ, 1f, 0.90f)
                }
            }

            PropType.TOOLBOX -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.TOOLBOX_RED), a.minX, a.minY, a.minZ, a.maxX, a.maxY - 0.06f, a.maxZ, 1.2f, 0.96f)
                if (!prop.isLooted) {
                    addBox(buf(MaterialId.TOOLBOX_RED), a.minX - 0.01f, a.maxY - 0.08f, a.minZ - 0.01f, a.maxX + 0.01f, a.maxY, a.maxZ + 0.01f, 1.2f, 1.0f)
                    addBox(buf(MaterialId.METAL), a.centerX - 0.10f, a.maxY, a.centerZ - 0.02f, a.centerX + 0.10f, a.maxY + 0.05f, a.centerZ + 0.02f, 1f, 0.92f)
                } else {
                    // Lid propped open at back + dark inner tray
                    addBox(buf(MaterialId.BASEBOARD), a.minX + 0.04f, a.maxY - 0.10f, a.minZ + 0.04f, a.maxX - 0.04f, a.maxY - 0.05f, a.maxZ - 0.04f, 1f, 0.30f)
                    addBox(buf(MaterialId.TOOLBOX_RED), a.minX, a.maxY - 0.06f, a.minZ - 0.02f, a.maxX, a.maxY + 0.24f, a.minZ + 0.04f, 1.1f, 0.94f)
                }
            }

            PropType.OFFICE_DESK -> {
                val topH = 0.07f
                val leg = 0.065f
                addBox(buf(MaterialId.WOOD_TRIM), a.minX, a.maxY - topH, a.minZ, a.maxX, a.maxY, a.maxZ, 1.1f, 0.96f)
                addBox(buf(MaterialId.BASEBOARD), a.minX + 0.04f, a.minY, a.minZ + 0.04f, a.minX + 0.04f + leg, a.maxY - topH, a.minZ + 0.04f + leg, 1f, 0.82f)
                addBox(buf(MaterialId.BASEBOARD), a.maxX - 0.04f - leg, a.minY, a.minZ + 0.04f, a.maxX - 0.04f, a.maxY - topH, a.minZ + 0.04f + leg, 1f, 0.82f)
                addBox(buf(MaterialId.BASEBOARD), a.minX + 0.04f, a.minY, a.maxZ - 0.04f - leg, a.minX + 0.04f + leg, a.maxY - topH, a.maxZ - 0.04f, 1f, 0.82f)
                addBox(buf(MaterialId.BASEBOARD), a.maxX - 0.04f - leg, a.minY, a.maxZ - 0.04f - leg, a.maxX - 0.04f, a.maxY - topH, a.maxZ - 0.04f, 1f, 0.82f)
            }

            PropType.FILING_CABINET -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.METAL), a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 0.9f, 0.88f)
                val th = (a.sizeY - 0.16f) / 3f
                for (i in 0 until 3) {
                    val dy = a.minY + 0.08f + i * th
                    val pullOut = if (prop.isLooted && i >= 1) 0.22f else 0.015f
                    if (prop.alongX) {
                        addBox(buf(MaterialId.PIPE_RUST), a.minX + 0.04f, dy + 0.03f, a.maxZ - 0.06f, a.maxX - 0.04f, dy + th - 0.04f, a.maxZ + pullOut, 1.2f, 0.94f)
                    } else {
                        addBox(buf(MaterialId.PIPE_RUST), a.maxX - 0.06f, dy + 0.03f, a.minZ + 0.04f, a.maxX + pullOut, dy + th - 0.04f, a.maxZ - 0.04f, 1.2f, 0.94f)
                    }
                }
            }

            PropType.METAL_LOCKER -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.METAL), a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 0.9f, 0.86f)
                if (!prop.isLooted) {
                    // Closed front door plate + vent strip
                    if (prop.alongX) {
                        addBox(buf(MaterialId.BASEBOARD), a.minX + 0.06f, a.maxY - 0.36f, a.maxZ - 0.01f, a.maxX - 0.06f, a.maxY - 0.24f, a.maxZ + 0.025f, 1f, 0.8f)
                        addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.12f, a.centerY - 0.06f, a.maxZ, a.maxX - 0.07f, a.centerY + 0.08f, a.maxZ + 0.05f, 1f, 0.9f)
                    } else {
                        addBox(buf(MaterialId.BASEBOARD), a.maxX - 0.01f, a.maxY - 0.36f, a.minZ + 0.06f, a.maxX + 0.025f, a.maxY - 0.24f, a.maxZ - 0.06f, 1f, 0.8f)
                        addBox(buf(MaterialId.WOOD_TRIM), a.maxX, a.centerY - 0.06f, a.maxZ - 0.12f, a.maxX + 0.05f, a.centerY + 0.08f, a.maxZ - 0.07f, 1f, 0.9f)
                    }
                } else {
                    // Open locker interior dark recess + swung-out door panel
                    if (prop.alongX) {
                        addBox(buf(MaterialId.BASEBOARD), a.minX + 0.05f, a.minY + 0.06f, a.maxZ - 0.03f, a.maxX - 0.05f, a.maxY - 0.06f, a.maxZ + 0.01f, 1f, 0.28f)
                        addBox(buf(MaterialId.METAL), a.minX - 0.03f, a.minY + 0.05f, a.maxZ, a.minX + 0.04f, a.maxY - 0.05f, a.maxZ + 0.42f, 1f, 0.90f)
                    } else {
                        addBox(buf(MaterialId.BASEBOARD), a.maxX - 0.03f, a.minY + 0.06f, a.minZ + 0.05f, a.maxX + 0.01f, a.maxY - 0.06f, a.maxZ - 0.05f, 1f, 0.28f)
                        addBox(buf(MaterialId.METAL), a.maxX, a.minY + 0.05f, a.minZ - 0.03f, a.maxX + 0.42f, a.maxY - 0.05f, a.minZ + 0.04f, 1f, 0.90f)
                    }
                }
            }

            PropType.METAL_SHELF, PropType.SUPPLY_SHELF -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                val p = 0.055f
                addBox(buf(MaterialId.METAL), a.minX, a.minY, a.minZ, a.minX + p, a.maxY, a.minZ + p, 1f, 0.8f)
                addBox(buf(MaterialId.METAL), a.maxX - p, a.minY, a.minZ, a.maxX, a.maxY, a.minZ + p, 1f, 0.8f)
                addBox(buf(MaterialId.METAL), a.minX, a.minY, a.maxZ - p, a.minX + p, a.maxY, a.maxZ, 1f, 0.8f)
                addBox(buf(MaterialId.METAL), a.maxX - p, a.minY, a.maxZ - p, a.maxX, a.maxY, a.maxZ, 1f, 0.8f)
                for (sy in floatArrayOf(0.18f, 0.78f, 1.38f, a.maxY - 0.04f)) {
                    addBox(buf(MaterialId.METAL), a.minX, sy, a.minZ, a.maxX, sy + 0.04f, a.maxZ, 0.8f, 0.9f)
                }
                // Populate boxes on shelves only if NOT looted (becomes visibly empty when looted!)
                if (prop.type == PropType.SUPPLY_SHELF && !prop.isLooted) {
                    addBox(buf(MaterialId.CARDBOARD), a.minX + 0.12f, 0.22f, a.minZ + 0.08f, a.centerX - 0.04f, 0.62f, a.maxZ - 0.08f, 1f, 0.95f)
                    addBox(buf(MaterialId.TOOLBOX_RED), a.centerX + 0.06f, 0.82f, a.minZ + 0.10f, a.maxX - 0.12f, 1.12f, a.maxZ - 0.10f, 1f, 0.96f)
                    addBox(buf(MaterialId.CRATE_WOOD), a.minX + 0.14f, 1.42f, a.minZ + 0.08f, a.maxX - 0.14f, 1.72f, a.maxZ - 0.08f, 1f, 0.94f)
                }
            }

            PropType.WOOD_BARRICADE -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val plankH = 0.20f
                val gap = (a.sizeY - 4 * plankH) / 5f
                if (prop.alongX) {
                    val cz = a.centerZ
                    addBox(buf(MaterialId.WOOD_TRIM), a.minX + 0.14f, a.minY, cz - 0.06f, a.minX + 0.22f, a.maxY, cz + 0.06f, 1.2f, 0.85f)
                    addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.22f, a.minY, cz - 0.06f, a.maxX - 0.14f, a.maxY, cz + 0.06f, 1.2f, 0.85f)
                    for (i in 0 until 4) {
                        val py = a.minY + gap + i * (plankH + gap)
                        addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, py, cz - 0.09f, a.maxX, py + plankH, cz + 0.09f, 1.2f, 0.96f)
                    }
                } else {
                    val cx = a.centerX
                    addBox(buf(MaterialId.WOOD_TRIM), cx - 0.06f, a.minY, a.minZ + 0.14f, cx + 0.06f, a.maxY, a.minZ + 0.22f, 1.2f, 0.85f)
                    addBox(buf(MaterialId.WOOD_TRIM), cx - 0.06f, a.minY, a.maxZ - 0.22f, cx + 0.06f, a.maxY, a.maxZ - 0.14f, 1.2f, 0.85f)
                    for (i in 0 until 4) {
                        val py = a.minY + gap + i * (plankH + gap)
                        addBox(buf(MaterialId.BARRICADE_WOOD), cx - 0.09f, py, a.minZ, cx + 0.09f, py + plankH, a.maxZ, 1.2f, 0.96f)
                    }
                }
            }

            PropType.STABLE_LAMP -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val cx = a.centerX
                val cz = a.centerZ
                addBox(buf(MaterialId.METAL), cx - 0.22f, 0f, cz - 0.22f, cx + 0.22f, 0.08f, cz + 0.22f, 1f, 0.9f)
                addBox(buf(MaterialId.METAL), cx - 0.04f, 0.08f, cz - 0.04f, cx + 0.04f, 1.22f, cz + 0.04f, 1f, 0.9f)
                addBox(buf(MaterialId.LAMP_STABLE), cx - 0.15f, 1.18f, cz - 0.15f, cx + 0.15f, 1.56f, cz + 0.15f, 1f, 1f)
                addBox(buf(MaterialId.METAL), cx - 0.19f, 1.54f, cz - 0.19f, cx + 0.19f, 1.60f, cz + 0.19f, 1f, 0.9f)
            }

            PropType.CRAFTING_BENCH -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val topY = a.maxY - 0.08f
                addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, topY, a.minZ, a.maxX, a.maxY, a.maxZ, 1.1f, 1f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX + 0.05f, 0f, a.minZ + 0.05f, a.minX + 0.13f, topY, a.minZ + 0.13f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.13f, 0f, a.minZ + 0.05f, a.maxX - 0.05f, topY, a.minZ + 0.13f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX + 0.05f, 0f, a.maxZ - 0.13f, a.minX + 0.13f, topY, a.maxZ - 0.05f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.13f, 0f, a.maxZ - 0.13f, a.maxX - 0.05f, topY, a.maxZ - 0.05f, 1f, 0.85f)
                addBox(buf(MaterialId.METAL), a.centerX - 0.20f, a.maxY, a.centerZ - 0.12f, a.centerX + 0.20f, a.maxY + 0.06f, a.centerZ + 0.12f, 1f, 0.95f)
            }

            PropType.STORAGE_CRATE -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                addBox(buf(MaterialId.WOOD_TRIM), a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 1.2f, 0.92f)
                addBox(buf(MaterialId.LAMP_AMBER), a.minX + 0.06f, a.maxY - 0.12f, a.minZ - 0.02f, a.maxX - 0.06f, a.maxY - 0.04f, a.maxZ + 0.02f, 1f, 1f)
            }

            PropType.MAP_BEACON -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val cx = a.centerX
                val cz = a.centerZ
                addBox(buf(MaterialId.METAL), cx - 0.09f, 0f, cz - 0.09f, cx + 0.09f, 0.05f, cz + 0.09f, 1f, 0.9f)
                addBox(buf(MaterialId.BEACON_GLOW), cx - 0.05f, 0.05f, cz - 0.05f, cx + 0.05f, 0.42f, cz + 0.05f, 1f, 1f)
            }

            PropType.PIPE_VALVE -> {
                val cx = a.centerX
                val cz = a.centerZ
                addBox(buf(MaterialId.PIPE_RUST), cx - 0.09f, a.minY, cz - 0.09f, cx + 0.09f, a.maxY + 0.25f, cz + 0.09f, 1.2f, 0.9f)
                addBox(buf(MaterialId.LAMP_AMBER), cx - 0.18f, a.maxY - 0.14f, cz - 0.18f, cx + 0.18f, a.maxY - 0.06f, cz + 0.18f, 1.5f, 0.95f)
            }

            PropType.CRT_DESK -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val topY = 0.78f
                addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, topY - 0.07f, a.minZ, a.maxX, topY, a.maxZ, 1.1f, 0.96f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX + 0.06f, 0f, a.minZ + 0.06f, a.minX + 0.14f, topY - 0.07f, a.minZ + 0.14f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.14f, 0f, a.minZ + 0.06f, a.maxX - 0.06f, topY - 0.07f, a.minZ + 0.14f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX + 0.06f, 0f, a.maxZ - 0.14f, a.minX + 0.14f, topY - 0.07f, a.maxZ - 0.06f, 1f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.maxX - 0.14f, 0f, a.maxZ - 0.14f, a.maxX - 0.06f, topY - 0.07f, a.maxZ - 0.06f, 1f, 0.85f)
                // CRT monitor housing + glowing mint phosphor screen
                val cx = a.centerX
                val cz = a.centerZ
                addBox(buf(MaterialId.METAL), cx - 0.24f, topY, cz - 0.22f, cx + 0.24f, topY + 0.42f, cz + 0.16f, 1f, 0.92f)
                addBox(buf(MaterialId.LAMP_STABLE), cx - 0.18f, topY + 0.07f, cz + 0.14f, cx + 0.18f, topY + 0.35f, cz + 0.19f, 1f, 1.0f)
                // Keyboard tray
                addBox(buf(MaterialId.BASEBOARD), cx - 0.22f, topY + 0.005f, cz + 0.22f, cx + 0.22f, topY + 0.035f, cz + 0.34f, 1f, 0.9f)
            }

            PropType.VHS_TAPE_PICKUP,
            PropType.EXTINGUISHER_PICKUP,
            PropType.CAN_PICKUP -> {
                // Rendered dynamically via ItemMeshFactory with contact shadow decal
            }

            PropType.CORPSE_BACKPACK -> {
                if (com.backrooms.vhs.render.ContainerMeshFactory.shouldUseRedesignedMesh(prop)) return
                val cx = a.centerX
                val cz = a.centerZ
                // Compact dark tactical backpack lying on the floor beside the fallen body
                addBox(buf(MaterialId.HAZMAT_DARK), cx - 0.21f, 0f, cz - 0.14f, cx + 0.21f, 0.34f, cz + 0.14f, 1.4f, 0.94f)
                // Front zippered utility pouch
                addBox(buf(MaterialId.BASEBOARD), cx - 0.16f, 0.04f, cz + 0.14f, cx + 0.16f, 0.24f, cz + 0.21f, 1.2f, 0.90f)
                // Top flap matching suit condition (worn yellow hazmat for NPC explorers, standard for players)
                val flapMat = if (prop.isNpcExplorerCorpse) MaterialId.HAZMAT_WORN else MaterialId.HAZMAT_SUIT
                addBox(buf(flapMat), cx - 0.18f, 0.31f, cz - 0.13f, cx + 0.18f, 0.37f, cz + 0.13f, 1.0f, 0.92f)
                // Subtle amber locator tag on player death backpacks only (NPC explorer backpacks stay realistic matte)
                if (!prop.isNpcExplorerCorpse) {
                    addBox(buf(MaterialId.BEACON_GLOW), cx - 0.05f, 0.37f, cz - 0.05f, cx + 0.05f, 0.41f, cz + 0.05f, 1.0f, 1.0f)
                }
            }

            PropType.DROPPED_ITEM -> {
                val cx = a.centerX
                val cz = a.centerZ
                val it = prop.pickupItem
                if (it != null) {
                    if (!com.backrooms.vhs.render.ItemMeshFactory.isRedesigned(it)) {
                        Item3DModelBuilder.buildDroppedItemMesh(buffers, it, cx, cz)
                    }
                } else {
                    addBox(buf(MaterialId.CARDBOARD), a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 1.2f, 0.94f)
                }
            }

            PropType.COT_BED -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val topY = 0.42f
                addBox(buf(MaterialId.METAL), a.minX, 0f, a.minZ, a.minX + 0.06f, topY, a.minZ + 0.06f, 1f, 0.85f)
                addBox(buf(MaterialId.METAL), a.maxX - 0.06f, 0f, a.minZ, a.maxX, topY, a.minZ + 0.06f, 1f, 0.85f)
                addBox(buf(MaterialId.METAL), a.minX, 0f, a.maxZ - 0.06f, a.minX + 0.06f, topY, a.maxZ, 1f, 0.85f)
                addBox(buf(MaterialId.METAL), a.maxX - 0.06f, 0f, a.maxZ - 0.06f, a.maxX, topY, a.maxZ, 1f, 0.85f)
                addBox(buf(MaterialId.CARDBOARD), a.minX + 0.02f, topY, a.minZ + 0.02f, a.maxX - 0.02f, topY + 0.12f, a.maxZ - 0.02f, 1f, 0.95f)
                // Pillow
                addBox(buf(MaterialId.LAMP_STABLE), a.minX + 0.08f, topY + 0.12f, a.minZ + 0.08f, a.minX + 0.46f, topY + 0.22f, a.maxZ - 0.08f, 1f, 0.92f)
            }

            PropType.WALL_PANEL -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val baseH = 0.14f
                addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 0.7f, 0.96f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX - 0.015f, a.minY, a.minZ - 0.015f, a.maxX + 0.015f, baseH, a.maxZ + 0.015f, 0.9f, 0.85f)
                addBox(buf(MaterialId.WOOD_TRIM), a.minX - 0.015f, a.maxY - 0.09f, a.minZ - 0.015f, a.maxX + 0.015f, a.maxY, a.maxZ + 0.015f, 0.9f, 0.88f)
            }

            PropType.DOOR_WALL -> {
                if (com.backrooms.vhs.render.StructureMeshFactory.shouldUseRedesignedMesh(prop)) return
                val halfDoor = DoorInstance.DOOR_WIDTH * 0.5f
                val doorH = DoorInstance.DOOR_HEIGHT.coerceAtMost(a.maxY - 0.12f)
                val frameW = 0.07f
                val frameOut = 0.035f
                if (prop.alongX) {
                    val leftMaxX = (a.centerX - halfDoor).coerceAtLeast(a.minX)
                    val rightMinX = (a.centerX + halfDoor).coerceAtMost(a.maxX)
                    addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, a.minY, a.minZ, leftMaxX, a.maxY, a.maxZ, 0.7f, 0.96f)
                    addBox(buf(MaterialId.BARRICADE_WOOD), rightMinX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ, 0.7f, 0.96f)
                    addBox(buf(MaterialId.BARRICADE_WOOD), leftMaxX, doorH, a.minZ, rightMinX, a.maxY, a.maxZ, 0.7f, 0.96f)
                    // Door frame trim
                    addBox(buf(MaterialId.WOOD_TRIM), leftMaxX - frameW * 0.5f, 0f, a.minZ - frameOut, leftMaxX + frameW * 0.5f, doorH, a.maxZ + frameOut, 0.9f, 0.9f)
                    addBox(buf(MaterialId.WOOD_TRIM), rightMinX - frameW * 0.5f, 0f, a.minZ - frameOut, rightMinX + frameW * 0.5f, doorH, a.maxZ + frameOut, 0.9f, 0.9f)
                    addBox(buf(MaterialId.WOOD_TRIM), leftMaxX - frameW * 0.5f, doorH - 0.04f, a.minZ - frameOut, rightMinX + frameW * 0.5f, doorH + 0.08f, a.maxZ + frameOut, 0.9f, 0.9f)
                } else {
                    val topMaxZ = (a.centerZ - halfDoor).coerceAtLeast(a.minZ)
                    val botMinZ = (a.centerZ + halfDoor).coerceAtMost(a.maxZ)
                    addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, a.minY, a.minZ, a.maxX, a.maxY, topMaxZ, 0.7f, 0.96f)
                    addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, a.minY, botMinZ, a.maxX, a.maxY, a.maxZ, 0.7f, 0.96f)
                    addBox(buf(MaterialId.BARRICADE_WOOD), a.minX, doorH, topMaxZ, a.maxX, a.maxY, botMinZ, 0.7f, 0.96f)
                    // Door frame trim
                    addBox(buf(MaterialId.WOOD_TRIM), a.minX - frameOut, 0f, topMaxZ - frameW * 0.5f, a.maxX + frameOut, doorH, topMaxZ + frameW * 0.5f, 0.9f, 0.9f)
                    addBox(buf(MaterialId.WOOD_TRIM), a.minX - frameOut, 0f, botMinZ - frameW * 0.5f, a.maxX + frameOut, doorH, botMinZ + frameW * 0.5f, 0.9f, 0.9f)
                    addBox(buf(MaterialId.WOOD_TRIM), a.minX - frameOut, doorH - 0.04f, topMaxZ - frameW * 0.5f, a.maxX + frameOut, doorH + 0.08f, botMinZ + frameW * 0.5f, 0.9f, 0.9f)
                }
            }

            PropType.NOCLIP_RELIC, PropType.FAKE_DOOR, PropType.GLITCH_WALL, PropType.ARMORED_DOOR,
            PropType.SOFA_SEAT, PropType.ARMCHAIR_SEAT, PropType.CHAIR_SEAT -> Unit
        }
    }

    /**
     * Reusable single door leaf mesh pivoted at its left hinge edge (x = 0, y = 0, z = 0).
     */
    fun buildDoorLeafMesh(isMetal: Boolean): CpuMeshBatch {
        val b = VertexBuffer(256)
        val w = DoorInstance.DOOR_WIDTH
        val h = DoorInstance.DOOR_HEIGHT
        val ht = 0.042f
        val mat = if (isMetal) MaterialId.METAL else MaterialId.WOOD_TRIM

        // Main slab
        addBox(b, 0f, 0f, -ht, w, h, ht, 0.95f, 0.94f)
        // Subtle recessed molding panels on both faces
        addBox(b, 0.16f, 0.22f, -ht - 0.015f, w - 0.16f, 0.92f, ht + 0.015f, 1f, 0.85f)
        addBox(b, 0.16f, 1.16f, -ht - 0.015f, w - 0.16f, h - 0.18f, ht + 0.015f, 1f, 0.85f)
        // Door handle knob bar on both sides near the latch edge
        addBox(b, w - 0.17f, 0.99f, -ht - 0.055f, w - 0.08f, 1.05f, ht + 0.055f, 1f, 1.0f)
        return b.toBatch(mat)
    }

    private fun addPipeRun(buf: VertexBuffer, start: Float, end: Float, perpPos: Float, y: Float, alongX: Boolean) {
        val r = 0.055f
        val collarR = 0.082f
        val mid = (start + end) * 0.5f
        if (alongX) {
            addBox(buf, start, y - r, perpPos - r, end, y + r, perpPos + r, 1f, 0.88f)
            addBox(buf, start + 0.25f, y - collarR, perpPos - collarR, start + 0.32f, y + collarR, perpPos + collarR, 1.2f, 0.72f)
            addBox(buf, mid - 0.035f, y - collarR, perpPos - collarR, mid + 0.035f, y + collarR, perpPos + collarR, 1.2f, 0.72f)
        } else {
            addBox(buf, perpPos - r, y - r, start, perpPos + r, y + r, end, 1f, 0.88f)
            addBox(buf, perpPos - collarR, y - collarR, start + 0.25f, perpPos + collarR, y + collarR, start + 0.32f, 1.2f, 0.72f)
            addBox(buf, perpPos - collarR, y - collarR, mid - 0.035f, perpPos + collarR, y + collarR, mid + 0.035f, 1.2f, 0.72f)
        }
    }

    internal fun addBox(
        buf: VertexBuffer,
        minX: Float, minY: Float, minZ: Float, maxX: Float, maxY: Float, maxZ: Float,
        uvScale: Float, ao: Float
    ) {
        val sx = (maxX - minX) * uvScale
        val sy = (maxY - minY) * uvScale
        val sz = (maxZ - minZ) * uvScale
        val lowAo = ao * 0.80f

        buf.quad(minX, minY, maxZ, 0f, sy, lowAo, maxX, minY, maxZ, sx, sy, lowAo, maxX, maxY, maxZ, sx, 0f, ao, minX, maxY, maxZ, 0f, 0f, ao, 0f, 0f, 1f)
        buf.quad(maxX, minY, minZ, 0f, sy, lowAo, minX, minY, minZ, sx, sy, lowAo, minX, maxY, minZ, sx, 0f, ao, maxX, maxY, minZ, 0f, 0f, ao, 0f, 0f, -1f)
        buf.quad(maxX, minY, maxZ, 0f, sy, lowAo, maxX, minY, minZ, sz, sy, lowAo, maxX, maxY, minZ, sz, 0f, ao, maxX, maxY, maxZ, 0f, 0f, ao, 1f, 0f, 0f)
        buf.quad(minX, minY, minZ, 0f, sy, lowAo, minX, minY, maxZ, sz, sy, lowAo, minX, maxY, maxZ, sz, 0f, ao, minX, maxY, minZ, 0f, 0f, ao, -1f, 0f, 0f)
        buf.quad(minX, maxY, maxZ, 0f, sz, ao, maxX, maxY, maxZ, sx, sz, ao, maxX, maxY, minZ, sx, 0f, ao, minX, maxY, minZ, 0f, 0f, ao, 0f, 1f, 0f)
        buf.quad(minX, minY, minZ, 0f, sz, lowAo, maxX, minY, minZ, sx, sz, lowAo, maxX, minY, maxZ, sx, 0f, lowAo, minX, minY, maxZ, 0f, 0f, lowAo, 0f, -1f, 0f)
    }

    fun buildEntityMesh(): CpuMeshBatch {
        val b = VertexBuffer(512)
        addBox(b, -0.18f, 0f, -0.05f, -0.09f, 1.35f, 0.05f, 1f, 0.9f)
        addBox(b, 0.09f, 0f, -0.05f, 0.18f, 1.35f, 0.05f, 1f, 0.9f)
        addBox(b, -0.16f, 1.25f, -0.09f, 0.16f, 2.05f, 0.09f, 1f, 0.8f)
        addBox(b, -0.34f, 1.92f, -0.06f, 0.34f, 2.06f, 0.06f, 1f, 0.85f)
        addBox(b, -0.36f, 0.72f, -0.045f, -0.27f, 1.95f, 0.045f, 1f, 0.9f)
        addBox(b, 0.27f, 0.72f, -0.045f, 0.36f, 1.95f, 0.045f, 1f, 0.9f)
        addBox(b, -0.06f, 2.05f, -0.05f, 0.06f, 2.25f, 0.05f, 1f, 0.85f)
        addBox(b, -0.13f, 2.24f, -0.12f, 0.13f, 2.58f, 0.12f, 1f, 0.95f)
        return b.toBatch(MaterialId.ENTITY_BODY)
    }

    /**
     * Builds GPU-ready held-item mesh batches centered around (0,0,0) in local handSocket space.
     * Directly reuses [buildPropMesh] for every item that already has a world prop model
     * (zero duplicated geometry). Only creates minimal primitives for handheld-only items.
     */
    fun buildHeldItemBatches(
        item: com.backrooms.vhs.game.ItemType?,
        isFlashlight: Boolean = false
    ): List<CpuMeshBatch> {
        val bufs = EnumMap<MaterialId, VertexBuffer>(MaterialId::class.java)
        fun buf(m: MaterialId) = bufs.getOrPut(m) { VertexBuffer(192) }

        if (isFlashlight || item == com.backrooms.vhs.game.ItemType.FLASHLIGHT) {
            fun addCylinderZ(
                vb: VertexBuffer,
                z0: Float,
                z1: Float,
                r0: Float,
                r1: Float,
                sides: Int = 10,
                capBack: Boolean = false,
                capFront: Boolean = false,
                ao: Float = 0.94f
            ) {
                val twoPi = (kotlin.math.PI * 2.0).toFloat()
                val dz = (z1 - z0).coerceAtLeast(0.0001f)
                val slopeZ = (r0 - r1) / dz
                val normLen = kotlin.math.sqrt(1f + slopeZ * slopeZ).coerceAtLeast(0.001f)
                val nzSide = slopeZ / normLen
                val nRad = 1f / normLen

                for (i in 0 until sides) {
                    val a0 = twoPi * i / sides
                    val a1 = twoPi * (i + 1) / sides
                    val aMid = (a0 + a1) * 0.5f
                    val c0 = kotlin.math.cos(a0)
                    val s0 = kotlin.math.sin(a0)
                    val c1 = kotlin.math.cos(a1)
                    val s1 = kotlin.math.sin(a1)
                    val nx = kotlin.math.cos(aMid) * nRad
                    val ny = kotlin.math.sin(aMid) * nRad
                    val u0 = i.toFloat() / sides
                    val u1 = (i + 1).toFloat() / sides

                    vb.quad(
                        c0 * r0, s0 * r0, z0, u0, 0f, ao,
                        c1 * r0, s1 * r0, z0, u1, 0f, ao,
                        c1 * r1, s1 * r1, z1, u1, 1f, ao,
                        c0 * r1, s0 * r1, z1, u0, 1f, ao,
                        nx, ny, nzSide
                    )
                    if (capFront && r1 > 0.001f) {
                        vb.vertex(0f, 0f, z1, 0f, 0f, 1f, 0.5f, 0.5f, ao)
                        vb.vertex(c0 * r1, s0 * r1, z1, 0f, 0f, 1f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, ao)
                        vb.vertex(c1 * r1, s1 * r1, z1, 0f, 0f, 1f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, ao)
                    }
                    if (capBack && r0 > 0.001f) {
                        vb.vertex(0f, 0f, z0, 0f, 0f, -1f, 0.5f, 0.5f, ao * 0.88f)
                        vb.vertex(c1 * r0, s1 * r0, z0, 0f, 0f, -1f, 0.5f + c1 * 0.5f, 0.5f + s1 * 0.5f, ao * 0.88f)
                        vb.vertex(c0 * r0, s0 * r0, z0, 0f, 0f, -1f, 0.5f + c0 * 0.5f, 0.5f + s0 * 0.5f, ao * 0.88f)
                    }
                }
            }

            val darkBuf = buf(MaterialId.HAZMAT_DARK)
            val metalBuf = buf(MaterialId.METAL)
            val lensBuf = buf(MaterialId.LAMP_EMISSIVE)

            // Machined tail cap + lanyard ridge
            addCylinderZ(metalBuf, -0.225f, -0.185f, 0.042f, 0.045f, capBack = true, ao = 0.90f)
            // Matte black tactical barrel + two subtle metallic grip bands
            addCylinderZ(darkBuf, -0.185f, 0.065f, 0.046f, 0.046f, ao = 0.92f)
            addCylinderZ(metalBuf, -0.125f, -0.105f, 0.0485f, 0.0485f, ao = 0.96f)
            addCylinderZ(metalBuf, -0.045f, -0.025f, 0.0485f, 0.0485f, ao = 0.96f)
            // Top thumb switch housing + tactile button
            addBox(darkBuf, -0.015f, 0.042f, -0.005f, 0.015f, 0.056f, 0.052f, 1.0f, 0.92f)
            addBox(metalBuf, -0.010f, 0.055f, 0.008f, 0.010f, 0.062f, 0.036f, 1.0f, 0.98f)
            // Tapered metallic reflector neck + flared bezel head
            addCylinderZ(metalBuf, 0.065f, 0.122f, 0.047f, 0.068f, ao = 0.96f)
            addCylinderZ(metalBuf, 0.122f, 0.212f, 0.068f, 0.072f, ao = 0.98f)
            // Protective dark outer rim bezel (creates genuine recessed lip around the lens)
            addCylinderZ(darkBuf, 0.205f, 0.224f, 0.073f, 0.071f, ao = 0.90f)
            // Front bezel lip cap (ring thickness) + recessed lens disc
            addCylinderZ(metalBuf, 0.200f, 0.210f, 0.064f, 0.064f, capFront = true, ao = 0.85f)
            addCylinderZ(lensBuf, 0.209f, 0.214f, 0.057f, 0.057f, capFront = true, ao = 1.0f)

            val outFlash = ArrayList<CpuMeshBatch>(bufs.size)
            for ((mat, vb) in bufs) {
                if (vb.size > 0) outFlash.add(vb.toBatch(mat))
            }
            return outFlash
        }

        val resolvedItem = item ?: return emptyList()
        if (Item3DModelBuilder.buildHeldResourceMesh(bufs, resolvedItem)) {
            val outRes = ArrayList<CpuMeshBatch>(bufs.size)
            for ((mat, vb) in bufs) {
                if (vb.size > 0) outRes.add(vb.toBatch(mat))
            }
            return outRes
        }

        val propType = when (resolvedItem) {
            com.backrooms.vhs.game.ItemType.EXTINGUISHER -> PropType.EXTINGUISHER_PICKUP
            com.backrooms.vhs.game.ItemType.EMPTY_CAN -> PropType.CAN_PICKUP
            com.backrooms.vhs.game.ItemType.STABLE_LAMP -> PropType.STABLE_LAMP
            com.backrooms.vhs.game.ItemType.BASE_CRATE -> PropType.STORAGE_CRATE
            com.backrooms.vhs.game.ItemType.BARRICADE_HIGH -> PropType.WOOD_BARRICADE
            com.backrooms.vhs.game.ItemType.CRT_DESK -> PropType.CRT_DESK
            com.backrooms.vhs.game.ItemType.CRAFTING_TABLE -> PropType.CRAFTING_BENCH
            com.backrooms.vhs.game.ItemType.TAPE_BEACON -> PropType.MAP_BEACON
            com.backrooms.vhs.game.ItemType.REFUGE_COT -> PropType.COT_BED
            com.backrooms.vhs.game.ItemType.VHS_TAPE -> PropType.VHS_TAPE_PICKUP
            com.backrooms.vhs.game.ItemType.WALL_MODULAR -> PropType.WALL_PANEL
            com.backrooms.vhs.game.ItemType.WALL_DOOR -> PropType.DOOR_WALL
            else -> null
        }

        if (propType != null) {
            val box = when (propType) {
                PropType.EXTINGUISHER_PICKUP -> AABB.fromCenter(0f, 0f, 0f, 0.20f, 0.68f, 0.20f)
                PropType.CAN_PICKUP -> AABB.fromCenter(0f, 0f, 0f, 0.15f, 0.24f, 0.15f)
                PropType.STABLE_LAMP -> AABB.fromCenter(0f, 0f, 0f, 0.44f, 1.60f, 0.44f)
                PropType.STORAGE_CRATE -> AABB.fromCenter(0f, 0f, 0f, 0.72f, 0.66f, 0.68f)
                PropType.WOOD_BARRICADE -> AABB.fromCenter(0f, 0f, 0f, 1.36f, 1.32f, 0.24f)
                PropType.CRT_DESK -> AABB.fromCenter(0f, 0f, 0f, 1.32f, 1.22f, 0.72f)
                PropType.CRAFTING_BENCH -> AABB.fromCenter(0f, 0f, 0f, 1.25f, 0.85f, 0.68f)
                PropType.MAP_BEACON -> AABB.fromCenter(0f, 0f, 0f, 0.22f, 0.44f, 0.22f)
                PropType.COT_BED -> AABB.fromCenter(0f, 0f, 0f, 1.85f, 0.62f, 0.88f)
                PropType.VHS_TAPE_PICKUP -> AABB.fromCenter(0f, 0f, 0f, 0.28f, 0.08f, 0.18f)
                PropType.WALL_PANEL -> AABB.fromCenter(0f, 0f, 0f, 1.2f, 1.5f, 0.16f)
                PropType.DOOR_WALL -> AABB.fromCenter(0f, 0f, 0f, 1.4f, 1.5f, 0.16f)
                else -> AABB.fromCenter(0f, 0f, 0f, 0.42f, 0.34f, 0.42f)
            }
            val synthetic = WorldProp(
                id = -1L,
                chunkKey = 0L,
                aabb = box,
                type = propType,
                label = resolvedItem.displayName,
                alongX = true
            )
            buildPropMesh(bufs, synthetic)
        } else {
            when (resolvedItem) {
                com.backrooms.vhs.game.ItemType.ALMOND_WATER -> {
                    addBox(buf(MaterialId.METAL), -0.075f, 0f, -0.075f, 0.075f, 0.32f, 0.075f, 1.2f, 0.96f)
                    addBox(buf(MaterialId.LAMP_STABLE), -0.078f, 0.10f, -0.078f, 0.078f, 0.22f, 0.078f, 1.0f, 1.0f)
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.042f, 0.32f, -0.042f, 0.042f, 0.39f, 0.042f, 1.0f, 0.9f)
                }
                com.backrooms.vhs.game.ItemType.FLARE -> {
                    addBox(buf(MaterialId.TOOLBOX_RED), -0.045f, 0f, -0.045f, 0.045f, 0.38f, 0.045f, 1.4f, 0.96f)
                    addBox(buf(MaterialId.LAMP_RED), -0.052f, 0.38f, -0.052f, 0.052f, 0.45f, 0.052f, 1.0f, 1.0f)
                }
                com.backrooms.vhs.game.ItemType.CROWBAR -> {
                    addBox(buf(MaterialId.TOOLBOX_RED), -0.025f, 0f, -0.025f, 0.025f, 0.62f, 0.025f, 1.2f, 0.94f)
                    addBox(buf(MaterialId.METAL), -0.028f, 0.62f, -0.025f, 0.028f, 0.72f, 0.13f, 1.0f, 1.0f)
                    addBox(buf(MaterialId.METAL), -0.028f, -0.06f, -0.025f, 0.028f, 0.03f, 0.09f, 1.0f, 0.96f)
                }
                com.backrooms.vhs.game.ItemType.CHALK_TAPE -> {
                    addBox(buf(MaterialId.LAMP_STABLE), -0.032f, 0f, -0.032f, 0.032f, 0.24f, 0.032f, 1.2f, 1.0f)
                    addBox(buf(MaterialId.LAMP_AMBER), -0.034f, 0.04f, -0.034f, 0.034f, 0.11f, 0.034f, 1.0f, 0.95f)
                }
                com.backrooms.vhs.game.ItemType.PAPER_SHEET -> {
                    addBox(buf(MaterialId.LAMP_STABLE), -0.105f, 0f, -0.008f, 0.105f, 0.28f, 0.008f, 1.0f, 0.96f)
                }
                com.backrooms.vhs.game.ItemType.NOTE_ITEM -> {
                    addBox(buf(MaterialId.LAMP_STABLE), -0.11f, 0f, -0.009f, 0.11f, 0.29f, 0.009f, 1.0f, 0.96f)
                    addBox(buf(MaterialId.LAMP_AMBER), -0.055f, 0.255f, -0.012f, 0.055f, 0.295f, 0.012f, 1.0f, 0.95f)
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.075f, 0.18f, -0.011f, 0.075f, 0.195f, 0.011f, 1.0f, 0.92f)
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.075f, 0.12f, -0.011f, 0.055f, 0.135f, 0.011f, 1.0f, 0.92f)
                }
                com.backrooms.vhs.game.ItemType.BATTERY_CELL -> {
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.065f, 0f, -0.065f, 0.065f, 0.18f, 0.065f, 1.0f, 0.92f)
                    addBox(buf(MaterialId.LAMP_AMBER), -0.067f, 0.11f, -0.067f, 0.067f, 0.18f, 0.067f, 1.0f, 1.0f)
                }
                com.backrooms.vhs.game.ItemType.BANDAGE -> {
                    addBox(buf(MaterialId.CARDBOARD), -0.08f, 0f, -0.055f, 0.08f, 0.12f, 0.055f, 1.2f, 1.0f)
                    addBox(buf(MaterialId.TOOLBOX_RED), -0.03f, 0.03f, 0.055f, 0.03f, 0.09f, 0.065f, 1.0f, 1.0f)
                }
                com.backrooms.vhs.game.ItemType.WALKIE_RADIO -> {
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.068f, -0.04f, -0.036f, 0.068f, 0.24f, 0.036f, 1.2f, 0.94f)
                    addBox(buf(MaterialId.METAL), -0.048f, 0.01f, -0.042f, 0.048f, 0.11f, -0.036f, 1.0f, 0.96f)
                    addBox(buf(MaterialId.METAL), -0.048f, 0.01f, 0.036f, 0.048f, 0.11f, 0.042f, 1.0f, 0.96f)
                    addBox(buf(MaterialId.LAMP_STABLE), -0.042f, 0.14f, -0.042f, 0.042f, 0.195f, -0.036f, 1.0f, 1.0f)
                    addBox(buf(MaterialId.LAMP_STABLE), -0.042f, 0.14f, 0.036f, 0.042f, 0.195f, 0.042f, 1.0f, 1.0f)
                    addBox(buf(MaterialId.HAZMAT_DARK), -0.052f, 0.24f, -0.014f, -0.024f, 0.44f, 0.014f, 1.0f, 0.92f)
                    addBox(buf(MaterialId.LAMP_EMISSIVE), 0.022f, 0.24f, -0.016f, 0.052f, 0.27f, 0.016f, 1.0f, 1.0f)
                }
                else -> {
                    addBox(buf(MaterialId.CARDBOARD), -0.09f, 0f, -0.09f, 0.09f, 0.18f, 0.09f, 1.0f, 0.96f)
                }
            }
        }

        val out = ArrayList<CpuMeshBatch>(bufs.size)
        for ((mat, vb) in bufs) {
            if (vb.size > 0) out.add(vb.toBatch(mat))
        }
        return out
    }

    fun writeHighlightLines(a: AABB, out: FloatArray, pad: Float = 0.025f) {
        val x0 = a.minX - pad; val y0 = a.minY - pad; val z0 = a.minZ - pad
        val x1 = a.maxX + pad; val y1 = a.maxY + pad; val z1 = a.maxZ + pad
        var i = 0
        fun seg(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float) {
            out[i++] = ax; out[i++] = ay; out[i++] = az
            out[i++] = bx; out[i++] = by; out[i++] = bz
        }
        seg(x0, y0, z0, x1, y0, z0); seg(x1, y0, z0, x1, y0, z1); seg(x1, y0, z1, x0, y0, z1); seg(x0, y0, z1, x0, y0, z0)
        seg(x0, y1, z0, x1, y1, z0); seg(x1, y1, z0, x1, y1, z1); seg(x1, y1, z1, x0, y1, z1); seg(x0, y1, z1, x0, y1, z0)
        seg(x0, y0, z0, x0, y1, z0); seg(x1, y0, z0, x1, y1, z0); seg(x1, y0, z1, x1, y1, z1); seg(x0, y0, z1, x0, y1, z1)
    }
}
