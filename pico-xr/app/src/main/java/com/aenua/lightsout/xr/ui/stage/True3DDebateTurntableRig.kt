package com.aenua.lightsout.xr.ui.stage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.aenua.lightsout.xr.model.DebateRunSnap
import com.aenua.lightsout.xr.model.NearStageState
import com.aenua.lightsout.xr.model.VersionMeta
import com.aenua.lightsout.xr.model.WeekPredictionGroup
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.hand.HandJoint
import com.pico.spatial.tracking.hand.HandPose
import com.pico.spatial.tracking.hand.HandTrackingData
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * True 3D ECS Near-Chest Debate Turntable, Extruded Mechanical `+` Plunger & Multi-Version Vinyl Record Crate:
 * - Built 100% with real 3D `ModelEntity` geometry (`6.5 mm` thick beveled PBR slabs, `2.4 cm` protruding cylindrical
 *   metallic `+` piston, open-top 4-wall 3D Vinyl Crate boxes, emerging grooved 3D Vinyl Discs, and a spinning
 *   horizontal 3D Turntable Platter lit by dual directional key/rim lights + `StageStyle.Mixed` room IBL).
 * - Driven at locked 90 FPS inside `SceneEvents.Update` with 1€ speed-adaptive bare-hand joint filtering:
 *   1) Unplugged Cover-Flow Fanning: bare-hand left/right wave fans 3D thick cards along a real 3D Z-recessed arc.
 *   2) Extruded 3D `+` Plunger: physical 3D piston protruding `+2.4 cm` along `+Z` depresses 1:1 with the index finger.
 *   3) 3D Vinyl Crate Riffle & Lift: reaching into a multi-version week crate folds front 3D cards `+42°` forward
 *      around their bottom 3D hinges to expose back versions; pinching/lifting pulls the 3D card & grooved vinyl
 *      record upward in 3D space to open the in-Stage Editorial Report Dossier.
 */
internal class True3DDebateTurntableRig {

    companion object {
        // Ergonomic Near-Chest Placement relative to HMD eyes (below main FOV, effortless bent-elbow reach, full 3D deck visible in lower natural gaze)
        private const val DECK_FORWARD_FROM_EYE_M = 0.39f
        private const val DECK_BELOW_EYE_M = 0.112f
        private const val DECK_TILT_UP_PITCH_DEG = -18f

        // Physical 3D Thick Card Slab Dimensions (meters)
        private const val CARD_W = 0.124f
        private const val CARD_H = 0.158f
        private const val CARD_THICKNESS = 0.0065f
        private const val CARD_CORNER_R = 0.0085f

        // 3D Extruded Mechanical `+` Plunger Geometry (meters, local to Launch Card)
        private const val PLUNGER_LOCAL_Y = 0.012f
        private const val PLUNGER_BARREL_LEN = 0.024f
        private const val PLUNGER_RADIUS = 0.0215f
        private const val PLUNGER_REST_CENTER_Z = 0.0155f     // front cap sits at +2.78 cm proud of card center!
        private const val PLUNGER_BOTTOM_CENTER_Z = -0.0060f  // front cap sits flush inside collar at 100% stroke!
        private const val PLUNGER_CAP_REST_Z = 0.028f
        private const val PLUNGER_TRAVEL_M = 0.022f

        // 3D Multi-Version Vinyl Crate Geometry (meters, local to Crate Slot)
        private const val CRATE_CARD_STEP_Z = 0.027f
        private const val CRATE_CARD_STEP_Y = 0.0115f
        private const val CRATE_FRONT_BASE_Z = 0.024f
        private const val CRATE_HINGE_BASE_Y = -0.079f
        private const val CRATE_FOLD_FORWARD_DEG = 41f
        private const val CRATE_LIFT_TRIGGER_M = 0.062f
        private const val CRATE_LIFT_MAX_M = 0.102f
    }

    sealed class HitTarget {
        data object Plunger : HitTarget()
        data object CycleFocusTag : HitTarget()
        data object PagePrev : HitTarget()
        data object PageNext : HitTarget()
        data class CardSleeve(val slotIndex: Int, val versionRank: Int) : HitTarget()
    }

    private sealed class DeckSlotSpec(val key: String) {
        data class Launch(
            val symbol: String,
            val stockName: String,
            val focusTag: String,
            val isRunning: Boolean,
        ) : DeckSlotSpec("launch:$symbol")

        data class Running(
            val symbol: String,
            val stockName: String,
            val run: DebateRunSnap,
        ) : DeckSlotSpec("run:${run.id}:$symbol")

        data class Failed(
            val symbol: String,
            val stockName: String,
            val run: DebateRunSnap,
        ) : DeckSlotSpec("fail:${run.id}:$symbol")

        data class WeekCrate(
            val symbol: String,
            val stockName: String,
            val group: WeekPredictionGroup,
        ) : DeckSlotSpec("week:$symbol:${group.weekLabel}:${group.versions.map { it.id }.joinToString(",")}")
    }

    private class Sleeve3DNode(
        val versionId: Int,
        val rank: Int,
        val hingeEntity: Entity,
        val liftEntity: Entity,
        val cardBodyEntity: ModelEntity,
        val frontFaceMat: UnlitMaterial,
        val vinylDiscEntity: Entity,
        var currentFoldDeg: Float = 0f,
        var currentLiftM: Float = 0f,
        var currentVinylPeekM: Float = 0f,
        var currentArtworkKey: String = "",
    )

    private class Plunger3DNode(
        val collarEntity: ModelEntity,
        val plungerRoot: Entity,
        val barrelMat: PhysicallyBasedMaterial,
    )

    private class Slot3DNode(
        val slotIndex: Int,
        val structKey: String,
        val slotRoot: Entity,
        val isCrate: Boolean,
        val sleeves: List<Sleeve3DNode>,
        val plunger: Plunger3DNode? = null,
        var selectedRank: Int = 0,
    )

    // 1€ Hand Filters (Left & Right Palm + Index Tip)
    private class Euro1D(private val minCutoff: Float = 1.6f, private val beta: Float = 15f) {
        private var init = false
        private var xPrev = 0f
        private var dxPrev = 0f

        private fun alpha(cutoff: Float, dt: Float): Float {
            val tau = 1f / (2f * PI.toFloat() * cutoff.coerceAtLeast(0.05f))
            return 1f / (1f + tau / dt.coerceAtLeast(0.001f))
        }

        fun reset() {
            init = false
            dxPrev = 0f
        }

        fun filter(x: Float, dt: Float): Float {
            if (!init) {
                init = true
                xPrev = x
                dxPrev = 0f
                return x
            }
            val dx = (x - xPrev) / dt.coerceAtLeast(0.004f)
            val aD = alpha(1.0f, dt)
            val edx = aD * dx + (1f - aD) * dxPrev
            dxPrev = edx
            val aX = alpha(minCutoff + beta * abs(edx), dt)
            val hat = aX * x + (1f - aX) * xPrev
            xPrev = hat
            return hat
        }

        val vel: Float get() = dxPrev
    }

    private class Euro3D {
        private val fx = Euro1D()
        private val fy = Euro1D()
        private val fz = Euro1D()
        private var initialized = false

        fun reset() {
            fx.reset(); fy.reset(); fz.reset()
            initialized = false
        }

        fun step(v: Vector3, dt: Float): Vector3 {
            initialized = true
            return Vector3(fx.filter(v.x, dt), fy.filter(v.y, dt), fz.filter(v.z, dt))
        }

        fun velocity(): Vector3 = if (initialized) Vector3(fx.vel, fy.vel, fz.vel) else Vector3.ZERO
    }

    private val leftPalmFilter = Euro3D()
    private val rightPalmFilter = Euro3D()
    private val leftIndexFilter = Euro3D()
    private val rightIndexFilter = Euro3D()

    // Root Scene Entities
    var deckRigRoot: Entity? = null
        private set
    private var spinningPlatterRoot: Entity? = null
    private var carouselTrackRoot: Entity? = null
    private var leftPaddleEntity: Entity? = null
    private var rightPaddleEntity: Entity? = null

    // Shared 3D Meshes & Static Materials
    private var cardBodyMesh: MeshResource? = null
    private var cardFaceMesh: MeshResource? = null
    private var vinylDiscMesh: MeshResource? = null
    private var vinylLabelMesh: MeshResource? = null
    private var plungerBarrelMesh: MeshResource? = null
    private var plungerCollarMesh: MeshResource? = null
    private var plungerCapMesh: MeshResource? = null
    private var crateBottomMesh: MeshResource? = null
    private var crateBackMesh: MeshResource? = null
    private var crateSideMesh: MeshResource? = null
    private var crateFrontLipMesh: MeshResource? = null
    private var crateFrontPlateMesh: MeshResource? = null

    private var matCardBackUnlit: UnlitMaterial? = null
    private var matPlungerCapUnlit: UnlitMaterial? = null
    private var matCrateWoodMetal: PhysicallyBasedMaterial? = null
    private var matCrateTrimBronze: PhysicallyBasedMaterial? = null
    private var matVinylObsidian: PhysicallyBasedMaterial? = null
    private var matCollarTitanium: PhysicallyBasedMaterial? = null

    private val staticTextures = ArrayList<TextureResource>()
    private val dynamicTextureCache = LinkedHashMap<String, TextureResource>(48, 0.75f, true)
    private val hitRegistry = HashMap<Long, HitTarget>()
    private val slotNodes = ArrayList<Slot3DNode>()
    private var currentSpecs: List<DeckSlotSpec> = emptyList()
    private var lastStructuralSig: String = ""

    // Focus Presets on Launch Card
    private val focusPresets = listOf("", "业绩催化", "主力资金", "解禁排雷", "技术突破")
    private var focusPresetIdx = 0

    // Live 90Hz Carousel & Gesture Physics State
    private var deckInitializedToHmd = false
    private var lastRecenterNonce = -1
    private var deckPosScene = Vector3(0f, 1.05f, -0.37f)
    private var deckYawDeg = 0f
    private var deckQuatScene = EulerAngles(DECK_TILT_UP_PITCH_DEG, 0f, 0f).toQuat()

    private var smoothPageIndex = 0f
    private var targetPageFloat = 0f
    private var platterSpinDeg = 0f
    private var lastFanStrokeMs = 0L
    private var lastFanDirSign = 0f
    private var lastStickStepMs = 0L

    // Plunger 90Hz State
    private var plungerPressProgress = 0f
    private var plungerSyntheticAnim = 0f
    private var plungerLatched = false

    // Crate Riffle & Lift 90Hz State
    private var liftGrabActive = false
    private var liftGrabSlotIdx = -1
    private var liftGrabRank = 0
    private var liftStartYInSlot = 0f
    private var liftTriggeredLatch = false
    private var syntheticLiftAnim = 0f
    private var syntheticLiftSlotIdx = -1
    private var syntheticLiftRank = 0
    private var pendingSyntheticPredId: Int? = null
    private var pendingSyntheticLiveRun: Boolean = false

    // Callbacks wired from ImmersiveDebateStageScreen
    var onStartDebate: ((String) -> Unit)? = null
    var onOpenPredictionReport: ((Int) -> Unit)? = null
    var onOpenLiveRunPopup: ((Int?) -> Unit)? = null

    fun initScene(sceneRoot: Entity) {
        if (deckRigRoot != null) return

        val rig = Entity()
        rig.components[TransformComponent::class.java]?.apply {
            setPosition(deckPosScene)
            setQuaternion(deckQuatScene)
        }
        sceneRoot.addChild(rig)
        deckRigRoot = rig

        // 1. Dual 3D Studio Directional Lights (Key + Rim) so 6.5mm PBR bevels, crate walls & plunger gleam in 3D!
        val keyLight = Entity()
        keyLight.components[TransformComponent::class.java]?.setQuaternion(
            EulerAngles(-44f, 26f, 0f).toQuat()
        )
        keyLight.components.set(DirectionalLightComponent(Color4(1.0f, 0.98f, 0.94f, 1.0f), 1150f))
        rig.addChild(keyLight)

        val rimLight = Entity()
        rimLight.components[TransformComponent::class.java]?.setQuaternion(
            EulerAngles(-18f, -52f, 0f).toQuat()
        )
        rimLight.components.set(DirectionalLightComponent(Color4(0.52f, 0.74f, 1.0f, 1.0f), 460f))
        rig.addChild(rimLight)

        // 2. Shared Procedural 3D Meshes
        cardBodyMesh = MeshResource.createBox(Vector3(CARD_W, CARD_H, CARD_THICKNESS), CARD_CORNER_R)
        cardFaceMesh = MeshResource.createPlane(CARD_W - 0.004f, CARD_H - 0.004f, CARD_CORNER_R - 0.0015f)
        vinylDiscMesh = MeshResource.createCylinder(0.0024f, 0.054f)
        vinylLabelMesh = MeshResource.createPlane(0.042f, 0.042f, 0.021f)
        plungerBarrelMesh = MeshResource.createCylinder(PLUNGER_BARREL_LEN, PLUNGER_RADIUS)
        plungerCollarMesh = MeshResource.createCylinder(0.007f, PLUNGER_RADIUS + 0.0055f)
        plungerCapMesh = MeshResource.createPlane(PLUNGER_RADIUS * 1.82f, PLUNGER_RADIUS * 1.82f, PLUNGER_RADIUS * 0.91f)

        crateBottomMesh = MeshResource.createBox(Vector3(0.146f, 0.006f, 0.110f), 0.0025f)
        crateBackMesh = MeshResource.createBox(Vector3(0.146f, 0.096f, 0.006f), 0.0025f)
        crateSideMesh = MeshResource.createBox(Vector3(0.006f, 0.068f, 0.110f), 0.0025f)
        crateFrontLipMesh = MeshResource.createBox(Vector3(0.146f, 0.025f, 0.0055f), 0.0025f)
        crateFrontPlateMesh = MeshResource.createPlane(0.136f, 0.020f, 0.003f)

        // 3. Shared PBR & Unlit Materials
        val backTex = TextureResource.create(paintCardBackBitmap())
        staticTextures += backTex
        matCardBackUnlit = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColorTexture(backTex)
        }

        val capTex = TextureResource.create(paintPlungerCapBitmap())
        staticTextures += capTex
        matPlungerCapUnlit = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColorTexture(capTex)
        }

        matCrateWoodMetal = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.13f, 0.14f, 0.17f, 1f))
            setMetallic(0.68f)
            setRoughness(0.32f)
        }
        matCrateTrimBronze = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.34f, 0.27f, 0.20f, 1f))
            setMetallic(0.76f)
            setRoughness(0.26f)
        }
        matVinylObsidian = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.05f, 0.055f, 0.07f, 1f))
            setMetallic(0.45f)
            setRoughness(0.14f)
        }
        matCollarTitanium = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.22f, 0.25f, 0.31f, 1f))
            setMetallic(0.85f)
            setRoughness(0.24f)
        }

        // 4. 3D Vinyl Turntable Platter Base (`y = -0.094f` underneath the floating 3D cards/crates)
        val turntableBase = Entity()
        turntableBase.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.094f, -0.012f))
        rig.addChild(turntableBase)

        val plinthMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.12f, 0.13f, 0.16f, 1f))
            setMetallic(0.78f)
            setRoughness(0.28f)
        }
        val outerRimMesh = MeshResource.createCylinder(0.010f, 0.198f)
        val outerRimEnt = ModelEntity(outerRimMesh, plinthMat)
        turntableBase.addChild(outerRimEnt)

        val spinRoot = Entity()
        spinRoot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.003f, 0f))
        turntableBase.addChild(spinRoot)
        spinningPlatterRoot = spinRoot

        val platterDiscMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.07f, 0.08f, 0.10f, 1f))
            setMetallic(0.62f)
            setRoughness(0.18f)
        }
        val platterCyl = ModelEntity(MeshResource.createCylinder(0.009f, 0.182f), platterDiscMat)
        spinRoot.addChild(platterCyl)

        val platterTopTex = TextureResource.create(paintTurntablePlatterBitmap())
        staticTextures += platterTopTex
        val platterTopMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColorTexture(platterTopTex)
        }
        val platterTopDecal = ModelEntity(MeshResource.createPlane(0.354f, 0.354f, 0.177f), platterTopMat)
        platterTopDecal.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 0.0052f, 0f))
            setQuaternion(EulerAngles(-90f, 0f, 0f).toQuat())
        }
        spinRoot.addChild(platterTopDecal)

        val spindleMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.72f, 0.78f, 0.88f, 1f))
            setMetallic(0.92f)
            setRoughness(0.16f)
        }
        val spindleEnt = ModelEntity(MeshResource.createCylinder(0.022f, 0.006f), spindleMat)
        spindleEnt.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.011f, 0f))
        spinRoot.addChild(spindleEnt)

        // Left & Right 3D Metallic Page Paddles on Turntable Rim (for controller ray / quick tap paging)
        leftPaddleEntity = buildNavPaddle(isLeft = true).also {
            turntableBase.addChild(it)
            registerHitTree(it, HitTarget.PagePrev)
        }
        rightPaddleEntity = buildNavPaddle(isLeft = false).also {
            turntableBase.addChild(it)
            registerHitTree(it, HitTarget.PageNext)
        }

        // 5. Cover-Flow Track Root
        val track = Entity()
        rig.addChild(track)
        carouselTrackRoot = track
    }

    private fun buildNavPaddle(isLeft: Boolean): Entity {
        val root = Entity()
        val xPos = if (isLeft) -0.215f else 0.215f
        root.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(xPos, 0.042f, 0.032f))
            setQuaternion(EulerAngles(0f, if (isLeft) 18f else -18f, 0f).toQuat())
        }
        val bodyMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(Color4(0.18f, 0.21f, 0.28f, 1f))
            setMetallic(0.75f)
            setRoughness(0.25f)
        }
        val body = ModelEntity(MeshResource.createBox(Vector3(0.034f, 0.056f, 0.008f), 0.006f), bodyMat)
        root.addChild(body)

        val tex = TextureResource.create(paintNavPaddleBitmap(if (isLeft) "‹" else "›"))
        staticTextures += tex
        val capMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColorTexture(tex)
        }
        val cap = ModelEntity(MeshResource.createPlane(0.030f, 0.052f, 0.005f), capMat)
        cap.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.0044f))
        root.addChild(cap)

        attachInteractiveBox(root, Vector3(0.046f, 0.068f, 0.022f))
        return root
    }

    private fun attachInteractiveBox(entity: Entity, size: Vector3) {
        entity.components.set(
            CollisionComponent(
                collisionShape = listOf(ShapeResource.createBox(size)),
                physicsMaterial = PhysicsMaterialResource(),
            )
        )
        entity.components.set(InteractableComponent())
        entity.components.set(HoverEffectComponent())
    }

    private fun registerHitTree(root: Entity, target: HitTarget) {
        hitRegistry[root.id] = target
    }

    fun resolveHitTarget(hitEntity: Entity?): HitTarget? {
        var cur = hitEntity
        while (cur != null) {
            hitRegistry[cur.id]?.let { return it }
            cur = cur.getParent()
        }
        return null
    }

    fun handleTap(hitEntity: Entity?): Boolean {
        val target = resolveHitTarget(hitEntity) ?: return false
        when (target) {
            HitTarget.Plunger -> {
                plungerSyntheticAnim = 1f
                onStartDebate?.invoke(focusPresets[focusPresetIdx])
            }
            HitTarget.CycleFocusTag -> {
                focusPresetIdx = (focusPresetIdx + 1) % focusPresets.size
                refreshSlotTexturesInPlace()
            }
            HitTarget.PagePrev -> {
                stepPage(-1)
            }
            HitTarget.PageNext -> {
                stepPage(+1)
            }
            is HitTarget.CardSleeve -> {
                val activeIdx = targetPageFloat.roundToInt().coerceIn(0, (slotNodes.size - 1).coerceAtLeast(0))
                if (target.slotIndex != activeIdx) {
                    targetPageFloat = target.slotIndex.toFloat()
                } else {
                    val node = slotNodes.getOrNull(target.slotIndex) ?: return true
                    val spec = currentSpecs.getOrNull(target.slotIndex) ?: return true
                    if (node.isCrate && target.versionRank != node.selectedRank) {
                        node.selectedRank = target.versionRank.coerceIn(0, node.sleeves.lastIndex)
                    } else {
                        when (spec) {
                            is DeckSlotSpec.Launch -> {
                                focusPresetIdx = (focusPresetIdx + 1) % focusPresets.size
                                refreshSlotTexturesInPlace()
                            }
                            is DeckSlotSpec.Running -> {
                                triggerSyntheticSleeveLift(target.slotIndex, 0, predId = null, liveRun = true)
                            }
                            is DeckSlotSpec.Failed -> {
                                triggerSyntheticSleeveLift(target.slotIndex, 0, predId = null, liveRun = true)
                            }
                            is DeckSlotSpec.WeekCrate -> {
                                val ver = spec.group.versions.getOrNull(node.selectedRank)
                                    ?: spec.group.versions.firstOrNull()
                                if (ver != null) {
                                    triggerSyntheticSleeveLift(target.slotIndex, node.selectedRank, predId = ver.id, liveRun = false)
                                }
                            }
                        }
                    }
                }
            }
        }
        return true
    }

    private fun triggerSyntheticSleeveLift(slotIdx: Int, rank: Int, predId: Int?, liveRun: Boolean) {
        syntheticLiftSlotIdx = slotIdx
        syntheticLiftRank = rank
        syntheticLiftAnim = 0.01f
        pendingSyntheticPredId = predId
        pendingSyntheticLiveRun = liveRun
    }

    fun stepPage(delta: Int) {
        if (slotNodes.isEmpty()) return
        val base = targetPageFloat.roundToInt()
        targetPageFloat = (base + delta).coerceIn(0, slotNodes.lastIndex).toFloat()
    }

    /**
     * Synchronizes the 3D Cover-Flow slots & multi-version Vinyl Crates from `WorkbenchStore` state.
     * Rebuilds 3D entities ONLY when the structural slot/crate topology changes; updates dynamic textures in-place otherwise.
     */
    fun syncData(
        focusSymbol: String,
        focusStockName: String,
        nearStage: NearStageState?,
        activeRun: DebateRunSnap?,
    ) {
        val track = carouselTrackRoot ?: return
        val specs = ArrayList<DeckSlotSpec>(8)
        val isRunning = activeRun?.status == "RUNNING"
        specs += DeckSlotSpec.Launch(
            symbol = focusSymbol,
            stockName = focusStockName,
            focusTag = focusPresets[focusPresetIdx],
            isRunning = isRunning,
        )
        if (activeRun != null) {
            if (activeRun.status == "RUNNING") {
                specs += DeckSlotSpec.Running(focusSymbol, focusStockName, activeRun)
            } else if (activeRun.status == "FAILED") {
                specs += DeckSlotSpec.Failed(focusSymbol, focusStockName, activeRun)
            }
        }
        nearStage?.failedRuns.orEmpty()
            .filterNot { activeRun != null && activeRun.id == it.id }
            .take(1)
            .forEach { fr ->
                specs += DeckSlotSpec.Failed(focusSymbol, focusStockName, fr)
            }

        val groups = when {
            nearStage != null && nearStage.weekGroups.isNotEmpty() -> nearStage.weekGroups
            nearStage != null && nearStage.versions.isNotEmpty() -> {
                nearStage.versions
                    .groupBy { it.weekLabel.ifBlank { "本周推演" } }
                    .map { (wk, list) -> WeekPredictionGroup(wk, list.sortedByDescending { it.version }) }
            }
            else -> emptyList()
        }
        groups.forEach { grp ->
            if (grp.versions.isNotEmpty()) {
                specs += DeckSlotSpec.WeekCrate(focusSymbol, focusStockName, grp)
            }
        }

        currentSpecs = specs
        val structSig = specs.joinToString("|") { it.key }
        if (structSig != lastStructuralSig) {
            val prevFocusSymbol = lastStructuralSig.substringAfter("launch:", "").substringBefore("|")
            lastStructuralSig = structSig
            rebuildCarouselSlots(track, specs)
            if (prevFocusSymbol != focusSymbol) {
                smoothPageIndex = 0f
                targetPageFloat = 0f
            } else {
                targetPageFloat = targetPageFloat.coerceIn(0f, (slotNodes.size - 1).coerceAtLeast(0).toFloat())
                smoothPageIndex = smoothPageIndex.coerceIn(0f, (slotNodes.size - 1).coerceAtLeast(0).toFloat())
            }
        }
        refreshSlotTexturesInPlace()
    }

    private fun rebuildCarouselSlots(track: Entity, specs: List<DeckSlotSpec>) {
        slotNodes.forEach { node ->
            track.removeChild(node.slotRoot)
            node.slotRoot.destroy(true)
        }
        slotNodes.clear()
        // Keep only the 2 permanent paddle hit registrations
        val leftId = leftPaddleEntity?.id
        val rightId = rightPaddleEntity?.id
        hitRegistry.keys.retainAll(setOfNotNull(leftId, rightId))

        val bodyMesh = cardBodyMesh ?: return
        val faceMesh = cardFaceMesh ?: return
        val backMat = matCardBackUnlit ?: return

        specs.forEachIndexed { slotIdx, spec ->
            val slotRoot = Entity()
            track.addChild(slotRoot)

            when (spec) {
                is DeckSlotSpec.Launch -> {
                    val sleeve = buildSingleSleeveNode(
                        parent = slotRoot,
                        bodyMesh = bodyMesh,
                        faceMesh = faceMesh,
                        backMat = backMat,
                        edgeTint = Color4(0.16f, 0.24f, 0.40f, 1f),
                        versionId = 0,
                        rank = 0,
                        withVinylDisc = false,
                        tone = "blue",
                    )
                    // Build 3D Extruded Mechanical `+` Plunger right on the Launch Card face!
                    val collarMesh = plungerCollarMesh!!
                    val barrelMesh = plungerBarrelMesh!!
                    val capMesh = plungerCapMesh!!
                    val collarEnt = ModelEntity(collarMesh, matCollarTitanium!!)
                    collarEnt.components[TransformComponent::class.java]?.apply {
                        setPosition(Vector3(0f, PLUNGER_LOCAL_Y, CARD_THICKNESS * 0.5f + 0.002f))
                        setQuaternion(EulerAngles(90f, 0f, 0f).toQuat())
                    }
                    sleeve.liftEntity.addChild(collarEnt)

                    val plungerRoot = Entity()
                    plungerRoot.components[TransformComponent::class.java]?.setPosition(
                        Vector3(0f, PLUNGER_LOCAL_Y, PLUNGER_REST_CENTER_Z)
                    )
                    sleeve.liftEntity.addChild(plungerRoot)

                    val barrelMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
                        setBaseColor(Color4(0.16f, 0.44f, 0.94f, 1f))
                        setMetallic(0.56f)
                        setRoughness(0.20f)
                        setEmissiveColor(Color4(0.03f, 0.09f, 0.22f, 1f))
                    }
                    val barrelEnt = ModelEntity(barrelMesh, barrelMat)
                    barrelEnt.components[TransformComponent::class.java]?.setQuaternion(
                        EulerAngles(90f, 0f, 0f).toQuat()
                    )
                    plungerRoot.addChild(barrelEnt)

                    val capEnt = ModelEntity(capMesh, matPlungerCapUnlit!!)
                    capEnt.components[TransformComponent::class.java]?.setPosition(
                        Vector3(0f, 0f, PLUNGER_BARREL_LEN * 0.5f + 0.0005f)
                    )
                    plungerRoot.addChild(capEnt)

                    attachInteractiveBox(plungerRoot, Vector3(0.052f, 0.052f, 0.036f))
                    registerHitTree(plungerRoot, HitTarget.Plunger)
                    registerHitTree(barrelEnt, HitTarget.Plunger)
                    registerHitTree(capEnt, HitTarget.Plunger)

                    // Lower card body cycles focus preset tag when tapped directly
                    attachInteractiveBox(sleeve.cardBodyEntity, Vector3(CARD_W, CARD_H, 0.014f))
                    registerHitTree(sleeve.cardBodyEntity, HitTarget.CardSleeve(slotIdx, 0))

                    slotNodes += Slot3DNode(
                        slotIndex = slotIdx,
                        structKey = spec.key,
                        slotRoot = slotRoot,
                        isCrate = false,
                        sleeves = listOf(sleeve),
                        plunger = Plunger3DNode(collarEnt, plungerRoot, barrelMat),
                    )
                }

                is DeckSlotSpec.Running,
                is DeckSlotSpec.Failed -> {
                    val isFail = spec is DeckSlotSpec.Failed
                    val sleeve = buildSingleSleeveNode(
                        parent = slotRoot,
                        bodyMesh = bodyMesh,
                        faceMesh = faceMesh,
                        backMat = backMat,
                        edgeTint = if (isFail) Color4(0.42f, 0.16f, 0.16f, 1f) else Color4(0.18f, 0.34f, 0.62f, 1f),
                        versionId = 0,
                        rank = 0,
                        withVinylDisc = true,
                        tone = if (isFail) "bull" else "blue",
                    )
                    attachInteractiveBox(sleeve.cardBodyEntity, Vector3(CARD_W, CARD_H, 0.016f))
                    registerHitTree(sleeve.cardBodyEntity, HitTarget.CardSleeve(slotIdx, 0))
                    slotNodes += Slot3DNode(
                        slotIndex = slotIdx,
                        structKey = spec.key,
                        slotRoot = slotRoot,
                        isCrate = false,
                        sleeves = listOf(sleeve),
                    )
                }

                is DeckSlotSpec.WeekCrate -> {
                    val vers = spec.group.versions.take(4)
                    val isMultiCrate = vers.size > 1
                    if (isMultiCrate) {
                        build3DVinylCrateBox(
                            parent = slotRoot,
                            weekLabel = spec.group.weekLabel,
                            versionCount = vers.size,
                        )
                    }
                    val sleeves = ArrayList<Sleeve3DNode>(vers.size)
                    vers.forEachIndexed { rank, ver ->
                        val tone = ratingToneOf(ver.lightsRating)
                        val edgeColor = when (tone) {
                            "bull" -> Color4(0.42f, 0.16f, 0.18f, 1f)
                            "bear" -> Color4(0.12f, 0.36f, 0.28f, 1f)
                            else -> Color4(0.36f, 0.28f, 0.16f, 1f)
                        }
                        val baseHingeY = if (isMultiCrate) {
                            CRATE_HINGE_BASE_Y + rank * CRATE_CARD_STEP_Y
                        } else {
                            -CARD_H * 0.5f
                        }
                        val baseZ = if (isMultiCrate) {
                            CRATE_FRONT_BASE_Z - rank * CRATE_CARD_STEP_Z
                        } else {
                            0f
                        }
                        val sleeve = buildSingleSleeveNode(
                            parent = slotRoot,
                            bodyMesh = bodyMesh,
                            faceMesh = faceMesh,
                            backMat = backMat,
                            edgeTint = edgeColor,
                            versionId = ver.id,
                            rank = rank,
                            hingePos = Vector3(0f, baseHingeY, baseZ),
                            withVinylDisc = true,
                            tone = tone,
                        )
                        attachInteractiveBox(sleeve.cardBodyEntity, Vector3(CARD_W, CARD_H, 0.016f))
                        registerHitTree(sleeve.cardBodyEntity, HitTarget.CardSleeve(slotIdx, rank))
                        sleeves += sleeve
                    }
                    slotNodes += Slot3DNode(
                        slotIndex = slotIdx,
                        structKey = spec.key,
                        slotRoot = slotRoot,
                        isCrate = isMultiCrate,
                        sleeves = sleeves,
                        selectedRank = 0,
                    )
                }
            }
        }
    }

    private fun build3DVinylCrateBox(
        parent: Entity,
        weekLabel: String,
        versionCount: Int,
    ) {
        val crateMat = matCrateWoodMetal ?: return
        val trimMat = matCrateTrimBronze ?: return
        val bottom = ModelEntity(crateBottomMesh!!, crateMat)
        bottom.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.083f, -0.010f))
        parent.addChild(bottom)

        val back = ModelEntity(crateBackMesh!!, crateMat)
        back.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.036f, -0.062f))
        parent.addChild(back)

        val leftW = ModelEntity(crateSideMesh!!, trimMat)
        leftW.components[TransformComponent::class.java]?.setPosition(Vector3(-0.071f, -0.050f, -0.010f))
        parent.addChild(leftW)

        val rightW = ModelEntity(crateSideMesh!!, trimMat)
        rightW.components[TransformComponent::class.java]?.setPosition(Vector3(0.071f, -0.050f, -0.010f))
        parent.addChild(rightW)

        val frontLip = ModelEntity(crateFrontLipMesh!!, trimMat)
        frontLip.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.071f, 0.044f))
        parent.addChild(frontLip)

        val plateKey = "crateplate:$weekLabel:$versionCount"
        val plateTex = getOrCreateDynamicTexture(plateKey) {
            paintCrateNameplateBitmap(weekLabel, versionCount)
        }
        val plateMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColorTexture(plateTex)
        }
        val plate = ModelEntity(crateFrontPlateMesh!!, plateMat)
        plate.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -0.071f, 0.0475f))
        parent.addChild(plate)
    }

    private fun buildSingleSleeveNode(
        parent: Entity,
        bodyMesh: MeshResource,
        faceMesh: MeshResource,
        backMat: UnlitMaterial,
        edgeTint: Color4,
        versionId: Int,
        rank: Int,
        hingePos: Vector3 = Vector3(0f, -CARD_H * 0.5f, 0f),
        withVinylDisc: Boolean,
        tone: String,
    ): Sleeve3DNode {
        val hinge = Entity()
        hinge.components[TransformComponent::class.java]?.setPosition(hingePos)
        parent.addChild(hinge)

        val lift = Entity()
        lift.components[TransformComponent::class.java]?.setPosition(Vector3(0f, CARD_H * 0.5f, 0f))
        hinge.addChild(lift)

        val slabMat = PhysicallyBasedMaterial.create(BlendingMode.OPAQUE).apply {
            setBaseColor(edgeTint)
            setMetallic(0.66f)
            setRoughness(0.25f)
        }
        val cardBody = ModelEntity(bodyMesh, slabMat)
        lift.addChild(cardBody)

        val frontMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            setApplyToneMapping(false)
            setCullingMode(MaterialCullingMode.BACK)
            setBaseColor(Color4(1f, 1f, 1f, 1f))
        }
        val frontPlane = ModelEntity(faceMesh, frontMat)
        frontPlane.components[TransformComponent::class.java]?.setPosition(
            Vector3(0f, 0f, CARD_THICKNESS * 0.5f + 0.0005f)
        )
        lift.addChild(frontPlane)

        val backPlane = ModelEntity(faceMesh, backMat)
        backPlane.components[TransformComponent::class.java]?.apply {
            setPosition(Vector3(0f, 0f, -(CARD_THICKNESS * 0.5f + 0.0005f)))
            setQuaternion(EulerAngles(0f, 180f, 0f).toQuat())
        }
        lift.addChild(backPlane)

        // 3D Grooved Vinyl Disc tucked inside the top of the card sleeve (slides upward on riffle/lift!)
        val vinylRoot = Entity()
        vinylRoot.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0.010f, -0.001f))
        if (withVinylDisc) {
            val discCyl = ModelEntity(vinylDiscMesh!!, matVinylObsidian!!)
            discCyl.components[TransformComponent::class.java]?.setQuaternion(EulerAngles(90f, 0f, 0f).toQuat())
            vinylRoot.addChild(discCyl)

            val labelTex = getOrCreateDynamicTexture("vinyllabel:$tone") {
                paintVinylLabelBitmap(tone)
            }
            val labelMat = UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.BACK)
                setBaseColorTexture(labelTex)
            }
            val labelPlane = ModelEntity(vinylLabelMesh!!, labelMat)
            labelPlane.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, 0.0016f))
            vinylRoot.addChild(labelPlane)
            lift.addChild(vinylRoot)
        }

        return Sleeve3DNode(
            versionId = versionId,
            rank = rank,
            hingeEntity = hinge,
            liftEntity = lift,
            cardBodyEntity = cardBody,
            frontFaceMat = frontMat,
            vinylDiscEntity = vinylRoot,
        )
    }

    private fun refreshSlotTexturesInPlace() {
        currentSpecs.forEachIndexed { idx, spec ->
            val node = slotNodes.getOrNull(idx) ?: return@forEachIndexed
            when (spec) {
                is DeckSlotSpec.Launch -> {
                    val activeFocus = focusPresets[focusPresetIdx]
                    val sleeve = node.sleeves.firstOrNull() ?: return@forEachIndexed
                    val artKey = "launch:${spec.symbol}:${spec.stockName}:$activeFocus:${spec.isRunning}"
                    if (sleeve.currentArtworkKey != artKey) {
                        sleeve.currentArtworkKey = artKey
                        val tex = getOrCreateDynamicTexture(artKey) {
                            paintLaunchCardBitmap(spec.symbol, spec.stockName, activeFocus, spec.isRunning)
                        }
                        sleeve.frontFaceMat.setBaseColorTexture(tex)
                    }
                }

                is DeckSlotSpec.Running -> {
                    val sleeve = node.sleeves.firstOrNull() ?: return@forEachIndexed
                    val pctBucket = ((spec.run.progressPct.coerceIn(0, 100) + 1) / 2) * 2
                    val stepTxt = spec.run.currentStep.take(18)
                    val artKey = "run:${spec.symbol}:$pctBucket:$stepTxt"
                    if (sleeve.currentArtworkKey != artKey) {
                        sleeve.currentArtworkKey = artKey
                        val tex = getOrCreateDynamicTexture(artKey) {
                            paintRunningOrFailedCardBitmap(
                                symbol = spec.symbol,
                                stockName = spec.stockName,
                                pct = pctBucket,
                                stepText = spec.run.currentStep,
                                isFailed = false,
                                errText = "",
                            )
                        }
                        sleeve.frontFaceMat.setBaseColorTexture(tex)
                    }
                }

                is DeckSlotSpec.Failed -> {
                    val sleeve = node.sleeves.firstOrNull() ?: return@forEachIndexed
                    val errShort = spec.run.errorMessage.take(22)
                    val artKey = "fail:${spec.symbol}:${spec.run.id}:$errShort"
                    if (sleeve.currentArtworkKey != artKey) {
                        sleeve.currentArtworkKey = artKey
                        val tex = getOrCreateDynamicTexture(artKey) {
                            paintRunningOrFailedCardBitmap(
                                symbol = spec.symbol,
                                stockName = spec.stockName,
                                pct = spec.run.progressPct,
                                stepText = "推演异常中止",
                                isFailed = true,
                                errText = spec.run.errorMessage,
                            )
                        }
                        sleeve.frontFaceMat.setBaseColorTexture(tex)
                    }
                }

                is DeckSlotSpec.WeekCrate -> {
                    val totalVers = spec.group.versions.size
                    spec.group.versions.take(node.sleeves.size).forEachIndexed { r, ver ->
                        val sleeve = node.sleeves[r]
                        val artKey = "ver:${spec.symbol}:${ver.id}:${ver.lightsRating}:${ver.reviewed}:$totalVers"
                        if (sleeve.currentArtworkKey != artKey) {
                            sleeve.currentArtworkKey = artKey
                            val tex = getOrCreateDynamicTexture(artKey) {
                                paintVersionSleeveBitmap(
                                    symbol = spec.symbol,
                                    stockName = spec.stockName,
                                    ver = ver,
                                    totalInCrate = totalVers,
                                )
                            }
                            sleeve.frontFaceMat.setBaseColorTexture(tex)
                        }
                    }
                }
            }
        }
    }

    private fun getOrCreateDynamicTexture(key: String, factory: () -> Bitmap): TextureResource {
        dynamicTextureCache[key]?.let { return it }
        if (dynamicTextureCache.size >= 42) {
            val eldestKey = dynamicTextureCache.keys.firstOrNull()
            if (eldestKey != null) {
                dynamicTextureCache.remove(eldestKey)?.let { runCatching { it.close() } }
            }
        }
        val bmp = factory()
        val tex = TextureResource.create(bmp)
        bmp.recycle()
        dynamicTextureCache[key] = tex
        return tex
    }

    /**
     * Main 90Hz ECS Update Tick:
     * Updates HMD chest-front anchoring, 1€ hand filtering, Unplugged Cover-Flow fanning,
     * 3D extruded `+` plunger depression, 3D Vinyl Crate front-card hinge folding, and upward card+vinyl lift.
     */
    fun tickFrame(
        dtRaw: Float,
        nowMs: Long,
        sceneRoot: Entity,
        hmdEyeScene: Vector3,
        hmdRotScene: Quat,
        hasValidHmd: Boolean,
        recenterNonce: Int,
        handData: HandTrackingData?,
        controllerStickX: Float,
        isDebateRunning: Boolean,
    ) {
        val rig = deckRigRoot ?: return
        val dt = dtRaw.coerceIn(0.002f, 0.05f)

        // 1. Anchor Chest-Front 3D Turntable relative to HMD eyes (`37 cm` forward, `17.5 cm` below eye horizon)
        if (hasValidHmd) {
            val fwd = rotateByQuat(hmdRotScene, 0f, 0f, -1f)
            val hLen = hypot(fwd.x, fwd.z)
            val fx = if (hLen > 1e-3f) fwd.x / hLen else 0f
            val fz = if (hLen > 1e-3f) fwd.z / hLen else -1f
            val hmdYaw = Math.toDegrees(atan2((-fx).toDouble(), (-fz).toDouble())).toFloat()
            val desiredPos = Vector3(
                hmdEyeScene.x + fx * DECK_FORWARD_FROM_EYE_M,
                (hmdEyeScene.y - DECK_BELOW_EYE_M).coerceAtLeast(0.45f),
                hmdEyeScene.z + fz * DECK_FORWARD_FROM_EYE_M,
            )
            val driftHoriz = hypot(desiredPos.x - deckPosScene.x, desiredPos.z - deckPosScene.z)
            val driftVert = abs(desiredPos.y - deckPosScene.y)
            val forceRecenter = !deckInitializedToHmd || recenterNonce != lastRecenterNonce

            if (forceRecenter) {
                deckInitializedToHmd = true
                lastRecenterNonce = recenterNonce
                deckPosScene = desiredPos
                deckYawDeg = hmdYaw
                deckQuatScene = EulerAngles(DECK_TILT_UP_PITCH_DEG, deckYawDeg, 0f).toQuat()
                rig.components[TransformComponent::class.java]?.apply {
                    setPosition(deckPosScene)
                    setQuaternion(deckQuatScene)
                }
            } else if (driftHoriz > 0.52f || driftVert > 0.34f) {
                // Smoothly follow if the user walks or stands up / sits down significantly
                val followT = (dt * 4.5f).coerceIn(0f, 1f)
                deckPosScene = Vector3(
                    lerp(deckPosScene.x, desiredPos.x, followT),
                    lerp(deckPosScene.y, desiredPos.y, followT),
                    lerp(deckPosScene.z, desiredPos.z, followT),
                )
                deckYawDeg = hmdYaw
                deckQuatScene = EulerAngles(DECK_TILT_UP_PITCH_DEG, deckYawDeg, 0f).toQuat()
                rig.components[TransformComponent::class.java]?.apply {
                    setPosition(deckPosScene)
                    setQuaternion(deckQuatScene)
                }
            }
        }

        // Controller thumbstick paging support
        if (abs(controllerStickX) > 0.58f && nowMs - lastStickStepMs > 320L) {
            lastStickStepMs = nowMs
            stepPage(if (controllerStickX > 0f) +1 else -1)
        }

        if (slotNodes.isEmpty()) return

        // 2. Sample & 1€-Filter Bare Hands in `deckRigRoot` Local 3D Space
        data class HandSampleInDeck(
            val palmDeck: Vector3,
            val palmVelDeck: Vector3,
            val indexDeck: Vector3,
            val indexVelDeck: Vector3,
            val pinchStrength: Float,
        )

        fun sampleHand(
            pose: HandPose?,
            pinchVal: Float,
            palmEuro: Euro3D,
            indexEuro: Euro3D,
        ): HandSampleInDeck? {
            if (pose == null) {
                palmEuro.reset()
                indexEuro.reset()
                return null
            }
            val palmJoint = pose[HandJoint.Index.MIDDLE_METACARPAL].position
            val idxJoint = pose[HandJoint.Index.INDEX_TIP].position
            val thmJoint = pose[HandJoint.Index.THUMB_TIP].position
            if (palmJoint == Vector3.ZERO || idxJoint == Vector3.ZERO) {
                palmEuro.reset()
                indexEuro.reset()
                return null
            }
            val palmScene = sceneRoot.convertPositionFrom(palmJoint, null)
            val idxScene = sceneRoot.convertPositionFrom(idxJoint, null)
            val palmLocalRaw = worldToLocal(palmScene, deckPosScene, deckQuatScene)
            val idxLocalRaw = worldToLocal(idxScene, deckPosScene, deckQuatScene)

            val palmFiltered = palmEuro.step(palmLocalRaw, dt)
            val idxFiltered = indexEuro.step(idxLocalRaw, dt)

            val geomPinch = if (thmJoint != Vector3.ZERO) {
                val thmScene = sceneRoot.convertPositionFrom(thmJoint, null)
                val dist = distance3D(idxScene, thmScene)
                ((0.056f - dist) / 0.032f).coerceIn(0f, 1f)
            } else 0f

            return HandSampleInDeck(
                palmDeck = palmFiltered,
                palmVelDeck = palmEuro.velocity(),
                indexDeck = idxFiltered,
                indexVelDeck = indexEuro.velocity(),
                pinchStrength = max(pinchVal, geomPinch),
            )
        }

        val lPinchObj = handData?.leftPinch
        val leftSample = sampleHand(
            pose = handData?.left,
            pinchVal = if (lPinchObj != null && lPinchObj.isReady) lPinchObj.pinchValue else 0f,
            palmEuro = leftPalmFilter,
            indexEuro = leftIndexFilter,
        )
        val rPinchObj = handData?.rightPinch
        val rightSample = sampleHand(
            pose = handData?.right,
            pinchVal = if (rPinchObj != null && rPinchObj.isReady) rPinchObj.pinchValue else 0f,
            palmEuro = rightPalmFilter,
            indexEuro = rightIndexFilter,
        )
        val activeHands = listOfNotNull(rightSample, leftSample)

        // 3. Evaluate 3D Extruded Mechanical `+` Plunger (when Launch Card is near center)
        var rawPlungerDepth = 0f
        if (smoothPageIndex < 0.55f && slotNodes.firstOrNull()?.plunger != null) {
            val launchPos = slotPoseForRel(0f - smoothPageIndex).first
            val launchQuat = EulerAngles(0f, slotPoseForRel(0f - smoothPageIndex).second, 0f).toQuat()
            for (h in activeHands) {
                val tipInLaunch = worldToLocal(h.indexDeck, launchPos, launchQuat)
                val radial = hypot(tipInLaunch.x, tipInLaunch.y - PLUNGER_LOCAL_Y)
                if (radial < 0.040f && tipInLaunch.z in -0.025f..0.048f) {
                    val depth = ((PLUNGER_CAP_REST_Z - tipInLaunch.z) / PLUNGER_TRAVEL_M).coerceIn(0f, 1f)
                    if (depth > rawPlungerDepth) rawPlungerDepth = depth
                }
            }
        }
        if (plungerSyntheticAnim > 0f) {
            plungerSyntheticAnim = (plungerSyntheticAnim - dt * 2.8f).coerceAtLeast(0f)
            val pulse = sin(plungerSyntheticAnim * PI.toFloat()).coerceIn(0f, 1f)
            rawPlungerDepth = max(rawPlungerDepth, pulse)
        }
        plungerPressProgress = if (rawPlungerDepth >= plungerPressProgress) {
            lerp(plungerPressProgress, rawPlungerDepth, (dt * 32f).coerceAtMost(1f))
        } else {
            lerp(plungerPressProgress, rawPlungerDepth, (dt * 12f).coerceAtMost(1f))
        }
        if (plungerPressProgress >= 0.92f && !plungerLatched) {
            plungerLatched = true
            onStartDebate?.invoke(focusPresets[focusPresetIdx])
        } else if (plungerPressProgress < 0.32f) {
            plungerLatched = false
        }

        slotNodes.firstOrNull()?.plunger?.let { pl ->
            val curZ = lerp(PLUNGER_REST_CENTER_Z, PLUNGER_BOTTOM_CENTER_Z, plungerPressProgress)
            pl.plungerRoot.components[TransformComponent::class.java]?.apply {
                setPosition(Vector3(0f, PLUNGER_LOCAL_Y, curZ))
                setQuaternion(EulerAngles(0f, 0f, -plungerPressProgress * 90f).toQuat())
            }
            val glow = 0.04f + plungerPressProgress * 0.28f
            pl.barrelMat.setEmissiveColor(Color4(glow * 0.35f, glow * 0.72f, glow, 1f))
        }

        // 4. Evaluate 3D Vinyl Crate Reach-In Riffle & Upward Card+Vinyl Lift on Center Slot
        val centerIdx = smoothPageIndex.roundToInt().coerceIn(0, slotNodes.lastIndex)
        val centerNode = slotNodes[centerIdx]
        val centerSpec = currentSpecs.getOrNull(centerIdx)
        val (centerSlotPos, centerSlotYaw) = slotPoseForRel(centerIdx - smoothPageIndex)
        val centerSlotQuat = EulerAngles(0f, centerSlotYaw, 0f).toQuat()

        var handInsideCenterCrate = false
        var activeLiftTargetM = 0f

        if (centerIdx > 0 || centerSpec !is DeckSlotSpec.Launch) {
            for (h in activeHands) {
                val tipInSlot = worldToLocal(h.indexDeck, centerSlotPos, centerSlotQuat)
                val inBox = abs(tipInSlot.x) < 0.105f &&
                    tipInSlot.y in -0.105f..0.22f &&
                    tipInSlot.z in -0.105f..0.105f
                if (!inBox) continue
                handInsideCenterCrate = true

                // Front-to-back Z-depth Riffle across multi-version crate sleeves
                if (centerNode.isCrate && !liftGrabActive && centerNode.sleeves.size > 1) {
                    var bestRank = centerNode.selectedRank
                    var bestDist = Float.POSITIVE_INFINITY
                    for (r in centerNode.sleeves.indices) {
                        val cardZ = CRATE_FRONT_BASE_Z - r * CRATE_CARD_STEP_Z
                        val bias = if (r == centerNode.selectedRank) -0.006f else 0f
                        val d = abs((tipInSlot.z - 0.006f) - cardZ) + bias
                        if (d < bestDist) {
                            bestDist = d
                            bestRank = r
                        }
                    }
                    centerNode.selectedRank = bestRank
                }

                // Upward Lift Extraction (Pinch-Lift OR Finger-Under-Sleeve Upward Sweep)
                val focusedRank = centerNode.selectedRank.coerceIn(0, centerNode.sleeves.lastIndex)
                val focusedCardZ = if (centerNode.isCrate) {
                    CRATE_FRONT_BASE_Z - focusedRank * CRATE_CARD_STEP_Z
                } else 0f
                val nearFocusedSleeve = abs(tipInSlot.z - focusedCardZ) < 0.042f
                val wantsGrab = (h.pinchStrength >= 0.50f && nearFocusedSleeve) ||
                    (nearFocusedSleeve && h.indexVelDeck.y > 0.24f && tipInSlot.y > -0.06f)

                if (!liftGrabActive && wantsGrab) {
                    liftGrabActive = true
                    liftGrabSlotIdx = centerIdx
                    liftGrabRank = focusedRank
                    liftStartYInSlot = tipInSlot.y
                    liftTriggeredLatch = false
                }

                if (liftGrabActive && liftGrabSlotIdx == centerIdx) {
                    val stillHolding = h.pinchStrength >= 0.34f || h.indexVelDeck.y > 0.06f
                    if (stillHolding) {
                        activeLiftTargetM = (tipInSlot.y - liftStartYInSlot).coerceIn(0f, CRATE_LIFT_MAX_M)
                        if (activeLiftTargetM >= CRATE_LIFT_TRIGGER_M && !liftTriggeredLatch) {
                            liftTriggeredLatch = true
                            dispatchInspectForSlot(centerIdx, liftGrabRank)
                        }
                    } else {
                        liftGrabActive = false
                    }
                }
                break
            }
        }
        if (!handInsideCenterCrate) {
            liftGrabActive = false
        }

        // Synthetic smooth lift animation when user taps a sleeve with controller ray / quick tap
        if (syntheticLiftAnim > 0f) {
            syntheticLiftAnim += dt * 2.6f
            if (syntheticLiftAnim >= 1f) {
                val predId = pendingSyntheticPredId
                val live = pendingSyntheticLiveRun
                syntheticLiftAnim = 0f
                pendingSyntheticPredId = null
                pendingSyntheticLiveRun = false
                if (live) {
                    val runId = when (val sp = currentSpecs.getOrNull(syntheticLiftSlotIdx)) {
                        is DeckSlotSpec.Running -> sp.run.id
                        is DeckSlotSpec.Failed -> sp.run.id
                        else -> null
                    }
                    onOpenLiveRunPopup?.invoke(runId)
                } else if (predId != null) {
                    onOpenPredictionReport?.invoke(predId)
                }
            }
        }

        // 5. Unplugged Cover-Flow Bare-Hand Left/Right Fanning (Video 1)
        if (plungerPressProgress < 0.20f && activeLiftTargetM < 0.016f) {
            for (h in activeHands) {
                val p = h.palmDeck
                val v = h.palmVelDeck
                val inFanZone = p.x in -0.32f..0.32f &&
                    p.y in -0.18f..0.24f &&
                    p.z in -0.14f..0.22f
                if (!inFanZone) continue

                val vx = v.x
                if (abs(vx) > 0.23f && abs(vx) > abs(v.y) * 1.08f && abs(vx) > abs(v.z) * 0.95f) {
                    val dirSign = sign(vx)
                    val isReturnStroke = (nowMs - lastFanStrokeMs < 350L) &&
                        lastFanDirSign != 0f &&
                        dirSign != lastFanDirSign
                    if (!isReturnStroke) {
                        lastFanDirSign = dirSign
                        lastFanStrokeMs = nowMs
                        // Wave Left (vx < 0) advances page (+); Wave Right (vx > 0) goes back (-)
                        val maxPage = (slotNodes.size - 1).coerceAtLeast(0).toFloat()
                        targetPageFloat = (targetPageFloat - vx * dt * 5.4f).coerceIn(0f, maxPage)
                    }
                    break
                }
            }
        }

        // Settle targetPageFloat cleanly to nearest integer slot after fanning pauses
        if (nowMs - lastFanStrokeMs > 165L) {
            val snapped = targetPageFloat.roundToInt().coerceIn(0, slotNodes.lastIndex).toFloat()
            targetPageFloat = lerp(targetPageFloat, snapped, (dt * 14f).coerceAtMost(1f))
        }
        val prevSmoothPage = smoothPageIndex
        smoothPageIndex = lerp(smoothPageIndex, targetPageFloat, (dt * 13.5f).coerceAtMost(1f))
        val pageVel = (smoothPageIndex - prevSmoothPage) / dt

        // Spin 3D Vinyl Turntable Platter underneath!
        val idleSpinRate = if (isDebateRunning) 34f else 0f
        platterSpinDeg = (platterSpinDeg + (idleSpinRate - pageVel * 48f) * dt) % 360f
        spinningPlatterRoot?.components?.get(TransformComponent::class.java)?.setQuaternion(
            EulerAngles(0f, platterSpinDeg, 0f).toQuat()
        )

        // 6. Apply True 3D Cover-Flow Arc & Crate Hinge/Lift/Vinyl-Emergence Transforms to All Slots
        slotNodes.forEachIndexed { slotIdx, node ->
            val rel = slotIdx.toFloat() - smoothPageIndex
            val (slotPos, slotYaw) = slotPoseForRel(rel)
            val distScale = (1f - min(abs(rel), 2.5f) * 0.045f).coerceIn(0.86f, 1f)
            node.slotRoot.components[TransformComponent::class.java]?.apply {
                setPosition(slotPos)
                setQuaternion(EulerAngles(0f, slotYaw, 0f).toQuat())
                scaleVector = Vector3(distScale, distScale, distScale)
            }

            val isActiveSlot = slotIdx == centerIdx && abs(rel) < 0.45f
            node.sleeves.forEachIndexed { r, sleeve ->
                // Front cards (`r < selectedRank`) fold FORWARD +41° around their bottom 3D hinge!
                val goalFoldDeg = if (node.isCrate && isActiveSlot && r < node.selectedRank) {
                    CRATE_FOLD_FORWARD_DEG
                } else {
                    0f
                }
                val isFocusedSleeve = isActiveSlot && r == node.selectedRank
                val synthPulse = if (syntheticLiftAnim > 0f && syntheticLiftSlotIdx == slotIdx && syntheticLiftRank == r) {
                    sin(syntheticLiftAnim * PI.toFloat()) * 0.072f
                } else 0f

                val hoverPop = if (isFocusedSleeve && (handInsideCenterCrate || node.isCrate && node.selectedRank > 0)) {
                    0.015f
                } else 0f
                val goalLiftM = max(
                    if (isFocusedSleeve && liftGrabActive && liftGrabSlotIdx == slotIdx) activeLiftTargetM else hoverPop,
                    synthPulse,
                )
                val goalVinylPeekM = when {
                    goalLiftM > 0.005f -> (0.018f + goalLiftM * 0.55f).coerceAtMost(0.058f)
                    isFocusedSleeve && node.isCrate -> 0.016f
                    else -> 0.008f
                }

                sleeve.currentFoldDeg = lerp(sleeve.currentFoldDeg, goalFoldDeg, (dt * 15f).coerceAtMost(1f))
                sleeve.currentLiftM = lerp(sleeve.currentLiftM, goalLiftM, (dt * 18f).coerceAtMost(1f))
                sleeve.currentVinylPeekM = lerp(sleeve.currentVinylPeekM, goalVinylPeekM, (dt * 15f).coerceAtMost(1f))

                val baseHingeY = if (node.isCrate) CRATE_HINGE_BASE_Y + r * CRATE_CARD_STEP_Y else -CARD_H * 0.5f
                val baseZ = if (node.isCrate) CRATE_FRONT_BASE_Z - r * CRATE_CARD_STEP_Z else 0f

                sleeve.hingeEntity.components[TransformComponent::class.java]?.apply {
                    setPosition(Vector3(0f, baseHingeY, baseZ))
                    setQuaternion(EulerAngles(sleeve.currentFoldDeg, 0f, 0f).toQuat())
                }
                sleeve.liftEntity.components[TransformComponent::class.java]?.setPosition(
                    Vector3(0f, CARD_H * 0.5f + sleeve.currentLiftM, 0f)
                )
                sleeve.vinylDiscEntity.components[TransformComponent::class.java]?.setPosition(
                    Vector3(0f, sleeve.currentVinylPeekM, -0.001f)
                )
            }
        }
    }

    private fun dispatchInspectForSlot(slotIdx: Int, rank: Int) {
        val spec = currentSpecs.getOrNull(slotIdx) ?: return
        when (spec) {
            is DeckSlotSpec.Running -> onOpenLiveRunPopup?.invoke(spec.run.id)
            is DeckSlotSpec.Failed -> onOpenLiveRunPopup?.invoke(spec.run.id)
            is DeckSlotSpec.WeekCrate -> {
                val ver = spec.group.versions.getOrNull(rank) ?: spec.group.versions.firstOrNull() ?: return
                onOpenPredictionReport?.invoke(ver.id)
            }
            is DeckSlotSpec.Launch -> Unit
        }
    }

    /**
     * True 3D Cover-Flow Spatial Arc:
     * - Center slot (`rel == 0`): `(x = 0, y = +0.006m, z = +0.044m)`, `yaw = 0°` right over the turntable center.
     * - Off-center slots (`rel != 0`): physically step back in `-Z` (`-7.4 cm` for first neighbor, `-5.0 cm` each next)
     *   and rotate `±36°..56°` around `Y` in real 3D space!
     */
    private fun slotPoseForRel(rel: Float): Pair<Vector3, Float> {
        val absR = abs(rel)
        val s = sign(rel)
        val x = s * (min(absR, 1f) * 0.152f + max(0f, absR - 1f) * 0.096f)
        val z = 0.044f - min(absR, 1f) * 0.074f - max(0f, absR - 1f) * 0.050f
        val y = 0.006f - min(absR, 3f) * 0.007f
        val yaw = (-rel * 36f).coerceIn(-56f, 56f)
        return Vector3(x, y, z) to yaw
    }

    fun destroy() {
        hitRegistry.clear()
        slotNodes.clear()
        dynamicTextureCache.values.forEach { runCatching { it.close() } }
        dynamicTextureCache.clear()
        staticTextures.forEach { runCatching { it.close() } }
        staticTextures.clear()

        listOfNotNull(
            cardBodyMesh, cardFaceMesh, vinylDiscMesh, vinylLabelMesh,
            plungerBarrelMesh, plungerCollarMesh, plungerCapMesh,
            crateBottomMesh, crateBackMesh, crateSideMesh, crateFrontLipMesh, crateFrontPlateMesh,
        ).forEach { runCatching { it.close() } }

        deckRigRoot?.destroy(true)
        deckRigRoot = null
        spinningPlatterRoot = null
        carouselTrackRoot = null
        leftPaddleEntity = null
        rightPaddleEntity = null
        deckInitializedToHmd = false
        lastStructuralSig = ""
    }

    // =========================================================================
    // High-DPI Procedural 3D Card & Turntable Artwork Painters (Android Canvas)
    // =========================================================================

    private fun ratingToneOf(rating: String): String = when {
        rating.contains("开灯") || rating.contains("看多") || rating.contains("冲锋") -> "bull"
        rating.contains("关灯") || rating.contains("吃面") || rating.contains("预警") || rating.contains("防守") -> "bear"
        else -> "amber"
    }

    private fun paintLaunchCardBitmap(
        symbol: String,
        stockName: String,
        focusTag: String,
        isRunning: Boolean,
    ): Bitmap {
        val w = 768
        val h = 980
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        // Obsidian metallic card background
        p.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF1E2433.toInt(), 0xFF151821.toInt(), 0xFF11131A.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 44f, 44f, p)
        p.shader = null

        // Outer metallic hairline border
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = 0xFF3B82F6.toInt()
        p.alpha = 135
        c.drawRoundRect(RectF(12f, 12f, w - 12f, h - 12f), 36f, 36f, p)
        p.style = Paint.Style.FILL
        p.alpha = 255

        // Top Spine Header
        p.color = 0xFF232B3D.toInt()
        c.drawRoundRect(RectF(28f, 26f, w - 28f, 108f), 22f, 22f, p)

        p.color = 0xFF93C5FD.toInt()
        p.typeface = Typeface.MONOSPACE
        p.textSize = 24f
        c.drawText("NEW BLIND DEBATE", 52f, 76f, p)

        p.color = 0xFFF5F5F7.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textAlign = Paint.Align.RIGHT
        p.textSize = 28f
        c.drawText("${stockName.take(6)} · $symbol", w - 52f, 77f, p)
        p.textAlign = Paint.Align.LEFT

        // Center 3D Plunger Socket Gauge (aligned with PLUNGER_LOCAL_Y = +0.012m -> cy = 416px)
        val cx = w * 0.5f
        val cy = 416f
        p.style = Paint.Style.FILL
        p.color = 0xFF0D1017.toInt()
        c.drawCircle(cx, cy, 178f, p)

        p.style = Paint.Style.STROKE
        p.strokeWidth = 5f
        p.color = if (isRunning) 0xFF60A5FA.toInt() else 0xFF3B4968.toInt()
        c.drawCircle(cx, cy, 176f, p)

        p.strokeWidth = 2.5f
        p.color = 0xFF60A5FA.toInt()
        p.alpha = 120
        c.drawCircle(cx, cy, 206f, p)
        for (deg in 0 until 360 step 15) {
            val rad = Math.toRadians(deg.toDouble())
            val r0 = if (deg % 45 == 0) 186f else 194f
            val r1 = 214f
            c.drawLine(
                (cx + cos(rad) * r0).toFloat(),
                (cy + sin(rad) * r0).toFloat(),
                (cx + cos(rad) * r1).toFloat(),
                (cy + sin(rad) * r1).toFloat(),
                p,
            )
        }
        p.alpha = 255
        p.style = Paint.Style.FILL

        // Bottom Focus Tag & Ergonomic Instructions
        p.color = 0xFF1F2636.toInt()
        c.drawRoundRect(RectF(48f, 676f, w - 48f, 756f), 22f, 22f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2.5f
        p.color = 0xFF60A5FA.toInt()
        c.drawRoundRect(RectF(48f, 676f, w - 48f, 756f), 22f, 22f, p)
        p.style = Paint.Style.FILL

        p.textAlign = Paint.Align.CENTER
        p.color = 0xFFDBEAFE.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 29f
        val tagText = if (focusTag.isBlank()) "侧重：全维 45 源盲测 (轻触切换)" else "侧重：$focusTag (轻触切换)"
        c.drawText(tagText, cx, 726f, p)

        p.color = 0xFFF5F5F7.toInt()
        p.textSize = 34f
        c.drawText(if (isRunning) "多智能体盲测推演进行中..." else "按下凸起「＋」活塞启动推演", cx, 834f, p)

        p.color = 0xFF9CA3AF.toInt()
        p.typeface = Typeface.DEFAULT
        p.textSize = 25f
        c.drawText("左右挥手扇动唱片翻页 · 伸手探入卡盒翻找版本", cx, 892f, p)

        return bmp
    }

    private fun paintRunningOrFailedCardBitmap(
        symbol: String,
        stockName: String,
        pct: Int,
        stepText: String,
        isFailed: Boolean,
        errText: String,
    ): Bitmap {
        val w = 768
        val h = 980
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        p.color = 0xFF151821.toInt()
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 44f, 44f, p)

        // Liquid fill layer rising from bottom
        val clampedPct = pct.coerceIn(4, 100)
        val fillTop = h * (1f - clampedPct / 100f)
        p.shader = LinearGradient(
            0f, fillTop, 0f, h.toFloat(),
            if (isFailed) intArrayOf(0x66EF4444, 0x33991B1B)
            else intArrayOf(0x663B82F6, 0x331D4ED8),
            null,
            Shader.TileMode.CLAMP,
        )
        c.drawRoundRect(RectF(8f, fillTop, w - 8f, h - 8f), 36f, 36f, p)
        p.shader = null

        p.color = if (isFailed) 0xFFF87171.toInt() else 0xFF60A5FA.toInt()
        c.drawRect(16f, fillTop, w - 16f, fillTop + 5f, p)

        // Outer border
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = if (isFailed) 0xFFEF4444.toInt() else 0xFF60A5FA.toInt()
        c.drawRoundRect(RectF(12f, 12f, w - 12f, h - 12f), 36f, 36f, p)
        p.style = Paint.Style.FILL

        // Top Spine
        p.color = if (isFailed) 0xFF3B1A1E.toInt() else 0xFF1D2D4A.toInt()
        c.drawRoundRect(RectF(28f, 26f, w - 28f, 108f), 22f, 22f, p)
        p.color = 0xFFF5F5F7.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 28f
        c.drawText("${stockName.take(6)} · $symbol", 50f, 77f, p)

        p.textAlign = Paint.Align.RIGHT
        p.color = if (isFailed) 0xFFFCA5A5.toInt() else 0xFF93C5FD.toInt()
        p.typeface = Typeface.MONOSPACE
        c.drawText(if (isFailed) "FAILED" else "LIVE RUN", w - 50f, 77f, p)

        // Big Percentage
        p.textAlign = Paint.Align.CENTER
        p.color = 0xFFFFFFFF.toInt()
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = 116f
        c.drawText(if (isFailed) "中止" else "${pct}%", w * 0.5f, 430f, p)

        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 33f
        p.color = if (isFailed) 0xFFFCA5A5.toInt() else 0xFFDBEAFE.toInt()
        c.drawText(stepText.ifBlank { "多智能体双轮盲测对抗中" }.take(18), w * 0.5f, 540f, p)

        if (isFailed && errText.isNotBlank()) {
            p.typeface = Typeface.DEFAULT
            p.textSize = 26f
            p.color = 0xFFFECACA.toInt()
            c.drawText(errText.take(24), w * 0.5f, 610f, p)
        }

        p.typeface = Typeface.DEFAULT
        p.textSize = 26f
        p.color = 0xFFD1D5DB.toInt()
        c.drawText("向上提起或轻触查看实时推演日志", w * 0.5f, 875f, p)

        return bmp
    }

    private fun paintVersionSleeveBitmap(
        symbol: String,
        stockName: String,
        ver: VersionMeta,
        totalInCrate: Int,
    ): Bitmap {
        val w = 768
        val h = 980
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)

        val tone = ratingToneOf(ver.lightsRating)
        val accentHex = when (tone) {
            "bull" -> 0xFFFF8280.toInt()
            "bear" -> 0xFF5EEAD4.toInt()
            else -> 0xFFF6D38B.toInt()
        }
        val spineBgHex = when (tone) {
            "bull" -> 0xFF421C20.toInt()
            "bear" -> 0xFF133834.toInt()
            else -> 0xFF3B2F1A.toInt()
        }

        // Card Sleeve Charcoal Surface
        p.shader = LinearGradient(
            0f, 0f, 0f, h.toFloat(),
            intArrayOf(0xFF21232C.toInt(), 0xFF171920.toInt(), 0xFF12141A.toInt()),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP,
        )
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 44f, 44f, p)
        p.shader = null

        // Outer Frame
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = accentHex
        p.alpha = 155
        c.drawRoundRect(RectF(12f, 12f, w - 12f, h - 12f), 36f, 36f, p)
        p.style = Paint.Style.FILL
        p.alpha = 255

        // HIGH-VISIBILITY TOP SPINE TAB (visible even for V2/V1 stepped behind V3 inside the 3D Crate!)
        p.color = spineBgHex
        c.drawRoundRect(RectF(22f, 20f, w - 22f, 108f), 24f, 24f, p)

        p.color = 0xFFFFFFFF.toInt()
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = 29f
        val verBadge = if (totalInCrate > 1) "${ver.weekLabel} · V${ver.version}" else ver.weekLabel
        c.drawText(verBadge, 46f, 75f, p)

        p.textAlign = Paint.Align.RIGHT
        p.color = accentHex
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 30f
        c.drawText(ver.lightsRating.ifBlank { "留灯观望" }, w - 46f, 75f, p)
        p.textAlign = Paint.Align.LEFT

        // Stock Title & Created Timestamp
        p.color = 0xFFF5F5F7.toInt()
        p.textSize = 34f
        c.drawText("${stockName.take(7)}  $symbol", 48f, 178f, p)

        p.color = 0xFF9CA3AF.toInt()
        p.typeface = Typeface.MONOSPACE
        p.textSize = 22f
        val revStatus = if (ver.reviewed) "✓ 已收盘复盘" else "• 待收盘核验"
        c.drawText("${ver.createdAt.take(16)}   $revStatus", 48f, 218f, p)

        // Hero Verdict Rating Centerpiece
        p.textAlign = Paint.Align.CENTER
        p.color = accentHex
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 84f
        c.drawText(ver.lightsRating.ifBlank { "留灯观望" }, w * 0.5f, 358f, p)

        // Expected Weekly Range Pill
        val lowStr = ver.expectedLowPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "--"
        val highStr = ver.expectedHighPct?.let { String.format(Locale.US, "%+.1f%%", it) } ?: "--"
        p.color = 0xFF232632.toInt()
        c.drawRoundRect(RectF(64f, 412f, w - 64f, 520f), 24f, 24f, p)

        p.color = 0xFF9CA3AF.toInt()
        p.typeface = Typeface.DEFAULT
        p.textSize = 23f
        c.drawText("自然周预估波动区间", w * 0.5f, 452f, p)

        p.color = 0xFFFFFFFF.toInt()
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = 40f
        c.drawText("$lowStr  ~  $highStr", w * 0.5f, 500f, p)

        // 2x2 Metrics Grid (Support / Resistance / Confidence / Version)
        val ccy = if (symbol.length == 5 && symbol.startsWith("0")) "HK$" else "¥"
        val supStr = ver.supportPrice?.let { "$ccy${String.format(Locale.US, "%.2f", it)}" } ?: "--"
        val resStr = ver.resistancePrice?.let { "$ccy${String.format(Locale.US, "%.2f", it)}" } ?: "--"
        val confStr = ver.confidence?.let { "${it}%" } ?: "--"

        fun drawMetricBox(rect: RectF, label: String, value: String, valColor: Int) {
            p.color = 0xFF1E212B.toInt()
            c.drawRoundRect(rect, 20f, 20f, p)
            p.textAlign = Paint.Align.LEFT
            p.color = 0xFF9CA3AF.toInt()
            p.typeface = Typeface.DEFAULT
            p.textSize = 22f
            c.drawText(label, rect.left + 24f, rect.top + 40f, p)
            p.color = valColor
            p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            p.textSize = 34f
            c.drawText(value, rect.left + 24f, rect.top + 92f, p)
        }

        drawMetricBox(RectF(64f, 550f, 372f, 668f), "盲测支撑位", supStr, 0xFF86EFAC.toInt())
        drawMetricBox(RectF(396f, 550f, w - 64f, 668f), "盲测压力位", resStr, 0xFFFCA5A5.toInt())
        drawMetricBox(RectF(64f, 688f, 372f, 806f), "交叉质证置信度", confStr, 0xFF93C5FD.toInt())
        drawMetricBox(
            RectF(396f, 688f, w - 64f, 806f),
            "卡盒版本序列",
            "V${ver.version} / 共${totalInCrate}版",
            0xFFF5F5F7.toInt(),
        )

        // Footer Prompt
        p.textAlign = Paint.Align.CENTER
        p.color = 0xFFD1D5DB.toInt()
        p.typeface = Typeface.DEFAULT
        p.textSize = 25f
        val hint = if (totalInCrate > 1) "伸手探入翻找版本 · 捏住上提展开深度研报" else "向上提起唱片卡 · 展开双轮盲测研报"
        c.drawText(hint, w * 0.5f, 902f, p)

        return bmp
    }

    private fun paintCardBackBitmap(): Bitmap {
        val w = 512
        val h = 650
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF161922.toInt()
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 32f, 32f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF334155.toInt()
        c.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 24f, 24f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = 0xFF64748B.toInt()
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = 26f
        c.drawText("LIGHTS OUT XR", w * 0.5f, h * 0.48f, p)
        p.textSize = 18f
        c.drawText("BLIND DEBATE SLEEVE", w * 0.5f, h * 0.55f, p)
        return bmp
    }

    private fun paintPlungerCapBitmap(): Bitmap {
        val s = 256
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = s * 0.5f
        p.shader = LinearGradient(
            0f, 0f, s.toFloat(), s.toFloat(),
            intArrayOf(0xFF3B82F6.toInt(), 0xFF1D4ED8.toInt()),
            null,
            Shader.TileMode.CLAMP,
        )
        c.drawCircle(cx, cx, cx - 4f, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = 8f
        p.color = 0xFF93C5FD.toInt()
        c.drawCircle(cx, cx, cx - 14f, p)

        // Crisp '+' Cross
        p.style = Paint.Style.FILL
        p.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(RectF(cx - 56f, cx - 12f, cx + 56f, cx + 12f), 12f, 12f, p)
        c.drawRoundRect(RectF(cx - 12f, cx - 56f, cx + 12f, cx + 56f), 12f, 12f, p)
        return bmp
    }

    private fun paintTurntablePlatterBitmap(): Bitmap {
        val s = 512
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = s * 0.5f

        p.color = 0xFF0E1016.toInt()
        c.drawCircle(cx, cx, cx - 2f, p)

        // Vinyl micro-grooves
        p.style = Paint.Style.STROKE
        for (r in 64..232 step 7) {
            p.strokeWidth = if (r % 21 == 0) 2.2f else 1.2f
            p.color = if (r % 21 == 0) 0xFF262D3D.toInt() else 0xFF191D28.toInt()
            c.drawCircle(cx, cx, r.toFloat(), p)
        }

        // Strobe perimeter dots (makes 3D turntable rotation unmistakably visible!)
        p.style = Paint.Style.FILL
        p.color = 0xFF60A5FA.toInt()
        for (deg in 0 until 360 step 6) {
            val rad = Math.toRadians(deg.toDouble())
            val rx = (cx + cos(rad) * 243f).toFloat()
            val ry = (cx + sin(rad) * 243f).toFloat()
            c.drawCircle(rx, ry, if (deg % 30 == 0) 4.2f else 2.4f, p)
        }

        // Center metallic hub ring
        p.color = 0xFF1E293B.toInt()
        c.drawCircle(cx, cx, 52f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF475569.toInt()
        c.drawCircle(cx, cx, 52f, p)
        return bmp
    }

    private fun paintVinylLabelBitmap(tone: String): Bitmap {
        val s = 192
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = s * 0.5f
        p.color = when (tone) {
            "bull" -> 0xFFDC2626.toInt()
            "bear" -> 0xFF0D9488.toInt()
            "blue" -> 0xFF2563EB.toInt()
            else -> 0xFFD97706.toInt()
        }
        c.drawCircle(cx, cx, cx - 2f, p)
        p.color = 0xFF0F172A.toInt()
        c.drawCircle(cx, cx, 20f, p)
        return bmp
    }

    private fun paintCrateNameplateBitmap(weekLabel: String, count: Int): Bitmap {
        val w = 512
        val h = 80
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF1E1B18.toInt()
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 14f, 14f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFFD6B37C.toInt()
        c.drawRoundRect(RectF(4f, 4f, w - 4f, h - 4f), 12f, 12f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = 0xFFFDE68A.toInt()
        p.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        p.textSize = 27f
        c.drawText("$weekLabel · ${count}版唱片盒 (伸手翻找)", w * 0.5f, 50f, p)
        return bmp
    }

    private fun paintNavPaddleBitmap(glyph: String): Bitmap {
        val w = 128
        val h = 220
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = 0xFF1F2430.toInt()
        c.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), 22f, 22f, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4f
        p.color = 0xFF60A5FA.toInt()
        c.drawRoundRect(RectF(6f, 6f, w - 6f, h - 6f), 18f, 18f, p)
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = 0xFFF5F5F7.toInt()
        p.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        p.textSize = 96f
        c.drawText(glyph, w * 0.5f, h * 0.64f, p)
        return bmp
    }

    // =========================================================================
    // 3D Math Utilities
    // =========================================================================

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    private fun distance3D(a: Vector3, b: Vector3): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        val dz = a.z - b.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    private fun rotateByQuat(q: Quat, vx: Float, vy: Float, vz: Float): Vector3 {
        val tx = 2f * (q.y * vz - q.z * vy)
        val ty = 2f * (q.z * vx - q.x * vz)
        val tz = 2f * (q.x * vy - q.y * vx)
        return Vector3(
            vx + q.w * tx + (q.y * tz - q.z * ty),
            vy + q.w * ty + (q.z * tx - q.x * tz),
            vz + q.w * tz + (q.x * ty - q.y * tx),
        )
    }

    private fun worldToLocal(worldPt: Vector3, origin: Vector3, rot: Quat): Vector3 {
        val dx = worldPt.x - origin.x
        val dy = worldPt.y - origin.y
        val dz = worldPt.z - origin.z
        val ux = -rot.x
        val uy = -rot.y
        val uz = -rot.z
        val tx = 2f * (uy * dz - uz * dy)
        val ty = 2f * (uz * dx - ux * dz)
        val tz = 2f * (ux * dy - uy * dx)
        return Vector3(
            dx + rot.w * tx + (uy * tz - uz * ty),
            dy + rot.w * ty + (uz * tx - ux * tz),
            dz + rot.w * tz + (ux * ty - uy * tx),
        )
    }
}
