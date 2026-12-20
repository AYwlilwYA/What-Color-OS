package com.coloros16.liquidglass.wallpaper

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.opengl.GLES20
import android.opengl.GLUtils
import com.coloros16.liquidglass.engine.CameraMatrices
import com.coloros16.liquidglass.engine.CameraPath
import com.coloros16.liquidglass.engine.CameraPaths
import com.coloros16.liquidglass.engine.CameraPose
import com.coloros16.liquidglass.engine.Mat4
import com.coloros16.liquidglass.engine.MoonSceneCamera
import com.coloros16.liquidglass.engine.MoonSceneLanding
import com.coloros16.liquidglass.engine.Scene3DKind
import com.coloros16.liquidglass.engine.SceneWorldLayout
import com.coloros16.liquidglass.engine.SnowMountainCamera
import com.coloros16.liquidglass.log.Lg
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 3D 相机壁纸渲染器：EGL 上下文内绘制分层星空、月球与山脊，相机由 [CameraPath] 驱动。
 *
 * 所有 GL 调用必须在持有 EGL 上下文的线程执行。
 */
class Gl3DSceneRenderer(private val assets: AssetManager? = null) {

    private var photoProgram = 0
    private var lockImage: ImageTexture? = null
    private var homeImage: ImageTexture? = null
    private data class ImageTexture(val id: Int, val aspect: Float)
    private val photoQuad by lazy { floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)) }

    private fun imageTexture(context: android.content.Context, raw: String): ImageTexture? {
        if (raw.isBlank()) return null
        return runCatching {
            val uri = android.net.Uri.parse(raw)
            if (uri.scheme != "content" || uri.authority != context.packageName + ".aodphoto") return null
            val image = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                ?: return null
            try {
                val id = uploadTexture(image, false)
                if (id == 0) return null
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                ImageTexture(id, image.width.toFloat() / image.height)
            } finally {
                image.recycle()
            }
        }.onFailure { Lg.w(TAG, "photo decode failed ${it.javaClass.simpleName}") }.getOrNull()
    }

    fun clearPhotos() {
        val lock = lockImage?.id
        val home = homeImage?.id
        if (lock != null) GLES20.glDeleteTextures(1, intArrayOf(lock), 0)
        if (home != null && home != lock) GLES20.glDeleteTextures(1, intArrayOf(home), 0)
        lockImage = null
        homeImage = null
    }

    internal fun loadPhotos(context: android.content.Context, sources: com.coloros16.liquidglass.engine.AodWallpaperImages) {
        if (photoProgram == 0) photoProgram = linkProgram(PHOTO_VERTEX, PHOTO_FRAGMENT)
        val lock = imageTexture(context, sources.lock)
        val home = if (sources.home == sources.lock) lock else imageTexture(context, sources.home)
        clearPhotos()
        val fallback = if (home == null || lock == null) neutralTexture() else null
        lockImage = lock ?: fallback
        homeImage = home ?: fallback
        Lg.i(TAG, "photo ready lock=${lock != null} home=${home != null}")
    }

    // 缺图的一面单独显示渐变，避免把另一面的私有照片带过来。
    private fun neutralTexture(): ImageTexture? {
        val image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        return try {
            image.setPixels(intArrayOf(0xff31445f.toInt(), 0xff253344.toInt(),
                0xff142131.toInt(), 0xff0d141f.toInt()), 0, 2, 0, 0, 2, 2)
            uploadTexture(image, false).takeIf { it != 0 }?.let { ImageTexture(it, 1f) }
        } finally {
            image.recycle()
        }
    }

    fun drawPhotos(homeWeight: Float) {
        GLES20.glClearColor(.012f, .016f, .024f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val lock = lockImage ?: return
        val home = homeImage ?: return
        val program = photoProgram
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glUseProgram(program)
        fun bind(unit: Int, name: String, image: ImageTexture) {
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, image.id)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, name), unit)
            GLES20.glUniform2f(GLES20.glGetUniformLocation(program, name + "Scale"),
                minOf(1f, aspect / image.aspect), minOf(1f, image.aspect / aspect))
        }
        bind(0, "uLock", lock)
        bind(1, "uHome", home)
        GLES20.glUniform1f(GLES20.glGetUniformLocation(program, "uHomeWeight"), homeWeight)
        val position = GLES20.glGetAttribLocation(program, "aPos")
        photoQuad.position(0)
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, photoQuad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(position)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private var moonProgram = 0
    private var skyProgram = 0
    private var starProgram = 0
    private var ridgeProgram = 0
    private var satProgram = 0
    private var ringProgram = 0

    private var moonViewProj = 0
    private var moonModel = 0
    private var moonLight = 0
    private var moonAmbient = 0
    private var moonTime = 0
    private var moonPxPerLocal = 0
    private var moonCraterMix = 0
    private var moonAlbedoSampler = 0
    private var moonNormalSampler = 0
    private var moonHasTextureLoc = 0
    private var moonHasNormalLoc = 0
    private var moonCameraPos = 0
    private var moonAlbedoTex = 0
    private var moonNormalTex = 0
    private var moonHasTexture = false
    private var moonHasNormal = false
    private var earthTex = 0
    private var nightTex = 0
    private var nightSampler = 0
    private var hasNightLoc = 0
    private var marsTex = 0
    private var saturnTex = 0
    private var saturnRingTex = 0
    private val cameraWorld = FloatArray(3)
    private var satViewProj = 0
    private var satModel = 0
    private var satLight = 0
    private var satTint = 0
    private var ringViewProj = 0
    private var ringModel = 0
    private var ringSampler = 0
    private var ringPosAttr = 0
    private var ringUvAttr = 0
    private var starViewProj = 0
    private var starTime = 0
    private var ridgeViewProj = 0
    private var ridgeModel = 0
    private var ridgeHeightBase = 0
    private var ridgeHeightScale = 0
    private var ridgeFogScale = 0
    private var ridgeColorLow = 0
    private var ridgeColorHigh = 0
    private var ridgeFogColor = 0

    private var moonPosAttr = 0
    private var moonNormalAttr = 0
    private var satPosAttr = 0
    private var satNormalAttr = 0
    private var starPosAttr = 0
    private var starSizeAttr = 0
    private var starColorAttr = 0
    private var skyPosAttr = 0
    private var ridgePosAttr = 0

    private var skyBuffer: FloatBuffer? = null
    private var starBuffer: FloatBuffer? = null
    private var sphereVertexBuffer: FloatBuffer? = null
    private var sphereIndexBuffer: ShortBuffer? = null
    private var sphereIndexCount = 0
    private var ridgeFarBuffer: FloatBuffer? = null
    private var ridgeFarCount = 0
    private var ridgeNearBuffer: FloatBuffer? = null
    private var ridgeNearCount = 0
    private var ringVertexBuffer: FloatBuffer? = null
    private var ringVertexCount = 0
    private var geometryBuffer: FloatBuffer? = null
    private var geometryVertexCount = 0

    private var camera: CameraPath = CameraPaths.byId(CameraPaths.STILL)
    private val pose = CameraPose()
    private val scenePose = CameraPose()
    private var sceneMode = false
    private var sceneKind = Scene3DKind.CURVE
    private val moonScenePos = FloatArray(3)
    private val moonSceneRot = FloatArray(9).also {
        it[0] = 1f; it[4] = 1f; it[8] = 1f
    }
    private val moonSceneEuler = FloatArray(3)
    private val sceneMoonLight = floatArrayOf(0f, 0f, -1f)
    private val satScenePos = FloatArray(3)
    private val satSceneEuler = FloatArray(3)
    private val satSceneRot = FloatArray(9).also {
        it[0] = 1f; it[4] = 1f; it[8] = 1f
    }
    private var satSceneScale = 0f
    private var satSceneVisible = false
    private var satelliteBuffer: FloatBuffer? = null
    private var satelliteVertexCount = 0
    private val curveMoonEuler = FloatArray(3)
    private val curveMoonRot = FloatArray(9)
    private val bodyPos = FloatArray(3)
    private val geometryEuler = FloatArray(3)
    private val geometryRot = FloatArray(9).also {
        it[0] = 1f; it[4] = 1f; it[8] = 1f
    }
    private var sceneFar = CameraMatrices.FAR_PLANE
    private var sceneShiftX = 0f
    private var sceneDark = 0f
    private var sceneRot = 0f

    private var worldFarRidgeBuffer: FloatBuffer? = null
    private var worldFarRidgeCount = 0
    private var worldNearRidgeBuffer: FloatBuffer? = null
    private var worldNearRidgeCount = 0
    private var worldStarBuffer: FloatBuffer? = null
    private var worldDomeBuffer: FloatBuffer? = null
    private var worldDomeIndexBuffer: ShortBuffer? = null
    private var worldDomeIndexCount = 0
    private val dimScratch = FloatArray(3)
    private val viewProj = Mat4()
    private val view = Mat4()
    private val projection = Mat4()
    private val model = Mat4()
    private var aspect = 1f
    private var viewportW = 1
    private var viewportH = 1
    private var initialized = false

    fun setCamera(path: CameraPath) {
        camera = path
        sceneMode = false
        sceneKind = Scene3DKind.CURVE
    }

    /**
     * 切到三态场景相机：位置与朝向由外部逐帧喂（指数逼近求值在引擎侧）。
     *
     * 远裁剪面按场景尺度放大，否则相机距离超过默认远面会整幅被裁掉。
     */
    fun setSceneCamera(farPlane: Float) {
        sceneMode = true
        sceneFar = farPlane
    }

    /** 选择场景种类：球体/几何场景画固定机位主体，雪山场景画山脊环带。 */
    fun setSceneKind(kind: Scene3DKind) {
        sceneKind = kind
        if (kind == Scene3DKind.EARTH && nightTex == 0) {
            nightTex = loadAssetTexture("wallpaper/earth_night.jpg")
            Lg.i(TAG, "3d night texture=$nightTex")
        }
    }

    /** 写入月球场景的球心、朝向欧拉角与朝光源方向（坐标系与场景相机一致）。 */
    fun setSceneMoonPose(pos: FloatArray, euler: FloatArray, light: FloatArray) {
        moonScenePos[0] = pos[0]
        moonScenePos[1] = pos[1]
        moonScenePos[2] = pos[2]
        moonSceneEuler[0] = euler[0]
        moonSceneEuler[1] = euler[1]
        moonSceneEuler[2] = euler[2]
        MoonSceneLanding.moonRotation(moonSceneEuler, moonSceneRot)
        sceneMoonLight[0] = light[0]
        sceneMoonLight[1] = light[1]
        sceneMoonLight[2] = light[2]
    }

    /** 写入月球场景卫星的世界位置、欧拉角、缩放与可见性。 */
    fun setSceneSatellitePose(pos: FloatArray, euler: FloatArray, scale: Float, visible: Boolean) {
        satScenePos[0] = pos[0]
        satScenePos[1] = pos[1]
        satScenePos[2] = pos[2]
        satSceneEuler[0] = euler[0]
        satSceneEuler[1] = euler[1]
        satSceneEuler[2] = euler[2]
        MoonSceneLanding.moonRotation(satSceneEuler, satSceneRot)
        satSceneScale = scale
        satSceneVisible = visible
    }

    /** 逐帧写入场景相机位姿（位置 + 由注视点反解的欧拉角）。 */
    fun setScenePose(source: CameraPose) {        scenePose.set(
            source.x, source.y, source.z,
            source.yawDeg, source.pitchDeg, source.rollDeg, source.fovDeg,
        )
    }

    /** 逐帧写入场景镜头横向位移（NDC，正数右移）；非桌面态由调用方给 0。 */
    fun setSceneShiftX(shiftX: Float) {
        sceneShiftX = shiftX
    }

    /** 逐帧写入场景材质态：暗态压夜色、旋转量转山体。 */
    fun setSceneMaterial(dark: Float, rot: Float) {
        sceneDark = dark.coerceIn(0f, 1f)
        sceneRot = rot.coerceIn(0f, 1f)
    }

    fun onSurfaceChanged(width: Int, height: Int) {
        viewportW = width.coerceAtLeast(1)
        viewportH = height.coerceAtLeast(1)
        aspect = viewportW.toFloat() / viewportH.toFloat()
        GLES20.glViewport(0, 0, viewportW, viewportH)
    }

    fun onSurfaceCreated() {
        if (initialized) return
        initPrograms()
        initGeometry()
        loadSceneTextures()
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LEQUAL)
        GLES20.glDisable(GLES20.GL_CULL_FACE)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        initialized = true
        Lg.i(TAG, "3d renderer ready, sphereIdx=$sphereIndexCount stars=${starBuffer?.limit()?.div(7)}")
    }

    fun draw(cameraProgress: Float, offsetX: Float, parallax: Float, elapsedSec: Float) {
        if (!initialized) return
        val active: CameraPose
        if (sceneMode) {
            active = scenePose
        } else {
            camera.sample(cameraProgress, pose)
            val sway = (offsetX.coerceIn(0f, 1f) - 0.5f) * 2f
            pose.x += sway * 0.35f * parallax
            pose.yawDeg += sway * 7f * parallax
            active = pose
        }

        if (sceneMode) {
            CameraMatrices.buildProjection(active, aspect, sceneFar, projection, sceneShiftX)
        } else {
            CameraMatrices.buildProjection(active, aspect, projection)
        }
        cameraWorld[0] = active.x
        cameraWorld[1] = active.y
        cameraWorld[2] = active.z
        CameraMatrices.buildView(active, view)
        viewProj.multiply(projection, view)

        GLES20.glClearColor(0.008f, 0.012f, 0.028f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        drawSky()
        if (sceneMode) {
            drawWorldStars(elapsedSec)
            frameBody(sceneKind, active)
            when {
                sceneKind == Scene3DKind.MOON -> {
                    drawMoonSphere(
                        moonScenePos[0],
                        moonScenePos[1],
                        moonScenePos[2],
                        MoonSceneCamera.MOON_RADIUS,
                        moonSceneRot,
                        elapsedSec,
                        sceneMoonLight,
                        SCENE_MOON_AMBIENT,
                        pxPerLocal(active, moonScenePos[0], moonScenePos[1], moonScenePos[2], MoonSceneCamera.MOON_RADIUS),
                        1f,
                    )
                    if (satSceneVisible) drawSatellite()
                }
                sceneKind == Scene3DKind.GEOMETRY -> drawGeometryBody(elapsedSec)
                sceneKind.isBody -> drawPlanet(elapsedSec)
                else -> {
                    drawWorldMoon(elapsedSec)
                    drawWorldRidges()
                }
            }
        } else {
            drawStars(elapsedSec)
            drawMoon(elapsedSec)
            drawRidge(ridgeFarBuffer, ridgeFarCount, -6f, 1f / 4.8f, 0.10f, 0.16f, 0.26f, 0.22f, 0.32f, 0.46f)
            drawRidge(ridgeNearBuffer, ridgeNearCount, -6f, 1f / 4.0f, 0.025f, 0.035f, 0.055f, 0.06f, 0.09f, 0.13f)
        }
    }

    private fun drawWorldStars(elapsedSec: Float) {
        val buffer = worldStarBuffer ?: return
        GLES20.glUseProgram(starProgram)
        GLES20.glUniformMatrix4fv(starViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniform1f(starTime, elapsedSec)
        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        val stride = 7 * 4
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(starPosAttr)
        GLES20.glVertexAttribPointer(starPosAttr, 3, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(3)
        GLES20.glEnableVertexAttribArray(starSizeAttr)
        GLES20.glVertexAttribPointer(starSizeAttr, 1, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(4)
        GLES20.glEnableVertexAttribArray(starColorAttr)
        GLES20.glVertexAttribPointer(starColorAttr, 3, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, buffer.limit() / 7)
        GLES20.glDisableVertexAttribArray(starPosAttr)
        GLES20.glDisableVertexAttribArray(starSizeAttr)
        GLES20.glDisableVertexAttribArray(starColorAttr)
        GLES20.glDepthMask(true)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun drawWorldMoon(elapsedSec: Float) {
        curveMoonEuler[0] = 0f
        curveMoonEuler[1] = elapsedSec * 2.2f * (180f / PI.toFloat())
        curveMoonEuler[2] = 0f
        MoonSceneLanding.rotationYXZ(curveMoonEuler, curveMoonRot)
        drawMoonSphere(
            SceneWorldLayout.MOON_POS[0],
            SceneWorldLayout.MOON_POS[1],
            SceneWorldLayout.MOON_POS[2],
            SceneWorldLayout.MOON_RADIUS,
            curveMoonRot,
            elapsedSec,
            CURVE_MOON_LIGHT,
            CURVE_MOON_AMBIENT,
            0f,
            0f,
        )
    }

    /** 球体绘制：球心、半径、旋转矩阵、朝光源方向与暗面环境光由调用方给。 */
    private fun drawMoonSphere(
        cx: Float,
        cy: Float,
        cz: Float,
        radius: Float,
        rot: FloatArray,
        elapsedSec: Float,
        light: FloatArray,
        ambient: Float,
        pxPerLocal: Float,
        craterMix: Float,
        albedoTex: Int = moonAlbedoTex,
        hasAlbedo: Boolean = moonHasTexture,
        normalTex: Int = moonNormalTex,
        hasNormal: Boolean = moonHasNormal,
    ) {
        val vertexBuffer = worldDomeBuffer ?: return
        val indexBuffer = worldDomeIndexBuffer ?: return
        model.identity()
        model.m[0] = rot[0] * radius
        model.m[1] = rot[3] * radius
        model.m[2] = rot[6] * radius
        model.m[4] = rot[1] * radius
        model.m[5] = rot[4] * radius
        model.m[6] = rot[7] * radius
        model.m[8] = rot[2] * radius
        model.m[9] = rot[5] * radius
        model.m[10] = rot[8] * radius
        model.m[12] = cx
        model.m[13] = cy
        model.m[14] = cz

        GLES20.glUseProgram(moonProgram)
        GLES20.glUniformMatrix4fv(moonViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniformMatrix4fv(moonModel, 1, false, model.m, 0)
        GLES20.glUniform3f(moonLight, light[0], light[1], light[2])
        GLES20.glUniform1f(moonAmbient, ambient)
        GLES20.glUniform1f(moonTime, elapsedSec)
        GLES20.glUniform1f(moonPxPerLocal, pxPerLocal)
        GLES20.glUniform1f(moonCraterMix, craterMix)
        GLES20.glUniform3f(moonCameraPos, cameraWorld[0], cameraWorld[1], cameraWorld[2])
        GLES20.glUniform1f(moonHasTextureLoc, if (hasAlbedo) 1f else 0f)
        GLES20.glUniform1f(moonHasNormalLoc, if (hasNormal) 1f else 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, albedoTex)
        GLES20.glUniform1i(moonAlbedoSampler, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (hasNormal) normalTex else albedoTex)
        GLES20.glUniform1i(moonNormalSampler, 1)
        val useNight = albedoTex == earthTex && earthTex != 0 && nightTex != 0
        GLES20.glUniform1f(hasNightLoc, if (useNight) 1f else 0f)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, if (useNight) nightTex else albedoTex)
        GLES20.glUniform1i(nightSampler, 2)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(moonPosAttr)
        GLES20.glVertexAttribPointer(moonPosAttr, 3, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        GLES20.glEnableVertexAttribArray(moonNormalAttr)
        GLES20.glVertexAttribPointer(moonNormalAttr, 3, GLES20.GL_FLOAT, false, 0, vertexBuffer)
        indexBuffer.position(0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, worldDomeIndexCount, GLES20.GL_UNSIGNED_SHORT, indexBuffer)
        GLES20.glDisableVertexAttribArray(moonPosAttr)
        GLES20.glDisableVertexAttribArray(moonNormalAttr)
    }

    /**
     * 主体取景：需要整个主体入画的场景（土星环/几何）沿视线把主体推远到固定屏幕占比。
     *
     * 推远只改主体位置、不改半径，故角度大小恒定；方向不变，画面位置仍按落地点移动。
     * 不需要离体取景的种类直接沿用驱动位姿。
     */
    private fun frameBody(kind: Scene3DKind, pose: CameraPose) {
        bodyPos[0] = moonScenePos[0]
        bodyPos[1] = moonScenePos[1]
        bodyPos[2] = moonScenePos[2]
        if (!kind.framed) return
        val halfTan = tan(Math.toRadians(pose.fovDeg.toDouble() * 0.5)).toFloat()
        val a = aspect.coerceAtLeast(1e-3f)
        val radius = kind.fitExtent * kind.radius
        // 固定屏幕占比的距离：主体半径在 NDC 里恒为 fitFrac。
        val d = radius / (kind.fitFrac * halfTan * a).coerceAtLeast(1e-4f)
        // 主体中心夹在画面中部：落地点/镜头位移会把主体推偏，夹住才保证整个主体入画。
        val c = viewProj.m
        val cw = c[3] * moonScenePos[0] + c[7] * moonScenePos[1] + c[11] * moonScenePos[2] + c[15]
        if (cw <= 1e-4f) return
        val nx = (c[0] * moonScenePos[0] + c[4] * moonScenePos[1] + c[8] * moonScenePos[2] + c[12]) / cw
        val ny = (c[1] * moonScenePos[0] + c[5] * moonScenePos[1] + c[9] * moonScenePos[2] + c[13]) / cw
        val tx = nx.coerceIn(-BODY_FIT_CENTER_NDC, BODY_FIT_CENTER_NDC)
        val ty = ny.coerceIn(-BODY_FIT_CENTER_NDC, BODY_FIT_CENTER_NDC)
        // 相机基向量取自视图矩阵：右 = 列 0，上 = 列 1，前 = −列 2。
        val ex = (tx - sceneShiftX) * d * halfTan * a
        val ey = ty * d * halfTan
        bodyPos[0] = pose.x + view.m[0] * ex + view.m[1] * ey - view.m[2] * d
        bodyPos[1] = pose.y + view.m[4] * ex + view.m[5] * ey - view.m[6] * d
        bodyPos[2] = pose.z + view.m[8] * ex + view.m[9] * ey - view.m[10] * d
    }

    /** 行星球体：贴图反照率球 + 随位姿的光照；土星另画环带。 */
    private fun drawPlanet(elapsedSec: Float) {
        val tex = when (sceneKind) {
            Scene3DKind.EARTH -> earthTex
            Scene3DKind.MARS -> marsTex
            else -> saturnTex
        }
        val radius = sceneKind.radius
        drawMoonSphere(
            bodyPos[0],
            bodyPos[1],
            bodyPos[2],
            radius,
            moonSceneRot,
            elapsedSec,
            sceneMoonLight,
            sceneKind.ambient,
            0f,
            0f,
            albedoTex = tex,
            hasAlbedo = tex != 0,
            normalTex = 0,
            hasNormal = false,
        )
        if (sceneKind == Scene3DKind.SATURN) drawSaturnRing(radius)
    }

    /** 土星环：赤道面环形网格贴径向剖面，倾角让环面朝相机张开。 */
    private fun drawSaturnRing(radius: Float) {
        val buffer = ringVertexBuffer ?: return
        if (saturnRingTex == 0) return
        val tilt = Math.toRadians(SATURN_RING_TILT_DEG.toDouble())
        val c = cos(tilt).toFloat()
        val s = sin(tilt).toFloat()
        model.identity()
        model.m[0] = radius
        model.m[5] = c * radius
        model.m[6] = s * radius
        model.m[9] = -s * radius
        model.m[10] = c * radius
        model.m[12] = bodyPos[0]
        model.m[13] = bodyPos[1]
        model.m[14] = bodyPos[2]

        GLES20.glUseProgram(ringProgram)
        GLES20.glUniformMatrix4fv(ringViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniformMatrix4fv(ringModel, 1, false, model.m, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, saturnRingTex)
        GLES20.glUniform1i(ringSampler, 0)
        val stride = RING_STRIDE_FLOATS * 4
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(ringPosAttr)
        GLES20.glVertexAttribPointer(ringPosAttr, 3, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(3)
        GLES20.glEnableVertexAttribArray(ringUvAttr)
        GLES20.glVertexAttribPointer(ringUvAttr, 2, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, ringVertexCount)
        GLES20.glDisableVertexAttribArray(ringPosAttr)
        GLES20.glDisableVertexAttribArray(ringUvAttr)
    }

    /** 几何场景：程序化圆环 + 三颗立方体，固定倾角上慢速自转。 */
    private fun drawGeometryBody(elapsedSec: Float) {
        val buffer = geometryBuffer ?: return
        if (geometryVertexCount <= 0) return
        val radius = sceneKind.radius
        geometryEuler[0] = GEOMETRY_TILT_X_DEG
        geometryEuler[1] = elapsedSec * GEOMETRY_SPIN_DEG_PER_SEC
        geometryEuler[2] = 0f
        MoonSceneLanding.rotationYXZ(geometryEuler, geometryRot)
        val rot = geometryRot
        model.identity()
        model.m[0] = rot[0] * radius
        model.m[1] = rot[3] * radius
        model.m[2] = rot[6] * radius
        model.m[4] = rot[1] * radius
        model.m[5] = rot[4] * radius
        model.m[6] = rot[7] * radius
        model.m[8] = rot[2] * radius
        model.m[9] = rot[5] * radius
        model.m[10] = rot[8] * radius
        model.m[12] = bodyPos[0]
        model.m[13] = bodyPos[1]
        model.m[14] = bodyPos[2]

        GLES20.glUseProgram(satProgram)
        GLES20.glUniformMatrix4fv(satViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniformMatrix4fv(satModel, 1, false, model.m, 0)
        GLES20.glUniform3f(satLight, SAT_LIGHT[0], SAT_LIGHT[1], SAT_LIGHT[2])
        GLES20.glUniform3f(satTint, GEOMETRY_TINT[0], GEOMETRY_TINT[1], GEOMETRY_TINT[2])
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(satPosAttr)
        GLES20.glVertexAttribPointer(satPosAttr, 3, GLES20.GL_FLOAT, false, 24, buffer)
        buffer.position(3)
        GLES20.glEnableVertexAttribArray(satNormalAttr)
        GLES20.glVertexAttribPointer(satNormalAttr, 3, GLES20.GL_FLOAT, false, 24, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, geometryVertexCount)
        GLES20.glDisableVertexAttribArray(satPosAttr)
        GLES20.glDisableVertexAttribArray(satNormalAttr)
    }

    /** 月球每局部单位对应的屏幕像素数：屏幕高除以该距离处可视高度（按球半径归一）。 */
    private fun pxPerLocal(pose: CameraPose, cx: Float, cy: Float, cz: Float, radius: Float): Float {
        val dx = cx - pose.x
        val dy = cy - pose.y
        val dz = cz - pose.z
        val dist = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-3f)
        val halfHeight = tan(Math.toRadians(pose.fovDeg.toDouble() * 0.5)).toFloat() * dist
        val r = radius.coerceAtLeast(1e-4f)
        return (viewportH / (2f * halfHeight / r)).coerceIn(1f, 1e6f)
    }

    /** 卫星绘制：主体、两块太阳能板与天线，按真实网格比例程序化生成。 */
    private fun drawSatellite() {
        val buffer = satelliteBuffer ?: return
        val scale = satSceneScale
        if (scale <= 0f) return
        val rot = satSceneRot
        model.identity()
        model.m[0] = rot[0] * scale
        model.m[1] = rot[3] * scale
        model.m[2] = rot[6] * scale
        model.m[4] = rot[1] * scale
        model.m[5] = rot[4] * scale
        model.m[6] = rot[7] * scale
        model.m[8] = rot[2] * scale
        model.m[9] = rot[5] * scale
        model.m[10] = rot[8] * scale
        model.m[12] = satScenePos[0]
        model.m[13] = satScenePos[1]
        model.m[14] = satScenePos[2]

        GLES20.glUseProgram(satProgram)
        GLES20.glUniformMatrix4fv(satViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniformMatrix4fv(satModel, 1, false, model.m, 0)
        GLES20.glUniform3f(satLight, SAT_LIGHT[0], SAT_LIGHT[1], SAT_LIGHT[2])
        GLES20.glUniform3f(satTint, SAT_TINT[0], SAT_TINT[1], SAT_TINT[2])
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(satPosAttr)
        GLES20.glVertexAttribPointer(satPosAttr, 3, GLES20.GL_FLOAT, false, 24, buffer)
        buffer.position(3)
        GLES20.glEnableVertexAttribArray(satNormalAttr)
        GLES20.glVertexAttribPointer(satNormalAttr, 3, GLES20.GL_FLOAT, false, 24, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, satelliteVertexCount)
        GLES20.glDisableVertexAttribArray(satPosAttr)
        GLES20.glDisableVertexAttribArray(satNormalAttr)
    }

    private fun drawWorldRidges() {
        val base = SceneWorldLayout.GROUND_Y
        val yaw = SnowMountainCamera.MODEL_ROT[1] + SnowMountainCamera.MAX_YAW * sceneRot
        SceneWorldLayout.dimColor(WORLD_FOG_R, WORLD_FOG_G, WORLD_FOG_B, sceneDark, dimScratch)
        val fogR = dimScratch[0]
        val fogG = dimScratch[1]
        val fogB = dimScratch[2]

        SceneWorldLayout.dimColor(0.34f, 0.42f, 0.54f, sceneDark, dimScratch)
        val farHighR = dimScratch[0]
        val farHighG = dimScratch[1]
        val farHighB = dimScratch[2]
        SceneWorldLayout.dimColor(0.12f, 0.17f, 0.26f, sceneDark, dimScratch)
        drawRidge(
            worldFarRidgeBuffer, worldFarRidgeCount, base,
            1f / SceneWorldLayout.RIDGE_FAR_AMP,
            dimScratch[0], dimScratch[1], dimScratch[2],
            farHighR, farHighG, farHighB,
            WORLD_FOG_SCALE, fogR, fogG, fogB, yaw,
        )
        SceneWorldLayout.dimColor(0.20f, 0.26f, 0.36f, sceneDark, dimScratch)
        val nearHighR = dimScratch[0]
        val nearHighG = dimScratch[1]
        val nearHighB = dimScratch[2]
        SceneWorldLayout.dimColor(0.05f, 0.07f, 0.12f, sceneDark, dimScratch)
        drawRidge(
            worldNearRidgeBuffer, worldNearRidgeCount, base,
            1f / SceneWorldLayout.RIDGE_NEAR_AMP,
            dimScratch[0], dimScratch[1], dimScratch[2],
            nearHighR, nearHighG, nearHighB,
            WORLD_FOG_SCALE, fogR, fogG, fogB, yaw,
        )
    }

    private fun ridgeModelYaw(yawDeg: Float) {
        model.identity()
        if (yawDeg == 0f) return
        val rad = Math.toRadians(yawDeg.toDouble())
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        model.m[0] = c
        model.m[2] = -s
        model.m[8] = s
        model.m[10] = c
    }

    private fun drawSky() {
        val buffer = skyBuffer ?: return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(skyProgram)
        GLES20.glEnableVertexAttribArray(skyPosAttr)
        buffer.position(0)
        GLES20.glVertexAttribPointer(skyPosAttr, 2, GLES20.GL_FLOAT, false, 0, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(skyPosAttr)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun drawStars(elapsedSec: Float) {
        val buffer = starBuffer ?: return
        GLES20.glUseProgram(starProgram)
        GLES20.glUniformMatrix4fv(starViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniform1f(starTime, elapsedSec)
        GLES20.glDepthMask(false)
        GLES20.glEnable(GLES20.GL_BLEND)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE)
        buffer.position(0)
        val stride = 7 * 4
        GLES20.glEnableVertexAttribArray(starPosAttr)
        GLES20.glVertexAttribPointer(starPosAttr, 3, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(3)
        GLES20.glEnableVertexAttribArray(starSizeAttr)
        GLES20.glVertexAttribPointer(starSizeAttr, 1, GLES20.GL_FLOAT, false, stride, buffer)
        buffer.position(4)
        GLES20.glEnableVertexAttribArray(starColorAttr)
        GLES20.glVertexAttribPointer(starColorAttr, 3, GLES20.GL_FLOAT, false, stride, buffer)
        GLES20.glDrawArrays(GLES20.GL_POINTS, 0, buffer.limit() / 7)
        GLES20.glDisableVertexAttribArray(starPosAttr)
        GLES20.glDisableVertexAttribArray(starSizeAttr)
        GLES20.glDisableVertexAttribArray(starColorAttr)
        GLES20.glDepthMask(true)
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
    }

    private fun drawMoon(elapsedSec: Float) {
        val vertexBuffer = sphereVertexBuffer ?: return
        val indexBuffer = sphereIndexBuffer ?: return
        val rotation = Math.toRadians((elapsedSec * 2.2).toDouble())
        val c = cos(rotation).toFloat()
        val s = sin(rotation).toFloat()
        val radius = 1.05f
        model.identity()
        model.m[0] = c * radius
        model.m[2] = -s * radius
        model.m[5] = radius
        model.m[8] = s * radius
        model.m[10] = c * radius
        model.m[12] = 0f
        model.m[13] = 0.55f
        model.m[14] = -5.2f

        GLES20.glUseProgram(moonProgram)
        GLES20.glUniformMatrix4fv(moonViewProj, 1, false, viewProj.m, 0)
        GLES20.glUniformMatrix4fv(moonModel, 1, false, model.m, 0)
        GLES20.glUniform3f(moonLight, -0.55f, 0.42f, 0.72f)
        GLES20.glUniform1f(moonTime, elapsedSec)
        vertexBuffer.position(0)
        GLES20.glEnableVertexAttribArray(moonPosAttr)
        GLES20.glVertexAttribPointer(moonPosAttr, 3, GLES20.GL_FLOAT, false, 24, vertexBuffer)
        vertexBuffer.position(3)
        GLES20.glEnableVertexAttribArray(moonNormalAttr)
        GLES20.glVertexAttribPointer(moonNormalAttr, 3, GLES20.GL_FLOAT, false, 24, vertexBuffer)
        indexBuffer.position(0)
        GLES20.glDrawElements(GLES20.GL_TRIANGLES, sphereIndexCount, GLES20.GL_UNSIGNED_SHORT, indexBuffer)
        GLES20.glDisableVertexAttribArray(moonPosAttr)
        GLES20.glDisableVertexAttribArray(moonNormalAttr)
    }

    private fun drawRidge(
        buffer: FloatBuffer?,
        count: Int,
        base: Float,
        scale: Float,
        lowR: Float,
        lowG: Float,
        lowB: Float,
        highR: Float,
        highG: Float,
        highB: Float,
        fogScale: Float = CURVE_FOG_SCALE,
        fogR: Float = 0.075f,
        fogG: Float = 0.105f,
        fogB: Float = 0.175f,
        yawDeg: Float = 0f,
    ) {
        if (buffer == null || count <= 0) return
        GLES20.glUseProgram(ridgeProgram)
        GLES20.glUniformMatrix4fv(ridgeViewProj, 1, false, viewProj.m, 0)
        ridgeModelYaw(yawDeg)
        GLES20.glUniformMatrix4fv(ridgeModel, 1, false, model.m, 0)
        GLES20.glUniform1f(ridgeHeightBase, base)
        GLES20.glUniform1f(ridgeHeightScale, scale)
        GLES20.glUniform1f(ridgeFogScale, fogScale)
        GLES20.glUniform3f(ridgeFogColor, fogR, fogG, fogB)
        GLES20.glUniform3f(ridgeColorLow, lowR, lowG, lowB)
        GLES20.glUniform3f(ridgeColorHigh, highR, highG, highB)
        buffer.position(0)
        GLES20.glEnableVertexAttribArray(ridgePosAttr)
        GLES20.glVertexAttribPointer(ridgePosAttr, 3, GLES20.GL_FLOAT, false, 0, buffer)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, count)
        GLES20.glDisableVertexAttribArray(ridgePosAttr)
    }

    fun release() {
        clearPhotos()
        if (photoProgram != 0) GLES20.glDeleteProgram(photoProgram)
        photoProgram = 0
        if (!initialized) return
        GLES20.glDeleteProgram(moonProgram)
        GLES20.glDeleteProgram(skyProgram)
        GLES20.glDeleteProgram(starProgram)
        GLES20.glDeleteProgram(ridgeProgram)
        GLES20.glDeleteProgram(satProgram)
        GLES20.glDeleteProgram(ringProgram)
        for (tex in intArrayOf(moonAlbedoTex, moonNormalTex, earthTex, nightTex, marsTex, saturnTex, saturnRingTex)) {
            if (tex != 0) GLES20.glDeleteTextures(1, intArrayOf(tex), 0)
        }
        moonAlbedoTex = 0
        moonNormalTex = 0
        earthTex = 0
        nightTex = 0
        marsTex = 0
        saturnTex = 0
        saturnRingTex = 0
        moonHasTexture = false
        moonHasNormal = false
        initialized = false
        Lg.i(TAG, "3d renderer released")
    }

    /** 上传月面与三颗行星贴图；缺素材时保留程序化月面 / 无纹理球体。 */
    private fun loadSceneTextures() {
        loadMoonTextures()
        earthTex = loadAssetTexture(EARTH_ASSET)
        marsTex = loadAssetTexture(MARS_ASSET)
        saturnTex = loadAssetTexture(SATURN_ASSET)
        saturnRingTex = loadAssetTexture(SATURN_RING_ASSET)
        Lg.i(TAG, "3d planet textures earth=$earthTex mars=$marsTex saturn=$saturnTex ring=$saturnRingTex")
    }

    private fun loadAssetTexture(name: String): Int {
        val a = assets ?: return 0
        val bitmap = decodeAsset(a, name)
        if (bitmap == null) {
            Lg.w(TAG, "3d texture missing: $name")
            return 0
        }
        val id = uploadTexture(bitmap, mipmap = true)
        bitmap.recycle()
        return id
    }

    private fun loadMoonTextures() {
        val a = assets
        if (a == null) {
            Lg.i(TAG, "3d moon texture skipped: no assets")
            return
        }
        val albedo = decodeAsset(a, ALBEDO_ASSET)
        if (albedo == null) {
            Lg.w(TAG, "3d moon texture missing: $ALBEDO_ASSET")
            return
        }
        moonAlbedoTex = uploadTexture(albedo, mipmap = true)
        moonHasTexture = moonAlbedoTex != 0
        val normal = decodeAsset(a, NORMAL_ASSET)
        if (normal != null) {
            moonNormalTex = uploadTexture(normal, mipmap = true)
            moonHasNormal = moonNormalTex != 0
        }
        Lg.i(
            TAG,
            "3d moon texture albedo=${albedo.width}x${albedo.height} " +
                "normal=${normal?.width ?: 0}x${normal?.height ?: 0} has=$moonHasTexture/$moonHasNormal",
        )
        albedo.recycle()
        normal?.recycle()
    }

    private fun decodeAsset(a: AssetManager, name: String): Bitmap? = try {
        a.open(name).use { BitmapFactory.decodeStream(it) }
    } catch (t: Throwable) {
        Lg.w(TAG, "3d decode failed $name: ${t.javaClass.simpleName}")
        null
    }

    private fun uploadTexture(bitmap: Bitmap, mipmap: Boolean): Int {
        val ids = IntArray(1)
        GLES20.glGenTextures(1, ids, 0)
        val id = ids[0]
        if (id == 0) return 0
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_REPEAT)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(
            GLES20.GL_TEXTURE_2D,
            GLES20.GL_TEXTURE_MIN_FILTER,
            if (mipmap) GLES20.GL_LINEAR_MIPMAP_LINEAR else GLES20.GL_LINEAR,
        )
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
        if (mipmap) GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
        return id
    }

    private fun initPrograms() {
        moonProgram = linkProgram(MOON_VS, MOON_FS)
        skyProgram = linkProgram(SKY_VS, SKY_FS)
        starProgram = linkProgram(STAR_VS, STAR_FS)
        ridgeProgram = linkProgram(RIDGE_VS, RIDGE_FS)
        satProgram = linkProgram(SAT_VS, SAT_FS)
        ringProgram = linkProgram(RING_VS, RING_FS)
        moonPosAttr = GLES20.glGetAttribLocation(moonProgram, "aPos")
        moonNormalAttr = GLES20.glGetAttribLocation(moonProgram, "aNormal")
        moonViewProj = GLES20.glGetUniformLocation(moonProgram, "uViewProj")
        moonModel = GLES20.glGetUniformLocation(moonProgram, "uModel")
        moonLight = GLES20.glGetUniformLocation(moonProgram, "uLightDir")
        moonAmbient = GLES20.glGetUniformLocation(moonProgram, "uAmbient")
        moonTime = GLES20.glGetUniformLocation(moonProgram, "uTime")
        moonPxPerLocal = GLES20.glGetUniformLocation(moonProgram, "uPxPerLocal")
        moonCraterMix = GLES20.glGetUniformLocation(moonProgram, "uCraterMix")
        moonAlbedoSampler = GLES20.glGetUniformLocation(moonProgram, "uMoonAlbedo")
        moonNormalSampler = GLES20.glGetUniformLocation(moonProgram, "uMoonNormal")
        nightSampler = GLES20.glGetUniformLocation(moonProgram, "uNight")
        hasNightLoc = GLES20.glGetUniformLocation(moonProgram, "uHasNight")
        moonHasTextureLoc = GLES20.glGetUniformLocation(moonProgram, "uHasTexture")
        moonHasNormalLoc = GLES20.glGetUniformLocation(moonProgram, "uHasNormal")
        moonCameraPos = GLES20.glGetUniformLocation(moonProgram, "uCameraPos")

        skyPosAttr = GLES20.glGetAttribLocation(skyProgram, "aPos")

        starPosAttr = GLES20.glGetAttribLocation(starProgram, "aPos")
        starSizeAttr = GLES20.glGetAttribLocation(starProgram, "aSize")
        starColorAttr = GLES20.glGetAttribLocation(starProgram, "aColor")
        starViewProj = GLES20.glGetUniformLocation(starProgram, "uViewProj")
        starTime = GLES20.glGetUniformLocation(starProgram, "uTime")

        ridgePosAttr = GLES20.glGetAttribLocation(ridgeProgram, "aPos")
        ridgeViewProj = GLES20.glGetUniformLocation(ridgeProgram, "uViewProj")
        ridgeModel = GLES20.glGetUniformLocation(ridgeProgram, "uModel")
        ridgeHeightBase = GLES20.glGetUniformLocation(ridgeProgram, "uHeightBase")
        ridgeHeightScale = GLES20.glGetUniformLocation(ridgeProgram, "uHeightScale")
        ridgeFogScale = GLES20.glGetUniformLocation(ridgeProgram, "uFogScale")
        ridgeColorLow = GLES20.glGetUniformLocation(ridgeProgram, "uColorLow")
        ridgeColorHigh = GLES20.glGetUniformLocation(ridgeProgram, "uColorHigh")
        ridgeFogColor = GLES20.glGetUniformLocation(ridgeProgram, "uFogColor")

        satPosAttr = GLES20.glGetAttribLocation(satProgram, "aPos")
        satNormalAttr = GLES20.glGetAttribLocation(satProgram, "aNormal")
        satViewProj = GLES20.glGetUniformLocation(satProgram, "uViewProj")
        satModel = GLES20.glGetUniformLocation(satProgram, "uModel")
        satLight = GLES20.glGetUniformLocation(satProgram, "uLightDir")
        satTint = GLES20.glGetUniformLocation(satProgram, "uTint")

        ringPosAttr = GLES20.glGetAttribLocation(ringProgram, "aPos")
        ringUvAttr = GLES20.glGetAttribLocation(ringProgram, "aUv")
        ringViewProj = GLES20.glGetUniformLocation(ringProgram, "uViewProj")
        ringModel = GLES20.glGetUniformLocation(ringProgram, "uModel")
        ringSampler = GLES20.glGetUniformLocation(ringProgram, "uRing")
    }

    private fun initGeometry() {
        skyBuffer = floatBuffer(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
        buildSphere(40, 80)
        buildStars(1600)
        buildRidges()
        buildWorldGeometry()
        buildSatellite()
        buildSaturnRing()
        buildGeometryBody()
    }

    private fun buildWorldGeometry() {
        val seg = SceneWorldLayout.RIDGE_SEGMENTS
        val floats = SceneWorldLayout.ridgeVertexFloats(seg)
        val far = FloatArray(floats)
        SceneWorldLayout.ridgeRing(
            SceneWorldLayout.RIDGE_FAR_RADIUS, SceneWorldLayout.RIDGE_FAR_AMP, 1.7f, seg, far,
        )
        worldFarRidgeBuffer = floatBuffer(far)
        worldFarRidgeCount = far.size / 3
        val near = FloatArray(floats)
        SceneWorldLayout.ridgeRing(
            SceneWorldLayout.RIDGE_NEAR_RADIUS, SceneWorldLayout.RIDGE_NEAR_AMP, 4.3f, seg, near,
        )
        worldNearRidgeBuffer = floatBuffer(near)
        worldNearRidgeCount = near.size / 3

        val stars = FloatArray(SceneWorldLayout.starVertexFloats(SceneWorldLayout.STAR_COUNT))
        SceneWorldLayout.starField(SceneWorldLayout.STAR_COUNT, SceneWorldLayout.STAR_SEED, stars)
        worldStarBuffer = floatBuffer(stars)

        val dome = FloatArray(SceneWorldLayout.domeVertexFloats(WORLD_DOME_LAT, WORLD_DOME_LON))
        SceneWorldLayout.domeVertices(WORLD_DOME_LAT, WORLD_DOME_LON, 1f, dome)
        worldDomeBuffer = floatBuffer(dome)
        val indices = ShortArray(SceneWorldLayout.domeIndexCount(WORLD_DOME_LAT, WORLD_DOME_LON))
        SceneWorldLayout.domeIndices(WORLD_DOME_LAT, WORLD_DOME_LON, indices)
        worldDomeIndexBuffer = directShortBuffer(indices.size).apply {
            put(indices)
            position(0)
        }
        worldDomeIndexCount = indices.size
    }

    private fun buildSphere(latSteps: Int, lonSteps: Int) {
        val vertexCount = (latSteps + 1) * (lonSteps + 1)
        val vertices = directFloatBuffer(vertexCount * 6)
        for (lat in 0..latSteps) {
            val phi = PI * lat / latSteps - PI / 2.0
            val cy = sin(phi).toFloat()
            val r = cos(phi).toFloat()
            for (lon in 0..lonSteps) {
                val theta = 2.0 * PI * lon / lonSteps
                val x = (r * cos(theta)).toFloat()
                val z = (r * sin(theta)).toFloat()
                vertices.put(x).put(cy).put(z).put(x).put(cy).put(z)
            }
        }
        vertices.position(0)
        sphereVertexBuffer = vertices

        val indices = directShortBuffer(latSteps * lonSteps * 6)
        for (lat in 0 until latSteps) {
            for (lon in 0 until lonSteps) {
                val a = (lat * (lonSteps + 1) + lon).toShort()
                val b = (a + lonSteps + 1).toShort()
                indices.put(a).put(b).put((a + 1).toShort())
                indices.put(b).put((b + 1).toShort()).put((a + 1).toShort())
            }
        }
        indices.position(0)
        sphereIndexBuffer = indices
        sphereIndexCount = indices.capacity()
    }

    private fun buildStars(count: Int) {
        val random = Random(0x5EEDL)
        val buffer = directFloatBuffer(count * 7)
        for (i in 0 until count) {
            val theta = random.nextDouble() * 2.0 * PI
            val z = random.nextDouble() * 2.0 - 1.0
            val rxy = sqrt(1.0 - z * z)
            val radius = 10.0 + random.nextDouble() * 10.0
            val x = (cos(theta) * rxy * radius).toFloat()
            val y = (z * radius).toFloat()
            val zz = (sin(theta) * rxy * radius).toFloat()
            val bright = random.nextFloat()
            val size = 1.0f + bright * bright * 3.6f
            val warm = random.nextFloat()
            val cr = if (warm > 0.82f) 1.0f else 0.72f + bright * 0.18f
            val cg = 0.78f + bright * 0.20f
            val cb = if (warm < 0.18f) 1.0f else 0.86f + bright * 0.12f
            buffer.put(x).put(y).put(zz).put(size).put(cr).put(cg).put(cb)
        }
        buffer.position(0)
        starBuffer = buffer
    }

    private fun buildRidges() {
        ridgeFarBuffer = buildRidgeBuffer(z = -3.2f, base = -1.75f, amp = 0.62f, phase = 1.7f, segments = 220)
        ridgeFarBuffer?.let { ridgeFarCount = it.capacity() / 3 }
        ridgeNearBuffer = buildRidgeBuffer(z = -1.45f, base = -2.25f, amp = 0.78f, phase = 4.3f, segments = 200)
        ridgeNearBuffer?.let { ridgeNearCount = it.capacity() / 3 }
    }

    private fun buildRidgeBuffer(z: Float, base: Float, amp: Float, phase: Float, segments: Int): FloatBuffer {
        val buffer = directFloatBuffer(segments * 2 * 3 * 3)
        for (i in 0 until segments) {
            val x0 = -14f + 28f * i / segments
            val x1 = -14f + 28f * (i + 1) / segments
            val h0 = ridgeHeight(x0, phase, amp, base)
            val h1 = ridgeHeight(x1, phase, amp, base)
            buffer.put(x0).put(-6f).put(z)
            buffer.put(x1).put(-6f).put(z)
            buffer.put(x0).put(h0).put(z)
            buffer.put(x1).put(-6f).put(z)
            buffer.put(x1).put(h1).put(z)
            buffer.put(x0).put(h0).put(z)
        }
        buffer.position(0)
        return buffer
    }

    private fun ridgeHeight(x: Float, phase: Float, amp: Float, base: Float): Float {
        val n = 0.55f * sin(x * 0.55f + phase) +
            0.28f * sin(x * 1.31f + phase * 1.7f) +
            0.17f * sin(x * 2.70f + phase * 0.6f)
        return base + amp * (n * 0.5f + 0.5f)
    }

    /** 卫星几何：主体、两块太阳能板、天线杆与长轴支撑杆，尺寸按网格包围盒比例。 */
    private fun buildSatellite() {
        val parts = floatArrayOf(
            0f, 0f, 0f, 0.8f, 0.8f, 3.5f,
            -2.1f, 0f, 0f, 1.4f, 0.05f, 2.8f,
            2.1f, 0f, 0f, 1.4f, 0.05f, 2.8f,
            0f, 2f, 4f, 0.06f, 1.4f, 0.06f,
            0f, 0f, 6.5f, 0.15f, 0.15f, 3f,
        )
        val boxCount = parts.size / 6
        val buffer = directFloatBuffer(boxCount * 36 * 6)
        var i = 0
        while (i < parts.size) {
            putBox(buffer, parts[i], parts[i + 1], parts[i + 2], parts[i + 3], parts[i + 4], parts[i + 5])
            i += 6
        }
        buffer.position(0)
        satelliteBuffer = buffer
        satelliteVertexCount = boxCount * 36
    }

    private fun putBox(b: FloatBuffer, cx: Float, cy: Float, cz: Float, hx: Float, hy: Float, hz: Float) {
        val x0 = cx - hx
        val x1 = cx + hx
        val y0 = cy - hy
        val y1 = cy + hy
        val z0 = cz - hz
        val z1 = cz + hz
        putQuad(b, floatArrayOf(x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0), 1f, 0f, 0f)
        putQuad(b, floatArrayOf(x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1), -1f, 0f, 0f)
        putQuad(b, floatArrayOf(x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1), 0f, 1f, 0f)
        putQuad(b, floatArrayOf(x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0), 0f, -1f, 0f)
        putQuad(b, floatArrayOf(x0, y0, z1, x0, y1, z1, x1, y1, z1, x1, y0, z1), 0f, 0f, 1f)
        putQuad(b, floatArrayOf(x1, y0, z0, x1, y1, z0, x0, y1, z0, x0, y0, z0), 0f, 0f, -1f)
    }

    private fun putQuad(b: FloatBuffer, corners: FloatArray, nx: Float, ny: Float, nz: Float) {
        putVertex(b, corners, 0, nx, ny, nz)
        putVertex(b, corners, 3, nx, ny, nz)
        putVertex(b, corners, 6, nx, ny, nz)
        putVertex(b, corners, 0, nx, ny, nz)
        putVertex(b, corners, 6, nx, ny, nz)
        putVertex(b, corners, 9, nx, ny, nz)
    }

    private fun putVertex(b: FloatBuffer, corners: FloatArray, offset: Int, nx: Float, ny: Float, nz: Float) {
        b.put(corners[offset]).put(corners[offset + 1]).put(corners[offset + 2]).put(nx).put(ny).put(nz)
    }

    /** 土星环网格：赤道面圆环，UV 横向即径向剖面（内缘 0 → 外缘 1）。 */
    private fun buildSaturnRing() {
        val segments = 128
        val buffer = directFloatBuffer(segments * 6 * RING_STRIDE_FLOATS)
        for (i in 0 until segments) {
            val t0 = 2.0 * PI * i / segments
            val t1 = 2.0 * PI * (i + 1) / segments
            val c0 = cos(t0).toFloat()
            val s0 = sin(t0).toFloat()
            val c1 = cos(t1).toFloat()
            val s1 = sin(t1).toFloat()
            putRingVertex(buffer, c0 * RING_INNER_R, s0 * RING_INNER_R, 0f)
            putRingVertex(buffer, c0 * RING_OUTER_R, s0 * RING_OUTER_R, 1f)
            putRingVertex(buffer, c1 * RING_OUTER_R, s1 * RING_OUTER_R, 1f)
            putRingVertex(buffer, c0 * RING_INNER_R, s0 * RING_INNER_R, 0f)
            putRingVertex(buffer, c1 * RING_OUTER_R, s1 * RING_OUTER_R, 1f)
            putRingVertex(buffer, c1 * RING_INNER_R, s1 * RING_INNER_R, 0f)
        }
        buffer.position(0)
        ringVertexBuffer = buffer
        ringVertexCount = segments * 6
    }

    private fun putRingVertex(b: FloatBuffer, x: Float, z: Float, u: Float) {
        b.put(x).put(0f).put(z).put(u).put(0.5f)
    }

    /** 几何场景网格：绕 Y 轴的主圆环 + 三颗漂浮立方体，金属着色由场景旋转带动。 */
    private fun buildGeometryBody() {
        val seg = 96
        val tube = 12
        val torusVertices = seg * tube * 6
        val boxes = floatArrayOf(
            -0.46f, 0.30f, 0.24f, 0.17f, 0.17f, 0.17f,
            0.55f, -0.20f, -0.28f, 0.13f, 0.13f, 0.13f,
            0.06f, 0.46f, 0.52f, 0.10f, 0.10f, 0.10f,
        )
        val boxCount = boxes.size / 6
        val buffer = directFloatBuffer((torusVertices + boxCount * 36) * 6)
        for (i in 0 until seg) {
            val u0 = 2.0 * PI * i / seg
            val u1 = 2.0 * PI * (i + 1) / seg
            for (j in 0 until tube) {
                val v0 = 2.0 * PI * j / tube
                val v1 = 2.0 * PI * (j + 1) / tube
                putTorusVertex(buffer, u0, v0)
                putTorusVertex(buffer, u1, v0)
                putTorusVertex(buffer, u1, v1)
                putTorusVertex(buffer, u0, v0)
                putTorusVertex(buffer, u1, v1)
                putTorusVertex(buffer, u0, v1)
            }
        }
        var at = 0
        while (at < boxes.size) {
            putBox(buffer, boxes[at], boxes[at + 1], boxes[at + 2], boxes[at + 3], boxes[at + 4], boxes[at + 5])
            at += 6
        }
        buffer.position(0)
        geometryBuffer = buffer
        geometryVertexCount = torusVertices + boxCount * 36
    }

    private fun putTorusVertex(b: FloatBuffer, u: Double, v: Double) {
        val cu = cos(u).toFloat()
        val su = sin(u).toFloat()
        val cv = cos(v).toFloat()
        val sv = sin(v).toFloat()
        val ring = 1f + GEOMETRY_TUBE * cv
        b.put(cu * ring).put(GEOMETRY_TUBE * sv).put(su * ring)
            .put(cu * cv).put(sv).put(su * cv)
    }

    private fun linkProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSrc)
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glLinkProgram(program)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetProgramInfoLog(program)
            Lg.e(TAG, "link failed: $log")
            throw IllegalStateException("link failed: $log")
        }
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        return program
    }

    private fun compileShader(type: Int, source: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] != GLES20.GL_TRUE) {
            val log = GLES20.glGetShaderInfoLog(shader)
            Lg.e(TAG, "compile failed type=$type: $log")
            GLES20.glDeleteShader(shader)
            throw IllegalStateException("compile failed: $log")
        }
        return shader
    }

    private fun floatBuffer(values: FloatArray): FloatBuffer {
        val buffer = ByteBuffer.allocateDirect(values.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
        buffer.put(values)
        buffer.position(0)
        return buffer
    }

    private fun directFloatBuffer(capacity: Int): FloatBuffer =
        ByteBuffer.allocateDirect(capacity * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()

    private fun directShortBuffer(capacity: Int): ShortBuffer =
        ByteBuffer.allocateDirect(capacity * 2).order(ByteOrder.nativeOrder()).asShortBuffer()

    companion object {
        private const val TAG = "lg-wallpaper"

        private const val PHOTO_VERTEX = """
            attribute vec2 aPos;
            varying vec2 vUv;
            void main() {
                vUv = aPos * vec2(0.5, -0.5);
                gl_Position = vec4(aPos, 0.0, 1.0);
            }
        """
        private const val PHOTO_FRAGMENT = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uLock, uHome;
            uniform vec2 uLockScale, uHomeScale;
            uniform float uHomeWeight;
            void main() {
                vec4 a = texture2D(uLock, vUv * uLockScale + 0.5);
                vec4 b = texture2D(uHome, vUv * uHomeScale + 0.5);
                gl_FragColor = mix(a, b, uHomeWeight);
            }
        """

        private const val ALBEDO_ASSET = "wallpaper/moon_albedo.webp"
        private const val NORMAL_ASSET = "wallpaper/moon_normal.webp"
        private const val EARTH_ASSET = "wallpaper/earth_day.webp"
        private const val MARS_ASSET = "wallpaper/mars_day.webp"
        private const val SATURN_ASSET = "wallpaper/saturn_day.webp"
        private const val SATURN_RING_ASSET = "wallpaper/saturn_ring.webp"

        private const val RING_INNER_R = 1.35f
        private const val RING_OUTER_R = 2.3f
        private const val RING_STRIDE_FLOATS = 5
        private const val GEOMETRY_TUBE = 0.1f

        private const val WORLD_DOME_LAT = 28
        private const val WORLD_DOME_LON = 56

        private const val CURVE_FOG_SCALE = 0.075f
        private const val WORLD_FOG_SCALE = 0.0042f
        private const val WORLD_FOG_R = 0.075f
        private const val WORLD_FOG_G = 0.105f
        private const val WORLD_FOG_B = 0.175f

        private const val SKY_VS = """
            attribute vec2 aPos;
            varying vec2 vPos;
            void main() {
                vPos = aPos;
                gl_Position = vec4(aPos, 0.999, 1.0);
            }
        """

        private const val SKY_FS = """
            precision mediump float;
            varying vec2 vPos;
            void main() {
                float h = vPos.y * 0.5 + 0.5;
                vec3 bottom = vec3(0.045, 0.075, 0.135);
                vec3 mid = vec3(0.020, 0.048, 0.105);
                vec3 top = vec3(0.006, 0.010, 0.030);
                vec3 col = mix(bottom, mid, smoothstep(0.0, 0.42, h));
                col = mix(col, top, smoothstep(0.42, 1.0, h));
                float glow = exp(-pow((h - 0.24) * 6.5, 2.0)) * 0.10;
                col += vec3(0.24, 0.34, 0.52) * glow;
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val STAR_VS = """
            attribute vec3 aPos;
            attribute float aSize;
            attribute vec3 aColor;
            uniform mat4 uViewProj;
            uniform float uTime;
            varying vec3 vColor;
            void main() {
                gl_Position = uViewProj * vec4(aPos, 1.0);
                gl_PointSize = aSize * (0.85 + 0.15 * sin(uTime * 1.9 + aPos.x * 3.7 + aPos.y * 1.9));
                vColor = aColor;
            }
        """

        private const val STAR_FS = """
            precision mediump float;
            varying vec3 vColor;
            void main() {
                vec2 d = gl_PointCoord - vec2(0.5);
                float a = smoothstep(0.5, 0.05, length(d));
                if (a <= 0.01) discard;
                gl_FragColor = vec4(vColor * a, a);
            }
        """

        private const val MOON_VS = """
            attribute vec3 aPos;
            attribute vec3 aNormal;
            uniform mat4 uViewProj;
            uniform mat4 uModel;
            varying vec3 vNormal;
            varying vec3 vLocal;
            varying vec3 vWorld;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vNormal = normalize(mat3(uModel) * aNormal);
                vLocal = aPos;
                vWorld = world.xyz;
                gl_Position = uViewProj * world;
            }
        """

        private const val MOON_FS = """
            precision highp float;
            varying vec3 vNormal;
            varying vec3 vLocal;
            varying vec3 vWorld;
            uniform vec3 uLightDir;
            uniform float uAmbient;
            uniform float uTime;
            uniform float uPxPerLocal;
            uniform float uCraterMix;
            uniform mat4 uModel;
            uniform sampler2D uMoonAlbedo;
            uniform sampler2D uMoonNormal;
            uniform float uHasTexture;
            uniform float uHasNormal;
            uniform float uHasNight;
            uniform sampler2D uNight;
            uniform vec3 uCameraPos;

            float hash(vec3 p) {
                p = fract(p * 0.3183099 + vec3(0.11, 0.23, 0.37));
                p *= 17.0;
                return fract(p.x * p.y * p.z * (p.x + p.y + p.z));
            }

            float noise(vec3 p) {
                vec3 i = floor(p);
                vec3 f = fract(p);
                f = f * f * (3.0 - 2.0 * f);
                float n000 = hash(i + vec3(0.0, 0.0, 0.0));
                float n100 = hash(i + vec3(1.0, 0.0, 0.0));
                float n010 = hash(i + vec3(0.0, 1.0, 0.0));
                float n110 = hash(i + vec3(1.0, 1.0, 0.0));
                float n001 = hash(i + vec3(0.0, 0.0, 1.0));
                float n101 = hash(i + vec3(1.0, 0.0, 1.0));
                float n011 = hash(i + vec3(0.0, 1.0, 1.0));
                float n111 = hash(i + vec3(1.0, 1.0, 1.0));
                float nx00 = mix(n000, n100, f.x);
                float nx10 = mix(n010, n110, f.x);
                float nx01 = mix(n001, n101, f.x);
                float nx11 = mix(n011, n111, f.x);
                float nxy0 = mix(nx00, nx10, f.y);
                float nxy1 = mix(nx01, nx11, f.y);
                return mix(nxy0, nxy1, f.z);
            }

            float fbm(vec3 p) {
                float v = 0.0;
                float a = 0.5;
                for (int i = 0; i < 4; i++) {
                    v += a * noise(p);
                    p *= 2.03;
                    a *= 0.5;
                }
                return v;
            }

            float fbm2(vec3 p) {
                return 0.65 * noise(p) + 0.35 * noise(p * 2.03);
            }

            float craterLayer(vec3 p, float cell, float rmin, float rmax, float depth, float seed, float density, inout vec3 grad) {
                float h = 0.0;
                vec3 base = floor(p / cell);
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        for (int k = -1; k <= 1; k++) {
                            vec3 ci = base + vec3(float(i), float(j), float(k));
                            vec3 dv = p - (ci + vec3(0.5)) * cell;
                            float lim = rmax * 1.8 + 0.62 * cell;
                            if (dot(dv, dv) > lim * lim) continue;
                            float s = hash(ci + vec3(seed));
                            if (fract(s * 23.1) > density) continue;
                            vec3 c = (ci + vec3(0.15) + 0.7 * vec3(fract(s * 7.31), fract(s * 13.7), fract(s * 19.3))) * cell;
                            float r = mix(rmin, rmax, fract(s * 11.7));
                            float d = depth * mix(0.45, 1.0, fract(s * 17.9));
                            vec3 v = p - c;
                            float d2 = dot(v, v);
                            if (d2 > r * r * 3.24) continue;
                            float dist = sqrt(d2) + 1e-6;
                            float q = dist / r;
                            if (q < 1.0) {
                                h -= (1.0 - q * q) * d;
                                grad += (2.0 * d / (r * r)) * v;
                            }
                            float rim = d * 0.55 * exp(-pow((q - 1.03) / 0.32, 2.0));
                            h += rim;
                            grad += (rim * (-2.0 * (q - 1.03) / 0.1024) / (r * dist)) * v;
                        }
                    }
                }
                return h;
            }

            void main() {
                if (uHasTexture > 0.5) {
                    vec3 p = normalize(vNormal);
                    float u = atan(p.z, p.x) / (2.0 * 3.14159265359) + 0.5;
                    float v = asin(clamp(p.y, -1.0, 1.0)) / 3.14159265359 + 0.5;
                    vec2 uv = vec2(u, 1.0 - v);
                    vec3 albedo = texture2D(uMoonAlbedo, uv).rgb;
                    vec3 n = p;
                    if (uHasNormal > 0.5) {
                        vec3 t = normalize(vec3(-p.z, 0.0, p.x) + vec3(1e-6));
                        vec3 bt = -cross(p, t);
                        vec3 nt = texture2D(uMoonNormal, uv).xyz * 2.0 - 1.0;
                        n = normalize(t * nt.x + bt * nt.y + p * nt.z);
                    }
                    vec3 nw = normalize(mat3(uModel) * n);
                    float ndl = max(dot(nw, normalize(uLightDir)), 0.0);
                    vec3 col = albedo * (uAmbient + (1.0 - uAmbient) * ndl);
                    if (uHasNight > 0.5) {
                        float night = 1.0 - smoothstep(-0.12, 0.18, dot(nw, normalize(uLightDir)));
                        col += texture2D(uNight, uv).rgb * (night * 0.62);
                    }
                    vec3 viewDir = normalize(uCameraPos - vWorld);
                    float rim = pow(1.0 - max(dot(nw, viewDir), 0.0), 3.0) * 0.04;
                    col += vec3(0.55, 0.62, 0.78) * rim * ndl;
                    gl_FragColor = vec4(col, 1.0);
                    return;
                }
                vec3 p = normalize(vLocal);
                float m1 = smoothstep(0.44, 0.62, fbm2(p * 1.35 + vec3(3.1, 0.7, 1.4)));
                float m2 = smoothstep(0.40, 0.60, fbm2(p * 3.6 + vec3(11.7, 5.3, 8.9)));
                float maria = min(1.0, m1 * 0.75 + m2 * 0.45);
                vec3 grad = vec3(0.0);
                float h = 0.0;
                if (uCraterMix > 0.5) {
                    h += craterLayer(p, 0.300, 0.055, 0.105, 0.0200, 7.0, 0.45, grad);
                    h += craterLayer(p, 0.085, 0.014, 0.032, 0.0065, 23.0, 0.65, grad);
                    float cmask = (1.0 - 0.6 * maria) * uCraterMix;
                    h *= cmask;
                    grad *= cmask;
                }
                vec3 n0 = normalize(vNormal);
                vec3 nl = normalize(p - 3.0 * (grad - dot(grad, p) * p));
                vec3 n = normalize(mat3(uModel) * nl);
                vec3 l = normalize(uLightDir);
                float ndl = max(dot(n, l), 0.0);

                float fine = fbm(p * 15.0);
                float mid = fbm2(p * 6.5 + vec3(21.3, 9.1, 4.7));
                vec3 albedo = mix(vec3(0.40, 0.39, 0.37), vec3(0.78, 0.76, 0.71), fine);
                albedo *= 0.88 + 0.26 * mid;
                albedo *= mix(1.0, 0.44, maria * 0.95);
                albedo *= mix(0.74, 1.08, smoothstep(0.30, 0.72, fbm2(p * 5.5)));
                albedo *= 1.0 + 0.11 * (h / 0.006);

                vec3 col = albedo * (uAmbient + (1.0 - uAmbient) * ndl);
                col += vec3(0.05, 0.07, 0.11) * (1.0 - ndl) * 0.8;
                col += vec3(0.20, 0.24, 0.32) * pow(1.0 - max(dot(n0, vec3(0.0, 0.0, 1.0)), 0.0), 2.2) * 0.22;
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val RIDGE_VS = """
            attribute vec3 aPos;
            uniform mat4 uViewProj;
            uniform mat4 uModel;
            varying float vHeight;
            varying float vDepth;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vHeight = world.y;
                vec4 clip = uViewProj * world;
                vDepth = clip.w;
                gl_Position = clip;
            }
        """

        private const val RIDGE_FS = """
            precision mediump float;
            varying float vHeight;
            varying float vDepth;
            uniform float uHeightBase;
            uniform float uHeightScale;
            uniform float uFogScale;
            uniform vec3 uColorLow;
            uniform vec3 uColorHigh;
            uniform vec3 uFogColor;
            void main() {
                float h = clamp((vHeight - uHeightBase) * uHeightScale, 0.0, 1.0);
                vec3 col = mix(uColorLow, uColorHigh, h * h);
                float fog = clamp(1.0 - exp(-vDepth * uFogScale), 0.0, 0.72);
                col = mix(col, uFogColor, fog);
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val SAT_VS = """
            attribute vec3 aPos;
            attribute vec3 aNormal;
            uniform mat4 uViewProj;
            uniform mat4 uModel;
            varying vec3 vNormal;
            void main() {
                vec4 world = uModel * vec4(aPos, 1.0);
                vNormal = normalize(mat3(uModel) * aNormal);
                gl_Position = uViewProj * world;
            }
        """

        private const val SAT_FS = """
            precision mediump float;
            varying vec3 vNormal;
            uniform vec3 uLightDir;
            uniform vec3 uTint;
            void main() {
                vec3 n = normalize(vNormal);
                vec3 l = normalize(uLightDir);
                float ndl = max(dot(n, l), 0.0);
                vec3 base = uTint;
                vec3 col = base * (0.12 + 0.88 * ndl);
                float rim = pow(1.0 - max(dot(n, vec3(0.0, 0.0, 1.0)), 0.0), 2.0);
                col += vec3(0.45, 0.55, 0.70) * rim * 0.30;
                gl_FragColor = vec4(col, 1.0);
            }
        """

        private const val RING_VS = """
            attribute vec3 aPos;
            attribute vec2 aUv;
            uniform mat4 uViewProj;
            uniform mat4 uModel;
            varying vec2 vUv;
            void main() {
                vUv = aUv;
                gl_Position = uViewProj * (uModel * vec4(aPos, 1.0));
            }
        """

        private const val RING_FS = """
            precision mediump float;
            varying vec2 vUv;
            uniform sampler2D uRing;
            void main() {
                vec4 tex = texture2D(uRing, vUv);
                if (tex.a < 0.02) discard;
                gl_FragColor = vec4(tex.rgb * 0.92, tex.a * 0.92);
            }
        """
    }
}

/** 曲线模式的月球光照方向：相机在 +Z 侧朝 -Z 看。 */
private val CURVE_MOON_LIGHT = floatArrayOf(-0.55f, 0.42f, 0.72f)

/** 曲线模式的月球暗面环境光，保持原观感。 */
private const val CURVE_MOON_AMBIENT = 0.055f

/** 场景模式的月球暗面环境光：三态特写需要暗面也能看清月面细节。 */
private const val SCENE_MOON_AMBIENT = 0.22f

/** 卫星固定光照方向（朝光源）：由厂商卫星材质光照欧拉角反推后取反。 */
private val SAT_LIGHT = floatArrayOf(-0.7255f, 0.6561f, 0.208f)

/** 卫星金属底色（着色器统一色由 uTint 传入）。 */
private val SAT_TINT = floatArrayOf(0.55f, 0.57f, 0.62f)

/** 几何场景金属底色：暖铜色，与雪山/月球区分。 */
private val GEOMETRY_TINT = floatArrayOf(0.70f, 0.64f, 0.50f)

/** 土星环倾角：环面绕 X 轴张开，让镜头看到环的椭圆轮廓。 */
private const val SATURN_RING_TILT_DEG = 26.7f

/** 离体取景最大推远倍数：防止极端机位把主体推到远面之外。 */
private const val BODY_FIT_MAX_SCALE = 60f

/** 离体取景时主体中心允许偏离画面中心的 NDC 上限：保证整个主体留在画面内。 */
private const val BODY_FIT_CENTER_NDC = 0.5f

/** 几何场景的固定倾角：圆环躺平时正对镜头只剩一条线，需抬起看清环形。 */
private const val GEOMETRY_TILT_X_DEG = 24f

/** 几何场景自转角速度（度/秒），让静止态也有缓慢变化。 */
private const val GEOMETRY_SPIN_DEG_PER_SEC = 10f
