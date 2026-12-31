package com.backrooms.vhs.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.GLES30
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.Log
import com.backrooms.vhs.game.ChalkColorKind
import com.backrooms.vhs.game.ChalkMark
import com.backrooms.vhs.game.ChalkStickerKind
import com.backrooms.vhs.game.ChalkStickerModeManager
import com.backrooms.vhs.game.NotePlacementModeManager
import com.backrooms.vhs.game.WorldNote
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * OpenGL ES 3.0 textured quad decal renderer for 3D floor & wall `chalk_tape` marks
 * (6 tactical stickers + custom short phrases) and translucent placement ghost previews.
 * Uses an LRU GL texture cache generated via Android Canvas so decals are razor-sharp
 * on both floors and walls with zero external asset files and zero z-fighting.
 */
class ChalkDecalRenderer {
    private var program = 0
    private var uViewProj = -1
    private var uModel = -1
    private var uTex = -1
    private var uAlpha = -1
    private var uTint = -1
    private var vbo = 0

    private val modelMat = FloatArray(16)
    private val basisMat = FloatArray(16)
    private val rotMat = FloatArray(16)
    private val scaleMat = FloatArray(16)
    private val tmpMat = FloatArray(16)

    // LRU cache of (key -> GL texture id)
    private val texCache = object : LinkedHashMap<String, Int>(48, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Int>): Boolean {
            if (size > MAX_CACHED_TEXTURES) {
                val ids = intArrayOf(eldest.value)
                GLES30.glDeleteTextures(1, ids, 0)
                return true
            }
            return false
        }
    }

    fun init() {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        if (vs == 0 || fs == 0) {
            if (vs != 0) GLES30.glDeleteShader(vs)
            if (fs != 0) GLES30.glDeleteShader(fs)
            program = 0
            return
        }
        program = GLES30.glCreateProgram()
        GLES30.glAttachShader(program, vs)
        GLES30.glAttachShader(program, fs)
        GLES30.glLinkProgram(program)
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)

        val linkStatus = IntArray(1)
        GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            Log.e("ChalkDecalRenderer", "Program link failed: ${GLES30.glGetProgramInfoLog(program)}")
            GLES30.glDeleteProgram(program)
            program = 0
            return
        }

        uViewProj = GLES30.glGetUniformLocation(program, "uViewProj")
        uModel = GLES30.glGetUniformLocation(program, "uModel")
        uTex = GLES30.glGetUniformLocation(program, "uTex")
        uAlpha = GLES30.glGetUniformLocation(program, "uAlpha")
        uTint = GLES30.glGetUniformLocation(program, "uTint")

        // Unit quad in XY plane centered at origin: x, y, z, u, v
        val quad = floatArrayOf(
            -0.5f, -0.5f, 0f, 0f, 1f,
             0.5f, -0.5f, 0f, 1f, 1f,
             0.5f,  0.5f, 0f, 1f, 0f,
            -0.5f, -0.5f, 0f, 0f, 1f,
             0.5f,  0.5f, 0f, 1f, 0f,
            -0.5f,  0.5f, 0f, 0f, 0f
        )
        val buf: FloatBuffer = ByteBuffer.allocateDirect(quad.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(quad)
        buf.position(0)

        val ids = IntArray(1)
        GLES30.glGenBuffers(1, ids, 0)
        vbo = ids[0]
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, quad.size * 4, buf, GLES30.GL_STATIC_DRAW)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
    }

    fun onContextLost() {
        program = 0
        vbo = 0
        texCache.clear()
    }

    fun renderMarks(
        viewProj: FloatArray,
        marks: List<ChalkMark>,
        currentFloor: Int,
        camX: Float,
        camZ: Float
    ) {
        if (program == 0 || vbo == 0 || marks.isEmpty()) return
        beginPass(viewProj)
        val maxDistSq = 30f * 30f
        for (i in marks.indices) {
            val m = marks[i]
            if (m.floor != currentFloor) continue
            val dx = m.x - camX
            val dz = m.z - camZ
            if (dx * dx + dz * dz > maxDistSq) continue

            val kind = ChalkStickerKind.fromId(m.stickerId)
            val color = ChalkColorKind.fromId(m.colorId)
            val texId = getOrCreateTexture(kind, color, m.text, isPreview = false)
            val sizeW = if (kind == ChalkStickerKind.TEXT && m.text.length > 6) 0.96f else 0.70f
            val sizeH = if (kind == ChalkStickerKind.TEXT) 0.48f else 0.70f

            buildSurfaceMatrix(m.x, m.y, m.z, m.nx, m.ny, m.nz, m.rotDeg, sizeW, sizeH)
            drawQuad(texId, alpha = m.alpha.coerceIn(0.20f, 0.98f), tintR = 1f, tintG = 1f, tintB = 1f)
        }
        endPass()
    }

    fun renderPreview(
        viewProj: FloatArray,
        mode: ChalkStickerModeManager,
        timeSec: Float
    ) {
        if (program == 0 || vbo == 0 || !mode.active || !mode.previewValid) return
        beginPass(viewProj)
        val kind = mode.selectedSticker
        val color = mode.selectedColor
        val texId = getOrCreateTexture(kind, color, mode.customText, isPreview = true)
        val sizeW = if (kind == ChalkStickerKind.TEXT && mode.customText.length > 6) 0.96f else 0.70f
        val sizeH = if (kind == ChalkStickerKind.TEXT) 0.48f else 0.70f

        buildSurfaceMatrix(
            mode.previewX, mode.previewY, mode.previewZ,
            mode.previewNx, mode.previewNy, mode.previewNz,
            mode.rotDeg, sizeW, sizeH
        )
        val pulse = 0.56f + 0.16f * sin(timeSec * 5.2f)
        drawQuad(texId, alpha = pulse, tintR = 1f, tintG = 1f, tintB = 1f)
        endPass()
    }

    fun renderNotes(
        viewProj: FloatArray,
        notes: List<WorldNote>,
        currentFloor: Int,
        camX: Float,
        camZ: Float
    ) {
        if (program == 0 || vbo == 0 || notes.isEmpty()) return
        beginPass(viewProj)
        val maxDistSq = 26f * 26f
        for (i in notes.indices) {
            val n = notes[i]
            if (n.floor != currentFloor) continue
            val dx = n.x - camX
            val dz = n.z - camZ
            if (dx * dx + dz * dz > maxDistSq) continue

            val texId = getOrCreateNoteTexture(isLore = n.isLore, isPreview = false)
            buildSurfaceMatrix(n.x, n.y, n.z, n.nx, n.ny, n.nz, n.rotDeg, 0.38f, 0.48f)
            drawQuad(texId, alpha = 0.98f, tintR = 1f, tintG = 1f, tintB = 1f)
        }
        endPass()
    }

    fun renderNotePreview(
        viewProj: FloatArray,
        mode: NotePlacementModeManager,
        timeSec: Float
    ) {
        if (program == 0 || vbo == 0 || !mode.active || !mode.previewValid) return
        beginPass(viewProj)
        val texId = getOrCreateNoteTexture(isLore = false, isPreview = true)
        buildSurfaceMatrix(
            mode.previewX, mode.previewY, mode.previewZ,
            mode.previewNx, mode.previewNy, mode.previewNz,
            mode.rotDeg, 0.38f, 0.48f
        )
        val pulse = 0.62f + 0.16f * sin(timeSec * 5.0f)
        drawQuad(texId, alpha = pulse, tintR = 0.72f, tintG = 1.0f, tintB = 0.85f)
        endPass()
    }

    private fun getOrCreateNoteTexture(isLore: Boolean, isPreview: Boolean): Int {
        val key = "note|lore=$isLore|prev=$isPreview"
        texCache[key]?.let { return it }

        val w = 256
        val h = 320
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Paper background (aged yellow parchment for lore vs cleaner off-white sheet for player)
        val paperColor = if (isLore) Color.argb(250, 224, 206, 160) else Color.argb(250, 236, 233, 222)
        paint.style = Paint.Style.FILL
        paint.color = paperColor
        canvas.drawRoundRect(RectF(18f, 22f, w - 18f, h - 18f), 6f, 6f, paint)

        // Subtle age stains on lore notes
        if (isLore) {
            paint.color = Color.argb(46, 128, 96, 46)
            canvas.drawCircle(52f, 260f, 36f, paint)
            canvas.drawCircle(206f, 76f, 26f, paint)
        }

        // Border stroke
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = if (isPreview) 6f else 4f
        paint.color = when {
            isPreview -> Color.argb(235, 102, 226, 179)
            isLore -> Color.argb(215, 120, 96, 56)
            else -> Color.argb(200, 146, 140, 122)
        }
        if (isPreview) {
            paint.pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
        }
        canvas.drawRoundRect(RectF(18f, 22f, w - 18f, h - 18f), 6f, 6f, paint)
        paint.pathEffect = null

        // Top amber masking tape strip
        paint.style = Paint.Style.FILL
        paint.color = if (isLore) Color.argb(210, 190, 152, 74) else Color.argb(225, 226, 186, 82)
        canvas.drawRect(RectF(w * 0.30f, 8f, w * 0.70f, 36f), paint)

        // Faux handwritten / typed ink lines so the note reads as text in 3D space
        paint.color = if (isLore) Color.argb(190, 56, 44, 28) else Color.argb(200, 36, 38, 34)
        paint.strokeWidth = 6f
        paint.strokeCap = Paint.Cap.ROUND
        val widths = floatArrayOf(0.68f, 0.74f, 0.56f, 0.72f, 0.62f, 0.44f, 0.66f)
        for (idx in widths.indices) {
            val ly = 72f + idx * 30f
            val x1 = 42f + (w - 84f) * widths[idx]
            canvas.drawLine(42f, ly, x1, ly + (if (isLore && idx % 2 == 0) 2.5f else 0f), paint)
        }

        // Small red corner mark on lore notes or signature bar on player notes
        paint.color = if (isLore) Color.argb(180, 178, 52, 46) else Color.argb(150, 82, 118, 96)
        canvas.drawRect(RectF(156f, h - 46f, w - 36f, h - 36f), paint)

        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bmp.recycle()

        texCache[key] = texId
        return texId
    }

    private fun beginPass(viewProj: FloatArray) {
        GLES30.glUseProgram(program)
        GLES30.glUniformMatrix4fv(uViewProj, 1, false, viewProj, 0)
        GLES30.glUniform1i(uTex, 0)
        GLES30.glEnable(GLES30.GL_DEPTH_TEST)
        GLES30.glEnable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glPolygonOffset(-2.0f, -2.0f)
        GLES30.glEnable(GLES30.GL_BLEND)
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA)
        GLES30.glDepthMask(false)
        GLES30.glDisable(GLES30.GL_CULL_FACE)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, 5 * 4, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 5 * 4, 3 * 4)
    }

    private fun drawQuad(texId: Int, alpha: Float, tintR: Float, tintG: Float, tintB: Float) {
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniformMatrix4fv(uModel, 1, false, modelMat, 0)
        GLES30.glUniform1f(uAlpha, alpha)
        GLES30.glUniform3f(uTint, tintR, tintG, tintB)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 6)
    }

    private fun endPass() {
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, 0)
        GLES30.glDisable(GLES30.GL_POLYGON_OFFSET_FILL)
        GLES30.glDepthMask(true)
        GLES30.glDisable(GLES30.GL_BLEND)
        GLES30.glEnable(GLES30.GL_CULL_FACE)
    }

    /**
     * Builds an orthonormal surface-aligned model matrix so the XY unit quad sits flush on
     * either floor (normal ~ +Y) or vertical wall (normal in XZ plane), then rotates in-plane
     * by [rotDeg] around the surface normal.
     */
    private fun buildSurfaceMatrix(
        px: Float, py: Float, pz: Float,
        rawNx: Float, rawNy: Float, rawNz: Float,
        rotDeg: Float,
        scaleW: Float,
        scaleH: Float
    ) {
        val len = sqrt(rawNx * rawNx + rawNy * rawNy + rawNz * rawNz).coerceAtLeast(1e-4f)
        val nx = rawNx / len
        val ny = rawNy / len
        val nz = rawNz / len

        // Choose tangent (right) and bitangent (up) on the surface plane
        val ux: Float
        val uy: Float
        val uz: Float
        val vx: Float
        val vy: Float
        val vz: Float
        if (abs(ny) > 0.7f) {
            // Floor decal: right = +X, up = -Z (so arrow pointing right is +X at rot=0)
            ux = 1f; uy = 0f; uz = 0f
            vx = 0f; vy = 0f; vz = -1f
        } else {
            // Wall decal: up = +Y, right = cross(up, normal) = (nz, 0, -nx)
            val rx = nz
            val rz = -nx
            val rLen = sqrt(rx * rx + rz * rz).coerceAtLeast(1e-4f)
            ux = rx / rLen; uy = 0f; uz = rz / rLen
            vx = 0f; vy = 1f; vz = 0f
        }

        // Column-major basis matrix [U, V, N, P] with small anti-z-fighting normal lift
        val lift = 0.008f
        basisMat[0] = ux;  basisMat[1] = uy;  basisMat[2] = uz;  basisMat[3] = 0f
        basisMat[4] = vx;  basisMat[5] = vy;  basisMat[6] = vz;  basisMat[7] = 0f
        basisMat[8] = nx;  basisMat[9] = ny;  basisMat[10] = nz; basisMat[11] = 0f
        basisMat[12] = px + nx * lift; basisMat[13] = py + ny * lift; basisMat[14] = pz + nz * lift; basisMat[15] = 1f

        val rad = Math.toRadians(rotDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        Matrix.setIdentityM(rotMat, 0)
        rotMat[0] = c;  rotMat[1] = s
        rotMat[4] = -s; rotMat[5] = c

        Matrix.setIdentityM(scaleMat, 0)
        scaleMat[0] = scaleW
        scaleMat[5] = scaleH
        scaleMat[10] = 1f

        Matrix.multiplyMM(tmpMat, 0, basisMat, 0, rotMat, 0)
        Matrix.multiplyMM(modelMat, 0, tmpMat, 0, scaleMat, 0)
    }

    private fun getOrCreateTexture(
        kind: ChalkStickerKind,
        color: ChalkColorKind,
        text: String,
        isPreview: Boolean
    ): Int {
        val cleanText = if (kind == ChalkStickerKind.TEXT) text.trim().take(22) else ""
        val key = "${kind.id}|${color.id}|$cleanText|${if (isPreview) 1 else 0}"
        texCache[key]?.let { return it }

        val bmp = renderStickerBitmap(kind, color, cleanText, isPreview)
        val ids = IntArray(1)
        GLES30.glGenTextures(1, ids, 0)
        val texId = ids[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR_MIPMAP_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bmp, 0)
        GLES30.glGenerateMipmap(GLES30.GL_TEXTURE_2D)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, 0)
        bmp.recycle()

        texCache[key] = texId
        return texId
    }

    private fun renderStickerBitmap(
        kind: ChalkStickerKind,
        color: ChalkColorKind,
        text: String,
        isPreview: Boolean
    ): Bitmap {
        val w = if (kind == ChalkStickerKind.TEXT) 384 else 256
        val h = if (kind == ChalkStickerKind.TEXT) 192 else 256
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val mainColor = color.argb.toInt()
        val shadowColor = Color.argb(130, 12, 10, 8)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = shadowColor
            style = Paint.Style.STROKE
            strokeWidth = 22f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = mainColor
            style = Paint.Style.STROKE
            strokeWidth = 16f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = mainColor
            style = Paint.Style.FILL
        }

        if (isPreview) {
            val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(165, Color.red(mainColor), Color.green(mainColor), Color.blue(mainColor))
                style = Paint.Style.STROKE
                strokeWidth = 5f
                pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
            }
            canvas.drawRoundRect(RectF(8f, 8f, w - 8f, h - 8f), 14f, 14f, framePaint)
        }

        when (kind) {
            ChalkStickerKind.ARROW -> {
                // Bold directional arrow pointing right (+X local)
                val p = Path().apply {
                    moveTo(36f, 128f)
                    lineTo(208f, 128f)
                    moveTo(144f, 62f)
                    lineTo(212f, 128f)
                    lineTo(144f, 194f)
                }
                canvas.drawPath(p, shadowPaint)
                canvas.drawPath(p, strokePaint)
                // Tape cross-bar accent near tail
                canvas.drawLine(58f, 102f, 58f, 154f, strokePaint.apply { strokeWidth = 10f })
            }

            ChalkStickerKind.CROSS -> {
                val p = Path().apply {
                    moveTo(46f, 46f); lineTo(210f, 210f)
                    moveTo(210f, 46f); lineTo(46f, 210f)
                }
                canvas.drawPath(p, shadowPaint)
                canvas.drawPath(p, strokePaint)
            }

            ChalkStickerKind.ALERT -> {
                val tri = Path().apply {
                    moveTo(128f, 32f)
                    lineTo(222f, 212f)
                    lineTo(34f, 212f)
                    close()
                }
                canvas.drawPath(tri, shadowPaint)
                canvas.drawPath(tri, strokePaint)
                canvas.drawLine(128f, 88f, 128f, 156f, strokePaint)
                canvas.drawCircle(128f, 186f, 11f, fillPaint)
            }

            ChalkStickerKind.EXIT -> {
                val box = RectF(24f, 52f, 232f, 204f)
                canvas.drawRoundRect(box, 12f, 12f, shadowPaint.apply { strokeWidth = 16f })
                canvas.drawRoundRect(box, 12f, 12f, strokePaint.apply { strokeWidth = 11f })
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = mainColor
                    typeface = Typeface.MONOSPACE
                    isFakeBoldText = true
                    textSize = 62f
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText("EXIT", 128f, 134f, tp)
                // Small stair icon under EXIT
                val stairs = Path().apply {
                    moveTo(64f, 182f); lineTo(92f, 182f); lineTo(92f, 168f)
                    lineTo(124f, 168f); lineTo(124f, 154f); lineTo(156f, 154f)
                    lineTo(156f, 142f); lineTo(190f, 142f)
                }
                canvas.drawPath(stairs, strokePaint.apply { strokeWidth = 8f })
            }

            ChalkStickerKind.REFUGE -> {
                // House / refuge silhouette with center cross/safe mark
                val house = Path().apply {
                    moveTo(34f, 126f)
                    lineTo(128f, 38f)
                    lineTo(222f, 126f)
                    moveTo(62f, 108f)
                    lineTo(62f, 214f)
                    lineTo(194f, 214f)
                    lineTo(194f, 108f)
                }
                canvas.drawPath(house, shadowPaint)
                canvas.drawPath(house, strokePaint)
                canvas.drawLine(128f, 118f, 128f, 182f, strokePaint.apply { strokeWidth = 12f })
                canvas.drawLine(96f, 150f, 160f, 150f, strokePaint)
            }

            ChalkStickerKind.DOT -> {
                canvas.drawCircle(128f, 128f, 76f, shadowPaint)
                canvas.drawCircle(128f, 128f, 76f, strokePaint)
                canvas.drawCircle(128f, 128f, 32f, fillPaint)
            }

            ChalkStickerKind.TEXT -> {
                val display = text.ifBlank { "MARCA" }.uppercase()
                // Subtle translucent dark backing strip like masking tape + chalk lettering
                val stripPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = Color.argb(128, 16, 14, 10)
                    style = Paint.Style.FILL
                }
                canvas.drawRoundRect(RectF(14f, 24f, w - 14f, h - 24f), 12f, 12f, stripPaint)
                canvas.drawRoundRect(
                    RectF(14f, 24f, w - 14f, h - 24f),
                    12f,
                    12f,
                    strokePaint.apply { strokeWidth = 6f }
                )

                val lines = splitPhraseIntoLines(display)
                val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.color = mainColor
                    typeface = Typeface.MONOSPACE
                    isFakeBoldText = true
                    textAlign = Paint.Align.CENTER
                }
                val longest = lines.maxOfOrNull { it.length } ?: 1
                tp.textSize = when {
                    lines.size == 1 && longest <= 8 -> 58f
                    lines.size == 1 && longest <= 13 -> 42f
                    lines.size == 1 -> 31f
                    longest <= 11 -> 38f
                    else -> 30f
                }
                val fm = tp.fontMetrics
                val lineH = fm.descent - fm.ascent
                val totalH = lineH * lines.size
                var y = (h - totalH) * 0.5f - fm.ascent
                val shadowTp = Paint(tp).apply { this.color = Color.argb(175, 10, 8, 6) }
                for (line in lines) {
                    canvas.drawText(line, w * 0.5f + 2f, y + 2f, shadowTp)
                    canvas.drawText(line, w * 0.5f, y, tp)
                    y += lineH
                }
            }
        }
        return bmp
    }

    private fun splitPhraseIntoLines(text: String): List<String> {
        if (text.length <= 12) return listOf(text)
        val mid = text.length / 2
        val spaceIdx = text.indices
            .filter { text[it] == ' ' }
            .minByOrNull { abs(it - mid) }
        return if (spaceIdx != null && spaceIdx in 2 until text.length - 1) {
            listOf(text.substring(0, spaceIdx).trim(), text.substring(spaceIdx + 1).trim())
        } else {
            listOf(text.substring(0, 11), text.substring(11))
        }
    }

    private fun compileShader(type: Int, src: String): Int {
        val id = GLES30.glCreateShader(type)
        GLES30.glShaderSource(id, src)
        GLES30.glCompileShader(id)
        val status = IntArray(1)
        GLES30.glGetShaderiv(id, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e("ChalkDecalRenderer", "Shader compile failed ($type): ${GLES30.glGetShaderInfoLog(id)}")
            GLES30.glDeleteShader(id)
            return 0
        }
        return id
    }

    companion object {
        private const val MAX_CACHED_TEXTURES = 48

        // #version 300 es MUST start at byte 0 with zero leading newline or spaces on OpenGL ES 3.0!
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec3 aPos;
layout(location = 1) in vec2 aUv;
uniform mat4 uViewProj;
uniform mat4 uModel;
out vec2 vUv;
void main() {
    vUv = aUv;
    gl_Position = uViewProj * uModel * vec4(aPos, 1.0);
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
precision mediump float;
in vec2 vUv;
uniform sampler2D uTex;
uniform float uAlpha;
uniform vec3 uTint;
out vec4 fragColor;
void main() {
    vec4 c = texture(uTex, vUv);
    if (c.a < 0.04) discard;
    fragColor = vec4(c.rgb * uTint, c.a * uAlpha);
}
"""
    }
}
