package com.kinggallery.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.sqrt
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Native OpenGL ES Minecraft skin preview.
 * Uses the 64x64 modern skin atlas, including the second/outer layer.
 */
class SkinViewer(context: Context, private val skinFile: File) : GLSurfaceView(context) {
    private val skinRenderer = SkinRenderer(skinFile)
    private var previousX = 0f
    private var previousY = 0f
    private var previousDistance = 0f

    init {
        setEGLContextClientVersion(2)
        setRenderer(skinRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        preserveEGLContextOnPause = true
    }

    fun setSlim(enabled: Boolean) = skinRenderer.setSlim(enabled)
    fun zoomIn() = skinRenderer.zoom(1.12f)
    fun zoomOut() = skinRenderer.zoom(1f / 1.12f)
    fun resetView() = skinRenderer.resetView()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                previousX = event.x
                previousY = event.y
                previousDistance = 0f
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                if (event.pointerCount >= 2) previousDistance = pointerDistance(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (event.pointerCount >= 2) {
                    val distance = pointerDistance(event)
                    if (previousDistance > 0f && distance > 0f) {
                        skinRenderer.zoom(distance / previousDistance)
                    }
                    previousDistance = distance
                } else {
                    val dx = event.x - previousX
                    val dy = event.y - previousY
                    skinRenderer.rotate(dx * 0.65f, dy * 0.35f)
                    previousX = event.x
                    previousY = event.y
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                previousDistance = 0f
                return true
            }
        }
        return true
    }

    private fun pointerDistance(event: MotionEvent): Float {
        if (event.pointerCount < 2) return 0f
        val dx = event.getX(0) - event.getX(1)
        val dy = event.getY(0) - event.getY(1)
        return sqrt(dx * dx + dy * dy)
    }
}

private class SkinRenderer(private val file: File) : GLSurfaceView.Renderer {
    private var program = 0
    private var texture = 0
    private var angle = -18f
    private var tilt = 0f
    private var zoomLevel = 1f
    private var slim = false
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var positionHandle = 0
    private var uvHandle = 0
    private var matrixHandle = 0
    private var samplerHandle = 0
    private var bitmapWidth = 64
    private var bitmapHeight = 64

    @Synchronized fun rotate(dx: Float, dy: Float) {
        angle = (angle + dx) % 360f
        tilt = (tilt + dy).coerceIn(-35f, 35f)
    }
    @Synchronized fun zoom(factor: Float) {
        zoomLevel = (zoomLevel * factor).coerceIn(0.65f, 2.2f)
    }
    @Synchronized fun setSlim(value: Boolean) { slim = value }
    @Synchronized fun resetView() { angle = -18f; tilt = 0f; zoomLevel = 1f }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.025f, 0.075f, 0.06f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        val vertex = """
            attribute vec3 aPosition;
            attribute vec2 aUv;
            uniform mat4 uMvp;
            varying vec2 vUv;
            void main() { gl_Position = uMvp * vec4(aPosition, 1.0); vUv = aUv; }
        """.trimIndent()
        val fragment = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uTexture;
            void main() {
                vec4 color = texture2D(uTexture, vUv);
                if (color.a < 0.08) discard;
                gl_FragColor = color;
            }
        """.trimIndent()
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, compileShader(GLES20.GL_VERTEX_SHADER, vertex))
            GLES20.glAttachShader(it, compileShader(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glLinkProgram(it)
        }
        val link = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, link, 0)
        if (link[0] == 0) {
            GLES20.glDeleteProgram(program)
            program = 0
            return
        }
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        uvHandle = GLES20.glGetAttribLocation(program, "aUv")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
        samplerHandle = GLES20.glGetUniformLocation(program, "uTexture")

        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        if (bitmap != null) {
            bitmapWidth = bitmap.width
            bitmapHeight = bitmap.height
            val normalized = if (bitmap.width != 64 || bitmap.height != 64) {
                Bitmap.createScaledBitmap(bitmap, 64, 64, false).also { bitmap.recycle() }
            } else bitmap
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, normalized, 0)
            normalized.recycle()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / max(1, height)
        Matrix.perspectiveM(projection, 0, 34f, ratio, 1.5f, 140f)
        Matrix.setLookAtM(view, 0, 0f, 16f, 62f, 0f, 16f, 0f, 0f, 1f, 0f)
    }

    @Synchronized
    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (texture == 0 || program == 0) return
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(samplerHandle, 0)

        Matrix.setIdentityM(model, 0)
        Matrix.scaleM(model, 0, zoomLevel, zoomLevel, zoomLevel)
        Matrix.rotateM(model, 0, tilt, 1f, 0f, 0f)
        Matrix.rotateM(model, 0, angle, 0f, 1f, 0f)

        // Head, torso, arms and legs. Coordinates use Minecraft's 1-pixel = 1-unit scale.
        val armWidth = if (slim) 3f else 4f
        drawBox(-0f, 28f, 0f, 8f, 8f, 8f, faces(8,8,8,8, 24,8,8,8, 0,8,8,8, 16,8,8,8, 8,0,8,8, 16,0,8,8))
        drawBox(0f, 18f, 0f, 8f, 12f, 4f, faces(20,20,8,12, 32,20,8,12, 16,20,4,12, 28,20,4,12, 20,16,8,4, 28,16,8,4))
        drawBox(-6f, 18f, 0f, armWidth, 12f, 4f, faces(44,20,4,12, 52,20,4,12, 40,20,4,12, 48,20,4,12, 44,16,4,4, 48,16,4,4))
        drawBox(6f, 18f, 0f, armWidth, 12f, 4f, faces(36,52,4,12, 44,52,4,12, 32,52,4,12, 40,52,4,12, 36,48,4,4, 40,48,4,4))
        drawBox(-2f, 6f, 0f, 4f, 12f, 4f, faces(4,20,4,12, 12,20,4,12, 0,20,4,12, 8,20,4,12, 4,16,4,4, 8,16,4,4))
        drawBox(2f, 6f, 0f, 4f, 12f, 4f, faces(20,52,4,12, 28,52,4,12, 16,52,4,12, 24,52,4,12, 20,48,4,4, 24,48,4,4))

        // Second skin layer: transparent hat, jacket, sleeves and trousers.
        drawBox(0f, 28f, 0f, 8.5f, 8.5f, 8.5f, faces(40,8,8,8, 56,8,8,8, 32,8,8,8, 48,8,8,8, 40,0,8,8, 48,0,8,8))
        drawBox(0f, 18f, 0f, 8.35f, 12.35f, 4.35f, faces(20,36,8,12, 32,36,8,12, 16,36,4,12, 28,36,4,12, 20,32,8,4, 28,32,8,4))
        drawBox(-6f, 18f, 0f, armWidth + 0.35f, 12.35f, 4.35f, faces(44,36,4,12, 52,36,4,12, 40,36,4,12, 48,36,4,12, 44,32,4,4, 48,32,4,4))
        drawBox(6f, 18f, 0f, armWidth + 0.35f, 12.35f, 4.35f, faces(52,52,4,12, 60,52,4,12, 48,52,4,12, 56,52,4,12, 52,48,4,4, 56,48,4,4))
        drawBox(-2f, 6f, 0f, 4.3f, 12.35f, 4.35f, faces(4,36,4,12, 12,36,4,12, 0,36,4,12, 8,36,4,12, 4,32,4,4, 8,32,4,4))
        drawBox(2f, 6f, 0f, 4.3f, 12.35f, 4.35f, faces(4,52,4,12, 12,52,4,12, 0,52,4,12, 8,52,4,12, 4,48,4,4, 8,48,4,4))
    }

    // Face order: front, back, left, right, top, bottom.
    private fun faces(vararg values: Int): List<IntArray> =
        (0 until 6).map { i -> intArrayOf(values[i * 4], values[i * 4 + 1], values[i * 4 + 2], values[i * 4 + 3]) }

    private fun drawBox(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float, uvRects: List<IntArray>) {
        val x0 = cx - w / 2f; val x1 = cx + w / 2f
        val y0 = cy - h / 2f; val y1 = cy + h / 2f
        val z0 = cz - d / 2f; val z1 = cz + d / 2f
        val facePoints = arrayOf(
            floatArrayOf(x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1), // front
            floatArrayOf(x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0), // back
            floatArrayOf(x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0), // left
            floatArrayOf(x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1), // right
            floatArrayOf(x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0), // top
            floatArrayOf(x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1)  // bottom
        )
        val positions = FloatArray(108)
        val uvs = FloatArray(72)
        val order = intArrayOf(0,1,2,0,2,3)
        var p = 0; var t = 0
        for (face in 0..5) {
            val rect = uvRects[face]
            val u0 = rect[0] / 64f
            val vTop = 1f - rect[1] / 64f
            val u1 = (rect[0] + rect[2]) / 64f
            val vBottom = 1f - (rect[1] + rect[3]) / 64f
            val faceUv = arrayOf(floatArrayOf(u0,vBottom), floatArrayOf(u1,vBottom), floatArrayOf(u1,vTop), floatArrayOf(u0,vTop))
            for (index in order) {
                val point = facePoints[face]
                positions[p++] = point[index*3]
                positions[p++] = point[index*3+1]
                positions[p++] = point[index*3+2]
                uvs[t++] = faceUv[index][0]
                uvs[t++] = faceUv[index][1]
            }
        }
        val posBuffer = ByteBuffer.allocateDirect(positions.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(positions).apply { position(0) }
        val uvBuffer = ByteBuffer.allocateDirect(uvs.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(uvs).apply { position(0) }
        val mv = FloatArray(16)
        Matrix.multiplyMM(mv, 0, view, 0, model, 0)
        Matrix.multiplyMM(mvp, 0, projection, 0, mv, 0)
        GLES20.glUniformMatrix4fv(matrixHandle, 1, false, mvp, 0)
        GLES20.glEnableVertexAttribArray(positionHandle)
        GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, 0, posBuffer)
        GLES20.glEnableVertexAttribArray(uvHandle)
        GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, 0, uvBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36)
        GLES20.glDisableVertexAttribArray(positionHandle)
        GLES20.glDisableVertexAttribArray(uvHandle)
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
