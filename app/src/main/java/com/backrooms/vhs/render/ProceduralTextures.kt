package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES30
import android.opengl.GLUtils
import com.backrooms.vhs.world.MaterialId
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Generates crisp 64x64 procedural retro textures with fast IntArray buffers (setPixels)
 * plus a soft radial glow texture used for additive volumetric lamp flares.
 */
class ProceduralTextures {
    private val textureMap = EnumMap<MaterialId, Int>(MaterialId::class.java)

    fun loadAll() {
        textureMap.clear()
        textureMap[MaterialId.CARPET] = uploadBitmap(createCarpetBitmap(64), linear = false)
        textureMap[MaterialId.WALLPAPER] = uploadBitmap(createWallpaperBitmap(64), linear = false)
        textureMap[MaterialId.CEILING_TILE] = uploadBitmap(createCeilingTileBitmap(64), linear = false)
        textureMap[MaterialId.BASEBOARD] = uploadBitmap(createBaseboardBitmap(64), linear = false)
        textureMap[MaterialId.WOOD_TRIM] = uploadBitmap(createWoodBitmap(64, 96, 70, 42), linear = false)
        textureMap[MaterialId.CONCRETE] = uploadBitmap(createConcreteBitmap(64), linear = false)
        textureMap[MaterialId.METAL] = uploadBitmap(createMetalBitmap(64), linear = false)
        textureMap[MaterialId.PIPE_RUST] = uploadBitmap(createRustPipeBitmap(64), linear = false)
        textureMap[MaterialId.LAMP_EMISSIVE] = uploadBitmap(createLampBitmap(64, 245, 242, 220), linear = false)
        textureMap[MaterialId.LAMP_AMBER] = uploadBitmap(createLampBitmap(64, 236, 174, 98), linear = false)
        textureMap[MaterialId.LAMP_RED] = uploadBitmap(createLampBitmap(64, 220, 52, 46), linear = false)
        textureMap[MaterialId.LAMP_STABLE] = uploadBitmap(createLampBitmap(64, 212, 242, 228), linear = false)
        textureMap[MaterialId.BEACON_GLOW] = uploadBitmap(createLampBitmap(32, 245, 198, 108), linear = false)
        textureMap[MaterialId.GLITCH_PORTAL] = uploadBitmap(createAnomalyWallBitmap(64), linear = false)
        textureMap[MaterialId.CRATE_WOOD] = uploadBitmap(createCrateBitmap(64), linear = false)
        textureMap[MaterialId.BARRICADE_WOOD] = uploadBitmap(createWoodBitmap(64, 152, 120, 74), linear = false)
        textureMap[MaterialId.ENTITY_BODY] = uploadBitmap(createEntityBitmap(32), linear = false)
        textureMap[MaterialId.FLARE_SOFT] = uploadBitmap(createRadialFlareBitmap(64), linear = true)
        textureMap[MaterialId.CARDBOARD] = uploadBitmap(createCardboardBitmap(64), linear = false)
        textureMap[MaterialId.TOOLBOX_RED] = uploadBitmap(createToolboxBitmap(64), linear = false)
        textureMap[MaterialId.HAZMAT_SUIT] = uploadBitmap(createHazmatSuitBitmap(32), linear = false)
        textureMap[MaterialId.HAZMAT_DARK] = uploadBitmap(createHazmatDarkBitmap(32), linear = false)
        // Level 1 multi-floor industrial materials
        textureMap[MaterialId.CONCRETE_DARK] = uploadBitmap(createTintedConcreteBitmap(64, 0x73, 0x80, 0x8C), linear = false)
        textureMap[MaterialId.CONCRETE_UPPER] = uploadBitmap(createTintedConcreteBitmap(64, 0x9A, 0xA8, 0xB8), linear = false)
        textureMap[MaterialId.FLOOR_L1_DARK] = uploadBitmap(createTintedConcreteBitmap(64, 0x48, 0x52, 0x5C), linear = false)
        textureMap[MaterialId.FLOOR_L1_MAIN] = uploadBitmap(createTintedConcreteBitmap(64, 0x5C, 0x66, 0x70), linear = false)
        textureMap[MaterialId.FLOOR_L1_UPPER] = uploadBitmap(createTintedConcreteBitmap(64, 0x6B, 0x76, 0x82), linear = false)
        textureMap[MaterialId.PUDDLE] = uploadBitmap(createRealisticPuddleBitmap(128), linear = true)
        textureMap[MaterialId.PARK_STRIPE] = uploadBitmap(createLampBitmap(16, 0xFA, 0xCC, 0x15), linear = false)
        textureMap[MaterialId.DRIVE_ARROW] = uploadBitmap(createLampBitmap(16, 0xD2, 0xDC, 0xE6), linear = false)
        textureMap[MaterialId.CRATE_BLUE] = uploadBitmap(createTintedConcreteBitmap(32, 0x2A, 0x98, 0xC9, noise = 18), linear = false)
        textureMap[MaterialId.STAIR_SIGN_UP] = uploadBitmap(createLampBitmap(16, 0x38, 0xBD, 0xF8), linear = false)
        textureMap[MaterialId.STAIR_SIGN_DOWN] = uploadBitmap(createLampBitmap(16, 0x22, 0xC5, 0x5E), linear = false)
        textureMap[MaterialId.NPC_SUIT] = uploadBitmap(createTintedConcreteBitmap(16, 0x2D, 0xD4, 0xBF, noise = 10), linear = false)
        textureMap[MaterialId.NPC_SKIN] = uploadBitmap(createLampBitmap(16, 0xF1, 0xD5, 0xB8), linear = false)
        textureMap[MaterialId.STAIR_PIT] = uploadBitmap(createLampBitmap(16, 0x06, 0x06, 0x08), linear = false)
        textureMap[MaterialId.HAZMAT_WORN] = uploadBitmap(createWornHazmatSuitBitmap(64), linear = false)
        textureMap[MaterialId.PAPER_MATTE] = uploadBitmap(createPaperMatteBitmap(32), linear = false)
        textureMap[MaterialId.CLOTH_MATTE] = uploadBitmap(createClothMatteBitmap(32), linear = false)
        textureMap[MaterialId.CHEM_GREEN] = uploadBitmap(createChemGreenBitmap(32), linear = false)
    }

    private fun createRealisticPuddleBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(9137)
        val half = size * 0.5f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val nx = (x - half) / half
                val ny = (y - half) / half
                val dist = kotlin.math.sqrt(nx * nx + ny * ny)
                val microNoise = rng.nextInt(-6, 7)

                // Damp concrete ring around outer perimeter fading into glossy standing water center
                val ripple = kotlin.math.sin(dist * 34f) * (1f - dist).coerceIn(0f, 1f) * 7f
                val gleamDx = (nx + 0.16f) * 1.45f
                val gleamDy = (ny + 0.24f) * 2.85f
                val gleam = kotlin.math.exp(-(gleamDx * gleamDx + gleamDy * gleamDy) * 6.5f)
                val spec = (gleam * 74f).toInt()

                val r: Int
                val g: Int
                val b: Int
                if (dist > 0.72f) {
                    // Wet darkened concrete rim blending gently toward floor shade
                    val edgeT = ((dist - 0.72f) / 0.28f).coerceIn(0f, 1f)
                    r = (48f + edgeT * 38f + microNoise).toInt().coerceIn(0, 255)
                    g = (58f + edgeT * 36f + microNoise).toInt().coerceIn(0, 255)
                    b = (68f + edgeT * 34f + microNoise).toInt().coerceIn(0, 255)
                } else {
                    // Standing dark slate-blue water with subtle concentric ripple & overhead reflection
                    val depth = (1f - dist / 0.72f).coerceIn(0f, 1f)
                    r = (26f - depth * 8f + ripple + spec + microNoise * 0.4f).toInt().coerceIn(0, 255)
                    g = (44f - depth * 10f + ripple + spec * 1.04f + microNoise * 0.4f).toInt().coerceIn(0, 255)
                    b = (58f - depth * 10f + ripple * 1.1f + spec * 1.10f + microNoise * 0.4f).toInt().coerceIn(0, 255)
                }
                pixels[y * size + x] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    private fun createTintedConcreteBitmap(size: Int, br: Int, bg: Int, bb: Int, noise: Int = 22): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(br * 31 + bg * 17 + bb * 7)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val n = rng.nextInt(-noise, noise + 1)
                val seam = if (x == 0 || y == 0 || x == size - 1 || y == size - 1) -22 else 0
                val r = (br + n + seam).coerceIn(0, 255)
                val g = (bg + n + seam).coerceIn(0, 255)
                val b = (bb + n + seam).coerceIn(0, 255)
                pixels[y * size + x] = Color.rgb(r, g, b)
            }
        }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }

    fun getTextureId(mat: MaterialId): Int = textureMap[mat] ?: (textureMap[MaterialId.WALLPAPER] ?: 0)

    fun release() {
        if (textureMap.isEmpty()) return
        val ids = textureMap.values.toIntArray()
        GLES30.glDeleteTextures(ids.size, ids, 0)
        textureMap.clear()
    }

    private fun uploadBitmap(bmp: Bitmap, linear: Boolean): Int {
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val id = ids[0]
        val filter = if (linear) GLES30.GL_LINEAR else GLES30.GL_NEAREST
        val wrap = if (linear) GLES30.GL_CLAMP_TO_EDGE else GLES30.GL_REPEAT
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, id)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, filter)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, wrap)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, wrap)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        bmp.recycle()
        return id
    }

    private fun buildBitmap(size: Int, pixels: IntArray): Bitmap {
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.setPixels(pixels, 0, size, 0, 0, size, size)
        return bmp
    }

    private fun createRadialFlareBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val half = (size - 1) * 0.5f
        var idx = 0
        for (y in 0 until size) {
            val dy = (y - half) / half
            for (x in 0 until size) {
                val dx = (x - half) / half
                val d = sqrt(dx * dx + dy * dy).coerceIn(0f, 1f)
                val core = (1f - d) * (1f - d) * (1f - d)
                // Subtle horizontal anamorphic VHS streak
                val streak = ((1f - abs(dy) * 3.8f).coerceIn(0f, 1f)) * (1f - abs(dx)) * 0.35f
                val alpha = ((core + streak).coerceIn(0f, 1f) * 255).toInt()
                pixels[idx++] = Color.argb(alpha, 255, 255, 255)
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createCarpetBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(101)
        var idx = 0
        for (y in 0 until size) {
            val sy = sin(y * 0.21)
            for (x in 0 until size) {
                val n = rng.nextInt(-18, 19)
                val patch = (sin(x * 0.25) * sy * 10).toInt()
                val weave = if ((x + y) % 2 == 0) 5 else -4
                pixels[idx++] = Color.rgb(
                    (146 + n + patch + weave).coerceIn(0, 255),
                    (128 + n + patch + weave).coerceIn(0, 255),
                    (62 + n / 2 + patch / 2).coerceIn(0, 255)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createWallpaperBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(202)
        var idx = 0
        for (y in 0 until size) {
            val stain = if (y > size * 3 / 4) ((y - size * 3 / 4) * 1.8f).toInt() else 0
            val my = abs((y % 16) - 8)
            for (x in 0 until size) {
                val stripe = when (x % 8) { 0 -> -18; 1, 4 -> 8; else -> 0 }
                val mx = abs((x % 16) - 8)
                val motif = if (mx + my in 3..4) -14 else 0
                val n = rng.nextInt(-9, 10)
                pixels[idx++] = Color.rgb(
                    (196 + stripe + motif + n - stain).coerceIn(0, 255),
                    (179 + stripe + motif + n - stain).coerceIn(0, 255),
                    (92 + stripe / 2 + motif / 2 + n / 2 - stain / 2).coerceIn(0, 255)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createCeilingTileBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(303)
        val borderColor = Color.rgb(112, 108, 86)
        var idx = 0
        for (y in 0 until size) {
            val yBorder = (y < 2 || y >= size - 1 || y == size / 2)
            for (x in 0 until size) {
                if (yBorder || x < 2 || x >= size - 1 || x == size / 2) pixels[idx++] = borderColor
                else {
                    val speck = if (rng.nextFloat() < 0.14f) -22 else rng.nextInt(-8, 9)
                    pixels[idx++] = Color.rgb((182 + speck).coerceIn(0, 255), (176 + speck).coerceIn(0, 255), (138 + speck).coerceIn(0, 255))
                }
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createBaseboardBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(404)
        var idx = 0
        for (y in 0 until size) {
            val bevel = if (y < 8) 14 else if (y > size - 6) -16 else 0
            for (x in 0 until size) {
                val grain = rng.nextInt(-6, 7)
                pixels[idx++] = Color.rgb((74 + bevel + grain).coerceIn(0, 255), (58 + bevel + grain).coerceIn(0, 255), (38 + bevel / 2 + grain).coerceIn(0, 255))
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createWoodPixels(size: Int, baseR: Int, baseG: Int, baseB: Int): IntArray {
        val pixels = IntArray(size * size)
        val rng = Random(baseR * 31 + baseG)
        var idx = 0
        for (y in 0 until size) {
            val plankLine = if (y % 16 == 0) -28 else 0
            for (x in 0 until size) {
                val streak = (sin(y * 0.6 + sin(x * 0.08) * 3.0) * 10).toInt()
                val n = rng.nextInt(-6, 7)
                pixels[idx++] = Color.rgb(
                    (baseR + streak + plankLine + n).coerceIn(0, 255),
                    (baseG + streak + plankLine + n).coerceIn(0, 255),
                    (baseB + streak / 2 + plankLine + n).coerceIn(0, 255)
                )
            }
        }
        return pixels
    }

    private fun createWoodBitmap(size: Int, r: Int, g: Int, b: Int) = buildBitmap(size, createWoodPixels(size, r, g, b))

    private fun createCrateBitmap(size: Int): Bitmap {
        val pixels = createWoodPixels(size, 134, 102, 58)
        val dark = Color.rgb(72, 52, 28)
        for (i in 0 until size) {
            for (t in 0..4) {
                pixels[t * size + i] = dark; pixels[(size - 1 - t) * size + i] = dark
                pixels[i * size + t] = dark; pixels[i * size + (size - 1 - t)] = dark
            }
            if (i in 3 until size - 3) {
                pixels[i * size + i] = dark
                pixels[i * size + (i + 1).coerceAtMost(size - 1)] = dark
                pixels[(i + 1).coerceAtMost(size - 1) * size + i] = dark
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createConcreteBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(505)
        var idx = 0
        for (y in 0 until size) {
            val yJoint = (y % 32 == 0)
            val sy = sin(y * 0.24)
            for (x in 0 until size) {
                val joint = yJoint || (x % 32 == 0)
                val blotch = (sin(x * 0.22) * sy * 14).toInt()
                val n = rng.nextInt(-14, 15)
                val base = if (joint) 72 else 118
                pixels[idx++] = Color.rgb((base + blotch + n).coerceIn(0, 255), (base + 2 + blotch + n).coerceIn(0, 255), (base + 5 + blotch + n).coerceIn(0, 255))
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createMetalBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(606)
        var idx = 0
        for (y in 0 until size) {
            val brush = rng.nextInt(-7, 8)
            val ySeam = y == 0 || y == size - 1
            val yRivet = y == 6 || y == size - 7
            for (x in 0 until size) {
                val c = when {
                    yRivet && (x == 6 || x == size - 7) -> 148
                    ySeam || x == 0 || x == size - 1 -> 52
                    else -> (98 + brush + rng.nextInt(-5, 6)).coerceIn(0, 255)
                }
                pixels[idx++] = Color.rgb(c - 4, c, c + 6)
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createRustPipeBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(707)
        var idx = 0
        for (y in 0 until size) {
            val sy = sin(y * 0.35)
            for (x in 0 until size) {
                val rust = (sin(x * 0.25) * sy * 18).toInt()
                val n = rng.nextInt(-12, 13)
                pixels[idx++] = Color.rgb((108 + rust + n).coerceIn(0, 255), (74 + rust / 2 + n / 2).coerceIn(0, 255), (56 + n / 2).coerceIn(0, 255))
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createLampBitmap(size: Int, r: Int, g: Int, b: Int): Bitmap {
        val pixels = IntArray(size * size)
        var idx = 0
        for (y in 0 until size) {
            val yEdge = y < 3 || y >= size - 3
            val tube = if (y % 12 in 0..1) -12 else 0
            for (x in 0 until size) {
                val edge = if (yEdge || x < 3 || x >= size - 3) -24 else 0
                pixels[idx++] = Color.rgb((r + edge + tube).coerceIn(0, 255), (g + edge + tube).coerceIn(0, 255), (b + edge + tube).coerceIn(0, 255))
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createAnomalyWallBitmap(size: Int): Bitmap {
        // Dark, damp stained Backrooms wall with a jagged vertical dark fissure and faint crimson depth.
        val pixels = IntArray(size * size)
        val rng = Random(999)
        var idx = 0
        for (y in 0 until size) {
            val damp = if (y > size / 2) ((y - size / 2) * 0.65f).toInt() else 0
            val crackCenter = size * 0.5f + sin(y * 0.24) * 5.0 + sin(y * 0.67) * 2.2
            for (x in 0 until size) {
                val distCrack = abs(x - crackCenter)
                val n = rng.nextInt(-6, 7)
                if (distCrack < 1.8) {
                    // Deep pitch crack with faint crimson anomaly ember
                    val ember = if (sin(y * 0.19) > 0.2) 38 else 12
                    pixels[idx++] = Color.rgb(18 + ember, 6, 6)
                } else if (distCrack < 4.5) {
                    val stain = ((4.5 - distCrack) * 6.0).toInt()
                    pixels[idx++] = Color.rgb((44 - stain + n).coerceIn(8, 70), (28 - stain + n).coerceIn(6, 52), (24 - stain + n).coerceIn(6, 46))
                } else {
                    val stripe = if (x % 8 == 0) -6 else 0
                    pixels[idx++] = Color.rgb(
                        (56 + stripe + n - damp).coerceIn(14, 78),
                        (50 + stripe + n - damp).coerceIn(12, 70),
                        (34 + stripe / 2 + n - damp / 2).coerceIn(10, 52)
                    )
                }
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createCardboardBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(1203)
        var idx = 0
        for (y in 0 until size) {
            val ridge = if (y % 4 == 0) -7 else 3
            val seam = y == size / 2 || y == 1 || y == size - 2
            for (x in 0 until size) {
                val n = rng.nextInt(-7, 8)
                val baseR = if (seam) 118 else 166
                val baseG = if (seam) 92 else 132
                val baseB = if (seam) 56 else 84
                pixels[idx++] = Color.rgb(
                    (baseR + ridge + n).coerceIn(0, 255),
                    (baseG + ridge + n).coerceIn(0, 255),
                    (baseB + ridge / 2 + n).coerceIn(0, 255)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createToolboxBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(1409)
        var idx = 0
        for (y in 0 until size) {
            val border = y < 3 || y >= size - 3 || y == size / 3
            for (x in 0 until size) {
                val n = rng.nextInt(-6, 7)
                if (border || x < 3 || x >= size - 3) {
                    pixels[idx++] = Color.rgb(92, 26, 24)
                } else {
                    pixels[idx++] = Color.rgb((152 + n).coerceIn(0, 255), (44 + n / 2).coerceIn(0, 255), (38 + n / 2).coerceIn(0, 255))
                }
            }
        }
        return buildBitmap(size, pixels)
    }

    private fun createEntityBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(808)
        for (y in 0 until size) {
            val band = if ((y / 4) % 2 == 0) 2 else -2
            for (x in 0 until size) {
                val streak = if (x % 6 == 0) -4 else 0
                val v = (rng.nextInt(26, 44) + band + streak).coerceIn(14, 52)
                pixels[y * size + x] = Color.rgb(v, (v - 2).coerceAtLeast(10), (v - 3).coerceAtLeast(8))
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Pale desaturated hazmat yellow suit (distinct from mustard Level 0 wallpaper). */
    private fun createHazmatSuitBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(1903)
        for (y in 0 until size) {
            val seam = (y % 8 == 0)
            for (x in 0 until size) {
                val weave = if (((x + y) % 2) == 0) 3 else -3
                val n = rng.nextInt(-5, 6) + weave + (if (seam) -14 else 0)
                pixels[y * size + x] = Color.rgb(
                    (226 + n).coerceIn(170, 245),
                    (214 + n).coerceIn(160, 236),
                    (138 + n / 2).coerceIn(96, 168)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Matte charcoal-black visor, gloves, boots, belt & shoulder straps. */
    private fun createHazmatDarkBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(2044)
        for (y in 0 until size) {
            val sheen = if (y in (size / 4)..(size / 3)) 10 else 0
            for (x in 0 until size) {
                val n = rng.nextInt(-3, 5)
                val v = (32 + sheen + n).coerceIn(18, 56)
                pixels[y * size + x] = Color.rgb(v, (v + 1).coerceAtMost(60), (v + 3).coerceAtMost(64))
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Worn, mud-stained, and ripped yellow hazmat suit for fallen NPC explorers. */
    private fun createWornHazmatSuitBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(7741)
        for (y in 0 until size) {
            val seam = (y % 12 == 0)
            for (x in 0 until size) {
                val weave = if (((x + y) % 2) == 0) 3 else -3
                val grime = ((sin(x * 0.21) + sin(y * 0.17) + sin((x + y) * 0.11)) * 18.0).toInt()
                val n = rng.nextInt(-9, 10) + weave + (if (seam) -16 else 0)

                // Jagged dark fabric tears exposing dark under-suit
                val tearA = (x in 10..26 && abs((y - 18) - ((x - 18) / 2)) <= 2)
                val tearB = (x in 36..52 && abs((y - 44) + ((x - 44) / 3)) <= 2)
                val tearEdge = (x in 9..27 && abs((y - 18) - ((x - 18) / 2)) == 3) ||
                    (x in 35..53 && abs((y - 44) + ((x - 44) / 3)) == 3)
                val stain = ((x - 44) * (x - 44) + (y - 20) * (y - 20)) < 110 ||
                    ((x - 18) * (x - 18) + (y - 46) * (y - 46)) < 90

                pixels[y * size + x] = when {
                    tearA || tearB -> {
                        val dv = (28 + rng.nextInt(-6, 7)).coerceIn(14, 44)
                        Color.rgb(dv + 4, dv + 2, dv)
                    }
                    tearEdge -> {
                        // Frayed scorched/dirty rim around rip
                        Color.rgb((108 + n).coerceIn(72, 138), (94 + n).coerceIn(64, 124), (58 + n / 2).coerceIn(36, 86))
                    }
                    else -> {
                        val stainDrop = if (stain) -42 else 0
                        val r = (196 + grime + n + stainDrop).coerceIn(92, 224)
                        val g = (178 + grime + n + stainDrop).coerceIn(82, 210)
                        val b = (102 + grime / 2 + n / 2 + stainDrop / 2).coerceIn(46, 138)
                        Color.rgb(r, g, b)
                    }
                }
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Natural matte off-white paper sheet (non-emissive). */
    private fun createPaperMatteBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(3109)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val n = rng.nextInt(-6, 7)
                val edge = if (x == 0 || y == 0 || x == size - 1 || y == size - 1) -18 else 0
                pixels[y * size + x] = Color.rgb(
                    (214 + n + edge).coerceIn(160, 236),
                    (206 + n + edge).coerceIn(152, 228),
                    (182 + n + edge).coerceIn(132, 206)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Folded matte cotton/linen rag & bandage fabric (non-emissive). */
    private fun createClothMatteBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(3311)
        for (y in 0 until size) {
            val fold = if (y % 6 == 0) -10 else 0
            for (x in 0 until size) {
                val weave = if (((x + y) and 1) == 0) 4 else -4
                val n = rng.nextInt(-5, 6) + weave + fold
                pixels[y * size + x] = Color.rgb(
                    (192 + n).coerceIn(138, 216),
                    (188 + n).coerceIn(134, 212),
                    (176 + n).coerceIn(124, 200)
                )
            }
        }
        return buildBitmap(size, pixels)
    }

    /** Muted industrial teal-green chemical vial glass (non-emissive). */
    private fun createChemGreenBitmap(size: Int): Bitmap {
        val pixels = IntArray(size * size)
        val rng = Random(3529)
        for (y in 0 until size) {
            val highlight = if (y in (size / 5)..(size / 3)) 18 else 0
            for (x in 0 until size) {
                val n = rng.nextInt(-6, 7) + highlight
                pixels[y * size + x] = Color.rgb(
                    (58 + n / 2).coerceIn(32, 98),
                    (132 + n).coerceIn(82, 174),
                    (112 + n).coerceIn(72, 152)
                )
            }
        }
        return buildBitmap(size, pixels)
    }
}
