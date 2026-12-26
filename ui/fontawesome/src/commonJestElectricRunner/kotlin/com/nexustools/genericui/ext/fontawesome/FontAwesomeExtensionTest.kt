package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.enums.bootstrap.BootstrapSize
import com.nexustools.genericui.enums.bootstrap.BootstrapType
import com.nexustools.genericui.enums.system.BackendTarget
import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.style.font.FontRegistry
import com.nexustools.genericui.tests.JestElectricRunner
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode

@JestSuite
val fontAwesomeExtensionSuite: JestSuiteNode = JestElectricRunner.suite(
    suiteName = "FontAwesomeExtensionTest",
    visualOnWindows = false
) {
    beforeEach {
        FontAwesomeCatalog.clearProPack(unregisterFontsFromRegistry = true)
        FontAwesomeRenderer.shared.clearRasterCache()
        FontAwesomeRenderer.defaultCapabilities = FontAwesomeBackendCapabilities.forTarget(BackendTarget.Web)
    }

    afterEach {
        FontAwesomeCatalog.clearProPack(unregisterFontsFromRegistry = true)
        FontAwesomeRenderer.shared.clearRasterCache()
        FontAwesomeRenderer.defaultCapabilities = FontAwesomeBackendCapabilities.forTarget(BackendTarget.Web)
    }

    it("resolves built-in FontAwesome Free icons by name, prefix, alias, and search") {
        expect(FontAwesomeCatalog.freeIconCount > 20).toBe(true)

        val house = FontAwesomeCatalog.require("house")
        expect(house.name).toEqual("house")
        expect(house.codepointHex()).toEqual("f015")
        expect(house.isPro).toBe(false)

        val prefixed = FontAwesomeCatalog.find("  FA-House  ")
        expect(prefixed?.name).toEqual("house")

        val alias = FontAwesomeCatalog.find("home")
        expect(alias?.name).toEqual("house")

        val searchAlias = FontAwesomeCatalog.find("search")
        expect(searchAlias?.name).toEqual("magnifying-glass")

        val brands = FontAwesomeCatalog.search("git", style = FontAwesomeIconStyle.BRANDS)
        expect(brands.any { it.name == "github" }).toBe(true)

        val regular = FontAwesomeCatalog.search("star", style = FontAwesomeIconStyle.REGULAR)
        expect(regular.any { it.name == "star" }).toBe(true)

        var threw = false
        try {
            FontAwesomeCatalog.require("definitely-not-a-real-icon")
        } catch (_: GenericUiException) {
            threw = true
        }
        expect(threw).toBe(true)
    }

    it("supports licensed FontAwesome Pro pack overrides without bundling Pro assets") {
        val proEntry = FontAwesomeIconEntry(
            name = "sparkle-pro",
            codepoint = 0xE299,
            styles = setOf(FontAwesomeIconStyle.DUOTONE, FontAwesomeIconStyle.LIGHT),
            viewBoxWidth = 512,
            viewBoxHeight = 512,
            svgPath = "M256 32L320 256L256 480L192 256Z",
            secondarySvgPath = "M32 256L256 192L480 256L256 320Z",
            aliases = setOf("sparkle"),
            isPro = true
        )
        val fakeFontBytes = byteArrayOf(0x00, 0x01, 0x00, 0x00)
        val pack = FontAwesomeProPack(
            packId = "test-pro",
            version = "6.7.2",
            iconEntries = mapOf("sparkle-pro" to proEntry),
            svgPathOverrides = mapOf(("house" to FontAwesomeIconStyle.SHARP_SOLID) to "M0 0H512V512H0Z"),
            fontBytesByStyle = mapOf(FontAwesomeIconStyle.DUOTONE to fakeFontBytes),
            fontFamilyOverrides = mapOf(FontAwesomeIconStyle.DUOTONE to "Font Awesome 6 Duotone Test")
        )

        expect(FontAwesomeCatalog.find("sparkle-pro")).toBe(null)

        FontAwesomeCatalog.registerProPack(pack, registerFontsInRegistry = true)
        expect(FontAwesomeCatalog.proPack?.packId).toEqual("test-pro")
        expect(FontAwesomeCatalog.isFontAvailable(FontAwesomeIconStyle.DUOTONE)).toBe(true)
        expect(FontRegistry.getEmbeddedFontBytes("Font Awesome 6 Duotone Test") != null).toBe(true)

        val resolvedPro = FontAwesomeCatalog.require("sparkle")
        expect(resolvedPro.name).toEqual("sparkle-pro")
        expect(resolvedPro.isPro).toBe(true)

        val overriddenHouse = FontAwesomeCatalog.require("house", FontAwesomeIconStyle.SHARP_SOLID)
        expect(overriddenHouse.svgPath).toEqual("M0 0H512V512H0Z")

        val duotoneSvg = FontAwesomeVectorBuilder.toSvg(
            entry = resolvedPro,
            style = FontAwesomeIconStyle.DUOTONE,
            sizePx = 24,
            colorHex = "#ff3366",
            secondaryOpacity = 0.35f
        )
        expect(duotoneSvg.contains("fill-opacity=\"0.35\"")).toBe(true)
        expect(duotoneSvg.contains("fa-duotone fa-sparkle-pro")).toBe(true)

        FontAwesomeCatalog.clearProPack(unregisterFontsFromRegistry = true)
        expect(FontAwesomeCatalog.find("sparkle-pro")).toBe(null)
        expect(FontRegistry.getEmbeddedFontBytes("Font Awesome 6 Duotone Test")).toBe(null)
    }

    it("enforces strict 3-tier native rendering fallback selection") {
        val renderer = FontAwesomeRenderer()

        val svgCaps = FontAwesomeBackendCapabilities(
            supportsSvg = true,
            supportsAndroidVectorXml = false,
            supportsMultiFont = true,
            supportsRasterDrawable = true
        )
        val svgResult = renderer.resolveDrawable("house", FontAwesomeIconStyle.SOLID, 24, "#112233", capabilities = svgCaps)
        expect(svgResult.tier).toBe(FontAwesomeRenderTier.VECTOR_SVG)
        expect((svgResult as FontAwesomeResolvedDrawable.Svg).svgMarkup.contains("<svg")).toBe(true)

        val androidCaps = FontAwesomeBackendCapabilities.forTarget(BackendTarget.Android)
        val xmlResult = renderer.resolveDrawable("house", FontAwesomeIconStyle.SOLID, 24, "#112233", capabilities = androidCaps)
        expect(xmlResult.tier).toBe(FontAwesomeRenderTier.VECTOR_ANDROID_XML)
        expect((xmlResult as FontAwesomeResolvedDrawable.AndroidVectorXml).vectorXml.contains("<vector")).toBe(true)

        val fontOnlyCaps = FontAwesomeBackendCapabilities(
            supportsSvg = false,
            supportsAndroidVectorXml = false,
            supportsMultiFont = true,
            supportsRasterDrawable = true
        )
        // Without a registered font, falls straight through to Tier 3 lazy raster
        val noFontFallback = renderer.resolveDrawable("house", FontAwesomeIconStyle.SOLID, 16, "#000000", capabilities = fontOnlyCaps)
        expect(noFontFallback.tier).toBe(FontAwesomeRenderTier.LAZY_RASTER)

        // With registered font bytes, selects Tier 2 direct glyph font rendering
        FontAwesomeCatalog.registerStyleFont(FontAwesomeIconStyle.BRANDS, byteArrayOf(1, 2, 3, 4))
        val glyphResult = renderer.resolveDrawable("github", FontAwesomeIconStyle.BRANDS, 16, "#ffffff", capabilities = fontOnlyCaps)
        expect(glyphResult.tier).toBe(FontAwesomeRenderTier.GLYPH_FONT)
        expect((glyphResult as FontAwesomeResolvedDrawable.GlyphFont).glyph.length).toBe(1)

        val noneCaps = FontAwesomeBackendCapabilities(
            supportsSvg = false,
            supportsAndroidVectorXml = false,
            supportsMultiFont = false,
            supportsRasterDrawable = false
        )
        var failed = false
        try {
            renderer.selectTier(FontAwesomeIconStyle.SOLID, noneCaps)
        } catch (_: GenericUiException) {
            failed = true
        }
        expect(failed).toBe(true)
    }

    it("lazily rasterizes and caches only requested icons in Tier 3") {
        val renderer = FontAwesomeRenderer()
        val rasterOnlyCaps = FontAwesomeBackendCapabilities(
            supportsSvg = false,
            supportsAndroidVectorXml = false,
            supportsMultiFont = false,
            supportsRasterDrawable = true
        )

        // Must never pre-generate rasters for the catalog
        expect(renderer.rasterGenerationCount).toBe(0)
        expect(renderer.cachedRasterCount).toBe(0)

        val firstHouse = renderer.resolveDrawable(
            iconName = "house",
            style = FontAwesomeIconStyle.SOLID,
            sizePx = 24,
            colorHex = "#3366ff",
            capabilities = rasterOnlyCaps
        ) as FontAwesomeResolvedDrawable.RasterBuffer
        expect(firstHouse.fromCache).toBe(false)
        expect(renderer.rasterGenerationCount).toBe(1)
        expect(renderer.cachedRasterCount).toBe(1)

        // Verify rasterizer actually drew opaque pixels inside the buffer
        var opaquePixels = 0
        for (y in 0 until firstHouse.buffer.height) {
            for (x in 0 until firstHouse.buffer.width) {
                if (firstHouse.buffer.getPixel(x, y).a > 0) {
                    opaquePixels++
                }
            }
        }
        expect(opaquePixels > 0).toBe(true)

        // Repeat lookup hits cache without re-rasterizing
        val secondHouse = renderer.resolveDrawable(
            iconName = "house",
            style = FontAwesomeIconStyle.SOLID,
            sizePx = 24,
            colorHex = "#3366ff",
            capabilities = rasterOnlyCaps
        ) as FontAwesomeResolvedDrawable.RasterBuffer
        expect(secondHouse.fromCache).toBe(true)
        expect(renderer.rasterGenerationCount).toBe(1)
        expect(secondHouse.buffer).toBe(firstHouse.buffer)

        // Unused icons remain completely uncached
        val unusedKey = FontAwesomeCacheKey("trash", FontAwesomeIconStyle.SOLID, 24, "#3366ff")
        expect(renderer.isRasterCached(unusedKey)).toBe(false)

        // Requesting a second icon increments generation count by exactly 1
        renderer.resolveDrawable(
            iconName = "play",
            style = FontAwesomeIconStyle.SOLID,
            sizePx = 24,
            colorHex = "#3366ff",
            capabilities = rasterOnlyCaps
        )
        expect(renderer.rasterGenerationCount).toBe(2)
        expect(renderer.cachedRasterCount).toBe(2)

        renderer.clearRasterCache()
        expect(renderer.cachedRasterCount).toBe(0)
        expect(renderer.rasterGenerationCount).toBe(0)
    }

    it("builds FontAwesomeIcon and FontAwesomeButton widgets across rendering tiers") {
        val renderer = FontAwesomeRenderer()
        val svgCaps = FontAwesomeBackendCapabilities.forTarget(BackendTarget.Web)
        val icon = FontAwesomeIcon(
            iconName = "check",
            iconStyle = FontAwesomeIconStyle.SOLID,
            sizePx = 20,
            colorHex = "#00aa55",
            drawableProvider = renderer,
            capabilities = svgCaps
        )
        expect(icon.activeTier).toBe(FontAwesomeRenderTier.VECTOR_SVG)
        expect(renderer.cachedRasterCount).toBe(0)

        var clicks = 0
        val button = FontAwesomeButton(
            iconName = "plus",
            text = "Add Item",
            iconStyle = FontAwesomeIconStyle.SOLID,
            iconSizePx = 18,
            iconColorHex = "#ffffff",
            type = BootstrapType.PRIMARY,
            size = BootstrapSize.SM,
            tooltipText = "Add a new entry",
            drawableProvider = renderer,
            capabilities = FontAwesomeBackendCapabilities.forTarget(BackendTarget.Curses)
        )
        button.onClick = { clicks++ }
        button.onClick?.invoke()

        expect(clicks).toBe(1)
        expect(button.text).toEqual("Add Item")
        expect(button.activeTier).toBe(FontAwesomeRenderTier.LAZY_RASTER)
        expect(renderer.cachedRasterCount).toBe(1)

        button.iconName = "minus"
        expect(button.iconName).toEqual("minus")
        expect(renderer.cachedRasterCount).toBe(2)
    }
}
