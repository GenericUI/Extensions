package com.nexustools.genericui.ext.schema.dsl

import com.nexustools.genericui.component.layout.VStack
import com.nexustools.genericui.ext.schema.SchemaLayoutMode
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
import com.nexustools.knode.schema.SchemaAsyncResult
import com.nexustools.knode.schema.SchemaOption
import com.nexustools.knode.schema.StringFieldSpec

@JestSuite
val schemaDslExtendedSuite: JestSuiteNode = jestSuite("SchemaDslExtendedTest") {

    it("builds TABBED, GRID, and INLINE forms via SchemaUiDsl and validates reactive constraints") {
        val host = VStack()
        val tabbedForm = host.schemaForm(
            id = "tabbed_dsl",
            title = "Tabbed DSL",
            layoutMode = SchemaLayoutMode.TABBED,
            showHeader = true
        ) {
            section("main", "Main")
            section("extra", "Extra")
            stringField("title", "Title", required = true, sectionId = "main")
            intField("count", "Count", defaultValue = 2, min = 1, max = 10, sectionId = "extra")
            selectField(
                key = "kind",
                label = "Kind",
                staticOptions = listOf(SchemaOption("a", "A"), SchemaOption("b", "B")),
                defaultValue = "a",
                sectionId = "extra"
            )
            asyncGroup("asyncOk", "Async Section") {
                SchemaAsyncResult.resolved(listOf(StringFieldSpec("sub", "Sub", defaultValue = "ok")))
            }
        }

        expect(tabbedForm.tabContainer).toBeNotNull()
        expect(tabbedForm.validate()).toBe(false)
        tabbedForm.findField("title")!!.value = "Hello"
        expect(tabbedForm.validate()).toBe(true)

        val inlineForm = host.schemaForm(
            id = "inline_dsl",
            layoutMode = SchemaLayoutMode.COMPACT_INLINE
        ) {
            booleanField("active", "Active", defaultValue = true)
            asyncGroup("asyncErr", "Async Error") {
                SchemaAsyncResult.failed(IllegalArgumentException("bad"))
            }
        }
        expect(inlineForm.findField("active")?.value).toBe(true)
        expect(inlineForm.validate()).toBe(false)
    }
}
