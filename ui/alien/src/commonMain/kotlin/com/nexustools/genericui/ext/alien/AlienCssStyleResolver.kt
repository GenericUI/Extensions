package com.nexustools.genericui.ext.alien

import com.nexustools.genericui.enums.bootstrap.*
import com.nexustools.genericui.enums.css.*
import com.nexustools.genericui.enums.ui.ObjectFit
import com.nexustools.genericui.ext.imageprocessing.context2d.ImageBufferCompositeOperation
import com.nexustools.genericui.geometry.EdgeInsets
import com.nexustools.genericui.style.color.RgbaColor
import com.nexustools.genericui.style.css.*
import com.nexustools.genericui.style.theme.ThemeConfig
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Resolves the exact browser-identical Bootstrap 5.3 + CSS visual style ([AlienResolvedVisualStyle]) for an
 * [AlienWidgetNode], combining:
 * 1. Inherited CSS custom variables (`--bs-*` and custom `--*` variables) and inherited CSS properties
 *    (`color`, `font-family`, `font-size`, `font-weight`, `font-style`, `line-height`, `letter-spacing`,
 *    `text-align`, `text-transform`, `text-shadow`, `white-space`, `word-break`, `cursor`, `user-select`, `visibility`),
 * 2. Browser Bootstrap 5.3 component defaults (`btn`, `form-control`, `form-select`, `form-check`,
 *    `card`, `alert`, `badge`, `progress`, `nav-tabs`, `navbar`, `table`, `modal`, `popover`),
 * 3. Strongly-typed Bootstrap 5 Enums (`BootstrapStyleSnapshot`), and
 * 4. Custom CSS/SASS `ComputedStyle` rules, inline `ComponentStyle` (`!important` aware), and
 *    `:hover`, `:focus`, `:active`, `:disabled`, and `:checked` pseudo-class states.
 */
object AlienCssStyleResolver {

    private val CSS_URL_REGEX = Regex("url\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)", RegexOption.IGNORE_CASE)
    private val INLINE_PHRASING_TAGS = setOf(
        "span", "a", "strong", "b", "em", "i", "code", "small", "mark", "label",
        "u", "s", "del", "ins", "abbr", "cite", "q", "sub", "sup", "time",
        "kbd", "samp", "var", "bdi", "bdo", "wbr", "br"
    )

    fun resolve(node: AlienWidgetNode): AlienResolvedVisualStyle {
        val snapshot = node.styleSnapshot
        val customClasses = snapshot.customClasses
        val darkTheme = isDarkTheme(node)
        val activeSession = resolveActiveSession(node)
        val viewportWidthPx = activeSession?.viewportWidth ?: 1280
        val viewportHeightPx = activeSession?.viewportHeight ?: 800
        val useBootstrapSheet = activeSession == null || activeSession.hasBootstrapStyleSheet
        val insertAppIdx = activeSession?.insertApplicationStyleSheets ?: 1
        val strictW3cOnly = insertAppIdx < 0 && !useBootstrapSheet
        val cssVars = collectCssVariables(node, darkTheme, useBootstrapSheet)

        val prefix = node.componentClassPrefix.lowercase()
        val isButton = !strictW3cOnly && (prefix == "btn" || "btn" in customClasses)
        val isAlert = !strictW3cOnly && (prefix == "alert" || "alert" in customClasses)
        val isBadge = !strictW3cOnly && (prefix == "badge" || "badge" in customClasses)
        val isCard = !strictW3cOnly && (prefix == "card" || "card" in customClasses)
        val isFormControl = !strictW3cOnly && (prefix == "form-control" || "form-control" in customClasses ||
            prefix == "form-select" || "form-select" in customClasses)
        val isNavbar = !strictW3cOnly && (prefix == "navbar" || "navbar" in customClasses)

        val isDisabledClass = !node.enabled || (!strictW3cOnly && "disabled" in customClasses)
        val lowerTag = node.tagName.trim().lowercase()

        // Do NOT force BootstrapType.PRIMARY on `.btn` when `snapshot.type` is null or BootstrapType.NONE
        val semanticType = if (strictW3cOnly) null else snapshot.type?.takeIf { it.isSemantic }
        val effectiveType = semanticType ?: when {
            strictW3cOnly -> null
            isAlert -> BootstrapType.PRIMARY
            isBadge -> BootstrapType.SECONDARY
            else -> null
        }

        // Resolve inherited properties from ancestor chain
        val inherited = resolveInheritedProperties(node, cssVars, darkTheme, strictW3cOnly, viewportWidthPx, viewportHeightPx)

        // 1. Precompiled Bootstrap 5.3 Stylesheet (`AlienPrecompiledBootstrapStyleSheet` from `bootstrap.scss`)
        val bootstrapStateComputed: ComputedStyle? = if (useBootstrapSheet) {
            AlienPrecompiledBootstrapStyleSheet
                .resolveForNode(node, darkTheme, viewportWidthPx, viewportHeightPx)
                .resolveForState(
                    hovered = node.hoveredState && !isDisabledClass,
                    focused = node.focusedState && !isDisabledClass,
                    active = node.activePressedState && !isDisabledClass,
                    enabled = !isDisabledClass,
                    checked = node.checkedState
                )
        } else {
            null
        }

        val bsBorderWidthLen = bootstrapStateComputed?.borderTopWidth ?: bootstrapStateComputed?.borderWidth?.top
        val bsCornerRadii = bootstrapStateComputed?.borderRadius
        val bsRadiusPct = bsCornerRadii?.takeIf { it.isUniform && it.topLeft.unit == CssUnit.PERCENT }?.topLeft?.value
        val bsRadiusPx = bsCornerRadii?.topLeft?.takeIf { it.unit != CssUnit.PERCENT }
            ?.let {
                resolveCssLengthPx(
                    it,
                    AlienBootstrapThemeTokens.BASE_FONT_SIZE_PX,
                    null,
                    viewportWidthPx,
                    viewportHeightPx,
                    inherited.rootFontSizePx
                )
            }

        var bgColor: RgbaColor = bootstrapStateComputed?.backgroundColor ?: RgbaColor.TRANSPARENT
        var textColor: RgbaColor = bootstrapStateComputed?.textColor ?: inherited.textColor
        var accentColor: RgbaColor = if (strictW3cOnly) {
            AlienBootstrapThemeTokens.PRIMARY
        } else {
            effectiveType?.let { resolveTypeColor(it, cssVars) }
                ?: resolveCssVarColor("--bs-primary", cssVars)
                ?: AlienBootstrapThemeTokens.PRIMARY
        }
        var borderColor: RgbaColor = bootstrapStateComputed?.borderColor ?: RgbaColor.TRANSPARENT
        var borderWidthPx = resolveCssLengthPx(
            bsBorderWidthLen,
            AlienBootstrapThemeTokens.BASE_FONT_SIZE_PX,
            null,
            viewportWidthPx,
            viewportHeightPx,
            inherited.rootFontSizePx
        ) ?: 0f
        var borderRadiusPx = bsRadiusPx ?: when {
            !useBootstrapSheet -> 0f
            isBadge && ("rounded-pill" in customClasses || snapshot.borderRadius == BorderRadiusStyle.PILL) -> 9999f
            isBadge -> 4f
            isButton || isFormControl || isCard || isAlert ->
                if (snapshot.size == BootstrapSize.SMALL) AlienBootstrapThemeTokens.SMALL_BORDER_RADIUS_PX
                else if (snapshot.size == BootstrapSize.LARGE) AlienBootstrapThemeTokens.LARGE_BORDER_RADIUS_PX
                else AlienBootstrapThemeTokens.DEFAULT_BORDER_RADIUS_PX
            else -> 0f
        }
        var borderRadiusPercent: Float? = bsRadiusPct

        if (useBootstrapSheet) {
            if (isButton && effectiveType != null) {
                borderWidthPx = 1f
                if (snapshot.outline) {
                    val baseTypeColor = resolveTypeColor(effectiveType, cssVars)
                    if (node.activePressedState && node.enabled) {
                        bgColor = AlienBootstrapThemeTokens.activeColorForType(effectiveType)
                        borderColor = bgColor
                        textColor = ThemeConfig.autoContrastForeground(bgColor, darkBackdrop = darkTheme)
                    } else if (node.hoveredState && node.enabled) {
                        bgColor = baseTypeColor
                        borderColor = baseTypeColor
                        textColor = ThemeConfig.autoContrastForeground(bgColor, darkBackdrop = darkTheme)
                    } else {
                        bgColor = RgbaColor.TRANSPARENT
                        borderColor = baseTypeColor
                        textColor = baseTypeColor
                    }
                } else {
                    val baseTypeColor = resolveTypeColor(effectiveType, cssVars)
                    bgColor = when {
                        node.activePressedState && node.enabled -> AlienBootstrapThemeTokens.activeColorForType(effectiveType)
                        node.hoveredState && node.enabled -> AlienBootstrapThemeTokens.hoverColorForType(effectiveType)
                        else -> baseTypeColor
                    }
                    borderColor = bgColor
                    textColor = if (effectiveType == BootstrapType.LINK) {
                        AlienBootstrapThemeTokens.foregroundColorForType(BootstrapType.LINK)
                    } else {
                        ThemeConfig.autoContrastForeground(bgColor, darkBackdrop = darkTheme)
                    }
                }
            } else if (isAlert && effectiveType != null && (bootstrapStateComputed?.backgroundColor == null || (darkTheme && bootstrapStateComputed.backgroundColor == AlienBootstrapThemeTokens.BODY_BG_LIGHT))) {
                val base = resolveTypeColor(effectiveType, cssVars)
                bgColor = base.blendOverSurface(
                    if (darkTheme) AlienBootstrapThemeTokens.BODY_BG_DARK else AlienBootstrapThemeTokens.BODY_BG_LIGHT,
                    0.18f
                )
                borderColor = base.withAlpha(0.4f)
                borderWidthPx = 1f
                textColor = if (darkTheme) AlienBootstrapThemeTokens.BODY_COLOR_DARK else base.adjustBrightness(-65)
            } else if (isBadge && effectiveType != null) {
                bgColor = resolveTypeColor(effectiveType, cssVars)
                textColor = ThemeConfig.autoContrastForeground(bgColor, darkBackdrop = darkTheme)
            } else if (isCard && (bootstrapStateComputed?.backgroundColor == null || (darkTheme && bootstrapStateComputed.backgroundColor == AlienBootstrapThemeTokens.BODY_BG_LIGHT))) {
                bgColor = if (darkTheme) AlienBootstrapThemeTokens.TERTIARY_BG_DARK else AlienBootstrapThemeTokens.BODY_BG_LIGHT
                borderColor = if (darkTheme) AlienBootstrapThemeTokens.BORDER_COLOR_DARK else AlienBootstrapThemeTokens.BORDER_COLOR_LIGHT
                borderWidthPx = 1f
            } else if (isFormControl && (bootstrapStateComputed?.backgroundColor == null || (darkTheme && bootstrapStateComputed.backgroundColor == AlienBootstrapThemeTokens.BODY_BG_LIGHT))) {
                bgColor = if (darkTheme) AlienBootstrapThemeTokens.BODY_BG_DARK else AlienBootstrapThemeTokens.BODY_BG_LIGHT
                borderColor = if (node.focusedState) {
                    AlienBootstrapThemeTokens.PRIMARY.adjustBrightness(45)
                } else {
                    if (darkTheme) AlienBootstrapThemeTokens.BORDER_COLOR_DARK else AlienBootstrapThemeTokens.BORDER_COLOR_LIGHT
                }
                borderWidthPx = 1f
            } else if (isNavbar && (bootstrapStateComputed?.backgroundColor == null || (darkTheme && bootstrapStateComputed.backgroundColor == AlienBootstrapThemeTokens.TERTIARY_BG_LIGHT))) {
                bgColor = if (darkTheme) AlienBootstrapThemeTokens.TERTIARY_BG_DARK else AlienBootstrapThemeTokens.TERTIARY_BG_LIGHT
                borderColor = if (darkTheme) AlienBootstrapThemeTokens.BORDER_COLOR_DARK else AlienBootstrapThemeTokens.BORDER_COLOR_LIGHT
                borderWidthPx = 1f
            }
        }

        // 2. Utility Enums (`bg-*`, `text-*`, `border-*`, `border-0`..`border-5`, `rounded-*`, `shadow-*`, `opacity-*`, `fs-*`, `lh-*`)
        if (!strictW3cOnly) {
            snapshot.backgroundType?.takeIf { it.isSemantic }?.let { bgColor = resolveTypeColor(it, cssVars) }
            snapshot.textColorType?.takeIf { it.isSemantic }?.let { textColor = resolveTypeColor(it, cssVars) }
            val semanticBorderType = snapshot.borderType?.takeIf { it.isSemantic }
            if ("border" in customClasses || semanticBorderType != null || snapshot.borderWidth != null) {
                if (borderWidthPx <= 0f) borderWidthPx = 1f
                borderColor = semanticBorderType?.let { resolveTypeColor(it, cssVars) }
                    ?: resolveCssVarColor("--bs-border-color", cssVars)
                    ?: if (darkTheme) AlienBootstrapThemeTokens.BORDER_COLOR_DARK else AlienBootstrapThemeTokens.BORDER_COLOR_LIGHT
            }
            snapshot.borderWidth?.let { borderWidthPx = it.widthPx.toFloat() }
            snapshot.borderRadius?.let { br ->
                borderRadiusPx = br.radiusPx.toFloat()
                if (br == BorderRadiusStyle.CIRCLE) {
                    borderRadiusPercent = 50f
                }
            }
        }

        // 3. Ordered Stylesheet Cascade (`insertApplicationStyleSheets`) + Inline ComponentStyle (`!important` aware)
        val alienSheets: List<PrecompiledStyleSheet> =
            activeSession?.styleSheets ?: listOf(AlienPrecompiledBootstrapStyleSheet)
        val appStateComputed: ComputedStyle? = if (insertAppIdx >= 0) {
            node.computedStyle?.resolveForState(
                hovered = node.hoveredState && !isDisabledClass,
                focused = node.focusedState && !isDisabledClass,
                active = node.activePressedState && !isDisabledClass,
                enabled = !isDisabledClass,
                checked = node.checkedState
            )
        } else {
            null
        }

        fun resolveAlienSheet(sheet: PrecompiledStyleSheet): ComputedStyle? {
            if (sheet === AlienPrecompiledBootstrapStyleSheet ||
                sheet.name.equals(AlienPrecompiledBootstrapStyleSheet.name, ignoreCase = true)
            ) {
                val baseBs = bootstrapStateComputed ?: return null
                val radiusPct = borderRadiusPercent
                return baseBs.copy(
                    backgroundColor = if (bgColor != RgbaColor.TRANSPARENT) bgColor else baseBs.backgroundColor,
                    textColor = baseBs.textColor,
                    borderColor = if (borderColor != RgbaColor.TRANSPARENT) borderColor else baseBs.borderColor,
                    borderWidth = if (borderWidthPx > 0f) CssEdgeLengths.px(borderWidthPx) else baseBs.borderWidth,
                    borderRadius = when {
                        radiusPct != null -> CssCornerRadii.percent(radiusPct)
                        borderRadiusPx > 0f -> CssCornerRadii.px(borderRadiusPx)
                        else -> baseBs.borderRadius
                    }
                )
            }
            return node
                .resolveCachedStyleSheet(sheet.styleSheet, darkTheme, viewportWidthPx, viewportHeightPx)
                .resolveForState(
                    hovered = node.hoveredState && !isDisabledClass,
                    focused = node.focusedState && !isDisabledClass,
                    active = node.activePressedState && !isDisabledClass,
                    enabled = !isDisabledClass,
                    checked = node.checkedState
                )
        }

        var rawStateComputed: ComputedStyle? = null
        fun mergeIntoCascade(next: ComputedStyle?) {
            if (next != null) {
                rawStateComputed = rawStateComputed?.mergeWith(next) ?: next
            }
        }

        if (insertAppIdx < 0) {
            for (sheet in alienSheets) {
                if (sheet !== AlienPrecompiledBootstrapStyleSheet) {
                    mergeIntoCascade(resolveAlienSheet(sheet))
                }
            }
        } else {
            val clampedIdx = insertAppIdx.coerceIn(0, alienSheets.size)
            for (i in 0 until clampedIdx) {
                val sheet = alienSheets[i]
                if (sheet !== AlienPrecompiledBootstrapStyleSheet) {
                    mergeIntoCascade(resolveAlienSheet(sheet))
                }
            }
            mergeIntoCascade(appStateComputed)
            for (i in clampedIdx until alienSheets.size) {
                mergeIntoCascade(resolveAlienSheet(alienSheets[i]))
            }
        }
        node.authorComputedStyle?.resolveForState(
            hovered = node.hoveredState && !isDisabledClass,
            focused = node.focusedState && !isDisabledClass,
            active = node.activePressedState && !isDisabledClass,
            enabled = !isDisabledClass,
            checked = node.checkedState
        )?.let { mergeIntoCascade(it) }
        val nodeStyle: ComponentStyle? = node.inlineComponentStyle
        val stateComputed: ComputedStyle? = when {
            nodeStyle != null -> nodeStyle.toComputedStyle(rawStateComputed)
            else -> rawStateComputed
        }

        fun nodeStyleWins(prop: CssProperty): Boolean {
            if (nodeStyle == null) return false
            val baseHasImp = rawStateComputed?.isImportant(prop) == true
            return !baseHasImp || nodeStyle.isImportant(prop)
        }

        // 4. Typography Resolution (before padding/margin so `em` units resolve against `fontSizePx`)
        val uaHeadingScaleEm = when (lowerTag) {
            "h1" -> 2.0f
            "h2" -> 1.5f
            "h3" -> 1.17f
            "h4" -> 1.0f
            "h5" -> 0.83f
            "h6" -> 0.67f
            "small" -> 0.833f
            else -> null
        }
        var fontSizePx = when {
            !strictW3cOnly && snapshot.fontSize != null -> snapshot.fontSize!!.sizePx
            !strictW3cOnly && snapshot.size != null -> AlienBootstrapThemeTokens.fontSizeForSize(snapshot.size)
            uaHeadingScaleEm != null -> inherited.fontSizePx * uaHeadingScaleEm
            else -> inherited.fontSizePx
        }
        stateComputed?.fontSize?.let { fsLen ->
            resolveCssLengthPx(fsLen, inherited.fontSizePx, inherited.fontSizePx, viewportWidthPx, viewportHeightPx, inherited.rootFontSizePx)
                ?.let { fontSizePx = it.coerceAtLeast(6f) }
        }
        if (nodeStyle?.fontSize != null && nodeStyleWins(CssProperty.FONT_SIZE)) {
            resolveCssLengthPx(nodeStyle.fontSize, inherited.fontSizePx, inherited.fontSizePx, viewportWidthPx, viewportHeightPx, inherited.rootFontSizePx)
                ?.let { fontSizePx = it.coerceAtLeast(6f) }
        }
        node.styledVisualOverride?.fontSizePx?.let { fontSizePx = it.coerceAtLeast(6f) }
        val effectiveRootFontSizePx = if (lowerTag == "html") fontSizePx else inherited.rootFontSizePx

        val isUaBold = lowerTag in setOf("h1", "h2", "h3", "h4", "h5", "h6", "strong", "b", "th")
        var fontWeight = (if (!strictW3cOnly) snapshot.fontWeight?.numericWeight else null)
            ?: stateComputed?.fontWeightNumeric
            ?: if ((!strictW3cOnly && isBadge) || isUaBold) 700 else inherited.fontWeight
        if (nodeStyle?.fontWeightNumeric != null && nodeStyleWins(CssProperty.FONT_WEIGHT)) {
            fontWeight = nodeStyle.fontWeightNumeric!!
        }
        node.styledVisualOverride?.fontWeightNumeric?.let { fontWeight = it }

        val isUaItalic = lowerTag == "em" || lowerTag == "i" || lowerTag == "cite" || lowerTag == "var"
        var italic = (!strictW3cOnly && "fst-italic" in customClasses) ||
            stateComputed?.fontStyle == CssFontStyle.ITALIC ||
            stateComputed?.fontStyle == CssFontStyle.OBLIQUE ||
            (stateComputed?.fontStyle == null && isUaItalic) ||
            inherited.italic
        if (nodeStyle?.fontStyle != null && nodeStyleWins(CssProperty.FONT_STYLE)) {
            italic = nodeStyle.fontStyle == CssFontStyle.ITALIC || nodeStyle.fontStyle == CssFontStyle.OBLIQUE
        }

        var lineHeightMultiplier: Float? = if (!strictW3cOnly && snapshot.lineHeight != null) {
            snapshot.lineHeight!!.multiplier
        } else {
            inherited.lineHeightMultiplier
        }
        var lineHeightPx: Float? = if (lineHeightMultiplier != null) {
            lineHeightMultiplier * fontSizePx
        } else {
            inherited.lineHeightPx
        }
        stateComputed?.lineHeight?.let { lh ->
            val resolved = resolveCssLineHeight(lh, fontSizePx, effectiveRootFontSizePx, viewportWidthPx, viewportHeightPx)
            lineHeightPx = resolved.px
            lineHeightMultiplier = resolved.multiplier
        }
        if (nodeStyle?.lineHeight != null && nodeStyleWins(CssProperty.LINE_HEIGHT)) {
            val resolved = resolveCssLineHeight(nodeStyle.lineHeight!!, fontSizePx, effectiveRootFontSizePx, viewportWidthPx, viewportHeightPx)
            lineHeightPx = resolved.px
            lineHeightMultiplier = resolved.multiplier
        }

        var letterSpacingPx: Float = inherited.letterSpacingPx
        stateComputed?.letterSpacing?.resolvePx(
            referencePx = fontSizePx,
            rootFontSizePx = effectiveRootFontSizePx,
            parentFontSizePx = fontSizePx
        )?.let { letterSpacingPx = it }
        if (nodeStyle?.letterSpacing != null && nodeStyleWins(CssProperty.LETTER_SPACING)) {
            nodeStyle.letterSpacing?.resolvePx(
                referencePx = fontSizePx,
                rootFontSizePx = effectiveRootFontSizePx,
                parentFontSizePx = fontSizePx
            )?.let { letterSpacingPx = it }
        }

        val computedTextAlign = stateComputed?.textAlign
        val textAlign = when {
            computedTextAlign != null -> when (computedTextAlign) {
                TextAlignment.START -> "left"
                TextAlignment.END -> "right"
                TextAlignment.CENTER -> "center"
                TextAlignment.JUSTIFY -> "justify"
            }
            !strictW3cOnly && snapshot.textAlignment == TextAlignment.CENTER -> "center"
            !strictW3cOnly && snapshot.textAlignment == TextAlignment.END -> "right"
            !strictW3cOnly && snapshot.textAlignment == TextAlignment.START -> "left"
            !strictW3cOnly && snapshot.textAlignment == TextAlignment.JUSTIFY -> "justify"
            !strictW3cOnly && (isButton || isBadge) -> "center"
            else -> inherited.textAlign
        }

        var textDecoration: CssTextDecoration = stateComputed?.textDecoration ?: CssTextDecoration.NONE
        if (nodeStyle?.textDecoration != null && nodeStyleWins(CssProperty.TEXT_DECORATION)) {
            textDecoration = nodeStyle.textDecoration!!
        }

        val effectiveTextTransform = if (nodeStyle?.textTransform != null && nodeStyleWins(CssProperty.TEXT_TRANSFORM)) {
            nodeStyle.textTransform
        } else {
            stateComputed?.textTransform ?: if (!strictW3cOnly) snapshot.textTransform else null
        }
        val textTransform = when (effectiveTextTransform) {
            TextTransform.LOWERCASE -> "lowercase"
            TextTransform.UPPERCASE -> "uppercase"
            TextTransform.CAPITALIZE -> "capitalize"
            TextTransform.NONE -> "none"
            null -> inherited.textTransform
        }

        val effectiveTextOverflow = if (nodeStyle?.textOverflow != null && nodeStyleWins(CssProperty.TEXT_OVERFLOW)) {
            nodeStyle.textOverflow
        } else {
            stateComputed?.textOverflow ?: if (!strictW3cOnly) snapshot.textOverflow else null
        }
        val textOverflow = if (effectiveTextOverflow == TextOverflow.ELLIPSIS) "ellipsis" else "clip"

        val whiteSpace = when {
            stateComputed?.whiteSpace != null -> stateComputed.whiteSpace!!.cssValue
            !strictW3cOnly && (snapshot.textOverflow == TextOverflow.NOWRAP || snapshot.textOverflow == TextOverflow.ELLIPSIS) -> "nowrap"
            !strictW3cOnly && snapshot.textOverflow == TextOverflow.WRAP -> "normal"
            else -> inherited.whiteSpace
        }

        var wordBreak: CssWordBreak = stateComputed?.wordBreak
            ?: if (!strictW3cOnly && "text-break" in customClasses) CssWordBreak.BREAK_WORD else inherited.wordBreak
        if (nodeStyle?.wordBreak != null && nodeStyleWins(CssProperty.WORD_BREAK)) {
            wordBreak = nodeStyle.wordBreak!!
        }

        var verticalAlign: CssVerticalAlign = stateComputed?.verticalAlign
            ?: CssVerticalAlign.BASELINE
        if (nodeStyle?.verticalAlign != null && nodeStyleWins(CssProperty.VERTICAL_ALIGN)) {
            verticalAlign = nodeStyle.verticalAlign!!
        }

        // 5. Padding & Margin Resolution (including directional Bootstrap SpacingScale & CSS shorthands)
        var resolvedPadding = node.padding
        if (resolvedPadding == EdgeInsets.ZERO && !strictW3cOnly) {
            val hasBootstrapPadding = snapshot.paddingAll != null ||
                snapshot.paddingX != null || snapshot.paddingY != null ||
                snapshot.paddingTop != null || snapshot.paddingBottom != null ||
                snapshot.paddingStart != null || snapshot.paddingEnd != null
            if (hasBootstrapPadding) {
                val allPx = snapshot.paddingAll?.toPixels() ?: 0
                val xPx = snapshot.paddingX?.toPixels() ?: allPx
                val yPx = snapshot.paddingY?.toPixels() ?: allPx
                resolvedPadding = EdgeInsets(
                    top = snapshot.paddingTop?.toPixels() ?: yPx,
                    right = snapshot.paddingEnd?.toPixels() ?: xPx,
                    bottom = snapshot.paddingBottom?.toPixels() ?: yPx,
                    left = snapshot.paddingStart?.toPixels() ?: xPx
                )
            } else {
                if (isButton) {
                    resolvedPadding = AlienBootstrapThemeTokens.buttonPaddingForSize(snapshot.size)
                } else if (isAlert || isCard) {
                    resolvedPadding = EdgeInsets.all(16)
                } else if (isBadge) {
                    resolvedPadding = EdgeInsets(top = 4, right = 7, bottom = 4, left = 7)
                } else if (isFormControl) {
                    resolvedPadding = EdgeInsets(top = 6, right = 12, bottom = 6, left = 12)
                } else if (!useBootstrapSheet && (lowerTag == "ul" || lowerTag == "ol")) {
                    resolvedPadding = EdgeInsets(top = 0, right = 0, bottom = 0, left = 32)
                } else if (!useBootstrapSheet && (lowerTag == "td" || lowerTag == "th")) {
                    resolvedPadding = EdgeInsets.all(4)
                }
            }
        }

        var resolvedMargin = node.margin
        var marginLeftAuto = !strictW3cOnly && (
            "mx-auto" in customClasses || "ms-auto" in customClasses ||
                snapshot.marginAll == SpacingScale.AUTO ||
                snapshot.marginX == SpacingScale.AUTO ||
                snapshot.marginStart == SpacingScale.AUTO
            )
        var marginRightAuto = !strictW3cOnly && (
            "mx-auto" in customClasses || "me-auto" in customClasses ||
                snapshot.marginAll == SpacingScale.AUTO ||
                snapshot.marginX == SpacingScale.AUTO ||
                snapshot.marginEnd == SpacingScale.AUTO
            )
        var marginTopAuto = !strictW3cOnly && (
            "my-auto" in customClasses || "mt-auto" in customClasses ||
                snapshot.marginAll == SpacingScale.AUTO ||
                snapshot.marginY == SpacingScale.AUTO ||
                snapshot.marginTop == SpacingScale.AUTO
            )
        var marginBottomAuto = !strictW3cOnly && (
            "my-auto" in customClasses || "mb-auto" in customClasses ||
                snapshot.marginAll == SpacingScale.AUTO ||
                snapshot.marginY == SpacingScale.AUTO ||
                snapshot.marginBottom == SpacingScale.AUTO
            )

        if (resolvedMargin == EdgeInsets.ZERO && !strictW3cOnly) {
            val allPx = snapshot.marginAll?.toPixels() ?: 0
            val xPx = snapshot.marginX?.toPixels() ?: allPx
            val yPx = snapshot.marginY?.toPixels() ?: allPx
            resolvedMargin = EdgeInsets(
                top = snapshot.marginTop?.toPixels() ?: yPx,
                right = snapshot.marginEnd?.toPixels() ?: xPx,
                bottom = snapshot.marginBottom?.toPixels() ?: yPx,
                left = snapshot.marginStart?.toPixels() ?: xPx
            )
        }

        var padTopPct: Float? = null
        var padRightPct: Float? = null
        var padBottomPct: Float? = null
        var padLeftPct: Float? = null
        var padTopCalc: CssLength? = null
        var padRightCalc: CssLength? = null
        var padBottomCalc: CssLength? = null
        var padLeftCalc: CssLength? = null
        var marTopPct: Float? = null
        var marRightPct: Float? = null
        var marBottomPct: Float? = null
        var marLeftPct: Float? = null
        var marTopCalc: CssLength? = null
        var marRightCalc: CssLength? = null
        var marBottomCalc: CssLength? = null
        var marLeftCalc: CssLength? = null

        if (stateComputed != null) {
            stateComputed.padding?.let { padEdges ->
                padTopPct = if (padEdges.top.unit == CssUnit.PERCENT) padEdges.top.value else null
                padRightPct = if (padEdges.right.unit == CssUnit.PERCENT) padEdges.right.value else null
                padBottomPct = if (padEdges.bottom.unit == CssUnit.PERCENT) padEdges.bottom.value else null
                padLeftPct = if (padEdges.left.unit == CssUnit.PERCENT) padEdges.left.value else null
                padTopCalc = padEdges.top.takeIf { it.calc != null && it.dependsOnPercent() }
                padRightCalc = padEdges.right.takeIf { it.calc != null && it.dependsOnPercent() }
                padBottomCalc = padEdges.bottom.takeIf { it.calc != null && it.dependsOnPercent() }
                padLeftCalc = padEdges.left.takeIf { it.calc != null && it.dependsOnPercent() }
                resolvedPadding = EdgeInsets(
                    top = if (padTopPct != null || padTopCalc != null) 0 else (padEdges.top.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedPadding.top),
                    right = if (padRightPct != null || padRightCalc != null) 0 else (padEdges.right.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedPadding.right),
                    bottom = if (padBottomPct != null || padBottomCalc != null) 0 else (padEdges.bottom.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedPadding.bottom),
                    left = if (padLeftPct != null || padLeftCalc != null) 0 else (padEdges.left.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedPadding.left)
                )
            }
            stateComputed.paddingTop?.let { pt ->
                padTopPct = if (pt.unit == CssUnit.PERCENT) pt.value else null
                padTopCalc = pt.takeIf { it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.paddingRight?.let { pr ->
                padRightPct = if (pr.unit == CssUnit.PERCENT) pr.value else null
                padRightCalc = pr.takeIf { it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.paddingBottom?.let { pb ->
                padBottomPct = if (pb.unit == CssUnit.PERCENT) pb.value else null
                padBottomCalc = pb.takeIf { it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.paddingLeft?.let { pl ->
                padLeftPct = if (pl.unit == CssUnit.PERCENT) pl.value else null
                padLeftCalc = pl.takeIf { it.calc != null && it.dependsOnPercent() }
            }
            val padTop = stateComputed.paddingTop?.takeIf { it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val padRight = stateComputed.paddingRight?.takeIf { it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val padBottom = stateComputed.paddingBottom?.takeIf { it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val padLeft = stateComputed.paddingLeft?.takeIf { it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            if (padTop != null || padRight != null || padBottom != null || padLeft != null) {
                resolvedPadding = EdgeInsets(
                    top = padTop ?: resolvedPadding.top,
                    right = padRight ?: resolvedPadding.right,
                    bottom = padBottom ?: resolvedPadding.bottom,
                    left = padLeft ?: resolvedPadding.left
                )
            }

            stateComputed.margin?.let { marEdges ->
                if (marEdges.left.isAuto) marginLeftAuto = true
                if (marEdges.right.isAuto) marginRightAuto = true
                if (marEdges.top.isAuto) marginTopAuto = true
                if (marEdges.bottom.isAuto) marginBottomAuto = true
                marTopPct = if (!marEdges.top.isAuto && marEdges.top.unit == CssUnit.PERCENT) marEdges.top.value else null
                marRightPct = if (!marEdges.right.isAuto && marEdges.right.unit == CssUnit.PERCENT) marEdges.right.value else null
                marBottomPct = if (!marEdges.bottom.isAuto && marEdges.bottom.unit == CssUnit.PERCENT) marEdges.bottom.value else null
                marLeftPct = if (!marEdges.left.isAuto && marEdges.left.unit == CssUnit.PERCENT) marEdges.left.value else null
                marTopCalc = marEdges.top.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
                marRightCalc = marEdges.right.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
                marBottomCalc = marEdges.bottom.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
                marLeftCalc = marEdges.left.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
                resolvedMargin = EdgeInsets(
                    top = if (marEdges.top.isAuto || marTopPct != null || marTopCalc != null) 0 else (marEdges.top.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedMargin.top),
                    right = if (marEdges.right.isAuto || marRightPct != null || marRightCalc != null) 0 else (marEdges.right.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedMargin.right),
                    bottom = if (marEdges.bottom.isAuto || marBottomPct != null || marBottomCalc != null) 0 else (marEdges.bottom.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedMargin.bottom),
                    left = if (marEdges.left.isAuto || marLeftPct != null || marLeftCalc != null) 0 else (marEdges.left.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt() ?: resolvedMargin.left)
                )
            }
            stateComputed.marginTop?.let { mt ->
                marTopPct = if (!mt.isAuto && mt.unit == CssUnit.PERCENT) mt.value else null
                marTopCalc = mt.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.marginRight?.let { mr ->
                marRightPct = if (!mr.isAuto && mr.unit == CssUnit.PERCENT) mr.value else null
                marRightCalc = mr.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.marginBottom?.let { mb ->
                marBottomPct = if (!mb.isAuto && mb.unit == CssUnit.PERCENT) mb.value else null
                marBottomCalc = mb.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
            }
            stateComputed.marginLeft?.let { ml ->
                marLeftPct = if (!ml.isAuto && ml.unit == CssUnit.PERCENT) ml.value else null
                marLeftCalc = ml.takeIf { !it.isAuto && it.calc != null && it.dependsOnPercent() }
            }
            val marTop = stateComputed.marginTop?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val marRight = stateComputed.marginRight?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val marBottom = stateComputed.marginBottom?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            val marLeft = stateComputed.marginLeft?.takeIf { !it.isAuto && it.unit != CssUnit.PERCENT && !(it.calc != null && it.dependsOnPercent()) }?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.roundToInt()
            if (stateComputed.marginLeft?.isAuto == true) marginLeftAuto = true
            if (stateComputed.marginRight?.isAuto == true) marginRightAuto = true
            if (stateComputed.marginTop?.isAuto == true) marginTopAuto = true
            if (stateComputed.marginBottom?.isAuto == true) marginBottomAuto = true
            if (marTop != null || marRight != null || marBottom != null || marLeft != null) {
                resolvedMargin = EdgeInsets(
                    top = marTop ?: resolvedMargin.top,
                    right = marRight ?: resolvedMargin.right,
                    bottom = marBottom ?: resolvedMargin.bottom,
                    left = marLeft ?: resolvedMargin.left
                )
            }
        }

        node.attributes["data-tree-indent-px"]?.toIntOrNull()?.takeIf { it > resolvedPadding.left }?.let { indent ->
            resolvedPadding = resolvedPadding.copy(left = indent)
        }

        var boxShadowCss: String? = if (strictW3cOnly) {
            null
        } else {
            when (snapshot.shadow) {
                ShadowElevation.NONE -> null
                ShadowElevation.SMALL -> "0 2px 4px rgba(0, 0, 0, 0.08)"
                ShadowElevation.DEFAULT -> "0 8px 16px rgba(0, 0, 0, 0.15)"
                ShadowElevation.LARGE -> "0 16px 48px rgba(0, 0, 0, 0.18)"
                else -> null
            }
        }

        // 6. Custom ComputedStyle + Inline ComponentStyle + StyledVisualSpec override
        val visualSpec = node.styledVisualOverride
        val backgroundGradient = visualSpec?.backgroundGradient ?: node.backgroundGradient ?: stateComputed?.backgroundImage?.gradient
        stateComputed?.backgroundColor?.let { bgColor = it }
        visualSpec?.backgroundColor?.let { bgColor = it }
        stateComputed?.textColor?.let { textColor = it }
        visualSpec?.textColor?.let { textColor = it }
        stateComputed?.accentColor?.let { accentColor = it }
        stateComputed?.borderColor?.let { borderColor = it }
        visualSpec?.borderColor?.let { borderColor = it }
        resolveCssLengthPx(
            stateComputed?.borderTopWidth ?: stateComputed?.borderWidth?.top,
            fontSizePx,
            null,
            viewportWidthPx,
            viewportHeightPx,
            effectiveRootFontSizePx
        )?.let { borderWidthPx = it }
        visualSpec?.borderWidthPx?.let { borderWidthPx = it }

        var cornerRadii: CssCornerRadii? = stateComputed?.borderRadius
        if (nodeStyle?.borderRadius != null && nodeStyleWins(CssProperty.BORDER_RADIUS)) {
            cornerRadii = nodeStyle.borderRadius
        }
        cornerRadii?.let { cr ->
            if (cr.isUniform && cr.topLeft.unit == CssUnit.PERCENT) {
                borderRadiusPercent = cr.topLeft.value
            } else if (cr.topLeft.unit != CssUnit.PERCENT) {
                resolveCssLengthPx(cr.topLeft, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx)?.let {
                    borderRadiusPx = it
                }
            }
        }
        visualSpec?.borderRadiusPx?.let { borderRadiusPx = it }
        visualSpec?.padding?.let {
            resolvedPadding = it
            padTopPct = null
            padRightPct = null
            padBottomPct = null
            padLeftPct = null
        }

        var boxShadowList: CssShadowList? = stateComputed?.boxShadow ?: boxShadowCss?.let { CssShadowList.parse(it) }
        if (nodeStyle?.boxShadow != null && nodeStyleWins(CssProperty.BOX_SHADOW)) {
            boxShadowList = nodeStyle.boxShadow
        }
        if (boxShadowList?.isNone == true) {
            boxShadowCss = null
            boxShadowList = null
        }

        var backgroundImage: CssBackgroundImage? = stateComputed?.backgroundImage
        if (nodeStyle?.backgroundImage != null && nodeStyleWins(CssProperty.BACKGROUND_IMAGE)) {
            backgroundImage = nodeStyle.backgroundImage
        }
        val backgroundImageUrl = backgroundImage?.takeIf { !it.isNone }?.urlOrPath
        val backgroundRepeat = (stateComputed?.backgroundRepeat ?: CssBackgroundRepeat.REPEAT).cssValue
        val backgroundPosition = formatBackgroundPosition(stateComputed?.backgroundPosition)
        val backgroundSize = formatBackgroundSize(stateComputed?.backgroundSize)
        val backgroundClip = (if (nodeStyle?.backgroundClip != null && nodeStyleWins(CssProperty.BACKGROUND_CLIP)) {
            nodeStyle.backgroundClip
        } else {
            stateComputed?.backgroundClip
        }) ?: CssBackgroundClip.BORDER_BOX
        val backgroundOrigin = (if (nodeStyle?.backgroundOrigin != null && nodeStyleWins(CssProperty.BACKGROUND_ORIGIN)) {
            nodeStyle.backgroundOrigin
        } else {
            stateComputed?.backgroundOrigin
        }) ?: CssBackgroundOrigin.PADDING_BOX
        val backgroundAttachment = (if (nodeStyle?.backgroundAttachment != null && nodeStyleWins(CssProperty.BACKGROUND_ATTACHMENT)) {
            nodeStyle.backgroundAttachment
        } else {
            stateComputed?.backgroundAttachment
        }) ?: CssBackgroundAttachment.SCROLL

        // Resolve opacity without squaring when `node.opacity` was synced from `computedStyle` or `inlineComponentStyle`
        val hasComputedOpacity = stateComputed != null && (stateComputed.hasProperty(CssProperty.OPACITY) || stateComputed.opacity != 1.0f)
        if (visualSpec?.boxShadowColor != null && (visualSpec.boxShadowBlurPx ?: 0f) > 0f) {
            val shadowCssOverride = "0 2px ${visualSpec.boxShadowBlurPx}px ${visualSpec.boxShadowColor!!.toCssRgbaString()}"
            boxShadowCss = shadowCssOverride
            boxShadowList = CssShadowList.parse(shadowCssOverride)
        }
        val baseNodeOpacity = when {
            visualSpec?.opacity != null ->
                visualSpec.opacity!!
            hasComputedOpacity && (node.opacity == 1.0f || abs(node.opacity - stateComputed!!.opacity) < 1e-4f) ->
                stateComputed!!.opacity
            hasComputedOpacity ->
                node.opacity * stateComputed!!.opacity
            !strictW3cOnly && snapshot.opacity != null ->
                node.opacity * snapshot.opacity!!.alpha
            else ->
                node.opacity
        }
        val effectiveOpacity = (baseNodeOpacity *
            (if (!isDisabledClass || strictW3cOnly || stateComputed?.backgroundColor != null || visualSpec?.opacity != null) 1f else 0.65f))
            .coerceIn(0f, 1f)

        val focusRingSpread = if (node.focusedState && !isDisabledClass) {
            visualSpec?.focusRingWidthPx ?: if (!strictW3cOnly && (isButton || isFormControl || node.focusRingEnabled)) 4f else 0f
        } else {
            0f
        }
        val focusRingColor = if (focusRingSpread > 0f) {
            visualSpec?.focusRingColor ?: AlienBootstrapThemeTokens.focusRingColorForType(effectiveType)
        } else {
            null
        }

        val visible = when {
            !node.visible -> false
            nodeStyle?.visibility != null && nodeStyleWins(CssProperty.VISIBILITY) ->
                nodeStyle.visibility != CssVisibility.HIDDEN && nodeStyle.visibility != CssVisibility.COLLAPSE
            stateComputed?.visibility != null ->
                stateComputed.visibility != CssVisibility.HIDDEN && stateComputed.visibility != CssVisibility.COLLAPSE
            !strictW3cOnly && (snapshot.visibility == BootstrapVisibility.INVISIBLE || "invisible" in customClasses) -> false
            !strictW3cOnly && (snapshot.visibility == BootstrapVisibility.VISIBLE || "visible" in customClasses) -> true
            else -> inherited.visible
        }

        val allNodeClasses = if (strictW3cOnly) {
            customClasses
        } else {
            LinkedHashSet<String>().apply {
                addAll(com.nexustools.genericui.style.mapper.BootstrapClassMapper.toEnumClassSet(snapshot))
                addAll(customClasses)
            }
        }
        val responsiveDisplay = if (strictW3cOnly) null else resolveResponsiveBootstrapDisplay(allNodeClasses, viewportWidthPx)
        val computedDisplay = stateComputed?.display?.cssValue
        val computedDisplayImportant = stateComputed?.isImportant(CssProperty.DISPLAY) == true

        val display = when {
            !node.visible || (!strictW3cOnly && "hidden" in customClasses) -> "none"
            responsiveDisplay != null -> responsiveDisplay
            nodeStyle?.display != null && nodeStyleWins(CssProperty.DISPLAY) ->
                nodeStyle.display!!.cssValue
            computedDisplayImportant && !computedDisplay.isNullOrBlank() -> computedDisplay
            !computedDisplay.isNullOrBlank() -> computedDisplay
            !strictW3cOnly && snapshot.display == DisplayMode.NONE -> "none"
            !strictW3cOnly && snapshot.display == DisplayMode.FLEX -> "flex"
            !strictW3cOnly && snapshot.display == DisplayMode.INLINE_FLEX -> "inline-flex"
            !strictW3cOnly && snapshot.display == DisplayMode.GRID -> "grid"
            !strictW3cOnly && snapshot.display == DisplayMode.INLINE_BLOCK -> "inline-block"
            !strictW3cOnly && snapshot.display == DisplayMode.INLINE -> "inline"
            !strictW3cOnly && snapshot.display == DisplayMode.BLOCK -> "block"
            node.tagName.equals("table", ignoreCase = true) -> "table"
            node.tagName.equals("thead", ignoreCase = true) -> "table-header-group"
            node.tagName.equals("tbody", ignoreCase = true) -> "table-row-group"
            node.tagName.equals("tfoot", ignoreCase = true) -> "table-footer-group"
            node.tagName.equals("caption", ignoreCase = true) -> "table-caption"
            node.tagName.equals("tr", ignoreCase = true) -> "table-row"
            node.tagName.equals("td", ignoreCase = true) || node.tagName.equals("th", ignoreCase = true) -> "table-cell"
            node.tagName.equals("li", ignoreCase = true) -> "list-item"
            isButton -> "inline-block"
            lowerTag == "#text" || lowerTag == "::before" || lowerTag == "::after" -> "inline"
            lowerTag in INLINE_PHRASING_TAGS -> "inline"
            else -> "block"
        }

        val position = when {
            stateComputed?.position != null -> stateComputed.position!!.cssValue
            !strictW3cOnly && snapshot.position == PositionMode.ABSOLUTE -> "absolute"
            !strictW3cOnly && snapshot.position == PositionMode.FIXED -> "fixed"
            !strictW3cOnly && snapshot.position == PositionMode.RELATIVE -> "relative"
            !strictW3cOnly && snapshot.position == PositionMode.STICKY -> "sticky"
            else -> "static"
        }

        val leftCss = formatCssLength(stateComputed?.left)
        val topCss = formatCssLength(stateComputed?.top)
        val rightCss = formatCssLength(stateComputed?.right)
        val bottomCss = formatCssLength(stateComputed?.bottom)

        val bootstrapWidthCss = if (strictW3cOnly) null else when (snapshot.width) {
            BootstrapWidth.W_25 -> "25%"
            BootstrapWidth.W_50 -> "50%"
            BootstrapWidth.W_75 -> "75%"
            BootstrapWidth.W_100 -> "100%"
            BootstrapWidth.W_AUTO -> "auto"
            BootstrapWidth.VW_100 -> "100%"
            else -> null
        }
        val bootstrapHeightCss = if (strictW3cOnly) null else when (snapshot.height) {
            BootstrapHeight.H_25 -> "25%"
            BootstrapHeight.H_50 -> "50%"
            BootstrapHeight.H_75 -> "75%"
            BootstrapHeight.H_100 -> "100%"
            BootstrapHeight.H_AUTO -> "auto"
            BootstrapHeight.VH_100 -> "100%"
            else -> null
        }

        val widthCss = visualSpec?.widthPx?.let { "${it}px" }
            ?: formatCssLength(stateComputed?.width)
            ?: bootstrapWidthCss
            ?: if (!strictW3cOnly && "w-100" in customClasses) "100%" else null
        val heightCss = visualSpec?.heightPx?.let { "${it}px" }
            ?: formatCssLength(stateComputed?.height)
            ?: bootstrapHeightCss
            ?: if (!strictW3cOnly && "h-100" in customClasses) "100%" else null
        val minWidthCss = visualSpec?.minWidthPx?.let { "${it}px" }
            ?: formatCssLength(stateComputed?.minWidth)
            ?: if (!strictW3cOnly && snapshot.width == BootstrapWidth.MIN_VW_100) "100%" else null
        val minHeightCss = visualSpec?.minHeightPx?.let { "${it}px" }
            ?: formatCssLength(stateComputed?.minHeight)
            ?: if (!strictW3cOnly && snapshot.height == BootstrapHeight.MIN_VH_100) "100%" else null
        val maxWidthCss = formatCssLength(stateComputed?.maxWidth)
            ?: if (!strictW3cOnly && (snapshot.width == BootstrapWidth.MW_100 || "mw-100" in customClasses)) "100%" else null
        val maxHeightCss = formatCssLength(stateComputed?.maxHeight)
            ?: if (!strictW3cOnly && (snapshot.height == BootstrapHeight.MH_100 || "mh-100" in customClasses)) "100%" else null

        val boxSizing = (if (nodeStyle?.boxSizing != null && nodeStyleWins(CssProperty.BOX_SIZING)) {
            nodeStyle.boxSizing
        } else {
            stateComputed?.boxSizing
        }) ?: if (useBootstrapSheet) CssBoxSizing.BORDER_BOX else CssBoxSizing.CONTENT_BOX

        val aspectRatio = stateComputed?.aspectRatio?.numericRatio
            ?: if (!strictW3cOnly) snapshot.aspectRatio?.numericRatio else null

        val objectFit: ObjectFit = when {
            nodeStyle?.objectFit != null && nodeStyleWins(CssProperty.OBJECT_FIT) -> nodeStyle.objectFit!!
            stateComputed?.objectFit != null -> stateComputed.objectFit
            !strictW3cOnly && snapshot.objectFit == BootstrapObjectFit.CONTAIN -> ObjectFit.CONTAIN
            !strictW3cOnly && snapshot.objectFit == BootstrapObjectFit.COVER -> ObjectFit.COVER
            !strictW3cOnly && snapshot.objectFit == BootstrapObjectFit.SCALE -> ObjectFit.SCALE_DOWN
            !strictW3cOnly && snapshot.objectFit == BootstrapObjectFit.NONE -> ObjectFit.NONE
            else -> ObjectFit.FILL
        }

        val classOverflow = if (strictW3cOnly) null else when {
            "overflow-hidden" in customClasses -> OverflowBehavior.HIDDEN
            "overflow-clip" in customClasses -> OverflowBehavior.CLIP
            "overflow-auto" in customClasses -> OverflowBehavior.AUTO
            "overflow-scroll" in customClasses -> OverflowBehavior.SCROLL
            "overflow-visible" in customClasses -> OverflowBehavior.VISIBLE
            else -> null
        }
        val overflow = stateComputed?.overflow
            ?: (if (!strictW3cOnly) snapshot.overflow else null)
            ?: classOverflow
            ?: if (!strictW3cOnly && snapshot.textOverflow == TextOverflow.ELLIPSIS) OverflowBehavior.HIDDEN else OverflowBehavior.VISIBLE
        val explicitOverflowX = (if (nodeStyle?.overflowX != null && nodeStyleWins(CssProperty.OVERFLOW_X)) {
            nodeStyle.overflowX
        } else {
            stateComputed?.overflowX
        }) ?: if (!strictW3cOnly) {
            when {
                "overflow-x-hidden" in customClasses -> OverflowBehavior.HIDDEN
                "overflow-x-clip" in customClasses -> OverflowBehavior.CLIP
                "overflow-x-auto" in customClasses -> OverflowBehavior.AUTO
                "overflow-x-scroll" in customClasses -> OverflowBehavior.SCROLL
                "overflow-x-visible" in customClasses -> OverflowBehavior.VISIBLE
                else -> null
            }
        } else null
        val explicitOverflowY = (if (nodeStyle?.overflowY != null && nodeStyleWins(CssProperty.OVERFLOW_Y)) {
            nodeStyle.overflowY
        } else {
            stateComputed?.overflowY
        }) ?: if (!strictW3cOnly) {
            when {
                "overflow-y-hidden" in customClasses -> OverflowBehavior.HIDDEN
                "overflow-y-clip" in customClasses -> OverflowBehavior.CLIP
                "overflow-y-auto" in customClasses -> OverflowBehavior.AUTO
                "overflow-y-scroll" in customClasses -> OverflowBehavior.SCROLL
                "overflow-y-visible" in customClasses -> OverflowBehavior.VISIBLE
                else -> null
            }
        } else null
        val rawOverflowX = explicitOverflowX
            ?: stateComputed?.overflow
            ?: node.inlineOverflowOverrideX
            ?: overflow
        val rawOverflowY = explicitOverflowY
            ?: stateComputed?.overflow
            ?: node.inlineOverflowOverrideY
            ?: overflow
        val overflowX = pairOverflowAxis(rawOverflowX, rawOverflowY)
        val overflowY = pairOverflowAxis(rawOverflowY, rawOverflowX)

        val flexDirection = stateComputed?.flexDirection
            ?: (if (!strictW3cOnly) snapshot.flexDirection else null)
            ?: FlexDirection.ROW
        val flexWrap = stateComputed?.flexWrap
            ?: (if (!strictW3cOnly) snapshot.flexWrap else null)
            ?: FlexWrap.NOWRAP
        val justifyContent = stateComputed?.justifyContent
            ?: (if (!strictW3cOnly) snapshot.justifyContent else null)
            ?: JustifyContent.START
        val alignItems = stateComputed?.alignItems
            ?: (if (!strictW3cOnly) snapshot.alignItems else null)
            ?: AlignItems.STRETCH
        val alignSelf = stateComputed?.alignSelf
            ?: (if (!strictW3cOnly) snapshot.alignSelf else null)
            ?: AlignSelf.AUTO
        val alignContent = (if (nodeStyle?.alignContent != null && nodeStyleWins(CssProperty.ALIGN_CONTENT)) {
            nodeStyle.alignContent
        } else {
            stateComputed?.alignContent
        }) ?: CssAlignContent.STRETCH

        val flexGrow = stateComputed?.flexGrow
            ?: (if (!strictW3cOnly) snapshot.flexGrow?.factor?.toFloat() else null)
            ?: if (!strictW3cOnly && (snapshot.flexFill || "flex-grow-1" in customClasses || "flex-fill" in customClasses)) 1f else 0f
        val flexShrink = stateComputed?.flexShrink
            ?: (if (!strictW3cOnly) snapshot.flexShrink?.factor?.toFloat() else null)
            ?: 1f
        val flexBasisCss = formatCssLength(stateComputed?.flexBasis)
            ?: if (!strictW3cOnly && snapshot.flexFill) "auto" else null

        val defaultComponentGap = if (!strictW3cOnly) node.layoutKind.defaultStackGapPx.toFloat() else 0f
        val customClassGap = if (strictW3cOnly) null else resolveCustomClassGapPx(customClasses)
        val baseGapPx = stateComputed?.gap?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx)
            ?: (if (!strictW3cOnly) snapshot.gap?.toPixels()?.toFloat() else null)
            ?: customClassGap
            ?: defaultComponentGap
        val rowGapPx = stateComputed?.rowGap?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx)
            ?: (if (!strictW3cOnly) snapshot.rowGap?.toPixels()?.toFloat() else null)
            ?: baseGapPx
        val columnGapPx = stateComputed?.columnGap?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx)
            ?: (if (!strictW3cOnly) snapshot.columnGap?.toPixels()?.toFloat() else null)
            ?: baseGapPx

        val floatMode = (stateComputed?.floatSide?.cssValue ?: if (strictW3cOnly) "none" else when {
            snapshot.floatSide == BootstrapFloat.START -> "left"
            snapshot.floatSide == BootstrapFloat.END -> "right"
            snapshot.floatSide == BootstrapFloat.NONE -> "none"
            "float-start" in customClasses || ("prev" in customClasses && stateComputed?.floatSide == null && "controls" in (node.parent?.styleSnapshot?.customClasses ?: emptySet())) -> "left"
            "float-end" in customClasses -> "right"
            else -> "none"
        }).lowercase()
        val clearMode = (stateComputed?.clearSide?.cssValue ?: "none").lowercase()

        val effectiveTextShadowList = if (nodeStyle?.textShadow != null && nodeStyleWins(CssProperty.TEXT_SHADOW)) {
            nodeStyle.textShadow
        } else {
            stateComputed?.textShadow
        }
        val textShadow = when {
            effectiveTextShadowList == null -> inherited.textShadow
            effectiveTextShadowList.isNone -> null
            else -> effectiveTextShadowList.shadows.firstOrNull()
        }
        val textShadowCss = if (effectiveTextShadowList != null && effectiveTextShadowList.isNone) {
            null
        } else {
            inherited.textShadowCss
        }

        val cursor: CssCursorValue = when {
            node.customCursor != null -> node.customCursor!!
            stateComputed?.cursor != null -> stateComputed.cursor!!
            isButton && !isDisabledClass -> CssCursor.POINTER
            else -> inherited.cursor
        }

        val userSelect: CssUserSelect = when {
            nodeStyle?.userSelect != null && nodeStyleWins(CssProperty.USER_SELECT) -> nodeStyle.userSelect!!
            stateComputed?.userSelect != null -> stateComputed.userSelect
            !strictW3cOnly && snapshot.userSelect == BootstrapUserSelect.ALL -> CssUserSelect.ALL
            !strictW3cOnly && snapshot.userSelect == BootstrapUserSelect.NONE -> CssUserSelect.NONE
            !strictW3cOnly && snapshot.userSelect == BootstrapUserSelect.AUTO -> CssUserSelect.AUTO
            else -> inherited.userSelect
        }

        val transform = if (nodeStyle?.transform != null && nodeStyleWins(CssProperty.TRANSFORM)) {
            nodeStyle.transform!!
        } else {
            stateComputed?.transform ?: CssTransform.IDENTITY
        }
        val filter = visualSpec?.filter ?: if (nodeStyle?.filter != null && nodeStyleWins(CssProperty.FILTER)) {
            nodeStyle.filter
        } else {
            stateComputed?.filter
        }
        val backdropFilter = visualSpec?.backdropFilter
            ?: visualSpec?.backdropBlurPx?.takeIf { it > 0f }?.let { CssFilter.blur(CssLength.px(it)) }
            ?: if (nodeStyle?.backdropFilter != null && nodeStyleWins(CssProperty.BACKDROP_FILTER)) {
                nodeStyle.backdropFilter
            } else {
                stateComputed?.backdropFilter
            }

        val mergedVars = if (stateComputed?.customProperties?.isNotEmpty() == true) {
            LinkedHashMap(cssVars).apply {
                for ((k, v) in stateComputed.customProperties) {
                    put(k, formatCustomPropertyValue(v))
                }
            }
        } else {
            cssVars
        }
        val bStyleAll = visualSpec?.borderStyle?.cssValue ?: stateComputed?.borderStyle?.cssValue ?: "solid"
        val bTopStyle = stateComputed?.borderTopStyle?.cssValue ?: bStyleAll
        val bRightStyle = stateComputed?.borderRightStyle?.cssValue ?: bStyleAll
        val bBottomStyle = stateComputed?.borderBottomStyle?.cssValue ?: bStyleAll
        val bLeftStyle = stateComputed?.borderLeftStyle?.cssValue ?: bStyleAll
        if (bStyleAll.equals("none", ignoreCase = true) || bStyleAll.equals("hidden", ignoreCase = true)) {
            borderWidthPx = 0f
        }
        val bTopWidth = if (bTopStyle.equals("none", ignoreCase = true) || bTopStyle.equals("hidden", ignoreCase = true)) 0f
            else resolveCssLengthPx(stateComputed?.borderTopWidth, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: borderWidthPx
        val bRightWidth = if (bRightStyle.equals("none", ignoreCase = true) || bRightStyle.equals("hidden", ignoreCase = true)) 0f
            else resolveCssLengthPx(stateComputed?.borderRightWidth, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: borderWidthPx
        val bBottomWidth = if (bBottomStyle.equals("none", ignoreCase = true) || bBottomStyle.equals("hidden", ignoreCase = true)) 0f
            else resolveCssLengthPx(stateComputed?.borderBottomWidth, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: borderWidthPx
        val bLeftWidth = if (bLeftStyle.equals("none", ignoreCase = true) || bLeftStyle.equals("hidden", ignoreCase = true)) 0f
            else resolveCssLengthPx(stateComputed?.borderLeftWidth, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: borderWidthPx
        val bTopColor = stateComputed?.borderTopColor ?: borderColor
        val bRightColor = stateComputed?.borderRightColor ?: borderColor
        val bBottomColor = stateComputed?.borderBottomColor ?: borderColor
        val bLeftColor = stateComputed?.borderLeftColor ?: borderColor

        val tOrigin = stateComputed?.transformOrigin
        val tOriginXPercent = when {
            tOrigin?.offsetX?.unit == CssUnit.PERCENT -> tOrigin.offsetX?.value ?: 50f
            tOrigin?.horizontalEdge == com.nexustools.genericui.enums.css.CssPositionEdge.LEFT -> 0f
            tOrigin?.horizontalEdge == com.nexustools.genericui.enums.css.CssPositionEdge.RIGHT -> 100f
            else -> 50f
        }
        val tOriginYPercent = when {
            tOrigin?.offsetY?.unit == CssUnit.PERCENT -> tOrigin.offsetY?.value ?: 50f
            tOrigin?.verticalEdge == com.nexustools.genericui.enums.css.CssPositionEdge.TOP -> 0f
            tOrigin?.verticalEdge == com.nexustools.genericui.enums.css.CssPositionEdge.BOTTOM -> 100f
            else -> 50f
        }
        val tOriginXPxOffset = tOrigin?.offsetX
            ?.takeIf { it.unit != CssUnit.PERCENT }
            ?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())
        val tOriginYPxOffset = tOrigin?.offsetY
            ?.takeIf { it.unit != CssUnit.PERCENT }
            ?.resolvePx(0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())

        val textIndentPx = stateComputed?.textIndent?.resolvePx(
            referencePx = 0f,
            rootFontSizePx = effectiveRootFontSizePx,
            parentFontSizePx = fontSizePx,
            viewportWidthPx = viewportWidthPx.toFloat(),
            viewportHeightPx = viewportHeightPx.toFloat()
        ) ?: inherited.textIndentPx
        val listStyleType = stateComputed?.listStyleType?.cssValue ?: when (lowerTag) {
            "ol" -> "decimal"
            "ul" -> "disc"
            else -> inherited.listStyleType
        }
        val borderCollapse = stateComputed?.borderCollapse?.cssValue ?: if (lowerTag == "table") "separate" else inherited.borderCollapse
        val borderSpacingPx = stateComputed?.borderSpacing?.resolvePx(
            0f, effectiveRootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat()
        ) ?: if (lowerTag == "table" && inherited.borderSpacingPx == 0f) 2f else inherited.borderSpacingPx

        val zIndex = stateComputed?.zIndex ?: 0
        val pointerEventsEnabled = when {
            isDisabledClass -> false
            !strictW3cOnly && snapshot.pointerEvents == BootstrapPointerEvents.NONE -> false
            stateComputed != null -> stateComputed.pointerEventsEnabled
            else -> true
        }

        val resolvedBefore = stateComputed?.beforeStyle?.let { bCs ->
            resolvePseudoElementVisualStyle(bCs, node, fontSizePx, textColor, darkTheme, viewportWidthPx, viewportHeightPx, mergedVars, effectiveRootFontSizePx)
        }
        val resolvedAfter = stateComputed?.afterStyle?.let { aCs ->
            resolvePseudoElementVisualStyle(aCs, node, fontSizePx, textColor, darkTheme, viewportWidthPx, viewportHeightPx, mergedVars, effectiveRootFontSizePx)
        }

        return AlienResolvedVisualStyle(
            backgroundColor = bgColor,
            backgroundGradient = backgroundGradient,
            extraBackgroundGradients = node.extraBackgroundGradients,
            maskImageBuffer = node.maskImageBuffer,
            backgroundImage = backgroundImage,
            backgroundImageUrl = backgroundImageUrl,
            backgroundRepeat = backgroundRepeat,
            backgroundPosition = backgroundPosition,
            backgroundSize = backgroundSize,
            backgroundClip = backgroundClip,
            backgroundOrigin = backgroundOrigin,
            backgroundAttachment = backgroundAttachment,
            textColor = textColor,
            accentColor = accentColor,
            borderColor = borderColor,
            borderWidthPx = borderWidthPx,
            borderStyle = bStyleAll,
            borderRadiusPx = borderRadiusPx,
            borderRadiusPercent = borderRadiusPercent,
            cornerRadii = cornerRadii,
            fontSizePx = fontSizePx,
            fontFamily = visualSpec?.fontFamily ?: stateComputed?.fontFamily?.resolvedPrimaryName() ?: when {
                (!strictW3cOnly && "font-monospace" in customClasses) || lowerTag == "code" || lowerTag == "pre" -> "monospace"
                else -> inherited.fontFamily
            },
            fontWeight = fontWeight,
            italic = italic,
            lineHeightPx = lineHeightPx,
            lineHeightMultiplier = lineHeightMultiplier,
            letterSpacingPx = letterSpacingPx,
            textAlign = textAlign,
            textDecoration = textDecoration,
            textTransform = textTransform,
            textOverflow = textOverflow,
            whiteSpace = if (stateComputed?.whiteSpace == null && lowerTag == "pre") "pre" else whiteSpace,
            wordBreak = wordBreak,
            verticalAlign = verticalAlign,
            opacity = effectiveOpacity,
            boxShadowCss = boxShadowCss,
            boxShadowList = boxShadowList,
            textShadowCss = textShadowCss,
            textShadow = textShadow,
            focusRingColor = focusRingColor,
            focusRingSpreadPx = focusRingSpread,
            padding = resolvedPadding,
            margin = resolvedMargin,
            marginLeftAuto = marginLeftAuto,
            marginRightAuto = marginRightAuto,
            marginTopAuto = marginTopAuto,
            marginBottomAuto = marginBottomAuto,
            paddingTopPercent = padTopPct,
            paddingRightPercent = padRightPct,
            paddingBottomPercent = padBottomPct,
            paddingLeftPercent = padLeftPct,
            paddingTopCalc = padTopCalc,
            paddingRightCalc = padRightCalc,
            paddingBottomCalc = padBottomCalc,
            paddingLeftCalc = padLeftCalc,
            marginTopPercent = marTopPct,
            marginRightPercent = marRightPct,
            marginBottomPercent = marBottomPct,
            marginLeftPercent = marLeftPct,
            marginTopCalc = marTopCalc,
            marginRightCalc = marRightCalc,
            marginBottomCalc = marBottomCalc,
            marginLeftCalc = marLeftCalc,
            rootFontSizePx = effectiveRootFontSizePx,
            wordSpacingPx = parseLengthPx(mergedVars["--word-spacing"] ?: node.attributes["data-word-spacing"], fontSizePx, null) ?: 0f,
            lineClamp = (mergedVars["--webkit-line-clamp"] ?: node.attributes["data-line-clamp"])?.trim()?.toIntOrNull()?.takeIf { it > 0 },
            mixBlendMode = parseMixBlendMode(mergedVars["--mix-blend-mode"] ?: node.attributes["data-mix-blend-mode"]),
            isolationIsolate = (mergedVars["--isolation"] ?: node.attributes["data-isolation"])?.trim()?.equals("isolate", ignoreCase = true) == true,
            display = display,
            visible = visible,
            position = position,
            leftCss = leftCss,
            topCss = topCss,
            rightCss = rightCss,
            bottomCss = bottomCss,
            widthCss = widthCss,
            heightCss = heightCss,
            minWidthCss = minWidthCss,
            minHeightCss = minHeightCss,
            maxWidthCss = maxWidthCss,
            maxHeightCss = maxHeightCss,
            boxSizing = boxSizing,
            aspectRatio = aspectRatio,
            objectFit = objectFit,
            overflow = overflow,
            overflowX = overflowX,
            overflowY = overflowY,
            flexDirection = flexDirection,
            flexWrap = flexWrap,
            justifyContent = justifyContent,
            alignItems = alignItems,
            alignSelf = alignSelf,
            alignContent = alignContent,
            flexGrow = flexGrow,
            flexShrink = flexShrink,
            flexBasisCss = flexBasisCss,
            gapPx = baseGapPx,
            rowGapPx = rowGapPx,
            columnGapPx = columnGapPx,
            floatMode = floatMode,
            clearMode = clearMode,
            cursor = cursor,
            userSelect = userSelect,
            transform = transform,
            filter = filter,
            backdropFilter = backdropFilter,
            zIndex = zIndex,
            pointerEventsEnabled = pointerEventsEnabled,
            darkTheme = darkTheme,
            borderTopWidthPx = bTopWidth,
            borderRightWidthPx = bRightWidth,
            borderBottomWidthPx = bBottomWidth,
            borderLeftWidthPx = bLeftWidth,
            borderTopColor = bTopColor,
            borderRightColor = bRightColor,
            borderBottomColor = bBottomColor,
            borderLeftColor = bLeftColor,
            borderTopStyle = bTopStyle,
            borderRightStyle = bRightStyle,
            borderBottomStyle = bBottomStyle,
            borderLeftStyle = bLeftStyle,
            outlineWidthPx = resolveCssLengthPx(stateComputed?.outlineWidth, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: 0f,
            outlineStyle = stateComputed?.outlineStyle?.cssValue ?: "none",
            outlineColor = stateComputed?.outlineColor ?: RgbaColor.TRANSPARENT,
            outlineOffsetPx = resolveCssLengthPx(stateComputed?.outlineOffset, fontSizePx, null, viewportWidthPx, viewportHeightPx, effectiveRootFontSizePx) ?: 0f,
            order = stateComputed?.order ?: 0,
            textIndentPx = textIndentPx,
            listStyleType = listStyleType,
            content = resolveContentValue(stateComputed?.content, node),
            borderCollapse = borderCollapse,
            borderSpacingPx = borderSpacingPx,
            transformOriginXPercent = tOriginXPercent,
            transformOriginYPercent = tOriginYPercent,
            transformOriginXPxOffset = tOriginXPxOffset,
            transformOriginYPxOffset = tOriginYPxOffset,
            gridTemplateColumns = stateComputed?.gridTemplateColumns,
            gridTemplateRows = stateComputed?.gridTemplateRows,
            gridTemplateAreas = stateComputed?.gridTemplateAreas,
            gridArea = stateComputed?.gridArea,
            gridColumn = stateComputed?.gridColumn,
            gridColumnStart = stateComputed?.gridColumnStart,
            gridColumnEnd = stateComputed?.gridColumnEnd,
            gridRow = stateComputed?.gridRow,
            gridRowStart = stateComputed?.gridRowStart,
            gridRowEnd = stateComputed?.gridRowEnd,
            gridAutoFlow = stateComputed?.gridAutoFlow ?: CssGridAutoFlow.ROW,
            gridAutoRows = stateComputed?.gridAutoRows,
            gridAutoColumns = stateComputed?.gridAutoColumns,
            justifyItems = stateComputed?.justifyItems ?: CssJustifyItems.STRETCH,
            justifySelf = stateComputed?.justifySelf ?: CssJustifySelf.AUTO,
            animations = stateComputed?.resolveEffectiveAnimations().orEmpty(),
            customProperties = mergedVars,
            beforeStyle = resolvedBefore,
            afterStyle = resolvedAfter,
            viewportWidthPx = viewportWidthPx.toFloat(),
            viewportHeightPx = viewportHeightPx.toFloat()
        )
    }

    private fun resolvePseudoElementVisualStyle(
        pseudo: ComputedStyle,
        hostNode: AlienWidgetNode,
        parentFontSizePx: Float,
        parentTextColor: RgbaColor,
        darkTheme: Boolean,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        vars: Map<String, String>,
        rootFontSizePx: Float = 16f
    ): AlienResolvedVisualStyle {
        val fsPx = resolveCssLengthPx(pseudo.fontSize, parentFontSizePx, parentFontSizePx, viewportWidthPx, viewportHeightPx, rootFontSizePx)
            ?.coerceAtLeast(6f)
            ?: parentFontSizePx
        val pad = pseudo.padding?.toEdgeInsets(0f, 0f, rootFontSizePx) ?: EdgeInsets(
            top = pseudo.paddingTop?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            right = pseudo.paddingRight?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            bottom = pseudo.paddingBottom?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            left = pseudo.paddingLeft?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0
        )
        val mar = pseudo.margin?.toEdgeInsets(0f, 0f, rootFontSizePx) ?: EdgeInsets(
            top = pseudo.marginTop?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            right = pseudo.marginRight?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            bottom = pseudo.marginBottom?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0,
            left = pseudo.marginLeft?.resolvePx(0f, rootFontSizePx, fsPx)?.roundToInt() ?: 0
        )
        val bw = resolveCssLengthPx(pseudo.borderTopWidth ?: pseudo.borderWidth?.top, fsPx, null, viewportWidthPx, viewportHeightPx, rootFontSizePx) ?: 0f
        val brRadii = pseudo.borderRadius
        val brPct = brRadii?.takeIf { it.isUniform && it.topLeft.unit == CssUnit.PERCENT }?.topLeft?.value
        val brPx = brRadii?.topLeft?.takeIf { it.unit != CssUnit.PERCENT }
            ?.let { resolveCssLengthPx(it, fsPx, null, viewportWidthPx, viewportHeightPx, rootFontSizePx) } ?: 0f
        val pseudoLh = pseudo.lineHeight?.let {
            resolveCssLineHeight(it, fsPx, rootFontSizePx, viewportWidthPx, viewportHeightPx)
        }
        return AlienResolvedVisualStyle(
            backgroundColor = pseudo.backgroundColor ?: RgbaColor.TRANSPARENT,
            backgroundGradient = pseudo.backgroundImage?.gradient,
            textColor = pseudo.textColor ?: parentTextColor,
            borderColor = pseudo.borderColor ?: RgbaColor.TRANSPARENT,
            borderWidthPx = bw,
            borderStyle = pseudo.borderStyle?.cssValue ?: "solid",
            borderRadiusPx = brPx,
            borderRadiusPercent = brPct,
            cornerRadii = brRadii,
            fontSizePx = fsPx,
            fontFamily = pseudo.fontFamily?.resolvedPrimaryName() ?: AlienBootstrapThemeTokens.DEFAULT_FONT_FAMILY,
            fontWeight = pseudo.fontWeightNumeric ?: 400,
            italic = pseudo.fontStyle == CssFontStyle.ITALIC || pseudo.fontStyle == CssFontStyle.OBLIQUE,
            lineHeightPx = pseudoLh?.px,
            lineHeightMultiplier = pseudoLh?.multiplier,
            padding = pad,
            margin = mar,
            display = pseudo.display?.cssValue ?: "inline-block",
            position = pseudo.position?.cssValue ?: "static",
            leftCss = formatCssLength(pseudo.left),
            topCss = formatCssLength(pseudo.top),
            rightCss = formatCssLength(pseudo.right),
            bottomCss = formatCssLength(pseudo.bottom),
            widthCss = formatCssLength(pseudo.width),
            heightCss = formatCssLength(pseudo.height),
            opacity = pseudo.opacity,
            transform = pseudo.transform ?: CssTransform.IDENTITY,
            zIndex = pseudo.zIndex ?: 0,
            darkTheme = darkTheme,
            content = resolveContentValue(pseudo.content, hostNode),
            customProperties = vars,
            viewportWidthPx = viewportWidthPx.toFloat(),
            viewportHeightPx = viewportHeightPx.toFloat()
        )
    }

    private data class ResolvedLineHeight(
        val px: Float?,
        val multiplier: Float?
    )

    private fun isUnitlessCalcExpression(expr: CalcExpression): Boolean = when (expr) {
        is CalcExpression.Literal -> expr.length.calc?.let(::isUnitlessCalcExpression)
            ?: (expr.length.unit == CssUnit.NUMBER)
        is CalcExpression.BinaryOp -> isUnitlessCalcExpression(expr.left) && isUnitlessCalcExpression(expr.right)
        is CalcExpression.Func -> expr.args.isNotEmpty() && expr.args.all(::isUnitlessCalcExpression)
    }

    private fun resolveCssLineHeight(
        lh: CssLength,
        fontSizePx: Float,
        rootFontSizePx: Float,
        viewportWidthPx: Int,
        viewportHeightPx: Int
    ): ResolvedLineHeight {
        if (lh.isAuto || lh.isNone || lh.isNormal) {
            return ResolvedLineHeight(px = null, multiplier = null)
        }
        if (lh.calc == null && lh.unit == CssUnit.NUMBER) {
            val mult = lh.value.coerceAtLeast(0f)
            return ResolvedLineHeight(px = mult * fontSizePx, multiplier = mult)
        }
        val resolveCtx = CssResolveContext(
            referenceBasisPx = fontSizePx,
            rootFontSizePx = rootFontSizePx,
            parentFontSizePx = fontSizePx,
            viewportWidthPx = viewportWidthPx.toFloat(),
            viewportHeightPx = viewportHeightPx.toFloat()
        )
        val calcExpr = lh.calc
        if (calcExpr != null && isUnitlessCalcExpression(calcExpr)) {
            val mult = lh.resolvePx(resolveCtx)?.coerceAtLeast(0f)
            return if (mult != null) {
                ResolvedLineHeight(px = mult * fontSizePx, multiplier = mult)
            } else {
                ResolvedLineHeight(px = null, multiplier = null)
            }
        }
        val px = lh.resolveLineHeightPx(resolveCtx)
        return ResolvedLineHeight(px = px, multiplier = null)
    }

    private data class InheritedProps(
        val textColor: RgbaColor,
        val fontFamily: String,
        val fontSizePx: Float,
        val fontWeight: Int,
        val italic: Boolean,
        val lineHeightPx: Float?,
        val lineHeightMultiplier: Float?,
        val letterSpacingPx: Float,
        val textAlign: String,
        val textTransform: String,
        val textShadowCss: String?,
        val textShadow: CssShadow?,
        val whiteSpace: String,
        val wordBreak: CssWordBreak,
        val cursor: CssCursorValue,
        val userSelect: CssUserSelect,
        val visible: Boolean,
        val textIndentPx: Float,
        val listStyleType: String,
        val borderCollapse: String,
        val borderSpacingPx: Float,
        val rootFontSizePx: Float
    )

    private fun resolveInheritedProperties(
        node: AlienWidgetNode,
        cssVars: Map<String, String>,
        darkTheme: Boolean,
        strictW3cOnly: Boolean,
        viewportWidthPx: Int = 1280,
        viewportHeightPx: Int = 800
    ): InheritedProps {
        val lineage = mutableListOf<AlienWidgetNode>()
        var cur: AlienWidgetNode? = node.parent
        while (cur != null) {
            lineage.add(cur)
            cur = cur.parent
        }

        var textColor = resolveCssVarColor("--bs-body-color", cssVars)
            ?: if (darkTheme && !strictW3cOnly) AlienBootstrapThemeTokens.BODY_COLOR_DARK else AlienBootstrapThemeTokens.BODY_COLOR_LIGHT
        var fontFamily = AlienBootstrapThemeTokens.DEFAULT_FONT_FAMILY
        var fontSizePx = AlienBootstrapThemeTokens.BASE_FONT_SIZE_PX
        var rootFontSizePx = AlienBootstrapThemeTokens.BASE_FONT_SIZE_PX
        var fontWeight = 400
        var italic = false
        var lineHeightPx: Float? = null
        var lineHeightMultiplier: Float? = null
        var letterSpacingPx = 0f
        var textAlign = "left"
        var textTransform = "none"
        var textShadowCss: String? = null
        var textShadow: CssShadow? = null
        var whiteSpace = "normal"
        var wordBreak = CssWordBreak.NORMAL
        var cursor: CssCursorValue = CssCursor.DEFAULT
        var userSelect = CssUserSelect.AUTO
        var visible = true
        var textIndentPx = 0f
        var listStyleType = "disc"
        var borderCollapse = "separate"
        var borderSpacingPx = 0f

        for (i in lineage.indices.reversed()) {
            val anc = lineage[i]
            val snap = anc.styleSnapshot
            val inline = anc.inlineComponentStyle
            val baseCs = when {
                anc.computedStyle != null && anc.authorComputedStyle != null -> anc.computedStyle!!.mergeWith(anc.authorComputedStyle!!)
                else -> anc.authorComputedStyle ?: anc.computedStyle
            }
            val cs = if (inline != null) inline.toComputedStyle(baseCs) else baseCs
            if (!strictW3cOnly) {
                snap.textColorType?.takeIf { it.isSemantic }?.let { textColor = resolveTypeColor(it, cssVars) }
                snap.fontSize?.let { fontSizePx = it.sizePx }
                snap.fontWeight?.numericWeight?.let { fontWeight = it }
                if ("fst-italic" in snap.customClasses) italic = true
                snap.lineHeight?.let {
                    lineHeightMultiplier = it.multiplier
                    lineHeightPx = it.multiplier * fontSizePx
                }
                when (snap.textAlignment) {
                    TextAlignment.CENTER -> textAlign = "center"
                    TextAlignment.END -> textAlign = "right"
                    TextAlignment.START -> textAlign = "left"
                    TextAlignment.JUSTIFY -> textAlign = "justify"
                    else -> {}
                }
                when (snap.textTransform) {
                    TextTransform.LOWERCASE -> textTransform = "lowercase"
                    TextTransform.UPPERCASE -> textTransform = "uppercase"
                    TextTransform.CAPITALIZE -> textTransform = "capitalize"
                    TextTransform.NONE -> textTransform = "none"
                    null -> {}
                }
                if (snap.visibility == BootstrapVisibility.INVISIBLE) {
                    visible = false
                } else if (snap.visibility == BootstrapVisibility.VISIBLE) {
                    visible = true
                }
            }
            cs?.textColor?.let { textColor = it }
            cs?.fontFamily?.resolvedPrimaryName()?.let { fontFamily = it }
            cs?.fontSize?.resolvePx(fontSizePx, rootFontSizePx, fontSizePx, viewportWidthPx.toFloat(), viewportHeightPx.toFloat())?.let { fontSizePx = it.coerceAtLeast(6f) }
            if (anc.tagName.equals("html", ignoreCase = true)) {
                rootFontSizePx = fontSizePx
            }
            cs?.fontWeightNumeric?.let { fontWeight = it }
            if (cs?.fontStyle == CssFontStyle.ITALIC || cs?.fontStyle == CssFontStyle.OBLIQUE || inline?.fontStyle == CssFontStyle.ITALIC) italic = true
            cs?.lineHeight?.let { lh ->
                val resolved = resolveCssLineHeight(lh, fontSizePx, rootFontSizePx, viewportWidthPx, viewportHeightPx)
                lineHeightPx = resolved.px
                lineHeightMultiplier = resolved.multiplier
            }
            cs?.letterSpacing?.resolvePx(fontSizePx, rootFontSizePx, fontSizePx)?.let { letterSpacingPx = it }
            inline?.letterSpacing?.resolvePx(fontSizePx, rootFontSizePx, fontSizePx)?.let { letterSpacingPx = it }
            cs?.textAlign?.let { ta ->
                textAlign = when (ta) {
                    TextAlignment.START -> "left"
                    TextAlignment.END -> "right"
                    TextAlignment.CENTER -> "center"
                    TextAlignment.JUSTIFY -> "justify"
                }
            }
            when (cs?.textTransform) {
                TextTransform.LOWERCASE -> textTransform = "lowercase"
                TextTransform.UPPERCASE -> textTransform = "uppercase"
                TextTransform.CAPITALIZE -> textTransform = "capitalize"
                TextTransform.NONE -> textTransform = "none"
                null -> {}
            }
            cs?.textShadow?.let { ts ->
                textShadow = if (ts.isNone) null else ts.shadows.firstOrNull()
                textShadowCss = null
            }
            cs?.whiteSpace?.let { whiteSpace = it.cssValue }
            cs?.wordBreak?.let { wordBreak = it }
            inline?.wordBreak?.let { wordBreak = it }
            anc.customCursor?.let { cursor = it }
            cs?.cursor?.let { cursor = it }
            cs?.userSelect?.let { userSelect = it }
            inline?.userSelect?.let { userSelect = it }
            if (cs?.visibility == CssVisibility.HIDDEN || inline?.visibility == CssVisibility.HIDDEN) {
                visible = false
            } else if (cs?.visibility == CssVisibility.VISIBLE || inline?.visibility == CssVisibility.VISIBLE) {
                visible = true
            }
            cs?.textIndent?.resolvePx(0f, rootFontSizePx, fontSizePx)?.let { textIndentPx = it }
            cs?.listStyleType?.let { listStyleType = it.cssValue }
            cs?.borderCollapse?.let { borderCollapse = it.cssValue }
            cs?.borderSpacing?.resolvePx(0f, rootFontSizePx, fontSizePx)?.let { borderSpacingPx = it }
        }

        return InheritedProps(
            textColor = textColor,
            fontFamily = fontFamily,
            fontSizePx = fontSizePx,
            fontWeight = fontWeight,
            italic = italic,
            lineHeightPx = lineHeightPx,
            lineHeightMultiplier = lineHeightMultiplier,
            letterSpacingPx = letterSpacingPx,
            textAlign = textAlign,
            textTransform = textTransform,
            textShadowCss = textShadowCss,
            textShadow = textShadow,
            whiteSpace = whiteSpace,
            wordBreak = wordBreak,
            cursor = cursor,
            userSelect = userSelect,
            visible = visible,
            textIndentPx = textIndentPx,
            listStyleType = listStyleType,
            borderCollapse = borderCollapse,
            borderSpacingPx = borderSpacingPx,
            rootFontSizePx = rootFontSizePx
        )
    }

    private val BOOTSTRAP_DISPLAY_BREAKPOINTS: List<Pair<String, Int>> = listOf(
        "" to 0,
        "sm-" to 576,
        "md-" to 768,
        "lg-" to 992,
        "xl-" to 1200,
        "xxl-" to 1400
    )

    private val BOOTSTRAP_DISPLAY_VALUES: List<String> = listOf(
        "none",
        "inline",
        "inline-block",
        "block",
        "grid",
        "inline-grid",
        "table",
        "table-row",
        "table-cell",
        "flex",
        "inline-flex"
    )

    internal fun resolveResponsiveBootstrapDisplay(
        classes: Set<String>,
        viewportWidthPx: Int
    ): String? {
        if (classes.isEmpty() || classes.none { it.startsWith("d-") }) return null
        var resolved: String? = null
        for ((bpPrefix, minWidth) in BOOTSTRAP_DISPLAY_BREAKPOINTS) {
            if (viewportWidthPx < minWidth) break
            val classPrefix = "d-$bpPrefix"
            for (value in BOOTSTRAP_DISPLAY_VALUES) {
                if ("$classPrefix$value" in classes) {
                    resolved = value
                }
            }
        }
        return resolved
    }

    private fun parseOverflow(raw: String?): OverflowBehavior? {
        if (raw.isNullOrBlank()) return null
        return when (raw.replace("!important", "").trim().lowercase()) {
            "auto" -> OverflowBehavior.AUTO
            "hidden" -> OverflowBehavior.HIDDEN
            "clip" -> OverflowBehavior.CLIP
            "visible" -> OverflowBehavior.VISIBLE
            "scroll" -> OverflowBehavior.SCROLL
            else -> null
        }
    }

    private fun pairOverflowAxis(axis: OverflowBehavior, other: OverflowBehavior): OverflowBehavior {
        if (axis != OverflowBehavior.VISIBLE) return axis
        return when (other) {
            OverflowBehavior.CLIP -> OverflowBehavior.CLIP
            OverflowBehavior.AUTO, OverflowBehavior.SCROLL, OverflowBehavior.HIDDEN -> OverflowBehavior.AUTO
            OverflowBehavior.VISIBLE -> OverflowBehavior.VISIBLE
        }
    }

    private fun resolveCssLengthPx(
        length: CssLength?,
        fontSizePx: Float,
        percentBasePx: Float?,
        viewportWidthPx: Int,
        viewportHeightPx: Int,
        rootFontSizePx: Float = 16f
    ): Float? {
        if (length == null || length.isAuto || length.isNone || length.isNormal) return null
        if (length.unit == CssUnit.PERCENT && length.calc == null && percentBasePx == null) return null
        return length.resolvePx(
            referencePx = percentBasePx ?: 0f,
            rootFontSizePx = rootFontSizePx,
            parentFontSizePx = fontSizePx,
            viewportWidthPx = viewportWidthPx.toFloat(),
            viewportHeightPx = viewportHeightPx.toFloat()
        )
    }

    private fun formatCssLength(len: CssLength?): String? {
        if (len == null) return null
        if (len.isAuto) return "auto"
        if (len.isNone) return "none"
        if (len.isNormal) return "normal"
        if (len.unit == CssUnit.MIN_CONTENT) return "min-content"
        if (len.unit == CssUnit.MAX_CONTENT) return "max-content"
        if (len.unit == CssUnit.FIT_CONTENT) return "fit-content"
        len.calc?.let { return "calc(${formatCalcExpr(it)})" }
        val rounded = len.value.roundToInt()
        val num = if (abs(len.value - rounded) < 1e-4f) rounded.toString() else len.value.toString()
        return "$num${len.unit.symbol}"
    }

    private fun formatCalcExpr(expr: CalcExpression): String = when (expr) {
        is CalcExpression.Literal -> formatCssLength(expr.length) ?: "0px"
        is CalcExpression.BinaryOp -> {
            val opStr = when (expr.op) {
                CalcOperator.ADD -> "+"
                CalcOperator.SUBTRACT -> "-"
                CalcOperator.MULTIPLY -> "*"
                CalcOperator.DIVIDE -> "/"
            }
            "(${formatCalcExpr(expr.left)} $opStr ${formatCalcExpr(expr.right)})"
        }
        is CalcExpression.Func -> {
            val fnName = when (expr.fn) {
                CalcFunctionKind.MIN -> "min"
                CalcFunctionKind.MAX -> "max"
                CalcFunctionKind.CLAMP -> "clamp"
            }
            "$fnName(${expr.args.joinToString(", ") { formatCalcExpr(it) }})"
        }
    }

    private fun formatBackgroundPosition(pos: CssBackgroundPosition?): String {
        if (pos == null) return "center"
        val hStr = formatCssLength(pos.offsetX) ?: pos.horizontalEdge.cssValue
        val vStr = formatCssLength(pos.offsetY) ?: pos.verticalEdge.cssValue
        return if (hStr == "center" && vStr == "center") "center" else "$hStr $vStr"
    }

    private fun formatBackgroundSize(size: CssBackgroundSize?): String {
        if (size == null) return "auto"
        size.keyword?.let { return it.cssValue }
        val wStr = formatCssLength(size.width) ?: "auto"
        val hStr = formatCssLength(size.height)
        return if (hStr != null) "$wStr $hStr" else wStr
    }

    private fun formatCustomPropertyValue(value: CssCustomPropertyValue): String = when (value) {
        is CssCustomPropertyValue.Color -> value.color.toCssRgbaString()
        is CssCustomPropertyValue.Number -> formatCssLength(value.length) ?: "0"
        is CssCustomPropertyValue.GradientVal -> value.gradient.toCssString()
        is CssCustomPropertyValue.FontFamily -> value.fontFamily.resolvedPrimaryName() ?: AlienBootstrapThemeTokens.DEFAULT_FONT_FAMILY
        is CssCustomPropertyValue.Shadow -> value.shadow.shadows.firstOrNull()?.let { s ->
            "${formatCssLength(s.offsetX) ?: "0"} ${formatCssLength(s.offsetY) ?: "0"} ${formatCssLength(s.blurRadius) ?: "0"} ${s.color.toCssRgbaString()}"
        } ?: "none"
        is CssCustomPropertyValue.RawTokens -> value.raw
    }

    private fun resolveContentValue(value: CssContentValue?, node: AlienWidgetNode): String? = when (value) {
        null, CssContentValue.Normal, CssContentValue.None -> null
        is CssContentValue.Text -> value.text
        is CssContentValue.Attr -> node.attributes[value.attributeName] ?: ""
        is CssContentValue.Counter -> ""
    }

    private fun resolveCustomClassGapPx(customClasses: Set<String>): Float? {
        for (cls in customClasses) {
            if (cls.startsWith("gap-")) {
                return when (cls.removePrefix("gap-")) {
                    "0" -> 0f
                    "1" -> 4f
                    "2" -> 8f
                    "3" -> 16f
                    "4" -> 24f
                    "5" -> 48f
                    else -> 8f
                }
            }
        }
        return null
    }

    internal fun parseLengthPx(
        raw: String?,
        fontSizePx: Float,
        percentBasePx: Float?,
        viewportWidthPx: Float = 1280f,
        viewportHeightPx: Float = 800f,
        rootFontSizePx: Float = 16f
    ): Float? {
        if (raw.isNullOrBlank()) return null
        val t = raw.replace("!important", "").trim().lowercase()
        if (t == "0" || t == "0px" || t == "0em" || t == "0rem") return 0f
        if (CssMathEvaluator.isMathFunction(t)) {
            return CssMathEvaluator.evaluateLengthPx(
                expression = t,
                referencePx = percentBasePx ?: 0f,
                rootFontSizePx = rootFontSizePx,
                parentFontSizePx = fontSizePx,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx
            )
        }
        val parsed = CssLength.parse(t)
        if (parsed != null) {
            if (parsed.unit == CssUnit.PERCENT && percentBasePx == null) return null
            return parsed.resolvePx(
                referencePx = percentBasePx ?: 0f,
                rootFontSizePx = rootFontSizePx,
                parentFontSizePx = fontSizePx,
                viewportWidthPx = viewportWidthPx,
                viewportHeightPx = viewportHeightPx
            )
        }
        return t.toFloatOrNull()
    }

    private fun parseBoxShorthandInsets(
        shorthand: String,
        fontSizePx: Float,
        fallback: EdgeInsets
    ): Pair<EdgeInsets, Pair<Boolean, Boolean>> {
        val tokens = CssShadow.tokenizePreservingParens(shorthand.replace("!important", "").trim())
        if (tokens.isEmpty()) return fallback to (false to false)

        val topTok = tokens[0]
        val rightTok = tokens.getOrElse(1) { topTok }
        val bottomTok = tokens.getOrElse(2) { topTok }
        val leftTok = tokens.getOrElse(3) { rightTok }

        val leftAuto = leftTok.equals("auto", ignoreCase = true)
        val rightAuto = rightTok.equals("auto", ignoreCase = true)

        val topPx = parseLengthPx(topTok, fontSizePx, null)?.roundToInt() ?: fallback.top
        val rightPx = if (rightAuto) 0 else (parseLengthPx(rightTok, fontSizePx, null)?.roundToInt() ?: fallback.right)
        val bottomPx = parseLengthPx(bottomTok, fontSizePx, null)?.roundToInt() ?: fallback.bottom
        val leftPx = if (leftAuto) 0 else (parseLengthPx(leftTok, fontSizePx, null)?.roundToInt() ?: fallback.left)

        return EdgeInsets(top = topPx, right = rightPx, bottom = bottomPx, left = leftPx) to (leftAuto to rightAuto)
    }

    private fun parseMixBlendMode(raw: String?): ImageBufferCompositeOperation =
        when (raw?.trim()?.lowercase()) {
            "multiply" -> ImageBufferCompositeOperation.MULTIPLY
            "screen" -> ImageBufferCompositeOperation.SCREEN
            "overlay" -> ImageBufferCompositeOperation.OVERLAY
            "darken" -> ImageBufferCompositeOperation.DARKEN
            "lighten" -> ImageBufferCompositeOperation.LIGHTEN
            "color-dodge" -> ImageBufferCompositeOperation.COLOR_DODGE
            "color-burn" -> ImageBufferCompositeOperation.COLOR_BURN
            "hard-light" -> ImageBufferCompositeOperation.HARD_LIGHT
            "soft-light" -> ImageBufferCompositeOperation.SOFT_LIGHT
            "difference" -> ImageBufferCompositeOperation.DIFFERENCE
            "exclusion" -> ImageBufferCompositeOperation.EXCLUSION
            "hue" -> ImageBufferCompositeOperation.HUE
            "saturation" -> ImageBufferCompositeOperation.SATURATION
            "color" -> ImageBufferCompositeOperation.COLOR
            "luminosity" -> ImageBufferCompositeOperation.LUMINOSITY
            else -> ImageBufferCompositeOperation.SOURCE_OVER
        }

    private fun parseAspectRatio(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.replace("!important", "").trim()
        if ('/' in cleaned) {
            val parts = cleaned.split('/').map { it.trim().toFloatOrNull() }
            val w = parts.getOrNull(0)
            val h = parts.getOrNull(1)
            if (w != null && h != null && w > 0f && h > 0f) {
                return w / h
            }
        }
        return cleaned.toFloatOrNull()?.takeIf { it > 0f }
    }

    private fun isDarkTheme(node: AlienWidgetNode): Boolean {
        var cur: AlienWidgetNode? = node
        while (cur != null) {
            val themeAttr = cur.attributes["data-bs-theme"]?.lowercase()
            if (themeAttr == "dark") return true
            if (themeAttr == "light") return false
            if ("bg-dark" in cur.styleSnapshot.customClasses || cur.styleSnapshot.backgroundType == BootstrapType.DARK) {
                return true
            }
            cur = cur.parent
        }
        return false
    }

    private fun collectCssVariables(
        node: AlienWidgetNode,
        darkTheme: Boolean,
        includeBootstrapDefaults: Boolean = true
    ): Map<String, String> {
        val vars = LinkedHashMap<String, String>()
        if (includeBootstrapDefaults) {
            vars.putAll(
                if (darkTheme) AlienBootstrapThemeTokens.DEFAULT_DARK_CSS_VARIABLES
                else AlienBootstrapThemeTokens.DEFAULT_LIGHT_CSS_VARIABLES
            )
        }
        val lineage = mutableListOf<AlienWidgetNode>()
        var cur: AlienWidgetNode? = node
        while (cur != null) {
            lineage.add(cur)
            cur = cur.parent
        }
        for (i in lineage.indices.reversed()) {
            val anc = lineage[i]
            for ((k, v) in anc.resolvedCustomProperties) {
                vars[k] = v
            }
            for ((k, v) in anc.attributes) {
                if (k.startsWith("--")) {
                    vars[k.lowercase()] = v
                }
            }
            val inlineCustom = anc.inlineComponentStyle?.customProperties.orEmpty()
            for ((k, v) in inlineCustom) {
                vars[k] = formatCustomPropertyValue(v)
            }
        }
        return vars
    }

    private fun resolveActiveSession(node: AlienWidgetNode): AlienRenderSession? {
        var cur: AlienWidgetNode? = node
        while (cur != null) {
            cur.session?.let { return it }
            cur = cur.parent
        }
        return null
    }

    private fun resolveTypeColor(type: BootstrapType, cssVars: Map<String, String>): RgbaColor {
        if (!type.isSemantic) return RgbaColor.TRANSPARENT
        val varName = "--bs-${type.cssSuffix}"
        resolveCssVarColor(varName, cssVars)?.let { return it }
        return AlienBootstrapThemeTokens.baseColorForType(type)
    }

    private fun resolveCssVarColor(varName: String, cssVars: Map<String, String>): RgbaColor? {
        val raw = cssVars[varName] ?: return null
        return RgbaColor.fromCss(raw)
    }

    private fun resolveValueColor(rawValue: String, cssVars: Map<String, String>): RgbaColor? {
        val trimmed = rawValue.replace("!important", "").trim()
        if (trimmed.startsWith("var(") && trimmed.endsWith(")")) {
            val inner = trimmed.removePrefix("var(").removeSuffix(")").split(',').map { it.trim() }
            val varKey = inner.firstOrNull().orEmpty()
            cssVars[varKey]?.let { resolved ->
                RgbaColor.fromCss(resolved)?.let { return it }
            }
            if (inner.size >= 2) {
                return RgbaColor.fromCss(inner[1])
            }
            return null
        }
        return RgbaColor.fromCss(trimmed)
    }

    internal fun extractCssUrl(raw: String): String? {
        val trimmed = raw.replace("!important", "").trim()
        if (trimmed.isEmpty() || trimmed.equals("none", ignoreCase = true)) return null
        val urlMatch = CSS_URL_REGEX.find(trimmed)
        val extracted = (urlMatch?.groupValues?.get(1) ?: trimmed.takeIf { !it.contains("(") })
            ?.trim()
            ?.removeSurrounding("'")
            ?.removeSurrounding("\"")
            ?.trim()
            ?: return null
        if (extracted.isEmpty() || extracted.equals("none", ignoreCase = true)) return null
        return extracted
    }
}
