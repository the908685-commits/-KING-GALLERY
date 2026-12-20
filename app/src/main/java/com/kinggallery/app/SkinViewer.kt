package com.kinggallery.app

import android.content.Context
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.MotionEvent
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

class SkinViewer(context: Context, private val skinFile: File) : GLSurfaceView(context) {
    private val skinRenderer = SkinRenderer(skinFile)
    private var previousX = 0f
    init {
        setEGLContextClientVersion(2)
        setRenderer(skinRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> { previousX = event.x; return true }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.x - previousX
                previousX = event.x
                skinRenderer.rotate(dx * 0.7f)
                return true
            }
        }
        return true
    }
}

private class SkinRenderer(private val file: File) : GLSurfaceView.Renderer {
    private var program = 0
    private var texture = 0
    private var angle = -25f
    private val projection = FloatArray(16)
    private val view = FloatArray(16)
    private val model = FloatArray(16)
    private val mvp = FloatArray(16)
    private var positionHandle = 0
    private var uvHandle = 0
    private var matrixHandle = 0
    private var samplerHandle = 0
    private var bitmapWidth = 64
    @Synchronized fun rotate(delta: Float) { angle += delta }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.025f, 0.09f, 0.07f, 1f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glEnable(GLES20.GL_CULL_FACE)
        val vertex = "attribute vec3 aPosition; attribute vec2 aUv; uniform mat4 uMvp; varying vec2 vUv; void main(){ gl_Position=uMvp*vec4(aPosition,1.0); vUv=aUv; }"
        val fragment = "precision mediump float; varying vec2 vUv; uniform sampler2D uTexture; void main(){ vec4 c=texture2D(uTexture,vUv); gl_FragColor=vec4(c.rgb,1.0); }"
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, vertex))
            GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, fragment))
            GLES20.glLinkProgram(it)
        }
        positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
        uvHandle = GLES20.glGetAttribLocation(program, "aUv")
        matrixHandle = GLES20.glGetUniformLocation(program, "uMvp")
        samplerHandle = GLES20.glGetUniformLocation(program, "uTexture")
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        if (bitmap != null) {
            bitmapWidth = bitmap.width
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            texture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            bitmap.recycle()
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        val ratio = width.toFloat() / max(1, height)
        Matrix.frustumM(projection, 0, -ratio, ratio, -1f, 1f, 3f, 120f)
        Matrix.setLookAtM(view, 0, 0f, 15f, 58f, 0f, 15f, 0f, 0f, 1f, 0f)
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        if (texture == 0 || program == 0) return
        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES20.glUniform1i(samplerHandle, 0)
        Matrix.setIdentityM(model, 0)
        Matrix.rotateM(model, 0, angle, 0f, 1f, 0f)
        drawPart(-4f, 22f, 0f, 8f, 8f, 8f, listOf(uv(8,8,8,8),uv(24,8,8,8),uv(0,8,8,8),uv(16,8,8,8),uv(8,0,8,8),uv(16,0,8,8)))
        drawPart(0f, 12f, 0f, 8f, 12f, 4f, listOf(uv(20,20,8,12),uv(32,20,8,12),uv(16,20,4,12),uv(28,20,4,12),uv(20,16,8,4),uv(28,16,8,4)))
        drawPart(-6f, 12f, 0f, 4f, 12f, 4f, listOf(uv(44,20,4,12),uv(52,20,4,12),uv(40,20,4,12),uv(48,20,4,12),uv(44,16,4,4),uv(48,16,4,4)))
        drawPart(6f, 12f, 0f, 4f, 12f, 4f, listOf(uv(44,20,4,12),uv(52,20,4,12),uv(40,20,4,12),uv(48,20,4,12),uv(44,16,4,4),uv(48,16,4,4)))
        drawPart(-2f, 0f, 0f, 4f, 12f, 4f, listOf(uv(4,20,4,12),uv(12,20,4,12),uv(0,20,4,12),uv(8,20,4,12),uv(4,16,4,4),uv(8,16,4,4)))
        drawPart(2f, 0f, 0f, 4f, 12f, 4f, listOf(uv(4,20,4,12),uv(12,20,4,12),uv(0,20,4,12),uv(8,20,4,12),uv(4,16,4,4),uv(8,16,4,4)))
    }

    private fun uv(x: Int, y: Int, w: Int, h: Int): FloatArray {
        val size = if (bitmapWidth >= 64) 64f else 64f
        return floatArrayOf(x/size, 1f-y/size, (x+w)/size, 1f-(y+h)/size)
    }

    private fun drawPart(cx: Float, cy: Float, cz: Float, w: Float, h: Float, d: Float, faces: List<FloatArray>) {
        val x0=cx-w/2; val x1=cx+w/2; val y0=cy-h/2; val y1=cy+h/2; val z0=cz-d/2; val z1=cz+d/2
        val p = arrayOf(
            floatArrayOf(x0,y0,z1, x1,y0,z1, x1,y1,z1, x0,y1,z1),
            floatArrayOf(x1,y0,z0, x0,y0,z0, x0,y1,z0, x1,y1,z0),
            floatArrayOf(x0,y0,z0, x0,y0,z1, x0,y1,z1, x0,y1,z0),
            floatArrayOf(x1,y0,z1, x1,y0,z0, x1,y1,z0, x1,y1,z1),
            floatArrayOf(x0,y1,z1, x1,y1,z1, x1,y1,z0, x0,y1,z0),
            floatArrayOf(x0,y0,z0, x1,y0,z0, x1,y0,z1, x0,y0,z1)
        )
        val positions=FloatArray(6*6*3); val uvs=FloatArray(6*6*2)
        var pi=0; var ti=0
        val order=intArrayOf(0,1,2,0,2,3)
        for (face in 0..5) {
            val rect=faces[face]; val u0=rect[0]; val v0=rect[1]; val u1=rect[2]; val v1=rect[3]
            val faceUv=arrayOf(floatArrayOf(u0,v1),floatArrayOf(u1,v1),floatArrayOf(u1,v0),floatArrayOf(u0,v0))
            for (idx in order) {
                val point=p[face]; positions[pi++]=point[idx*3]; positions[pi++]=point[idx*3+1]; positions[pi++]=point[idx*3+2]
                uvs[ti++]=faceUv[idx][0]; uvs[ti++]=faceUv[idx][1]
            }
        }
        val posBuffer=ByteBuffer.allocateDirect(positions.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(positions).apply{position(0)}
        val uvBuffer=ByteBuffer.allocateDirect(uvs.size*4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(uvs).apply{position(0)}
        val mv=FloatArray(16); Matrix.multiplyMM(mv,0,view,0,model,0); Matrix.multiplyMM(mvp,0,projection,0,mv,0)
        GLES20.glUniformMatrix4fv(matrixHandle,1,false,mvp,0)
        GLES20.glEnableVertexAttribArray(positionHandle); GLES20.glVertexAttribPointer(positionHandle,3,GLES20.GL_FLOAT,false,0,posBuffer)
        GLES20.glEnableVertexAttribArray(uvHandle); GLES20.glVertexAttribPointer(uvHandle,2,GLES20.GL_FLOAT,false,0,uvBuffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES,0,36)
        GLES20.glDisableVertexAttribArray(positionHandle); GLES20.glDisableVertexAttribArray(uvHandle)
    }

    private fun shader(type: Int, source: String): Int {
        val id=GLES20.glCreateShader(type)
        GLES20.glShaderSource(id,source); GLES20.glCompileShader(id)
        return id
    }
}
