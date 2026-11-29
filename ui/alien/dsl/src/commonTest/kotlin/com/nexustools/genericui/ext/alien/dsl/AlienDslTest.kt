package com.nexustools.genericui.ext.alien.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BorderRadiusStyle
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.ext.alien.AlienContainer
import com.nexustools.genericui.ext.alien.UnalienContainer
import com.nexustools.genericui.ext.dsl.RgbaColor
import com.nexustools.genericui.ext.dsl.bootstrap
import com.nexustools.genericui.ext.dsl.button
import com.nexustools.genericui.ext.dsl.h2
import com.nexustools.genericui.ext.dsl.style
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienDslSuite: JestSuiteNode = jestSuite("AlienDslTest") {

    it("testAlienAndUnalienDslBuilders") {

        val root = Container()
        val alien = root.alienContainer(classes = "custom-alien", id = "main-alien") {
            style {
                backgroundColor = RgbaColor(18, 24, 38, 1.0)
            }
            bootstrap {
                padding = SpacingScale.THREE
                borderRadius = BorderRadiusStyle.LARGE
            }
            h2("Alien Interface")
            button("Alien Action", type = BootstrapType.PRIMARY)
            unalienContainer(classes = "custom-island", id = "native-island") {
                bootstrap {
                    marginTop = SpacingScale.TWO
                }
                button("Native OS Button", type = BootstrapType.SECONDARY)
            }
        }

        expect(alien is AlienContainer).toBe(true)
        expect(alien.id).toEqual("main-alien")
        expect(alien.children.size).toEqual(3)
        expect(alien.style.backgroundColor).toEqual(RgbaColor(18, 24, 38, 1.0))
        expect(alien.bootstrap.padding).toEqual(SpacingScale.THREE)
        expect(alien.bootstrap.borderRadius).toEqual(BorderRadiusStyle.LARGE)
        expect(alien.hasClass("p-3")).toBe(false)

        val unalien = (alien.children[2]).also { expect(it is UnalienContainer).toBe(true) } as UnalienContainer
        expect(unalien.id).toEqual("native-island")
        expect(unalien.children.size).toEqual(1)
        expect(unalien.bootstrap.marginTop).toEqual(SpacingScale.TWO)
        expect(unalien.hasClass("mt-2")).toBe(false)

    }
}
