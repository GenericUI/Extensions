package com.nexustools.genericui.ext.webview.desktop.css

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssAnimationDirection
import com.nexustools.genericui.enums.css.CssAnimationFillMode
import com.nexustools.genericui.enums.css.CssAnimationPlayState
import com.nexustools.genericui.enums.css.CssBackgroundAttachment
import com.nexustools.genericui.enums.css.CssBackgroundClip
import com.nexustools.genericui.enums.css.CssBackgroundOrigin
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBorderCollapse
import com.nexustools.genericui.enums.css.CssBorderStyle
import com.nexustools.genericui.enums.css.CssBoxSizing
import com.nexustools.genericui.enums.css.CssClear
import com.nexustools.genericui.enums.css.CssCursor
import com.nexustools.genericui.enums.css.CssDisplay
import com.nexustools.genericui.enums.css.CssFloat
import com.nexustools.genericui.enums.css.CssFontStyle
import com.nexustools.genericui.enums.css.CssGenericFontFamily
import com.nexustools.genericui.enums.css.CssGridAutoFlow
import com.nexustools.genericui.enums.css.CssJustifyItems
import com.nexustools.genericui.enums.css.CssJustifySelf
import com.nexustools.genericui.enums.css.CssListStyleType
import com.nexustools.genericui.enums.css.CssPointerEvents
import com.nexustools.genericui.enums.css.CssPosition
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssUserSelect
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssBinaryCodec
import com.nexustools.genericui.ext.webview.desktop.css.cache.WebCssEnumSchemaHash
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssAnimationSpec
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCustomCursor
import com.nexustools.genericui.style.css.CssEdgeLengths
import com.nexustools.genericui.style.css.CssFilter
import com.nexustools.genericui.style.css.CssFontFamily
import com.nexustools.genericui.style.css.CssGridArea
import com.nexustools.genericui.style.css.CssGridLine
import com.nexustools.genericui.style.css.CssGridPlacement
import com.nexustools.genericui.style.css.CssGridRepeatCount
import com.nexustools.genericui.style.css.CssGridTemplateAreas
import com.nexustools.genericui.style.css.CssGridTrackList
import com.nexustools.genericui.style.css.CssGridTrackSize
import com.nexustools.genericui.style.css.CssIterationCount
import com.nexustools.genericui.style.css.CssLength
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.jest.dsl.JestSuite
import com.nexustools.knode.jest.dsl.JestSuiteNode
import com.nexustools.knode.jest.dsl.expect
import com.nexustools.knode.jest.dsl.jestSuite

@JestSuite
val webCssBinaryCodecSuite: JestSuiteNode = jestSuite("WebCssBinaryCodecTest") {

    it("roundTripsFullCssStylesheetWithSelectorsL4MediaKeyframesAndVarTokens") {
        val css = """
            @import "tokens.css";
            :root {
                --brand: #336699;
                --spacing: 12px;
            }
            @media screen and (min-width: 640px) and (max-width: 1440px) {
                ul > li.item:nth-child(2n+1 of .active):not(.disabled):is(.card, .panel):where([data-role="primary" i]):has(> span.badge)::before {
                    display: flex;
                    position: relative;
                    top: calc(10% + 4px);
                    width: clamp(100px, 50vw, 480px);
                    min-height: 44px;
                    margin: 8px 16px;
                    padding: var(--spacing, 8px) 16px;
                    color: var(--brand) !important;
                    background-color: rgba(15, 23, 42, 0.9);
                    background-image: linear-gradient(135deg, #112233 0%, #445566 100%);
                    background-size: cover;
                    background-position: center center;
                    background-repeat: no-repeat;
                    border: 2px solid #224466;
                    border-radius: 10px;
                    box-shadow: 0 4px 12px rgba(0, 0, 0, 0.35), inset 0 1px 0 rgba(255, 255, 255, 0.2);
                    text-shadow: 1px 1px 2px rgba(0, 0, 0, 0.5);
                    font-family: "Inter", sans-serif;
                    font-size: 1.25rem;
                    font-weight: 700;
                    line-height: 1.4;
                    letter-spacing: 0.02em;
                    text-align: center;
                    flex-direction: row;
                    flex-wrap: wrap;
                    justify-content: space-between;
                    align-items: center;
                    gap: 8px 12px;
                    overflow: hidden auto;
                    transform: translate(10px, -4px) scale(1.05) rotate(12deg);
                    filter: blur(2px) brightness(1.1) drop-shadow(0 2px 4px rgba(0, 0, 0, 0.4));
                    backdrop-filter: blur(6px);
                    transition: transform 250ms cubic-bezier(0.2, 0.8, 0.2, 1) 10ms;
                    animation: pulse 1.5s ease-in-out 0s infinite alternate both running;
                    content: "badge";
                    opacity: 0.95;
                }
            }
            :host(.themed) {
                border-color: var(--brand);
                grid-template-columns: repeat(3, minmax(80px, 1fr));
                grid-template-rows: auto 1fr;
                grid-template-areas: "head head head" "nav main main";
                grid-auto-flow: row dense;
                aspect-ratio: 16 / 9;
            }
            @keyframes pulse {
                0% {
                    opacity: 0.3;
                    transform: scale(0.95);
                }
                100% {
                    opacity: 1;
                    transform: scale(1.05);
                }
            }
        """.trimIndent()

        val tokensCss = ":root { --token-base: 16px; }"
        val compiled = WebCssStylesheetCompiler.compileStyleSheet(
            cssText = css,
            baseUrl = "https://example.test/styles/app.css",
            importResolver = { spec, _ ->
                if (spec == "tokens.css") {
                    WebCompiledImportRef(
                        resolvedUrl = "https://example.test/styles/tokens.css",
                        contentSha256Hex = WebCssEnumSchemaHash.sha256Hex(tokensCss.encodeToByteArray()),
                        etag = "\"tok-v1\"",
                        lastModified = "Wed, 21 Oct 2026 07:28:00 GMT"
                    ) to tokensCss
                } else {
                    null
                }
            }
        )

        val encoded = WebCssBinaryCodec.encode(compiled)
        expect(encoded[0]).toBe(WebCssBinaryCodec.MAGIC_BYTES_0)
        expect(encoded[1]).toBe(WebCssBinaryCodec.MAGIC_BYTES_1)
        expect(encoded[2]).toBe(WebCssBinaryCodec.MAGIC_BYTES_2)
        expect(encoded[3]).toBe(WebCssBinaryCodec.MAGIC_BYTES_3)
        expect(encoded.size > WebCssBinaryCodec.HEADER_SIZE_BYTES + 4).toBe(true)

        val hdr = ReadableByteBuffer(encoded, ByteOrder.LITTLE_ENDIAN)
        hdr.skip(4)
        expect(hdr.nextInt()).toBe(WebCssBinaryCodec.FORMAT_VERSION)
        expect(hdr.nextInt()).toBe(WebCssEnumSchemaHash.enumSchemaHash)

        val decoded = WebCssBinaryCodec.decode(encoded)
        expect(decoded.sourceUrl).toBe(compiled.sourceUrl)
        expect(decoded.sourceSha256Hex).toBe(compiled.sourceSha256Hex)
        expect(decoded.imports).toEqual(compiled.imports)
        expect(decoded.rules.size).toBe(compiled.rules.size)
        expect(decoded.rules).toEqual(compiled.rules)
        expect(decoded.keyframes.size).toBe(compiled.keyframes.size)
        expect(decoded.keyframes).toEqual(compiled.keyframes)

        val complexRule = decoded.rules.firstOrNull { it.mediaQuery != null }
        expect(complexRule != null).toBe(true)
        val sel = complexRule!!.selectors.first()
        expect(sel.pseudoElement).toBe("before")
        expect(sel.compounds.last().nthMatchers.size).toBe(1)
        expect(sel.compounds.last().nthMatchers.first().filterSelectors.isNotEmpty()).toBe(true)
        expect(sel.compounds.last().notSelectors.isNotEmpty()).toBe(true)
        expect(sel.compounds.last().isSelectorGroups.isNotEmpty()).toBe(true)
        expect(sel.compounds.last().whereSelectorGroups.isNotEmpty()).toBe(true)
        expect(sel.compounds.last().hasSelectorGroups.isNotEmpty()).toBe(true)
        expect(complexRule.staticStyle.width?.calc != null).toBe(true)
        expect(complexRule.staticStyle.top?.calc != null).toBe(true)
        expect(complexRule.staticStyle.transform?.operations?.size).toBe(3)
        expect(complexRule.deferredDecls.any { it.propertyName == "color" && it.important }).toBe(true)
        expect(complexRule.deferredDecls.any { it.propertyName == "padding" && it.tokens.size >= 2 }).toBe(true)

        val hostRule = decoded.rules.firstOrNull { rule ->
            rule.selectors.any { (it.compounds.last().pseudoMask and WebCompiledCompound.PSEUDO_HOST) != 0L }
        }
        expect(hostRule != null).toBe(true)
    }

    it("roundTripsAllTypedComponentStyleFieldsAndBitmasksWithoutDataLoss") {
        val fullStyle = ComponentStyle().apply {
            backgroundColor = RgbaColor(12, 34, 56, 200)
            backgroundImage = CssBackgroundImage(gradient = LinearGradient(45f, GradientStop(RgbaColor.RED, 0f), GradientStop(RgbaColor.BLUE, 1f)))
            backgroundSize = CssBackgroundSize.COVER
            backgroundPosition = CssBackgroundPosition.TOP_LEFT
            backgroundRepeat = CssBackgroundRepeat.NO_REPEAT
            backgroundAttachment = CssBackgroundAttachment.FIXED
            backgroundClip = CssBackgroundClip.CONTENT_BOX
            backgroundOrigin = CssBackgroundOrigin.PADDING_BOX
            color = RgbaColor(240, 240, 245, 255)
            accentColor = RgbaColor(0, 128, 255, 255)
            opacity = 0.85f
            display = CssDisplay.GRID
            visibility = CssVisibility.VISIBLE
            position = CssPosition.STICKY
            top = CssLength.px(4f)
            right = CssLength.px(8f)
            bottom = CssLength.px(12f)
            left = CssLength.px(16f)
            width = CssLength(50f, CssUnit.PERCENT)
            height = CssLength.px(120f)
            minWidth = CssLength.px(40f)
            minHeight = CssLength.px(30f)
            maxWidth = CssLength.px(800f)
            maxHeight = CssLength.px(600f)
            margin = CssEdgeLengths.all(CssLength.px(6f))
            padding = CssEdgeLengths.symmetric(CssLength.px(4f), CssLength.px(10f))
            boxSizing = CssBoxSizing.BORDER_BOX
            floatSide = CssFloat.LEFT
            clearSide = CssClear.BOTH
            borderWidth = CssEdgeLengths.all(CssLength.px(2f))
            borderStyle = CssBorderStyle.DASHED
            borderColor = RgbaColor(90, 90, 90, 255)
            borderRadius = CssCornerRadii.all(CssLength.px(8f))
            outlineWidth = CssLength.px(3f)
            outlineStyle = CssBorderStyle.SOLID
            outlineColor = RgbaColor(255, 140, 0, 255)
            outlineOffset = CssLength.px(2f)
            boxShadow = CssShadowList.of(CssShadow(CssLength.px(1f), CssLength.px(2f), CssLength.px(4f)))
            textShadow = CssShadowList.of(CssShadow(CssLength.px(0f), CssLength.px(1f), CssLength.px(2f)))
            fontFamily = CssFontFamily(genericFamily = CssGenericFontFamily.SANS_SERIF, familyName = "Roboto")
            fontSize = CssLength.px(18f)
            fontWeight = FontWeight.SEMIBOLD
            fontWeightNumeric = 600
            fontStyle = CssFontStyle.ITALIC
            lineHeight = CssLength(1.5f, CssUnit.NUMBER)
            letterSpacing = CssLength.px(0.5f)
            textAlign = TextAlignment.CENTER
            textDecoration = CssTextDecoration.UNDERLINE
            textTransform = TextTransform.UPPERCASE
            textOverflow = TextOverflow.ELLIPSIS
            whiteSpace = CssWhiteSpace.NOWRAP
            wordBreak = CssWordBreak.BREAK_WORD
            verticalAlign = CssVerticalAlign.MIDDLE
            textIndent = CssLength.px(12f)
            flexDirection = FlexDirection.ROW_REVERSE
            flexWrap = FlexWrap.WRAP
            justifyContent = JustifyContent.BETWEEN
            alignItems = AlignItems.CENTER
            alignSelf = AlignSelf.STRETCH
            alignContent = CssAlignContent.SPACE_AROUND
            flexGrow = 2f
            flexShrink = 0.5f
            flexBasis = CssLength.px(200f)
            order = 3
            gap = CssLength.px(10f)
            rowGap = CssLength.px(8f)
            columnGap = CssLength.px(12f)
            gridTemplateColumns = CssGridTrackList.of(CssGridTrackSize.Repeat(CssGridRepeatCount.AutoFill, listOf(CssGridTrackSize.MinMax(CssLength.px(100f), CssLength(1f, CssUnit.FR)))))
            gridTemplateRows = CssGridTrackList.of(CssGridTrackSize.FitContent(CssLength.px(200f)))
            gridTemplateAreas = CssGridTemplateAreas(listOf(listOf("hdr", "hdr"), listOf("nav", "main")))
            gridArea = CssGridArea.Lines(CssGridLine.Index(1), CssGridLine.Span(2, null), CssGridLine.Named("end", 2), CssGridLine.Auto)
            gridColumn = CssGridPlacement(CssGridLine.Index(1), CssGridLine.Span(2))
            gridRow = CssGridPlacement(CssGridLine.Index(2), CssGridLine.Index(4))
            gridAutoFlow = CssGridAutoFlow.ROW_DENSE
            gridAutoRows = CssGridTrackList.of(CssGridTrackSize.Fixed(CssLength.px(50f)))
            gridAutoColumns = CssGridTrackList.of(CssGridTrackSize.Fixed(CssLength(1f, CssUnit.FR)))
            justifyItems = CssJustifyItems.CENTER
            justifySelf = CssJustifySelf.END
            overflow = OverflowBehavior.AUTO
            overflowX = OverflowBehavior.HIDDEN
            overflowY = OverflowBehavior.SCROLL
            cursor = CssCursor.POINTER
            pointerEvents = CssPointerEvents.AUTO
            userSelect = CssUserSelect.NONE
            objectFit = ObjectFit.COVER
            aspectRatio = CssAspectRatio(16f, 9f, false)
            zIndex = 42
            transform = CssTransform(listOf(CssTransformOp.Translate(CssLength.px(10f), CssLength.px(20f)), CssTransformOp.Matrix(1f, 0f, 0f, 1f, 5f, 6f)))
            transformOrigin = CssBackgroundPosition.CENTER
            transitions = listOf(CssTransitionSpec(CssTransitionProperty.Property(CssProperty.OPACITY), CssLength.ms(200f), CssTimingFunction.EASE_OUT, CssLength.ms(50f)))
            transitionProperties = listOf(CssTransitionProperty.All)
            transitionDurations = listOf(CssLength.ms(300f))
            transitionTimingFunctions = listOf(CssTimingFunction.LINEAR)
            transitionDelays = listOf(CssLength.ms(15f))
            animations = listOf(CssAnimationSpec("fade", CssLength.ms(500f), CssTimingFunction.EASE_IN_OUT, CssLength.ms(0f), CssIterationCount.Infinite, CssAnimationDirection.ALTERNATE, CssAnimationFillMode.BOTH, CssAnimationPlayState.RUNNING))
            animationNames = listOf("fade")
            animationDurations = listOf(CssLength.ms(500f))
            animationTimingFunctions = listOf(CssTimingFunction.EASE)
            animationDelays = listOf(CssLength.ms(10f))
            animationIterationCounts = listOf(CssIterationCount.Finite(2f))
            animationDirections = listOf(CssAnimationDirection.REVERSE)
            animationFillModes = listOf(CssAnimationFillMode.FORWARDS)
            animationPlayStates = listOf(CssAnimationPlayState.PAUSED)
            filter = CssFilter(blur = CssLength.px(4f), contrast = 1.2f)
            backdropFilter = CssFilter(blur = CssLength.px(8f), saturate = 1.5f)
            listStyleType = CssListStyleType.DISC
            content = CssContentValue.Attr("data-label")
            borderCollapse = CssBorderCollapse.COLLAPSE
            borderSpacing = CssLength.px(4f)
            markImportant(CssProperty.COLOR, true)
            markImportant(CssProperty.DISPLAY, true)
            markImportant(CssProperty.GRID_TEMPLATE_COLUMNS, true)
        }
        val sheet = WebCompiledStyleSheet(
            sourceUrl = "https://example.test/full.css",
            sourceSha256Hex = WebCssEnumSchemaHash.sha256Hex("full".encodeToByteArray()),
            rules = listOf(
                WebCompiledRule(
                    selectors = WebCssStylesheetCompiler.compileSelectorList("div.full"),
                    staticStyle = fullStyle
                )
            )
        )
        val encoded = WebCssBinaryCodec.encode(sheet)
        val decoded = WebCssBinaryCodec.decode(encoded)
        val decodedStyle = decoded.rules.single().staticStyle
        expect(decodedStyle.activeBitmaskLowValue).toBe(fullStyle.activeBitmaskLowValue)
        expect(decodedStyle.activeBitmaskHighValue).toBe(fullStyle.activeBitmaskHighValue)
        expect(decodedStyle.activeBitmaskExtValue).toBe(fullStyle.activeBitmaskExtValue)
        expect(decodedStyle.importantBitmaskLowValue).toBe(fullStyle.importantBitmaskLowValue)
        expect(decodedStyle.importantBitmaskHighValue).toBe(fullStyle.importantBitmaskHighValue)
        expect(decodedStyle.importantBitmaskExtValue).toBe(fullStyle.importantBitmaskExtValue)
        expect(decodedStyle.toComputedStyle()).toEqual(fullStyle.toComputedStyle())
        expect(decodedStyle.cursor).toBe(CssCursor.POINTER)
        expect(decodedStyle.gridAutoFlow).toBe(CssGridAutoFlow.ROW_DENSE)
    }

    it("rejectsCorruptMagicVersionEnumSchemaHashTruncationAndBitFlips") {
        val compiled = WebCssStylesheetCompiler.compileStyleSheet("p { color: #112233; width: 100px; }")
        val validBytes = WebCssBinaryCodec.encode(compiled)
        expect(WebCssBinaryCodec.decodeOrNull(validBytes) != null).toBe(true)

        // Wrong magic
        val badMagic = validBytes.copyOf().also { it[0] = 'X'.code.toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(badMagic)).toBe(null)

        // Wrong version (offset 4)
        val badVersion = validBytes.copyOf().also { it[4] = 99.toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(badVersion)).toBe(null)

        // Wrong enumSchemaHash (offset 8)
        val badSchema = validBytes.copyOf().also { it[8] = (it[8].toInt() xor 0x01).toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(badSchema)).toBe(null)

        // Payload bit flip caught by CRC32C
        val midIdx = WebCssBinaryCodec.HEADER_SIZE_BYTES + 2
        val flipped = validBytes.copyOf().also { it[midIdx] = (it[midIdx].toInt() xor 0x80).toByte() }
        expect(WebCssBinaryCodec.decodeOrNull(flipped)).toBe(null)

        // Truncation
        val truncated = validBytes.copyOf(validBytes.size - 3)
        expect(WebCssBinaryCodec.decodeOrNull(truncated)).toBe(null)
    }
}
