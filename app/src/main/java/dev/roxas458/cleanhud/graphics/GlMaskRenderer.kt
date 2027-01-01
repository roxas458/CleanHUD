package dev.roxas458.cleanhud.graphics

import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import dev.roxas458.cleanhud.profiles.MaskRegion
import dev.roxas458.cleanhud.profiles.MaskStyle
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max

/**
 * One SurfaceTexture -> GLES shader -> encoder Surface graph.
 * The producer writes into inputSurface; GLES applies normalized HUD masks
 * and renders directly into the encoder's input Surface.
 */
class GlMaskRenderer(
    outputSurface: Surface,
    private val inputWidth: Int,
    private val inputHeight: Int,
    outputWidth: Int,
    outputHeight: Int,
    masks: List<MaskRegion>,
) : Closeable {
    private val thread = HandlerThread("CleanHUD-GL").apply { start() }
    private val handler = Handler(thread.looper)
    private val initialized = CountDownLatch(1)
    private val frameLock = Object()

    @Volatile private var initError: Throwable? = null
    @Volatile private var closed = false
    @Volatile private var renderedFrames = 0L

    private var display = EGL14.EGL_NO_DISPLAY
    private var context = EGL14.EGL_NO_CONTEXT
    private var eglSurface = EGL14.EGL_NO_SURFACE
    private var textureId = 0
    private var program = 0
    private var surfaceTexture: SurfaceTexture? = null
    private var producerSurface: Surface? = null
    private var encoderSurface: Surface? = outputSurface
    private var textureMatrix = FloatArray(16)
    private var maskArray = FloatArray(MAX_MASKS * 4)
    private var styleArray = IntArray(MAX_MASKS)
    private var maskCount = 0

    @Volatile
    var inputSurface: Surface? = null
        private set

    private var positionAttribute = -1
    private var texCoordAttribute = -1
    private var maskCoordAttribute = -1
    private var textureMatrixUniform = -1
    private var maskRectsUniform = -1
    private var maskStylesUniform = -1
    private var maskCountUniform = -1
    private var texelSizeUniform = -1

    init {
        setMasksInternal(masks)
        handler.post {
            try {
                initializeGl(outputWidth, outputHeight)
            } catch (error: Throwable) {
                initError = error
            } finally {
                initialized.countDown()
            }
        }
        if (!initialized.await(INIT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            close()
            throw IllegalStateException("Timed out while initializing the GPU mask renderer")
        }
        initError?.let {
            close()
            throw IllegalStateException("Could not initialize the GPU mask renderer", it)
        }
    }

    fun setMasks(masks: List<MaskRegion>) {
        val safe = masks.map { it.normalized() }.filter { it.isUsable }.take(MAX_MASKS)
        handler.post { setMasksInternal(safe) }
    }

    fun framesRendered(): Long = renderedFrames

    fun awaitFrameAfter(previousFrameCount: Long, timeoutMs: Long = 5_000): Boolean {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        synchronized(frameLock) {
            while (!closed && renderedFrames <= previousFrameCount) {
                val remaining = deadline - System.nanoTime()
                if (remaining <= 0L) return false
                TimeUnit.NANOSECONDS.timedWait(frameLock, remaining)
            }
            return renderedFrames > previousFrameCount
        }
    }

    private fun initializeGl(outputWidth: Int, outputHeight: Int) {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        check(display != EGL14.EGL_NO_DISPLAY) { "eglGetDisplay failed" }
        val version = IntArray(2)
        check(EGL14.eglInitialize(display, version, 0, version, 1)) { "eglInitialize failed" }

        val configAttributes = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL_RECORDABLE_ANDROID, 1,
            EGL14.EGL_NONE,
        )
        val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
        val count = IntArray(1)
        check(EGL14.eglChooseConfig(display, configAttributes, 0, configs, 0, 1, count, 0) && count[0] > 0) {
            "No recordable EGL configuration is available"
        }
        val config = configs[0] ?: error("EGL configuration is missing")
        context = EGL14.eglCreateContext(
            display,
            config,
            EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE),
            0,
        )
        check(context != EGL14.EGL_NO_CONTEXT) { "eglCreateContext failed" }

        val surface = encoderSurface ?: error("Encoder surface was released")
        eglSurface = EGL14.eglCreateWindowSurface(display, config, surface, intArrayOf(EGL14.EGL_NONE), 0)
        check(eglSurface != EGL14.EGL_NO_SURFACE) { "eglCreateWindowSurface failed" }
        makeCurrent()

        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

        program = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        positionAttribute = GLES20.glGetAttribLocation(program, "aPosition")
        texCoordAttribute = GLES20.glGetAttribLocation(program, "aTexCoord")
        maskCoordAttribute = GLES20.glGetAttribLocation(program, "aMaskCoord")
        textureMatrixUniform = GLES20.glGetUniformLocation(program, "uTextureMatrix")
        maskRectsUniform = GLES20.glGetUniformLocation(program, "uMaskRects[0]")
        maskStylesUniform = GLES20.glGetUniformLocation(program, "uMaskStyles[0]")
        maskCountUniform = GLES20.glGetUniformLocation(program, "uMaskCount")
        texelSizeUniform = GLES20.glGetUniformLocation(program, "uTexelSize")

        val st = SurfaceTexture(textureId)
        st.setDefaultBufferSize(inputWidth, inputHeight)
        st.setOnFrameAvailableListener({
            if (!closed) renderLatestFrame()
        }, handler)
        surfaceTexture = st
        producerSurface = Surface(st)
        inputSurface = producerSurface

        GLES20.glViewport(0, 0, outputWidth, outputHeight)
        checkGl("renderer initialization")
    }

    private fun renderLatestFrame() {
        val st = surfaceTexture ?: return
        try {
            makeCurrent()
            st.updateTexImage()
            st.getTransformMatrix(textureMatrix)
            GLES20.glUseProgram(program)

            val vertices = VERTICES.asReadOnlyBuffer()
            val stride = FLOATS_PER_VERTEX * FLOAT_BYTES
            vertices.position(0)
            GLES20.glEnableVertexAttribArray(positionAttribute)
            GLES20.glVertexAttribPointer(positionAttribute, 2, GLES20.GL_FLOAT, false, stride, vertices)
            vertices.position(2)
            GLES20.glEnableVertexAttribArray(texCoordAttribute)
            GLES20.glVertexAttribPointer(texCoordAttribute, 2, GLES20.GL_FLOAT, false, stride, vertices)
            vertices.position(4)
            GLES20.glEnableVertexAttribArray(maskCoordAttribute)
            GLES20.glVertexAttribPointer(maskCoordAttribute, 2, GLES20.GL_FLOAT, false, stride, vertices)

            GLES20.glUniformMatrix4fv(textureMatrixUniform, 1, false, textureMatrix, 0)
            GLES20.glUniform4fv(maskRectsUniform, MAX_MASKS, maskArray, 0)
            GLES20.glUniform1iv(maskStylesUniform, MAX_MASKS, styleArray, 0)
            GLES20.glUniform1i(maskCountUniform, maskCount)
            GLES20.glUniform2f(texelSizeUniform, 1f / max(1, inputWidth), 1f / max(1, inputHeight))

            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GLES20.glDisableVertexAttribArray(positionAttribute)
            GLES20.glDisableVertexAttribArray(texCoordAttribute)
            GLES20.glDisableVertexAttribArray(maskCoordAttribute)
            checkGl("frame rendering")

            EGLExt.eglPresentationTimeANDROID(display, eglSurface, st.timestamp.coerceAtLeast(0L))
            check(EGL14.eglSwapBuffers(display, eglSurface)) { "eglSwapBuffers failed" }
            synchronized(frameLock) {
                renderedFrames++
                frameLock.notifyAll()
            }
        } catch (_: IllegalStateException) {
            // The producer can be torn down while a frame callback is queued.
        }
    }

    private fun setMasksInternal(masks: List<MaskRegion>) {
        maskArray = FloatArray(MAX_MASKS * 4)
        styleArray = IntArray(MAX_MASKS)
        maskCount = minOf(masks.size, MAX_MASKS)
        for (index in 0 until maskCount) {
            val rect = masks[index].normalized()
            val offset = index * 4
            maskArray[offset] = rect.left
            maskArray[offset + 1] = rect.top
            maskArray[offset + 2] = rect.right
            maskArray[offset + 3] = rect.bottom
            styleArray[index] = when (rect.style) { MaskStyle.BLUR -> 0; MaskStyle.SOLID -> 1; MaskStyle.EDGE_RESTORE -> 2 }
        }
    }

    private fun makeCurrent() {
        check(EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) { "eglMakeCurrent failed" }
    }

    private fun createProgram(vertexSource: String, fragmentSource: String): Int {
        val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
        val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        val result = GLES20.glCreateProgram()
        GLES20.glAttachShader(result, vertex)
        GLES20.glAttachShader(result, fragment)
        GLES20.glLinkProgram(result)
        val status = IntArray(1)
        GLES20.glGetProgramiv(result, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(result)
            GLES20.glDeleteProgram(result)
            throw IllegalStateException("Could not link mask shader: " + log)
        }
        GLES20.glDeleteShader(vertex)
        GLES20.glDeleteShader(fragment)
        return result
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader)
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("Could not compile mask shader: " + log)
        }
        return shader
    }

    private fun checkGl(stage: String) {
        val errorCode = GLES20.glGetError()
        check(errorCode == GLES20.GL_NO_ERROR) { "OpenGL error during " + stage + ": " + errorCode }
    }

    override fun close() {
        if (closed) return
        closed = true
        val done = CountDownLatch(1)
        handler.post {
            runCatching {
                if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT &&
                    eglSurface != EGL14.EGL_NO_SURFACE
                ) {
                    makeCurrent()
                }
                producerSurface?.release()
                producerSurface = null
                surfaceTexture?.release()
                surfaceTexture = null
                inputSurface = null
                if (textureId != 0) GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
                if (program != 0) GLES20.glDeleteProgram(program)
                if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT) {
                    EGL14.eglMakeCurrent(
                        display,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_CONTEXT,
                    )
                }
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                if (display != EGL14.EGL_NO_DISPLAY) EGL14.eglTerminate(display)
                encoderSurface = null
            }
            done.countDown()
        }
        runCatching { done.await(3, TimeUnit.SECONDS) }
        synchronized(frameLock) { frameLock.notifyAll() }
        thread.quitSafely()
    }

    companion object {
        private const val MAX_MASKS = 8
        private const val EGL_RECORDABLE_ANDROID = 0x3142
        private const val INIT_TIMEOUT_SECONDS = 8L
        private const val FLOAT_BYTES = 4
        private const val FLOATS_PER_VERTEX = 6

        private val VERTICES: FloatBuffer = ByteBuffer.allocateDirect(4 * FLOATS_PER_VERTEX * FLOAT_BYTES)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                put(
                    floatArrayOf(
                        -1f, -1f, 0f, 1f, 0f, 1f,
                        -1f, 1f, 0f, 0f, 0f, 0f,
                        1f, -1f, 1f, 1f, 1f, 1f,
                        1f, 1f, 1f, 0f, 1f, 0f,
                    ),
                )
                position(0)
            }

        private val VERTEX_SHADER = """
            attribute vec4 aPosition;
            attribute vec4 aTexCoord;
            attribute vec2 aMaskCoord;
            uniform mat4 uTextureMatrix;
            varying vec2 vTexCoord;
            varying vec2 vMaskCoord;
            void main() {
                gl_Position = aPosition;
                vTexCoord = (uTextureMatrix * aTexCoord).xy;
                vMaskCoord = aMaskCoord;
            }
        """.trimIndent()

        private val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            uniform samplerExternalOES sTexture;
            uniform vec4 uMaskRects[8];
            uniform int uMaskStyles[8];
            uniform int uMaskCount;
            uniform vec2 uTexelSize;
            varying vec2 vTexCoord;
            varying vec2 vMaskCoord;

            vec4 blurredSample(vec2 uv) {
                vec2 d = uTexelSize * 2.0;
                vec4 sum = texture2D(sTexture, uv) * 4.0;
                sum += texture2D(sTexture, uv + vec2(d.x, 0.0));
                sum += texture2D(sTexture, uv - vec2(d.x, 0.0));
                sum += texture2D(sTexture, uv + vec2(0.0, d.y));
                sum += texture2D(sTexture, uv - vec2(0.0, d.y));
                sum += texture2D(sTexture, uv + d);
                sum += texture2D(sTexture, uv - d);
                sum += texture2D(sTexture, uv + vec2(d.x, -d.y));
                sum += texture2D(sTexture, uv + vec2(-d.x, d.y));
                return sum / 12.0;
            }

            vec4 edgeRestore(vec2 uv, vec4 rect) {
                float dx = min(vMaskCoord.x - rect.x, rect.z - vMaskCoord.x) + uTexelSize.x * 2.0;
                float dy = min(vMaskCoord.y - rect.y, rect.w - vMaskCoord.y) + uTexelSize.y * 2.0;
                vec4 horizontal = texture2D(sTexture, uv + vec2(dx, 0.0)) +
                                  texture2D(sTexture, uv - vec2(dx, 0.0));
                vec4 vertical = texture2D(sTexture, uv + vec2(0.0, dy)) +
                                texture2D(sTexture, uv - vec2(0.0, dy));
                return mix((horizontal + vertical) * 0.25, blurredSample(uv), 0.25);
            }

            void main() {
                vec4 color = texture2D(sTexture, vTexCoord);
                for (int i = 0; i < 8; i++) {
                    if (i >= uMaskCount) break;
                    vec4 rect = uMaskRects[i];
                    bool inside = vMaskCoord.x >= rect.x && vMaskCoord.x <= rect.z &&
                                  vMaskCoord.y >= rect.y && vMaskCoord.y <= rect.w;
                    if (inside) {
                        if (uMaskStyles[i] == 1) {
                            color = vec4(0.025, 0.035, 0.045, 1.0);
                        } else if (uMaskStyles[i] == 2) {
                            color = edgeRestore(vTexCoord, rect);
                        } else {
                            color = blurredSample(vTexCoord);
                        }
                    }
                }
                gl_FragColor = color;
            }
        """.trimIndent()
    }
}
