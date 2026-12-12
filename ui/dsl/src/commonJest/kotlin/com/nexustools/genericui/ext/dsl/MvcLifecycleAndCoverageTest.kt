package com.nexustools.genericui.ext.dsl

import com.nexustools.genericui.component.document.BookContainer
import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.component.typography.Heading
import com.nexustools.genericui.component.typography.Text
import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.bootstrap.BootstrapWidth
import com.nexustools.genericui.enums.bootstrap.DisplayMode
import com.nexustools.genericui.enums.bootstrap.SpacingScale
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.document.PrintPageOrientation
import com.nexustools.genericui.enums.document.PrintPageSize
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

private class CounterMvcModel(var count: Int = 0) : MvcModel()

private class DefaultPrefixMvcView(model: CounterMvcModel) : MvcView<CounterMvcModel>(model) {
    var renderCount = 0
    override fun Container.render() {
        renderCount++
        h1("Count=${model.count}")
    }
}

private class AnyModelMvcView(
    model: Any,
    classPrefix: String = "any-mvc"
) : MvcView<Any>(model, classPrefix) {
    var renderCount = 0
    override fun Container.render() {
        renderCount++
        val text = when (val m = model) {
            is CounterMvcModel -> "mvc:${m.count}"
            else -> "plain:$m"
        }
        p(text)
    }
}

private class DefaultHooksMvcController(
    model: CounterMvcModel,
    view: DefaultPrefixMvcView
) : MvcController<CounterMvcModel, DefaultPrefixMvcView>(model, view)

private class CustomPlainMvcController(
    model: Any,
    view: AnyModelMvcView
) : MvcController<Any, AnyModelMvcView>(model, view)

@JestSuite
val mvcLifecycleAndCoverageSuite: JestSuiteNode = jestSuite("MvcLifecycleAndCoverageTest") {

    it("covers MvcModel listener add remove and safe notification iteration") {
        val model = CounterMvcModel(1)
        var firstCalls = 0
        var secondCalls = 0

        lateinit var selfRemovingListener: () -> Unit
        val persistentListener: () -> Unit = { secondCalls++ }
        selfRemovingListener = {
            firstCalls++
            model.removeChangeListener(selfRemovingListener)
        }

        // Notify with zero listeners
        model.notifyModelChanged()
        expect(firstCalls).toEqual(0)

        model.addChangeListener(selfRemovingListener)
        model.addChangeListener(persistentListener)
        model.notifyModelChanged()
        expect(firstCalls).toEqual(1)
        expect(secondCalls).toEqual(1)

        // selfRemovingListener removed itself during iteration; second notify only invokes persistentListener
        model.notifyModelChanged()
        expect(firstCalls).toEqual(1)
        expect(secondCalls).toEqual(2)

        // Removing non-existent listener is safe, removing persistent stops all notifications
        model.removeChangeListener(selfRemovingListener)
        model.removeChangeListener(persistentListener)
        model.notifyModelChanged()
        expect(firstCalls).toEqual(1)
        expect(secondCalls).toEqual(2)
    }

    it("covers MvcView default classPrefix autoRefresh toggle model setter bindModel transitions and dispose") {
        val modelA = CounterMvcModel(10)
        val view = DefaultPrefixMvcView(modelA)

        expect(view.model === modelA).toBe(true)
        expect(view.autoRefreshOnModelChange).toBe(true)
        expect(view.renderCount).toEqual(0)

        // Auto-refresh on model change when enabled
        modelA.notifyModelChanged()
        expect(view.renderCount).toEqual(1)
        expect((view.children[0] as Heading).text).toEqual("Count=10")

        // Disable autoRefreshOnModelChange -> notify does not re-render
        view.autoRefreshOnModelChange = false
        expect(view.autoRefreshOnModelChange).toBe(false)
        modelA.count = 20
        modelA.notifyModelChanged()
        expect(view.renderCount).toEqual(1)

        // Re-enable autoRefresh and bindModel from MvcModel to MvcModel (detaches modelA listener)
        view.autoRefreshOnModelChange = true
        val modelB = CounterMvcModel(30)
        view.bindModel(modelB)
        expect(view.model === modelB).toBe(true)
        expect(view.renderCount).toEqual(2)
        expect((view.children[0] as Heading).text).toEqual("Count=30")

        // Old modelA was detached from listener when rebound via bindModel
        modelA.notifyModelChanged()
        expect(view.renderCount).toEqual(2)

        val modelC = CounterMvcModel(40)
        view.bindModel(modelC)
        expect(view.renderCount).toEqual(3)
        expect((view.children[0] as Heading).text).toEqual("Count=40")

        // Old modelB was detached from listener when rebound to modelC
        modelB.notifyModelChanged()
        expect(view.renderCount).toEqual(3)

        // New modelC triggers refresh
        modelC.count = 45
        modelC.notifyModelChanged()
        expect(view.renderCount).toEqual(4)
        expect((view.children[0] as Heading).text).toEqual("Count=45")

        // Direct model property setter + explicit refreshView (dispose detaches current model listener)
        view.dispose()
        modelC.count = 50
        modelC.notifyModelChanged()
        expect(view.renderCount).toEqual(4)

        val modelD = CounterMvcModel(60)
        view.model = modelD
        expect(view.model === modelD).toBe(true)
        view.refreshView()
        expect(view.renderCount).toEqual(5)
        expect((view.children[0] as Heading).text).toEqual("Count=60")
    }

    it("covers MvcView bindModel between MvcModel and non-MvcModel and default MvcController hooks") {
        val mvcModel = CounterMvcModel(7)
        val anyView = AnyModelMvcView(mvcModel)
        expect(anyView.renderCount).toEqual(0)

        // MvcModel -> non-MvcModel
        anyView.bindModel("raw-state")
        expect(anyView.renderCount).toEqual(1)
        expect((anyView.children[0] as Text).text).toEqual("plain:raw-state")
        mvcModel.notifyModelChanged()
        expect(anyView.renderCount).toEqual(1)

        // non-MvcModel -> MvcModel
        val mvcModel2 = CounterMvcModel(99)
        anyView.bindModel(mvcModel2)
        expect(anyView.renderCount).toEqual(2)
        expect((anyView.children[0] as Text).text).toEqual("mvc:99")
        mvcModel2.count = 100
        mvcModel2.notifyModelChanged()
        expect(anyView.renderCount).toEqual(3)
        expect((anyView.children[0] as Text).text).toEqual("mvc:100")

        // non-MvcModel controller updateModel path
        val plainController = CustomPlainMvcController("start", anyView)
        plainController.attach()
        expect(plainController.isAttached).toBe(true)
        expect(anyView.renderCount).toEqual(4)
        plainController.updateModel { }
        expect(anyView.renderCount).toEqual(5)
        plainController.detach()
        expect(plainController.isAttached).toBe(false)
        anyView.dispose()

        // Default MvcController with un-overridden onAttach() and onDetach()
        val model = CounterMvcModel(5)
        val view = DefaultPrefixMvcView(model)
        val controller = DefaultHooksMvcController(model, view)
        expect(controller.model === model).toBe(true)
        expect(controller.view === view).toBe(true)
        expect(controller.isAttached).toBe(false)

        controller.attach()
        controller.attach()
        expect(controller.isAttached).toBe(true)
        expect(view.renderCount).toEqual(1)

        controller.updateModel { count += 3 }
        expect(model.count).toEqual(8)
        expect(view.renderCount).toEqual(2)
        expect((view.children[0] as Heading).text).toEqual("Count=8")

        controller.detach()
        controller.detach()
        expect(controller.isAttached).toBe(false)
        view.dispose()
    }

    it("covers DslDocumentBuilders defaults blank classes/id and explicit options") {
        val root = buildDiv {
            // All default arguments on bookContainer and page
            bookContainer {
                page {}
                page(title = "Titled Only")
                page(title = "Blank Attrs", classes = "   ", id = "   ") {
                    p("Inside blank attrs page")
                }
                page(title = "Full Page", classes = "custom-page", id = "page-full") {
                    h2("Chapter 1")
                }
            }
            // Explicit arguments including blank classes/id vs non-blank
            bookContainer(
                pageSize = PrintPageSize.LETTER,
                orientation = PrintPageOrientation.LANDSCAPE,
                marginMm = 20f,
                documentTitle = "Annual Report",
                classes = "   ",
                id = "   "
            ) {
                page(title = "Summary") {
                    p("Summary text")
                }
            }
            bookContainer(
                pageSize = PrintPageSize.LEGAL,
                orientation = PrintPageOrientation.PORTRAIT,
                marginMm = 15f,
                documentTitle = "Legal Brief",
                classes = "legal-doc",
                id = "legal-book"
            )
        }

        expect(root.children.size).toEqual(3)

        val defaultBook = root.children[0] as BookContainer
        expect(defaultBook.pageSize).toEqual(PrintPageSize.A4)
        expect(defaultBook.orientation).toEqual(PrintPageOrientation.PORTRAIT)
        expect(defaultBook.marginMm).toEqual(12f)
        expect(defaultBook.documentTitle).toEqual("Document")
        expect(defaultBook.pages.size).toEqual(4)
        expect(defaultBook.pages[0].pageTitle).toEqual("")
        expect(defaultBook.pages[1].pageTitle).toEqual("Titled Only")
        expect(defaultBook.pages[2].id).toBeNull()
        expect(defaultBook.pages[2].children.size).toEqual(1)
        expect(defaultBook.pages[3].id).toEqual("page-full")
        expect(defaultBook.pages[3].hasClass("custom-page")).toBe(true)

        val letterBook = root.children[1] as BookContainer
        expect(letterBook.pageSize).toEqual(PrintPageSize.LETTER)
        expect(letterBook.orientation).toEqual(PrintPageOrientation.LANDSCAPE)
        expect(letterBook.marginMm).toEqual(20f)
        expect(letterBook.documentTitle).toEqual("Annual Report")
        expect(letterBook.id).toBeNull()

        val legalBook = root.children[2] as BookContainer
        expect(legalBook.id).toEqual("legal-book")
        expect(legalBook.hasClass("legal-doc")).toBe(true)
        expect(legalBook.pages.size).toEqual(0)
    }

    it("covers DslStyleAndBootstrapBuilders important bitmask and bootstrap utilities") {
        val root = buildDiv {
            style {
                cursor = CssCursor.POINTER
                borderRadius = CssCornerRadii.px(4f)
                important {
                    width = CssLength.px(320f)
                    backgroundColor = RgbaColor.fromHex("#1e293b")
                }
            }
            bootstrap {
                type = BootstrapType.INFO
                size = BootstrapSize.SM
                outline = false
                display = DisplayMode.GRID
                padding = SpacingScale.S4
                width = BootstrapWidth.W_75
            }
        }

        expect(root.style.cursor).toEqual(CssCursor.POINTER)
        expect(root.style.isImportant(CssProperty.CURSOR)).toBe(false)
        expect(root.style.width).toEqual(CssLength.px(320f))
        expect(root.style.isImportant(CssProperty.WIDTH)).toBe(true)
        expect(root.style.isImportant(CssProperty.BACKGROUND_COLOR)).toBe(true)
        expect(root.bootstrap.type).toEqual(BootstrapType.INFO)
        expect(root.bootstrap.display).toEqual(DisplayMode.GRID)
        expect(root.bootstrap.padding).toEqual(SpacingScale.S4)
        expect(root.bootstrap.width).toEqual(BootstrapWidth.W_75)
    }
}
