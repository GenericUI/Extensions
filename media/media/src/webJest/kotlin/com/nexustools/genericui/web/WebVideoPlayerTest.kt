package com.nexustools.genericui.web

import com.nexustools.genericui.component.media.MediaSourceOptions
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.jestSuite
@JestSuite
val webVideoPlayerSuite: JestSuiteNode = jestSuite("WebVideoPlayerTest") {

    it("testTimelineOriginOffsetStreamSimulatedSeekingIgnoresSpuriousPauseAndSkipsZeroSeekOnLoadedMetadata", timeoutMs = 10_000L) {

        val player = WebVideoPlayerImpl()
        val playingStates = mutableListOf<Boolean>()
        val timeUpdates = mutableListOf<Double>()
        player.setOnPlayingStateChanged { playingStates.add(it) }
        player.setOnTimeUpdate { timeUpdates.add(it) }

        // 1. Load initial stream with explicit timelineOriginIsSeekOffset = true and primeInitialFrame = false
        val initialStreamUrl = "http://localhost:7070/v1/stream/ep1"
        player.setSource(
            initialStreamUrl,
            MediaSourceOptions(
                seekOffsetSeconds = 0.0,
                durationOverrideSeconds = 1420.0,
                timelineOriginIsSeekOffset = true,
                byteRangeSeekable = false,
                primeInitialFrame = false
            )
        )
        expect(player.getDurationSeconds()).toEqual(1420.0)
        expect(player.getCurrentTimeSeconds()).toEqual(0.0)

        // On loadedmetadata of a paused offset-origin stream at 0s, it must NOT seek to 0.001s
        player.nativeWidget.dispatchFromBrowser("loadedmetadata", null)
        expect(player.nativeWidget.getAttribute("data-last-seek-sec")).toBeNull()

        // Start playback
        player.play()
        expect(player.isPlaying()).toBe(true)
        expect(playingStates).toEqual(listOf(true))

        // 2. Simulate a +15s seek with timelineOriginIsSeekOffset = true while playing
        val seekStreamUrl = "$initialStreamUrl?offset=15"
        player.setSource(
            seekStreamUrl,
            MediaSourceOptions(
                seekOffsetSeconds = 15.0,
                durationOverrideSeconds = 1420.0,
                timelineOriginIsSeekOffset = true,
                byteRangeSeekable = false
            )
        )
        player.play()
        expect(player.isPlaying()).toBe(true)
        expect(player.getCurrentTimeSeconds()).toEqual(15.0)

        // Browser's peer.load() queues an automatic "pause" event before the new stream's metadata arrives;
        // WebVideoPlayerImpl must ignore this spurious pause while isChangingSource && wantsPlayback is true!
        player.nativeWidget.dispatchFromBrowser("pause", null)
        expect(player.isPlaying()).toBe(true)
        expect(playingStates.contains(false)).toBe(false)

        // Now metadata and timeupdate arrive from the new stream starting at relative 0.0s -> 2.5s
        player.nativeWidget.dispatchFromBrowser("loadedmetadata", null)
        expect(player.nativeWidget.getAttribute("data-last-seek-sec")).toBeNull()
        player.nativeWidget.dispatchFromBrowser("timeupdate", 2.5)
        expect(kotlin.math.abs((player.getCurrentTimeSeconds()) - (17.5)) <= (0.001)).toBe(true)
        expect(kotlin.math.abs((timeUpdates.last()) - (17.5)) <= (0.001)).toBe(true)

        // Explicit user pause() after stream is playing must transition to false normally
        player.pause()
        expect(player.isPlaying()).toBe(false)
        expect(playingStates.last()).toEqual(false)
        player.dispose()

    }

    it("testPrimeInitialFrameOptionSeeksOnLoadedMetadataWhenPausedAtZero", timeoutMs = 10_000L) {
        val player = WebVideoPlayerImpl()
        player.setSource(
            "https://example.com/movie.mp4",
            MediaSourceOptions(
                seekOffsetSeconds = 0.0,
                durationOverrideSeconds = 120.0,
                timelineOriginIsSeekOffset = false,
                byteRangeSeekable = true,
                primeInitialFrame = true
            )
        )
        player.nativeWidget.dispatchFromBrowser("loadedmetadata", null)
        expect(player.nativeWidget.getAttribute("data-last-seek-sec")).toEqual("0.001")
        player.dispose()
    }
}
