package com.nexustools.genericui.ext.webview.desktop.css.cache

import com.nexustools.genericui.enums.bootstrap.AlignItems
import com.nexustools.genericui.enums.bootstrap.AlignSelf
import kotlin.coroutines.cancellation.CancellationException
import com.nexustools.genericui.enums.bootstrap.FlexDirection
import com.nexustools.genericui.enums.bootstrap.FlexWrap
import com.nexustools.genericui.enums.bootstrap.FontWeight
import com.nexustools.genericui.enums.bootstrap.JustifyContent
import com.nexustools.genericui.enums.bootstrap.OverflowBehavior
import com.nexustools.genericui.enums.bootstrap.TextAlignment
import com.nexustools.genericui.enums.bootstrap.TextOverflow
import com.nexustools.genericui.enums.bootstrap.TextTransform
import com.nexustools.genericui.enums.css.CalcFunctionKind
import com.nexustools.genericui.enums.css.CalcOperator
import com.nexustools.genericui.enums.css.CssAlignContent
import com.nexustools.genericui.enums.css.CssAnimationDirection
import com.nexustools.genericui.enums.css.CssAnimationFillMode
import com.nexustools.genericui.enums.css.CssAnimationPlayState
import com.nexustools.genericui.enums.css.CssBackgroundAttachment
import com.nexustools.genericui.enums.css.CssBackgroundClip
import com.nexustools.genericui.enums.css.CssBackgroundOrigin
import com.nexustools.genericui.enums.css.CssBackgroundRepeat
import com.nexustools.genericui.enums.css.CssBackgroundSizeKeyword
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
import com.nexustools.genericui.enums.css.CssPositionEdge
import com.nexustools.genericui.enums.css.CssTextDecoration
import com.nexustools.genericui.enums.css.CssUnit
import com.nexustools.genericui.enums.css.CssUserSelect
import com.nexustools.genericui.enums.css.CssVerticalAlign
import com.nexustools.genericui.enums.css.CssVisibility
import com.nexustools.genericui.enums.css.CssWhiteSpace
import com.nexustools.genericui.enums.css.CssWordBreak
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledCompound
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledImportRef
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledKeyframe
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledKeyframeStop
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledNthMatcher
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledRule
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledSelector
import com.nexustools.genericui.ext.webview.desktop.css.WebCompiledStyleSheet
import com.nexustools.genericui.ext.webview.desktop.css.WebDeferredVarDecl
import com.nexustools.genericui.ext.webview.desktop.css.WebDeferredVarToken
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.CalcExpression
import com.nexustools.genericui.style.css.ComponentStyle
import com.nexustools.genericui.style.css.CssAnimationSpec
import com.nexustools.genericui.style.css.CssAspectRatio
import com.nexustools.genericui.style.css.CssAttributeMatcher
import com.nexustools.genericui.style.css.CssAttributeOperator
import com.nexustools.genericui.style.css.CssBackgroundImage
import com.nexustools.genericui.style.css.CssBackgroundPosition
import com.nexustools.genericui.style.css.CssBackgroundSize
import com.nexustools.genericui.style.css.CssContentValue
import com.nexustools.genericui.style.css.CssCornerRadii
import com.nexustools.genericui.style.css.CssCursorValue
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
import com.nexustools.genericui.style.css.CssMediaQuery
import com.nexustools.genericui.style.css.CssProperty
import com.nexustools.genericui.style.css.CssShadow
import com.nexustools.genericui.style.css.CssShadowList
import com.nexustools.genericui.style.css.CssTransform
import com.nexustools.genericui.style.css.CssTransformOp
import com.nexustools.genericui.style.css.CssTransitionProperty
import com.nexustools.genericui.style.gradient.Gradient.Gradient
import com.nexustools.genericui.style.gradient.Gradient.GradientStop
import com.nexustools.genericui.style.gradient.Gradient.LinearGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradient
import com.nexustools.genericui.style.gradient.Gradient.RadialGradientShape
import com.nexustools.genericui.style.transition.CssTimingFunction
import com.nexustools.genericui.style.transition.CssTransitionSpec
import com.nexustools.knode.codecs.ByteOrder
import com.nexustools.knode.codecs.ReadableByteBuffer
import com.nexustools.knode.codecs.WritableByteBuffer

/**
 * Binary serializer/deserializer for the `GUIC` v3 compiled stylesheet cache format:
 * 72-byte little-endian header, interned UTF-8 string pool, `@import` manifest,
 * bitmask-driven zero-tag `ComponentStyle` sections, `@keyframes` section, and trailing CRC32C.
 */
object WebCssBinaryCodec {

    const val MAGIC_BYTES_0: Byte = 'G'.code.toByte()
    const val MAGIC_BYTES_1: Byte = 'U'.code.toByte()
    const val MAGIC_BYTES_2: Byte = 'I'.code.toByte()
    const val MAGIC_BYTES_3: Byte = 'C'.code.toByte()
    const val FORMAT_VERSION: Int = 4
    const val HEADER_SIZE_BYTES: Int = 72

    private class StringPoolBuilder {
        private val indexMap = LinkedHashMap<String, Int>()
        val strings = ArrayList<String>()

        fun intern(value: String?): Int {
            if (value == null) return -1
            return indexMap.getOrPut(value) {
                val idx = strings.size
                strings.add(value)
                idx
            }
        }
    }

    /**
     * Serializes [sheet] into `GUIC` v1 little-endian binary format with trailing CRC32C integrity check.
     */
    fun encode(sheet: WebCompiledStyleSheet): ByteArray {
        val pool = StringPoolBuilder()
        val importsBuf = WritableByteBuffer(256, ByteOrder.LITTLE_ENDIAN)
        val rulesBuf = WritableByteBuffer(4096, ByteOrder.LITTLE_ENDIAN)
        val keyframesBuf = WritableByteBuffer(1024, ByteOrder.LITTLE_ENDIAN)

        // Imports section: sourceUrl + import refs
        importsBuf.writeInt(pool.intern(sheet.sourceUrl))
        importsBuf.writeInt(sheet.imports.size)
        for (imp in sheet.imports) {
            importsBuf.writeInt(pool.intern(imp.resolvedUrl))
            importsBuf.writeInt(pool.intern(imp.contentSha256Hex))
            importsBuf.writeInt(pool.intern(imp.etag))
            importsBuf.writeInt(pool.intern(imp.lastModified))
        }

        // Rules section
        rulesBuf.writeInt(sheet.rules.size)
        for (rule in sheet.rules) {
            writeRule(rulesBuf, pool, rule)
        }

        // Keyframes section (+ sheet L4 metadata)
        keyframesBuf.writeInt(sheet.keyframes.size)
        for (kf in sheet.keyframes) {
            keyframesBuf.writeInt(pool.intern(kf.name))
            keyframesBuf.writeInt(kf.stops.size)
            for (stop in kf.stops) {
                keyframesBuf.writeFloat(stop.offsetFraction)
                writeComponentStyle(keyframesBuf, pool, stop.staticStyle)
                writeDeferredDeclList(keyframesBuf, pool, stop.deferredDecls)
                writeStringMap(keyframesBuf, pool, stop.extraDecls)
            }
        }
        writeStringList(keyframesBuf, pool, sheet.layerOrder)
        keyframesBuf.writeInt(sheet.fontFaces.size)
        for (ff in sheet.fontFaces) writeStringMap(keyframesBuf, pool, ff)
        keyframesBuf.writeInt(sheet.registeredProperties.size)
        for (rp in sheet.registeredProperties) writeStringMap(keyframesBuf, pool, rp)

        // String pool section
        val stringPoolBuf = WritableByteBuffer(pool.strings.size * 24 + 16, ByteOrder.LITTLE_ENDIAN)
        stringPoolBuf.writeInt(pool.strings.size)
        for (s in pool.strings) {
            val utf8 = s.encodeToByteArray()
            stringPoolBuf.writeInt(utf8.size)
            if (utf8.isNotEmpty()) {
                stringPoolBuf.writeBytes(utf8, 0, utf8.size)
            }
        }

        val poolBytes = stringPoolBuf.toByteArray()
        val importsBytes = importsBuf.toByteArray()
        val rulesBytes = rulesBuf.toByteArray()
        val keyframesBytes = keyframesBuf.toByteArray()

        val stringPoolOffset = HEADER_SIZE_BYTES
        val importsOffset = stringPoolOffset + poolBytes.size
        val rulesOffset = importsOffset + importsBytes.size
        val keyframesOffset = rulesOffset + rulesBytes.size
        val payloadLength = poolBytes.size + importsBytes.size + rulesBytes.size + keyframesBytes.size

        val shaBytes = WebCssEnumSchemaHash.hexToBytesOrNull(sheet.sourceSha256Hex) ?: ByteArray(32)

        val out = WritableByteBuffer(HEADER_SIZE_BYTES + payloadLength + 4, ByteOrder.LITTLE_ENDIAN)
        out.writeByte(MAGIC_BYTES_0)
        out.writeByte(MAGIC_BYTES_1)
        out.writeByte(MAGIC_BYTES_2)
        out.writeByte(MAGIC_BYTES_3)
        out.writeInt(FORMAT_VERSION)
        out.writeInt(WebCssEnumSchemaHash.enumSchemaHash)
        out.writeInt(0) // flags
        out.writeBytes(shaBytes, 0, 32)
        out.writeInt(stringPoolOffset)
        out.writeInt(importsOffset)
        out.writeInt(rulesOffset)
        out.writeInt(keyframesOffset)
        out.writeInt(payloadLength)
        out.writeInt(0) // reserved

        if (poolBytes.isNotEmpty()) out.writeBytes(poolBytes, 0, poolBytes.size)
        if (importsBytes.isNotEmpty()) out.writeBytes(importsBytes, 0, importsBytes.size)
        if (rulesBytes.isNotEmpty()) out.writeBytes(rulesBytes, 0, rulesBytes.size)
        if (keyframesBytes.isNotEmpty()) out.writeBytes(keyframesBytes, 0, keyframesBytes.size)

        val preCrcBytes = out.toByteArray()
        val crc = WebCssEnumSchemaHash.crc32c(preCrcBytes, 0, preCrcBytes.size)
        out.writeInt(crc)
        return out.toByteArray()
    }

    /**
     * Decodes [bytes] if valid `GUIC` v1 format, matching [WebCssEnumSchemaHash.enumSchemaHash]
     * and trailing CRC32C; returns null on any corruption, truncation, version, or schema mismatch.
     */
    fun decodeOrNull(bytes: ByteArray): WebCompiledStyleSheet? {
        if (bytes.size < HEADER_SIZE_BYTES + 4) return null
        if (bytes[0] != MAGIC_BYTES_0 ||
            bytes[1] != MAGIC_BYTES_1 ||
            bytes[2] != MAGIC_BYTES_2 ||
            bytes[3] != MAGIC_BYTES_3
        ) {
            return null
        }
        return try {
            val reader = ReadableByteBuffer(bytes, ByteOrder.LITTLE_ENDIAN)
            reader.skip(4) // magic verified
            val version = reader.nextInt()
            if (version != FORMAT_VERSION) return null
            val schemaHash = reader.nextInt()
            if (schemaHash != WebCssEnumSchemaHash.enumSchemaHash) return null
            reader.nextInt() // flags
            val shaBytes = reader.nextBytes(32)
            val sourceSha256Hex = WebCssEnumSchemaHash.bytesToHex(shaBytes)
            val stringPoolOffset = reader.nextInt()
            val importsOffset = reader.nextInt()
            val rulesOffset = reader.nextInt()
            val keyframesOffset = reader.nextInt()
            val payloadLength = reader.nextInt()
            reader.nextInt() // reserved

            if (payloadLength < 0 || HEADER_SIZE_BYTES + payloadLength + 4 != bytes.size) return null
            if (stringPoolOffset != HEADER_SIZE_BYTES ||
                importsOffset < stringPoolOffset ||
                rulesOffset < importsOffset ||
                keyframesOffset < rulesOffset ||
                keyframesOffset > HEADER_SIZE_BYTES + payloadLength
            ) {
                return null
            }

            reader.position = HEADER_SIZE_BYTES + payloadLength
            val expectedCrc = reader.nextInt()
            val actualCrc = WebCssEnumSchemaHash.crc32c(bytes, 0, HEADER_SIZE_BYTES + payloadLength)
            if (expectedCrc != actualCrc) return null

            // String pool
            reader.position = stringPoolOffset
            val poolCount = reader.nextInt()
            if (poolCount < 0 || poolCount > 1_000_000) return null
            val pool = ArrayList<String>(poolCount)
            for (i in 0 until poolCount) {
                val byteLen = reader.nextInt()
                if (byteLen < 0 || byteLen > reader.remaining) return null
                pool.add(if (byteLen == 0) "" else reader.nextString(byteLen, "utf8"))
            }
            if (reader.position != importsOffset) return null

            // Imports
            val sourceUrl = readStringNonNull(reader, pool)
            val impCount = readBoundedCount(reader)
            val imports = ArrayList<WebCompiledImportRef>(impCount)
            for (i in 0 until impCount) {
                imports.add(
                    WebCompiledImportRef(
                        resolvedUrl = readStringNonNull(reader, pool),
                        contentSha256Hex = readStringNonNull(reader, pool),
                        etag = readStringOrNull(reader, pool),
                        lastModified = readStringOrNull(reader, pool)
                    )
                )
            }
            if (reader.position != rulesOffset) return null

            // Rules
            val rulesCount = readBoundedCount(reader)
            val rules = ArrayList<WebCompiledRule>(rulesCount)
            for (i in 0 until rulesCount) {
                rules.add(readRule(reader, pool))
            }
            if (reader.position != keyframesOffset) return null

            // Keyframes
            val kfCount = readBoundedCount(reader)
            val keyframes = ArrayList<WebCompiledKeyframe>(kfCount)
            for (i in 0 until kfCount) {
                val name = readStringNonNull(reader, pool)
                val stopCount = readBoundedCount(reader)
                val stops = ArrayList<WebCompiledKeyframeStop>(stopCount)
                for (j in 0 until stopCount) {
                    val offsetFrac = reader.nextFloat()
                    val staticStyle = readComponentStyle(reader, pool)
                    val deferredDecls = readDeferredDeclList(reader, pool)
                    val extraDecls = readStringMap(reader, pool)
                    stops.add(WebCompiledKeyframeStop(offsetFrac, staticStyle, deferredDecls, extraDecls))
                }
                keyframes.add(WebCompiledKeyframe(name, stops))
            }
            val layerOrder = readStringList(reader, pool)
            val ffCount = readBoundedCount(reader)
            val fontFaces = ArrayList<Map<String, String>>(ffCount)
            for (i in 0 until ffCount) fontFaces.add(readStringMap(reader, pool))
            val rpCount = readBoundedCount(reader)
            val registeredProperties = ArrayList<Map<String, String>>(rpCount)
            for (i in 0 until rpCount) registeredProperties.add(readStringMap(reader, pool))
            if (reader.position != HEADER_SIZE_BYTES + payloadLength) return null

            WebCompiledStyleSheet(
                sourceUrl = sourceUrl,
                sourceSha256Hex = sourceSha256Hex,
                rules = rules,
                keyframes = keyframes,
                imports = imports,
                layerOrder = layerOrder,
                fontFaces = fontFaces,
                registeredProperties = registeredProperties
            )
        } catch (t: Throwable) {
            if (t is CancellationException || t is Error) throw t
            null
        }
    }

    /**
     * Decodes [bytes] or throws [IllegalArgumentException] when validation fails.
     */
    fun decode(bytes: ByteArray): WebCompiledStyleSheet =
        decodeOrNull(bytes) ?: throw IllegalArgumentException("Invalid or corrupt GUIC binary CSS payload")

    private fun writeRule(buf: WritableByteBuffer, pool: StringPoolBuilder, rule: WebCompiledRule) {
        buf.writeInt(rule.selectors.size)
        for (sel in rule.selectors) {
            writeSelector(buf, pool, sel)
        }
        writeComponentStyle(buf, pool, rule.staticStyle)
        writeDeferredDeclList(buf, pool, rule.deferredDecls)
        writeStringMap(buf, pool, rule.customProperties)
        writeStringMap(buf, pool, rule.extraDecls)
        buf.writeInt(rule.extraImportantProps.size)
        for (imp in rule.extraImportantProps) {
            buf.writeInt(pool.intern(imp))
        }
        writeMediaQuery(buf, pool, rule.mediaQuery)
        buf.writeInt(rule.originOrder)
        buf.writeInt(pool.intern(rule.scopeId))
        buf.writeInt(pool.intern(rule.layerName))
        buf.writeInt(rule.layerOrder)
        buf.writeInt(pool.intern(rule.containerQuery))
    }

    private fun readRule(r: ReadableByteBuffer, pool: List<String>): WebCompiledRule {
        val selCount = readBoundedCount(r)
        val selectors = ArrayList<WebCompiledSelector>(selCount)
        for (i in 0 until selCount) {
            selectors.add(readSelector(r, pool))
        }
        val staticStyle = readComponentStyle(r, pool)
        val deferred = readDeferredDeclList(r, pool)
        val customProps = readStringMap(r, pool)
        val extraDecls = readStringMap(r, pool)
        val extraImpCount = readBoundedCount(r)
        val extraImp = LinkedHashSet<String>(extraImpCount)
        for (i in 0 until extraImpCount) {
            extraImp.add(readStringNonNull(r, pool))
        }
        val mediaQuery = readMediaQuery(r, pool)
        val originOrder = r.nextInt()
        val scopeId = readStringOrNull(r, pool)
        val layerName = readStringOrNull(r, pool)
        val layerOrder = r.nextInt()
        val containerQuery = readStringOrNull(r, pool)
        return WebCompiledRule(
            selectors = selectors,
            staticStyle = staticStyle,
            deferredDecls = deferred,
            customProperties = customProps,
            extraDecls = extraDecls,
            extraImportantProps = extraImp,
            mediaQuery = mediaQuery,
            originOrder = originOrder,
            scopeId = scopeId,
            layerName = layerName,
            layerOrder = layerOrder,
            containerQuery = containerQuery
        )
    }

    private fun writeSelector(buf: WritableByteBuffer, pool: StringPoolBuilder, sel: WebCompiledSelector) {
        buf.writeInt(sel.compounds.size)
        for (c in sel.compounds) {
            writeCompound(buf, pool, c)
        }
        buf.writeInt(sel.combinators.size)
        for (comb in sel.combinators) {
            buf.writeShort(comb.code.toShort())
        }
        buf.writeInt(sel.specificityIds)
        buf.writeInt(sel.specificityAttrs)
        buf.writeInt(sel.specificityTypes)
        buf.writeByte(sel.bucketKind)
        buf.writeInt(pool.intern(sel.bucketKey))
        buf.writeInt(pool.intern(sel.pseudoElement))
        buf.writeBoolean(sel.leadingCombinator != null)
        if (sel.leadingCombinator != null) {
            buf.writeShort(sel.leadingCombinator.code.toShort())
        }
        buf.writeInt(pool.intern(sel.rawSelectorText))
    }

    private fun readSelector(r: ReadableByteBuffer, pool: List<String>): WebCompiledSelector {
        val compCount = readBoundedCount(r)
        val compounds = ArrayList<WebCompiledCompound>(compCount)
        for (i in 0 until compCount) {
            compounds.add(readCompound(r, pool))
        }
        val combCount = readBoundedCount(r)
        val combinators = ArrayList<Char>(combCount)
        for (i in 0 until combCount) {
            combinators.add(r.nextShort().toInt().toChar())
        }
        val specIds = r.nextInt()
        val specAttrs = r.nextInt()
        val specTypes = r.nextInt()
        val bucketKind = r.nextByte()
        val bucketKey = readStringOrNull(r, pool)
        val pseudoElement = readStringOrNull(r, pool)
        val leadingComb = if (r.nextBoolean()) r.nextShort().toInt().toChar() else null
        val rawSelectorText = readStringNonNull(r, pool)
        return WebCompiledSelector(
            compounds = compounds,
            combinators = combinators,
            specificityIds = specIds,
            specificityAttrs = specAttrs,
            specificityTypes = specTypes,
            bucketKind = bucketKind,
            bucketKey = bucketKey,
            pseudoElement = pseudoElement,
            leadingCombinator = leadingComb,
            rawSelectorText = rawSelectorText
        )
    }

    private fun writeCompound(buf: WritableByteBuffer, pool: StringPoolBuilder, c: WebCompiledCompound) {
        buf.writeInt(pool.intern(c.tagName))
        writeStringList(buf, pool, c.ids)
        writeStringList(buf, pool, c.classes)
        buf.writeInt(c.attributes.size)
        for (attr in c.attributes) {
            buf.writeInt(pool.intern(attr.name))
            buf.writeInt(attr.operator.ordinal)
            buf.writeInt(pool.intern(attr.value))
            buf.writeBoolean(attr.caseInsensitive)
        }
        buf.writeLong(c.pseudoMask)
        buf.writeInt(c.nthMatchers.size)
        for (nth in c.nthMatchers) {
            buf.writeInt(nth.a)
            buf.writeInt(nth.b)
            buf.writeBoolean(nth.fromEnd)
            buf.writeBoolean(nth.sameType)
            writeSelectorList(buf, pool, nth.filterSelectors)
        }
        writeSelectorList(buf, pool, c.notSelectors)
        writeSelectorGroupList(buf, pool, c.isSelectorGroups)
        writeSelectorGroupList(buf, pool, c.whereSelectorGroups)
        writeSelectorGroupList(buf, pool, c.hasSelectorGroups)
        writeSelectorList(buf, pool, c.hostSelectors)
        writeSelectorList(buf, pool, c.slottedSelectors)
        buf.writeInt(pool.intern(c.pseudoElement))
    }

    private fun readCompound(r: ReadableByteBuffer, pool: List<String>): WebCompiledCompound {
        val tagName = readStringOrNull(r, pool)
        val ids = readStringList(r, pool)
        val classes = readStringList(r, pool)
        val attrCount = readBoundedCount(r)
        val attributes = ArrayList<CssAttributeMatcher>(attrCount)
        for (i in 0 until attrCount) {
            val name = readStringNonNull(r, pool)
            val op = enumByOrd(CssAttributeOperator.entries, r.nextInt())
            val value = readStringOrNull(r, pool)
            val ci = r.nextBoolean()
            attributes.add(CssAttributeMatcher(name, op, value, ci))
        }
        val pseudoMask = r.nextLong()
        val nthCount = readBoundedCount(r)
        val nthMatchers = ArrayList<WebCompiledNthMatcher>(nthCount)
        for (i in 0 until nthCount) {
            val a = r.nextInt()
            val b = r.nextInt()
            val fromEnd = r.nextBoolean()
            val sameType = r.nextBoolean()
            val filters = readSelectorList(r, pool)
            nthMatchers.add(WebCompiledNthMatcher(a, b, fromEnd, sameType, filters))
        }
        val notSels = readSelectorList(r, pool)
        val isSelGroups = readSelectorGroupList(r, pool)
        val whereSelGroups = readSelectorGroupList(r, pool)
        val hasSelGroups = readSelectorGroupList(r, pool)
        val hostSels = readSelectorList(r, pool)
        val slottedSels = readSelectorList(r, pool)
        val pseudoElem = readStringOrNull(r, pool)
        return WebCompiledCompound(
            tagName = tagName,
            ids = ids,
            classes = classes,
            attributes = attributes,
            pseudoMask = pseudoMask,
            nthMatchers = nthMatchers,
            notSelectors = notSels,
            isSelectorGroups = isSelGroups,
            whereSelectorGroups = whereSelGroups,
            hasSelectorGroups = hasSelGroups,
            hostSelectors = hostSels,
            slottedSelectors = slottedSels,
            pseudoElement = pseudoElem
        )
    }

    private fun writeSelectorGroupList(
        buf: WritableByteBuffer,
        pool: StringPoolBuilder,
        groups: List<List<WebCompiledSelector>>
    ) {
        buf.writeInt(groups.size)
        for (group in groups) writeSelectorList(buf, pool, group)
    }

    private fun readSelectorGroupList(
        r: ReadableByteBuffer,
        pool: List<String>
    ): List<List<WebCompiledSelector>> {
        val count = readBoundedCount(r)
        if (count == 0) return emptyList()
        val groups = ArrayList<List<WebCompiledSelector>>(count)
        for (i in 0 until count) groups.add(readSelectorList(r, pool))
        return groups
    }

    private fun writeSelectorList(buf: WritableByteBuffer, pool: StringPoolBuilder, list: List<WebCompiledSelector>) {
        buf.writeInt(list.size)
        for (s in list) writeSelector(buf, pool, s)
    }

    private fun readSelectorList(r: ReadableByteBuffer, pool: List<String>): List<WebCompiledSelector> {
        val count = readBoundedCount(r)
        if (count == 0) return emptyList()
        val list = ArrayList<WebCompiledSelector>(count)
        for (i in 0 until count) list.add(readSelector(r, pool))
        return list
    }

    private fun writeDeferredDeclList(buf: WritableByteBuffer, pool: StringPoolBuilder, list: List<WebDeferredVarDecl>) {
        buf.writeInt(list.size)
        for (d in list) {
            buf.writeInt(pool.intern(d.propertyName))
            buf.writeInt(d.cssProperty?.ordinal ?: -1)
            buf.writeBoolean(d.important)
            buf.writeInt(pool.intern(d.rawValue))
            buf.writeBoolean(d.hasMathFunc)
            writeVarTokenList(buf, pool, d.tokens)
        }
    }

    private fun readDeferredDeclList(r: ReadableByteBuffer, pool: List<String>): List<WebDeferredVarDecl> {
        val count = readBoundedCount(r)
        if (count == 0) return emptyList()
        val list = ArrayList<WebDeferredVarDecl>(count)
        for (i in 0 until count) {
            val propName = readStringNonNull(r, pool)
            val cssPropOrd = r.nextInt()
            val cssProp = if (cssPropOrd == -1) null else enumByOrd(CssProperty.entries, cssPropOrd)
            val imp = r.nextBoolean()
            val rawVal = readStringNonNull(r, pool)
            val hasMath = r.nextBoolean()
            val tokens = readVarTokenList(r, pool)
            list.add(WebDeferredVarDecl(propName, cssProp, imp, rawVal, tokens, hasMath))
        }
        return list
    }

    private fun writeVarTokenList(buf: WritableByteBuffer, pool: StringPoolBuilder, tokens: List<WebDeferredVarToken>) {
        buf.writeInt(tokens.size)
        for (t in tokens) {
            when (t) {
                is WebDeferredVarToken.Literal -> {
                    buf.writeByte(0)
                    buf.writeInt(pool.intern(t.text))
                }
                is WebDeferredVarToken.VarRef -> {
                    buf.writeByte(1)
                    buf.writeInt(pool.intern(t.name))
                    writeVarTokenList(buf, pool, t.fallback)
                }
            }
        }
    }

    private fun readVarTokenList(r: ReadableByteBuffer, pool: List<String>): List<WebDeferredVarToken> {
        val count = readBoundedCount(r)
        if (count == 0) return emptyList()
        val list = ArrayList<WebDeferredVarToken>(count)
        for (i in 0 until count) {
            when (r.nextByte().toInt()) {
                0 -> list.add(WebDeferredVarToken.Literal(readStringNonNull(r, pool)))
                1 -> {
                    val name = readStringNonNull(r, pool)
                    val fallback = readVarTokenList(r, pool)
                    list.add(WebDeferredVarToken.VarRef(name, fallback))
                }
                else -> throw IllegalStateException("Unknown var token tag")
            }
        }
        return list
    }

    private fun writeMediaQuery(buf: WritableByteBuffer, pool: StringPoolBuilder, mq: CssMediaQuery?) {
        buf.writeBoolean(mq != null)
        if (mq == null) return
        buf.writeInt(pool.intern(mq.rawHeader))
        buf.writeInt(mq.clauses.size)
        for (clause in mq.clauses) {
            buf.writeBoolean(clause.negated)
            buf.writeInt(pool.intern(clause.mediaType))
            buf.writeInt(clause.features.size)
            for (feat in clause.features) {
                buf.writeInt(pool.intern(feat.name))
                buf.writeInt(pool.intern(feat.rawValue))
            }
        }
    }

    private fun readMediaQuery(r: ReadableByteBuffer, pool: List<String>): CssMediaQuery? {
        if (!r.nextBoolean()) return null
        val rawHeader = readStringNonNull(r, pool)
        val clauseCount = readBoundedCount(r)
        val clauses = ArrayList<CssMediaQuery.MediaClause>(clauseCount)
        for (i in 0 until clauseCount) {
            val negated = r.nextBoolean()
            val mediaType = readStringOrNull(r, pool)
            val featCount = readBoundedCount(r)
            val features = ArrayList<CssMediaQuery.MediaFeature>(featCount)
            for (j in 0 until featCount) {
                features.add(CssMediaQuery.MediaFeature(readStringNonNull(r, pool), readStringOrNull(r, pool)))
            }
            clauses.add(CssMediaQuery.MediaClause(negated, mediaType, features))
        }
        return CssMediaQuery(rawHeader, clauses)
    }

    /**
     * Bitmask-driven zero-tag serialization of [ComponentStyle]: only properties with active bits
     * in `(activeBitmaskLow, activeBitmaskHigh, activeBitmaskExt)` are emitted in fixed enum order.
     */
    private fun writeComponentStyle(buf: WritableByteBuffer, pool: StringPoolBuilder, style: ComponentStyle) {
        val actLow = style.activeBitmaskLowValue
        val actHigh = style.activeBitmaskHighValue
        val actExt = style.activeBitmaskExtValue
        buf.writeLong(actLow)
        buf.writeLong(actHigh)
        buf.writeLong(actExt)
        buf.writeLong(style.importantBitmaskLowValue)
        buf.writeLong(style.importantBitmaskHighValue)
        buf.writeLong(style.importantBitmaskExtValue)

        for (prop in CssProperty.entries) {
            if (!isBitSet(actLow, actHigh, actExt, prop.ordinal)) continue
            when (prop) {
                CssProperty.BACKGROUND_COLOR -> writeOptColor(buf, style.backgroundColor)
                CssProperty.BACKGROUND_IMAGE -> writeOpt(buf, style.backgroundImage) { writeBackgroundImage(buf, pool, it) }
                CssProperty.BACKGROUND_SIZE -> writeOpt(buf, style.backgroundSize) { writeBackgroundSize(buf, it) }
                CssProperty.BACKGROUND_POSITION -> writeOpt(buf, style.backgroundPosition) { writeBackgroundPosition(buf, it) }
                CssProperty.BACKGROUND_REPEAT -> writeOptEnum(buf, style.backgroundRepeat)
                CssProperty.BACKGROUND_ATTACHMENT -> writeOptEnum(buf, style.backgroundAttachment)
                CssProperty.BACKGROUND_CLIP -> writeOptEnum(buf, style.backgroundClip)
                CssProperty.BACKGROUND_ORIGIN -> writeOptEnum(buf, style.backgroundOrigin)
                CssProperty.COLOR -> writeOptColor(buf, style.color)
                CssProperty.ACCENT_COLOR -> writeOptColor(buf, style.accentColor)
                CssProperty.OPACITY -> writeOptFloat(buf, style.opacity)
                CssProperty.DISPLAY -> writeOptEnum(buf, style.display)
                CssProperty.VISIBILITY -> writeOptEnum(buf, style.visibility)
                CssProperty.POSITION -> writeOptEnum(buf, style.position)
                CssProperty.TOP -> writeOptLength(buf, style.top)
                CssProperty.RIGHT -> writeOptLength(buf, style.right)
                CssProperty.BOTTOM -> writeOptLength(buf, style.bottom)
                CssProperty.LEFT -> writeOptLength(buf, style.left)
                CssProperty.WIDTH -> writeOptLength(buf, style.width)
                CssProperty.HEIGHT -> writeOptLength(buf, style.height)
                CssProperty.MIN_WIDTH -> writeOptLength(buf, style.minWidth)
                CssProperty.MIN_HEIGHT -> writeOptLength(buf, style.minHeight)
                CssProperty.MAX_WIDTH -> writeOptLength(buf, style.maxWidth)
                CssProperty.MAX_HEIGHT -> writeOptLength(buf, style.maxHeight)
                CssProperty.MARGIN -> writeOptEdgeLengths(buf, style.margin)
                CssProperty.MARGIN_TOP -> writeOptLength(buf, style.marginTop)
                CssProperty.MARGIN_RIGHT -> writeOptLength(buf, style.marginRight)
                CssProperty.MARGIN_BOTTOM -> writeOptLength(buf, style.marginBottom)
                CssProperty.MARGIN_LEFT -> writeOptLength(buf, style.marginLeft)
                CssProperty.PADDING -> writeOptEdgeLengths(buf, style.padding)
                CssProperty.PADDING_TOP -> writeOptLength(buf, style.paddingTop)
                CssProperty.PADDING_RIGHT -> writeOptLength(buf, style.paddingRight)
                CssProperty.PADDING_BOTTOM -> writeOptLength(buf, style.paddingBottom)
                CssProperty.PADDING_LEFT -> writeOptLength(buf, style.paddingLeft)
                CssProperty.BORDER_WIDTH -> writeOptEdgeLengths(buf, style.borderWidth)
                CssProperty.BORDER_STYLE -> writeOptEnum(buf, style.borderStyle)
                CssProperty.BORDER_COLOR -> writeOptColor(buf, style.borderColor)
                CssProperty.BORDER_RADIUS -> writeOpt(buf, style.borderRadius) { r ->
                    writeLength(buf, r.topLeft)
                    writeLength(buf, r.topRight)
                    writeLength(buf, r.bottomRight)
                    writeLength(buf, r.bottomLeft)
                }
                CssProperty.BOX_SHADOW -> writeOpt(buf, style.boxShadow) { writeShadowList(buf, it) }
                CssProperty.TEXT_SHADOW -> writeOpt(buf, style.textShadow) { writeShadowList(buf, it) }
                CssProperty.FONT_FAMILY -> writeOpt(buf, style.fontFamily) { ff ->
                    buf.writeInt(ff.genericFamily?.ordinal ?: -1)
                    buf.writeInt(pool.intern(ff.familyName))
                    buf.writeInt(ff.fallbacks.size)
                    for (fb in ff.fallbacks) buf.writeInt(fb.ordinal)
                }
                CssProperty.FONT_SIZE -> writeOptLength(buf, style.fontSize)
                CssProperty.FONT_WEIGHT -> {
                    writeOptEnum(buf, style.fontWeight)
                    writeOptInt(buf, style.fontWeightNumeric)
                }
                CssProperty.FONT_STYLE -> writeOptEnum(buf, style.fontStyle)
                CssProperty.LINE_HEIGHT -> writeOptLength(buf, style.lineHeight)
                CssProperty.LETTER_SPACING -> writeOptLength(buf, style.letterSpacing)
                CssProperty.TEXT_ALIGN -> writeOptEnum(buf, style.textAlign)
                CssProperty.TEXT_DECORATION -> writeOptEnum(buf, style.textDecoration)
                CssProperty.TEXT_TRANSFORM -> writeOptEnum(buf, style.textTransform)
                CssProperty.TEXT_OVERFLOW -> writeOptEnum(buf, style.textOverflow)
                CssProperty.WHITE_SPACE -> writeOptEnum(buf, style.whiteSpace)
                CssProperty.WORD_BREAK -> writeOptEnum(buf, style.wordBreak)
                CssProperty.VERTICAL_ALIGN -> writeOptEnum(buf, style.verticalAlign)
                CssProperty.FLEX_DIRECTION -> writeOptEnum(buf, style.flexDirection)
                CssProperty.FLEX_WRAP -> writeOptEnum(buf, style.flexWrap)
                CssProperty.JUSTIFY_CONTENT -> writeOptEnum(buf, style.justifyContent)
                CssProperty.ALIGN_ITEMS -> writeOptEnum(buf, style.alignItems)
                CssProperty.ALIGN_SELF -> writeOptEnum(buf, style.alignSelf)
                CssProperty.ALIGN_CONTENT -> writeOptEnum(buf, style.alignContent)
                CssProperty.FLEX_GROW -> writeOptFloat(buf, style.flexGrow)
                CssProperty.FLEX_SHRINK -> writeOptFloat(buf, style.flexShrink)
                CssProperty.FLEX_BASIS -> writeOptLength(buf, style.flexBasis)
                CssProperty.ORDER -> writeOptInt(buf, style.order)
                CssProperty.GAP -> writeOptLength(buf, style.gap)
                CssProperty.ROW_GAP -> writeOptLength(buf, style.rowGap)
                CssProperty.COLUMN_GAP -> writeOptLength(buf, style.columnGap)
                CssProperty.OVERFLOW -> writeOptEnum(buf, style.overflow)
                CssProperty.OVERFLOW_X -> writeOptEnum(buf, style.overflowX)
                CssProperty.OVERFLOW_Y -> writeOptEnum(buf, style.overflowY)
                CssProperty.CURSOR -> writeOpt(buf, style.cursor) { writeCursor(buf, pool, it) }
                CssProperty.POINTER_EVENTS -> writeOptEnum(buf, style.pointerEvents)
                CssProperty.USER_SELECT -> writeOptEnum(buf, style.userSelect)
                CssProperty.OBJECT_FIT -> writeOptEnum(buf, style.objectFit)
                CssProperty.ASPECT_RATIO -> writeOpt(buf, style.aspectRatio) { ar ->
                    buf.writeFloat(ar.widthRatio)
                    buf.writeFloat(ar.heightRatio)
                    buf.writeBoolean(ar.isAuto)
                }
                CssProperty.Z_INDEX -> writeOptInt(buf, style.zIndex)
                CssProperty.TRANSFORM -> writeOpt(buf, style.transform) { writeTransform(buf, it) }
                CssProperty.TRANSFORM_ORIGIN -> writeOpt(buf, style.transformOrigin) { writeBackgroundPosition(buf, it) }
                CssProperty.TRANSITION -> writeOpt(buf, style.transitions) { list ->
                    buf.writeInt(list.size)
                    for (t in list) {
                        writeTransitionProperty(buf, t.property)
                        writeLength(buf, t.duration)
                        writeTimingFunction(buf, t.timingFunction)
                        writeLength(buf, t.delay)
                    }
                }
                CssProperty.ANIMATION -> writeOpt(buf, style.animations) { list ->
                    buf.writeInt(list.size)
                    for (a in list) {
                        buf.writeInt(pool.intern(a.name))
                        writeLength(buf, a.duration)
                        writeTimingFunction(buf, a.timingFunction)
                        writeLength(buf, a.delay)
                        writeIterationCount(buf, a.iterationCount)
                        buf.writeInt(a.direction.ordinal)
                        buf.writeInt(a.fillMode.ordinal)
                        buf.writeInt(a.playState.ordinal)
                    }
                }
                CssProperty.ANIMATION_NAME -> writeOpt(buf, style.animationNames) { writeStringList(buf, pool, it) }
                CssProperty.ANIMATION_DURATION -> writeOpt(buf, style.animationDurations) { writeLengthList(buf, it) }
                CssProperty.ANIMATION_TIMING_FUNCTION -> writeOpt(buf, style.animationTimingFunctions) { list ->
                    buf.writeInt(list.size)
                    for (tf in list) writeTimingFunction(buf, tf)
                }
                CssProperty.ANIMATION_DELAY -> writeOpt(buf, style.animationDelays) { writeLengthList(buf, it) }
                CssProperty.ANIMATION_ITERATION_COUNT -> writeOpt(buf, style.animationIterationCounts) { list ->
                    buf.writeInt(list.size)
                    for (ic in list) writeIterationCount(buf, ic)
                }
                CssProperty.ANIMATION_DIRECTION -> writeOptEnumList(buf, style.animationDirections)
                CssProperty.ANIMATION_FILL_MODE -> writeOptEnumList(buf, style.animationFillModes)
                CssProperty.ANIMATION_PLAY_STATE -> writeOptEnumList(buf, style.animationPlayStates)
                CssProperty.FILTER -> writeOpt(buf, style.filter) { writeFilter(buf, it) }
                CssProperty.BACKDROP_FILTER -> writeOpt(buf, style.backdropFilter) { writeFilter(buf, it) }
                CssProperty.BOX_SIZING -> writeOptEnum(buf, style.boxSizing)
                CssProperty.FLOAT -> writeOptEnum(buf, style.floatSide)
                CssProperty.CLEAR -> writeOptEnum(buf, style.clearSide)
                CssProperty.OUTLINE_WIDTH -> {
                    writeOptLength(buf, style.outlineWidth)
                    writeOptLength(buf, style.focusRingWidth)
                }
                CssProperty.OUTLINE_STYLE -> writeOptEnum(buf, style.outlineStyle)
                CssProperty.OUTLINE_COLOR -> {
                    writeOptColor(buf, style.outlineColor)
                    writeOptColor(buf, style.focusRingColor)
                }
                CssProperty.OUTLINE_OFFSET -> writeOptLength(buf, style.outlineOffset)
                CssProperty.BORDER_TOP_WIDTH -> writeOptLength(buf, style.borderTopWidth)
                CssProperty.BORDER_RIGHT_WIDTH -> writeOptLength(buf, style.borderRightWidth)
                CssProperty.BORDER_BOTTOM_WIDTH -> writeOptLength(buf, style.borderBottomWidth)
                CssProperty.BORDER_LEFT_WIDTH -> writeOptLength(buf, style.borderLeftWidth)
                CssProperty.BORDER_TOP_STYLE -> writeOptEnum(buf, style.borderTopStyle)
                CssProperty.BORDER_RIGHT_STYLE -> writeOptEnum(buf, style.borderRightStyle)
                CssProperty.BORDER_BOTTOM_STYLE -> writeOptEnum(buf, style.borderBottomStyle)
                CssProperty.BORDER_LEFT_STYLE -> writeOptEnum(buf, style.borderLeftStyle)
                CssProperty.BORDER_TOP_COLOR -> writeOptColor(buf, style.borderTopColor)
                CssProperty.BORDER_RIGHT_COLOR -> writeOptColor(buf, style.borderRightColor)
                CssProperty.BORDER_BOTTOM_COLOR -> writeOptColor(buf, style.borderBottomColor)
                CssProperty.BORDER_LEFT_COLOR -> writeOptColor(buf, style.borderLeftColor)
                CssProperty.TEXT_INDENT -> writeOptLength(buf, style.textIndent)
                CssProperty.LIST_STYLE_TYPE -> writeOptEnum(buf, style.listStyleType)
                CssProperty.CONTENT -> writeOpt(buf, style.content) { writeContentValue(buf, pool, it) }
                CssProperty.BORDER_COLLAPSE -> writeOptEnum(buf, style.borderCollapse)
                CssProperty.BORDER_SPACING -> writeOptLength(buf, style.borderSpacing)
                CssProperty.TRANSITION_PROPERTY -> writeOpt(buf, style.transitionProperties) { list ->
                    buf.writeInt(list.size)
                    for (tp in list) writeTransitionProperty(buf, tp)
                }
                CssProperty.TRANSITION_DURATION -> writeOpt(buf, style.transitionDurations) { writeLengthList(buf, it) }
                CssProperty.TRANSITION_TIMING_FUNCTION -> writeOpt(buf, style.transitionTimingFunctions) { list ->
                    buf.writeInt(list.size)
                    for (tf in list) writeTimingFunction(buf, tf)
                }
                CssProperty.TRANSITION_DELAY -> writeOpt(buf, style.transitionDelays) { writeLengthList(buf, it) }
                CssProperty.GRID_TEMPLATE_COLUMNS -> writeOpt(buf, style.gridTemplateColumns) { writeGridTrackList(buf, it) }
                CssProperty.GRID_TEMPLATE_ROWS -> writeOpt(buf, style.gridTemplateRows) { writeGridTrackList(buf, it) }
                CssProperty.GRID_TEMPLATE_AREAS -> writeOpt(buf, style.gridTemplateAreas) { areas ->
                    buf.writeBoolean(areas.isNone)
                    buf.writeInt(areas.rows.size)
                    for (row in areas.rows) {
                        buf.writeInt(row.size)
                        for (cell in row) buf.writeInt(pool.intern(cell))
                    }
                }
                CssProperty.GRID_AREA -> writeOpt(buf, style.gridArea) { writeGridArea(buf, pool, it) }
                CssProperty.GRID_COLUMN -> writeOpt(buf, style.gridColumn) { writeGridPlacement(buf, pool, it) }
                CssProperty.GRID_COLUMN_START -> writeOpt(buf, style.gridColumnStart) { writeGridLine(buf, pool, it) }
                CssProperty.GRID_COLUMN_END -> writeOpt(buf, style.gridColumnEnd) { writeGridLine(buf, pool, it) }
                CssProperty.GRID_ROW -> writeOpt(buf, style.gridRow) { writeGridPlacement(buf, pool, it) }
                CssProperty.GRID_ROW_START -> writeOpt(buf, style.gridRowStart) { writeGridLine(buf, pool, it) }
                CssProperty.GRID_ROW_END -> writeOpt(buf, style.gridRowEnd) { writeGridLine(buf, pool, it) }
                CssProperty.GRID_AUTO_FLOW -> writeOptEnum(buf, style.gridAutoFlow)
                CssProperty.GRID_AUTO_ROWS -> writeOpt(buf, style.gridAutoRows) { writeGridTrackList(buf, it) }
                CssProperty.GRID_AUTO_COLUMNS -> writeOpt(buf, style.gridAutoColumns) { writeGridTrackList(buf, it) }
                CssProperty.JUSTIFY_ITEMS -> writeOptEnum(buf, style.justifyItems)
                CssProperty.JUSTIFY_SELF -> writeOptEnum(buf, style.justifySelf)
                // Shorthand markers without separate fields
                CssProperty.BACKGROUND,
                CssProperty.BORDER,
                CssProperty.OUTLINE,
                CssProperty.BORDER_TOP,
                CssProperty.BORDER_RIGHT,
                CssProperty.BORDER_BOTTOM,
                CssProperty.BORDER_LEFT,
                CssProperty.PLACE_ITEMS,
                CssProperty.PLACE_SELF,
                CssProperty.PLACE_CONTENT -> Unit
            }
        }
    }

    private fun readComponentStyle(r: ReadableByteBuffer, pool: List<String>): ComponentStyle {
        val actLow = r.nextLong()
        val actHigh = r.nextLong()
        val actExt = r.nextLong()
        val impLow = r.nextLong()
        val impHigh = r.nextLong()
        val impExt = r.nextLong()

        val style = ComponentStyle()
        style.update {
            for (prop in CssProperty.entries) {
                if (!isBitSet(actLow, actHigh, actExt, prop.ordinal)) continue
                when (prop) {
                    CssProperty.BACKGROUND_COLOR -> readOptColor(r)?.let { backgroundColor = it }
                    CssProperty.BACKGROUND_IMAGE -> readOpt(r) { readBackgroundImage(r, pool) }?.let { backgroundImage = it }
                    CssProperty.BACKGROUND_SIZE -> readOpt(r) { readBackgroundSize(r) }?.let { backgroundSize = it }
                    CssProperty.BACKGROUND_POSITION -> readOpt(r) { readBackgroundPosition(r) }?.let { backgroundPosition = it }
                    CssProperty.BACKGROUND_REPEAT -> readOptEnum(r, CssBackgroundRepeat.entries)?.let { backgroundRepeat = it }
                    CssProperty.BACKGROUND_ATTACHMENT -> readOptEnum(r, CssBackgroundAttachment.entries)?.let { backgroundAttachment = it }
                    CssProperty.BACKGROUND_CLIP -> readOptEnum(r, CssBackgroundClip.entries)?.let { backgroundClip = it }
                    CssProperty.BACKGROUND_ORIGIN -> readOptEnum(r, CssBackgroundOrigin.entries)?.let { backgroundOrigin = it }
                    CssProperty.COLOR -> readOptColor(r)?.let { color = it }
                    CssProperty.ACCENT_COLOR -> readOptColor(r)?.let { accentColor = it }
                    CssProperty.OPACITY -> readOptFloat(r)?.let { opacity = it }
                    CssProperty.DISPLAY -> readOptEnum(r, CssDisplay.entries)?.let { display = it }
                    CssProperty.VISIBILITY -> readOptEnum(r, CssVisibility.entries)?.let { visibility = it }
                    CssProperty.POSITION -> readOptEnum(r, CssPosition.entries)?.let { position = it }
                    CssProperty.TOP -> readOptLength(r)?.let { top = it }
                    CssProperty.RIGHT -> readOptLength(r)?.let { right = it }
                    CssProperty.BOTTOM -> readOptLength(r)?.let { bottom = it }
                    CssProperty.LEFT -> readOptLength(r)?.let { left = it }
                    CssProperty.WIDTH -> readOptLength(r)?.let { width = it }
                    CssProperty.HEIGHT -> readOptLength(r)?.let { height = it }
                    CssProperty.MIN_WIDTH -> readOptLength(r)?.let { minWidth = it }
                    CssProperty.MIN_HEIGHT -> readOptLength(r)?.let { minHeight = it }
                    CssProperty.MAX_WIDTH -> readOptLength(r)?.let { maxWidth = it }
                    CssProperty.MAX_HEIGHT -> readOptLength(r)?.let { maxHeight = it }
                    CssProperty.MARGIN -> readOptEdgeLengths(r)?.let { margin = it }
                    CssProperty.MARGIN_TOP -> readOptLength(r)?.let { marginTop = it }
                    CssProperty.MARGIN_RIGHT -> readOptLength(r)?.let { marginRight = it }
                    CssProperty.MARGIN_BOTTOM -> readOptLength(r)?.let { marginBottom = it }
                    CssProperty.MARGIN_LEFT -> readOptLength(r)?.let { marginLeft = it }
                    CssProperty.PADDING -> readOptEdgeLengths(r)?.let { padding = it }
                    CssProperty.PADDING_TOP -> readOptLength(r)?.let { paddingTop = it }
                    CssProperty.PADDING_RIGHT -> readOptLength(r)?.let { paddingRight = it }
                    CssProperty.PADDING_BOTTOM -> readOptLength(r)?.let { paddingBottom = it }
                    CssProperty.PADDING_LEFT -> readOptLength(r)?.let { paddingLeft = it }
                    CssProperty.BORDER_WIDTH -> readOptEdgeLengths(r)?.let { borderWidth = it }
                    CssProperty.BORDER_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { borderStyle = it }
                    CssProperty.BORDER_COLOR -> readOptColor(r)?.let { borderColor = it }
                    CssProperty.BORDER_RADIUS -> readOpt(r) {
                        CssCornerRadii(readLength(r), readLength(r), readLength(r), readLength(r))
                    }?.let { borderRadius = it }
                    CssProperty.BOX_SHADOW -> readOpt(r) { readShadowList(r) }?.let { boxShadow = it }
                    CssProperty.TEXT_SHADOW -> readOpt(r) { readShadowList(r) }?.let { textShadow = it }
                    CssProperty.FONT_FAMILY -> readOpt(r) {
                        val genOrd = r.nextInt()
                        val generic = if (genOrd == -1) null else enumByOrd(CssGenericFontFamily.entries, genOrd)
                        val famName = readStringOrNull(r, pool)
                        val fbCount = readBoundedCount(r)
                        val fallbacks = ArrayList<CssGenericFontFamily>(fbCount)
                        for (i in 0 until fbCount) {
                            fallbacks.add(enumByOrd(CssGenericFontFamily.entries, r.nextInt()))
                        }
                        CssFontFamily(genericFamily = generic, familyName = famName, fallbacks = fallbacks)
                    }?.let { fontFamily = it }
                    CssProperty.FONT_SIZE -> readOptLength(r)?.let { fontSize = it }
                    CssProperty.FONT_WEIGHT -> {
                        readOptEnum(r, FontWeight.entries)?.let { fontWeight = it }
                        readOptInt(r)?.let { fontWeightNumeric = it }
                    }
                    CssProperty.FONT_STYLE -> readOptEnum(r, CssFontStyle.entries)?.let { fontStyle = it }
                    CssProperty.LINE_HEIGHT -> readOptLength(r)?.let { lineHeight = it }
                    CssProperty.LETTER_SPACING -> readOptLength(r)?.let { letterSpacing = it }
                    CssProperty.TEXT_ALIGN -> readOptEnum(r, TextAlignment.entries)?.let { textAlign = it }
                    CssProperty.TEXT_DECORATION -> readOptEnum(r, CssTextDecoration.entries)?.let { textDecoration = it }
                    CssProperty.TEXT_TRANSFORM -> readOptEnum(r, TextTransform.entries)?.let { textTransform = it }
                    CssProperty.TEXT_OVERFLOW -> readOptEnum(r, TextOverflow.entries)?.let { textOverflow = it }
                    CssProperty.WHITE_SPACE -> readOptEnum(r, CssWhiteSpace.entries)?.let { whiteSpace = it }
                    CssProperty.WORD_BREAK -> readOptEnum(r, CssWordBreak.entries)?.let { wordBreak = it }
                    CssProperty.VERTICAL_ALIGN -> readOptEnum(r, CssVerticalAlign.entries)?.let { verticalAlign = it }
                    CssProperty.FLEX_DIRECTION -> readOptEnum(r, FlexDirection.entries)?.let { flexDirection = it }
                    CssProperty.FLEX_WRAP -> readOptEnum(r, FlexWrap.entries)?.let { flexWrap = it }
                    CssProperty.JUSTIFY_CONTENT -> readOptEnum(r, JustifyContent.entries)?.let { justifyContent = it }
                    CssProperty.ALIGN_ITEMS -> readOptEnum(r, AlignItems.entries)?.let { alignItems = it }
                    CssProperty.ALIGN_SELF -> readOptEnum(r, AlignSelf.entries)?.let { alignSelf = it }
                    CssProperty.ALIGN_CONTENT -> readOptEnum(r, CssAlignContent.entries)?.let { alignContent = it }
                    CssProperty.FLEX_GROW -> readOptFloat(r)?.let { flexGrow = it }
                    CssProperty.FLEX_SHRINK -> readOptFloat(r)?.let { flexShrink = it }
                    CssProperty.FLEX_BASIS -> readOptLength(r)?.let { flexBasis = it }
                    CssProperty.ORDER -> readOptInt(r)?.let { order = it }
                    CssProperty.GAP -> readOptLength(r)?.let { gap = it }
                    CssProperty.ROW_GAP -> readOptLength(r)?.let { rowGap = it }
                    CssProperty.COLUMN_GAP -> readOptLength(r)?.let { columnGap = it }
                    CssProperty.OVERFLOW -> readOptEnum(r, OverflowBehavior.entries)?.let { overflow = it }
                    CssProperty.OVERFLOW_X -> readOptEnum(r, OverflowBehavior.entries)?.let { overflowX = it }
                    CssProperty.OVERFLOW_Y -> readOptEnum(r, OverflowBehavior.entries)?.let { overflowY = it }
                    CssProperty.CURSOR -> readOpt(r) { readCursor(r, pool) }?.let { cursor = it }
                    CssProperty.POINTER_EVENTS -> readOptEnum(r, CssPointerEvents.entries)?.let { pointerEvents = it }
                    CssProperty.USER_SELECT -> readOptEnum(r, CssUserSelect.entries)?.let { userSelect = it }
                    CssProperty.OBJECT_FIT -> readOptEnum(r, ObjectFit.entries)?.let { objectFit = it }
                    CssProperty.ASPECT_RATIO -> readOpt(r) {
                        CssAspectRatio(r.nextFloat(), r.nextFloat(), r.nextBoolean())
                    }?.let { aspectRatio = it }
                    CssProperty.Z_INDEX -> readOptInt(r)?.let { zIndex = it }
                    CssProperty.TRANSFORM -> readOpt(r) { readTransform(r) }?.let { transform = it }
                    CssProperty.TRANSFORM_ORIGIN -> readOpt(r) { readBackgroundPosition(r) }?.let { transformOrigin = it }
                    CssProperty.TRANSITION -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssTransitionSpec>(c)
                        for (i in 0 until c) {
                            list.add(CssTransitionSpec(readTransitionProperty(r), readLength(r), readTimingFunction(r), readLength(r)))
                        }
                        list
                    }?.let { transitions = it }
                    CssProperty.ANIMATION -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssAnimationSpec>(c)
                        for (i in 0 until c) {
                            list.add(
                                CssAnimationSpec(
                                    name = readStringNonNull(r, pool),
                                    duration = readLength(r),
                                    timingFunction = readTimingFunction(r),
                                    delay = readLength(r),
                                    iterationCount = readIterationCount(r),
                                    direction = enumByOrd(CssAnimationDirection.entries, r.nextInt()),
                                    fillMode = enumByOrd(CssAnimationFillMode.entries, r.nextInt()),
                                    playState = enumByOrd(CssAnimationPlayState.entries, r.nextInt())
                                )
                            )
                        }
                        list
                    }?.let { animations = it }
                    CssProperty.ANIMATION_NAME -> readOpt(r) { readStringList(r, pool) }?.let { animationNames = it }
                    CssProperty.ANIMATION_DURATION -> readOpt(r) { readLengthList(r) }?.let { animationDurations = it }
                    CssProperty.ANIMATION_TIMING_FUNCTION -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssTimingFunction>(c)
                        for (i in 0 until c) list.add(readTimingFunction(r))
                        list
                    }?.let { animationTimingFunctions = it }
                    CssProperty.ANIMATION_DELAY -> readOpt(r) { readLengthList(r) }?.let { animationDelays = it }
                    CssProperty.ANIMATION_ITERATION_COUNT -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssIterationCount>(c)
                        for (i in 0 until c) list.add(readIterationCount(r))
                        list
                    }?.let { animationIterationCounts = it }
                    CssProperty.ANIMATION_DIRECTION -> readOptEnumList(r, CssAnimationDirection.entries)?.let { animationDirections = it }
                    CssProperty.ANIMATION_FILL_MODE -> readOptEnumList(r, CssAnimationFillMode.entries)?.let { animationFillModes = it }
                    CssProperty.ANIMATION_PLAY_STATE -> readOptEnumList(r, CssAnimationPlayState.entries)?.let { animationPlayStates = it }
                    CssProperty.FILTER -> readOpt(r) { readFilter(r) }?.let { filter = it }
                    CssProperty.BACKDROP_FILTER -> readOpt(r) { readFilter(r) }?.let { backdropFilter = it }
                    CssProperty.BOX_SIZING -> readOptEnum(r, CssBoxSizing.entries)?.let { boxSizing = it }
                    CssProperty.FLOAT -> readOptEnum(r, CssFloat.entries)?.let { floatSide = it }
                    CssProperty.CLEAR -> readOptEnum(r, CssClear.entries)?.let { clearSide = it }
                    CssProperty.OUTLINE_WIDTH -> {
                        readOptLength(r)?.let { outlineWidth = it }
                        readOptLength(r)?.let { focusRingWidth = it }
                    }
                    CssProperty.OUTLINE_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { outlineStyle = it }
                    CssProperty.OUTLINE_COLOR -> {
                        readOptColor(r)?.let { outlineColor = it }
                        readOptColor(r)?.let { focusRingColor = it }
                    }
                    CssProperty.OUTLINE_OFFSET -> readOptLength(r)?.let { outlineOffset = it }
                    CssProperty.BORDER_TOP_WIDTH -> readOptLength(r)?.let { borderTopWidth = it }
                    CssProperty.BORDER_RIGHT_WIDTH -> readOptLength(r)?.let { borderRightWidth = it }
                    CssProperty.BORDER_BOTTOM_WIDTH -> readOptLength(r)?.let { borderBottomWidth = it }
                    CssProperty.BORDER_LEFT_WIDTH -> readOptLength(r)?.let { borderLeftWidth = it }
                    CssProperty.BORDER_TOP_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { borderTopStyle = it }
                    CssProperty.BORDER_RIGHT_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { borderRightStyle = it }
                    CssProperty.BORDER_BOTTOM_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { borderBottomStyle = it }
                    CssProperty.BORDER_LEFT_STYLE -> readOptEnum(r, CssBorderStyle.entries)?.let { borderLeftStyle = it }
                    CssProperty.BORDER_TOP_COLOR -> readOptColor(r)?.let { borderTopColor = it }
                    CssProperty.BORDER_RIGHT_COLOR -> readOptColor(r)?.let { borderRightColor = it }
                    CssProperty.BORDER_BOTTOM_COLOR -> readOptColor(r)?.let { borderBottomColor = it }
                    CssProperty.BORDER_LEFT_COLOR -> readOptColor(r)?.let { borderLeftColor = it }
                    CssProperty.TEXT_INDENT -> readOptLength(r)?.let { textIndent = it }
                    CssProperty.LIST_STYLE_TYPE -> readOptEnum(r, CssListStyleType.entries)?.let { listStyleType = it }
                    CssProperty.CONTENT -> readOpt(r) { readContentValue(r, pool) }?.let { content = it }
                    CssProperty.BORDER_COLLAPSE -> readOptEnum(r, CssBorderCollapse.entries)?.let { borderCollapse = it }
                    CssProperty.BORDER_SPACING -> readOptLength(r)?.let { borderSpacing = it }
                    CssProperty.TRANSITION_PROPERTY -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssTransitionProperty>(c)
                        for (i in 0 until c) list.add(readTransitionProperty(r))
                        list
                    }?.let { transitionProperties = it }
                    CssProperty.TRANSITION_DURATION -> readOpt(r) { readLengthList(r) }?.let { transitionDurations = it }
                    CssProperty.TRANSITION_TIMING_FUNCTION -> readOpt(r) {
                        val c = readBoundedCount(r)
                        val list = ArrayList<CssTimingFunction>(c)
                        for (i in 0 until c) list.add(readTimingFunction(r))
                        list
                    }?.let { transitionTimingFunctions = it }
                    CssProperty.TRANSITION_DELAY -> readOpt(r) { readLengthList(r) }?.let { transitionDelays = it }
                    CssProperty.GRID_TEMPLATE_COLUMNS -> readOpt(r) { readGridTrackList(r) }?.let { gridTemplateColumns = it }
                    CssProperty.GRID_TEMPLATE_ROWS -> readOpt(r) { readGridTrackList(r) }?.let { gridTemplateRows = it }
                    CssProperty.GRID_TEMPLATE_AREAS -> readOpt(r) {
                        val isNone = r.nextBoolean()
                        val rowCount = readBoundedCount(r)
                        val rows = ArrayList<List<String?>>(rowCount)
                        for (i in 0 until rowCount) {
                            val cellCount = readBoundedCount(r)
                            val row = ArrayList<String?>(cellCount)
                            for (j in 0 until cellCount) row.add(readStringOrNull(r, pool))
                            rows.add(row)
                        }
                        CssGridTemplateAreas(rows, isNone)
                    }?.let { gridTemplateAreas = it }
                    CssProperty.GRID_AREA -> readOpt(r) { readGridArea(r, pool) }?.let { gridArea = it }
                    CssProperty.GRID_COLUMN -> readOpt(r) { readGridPlacement(r, pool) }?.let { gridColumn = it }
                    CssProperty.GRID_COLUMN_START -> readOpt(r) { readGridLine(r, pool) }?.let { gridColumnStart = it }
                    CssProperty.GRID_COLUMN_END -> readOpt(r) { readGridLine(r, pool) }?.let { gridColumnEnd = it }
                    CssProperty.GRID_ROW -> readOpt(r) { readGridPlacement(r, pool) }?.let { gridRow = it }
                    CssProperty.GRID_ROW_START -> readOpt(r) { readGridLine(r, pool) }?.let { gridRowStart = it }
                    CssProperty.GRID_ROW_END -> readOpt(r) { readGridLine(r, pool) }?.let { gridRowEnd = it }
                    CssProperty.GRID_AUTO_FLOW -> readOptEnum(r, CssGridAutoFlow.entries)?.let { gridAutoFlow = it }
                    CssProperty.GRID_AUTO_ROWS -> readOpt(r) { readGridTrackList(r) }?.let { gridAutoRows = it }
                    CssProperty.GRID_AUTO_COLUMNS -> readOpt(r) { readGridTrackList(r) }?.let { gridAutoColumns = it }
                    CssProperty.JUSTIFY_ITEMS -> readOptEnum(r, CssJustifyItems.entries)?.let { justifyItems = it }
                    CssProperty.JUSTIFY_SELF -> readOptEnum(r, CssJustifySelf.entries)?.let { justifySelf = it }
                    CssProperty.BACKGROUND,
                    CssProperty.BORDER,
                    CssProperty.OUTLINE,
                    CssProperty.BORDER_TOP,
                    CssProperty.BORDER_RIGHT,
                    CssProperty.BORDER_BOTTOM,
                    CssProperty.BORDER_LEFT,
                    CssProperty.PLACE_ITEMS,
                    CssProperty.PLACE_SELF,
                    CssProperty.PLACE_CONTENT -> Unit
                }
            }
            for (prop in CssProperty.entries) {
                if (isBitSet(impLow, impHigh, impExt, prop.ordinal)) {
                    style.markImportant(prop, true)
                }
            }
        }
        return style
    }

    private fun isBitSet(low: Long, high: Long, ext: Long, ord: Int): Boolean {
        return when {
            ord < 64 -> (low and (1L shl ord)) != 0L
            ord < 128 -> (high and (1L shl (ord - 64))) != 0L
            else -> (ext and (1L shl (ord - 128))) != 0L
        }
    }

    private fun writeLength(buf: WritableByteBuffer, len: CssLength) {
        buf.writeFloat(len.value)
        buf.writeInt(len.unit.ordinal)
        buf.writeBoolean(len.calc != null)
        if (len.calc != null) {
            writeCalcExpr(buf, len.calc!!)
        }
    }

    private fun readLength(r: ReadableByteBuffer): CssLength {
        val value = r.nextFloat()
        val unit = enumByOrd(CssUnit.entries, r.nextInt())
        val calc = if (r.nextBoolean()) readCalcExpr(r) else null
        return CssLength(value, unit, calc)
    }

    private fun writeCalcExpr(buf: WritableByteBuffer, expr: CalcExpression) {
        when (expr) {
            is CalcExpression.Literal -> {
                buf.writeByte(0)
                writeLength(buf, expr.length)
            }
            is CalcExpression.BinaryOp -> {
                buf.writeByte(1)
                buf.writeInt(expr.op.ordinal)
                writeCalcExpr(buf, expr.left)
                writeCalcExpr(buf, expr.right)
            }
            is CalcExpression.Func -> {
                buf.writeByte(2)
                buf.writeInt(expr.fn.ordinal)
                buf.writeInt(expr.args.size)
                for (arg in expr.args) writeCalcExpr(buf, arg)
            }
        }
    }

    private fun readCalcExpr(r: ReadableByteBuffer): CalcExpression {
        return when (r.nextByte().toInt()) {
            0 -> CalcExpression.Literal(readLength(r))
            1 -> {
                val op = enumByOrd(CalcOperator.entries, r.nextInt())
                CalcExpression.BinaryOp(op, readCalcExpr(r), readCalcExpr(r))
            }
            2 -> {
                val fn = enumByOrd(CalcFunctionKind.entries, r.nextInt())
                val c = readBoundedCount(r)
                val args = ArrayList<CalcExpression>(c)
                for (i in 0 until c) args.add(readCalcExpr(r))
                CalcExpression.Func(fn, args)
            }
            else -> throw IllegalStateException("Unknown CalcExpression tag")
        }
    }

    private fun writeColor(buf: WritableByteBuffer, c: RgbaColor) {
        buf.writeByte(c.r.toByte())
        buf.writeByte(c.g.toByte())
        buf.writeByte(c.b.toByte())
        buf.writeByte(c.a.toByte())
    }

    private fun readColor(r: ReadableByteBuffer): RgbaColor =
        RgbaColor(
            r.nextByte().toInt() and 0xFF,
            r.nextByte().toInt() and 0xFF,
            r.nextByte().toInt() and 0xFF,
            r.nextByte().toInt() and 0xFF
        )

    private fun writeEdgeLengths(buf: WritableByteBuffer, e: CssEdgeLengths) {
        writeLength(buf, e.top)
        writeLength(buf, e.right)
        writeLength(buf, e.bottom)
        writeLength(buf, e.left)
    }

    private fun readEdgeLengths(r: ReadableByteBuffer): CssEdgeLengths =
        CssEdgeLengths(readLength(r), readLength(r), readLength(r), readLength(r))

    private fun writeBackgroundImage(buf: WritableByteBuffer, pool: StringPoolBuilder, img: CssBackgroundImage) {
        buf.writeBoolean(img.isNone)
        buf.writeInt(pool.intern(img.urlOrPath))
        writeOpt(buf, img.gradient) { writeGradient(buf, it) }
        buf.writeInt(img.layers.size)
        for (layer in img.layers) writeBackgroundImage(buf, pool, layer)
    }

    private fun readBackgroundImage(r: ReadableByteBuffer, pool: List<String>): CssBackgroundImage {
        val isNone = r.nextBoolean()
        val urlOrPath = readStringOrNull(r, pool)
        val gradient = readOpt(r) { readGradient(r) }
        val layerCount = readBoundedCount(r)
        val layers = ArrayList<CssBackgroundImage>(layerCount)
        for (i in 0 until layerCount) layers.add(readBackgroundImage(r, pool))
        return CssBackgroundImage(gradient = gradient, urlOrPath = urlOrPath, layers = layers, isNone = isNone)
    }

    private fun writeGradient(buf: WritableByteBuffer, g: Gradient) {
        when (g) {
            is LinearGradient -> {
                buf.writeByte(0)
                buf.writeFloat(g.angleDegrees)
                buf.writeBoolean(g.repeating)
                writeGradientStops(buf, g.stops)
            }
            is RadialGradient -> {
                buf.writeByte(1)
                buf.writeFloat(g.centerX)
                buf.writeFloat(g.centerY)
                buf.writeFloat(g.radiusX)
                buf.writeFloat(g.radiusY)
                buf.writeInt(g.shape.ordinal)
                buf.writeBoolean(g.repeating)
                writeGradientStops(buf, g.stops)
            }
            else -> throw IllegalStateException("Unsupported Gradient subclass")
        }
    }

    private fun readGradient(r: ReadableByteBuffer): Gradient {
        return when (r.nextByte().toInt()) {
            0 -> {
                val angle = r.nextFloat()
                val rep = r.nextBoolean()
                val stops = readGradientStops(r)
                LinearGradient(angle, *stops.toTypedArray(), repeating = rep)
            }
            1 -> {
                val cx = r.nextFloat()
                val cy = r.nextFloat()
                val rx = r.nextFloat()
                val ry = r.nextFloat()
                val shape = enumByOrd(RadialGradientShape.entries, r.nextInt())
                val rep = r.nextBoolean()
                val stops = readGradientStops(r)
                RadialGradient(cx, cy, rx, ry, shape, stops, rep)
            }
            else -> throw IllegalStateException("Unknown gradient tag")
        }
    }

    private fun writeGradientStops(buf: WritableByteBuffer, stops: List<GradientStop>) {
        buf.writeInt(stops.size)
        for (s in stops) {
            writeColor(buf, s.color)
            writeOptFloat(buf, s.position)
        }
    }

    private fun readGradientStops(r: ReadableByteBuffer): List<GradientStop> {
        val c = readBoundedCount(r)
        val list = ArrayList<GradientStop>(c)
        for (i in 0 until c) {
            list.add(GradientStop(readColor(r), readOptFloat(r)))
        }
        return list
    }

    private fun writeBackgroundSize(buf: WritableByteBuffer, bs: CssBackgroundSize) {
        writeOptEnum(buf, bs.keyword)
        writeOptLength(buf, bs.width)
        writeOptLength(buf, bs.height)
    }

    private fun readBackgroundSize(r: ReadableByteBuffer): CssBackgroundSize =
        CssBackgroundSize(readOptEnum(r, CssBackgroundSizeKeyword.entries), readOptLength(r), readOptLength(r))

    private fun writeBackgroundPosition(buf: WritableByteBuffer, bp: CssBackgroundPosition) {
        buf.writeInt(bp.horizontalEdge.ordinal)
        buf.writeInt(bp.verticalEdge.ordinal)
        writeOptLength(buf, bp.offsetX)
        writeOptLength(buf, bp.offsetY)
    }

    private fun readBackgroundPosition(r: ReadableByteBuffer): CssBackgroundPosition =
        CssBackgroundPosition(
            enumByOrd(CssPositionEdge.entries, r.nextInt()),
            enumByOrd(CssPositionEdge.entries, r.nextInt()),
            readOptLength(r),
            readOptLength(r)
        )

    private fun writeShadowList(buf: WritableByteBuffer, sl: CssShadowList) {
        buf.writeBoolean(sl.isNone)
        buf.writeInt(sl.shadows.size)
        for (s in sl.shadows) writeShadow(buf, s)
    }

    private fun readShadowList(r: ReadableByteBuffer): CssShadowList {
        val isNone = r.nextBoolean()
        val c = readBoundedCount(r)
        val shadows = ArrayList<CssShadow>(c)
        for (i in 0 until c) shadows.add(readShadow(r))
        return CssShadowList(shadows, isNone)
    }

    private fun writeShadow(buf: WritableByteBuffer, s: CssShadow) {
        writeLength(buf, s.offsetX)
        writeLength(buf, s.offsetY)
        writeLength(buf, s.blurRadius)
        writeLength(buf, s.spreadRadius)
        writeColor(buf, s.color)
        buf.writeBoolean(s.inset)
    }

    private fun readShadow(r: ReadableByteBuffer): CssShadow =
        CssShadow(readLength(r), readLength(r), readLength(r), readLength(r), readColor(r), r.nextBoolean())

    private fun writeFilter(buf: WritableByteBuffer, f: CssFilter) {
        writeOptLength(buf, f.blur)
        writeOptFloat(buf, f.brightness)
        writeOptFloat(buf, f.contrast)
        writeOptFloat(buf, f.grayscale)
        writeOptLength(buf, f.hueRotate)
        writeOptFloat(buf, f.invert)
        writeOptFloat(buf, f.opacity)
        writeOptFloat(buf, f.saturate)
        writeOptFloat(buf, f.sepia)
        writeOpt(buf, f.dropShadow) { writeShadow(buf, it) }
        buf.writeBoolean(f.isNone)
    }

    private fun readFilter(r: ReadableByteBuffer): CssFilter =
        CssFilter(
            blur = readOptLength(r),
            brightness = readOptFloat(r),
            contrast = readOptFloat(r),
            grayscale = readOptFloat(r),
            hueRotate = readOptLength(r),
            invert = readOptFloat(r),
            opacity = readOptFloat(r),
            saturate = readOptFloat(r),
            sepia = readOptFloat(r),
            dropShadow = readOpt(r) { readShadow(r) },
            isNone = r.nextBoolean()
        )

    private fun writeTransform(buf: WritableByteBuffer, t: CssTransform) {
        buf.writeInt(t.operations.size)
        for (op in t.operations) {
            when (op) {
                is CssTransformOp.Translate -> {
                    buf.writeByte(0)
                    writeLength(buf, op.x)
                    writeLength(buf, op.y)
                }
                is CssTransformOp.Scale -> {
                    buf.writeByte(1)
                    buf.writeFloat(op.x)
                    buf.writeFloat(op.y)
                }
                is CssTransformOp.Rotate -> {
                    buf.writeByte(2)
                    writeLength(buf, op.angle)
                }
                is CssTransformOp.Skew -> {
                    buf.writeByte(3)
                    writeLength(buf, op.x)
                    writeLength(buf, op.y)
                }
                is CssTransformOp.Matrix -> {
                    buf.writeByte(4)
                    buf.writeFloat(op.a)
                    buf.writeFloat(op.b)
                    buf.writeFloat(op.c)
                    buf.writeFloat(op.d)
                    buf.writeFloat(op.e)
                    buf.writeFloat(op.f)
                }
            }
        }
    }

    private fun readTransform(r: ReadableByteBuffer): CssTransform {
        val c = readBoundedCount(r)
        val ops = ArrayList<CssTransformOp>(c)
        for (i in 0 until c) {
            val op = when (r.nextByte().toInt()) {
                0 -> CssTransformOp.Translate(readLength(r), readLength(r))
                1 -> CssTransformOp.Scale(r.nextFloat(), r.nextFloat())
                2 -> CssTransformOp.Rotate(readLength(r))
                3 -> CssTransformOp.Skew(readLength(r), readLength(r))
                4 -> CssTransformOp.Matrix(r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat())
                else -> throw IllegalStateException("Unknown transform op tag")
            }
            ops.add(op)
        }
        return CssTransform(ops)
    }

    private fun writeCursor(buf: WritableByteBuffer, pool: StringPoolBuilder, cursor: CssCursorValue) {
        when (cursor) {
            is CssCursor -> {
                buf.writeByte(0)
                buf.writeInt(cursor.ordinal)
            }
            is CssCustomCursor -> {
                buf.writeByte(1)
                buf.writeInt(pool.intern(cursor.svgMarkup))
                buf.writeInt(pool.intern(cursor.urlOrPath))
                buf.writeInt(cursor.widthPx)
                buf.writeInt(cursor.heightPx)
                buf.writeInt(cursor.hotspotX)
                buf.writeInt(cursor.hotspotY)
                buf.writeInt(cursor.fallback.ordinal)
            }
            else -> throw IllegalStateException("Unknown cursor value")
        }
    }

    private fun readCursor(r: ReadableByteBuffer, pool: List<String>): CssCursorValue {
        return when (r.nextByte().toInt()) {
            0 -> enumByOrd(CssCursor.entries, r.nextInt())
            1 -> CssCustomCursor(
                svgMarkup = readStringOrNull(r, pool),
                urlOrPath = readStringOrNull(r, pool),
                widthPx = r.nextInt(),
                heightPx = r.nextInt(),
                hotspotX = r.nextInt(),
                hotspotY = r.nextInt(),
                fallback = enumByOrd(CssCursor.entries, r.nextInt())
            )
            else -> throw IllegalStateException("Unknown cursor tag")
        }
    }

    private fun writeContentValue(buf: WritableByteBuffer, pool: StringPoolBuilder, v: CssContentValue) {
        when (v) {
            is CssContentValue.Normal -> buf.writeByte(0)
            is CssContentValue.None -> buf.writeByte(1)
            is CssContentValue.Text -> {
                buf.writeByte(2)
                buf.writeInt(pool.intern(v.text))
            }
            is CssContentValue.Attr -> {
                buf.writeByte(3)
                buf.writeInt(pool.intern(v.attributeName))
            }
            is CssContentValue.Counter -> {
                buf.writeByte(4)
                buf.writeInt(pool.intern(v.counterName))
                writeOptEnum(buf, v.style)
            }
        }
    }

    private fun readContentValue(r: ReadableByteBuffer, pool: List<String>): CssContentValue {
        return when (r.nextByte().toInt()) {
            0 -> CssContentValue.Normal
            1 -> CssContentValue.None
            2 -> CssContentValue.Text(readStringNonNull(r, pool))
            3 -> CssContentValue.Attr(readStringNonNull(r, pool))
            4 -> CssContentValue.Counter(readStringNonNull(r, pool), readOptEnum(r, CssListStyleType.entries))
            else -> throw IllegalStateException("Unknown CssContentValue tag")
        }
    }

    private fun writeTimingFunction(buf: WritableByteBuffer, tf: CssTimingFunction) {
        buf.writeFloat(tf.x1)
        buf.writeFloat(tf.y1)
        buf.writeFloat(tf.x2)
        buf.writeFloat(tf.y2)
        buf.writeBoolean(tf.isLinear)
    }

    private fun readTimingFunction(r: ReadableByteBuffer): CssTimingFunction =
        CssTimingFunction(r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextFloat(), r.nextBoolean())

    private fun writeTransitionProperty(buf: WritableByteBuffer, tp: CssTransitionProperty) {
        when (tp) {
            is CssTransitionProperty.All -> buf.writeByte(0)
            is CssTransitionProperty.None -> buf.writeByte(1)
            is CssTransitionProperty.Property -> {
                buf.writeByte(2)
                buf.writeInt(tp.property.ordinal)
            }
        }
    }

    private fun readTransitionProperty(r: ReadableByteBuffer): CssTransitionProperty {
        return when (r.nextByte().toInt()) {
            0 -> CssTransitionProperty.All
            1 -> CssTransitionProperty.None
            2 -> CssTransitionProperty.Property(enumByOrd(CssProperty.entries, r.nextInt()))
            else -> throw IllegalStateException("Unknown CssTransitionProperty tag")
        }
    }

    private fun writeIterationCount(buf: WritableByteBuffer, ic: CssIterationCount) {
        when (ic) {
            is CssIterationCount.Infinite -> buf.writeByte(0)
            is CssIterationCount.Finite -> {
                buf.writeByte(1)
                buf.writeFloat(ic.count)
            }
        }
    }

    private fun readIterationCount(r: ReadableByteBuffer): CssIterationCount {
        return when (r.nextByte().toInt()) {
            0 -> CssIterationCount.Infinite
            1 -> CssIterationCount.Finite(r.nextFloat())
            else -> throw IllegalStateException("Unknown CssIterationCount tag")
        }
    }

    private fun writeGridTrackList(buf: WritableByteBuffer, list: CssGridTrackList) {
        buf.writeBoolean(list.isNone)
        buf.writeInt(list.tracks.size)
        for (t in list.tracks) writeGridTrackSize(buf, t)
    }

    private fun readGridTrackList(r: ReadableByteBuffer): CssGridTrackList {
        val isNone = r.nextBoolean()
        val c = readBoundedCount(r)
        val tracks = ArrayList<CssGridTrackSize>(c)
        for (i in 0 until c) tracks.add(readGridTrackSize(r))
        return CssGridTrackList(tracks, isNone)
    }

    private fun writeGridTrackSize(buf: WritableByteBuffer, t: CssGridTrackSize) {
        when (t) {
            is CssGridTrackSize.Fixed -> {
                buf.writeByte(0)
                writeLength(buf, t.length)
            }
            is CssGridTrackSize.MinMax -> {
                buf.writeByte(1)
                writeLength(buf, t.min)
                writeLength(buf, t.max)
            }
            is CssGridTrackSize.FitContent -> {
                buf.writeByte(2)
                writeLength(buf, t.limit)
            }
            is CssGridTrackSize.Repeat -> {
                buf.writeByte(3)
                when (val cnt = t.count) {
                    is CssGridRepeatCount.AutoFill -> buf.writeByte(0)
                    is CssGridRepeatCount.AutoFit -> buf.writeByte(1)
                    is CssGridRepeatCount.Fixed -> {
                        buf.writeByte(2)
                        buf.writeInt(cnt.count)
                    }
                }
                buf.writeInt(t.tracks.size)
                for (sub in t.tracks) writeGridTrackSize(buf, sub)
            }
        }
    }

    private fun readGridTrackSize(r: ReadableByteBuffer): CssGridTrackSize {
        return when (r.nextByte().toInt()) {
            0 -> CssGridTrackSize.Fixed(readLength(r))
            1 -> CssGridTrackSize.MinMax(readLength(r), readLength(r))
            2 -> CssGridTrackSize.FitContent(readLength(r))
            3 -> {
                val cnt = when (r.nextByte().toInt()) {
                    0 -> CssGridRepeatCount.AutoFill
                    1 -> CssGridRepeatCount.AutoFit
                    2 -> CssGridRepeatCount.Fixed(r.nextInt())
                    else -> throw IllegalStateException("Unknown repeat count tag")
                }
                val c = readBoundedCount(r)
                val tracks = ArrayList<CssGridTrackSize>(c)
                for (i in 0 until c) tracks.add(readGridTrackSize(r))
                CssGridTrackSize.Repeat(cnt, tracks)
            }
            else -> throw IllegalStateException("Unknown grid track size tag")
        }
    }

    private fun writeGridLine(buf: WritableByteBuffer, pool: StringPoolBuilder, line: CssGridLine) {
        when (line) {
            is CssGridLine.Auto -> buf.writeByte(0)
            is CssGridLine.Index -> {
                buf.writeByte(1)
                buf.writeInt(line.line)
            }
            is CssGridLine.Span -> {
                buf.writeByte(2)
                buf.writeInt(line.count)
                buf.writeInt(pool.intern(line.name))
            }
            is CssGridLine.Named -> {
                buf.writeByte(3)
                buf.writeInt(pool.intern(line.name))
                writeOptInt(buf, line.index)
            }
        }
    }

    private fun readGridLine(r: ReadableByteBuffer, pool: List<String>): CssGridLine {
        return when (r.nextByte().toInt()) {
            0 -> CssGridLine.Auto
            1 -> CssGridLine.Index(r.nextInt())
            2 -> CssGridLine.Span(r.nextInt(), readStringOrNull(r, pool))
            3 -> CssGridLine.Named(readStringNonNull(r, pool), readOptInt(r))
            else -> throw IllegalStateException("Unknown grid line tag")
        }
    }

    private fun writeGridPlacement(buf: WritableByteBuffer, pool: StringPoolBuilder, gp: CssGridPlacement) {
        writeGridLine(buf, pool, gp.start)
        writeOpt(buf, gp.end) { writeGridLine(buf, pool, it) }
    }

    private fun readGridPlacement(r: ReadableByteBuffer, pool: List<String>): CssGridPlacement =
        CssGridPlacement(readGridLine(r, pool), readOpt(r) { readGridLine(r, pool) })

    private fun writeGridArea(buf: WritableByteBuffer, pool: StringPoolBuilder, ga: CssGridArea) {
        when (ga) {
            is CssGridArea.Named -> {
                buf.writeByte(0)
                buf.writeInt(pool.intern(ga.name))
            }
            is CssGridArea.Lines -> {
                buf.writeByte(1)
                writeGridLine(buf, pool, ga.rowStart)
                writeOpt(buf, ga.columnStart) { writeGridLine(buf, pool, it) }
                writeOpt(buf, ga.rowEnd) { writeGridLine(buf, pool, it) }
                writeOpt(buf, ga.columnEnd) { writeGridLine(buf, pool, it) }
            }
        }
    }

    private fun readGridArea(r: ReadableByteBuffer, pool: List<String>): CssGridArea {
        return when (r.nextByte().toInt()) {
            0 -> CssGridArea.Named(readStringNonNull(r, pool))
            1 -> CssGridArea.Lines(
                rowStart = readGridLine(r, pool),
                columnStart = readOpt(r) { readGridLine(r, pool) },
                rowEnd = readOpt(r) { readGridLine(r, pool) },
                columnEnd = readOpt(r) { readGridLine(r, pool) }
            )
            else -> throw IllegalStateException("Unknown grid area tag")
        }
    }

    private inline fun <T : Any> writeOpt(buf: WritableByteBuffer, value: T?, writer: (T) -> Unit) {
        buf.writeBoolean(value != null)
        if (value != null) writer(value)
    }

    private inline fun <T : Any> readOpt(r: ReadableByteBuffer, reader: () -> T): T? {
        return if (r.nextBoolean()) reader() else null
    }

    private fun writeOptLength(buf: WritableByteBuffer, v: CssLength?) = writeOpt(buf, v) { writeLength(buf, it) }
    private fun readOptLength(r: ReadableByteBuffer): CssLength? = readOpt(r) { readLength(r) }

    private fun writeOptColor(buf: WritableByteBuffer, v: RgbaColor?) = writeOpt(buf, v) { writeColor(buf, it) }
    private fun readOptColor(r: ReadableByteBuffer): RgbaColor? = readOpt(r) { readColor(r) }

    private fun writeOptEdgeLengths(buf: WritableByteBuffer, v: CssEdgeLengths?) = writeOpt(buf, v) { writeEdgeLengths(buf, it) }
    private fun readOptEdgeLengths(r: ReadableByteBuffer): CssEdgeLengths? = readOpt(r) { readEdgeLengths(r) }

    private fun writeOptFloat(buf: WritableByteBuffer, v: Float?) = writeOpt(buf, v) { buf.writeFloat(it) }
    private fun readOptFloat(r: ReadableByteBuffer): Float? = readOpt(r) { r.nextFloat() }

    private fun writeOptInt(buf: WritableByteBuffer, v: Int?) = writeOpt(buf, v) { buf.writeInt(it) }
    private fun readOptInt(r: ReadableByteBuffer): Int? = readOpt(r) { r.nextInt() }

    private fun <E : Enum<E>> writeOptEnum(buf: WritableByteBuffer, v: E?) =
        buf.writeInt(v?.ordinal ?: -1)

    private fun <E : Enum<E>> readOptEnum(r: ReadableByteBuffer, entries: List<E>): E? {
        val ord = r.nextInt()
        return if (ord == -1) null else enumByOrd(entries, ord)
    }

    private fun <E : Enum<E>> writeOptEnumList(buf: WritableByteBuffer, list: List<E>?) =
        writeOpt(buf, list) { items ->
            buf.writeInt(items.size)
            for (item in items) buf.writeInt(item.ordinal)
        }

    private fun <E : Enum<E>> readOptEnumList(r: ReadableByteBuffer, entries: List<E>): List<E>? =
        readOpt(r) {
            val c = readBoundedCount(r)
            val out = ArrayList<E>(c)
            for (i in 0 until c) out.add(enumByOrd(entries, r.nextInt()))
            out
        }

    private fun writeLengthList(buf: WritableByteBuffer, list: List<CssLength>) {
        buf.writeInt(list.size)
        for (l in list) writeLength(buf, l)
    }

    private fun readLengthList(r: ReadableByteBuffer): List<CssLength> {
        val c = readBoundedCount(r)
        val out = ArrayList<CssLength>(c)
        for (i in 0 until c) out.add(readLength(r))
        return out
    }

    private fun writeStringList(buf: WritableByteBuffer, pool: StringPoolBuilder, list: List<String>) {
        buf.writeInt(list.size)
        for (s in list) buf.writeInt(pool.intern(s))
    }

    private fun readStringList(r: ReadableByteBuffer, pool: List<String>): List<String> {
        val c = readBoundedCount(r)
        if (c == 0) return emptyList()
        val out = ArrayList<String>(c)
        for (i in 0 until c) out.add(readStringNonNull(r, pool))
        return out
    }

    private fun writeStringMap(buf: WritableByteBuffer, pool: StringPoolBuilder, map: Map<String, String>) {
        buf.writeInt(map.size)
        for ((k, v) in map) {
            buf.writeInt(pool.intern(k))
            buf.writeInt(pool.intern(v))
        }
    }

    private fun readStringMap(r: ReadableByteBuffer, pool: List<String>): Map<String, String> {
        val c = readBoundedCount(r)
        if (c == 0) return emptyMap()
        val out = LinkedHashMap<String, String>(c)
        for (i in 0 until c) {
            out[readStringNonNull(r, pool)] = readStringNonNull(r, pool)
        }
        return out
    }

    private fun readStringOrNull(r: ReadableByteBuffer, pool: List<String>): String? {
        val idx = r.nextInt()
        if (idx == -1) return null
        if (idx < 0 || idx >= pool.size) throw IllegalStateException("String pool index out of bounds: $idx")
        return pool[idx]
    }

    private fun readStringNonNull(r: ReadableByteBuffer, pool: List<String>): String {
        val idx = r.nextInt()
        if (idx < 0 || idx >= pool.size) throw IllegalStateException("String pool index out of bounds: $idx")
        return pool[idx]
    }

    private fun readBoundedCount(r: ReadableByteBuffer): Int {
        val c = r.nextInt()
        if (c < 0 || c > 1_000_000) throw IllegalStateException("Invalid binary count: $c")
        return c
    }

    private fun <E : Enum<E>> enumByOrd(entries: List<E>, ord: Int): E {
        return entries.getOrNull(ord) ?: throw IllegalStateException("Invalid enum ordinal: $ord")
    }
}
