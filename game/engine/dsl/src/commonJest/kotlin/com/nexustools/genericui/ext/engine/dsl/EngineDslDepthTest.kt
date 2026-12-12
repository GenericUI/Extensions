package com.nexustools.genericui.ext.engine.dsl

import com.nexustools.genericui.component.content.ImageView
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.engine.animation.AnimationWrapMode
import com.nexustools.genericui.ext.engine.animation.EasingFunction
import com.nexustools.genericui.ext.engine.scene.EntityModule
import com.nexustools.genericui.ext.engine.scene.FixedStepAccumulator
import com.nexustools.genericui.ext.engine.scene.SceneEntity
import com.nexustools.genericui.ext.engine.svg.SvgCirclePrimitive
import com.nexustools.genericui.ext.engine.svg.SvgRectPrimitive
import com.nexustools.knode.gamepad.GamepadAxis
import com.nexustools.knode.gamepad.GamepadButton
import com.nexustools.knode.gamepad.GamepadFrameSnapshot
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CustomMarkerModule(val tagValue: String) : EntityModule() {
    var attached = false
    override fun onAttach(owner: SceneEntity) { attached = true }
}

@JestSuite
val engineDslDepthSuite: JestSuiteNode = jestSuite("EngineDslDepthTest") {

    it("coversAllDefaultOverloadsSkeletonHumanoidPartsModulesAndInlineBehaviors") {
        // stageScene & GameSceneDslScope defaults
        val defaultScene = stageScene()
        expect(defaultScene.name).toEqual("GameScene")
        val sceneWithDefaultEntity = stageScene("CustomDefaults") {
            entity()
            entity(name = "NamedOnly")
            animateLambda(durationSeconds = 0.5f) {}
        }
        expect(sceneWithDefaultEntity.rootEntities.size).toEqual(2)

        // uiStageHost minimal defaults + null id/classes/block + autoStart=true then stop
        val root = Container()
        val bareHost = root.uiStageHost()
        expect(bareHost.rootContainer.id).toBeNull()
        bareHost.dispose()

        val autoHost = root.uiStageHost(autoStart = true) {
            gamepadBindings {
                button("altFire", GamepadButton.X, playerIndex = 1)
                axis1D("aim", GamepadAxis.LEFT_TRIGGER, playerIndex = 1, scale = 0.5f)
                axis2D("look", useRightStick = true, includeDpad = false, playerIndex = 1)
                pointerButton("clickDefault")
                pointerButton("rightClick", button = 2)
            }

            var completeCalled = 0
            animateLambda(
                durationSeconds = 0.2f,
                curve = EasingFunction.SINE_OUT,
                wrapMode = AnimationWrapMode.LOOP,
                onComplete = { completeCalled++ }
            ) {}

            entity("FullHero") {
                position(10f, 20f) // default z = 0f
                position(10f, 20f, 30f)
                scale2D(2f) // default sy = sx
                scale2D(2f, 3f)
                val marker = module(CustomMarkerModule("m1"))
                expect(marker.attached).toBe(true)

                val img = ImageView()
                val skel = skeleton2D {
                    humanoid(scale = 0.8f, attachDefaultParts = true)
                    part(
                        boneName = "torso",
                        primitive = SvgRectPrimitive(0f, 0f, 10f, 20f),
                        fillHex = "#FF0000",
                        strokeHex = "#000000",
                        strokeWidth = 2f,
                        zOrder = 25
                    )
                    part(boneName = "head", primitive = SvgCirclePrimitive(0f, 0f, 5f))
                }
                expect(skel.parts.size >= 13).toBe(true)

                uiBinding(
                    component = img,
                    widthPx = 64,
                    heightPx = 64,
                    backgroundColor = RgbaColor(10, 20, 30, 255),
                    useMarginPositioning = true,
                    skeleton2D = skel
                ) {
                    opacity = 0.85f
                    syncRotationAndScale = true
                    syncVisibility = true
                    svgViewportWidth = 128
                    svgViewportHeight = 128
                }
                child("BareChild")
                child("NestedChild", tag = "Sub") {
                    position2D(5f, 6f)
                }
                // Empty behavior exercises null callback branches
                behavior {}
            }
        }
        autoHost.stop()

        autoHost.scene.gamepadManager.setSyntheticController(
            GamepadFrameSnapshot(playerIndex = 1, connected = true, pressedButtonsMask = GamepadButton.X.bitMask)
        )
        autoHost.scene.input.notifyPointerDown(
            com.nexustools.genericui.event.PointerEvent(x = 1f, y = 2f, button = 2)
        )
        autoHost.scene.stepLogicTick(1f / 60f, FixedStepAccumulator(1f / 60f))
        expect(autoHost.scene.actionMap.isActionActive("altFire", autoHost.scene.input)).toBe(true)
        expect(autoHost.scene.actionMap.isActionActive("rightClick", autoHost.scene.input)).toBe(true)

        // Direct Skeleton2DDslScope + humanoid(attachDefaultParts = false)
        val minimalHumanoid = Skeleton2DDslScope(5f, 10f).apply {
            humanoid(attachDefaultParts = false)
            part("head", SvgCirclePrimitive(0f, 0f, 8f))
        }.build()
        expect(minimalHumanoid.parts.size).toEqual(1)
        expect(minimalHumanoid.rootOffsetX).toEqual(5f)

        autoHost.dispose()
        sceneWithDefaultEntity.dispose()
        defaultScene.dispose()
    }
}
