package com.nexustools.genericui.ext.alien.dsl

import com.nexustools.genericui.component.layout.Container
import com.nexustools.genericui.ext.dsl.p
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val alienDslExtendedSuite: JestSuiteNode = jestSuite("AlienDslExtendedTest") {

    it("supports alienContainer and unalienContainer with default null blocks and nested children", timeoutMs = 5000L) {
        val root = Container()
        val a1 = root.alienContainer()
        val a2 = root.alienContainer(classes = "a-cls", id = "a-id") {
            p("Inside alien")
            val u1 = unalienContainer()
            expect(u1.children.isEmpty()).toBe(true)
        }
        expect(root.children.size).toBe(2)
        expect(a1.children.isEmpty()).toBe(true)
        expect(a2.id).toBe("a-id")
        expect(a2.hasClass("a-cls")).toBe(true)
        expect(a2.children.size).toBe(2)
    }
}
