package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.htmlcompat.Div
import com.nexustools.genericui.component.layout.BentoGridItemSpec
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.ext.dsl.important as dslImportant
import com.nexustools.genericui.ext.dsl.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.dsl.res.R
import com.nexustools.genericui.ext.dsl.res.RC
import com.nexustools.genericui.ext.dsl.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave14UiDslCoverageSuite: JestSuiteNode = jestSuite("Wave14UiDslCoverageTest") {

    it("covers default-arg DSL builders, HybridLayoutDsl default lambdas, DslStyleAndBootstrapBuilders.important, and res/RC/Resource", timeoutMs = 15_000L) {
        val root = buildDiv {
            style {
                dslImportant {
                    width = CssLength.px(240f)
                    backgroundColor = RgbaColor.fromHex("#0f172a")
                }
            }

            // Default-arg calls with omitted trailing block/id/classes
            val mounted = mountDslComponent(this, Div())
            expect(mounted.parent).toBe(this)

            val ulEl = ul()
            val olEl = ol()
            val tbl = table()
            val thEl = thead()
            val tbEl = tbody()
            val tfEl = tfoot()
            val trEl = tr()
            expect(ulEl.children.isEmpty()).toBe(true)
            expect(olEl.children.isEmpty()).toBe(true)
            expect(tbl.children.isEmpty()).toBe(true)
            expect(thEl.children.isEmpty()).toBe(true)
            expect(tbEl.children.isEmpty()).toBe(true)
            expect(tfEl.children.isEmpty()).toBe(true)
            expect(trEl.children.isEmpty()).toBe(true)

            collapsibleBottomDockLayout {
                val main = mainContent()
                val dock = dockContent()
                expect(main.children.isEmpty()).toBe(true)
                expect(dock.children.isEmpty()).toBe(true)
            }

            responsiveMasterDetailLayout {
                val m = masterPane()
                val d = detailPane()
                val insp = inspectorPane()
                expect(m.children.isEmpty()).toBe(true)
                expect(d.children.isEmpty()).toBe(true)
                expect(insp.children.isEmpty()).toBe(true)
            }

            responsiveBentoGridLayout {
                val card = bentoCard(BentoGridItemSpec("w14-card", "W14"))
                expect(card.children.isEmpty()).toBe(true)
            }
        }

        // build with default clearFirst = false
        val childCountBefore = root.children.size
        root.build {
            p("appended")
        }
        expect(root.children.size).toEqual(childCountBefore + 1)
        expect(root.style.isImportant(CssProperty.WIDTH)).toBe(true)
        expect(root.style.isImportant(CssProperty.BACKGROUND_COLOR)).toBe(true)

        // Generated R / RC / Resource / GeneratedResourceRegistry
        GeneratedResourceRegistry.ensureInitialized()
        expect(R === Resource).toBe(true)
        expect(RC.drawable === Resource.drawable).toBe(true)
        expect(RC.string === Resource.string).toBe(true)
        expect(RC.color === Resource.color).toBe(true)
        expect(RC.dimen === Resource.dimen).toBe(true)
        expect(RC.integer === Resource.integer).toBe(true)
        expect(RC.bool === Resource.bool).toBe(true)
        expect(RC.raw === Resource.raw).toBe(true)
        expect(RC.font === Resource.font).toBe(true)
        expect(RC.xml === Resource.xml).toBe(true)
        expect(RC.style === Resource.style).toBe(true)

        val strId = ResourceID(0x709F0D31, ResourceType.STRING, "w14_dsl_str")
        val rawId = ResourceID(0x709F0D32, ResourceType.RAW, "w14_dsl_raw")
        expect(Resource.getString(strId)).toEqual("w14_dsl_str")
        expect(RC.getString(strId)).toEqual("w14_dsl_str")
        expect(RC.getString(strId, "arg")).toEqual("w14_dsl_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(RC.icon(rawId).startsWith("res://")).toBe(true)
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
