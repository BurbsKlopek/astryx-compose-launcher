package com.astryxtv.composelauncher.render

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.astryxtv.composelauncher.model.WeatherScene
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

fun shaderSceneId(scene: WeatherScene): Int? = when (scene) {
    WeatherScene.AuroraBorealis -> 0
    WeatherScene.LiquidMesh -> 1
    WeatherScene.DeepSpace -> 2
    WeatherScene.OceanCaustics -> 3
    WeatherScene.SolarPlasma -> 4
    WeatherScene.CyberGrid -> 5
    WeatherScene.BiolumWave -> 6
    else -> null
}

fun shaderFallbackColors(scene: WeatherScene): Pair<Color, Color> = when (scene) {
    WeatherScene.AuroraBorealis -> Color(5, 16, 28) to Color(4, 8, 16)
    WeatherScene.LiquidMesh -> Color(12, 10, 28) to Color(5, 7, 15)
    WeatherScene.DeepSpace -> Color(6, 8, 22) to Color(2, 4, 10)
    WeatherScene.OceanCaustics -> Color(4, 24, 42) to Color(2, 9, 18)
    WeatherScene.SolarPlasma -> Color(20, 8, 8) to Color(5, 4, 10)
    WeatherScene.CyberGrid -> Color(16, 8, 34) to Color(6, 4, 18)
    WeatherScene.BiolumWave -> Color(6, 12, 28) to Color(3, 6, 14)
    else -> Color(10, 16, 32) to Color(5, 8, 16)
}

@Composable
fun ShaderWallpaperView(
    scene: WeatherScene,
    accent1: Color,
    accent2: Color,
    animate: Boolean,
    lightweight: Boolean,
    modifier: Modifier = Modifier,
) {
    val sid = shaderSceneId(scene) ?: return
    val (topCol, botCol) = shaderFallbackColors(scene)
    val context = LocalContext.current
    val renderer = remember { ShaderWallpaperGlRenderer() }
    val glView = remember(context) {
        AstryxGlSurfaceView(context, renderer)
    }

    SideEffect {
        renderer.sceneId = sid
        renderer.accent1 = floatArrayOf(accent1.red, accent1.green, accent1.blue)
        renderer.accent2 = floatArrayOf(accent2.red, accent2.green, accent2.blue)
        renderer.fallbackTopRgb = floatArrayOf(topCol.red, topCol.green, topCol.blue)
        renderer.animate = animate
        renderer.lightweight = lightweight
        renderer.onSceneFallback = { failedSid ->
            glView.post {
                if (renderer.sceneId == failedSid) {
                    glView.forceDirtyMode()
                }
            }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(topCol, botCol))),
    ) {
        DisposableEffect(glView, lifecycleOwner) {
            // LifecycleRegistry replays catch-up ON_RESUME synchronously if already RESUMED.
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> glView.onResume()
                    Lifecycle.Event.ON_PAUSE -> glView.onPause()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                glView.onPause()
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { glView },
            update = { view ->
                view.syncRenderMode(sid, animate)
                if (!animate) {
                    view.requestRender()
                }
            },
        )
    }
}

private class AstryxGlSurfaceView(
    context: Context,
    private val renderer: ShaderWallpaperGlRenderer,
) : GLSurfaceView(context) {
    private var animating = true
    private var lastSceneId = -1

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 0, 0)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun syncRenderMode(sceneId: Int, animate: Boolean) {
        if (lastSceneId != sceneId || animating != animate) {
            lastSceneId = sceneId
            animating = animate
            renderMode = if (animate) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
        }
    }

    fun forceDirtyMode() {
        animating = false
        renderMode = RENDERMODE_WHEN_DIRTY
    }
}

private class ProgramEntry(
    val program: Int,
    val uTime: Int,
    val uResolution: Int,
    val uOrigin: Int,
    val uAccent1: Int,
    val uAccent2: Int,
    val uQuality: Int,
)

private class BlitProgram(
    val program: Int,
    val uTex: Int,
    val uResolution: Int,
    val uOrigin: Int,
)

private class ShaderWallpaperGlRenderer : GLSurfaceView.Renderer {
    @Volatile var sceneId: Int = 0
    @Volatile var accent1: FloatArray = floatArrayOf(0.22f, 0.74f, 0.97f)
    @Volatile var accent2: FloatArray = floatArrayOf(0.66f, 0.33f, 0.97f)
    @Volatile var fallbackTopRgb: FloatArray = floatArrayOf(0.04f, 0.06f, 0.12f)
    @Volatile var animate: Boolean = true
    @Volatile var lightweight: Boolean = false
    @Volatile var onSceneFallback: ((Int) -> Unit)? = null

    private var viewportW = 1920
    private var viewportH = 1080
    private var targetFboW = 0
    private var targetFboH = 0
    private var vboId = 0
    private var fboId = 0
    private var fboTexId = 0
    private var fboW = 0
    private var fboH = 0
    private var fboFailed = false
    private var blitProg: BlitProgram? = null
    private val programs = HashMap<Int, ProgramEntry>()
    private val failed = HashSet<Int>()

    private var animTime = 0f
    private var lastTickNs = 0L

    private val triangleBuffer: FloatBuffer = ByteBuffer
        .allocateDirect(6 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 3f, -1f, -1f, 3f))
            position(0)
        }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        // EGL context recreation invalidates previous GL handles; reset local handle cache.
        vboId = 0
        fboId = 0
        fboTexId = 0
        fboW = 0
        fboH = 0
        fboFailed = false
        blitProg = null
        programs.clear()
        failed.clear()
        lastTickNs = 0L

        val bufs = IntArray(1)
        GLES20.glGenBuffers(1, bufs, 0)
        if (bufs[0] != 0) {
            vboId = bufs[0]
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
            GLES20.glBufferData(
                GLES20.GL_ARRAY_BUFFER,
                6 * 4,
                triangleBuffer,
                GLES20.GL_STATIC_DRAW,
            )
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewportW = max(1, width)
        viewportH = max(1, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        val sid = sceneId
        if (sid in failed || vboId == 0) {
            val fb = fallbackTopRgb
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewportW, viewportH)
            GLES20.glClearColor(fb[0], fb[1], fb[2], 1f)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            onSceneFallback?.invoke(sid)
            return
        }

        val timeS = advanceTime(animate)
        val a1 = accent1
        val a2 = accent2
        val lw = lightweight

        val entry = programs[sid] ?: run {
            val compiled = compileSceneProgram(sid)
            if (compiled == null) {
                failed.add(sid)
                val fb = fallbackTopRgb
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
                GLES20.glViewport(0, 0, viewportW, viewportH)
                GLES20.glClearColor(fb[0], fb[1], fb[2], 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                onSceneFallback?.invoke(sid)
                return
            }
            // Evict previous scene shader programs to keep GL memory lean on Android TV
            if (programs.isNotEmpty()) {
                for (old in programs.values) {
                    GLES20.glDeleteProgram(old.program)
                }
                programs.clear()
            }
            programs[sid] = compiled
            compiled
        }

        computeTargetFboSize(sid, viewportW, viewportH, lw)
        val useFbo = ensureFbo(targetFboW, targetFboH)

        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glDisable(GLES20.GL_SCISSOR_TEST)

        if (useFbo && fboId != 0 && fboTexId != 0 && blitProg != null) {
            val blit = blitProg!!
            // Pass 1: Render shader cleanly into compact offscreen FBO
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
            GLES20.glViewport(0, 0, fboW, fboH)
            GLES20.glUseProgram(entry.program)
            if (entry.uTime >= 0) GLES20.glUniform1f(entry.uTime, timeS)
            if (entry.uResolution >= 0) GLES20.glUniform2f(entry.uResolution, fboW.toFloat(), fboH.toFloat())
            if (entry.uOrigin >= 0) GLES20.glUniform2f(entry.uOrigin, 0f, 0f)
            if (entry.uAccent1 >= 0) GLES20.glUniform3f(entry.uAccent1, a1[0], a1[1], a1[2])
            if (entry.uAccent2 >= 0) GLES20.glUniform3f(entry.uAccent2, a2[0], a2[1], a2[2])
            if (entry.uQuality >= 0) GLES20.glUniform1f(entry.uQuality, if (lw) 0f else 1f)
            drawFullscreenTriangle()

            // Pass 2: Hardware GL_LINEAR upscale + native-res anti-banding IGN dither
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewportW, viewportH)
            GLES20.glUseProgram(blit.program)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexId)
            if (blit.uTex >= 0) GLES20.glUniform1i(blit.uTex, 0)
            if (blit.uResolution >= 0) GLES20.glUniform2f(blit.uResolution, viewportW.toFloat(), viewportH.toFloat())
            if (blit.uOrigin >= 0) GLES20.glUniform2f(blit.uOrigin, 0f, 0f)
            drawFullscreenTriangle()
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        } else {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(0, 0, viewportW, viewportH)
            GLES20.glUseProgram(entry.program)
            if (entry.uTime >= 0) GLES20.glUniform1f(entry.uTime, timeS)
            if (entry.uResolution >= 0) GLES20.glUniform2f(entry.uResolution, viewportW.toFloat(), viewportH.toFloat())
            if (entry.uOrigin >= 0) GLES20.glUniform2f(entry.uOrigin, 0f, 0f)
            if (entry.uAccent1 >= 0) GLES20.glUniform3f(entry.uAccent1, a1[0], a1[1], a1[2])
            if (entry.uAccent2 >= 0) GLES20.glUniform3f(entry.uAccent2, a2[0], a2[1], a2[2])
            if (entry.uQuality >= 0) GLES20.glUniform1f(entry.uQuality, if (lw) 0f else 1f)
            drawFullscreenTriangle()
        }

        GLES20.glUseProgram(0)
    }

    private fun advanceTime(doAnimate: Boolean): Float {
        val now = System.nanoTime()
        if (doAnimate) {
            if (lastTickNs != 0L) {
                val dt = ((now - lastTickNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                animTime = (animTime + dt) % 628.3185f
            }
            lastTickNs = now
        } else {
            lastTickNs = 0L
        }
        return animTime
    }

    private fun computeTargetFboSize(sid: Int, vpW: Int, vpH: Int, lw: Boolean) {
        val baseW = when {
            (sid == 2 || sid == 5) && !lw -> 640
            (sid == 2 || sid == 5) && lw -> 480
            !lw -> 384
            else -> 288
        }
        val aspectH = (baseW.toFloat() * (max(1, vpH).toFloat() / max(1, vpW).toFloat())).roundToInt()
        val maxH = if (sid == 2 || sid == 5) 720 else 512
        targetFboW = min(baseW, max(64, vpW))
        targetFboH = min(aspectH.coerceIn(64, maxH), max(64, vpH))
    }

    private fun releaseBlitProgram() {
        blitProg?.let { GLES20.glDeleteProgram(it.program) }
        blitProg = null
    }

    private fun ensureFbo(targetW: Int, targetH: Int): Boolean {
        if (fboFailed) return false
        if (blitProg == null) {
            blitProg = compileBlitProgram()
            if (blitProg == null) {
                fboFailed = true
                return false
            }
        }
        if (fboId != 0 && fboTexId != 0 && fboW == targetW && fboH == targetH) {
            return true
        }
        if (fboId == 0) {
            val fbos = IntArray(1)
            GLES20.glGenFramebuffers(1, fbos, 0)
            fboId = fbos[0]
            if (fboId == 0) {
                releaseBlitProgram()
                fboFailed = true
                return false
            }
        }
        if (fboTexId == 0) {
            val texs = IntArray(1)
            GLES20.glGenTextures(1, texs, 0)
            fboTexId = texs[0]
            if (fboTexId == 0) {
                GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
                fboId = 0
                releaseBlitProgram()
                fboFailed = true
                return false
            }
        }

        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, fboTexId)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D,
            0,
            GLES20.GL_RGBA,
            targetW,
            targetH,
            0,
            GLES20.GL_RGBA,
            GLES20.GL_UNSIGNED_BYTE,
            null,
        )

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fboId)
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER,
            GLES20.GL_COLOR_ATTACHMENT0,
            GLES20.GL_TEXTURE_2D,
            fboTexId,
            0,
        )
        val status = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)

        if (status != GLES20.GL_FRAMEBUFFER_COMPLETE) {
            GLES20.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
            GLES20.glDeleteTextures(1, intArrayOf(fboTexId), 0)
            fboId = 0
            fboTexId = 0
            fboW = 0
            fboH = 0
            releaseBlitProgram()
            fboFailed = true
            return false
        }
        fboW = targetW
        fboH = targetH
        return true
    }

    private fun drawFullscreenTriangle() {
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vboId)
        GLES20.glVertexAttribPointer(0, 2, GLES20.GL_FLOAT, false, 8, 0)
        GLES20.glEnableVertexAttribArray(0)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 3)
        GLES20.glDisableVertexAttribArray(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
    }

    private fun compileBlitProgram(): BlitProgram? {
        val prog = compileAndLink(VERT_SRC, FRAG_HEADER + FRAG_BLIT) ?: return null
        return BlitProgram(
            program = prog,
            uTex = GLES20.glGetUniformLocation(prog, "u_tex"),
            uResolution = GLES20.glGetUniformLocation(prog, "u_resolution"),
            uOrigin = GLES20.glGetUniformLocation(prog, "u_origin"),
        )
    }

    private fun compileSceneProgram(sid: Int): ProgramEntry? {
        val fragSrc = FRAG_HEADER + COMMON_FRAG + fragmentBodyForScene(sid)
        val prog = compileAndLink(VERT_SRC, fragSrc) ?: return null
        return ProgramEntry(
            program = prog,
            uTime = GLES20.glGetUniformLocation(prog, "u_time"),
            uResolution = GLES20.glGetUniformLocation(prog, "u_resolution"),
            uOrigin = GLES20.glGetUniformLocation(prog, "u_origin"),
            uAccent1 = GLES20.glGetUniformLocation(prog, "u_accent1"),
            uAccent2 = GLES20.glGetUniformLocation(prog, "u_accent2"),
            uQuality = GLES20.glGetUniformLocation(prog, "u_quality"),
        )
    }

    private fun compileShaderUnit(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        if (shader == 0) return 0
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }

    private fun compileAndLink(vertSrc: String, fragSrc: String): Int? {
        val vert = compileShaderUnit(GLES20.GL_VERTEX_SHADER, vertSrc)
        if (vert == 0) return null
        val frag = compileShaderUnit(GLES20.GL_FRAGMENT_SHADER, fragSrc)
        if (frag == 0) {
            GLES20.glDeleteShader(vert)
            return null
        }
        val prog = GLES20.glCreateProgram()
        if (prog == 0) {
            GLES20.glDeleteShader(vert)
            GLES20.glDeleteShader(frag)
            return null
        }
        GLES20.glAttachShader(prog, vert)
        GLES20.glAttachShader(prog, frag)
        GLES20.glBindAttribLocation(prog, 0, "a_pos")
        GLES20.glLinkProgram(prog)
        GLES20.glDetachShader(prog, vert)
        GLES20.glDetachShader(prog, frag)
        GLES20.glDeleteShader(vert)
        GLES20.glDeleteShader(frag)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(prog, GLES20.GL_LINK_STATUS, linkStatus, 0)
        if (linkStatus[0] == 0) {
            GLES20.glDeleteProgram(prog)
            return null
        }
        return prog
    }
}

private const val VERT_SRC = """
#version 100
attribute vec2 a_pos;
void main() {
    gl_Position = vec4(a_pos, 0.0, 1.0);
}
"""

private const val FRAG_HEADER = """
#version 100
precision mediump float;
#ifdef GL_FRAGMENT_PRECISION_HIGH
#define HIGHP highp
#else
#define HIGHP mediump
#endif
#define FRAG_OUT gl_FragColor
#define TEX2D texture2D
"""

private const val FRAG_BLIT = """
uniform sampler2D u_tex;
uniform HIGHP vec2 u_resolution;
uniform HIGHP vec2 u_origin;

void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    vec3 col = TEX2D(u_tex, uv).rgb;
    HIGHP vec3 magic = vec3(0.06711056, 0.00583715, 52.9829189);
    float dither = (fract(magic.z * fract(dot(gl_FragCoord.xy, magic.xy))) - 0.5) / 255.0;
    FRAG_OUT = vec4(clamp(col + vec3(dither), 0.0, 1.0), 1.0);
}
"""

private const val COMMON_FRAG = """
uniform HIGHP float u_time;
uniform HIGHP vec2 u_resolution;
uniform HIGHP vec2 u_origin;
uniform vec3 u_accent1;
uniform vec3 u_accent2;
uniform float u_quality;

float hash21(HIGHP vec2 p) {
    HIGHP vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec2 hash22(HIGHP vec2 p) {
    HIGHP vec3 p3 = fract(vec3(p.xyx) * vec3(0.1031, 0.1030, 0.0973));
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.xx + p3.yz) * p3.zy);
}

vec3 finish_tv_grade(vec3 col, vec2 uv) {
    vec3 mapped = col / (vec3(1.0) + col * 0.52);
    vec2 d = uv - vec2(0.5);
    float vig = 1.0 - dot(d, d) * 0.42;
    mapped *= clamp(vig, 0.68, 1.0);
    float top_legibility = smoothstep(0.0, 0.18, uv.y);
    mapped *= mix(0.84, 1.0, top_legibility);
    return clamp(mapped, 0.0, 1.0);
}
"""

private fun fragmentBodyForScene(sid: Int): String = when (sid) {
    0 -> FRAG_AURORA_BOREALIS
    1 -> FRAG_LIQUID_MESH
    2 -> FRAG_DEEP_SPACE
    3 -> FRAG_OCEAN_CAUSTICS
    4 -> FRAG_SOLAR_PLASMA
    5 -> FRAG_CYBER_GRID
    else -> FRAG_BIOLUM_WAVE
}

private const val FRAG_AURORA_BOREALIS = """
float aurora_curtain(vec2 p, HIGHP float t, float seed, float base_y, float span_y) {
    float warp = sin(p.x * 1.45 + seed * 3.7 + t * 0.24) * 0.095
               + cos(p.x * 2.85 - t * 0.19 + seed * 5.1) * 0.055
               + sin(p.x * 0.72 + t * 0.11 - seed * 2.3) * 0.065;
    float ribbon_y = base_y + warp;
    float dy = p.y - ribbon_y;
    float under_soft = smoothstep(-0.045, 0.015, dy);
    float up_fade = exp(-max(dy, 0.0) / span_y);
    float bottom_rim = exp(-abs(dy) * 32.0);
    float rays = 0.64 + 0.36 * sin(p.x * 13.0 + warp * 24.0 + t * 0.48 + seed * 5.0);
    float micro = 0.78 + 0.22 * cos(p.x * 26.0 - p.y * 5.0 + t * 0.35 + seed);
    return (up_fade * under_soft * 0.86 + bottom_rim * 0.56) * rays * micro;
}

void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
    HIGHP float t = u_time;

    vec3 col = mix(vec3(0.016, 0.038, 0.082), vec3(0.008, 0.016, 0.042), clamp(uv.y, 0.0, 1.0));

    vec2 sg = vec2(p.x, uv.y) * 42.0;
    vec2 sid_cell = floor(sg);
    vec2 sf = fract(sg) - 0.5;
    vec2 sj = hash22(sid_cell) - 0.5;
    float sd = length(sf - sj * 0.62);
    float sp = hash21(sid_cell + vec2(11.3, 27.9));
    if (sp > 0.90 && uv.y > 0.24) {
        float tw = 0.55 + 0.45 * sin(t * (1.2 + sp * 2.4) + sp * 40.0);
        float star = smoothstep(0.14, 0.0, sd) * tw * smoothstep(0.24, 0.55, uv.y);
        col += mix(vec3(0.76, 0.88, 1.0), vec3(1.0, 0.94, 0.84), fract(sp * 19.7)) * star * 0.80;
    }

    vec3 aurora_total = vec3(0.0);
    float h_pos = clamp((uv.y - 0.20) / 0.75, 0.0, 1.0);
    vec3 curtain_col_a = mix(vec3(0.08, 0.96, 0.58), vec3(0.12, 0.72, 0.95), smoothstep(0.0, 0.55, h_pos));
    curtain_col_a = mix(curtain_col_a, vec3(0.58, 0.26, 0.92), smoothstep(0.45, 0.95, h_pos));

    float a1 = aurora_curtain(p, t, 1.0, 0.34, 0.24);
    float a2 = aurora_curtain(p + vec2(0.32, 0.0), t * 0.85, 2.4, 0.42, 0.28);
    float a3 = aurora_curtain(p - vec2(0.25, 0.0), t * 0.70, 4.1, 0.50, 0.22);

    aurora_total += curtain_col_a * a1 * 0.72;
    aurora_total += mix(vec3(0.06, 0.88, 0.74), vec3(0.44, 0.36, 0.96), h_pos) * a2 * 0.56;
    aurora_total += mix(vec3(0.18, 0.82, 0.92), vec3(0.78, 0.28, 0.72), h_pos) * a3 * 0.42;

    float sky_mask = smoothstep(0.14, 0.24, uv.y);
    col += aurora_total * sky_mask;

    float r1 = 0.145 + 0.034 * sin(p.x * 2.6 + 1.1) + 0.018 * cos(p.x * 5.9 - 0.8);
    float r2 = 0.130 + 0.024 * cos(p.x * 4.1 + 3.2) + 0.012 * sin(p.x * 9.3 + 1.7);
    float m_h = max(r1, r2);
    float in_mtn = smoothstep(m_h + 0.004, m_h - 0.004, uv.y);
    float rim = exp(-abs(uv.y - m_h) * 140.0) * smoothstep(0.12, 0.16, uv.y);
    vec3 mtn_col = vec3(0.014, 0.024, 0.042) + aurora_total * 0.09 + vec3(0.08, 0.75, 0.58) * rim * 0.24;
    col = mix(col, mtn_col, in_mtn);

    float water_y = 0.125;
    if (uv.y < water_y) {
        float depth = (water_y - uv.y) / water_y;
        float ripple = sin(p.x * 28.0 + uv.y * 140.0 - t * 2.2) * 0.016
                     + cos(p.x * 15.0 - uv.y * 95.0 + t * 1.4) * 0.012;
        vec2 rp = vec2(p.x + ripple, water_y + depth * 0.42);
        float ra = aurora_curtain(rp, t, 1.0, 0.34, 0.25) * 0.65 + aurora_curtain(rp, t * 0.85, 2.4, 0.42, 0.28) * 0.45;
        vec3 refl = mix(vec3(0.012, 0.028, 0.056), vec3(0.08, 0.78, 0.56) * ra, 0.52);
        refl += vec3(0.02, 0.04, 0.07) * (1.0 - depth) * 0.4;
        col = mix(col, refl, smoothstep(water_y, water_y - 0.01, uv.y));
    }

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_LIQUID_MESH = """
void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0) * 2.2;
    HIGHP float t = u_time;

    vec2 w = p;
    for (int i = 0; i < 4; i++) {
        if (i == 3 && u_quality < 0.5) {
            break;
        }
        float fi = float(i) + 1.0;
        w += (0.34 / fi) * vec2(
            sin(w.y * fi * 1.6 + t * 0.35 + fi * 1.1),
            cos(w.x * fi * 1.5 - t * 0.30 + fi * 1.7)
        );
    }

    float fold = 0.5 + 0.5 * sin(w.x * 1.85 + w.y * 1.35 + t * 0.14);
    float band = 0.5 + 0.5 * cos(w.y * 2.35 - w.x * 1.15 - t * 0.11);
    float crest = smoothstep(0.58, 0.96, fold * 0.65 + band * 0.35);

    vec3 deep_base = mix(vec3(0.018, 0.022, 0.048), u_accent1 * 0.16, 0.36);
    vec3 mid_tone = mix(deep_base, u_accent1 * 0.88, smoothstep(0.18, 0.78, fold));
    vec3 col = mix(mid_tone, u_accent2 * 0.94, smoothstep(0.28, 0.88, band));

    float sheen = pow(max(0.5 + 0.5 * sin(w.x * 3.1 - w.y * 2.4 + 0.8), 0.0001), 6.0);
    col += mix(u_accent1, vec3(0.92, 0.96, 1.0), 0.45) * sheen * 0.24;
    col += u_accent2 * crest * 0.20;

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_DEEP_SPACE = """
vec3 star_layer(vec2 p, float scale, HIGHP float t, float seed, float allow_flare) {
    vec2 gp = p * scale;
    vec2 cid = floor(gp);
    vec2 f = fract(gp) - 0.5;
    vec2 rnd = hash22(cid + vec2(seed * 17.3, seed * 31.1));
    float prob = fract(rnd.x * 23.17 + rnd.y * 11.73);
    if (prob < 0.80) {
        return vec3(0.0);
    }
    vec2 d = f - (rnd - 0.5) * 0.66;
    float dist = length(d);
    float size_v = mix(0.045, 0.145, fract(prob * 19.3));
    float core = exp(-dist * dist / (size_v * size_v));
    float tw = 0.68 + 0.32 * sin(t * (0.9 + fract(rnd.y * 7.0) * 1.8) + rnd.x * 45.0);

    float flare = 0.0;
    if (allow_flare > 0.5 && prob > 0.96) {
        float ax = exp(-abs(d.y) * 52.0) * exp(-abs(d.x) * 8.0);
        float ay = exp(-abs(d.x) * 52.0) * exp(-abs(d.y) * 8.0);
        flare = (ax + ay) * 0.42;
    }

    vec3 scol = mix(vec3(0.68, 0.82, 1.0), vec3(1.0, 0.90, 0.74), fract(rnd.x * 13.7));
    return scol * (core + flare) * tw;
}

void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
    HIGHP float t = u_time;

    vec3 col = mix(vec3(0.008, 0.012, 0.030), vec3(0.004, 0.006, 0.016), length(p) * 0.9);

    vec2 np = p * 2.1 + vec2(t * 0.018, -t * 0.010);
    for (int i = 0; i < 3; i++) {
        float fi = float(i) + 1.0;
        np += (0.30 / fi) * vec2(
            sin(np.y * fi * 1.75 + t * 0.08 + fi),
            cos(np.x * fi * 1.55 - t * 0.06 + fi * 1.9)
        );
    }
    float neb_w1 = 0.5 + 0.5 * sin(np.x * 1.45 + np.y * 1.15);
    float neb_w2 = 0.5 + 0.5 * cos(np.y * 1.95 - np.x * 1.35 + 1.2);
    float ridge = pow(max(1.0 - abs(neb_w2 * 2.0 - 1.0), 0.0001), 2.4);

    vec3 neb_cool = mix(vec3(0.08, 0.24, 0.62), vec3(0.14, 0.68, 0.86), neb_w1);
    vec3 neb_warm = mix(vec3(0.46, 0.14, 0.56), u_accent2 * 0.95, neb_w2);
    float cloud_mask = smoothstep(0.26, 0.82, neb_w1 * 0.60 + neb_w2 * 0.40);
    vec3 nebula = mix(neb_cool, neb_warm, smoothstep(0.32, 0.78, neb_w2)) * cloud_mask * 0.70;
    nebula += mix(vec3(0.95, 0.52, 0.82), u_accent1, 0.35) * ridge * 0.30;

    float dust_wave = 0.5 + 0.5 * sin((p.x * 1.8 - p.y * 2.4) * 2.2 + neb_w1 * 1.8 + 0.6);
    float dust = smoothstep(0.55, 0.88, dust_wave);
    col += nebula * (1.0 - dust * 0.72);

    float core_dist = length(p - vec2(-0.18, 0.08));
    col += mix(vec3(0.18, 0.32, 0.68), u_accent1, 0.25) * exp(-core_dist * core_dist * 3.8) * (1.0 - dust * 0.5) * 0.28;

    col += star_layer(p + vec2(t * 0.004, 0.0), 26.0, t, 1.0, 0.0) * 0.60;
    col += star_layer(p + vec2(t * 0.009, -t * 0.003), 11.5, t, 3.0, u_quality) * 0.95;

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_OCEAN_CAUSTICS = """
float caustic_web(vec2 p, HIGHP float t) {
    vec2 i = p;
    float c = 0.0;
    float inten = 0.055;
    mat2 rot = mat2(0.86, 0.51, -0.51, 0.86);
    for (int n = 0; n < 3; n++) {
        if (n == 2 && u_quality < 0.5) {
            break;
        }
        float fn = float(n) + 1.0;
        float tm = t * (0.45 - 0.14 / fn);
        i = rot * i * 1.22 + vec2(
            cos(tm - i.x * 1.25) + sin(tm + i.y * 1.35),
            sin(tm - i.y * 1.15) + cos(tm + i.x * 1.45)
        ) * 0.62;
        float wave = abs(sin(i.x + tm * 0.6) + cos(i.y - tm * 0.5));
        c += 1.0 / max(wave / inten, 0.09);
    }
    c /= 3.0;
    return clamp(pow(max(c * 0.13, 0.0001), 2.1), 0.0, 1.8);
}

void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
    HIGHP float t = u_time;

    vec3 col = mix(vec3(0.008, 0.028, 0.068), vec3(0.018, 0.145, 0.255), pow(clamp(uv.y, 0.0001, 1.0), 1.35));

    float slant_x = p.x - (1.0 - uv.y) * 0.16;
    float beam_w = 0.5 + 0.5 * (sin(slant_x * 9.5 + t * 0.38) * 0.6 + cos(slant_x * 16.0 - t * 0.26) * 0.4);
    float beams = pow(max(smoothstep(0.28, 0.88, beam_w), 0.0001), 1.5);
    float top_falloff = pow(clamp(uv.y, 0.0001, 1.0), 1.4) * smoothstep(1.0, 0.52, abs(p.x * 0.72));
    col += mix(vec3(0.08, 0.58, 0.78), vec3(0.42, 0.92, 0.98), beams) * beams * top_falloff * 0.52;

    vec2 cp = vec2(p.x * (1.25 - uv.y * 0.45), uv.y * 1.45);
    float caustic = caustic_web(cp * 2.0, t);
    float surface_band = 0.35 + 0.65 * smoothstep(0.05, 0.95, uv.y);
    col += mix(vec3(0.06, 0.64, 0.84), vec3(0.55, 0.98, 0.96), clamp(caustic * 0.7, 0.0, 1.0)) * caustic * surface_band * 0.50;

    vec2 bp = p * 9.0 - vec2(t * 0.09, t * 0.24);
    vec2 bid = floor(bp);
    vec2 bf = fract(bp) - 0.5;
    vec2 br = hash22(bid);
    if (br.x > 0.74) {
        vec2 center = (br - 0.5) * 0.55 + vec2(sin(t * 1.1 + br.y * 12.0) * 0.12, 0.0);
        float d = length(bf - center);
        float rad = mix(0.08, 0.22, br.y);
        float bokeh = smoothstep(rad, rad * 0.25, d) * (0.45 + 0.55 * sin(t * 1.4 + br.x * 20.0));
        col += mix(vec3(0.24, 0.92, 0.86), u_accent1, 0.30) * bokeh * 0.36;
    }

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_SOLAR_PLASMA = """
void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = (uv - vec2(0.5, 0.56)) * vec2(aspect, 1.0);
    HIGHP float t = u_time;

    float r = length(p);
    float ang = (r > 0.00001) ? atan(p.y, p.x) : 0.0;

    vec3 col = mix(vec3(0.010, 0.008, 0.020), vec3(0.004, 0.004, 0.010), clamp(r * 0.85, 0.0, 1.0));
    vec2 sp = p * 34.0;
    vec2 sid = floor(sp);
    vec2 sf = fract(sp) - 0.5;
    float sh = hash21(sid);
    if (sh > 0.93 && r > 0.30) {
        float tw = 0.6 + 0.4 * sin(t * 1.5 + sh * 31.0);
        col += vec3(0.95, 0.88, 0.78) * smoothstep(0.12, 0.0, length(sf - (hash22(sid) - 0.5) * 0.6)) * tw * smoothstep(0.30, 0.55, r) * 0.55;
    }

    float sun_r = 0.165;
    float radial = max(r - sun_r, 0.0);
    float flow1 = sin(ang * 5.0 + radial * 6.5 - t * 0.85) * 0.36
                + cos(ang * 9.0 - radial * 10.0 + t * 0.62) * 0.24
                + sin(ang * 14.0 + radial * 14.0 - t * 1.15) * 0.16;
    float flow2 = cos(ang * 3.0 - radial * 4.5 + t * 0.42) * 0.24;
    float rays = smoothstep(-0.35, 0.75, flow1 + flow2);

    float corona_env = exp(-radial * 4.5) * (0.52 + 0.90 * rays) + exp(-radial * 13.0) * 0.76;
    vec3 heat_col = mix(vec3(0.45, 0.05, 0.08), vec3(0.96, 0.34, 0.06), smoothstep(0.10, 0.55, corona_env));
    heat_col = mix(heat_col, vec3(1.0, 0.78, 0.32), smoothstep(0.48, 0.95, corona_env));
    heat_col = mix(heat_col, vec3(1.0, 0.97, 0.90), smoothstep(0.88, 1.35, corona_env));

    float rim_dist = abs(r - sun_r);
    float inner_ring = exp(-rim_dist * 120.0);
    float diamond = exp(-length(p - normalize(vec2(0.72, 0.68)) * sun_r) * 14.0);
    float outside = smoothstep(sun_r - 0.008, sun_r + 0.006, r);

    col += heat_col * corona_env * outside * 0.95;
    col += vec3(1.0, 0.86, 0.56) * inner_ring * 0.88;
    col += vec3(1.0, 0.95, 0.84) * diamond * 0.95;

    float lunar = smoothstep(sun_r + 0.003, sun_r - 0.004, r);
    vec3 lunar_col = vec3(0.012, 0.010, 0.018) + vec3(0.28, 0.06, 0.03) * exp(-max(sun_r - r, 0.0) * 55.0);
    col = mix(col, lunar_col, lunar);

    vec2 ep = p * 14.0 - vec2(0.0, t * 0.35);
    vec2 eid = floor(ep);
    vec2 ef = fract(ep) - 0.5;
    float eh = hash21(eid + vec2(9.1, 3.7));
    if (eh > 0.86 && r > sun_r + 0.04) {
        float ed = length(ef - (hash22(eid) - 0.5) * 0.55);
        float glow = smoothstep(0.11, 0.0, ed) * exp(-radial * 2.8);
        col += vec3(1.0, 0.58, 0.16) * glow * 0.75;
    }

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_CYBER_GRID = """
void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = vec2((uv.x - 0.5) * aspect, uv.y);
    HIGHP float t = u_time;

    float horizon = 0.42;
    vec3 sky = mix(vec3(0.18, 0.04, 0.28), vec3(0.02, 0.02, 0.09), smoothstep(horizon, 0.96, uv.y));
    sky += vec3(0.45, 0.10, 0.38) * exp(-abs(uv.y - horizon) * 14.0) * 0.65;

    vec2 sp = vec2(p.x, uv.y) * 44.0;
    vec2 sid = floor(sp);
    vec2 sf = fract(sp) - 0.5;
    float sh = hash21(sid);
    if (sh > 0.91 && uv.y > horizon + 0.08) {
        float tw = 0.6 + 0.4 * sin(t * 1.4 + sh * 35.0);
        sky += vec3(0.84, 0.92, 1.0) * smoothstep(0.10, 0.0, length(sf - (hash22(sid) - 0.5) * 0.6)) * tw * smoothstep(horizon + 0.08, 0.72, uv.y) * 0.75;
    }

    vec2 sun_pos = vec2(0.0, horizon + 0.16);
    float sd = length(p - sun_pos);
    float sun_r = 0.21;
    vec3 sun_grad = mix(vec3(1.0, 0.20, 0.55), vec3(1.0, 0.84, 0.22), clamp((p.y - (horizon - 0.02)) / 0.34, 0.0, 1.0));
    sky += mix(vec3(0.96, 0.22, 0.58), vec3(1.0, 0.55, 0.22), 0.4) * exp(-sd * 5.8) * 0.55;

    if (sd < sun_r + 0.01) {
        float sun_disc = smoothstep(sun_r + 0.004, sun_r - 0.004, sd);
        float rel_y = clamp((sun_pos.y + sun_r - p.y) / (sun_r * 2.0), 0.0, 1.0);
        float stripe_phase = fract(rel_y * 11.0 - t * 0.22);
        float cut_thresh = mix(0.0, 0.58, smoothstep(0.32, 0.92, rel_y));
        float stripe_mask = smoothstep(cut_thresh, cut_thresh + 0.08, stripe_phase);
        if (rel_y < 0.30) {
            stripe_mask = 1.0;
        }
        sky = mix(sky, sun_grad * 1.15, sun_disc * stripe_mask);
    }

    float peak_a = abs(fract(p.x * 1.65 + 0.25) - 0.5) * 2.0;
    float peak_b = abs(fract(p.x * 3.80 - 0.40) - 0.5) * 2.0 * 0.36;
    float mtn_h = horizon + (peak_a * 0.078 + peak_b * 0.032) * smoothstep(0.06, 0.34, abs(p.x));
    float in_mtn = smoothstep(mtn_h + 0.003, mtn_h - 0.003, uv.y) * step(horizon, uv.y);
    float mtn_rim = exp(-abs(uv.y - mtn_h) * 240.0) * smoothstep(horizon, horizon + 0.01, uv.y);
    vec3 mtn_col = vec3(0.03, 0.015, 0.07) + mix(vec3(0.16, 0.86, 1.0), vec3(1.0, 0.22, 0.68), 0.5) * mtn_rim * 0.95;
    sky = mix(sky, mtn_col, in_mtn);

    vec3 col = sky;

    if (uv.y < horizon) {
        float depth_uv = max(horizon - uv.y, 0.0018);
        float z = 0.32 / depth_uv;
        float wx = p.x * z * 1.95;
        float wz = z + t * 1.45;

        vec2 gv = abs(fract(vec2(wx, wz) - 0.5) - 0.5);
        float aa_x = clamp(0.014 * z + 0.018, 0.018, 0.32);
        float aa_z = clamp(0.016 * z + 0.020, 0.020, 0.36);
        float lx = smoothstep(aa_x * 1.8, aa_x * 0.25, gv.x);
        float lz = smoothstep(aa_z * 1.8, aa_z * 0.25, gv.y);
        float grid = clamp(max(lx, lz), 0.0, 1.0);

        float dist_fade = exp(-z * 0.048) * smoothstep(0.0, 0.035, depth_uv);
        vec3 line_col = mix(vec3(0.10, 0.92, 1.0), u_accent1, 0.28);
        vec3 floor_col = vec3(0.020, 0.010, 0.055);
        float sun_refl = exp(-abs(p.x) * (5.2 - depth_uv * 6.0)) * (0.35 + 0.65 * smoothstep(0.0, 0.25, depth_uv));
        floor_col += vec3(0.95, 0.20, 0.58) * sun_refl * 0.22;
        floor_col += line_col * grid * dist_fade * 1.05;

        float h_line = exp(-depth_uv * 240.0);
        floor_col += vec3(1.0, 0.38, 0.78) * h_line * 0.95;
        col = mix(sky, floor_col, smoothstep(horizon, horizon - 0.004, uv.y));
    }

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""

private const val FRAG_BIOLUM_WAVE = """
vec3 silk_ribbon(vec2 p, HIGHP float t, float idx, vec3 tint) {
    float spd = 0.28 + idx * 0.045;
    float y_base = -0.22 + idx * 0.11;
    float wave = sin(p.x * (1.85 + idx * 0.22) + t * spd + idx * 1.35) * (0.13 + 0.02 * idx)
               + cos(p.x * (0.92 - idx * 0.07) - t * spd * 0.68 + idx * 2.1) * 0.085
               + sin(p.x * 3.1 + t * 0.22 + idx * 4.3) * 0.032;
    float dy = p.y - (y_base + wave);
    float body = smoothstep(0.24, -0.18, dy) * 0.16;
    float thick_glow = exp(-abs(dy) * 10.5) * 0.42;
    float edge_rim = exp(-abs(dy) * 72.0) * 0.85;
    float shimmer = 0.78 + 0.22 * sin(p.x * 4.0 + t * 0.6 + idx * 2.4);

    vec3 rim_col = mix(tint, vec3(0.94, 0.97, 1.0), 0.55);
    return tint * (body + thick_glow) * shimmer + rim_col * edge_rim * shimmer;
}

void main() {
    HIGHP vec2 uv = (gl_FragCoord.xy - u_origin) / max(u_resolution, vec2(1.0));
    float aspect = u_resolution.x / max(u_resolution.y, 1.0);
    vec2 p = (uv - 0.5) * vec2(aspect, 1.0);
    HIGHP float t = u_time;

    vec3 top_bg = mix(vec3(0.014, 0.022, 0.056), u_accent1 * 0.18, 0.38);
    vec3 bot_bg = mix(vec3(0.008, 0.012, 0.030), u_accent2 * 0.14, 0.30);
    vec3 col = mix(bot_bg, top_bg, clamp(uv.y, 0.0, 1.0));

    col += mix(u_accent1, u_accent2, 0.5) * exp(-dot(p, p) * 1.8) * 0.14;

    col += silk_ribbon(p, t, 0.0, u_accent1 * 0.95);
    col += silk_ribbon(p, t, 1.0, mix(u_accent1, u_accent2, 0.45));
    col += silk_ribbon(p, t, 2.0, u_accent2 * 0.95);
    col += silk_ribbon(p, t, 3.0, mix(u_accent2, vec3(0.75, 0.88, 1.0), 0.42));
    if (u_quality >= 0.5) {
        col += silk_ribbon(p, t, 4.0, mix(u_accent1, vec3(0.88, 0.94, 1.0), 0.55)) * 0.82;
    }

    vec2 dp = p * 7.5 - vec2(t * 0.12, -t * 0.04);
    vec2 did = floor(dp);
    vec2 df = fract(dp) - 0.5;
    vec2 dr = hash22(did);
    if (dr.x > 0.76) {
        vec2 center = (dr - 0.5) * 0.62 + vec2(0.0, sin(t * 0.9 + dr.y * 14.0) * 0.10);
        float d = length(df - center);
        float rad = mix(0.05, 0.16, dr.y);
        float bokeh = smoothstep(rad, rad * 0.2, d) * (0.45 + 0.55 * sin(t * 1.3 + dr.x * 24.0));
        col += mix(u_accent1, vec3(0.95, 0.98, 1.0), 0.55) * bokeh * 0.28;
    }

    FRAG_OUT = vec4(finish_tv_grade(col, uv), 1.0);
}
"""
