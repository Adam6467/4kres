package com.example.engine

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import android.opengl.Matrix
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * EGL context bound to a MediaCodec input Surface so OpenGL ES 2.0 can render
 * upscaled + sharpened video frames directly into the hardware/software encoder.
 */
class CodecInputEglSurface(private val surface: Surface) {
  private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
  private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
  private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

  init {
    eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
    check(eglDisplay !== EGL14.EGL_NO_DISPLAY) { "EGL display unavailable" }

    val version = IntArray(2)
    check(EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) { "EGL init failed" }

    val attribList = intArrayOf(
      EGL14.EGL_RED_SIZE, 8,
      EGL14.EGL_GREEN_SIZE, 8,
      EGL14.EGL_BLUE_SIZE, 8,
      EGL14.EGL_ALPHA_SIZE, 8,
      EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
      EGL_RECORDABLE_ANDROID, 1,
      EGL14.EGL_NONE,
    )
    val configs = arrayOfNulls<EGLConfig>(1)
    val numConfigs = IntArray(1)
    check(EGL14.eglChooseConfig(eglDisplay, attribList, 0, configs, 0, 1, numConfigs, 0) && numConfigs[0] > 0) {
      "EGL recordable config unavailable"
    }

    val contextAttribs = intArrayOf(
      EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
      EGL14.EGL_NONE,
    )
    eglContext = EGL14.eglCreateContext(eglDisplay, configs[0], EGL14.EGL_NO_CONTEXT, contextAttribs, 0)
    check(eglContext !== EGL14.EGL_NO_CONTEXT) { "EGL context creation failed" }

    val surfaceAttribs = intArrayOf(EGL14.EGL_NONE)
    eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, configs[0], surface, surfaceAttribs, 0)
    check(eglSurface !== EGL14.EGL_NO_SURFACE) { "EGL window surface creation failed" }
  }

  fun makeCurrent() {
    check(EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) {
      "eglMakeCurrent failed"
    }
  }

  fun setPresentationTime(nsecs: Long) {
    EGLExt.eglPresentationTimeANDROID(eglDisplay, eglSurface, nsecs)
  }

  fun swapBuffers(): Boolean = EGL14.eglSwapBuffers(eglDisplay, eglSurface)

  fun release() {
    if (eglDisplay !== EGL14.EGL_NO_DISPLAY) {
      EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
      if (eglSurface !== EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(eglDisplay, eglSurface)
      if (eglContext !== EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(eglDisplay, eglContext)
      EGL14.eglReleaseThread()
      EGL14.eglTerminate(eglDisplay)
    }
    eglDisplay = EGL14.EGL_NO_DISPLAY
    eglContext = EGL14.EGL_NO_CONTEXT
    eglSurface = EGL14.EGL_NO_SURFACE
    surface.release()
  }

  companion object {
    private const val EGL_RECORDABLE_ANDROID = 0x3142
  }
}

/**
 * Receives decoded video frames from MediaCodec decoder into a GL_TEXTURE_EXTERNAL_OES
 * SurfaceTexture without blocking the UI thread.
 */
class DecoderOutputSurface : SurfaceTexture.OnFrameAvailableListener {
  private val textureIds = IntArray(1)
  val surfaceTexture: SurfaceTexture
  val surface: Surface
  private val frameSyncObject = Object()
  private var frameAvailable = false

  val textureId: Int get() = textureIds[0]

  init {
    GLES20.glGenTextures(1, textureIds, 0)
    GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureIds[0])
    GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
    GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
    GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

    surfaceTexture = SurfaceTexture(textureIds[0])
    surfaceTexture.setOnFrameAvailableListener(this)
    surface = Surface(surfaceTexture)
  }

  override fun onFrameAvailable(st: SurfaceTexture?) {
    synchronized(frameSyncObject) {
      frameAvailable = true
      frameSyncObject.notifyAll()
    }
  }

  fun awaitNewFrame(timeoutMs: Long = 2_500L): Boolean {
    synchronized(frameSyncObject) {
      var remaining = timeoutMs
      val deadline = System.currentTimeMillis() + timeoutMs
      while (!frameAvailable && remaining > 0L) {
        try {
          frameSyncObject.wait(remaining)
        } catch (_: InterruptedException) {
          Thread.currentThread().interrupt()
          return false
        }
        remaining = deadline - System.currentTimeMillis()
      }
      if (!frameAvailable) return false
      frameAvailable = false
    }
    surfaceTexture.updateTexImage()
    return true
  }

  fun release() {
    surface.release()
    surfaceTexture.release()
    GLES20.glDeleteTextures(1, textureIds, 0)
  }
}

/**
 * Custom OpenGL ES 2.0 fragment shader performing GPU-accelerated upscaling with
 * Contrast-Adaptive Sharpening (CAS-inspired 5-tap unsharp refinement) and clean
 * micro-contrast restoration for crisp 4K video output.
 */
class VideoUpscaleGlRenderer(private val isExternalOes: Boolean) {
  private val quadVertices: FloatBuffer = ByteBuffer
    .allocateDirect(QUAD_COORDS.size * 4)
    .order(ByteOrder.nativeOrder())
    .asFloatBuffer()
    .apply {
      put(QUAD_COORDS)
      position(0)
    }

  private val program: Int
  private val posHandle: Int
  private val texHandle: Int
  private val mvpHandle: Int
  private val stHandle: Int
  private val texelSizeHandle: Int
  private val sharpenHandle: Int
  private val mvpMatrix = FloatArray(16)
  private val identityMatrix = FloatArray(16)

  init {
    Matrix.setIdentityM(mvpMatrix, 0)
    Matrix.setIdentityM(identityMatrix, 0)

    val samplerDecl = if (isExternalOes) {
      "#extension GL_OES_EGL_image_external : require\nprecision mediump float;\nuniform samplerExternalOES uTex;"
    } else {
      "precision mediump float;\nuniform sampler2D uTex;"
    }

    val fragmentShader = """
      $samplerDecl
      varying vec2 vTexCoord;
      uniform vec2 uTexelSize;
      uniform float uSharpen;

      void main() {
        vec2 dx = vec2(uTexelSize.x, 0.0);
        vec2 dy = vec2(0.0, uTexelSize.y);

        vec3 c  = texture2D(uTex, vTexCoord).rgb;
        vec3 n  = texture2D(uTex, clamp(vTexCoord - dy, 0.0, 1.0)).rgb;
        vec3 s  = texture2D(uTex, clamp(vTexCoord + dy, 0.0, 1.0)).rgb;
        vec3 e  = texture2D(uTex, clamp(vTexCoord + dx, 0.0, 1.0)).rgb;
        vec3 w  = texture2D(uTex, clamp(vTexCoord - dx, 0.0, 1.0)).rgb;

        // Diagonal taps for smoother anti-ringing edge reconstruction
        vec3 ne = texture2D(uTex, clamp(vTexCoord + dx - dy, 0.0, 1.0)).rgb;
        vec3 nw = texture2D(uTex, clamp(vTexCoord - dx - dy, 0.0, 1.0)).rgb;
        vec3 se = texture2D(uTex, clamp(vTexCoord + dx + dy, 0.0, 1.0)).rgb;
        vec3 sw = texture2D(uTex, clamp(vTexCoord - dx + dy, 0.0, 1.0)).rgb;

        vec3 minC = min(c, min(min(n, s), min(e, w)));
        vec3 maxC = max(c, max(max(n, s), max(e, w)));

        vec3 blur = (n + s + e + w) * 0.16 + (ne + nw + se + sw) * 0.09;
        vec3 detail = c - blur;

        // Local contrast damping prevents haloing around high-contrast edges
        vec3 amp = clamp(min(minC, 1.0 - maxC) / max(maxC, vec3(0.001)), 0.0, 1.0);
        vec3 sharpened = c + detail * (uSharpen * (0.45 + 0.55 * amp));
        gl_FragColor = vec4(clamp(sharpened, 0.0, 1.0), 1.0);
      }
    """.trimIndent()

    program = linkProgram(VERTEX_SHADER, fragmentShader)
    posHandle = GLES20.glGetAttribLocation(program, "aPosition")
    texHandle = GLES20.glGetAttribLocation(program, "aTexCoord")
    mvpHandle = GLES20.glGetUniformLocation(program, "uMVPMatrix")
    stHandle = GLES20.glGetUniformLocation(program, "uSTMatrix")
    texelSizeHandle = GLES20.glGetUniformLocation(program, "uTexelSize")
    sharpenHandle = GLES20.glGetUniformLocation(program, "uSharpen")
  }

  fun draw(
    textureId: Int,
    stMatrix: FloatArray,
    outputWidth: Int,
    outputHeight: Int,
    srcWidth: Int,
    srcHeight: Int,
    sharpenStrength: Float,
    cropZoom: Float = 1f,
  ) {
    GLES20.glViewport(0, 0, outputWidth, outputHeight)
    GLES20.glClearColor(0f, 0f, 0f, 1f)
    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
    GLES20.glUseProgram(program)

    val target = if (isExternalOes) GLES11Ext.GL_TEXTURE_EXTERNAL_OES else GLES20.GL_TEXTURE_2D
    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    GLES20.glBindTexture(target, textureId)

    Matrix.setIdentityM(mvpMatrix, 0)
    if (cropZoom != 1f) {
      Matrix.scaleM(mvpMatrix, 0, cropZoom, cropZoom, 1f)
    }

    quadVertices.position(0)
    GLES20.glVertexAttribPointer(posHandle, 2, GLES20.GL_FLOAT, false, 16, quadVertices)
    GLES20.glEnableVertexAttribArray(posHandle)

    quadVertices.position(2)
    GLES20.glVertexAttribPointer(texHandle, 2, GLES20.GL_FLOAT, false, 16, quadVertices)
    GLES20.glEnableVertexAttribArray(texHandle)

    GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvpMatrix, 0)
    GLES20.glUniformMatrix4fv(stHandle, 1, false, stMatrix, 0)
    GLES20.glUniform2f(
      texelSizeHandle,
      1.0f / srcWidth.coerceAtLeast(1).toFloat(),
      1.0f / srcHeight.coerceAtLeast(1).toFloat(),
    )
    GLES20.glUniform1f(sharpenHandle, sharpenStrength.coerceIn(0f, 1.4f))

    GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
  }

  fun drawBitmap(
    textureId: Int,
    outputWidth: Int,
    outputHeight: Int,
    srcWidth: Int,
    srcHeight: Int,
    zoom: Float,
  ) {
    // Flip Y so Android Bitmap uploads right-side up in GL space
    val flip = FloatArray(16)
    Matrix.setIdentityM(flip, 0)
    Matrix.translateM(flip, 0, 0f, 1f, 0f)
    Matrix.scaleM(flip, 0, 1f, -1f, 1f)
    draw(textureId, flip, outputWidth, outputHeight, srcWidth, srcHeight, sharpenStrength = 0f, cropZoom = zoom)
  }

  fun release() {
    GLES20.glDeleteProgram(program)
  }

  companion object {
    private val QUAD_COORDS = floatArrayOf(
      -1f, -1f, 0f, 0f,
      1f, -1f, 1f, 0f,
      -1f, 1f, 0f, 1f,
      1f, 1f, 1f, 1f,
    )

    private const val VERTEX_SHADER = """
      uniform mat4 uMVPMatrix;
      uniform mat4 uSTMatrix;
      attribute vec4 aPosition;
      attribute vec2 aTexCoord;
      varying vec2 vTexCoord;
      void main() {
        gl_Position = uMVPMatrix * aPosition;
        vTexCoord = (uSTMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
      }
    """

    fun uploadBitmapTexture(bitmap: Bitmap): Int {
      val ids = IntArray(1)
      GLES20.glGenTextures(1, ids, 0)
      GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ids[0])
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
      GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
      GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
      return ids[0]
    }

    private fun compileShader(type: Int, src: String): Int {
      val shader = GLES20.glCreateShader(type)
      GLES20.glShaderSource(shader, src)
      GLES20.glCompileShader(shader)
      val compiled = IntArray(1)
      GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
      check(compiled[0] != 0) {
        val log = GLES20.glGetShaderInfoLog(shader)
        GLES20.glDeleteShader(shader)
        "Shader compile error: $log"
      }
      return shader
    }

    private fun linkProgram(vertexSrc: String, fragmentSrc: String): Int {
      val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
      val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
      val prog = GLES20.glCreateProgram()
      GLES20.glAttachShader(prog, vs)
      GLES20.glAttachShader(prog, fs)
      GLES20.glLinkProgram(prog)
      val status = IntArray(1)
      GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, status, 0)
      check(status[0] != 0) {
        val log = GLES20.glGetProgramInfoLog(prog)
        GLES20.glDeleteProgram(prog)
        "Program link error: $log"
      }
      GLES20.glDeleteShader(vs)
      GLES20.glDeleteShader(fs)
      return prog
    }
  }
}
