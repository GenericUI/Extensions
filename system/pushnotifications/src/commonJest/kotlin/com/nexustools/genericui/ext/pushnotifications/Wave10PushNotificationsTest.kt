package com.nexustools.genericui.ext.pushnotifications

import com.nexustools.genericui.ext.pushnotifications.res.GeneratedResourceRegistry
import com.nexustools.genericui.ext.pushnotifications.res.R
import com.nexustools.genericui.ext.pushnotifications.res.RC
import com.nexustools.genericui.ext.pushnotifications.res.Resource
import com.nexustools.genericui.resources.ResourceID
import com.nexustools.genericui.resources.ResourceType
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val wave10PushNotificationsSuite: JestSuiteNode = jestSuite("Wave10PushNotificationsTest") {

    it("covers generated R/RC/Resource/GeneratedResourceRegistry accessors and helpers", timeoutMs = 10_000L) {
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

        val strId = ResourceID(0x709F0101, ResourceType.STRING, "w10_push_str")
        val rawId = ResourceID(0x709F0102, ResourceType.RAW, "w10_push_raw")
        expect(Resource.getString(strId)).toEqual("w10_push_str")
        expect(RC.getString(strId)).toEqual("w10_push_str")
        expect(RC.getString(strId, "arg1")).toEqual("w10_push_str")
        expect(Resource.getColor(strId)).toEqual(RC.getColor(strId))
        expect(Resource.getDimenPx(strId)).toEqual(RC.getDimen(strId))
        expect(Resource.getInteger(strId)).toEqual(0)
        expect(Resource.getBool(strId)).toBe(false)
        expect(Resource.getUrl(rawId).isNotEmpty()).toBe(true)
        expect(rawId.getUrl()).toEqual(Resource.getUrl(rawId))
        expect(RC.getDrawable(rawId)).toBeNull()
        expect(Resource.getBytes(rawId)).toBeNull()
        expect(Resource.openReadable(rawId)).toBeNull()
        expect(Resource.openStream(rawId)).toBeNull()
        expect(Resource.getImageBuffer(rawId)).toBeNotNull()
    }
}
