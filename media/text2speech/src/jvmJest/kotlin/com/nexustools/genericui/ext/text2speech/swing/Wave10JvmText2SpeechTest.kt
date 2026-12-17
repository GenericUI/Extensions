package com.nexustools.genericui.ext.text2speech.swing

import com.nexustools.genericui.ext.text2speech.SpeechOptions
import com.nexustools.genericui.ext.text2speech.SpeechStatus
import com.nexustools.genericui.ext.text2speech.Text2SpeechErrorCode
import com.nexustools.genericui.ext.text2speech.Text2SpeechException
import com.nexustools.genericui.ext.text2speech.Text2SpeechUnsupportedException
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite
import kotlin.math.abs

@JestSuite
val wave10JvmText2SpeechSuite: JestSuiteNode = jestSuite("Wave10JvmText2SpeechTest") {

    it("covers JvmWindowsSapiDriver rate clamping, lifecycle guards, and SwingText2SpeechImpl null driver", timeoutMs = 15_000L) {
        // 1. SAPI rate conversion roundtrip and boundary clamping
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(0.25f)).toEqual(-10)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(0.05f)).toEqual(-10)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(1.0f)).toEqual(0)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(4.0f)).toEqual(10)
        expect(JvmWindowsSapiDriver.normalizedToSapiRate(12.0f)).toEqual(10)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(-10) - 0.25f) < 0.001f).toBe(true)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(10) - 4.0f) < 0.001f).toBe(true)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(-99) - 0.25f) < 0.001f).toBe(true)
        expect(abs(JvmWindowsSapiDriver.sapiRateToNormalized(99) - 4.0f) < 0.001f).toBe(true)

        // 2. Host driver probe and disposed lifecycle guards
        val driver = JvmWindowsSapiDriver()
        if ("win" !in System.getProperty("os.name").orEmpty().lowercase()) {
            expect(driver.probeSupport()).toBe(false)
            expect(driver.capabilities.isSupported).toBe(false)
            var unsupportedErr: Text2SpeechUnsupportedException? = null
            try {
                driver.defaultSettings()
            } catch (e: Text2SpeechUnsupportedException) {
                unsupportedErr = e
            }
            expect(unsupportedErr).toBeNotNull()
        }

        driver.dispose()
        driver.dispose()
        expect(driver.probeSupport()).toBe(false)

        var disposedSpeak: Text2SpeechException? = null
        try {
            driver.speak("u-disposed", "Hello", SpeechOptions()) {}
        } catch (e: Text2SpeechException) {
            disposedSpeak = e
        }
        expect(disposedSpeak?.errorCode).toEqual(Text2SpeechErrorCode.DISPOSED)

        var disposedPause: Text2SpeechException? = null
        try {
            driver.pause()
        } catch (e: Text2SpeechException) {
            disposedPause = e
        }
        expect(disposedPause?.errorCode).toEqual(Text2SpeechErrorCode.DISPOSED)

        // 3. SwingText2SpeechImpl(driver = null) -> UNSUPPORTED status
        val nullDriverImpl = SwingText2SpeechImpl(driver = null)
        expect(nullDriverImpl.status).toEqual(SpeechStatus.UNSUPPORTED)
        nullDriverImpl.dispose()
    }
}
