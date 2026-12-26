package com.nexustools.genericui.ext.fontawesome

import com.nexustools.genericui.exception.GenericUiException
import com.nexustools.genericui.style.font.FontRegistry
import com.nexustools.knode.nulllogger.NullLogger

/**
 * Central catalog for **FontAwesome Free** metadata and glyph definitions, with an explicit hook
 * for consumer-supplied **FontAwesome Pro** override packs via [registerProPack].
 *
 * No proprietary FontAwesome Pro assets are bundled inside GenericUI.
 */
object FontAwesomeCatalog {
    private val logger: NullLogger = NullLogger("genericui:fontawesome:catalog")

    private val freeEntries: Map<String, FontAwesomeIconEntry> = buildFreeCatalog()
    private val registeredFontFamilies: MutableSet<FontAwesomeIconStyle> = mutableSetOf()
    private var activeProPack: FontAwesomeProPack? = null

    /**
     * Number of built-in FontAwesome Free icons available in this catalog.
     */
    val freeIconCount: Int
        get() = freeEntries.size

    /**
     * Currently registered licensed [FontAwesomeProPack], or `null` when operating in Free mode.
     */
    val proPack: FontAwesomeProPack?
        get() = activeProPack

    /**
     * Registers a licensed [FontAwesomeProPack] override and optionally registers any supplied font
     * bytes into [FontRegistry] so Tier 2 glyph rendering can use them immediately.
     */
    fun registerProPack(pack: FontAwesomeProPack, registerFontsInRegistry: Boolean = true) {
        activeProPack = pack
        if (registerFontsInRegistry) {
            for ((style, bytes) in pack.fontBytesByStyle) {
                val family = pack.fontFamilyFor(style)
                FontRegistry.registerEmbeddedFont(family, bytes)
                registeredFontFamilies.add(style)
            }
        }
        logger.info(
            "Registered FontAwesome Pro pack '${pack.packId}' v${pack.version} " +
                "(entries=${pack.iconEntries.size}, pathOverrides=${pack.svgPathOverrides.size}, fonts=${pack.fontBytesByStyle.size})"
        )
    }

    /**
     * Clears the active [FontAwesomeProPack] override and returns to the built-in Free catalog.
     */
    fun clearProPack(unregisterFontsFromRegistry: Boolean = false) {
        val previous = activeProPack
        activeProPack = null
        if (previous != null && unregisterFontsFromRegistry) {
            for (style in previous.fontBytesByStyle.keys) {
                FontRegistry.unregisterEmbeddedFont(previous.fontFamilyFor(style))
                registeredFontFamilies.remove(style)
            }
        }
    }

    /**
     * Registers embedded Free or licensed font bytes for a specific [style] in [FontRegistry].
     */
    fun registerStyleFont(style: FontAwesomeIconStyle, fontBytes: ByteArray, familyOverride: String? = null) {
        val family = familyOverride ?: activeProPack?.fontFamilyFor(style) ?: style.fontFamily
        FontRegistry.registerEmbeddedFont(family, fontBytes)
        registeredFontFamilies.add(style)
    }

    /**
     * Returns `true` if font bytes are currently registered for [style] (either via [FontRegistry],
     * [registerStyleFont], or the active [FontAwesomeProPack]).
     */
    fun isFontAvailable(style: FontAwesomeIconStyle): Boolean {
        val family = activeProPack?.fontFamilyFor(style) ?: style.fontFamily
        if (style in registeredFontFamilies) return true
        if (activeProPack?.hasFontFor(style) == true) return true
        return FontRegistry.getEmbeddedFontBytes(family) != null
    }

    /**
     * Normalizes an icon identifier by trimming whitespace, lowercasing, and stripping an optional `"fa-"` prefix.
     */
    fun normalizeName(name: String): String =
        name.trim().lowercase().removePrefix("fa-")

    /**
     * Looks up an icon entry by [name], consulting the active [FontAwesomeProPack] first and falling
     * back to the built-in FontAwesome Free catalog. Also resolves exact aliases.
     */
    fun find(name: String, style: FontAwesomeIconStyle? = null): FontAwesomeIconEntry? {
        val normalized = normalizeName(name)
        if (normalized.isEmpty()) return null

        val pack = activeProPack
        val baseEntry = pack?.findEntry(normalized)
            ?: freeEntries[normalized]
            ?: pack?.iconEntries?.values?.firstOrNull { normalized in it.aliases }
            ?: freeEntries.values.firstOrNull { normalized in it.aliases }
            ?: return null

        if (style != null && pack != null) {
            val pathOverride = pack.findSvgPathOverride(baseEntry.name, style)
            if (pathOverride != null) {
                return baseEntry.copy(
                    svgPath = pathOverride,
                    styles = baseEntry.styles + style
                )
            }
        }
        return baseEntry
    }

    /**
     * Resolves an icon entry by [name] or throws a [GenericUiException] if not found.
     */
    fun require(name: String, style: FontAwesomeIconStyle? = null): FontAwesomeIconEntry =
        find(name, style)
            ?: throw GenericUiException("Unknown FontAwesome icon '$name' (style=${style?.name ?: "any"})")

    /**
     * Returns all available icon names across the Free catalog and any registered Pro pack.
     */
    fun allNames(): Set<String> {
        val pack = activeProPack
        return if (pack == null) {
            freeEntries.keys
        } else {
            freeEntries.keys + pack.iconEntries.keys
        }
    }

    /**
     * Searches icons matching [query] and optionally filtered by [style].
     */
    fun search(query: String, style: FontAwesomeIconStyle? = null): List<FontAwesomeIconEntry> {
        val merged = linkedMapOf<String, FontAwesomeIconEntry>()
        merged.putAll(freeEntries)
        activeProPack?.iconEntries?.let { merged.putAll(it) }
        return merged.values.filter { entry ->
            entry.matches(query) && (style == null || style in entry.styles)
        }
    }

    private fun buildFreeCatalog(): Map<String, FontAwesomeIconEntry> {
        val solidAndRegular = setOf(FontAwesomeIconStyle.SOLID, FontAwesomeIconStyle.REGULAR)
        val solidOnly = setOf(FontAwesomeIconStyle.SOLID)
        val brandsOnly = setOf(FontAwesomeIconStyle.BRANDS)

        val entries = listOf(
            FontAwesomeIconEntry(
                name = "house",
                codepoint = 0xF015,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M288 32L32 256H112V480H240V336H336V480H464V256H544Z",
                aliases = setOf("home"),
                tags = setOf("building", "main", "start", "navigation")
            ),
            FontAwesomeIconEntry(
                name = "magnifying-glass",
                codepoint = 0xF002,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M208 48L296 64L352 128L368 208L352 288L312 336L464 448L432 480L280 368L208 384L128 368L64 304L48 208L64 128L128 64Z M208 112L152 128L112 168L112 248L152 304L208 320L264 304L304 248L304 168L264 128Z",
                aliases = setOf("search"),
                tags = setOf("find", "lookup", "zoom", "filter")
            ),
            FontAwesomeIconEntry(
                name = "user",
                codepoint = 0xF007,
                styles = solidAndRegular,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M224 48L288 64L320 128L304 192L256 240L192 240L144 192L128 128L160 64Z M80 464L96 368L144 304L224 288L304 304L352 368L368 464Z",
                aliases = setOf("person", "account"),
                tags = setOf("profile", "avatar", "member")
            ),
            FontAwesomeIconEntry(
                name = "gear",
                codepoint = 0xF013,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M224 32H288L304 96L368 120L424 88L464 128L432 184L456 248L512 264V328L456 344L432 408L464 464L424 504L368 472L304 496L288 512H224L208 496L144 472L88 504L48 464L80 408L56 344L0 328V264L56 248L80 184L48 128L88 88L144 120L208 96Z M256 176L192 208L176 288L224 352H288L336 288L320 208Z",
                aliases = setOf("cog", "settings"),
                tags = setOf("preferences", "options", "config")
            ),
            FontAwesomeIconEntry(
                name = "check",
                codepoint = 0xF00C,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M416 112L176 384L32 240L80 192L176 288L368 64Z",
                aliases = setOf("checkmark", "done"),
                tags = setOf("accept", "confirm", "ok", "tick")
            ),
            FontAwesomeIconEntry(
                name = "xmark",
                codepoint = 0xF00D,
                styles = solidOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M64 96L192 224L320 96L368 144L240 272L368 400L320 448L192 320L64 448L16 400L144 272L16 144Z",
                aliases = setOf("times", "close", "remove"),
                tags = setOf("cancel", "delete", "dismiss")
            ),
            FontAwesomeIconEntry(
                name = "plus",
                codepoint = 0xF067,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M192 64H256V224H416V288H256V448H192V288H32V224H192Z",
                aliases = setOf("add"),
                tags = setOf("create", "new", "expand")
            ),
            FontAwesomeIconEntry(
                name = "minus",
                codepoint = 0xF068,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M32 224H416V288H32Z",
                aliases = setOf("subtract"),
                tags = setOf("collapse", "hide", "remove")
            ),
            FontAwesomeIconEntry(
                name = "star",
                codepoint = 0xF005,
                styles = solidAndRegular,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M288 16L368 176L544 200L416 320L448 496L288 416L128 496L160 320L32 200L208 176Z",
                aliases = setOf("favorite"),
                tags = setOf("rating", "bookmark", "award")
            ),
            FontAwesomeIconEntry(
                name = "heart",
                codepoint = 0xF004,
                styles = solidAndRegular,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 464L64 272L48 176L96 96L176 80L256 144L336 80L416 96L464 176L448 272Z",
                aliases = setOf("like", "love"),
                tags = setOf("favorite", "health")
            ),
            FontAwesomeIconEntry(
                name = "bell",
                codepoint = 0xF0F3,
                styles = solidAndRegular,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M224 32L288 80L336 160L352 320L416 384H32L96 320L112 160L160 80Z M160 416H288L256 480H192Z",
                aliases = setOf("notification"),
                tags = setOf("alert", "reminder", "alarm")
            ),
            FontAwesomeIconEntry(
                name = "play",
                codepoint = 0xF04B,
                styles = solidOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M64 48L352 256L64 464Z",
                aliases = setOf("start"),
                tags = setOf("media", "audio", "video", "resume")
            ),
            FontAwesomeIconEntry(
                name = "pause",
                codepoint = 0xF04C,
                styles = solidOnly,
                viewBoxWidth = 320,
                viewBoxHeight = 512,
                svgPath = "M48 64H128V448H48Z M192 64H272V448H192Z",
                aliases = emptySet(),
                tags = setOf("media", "audio", "video", "hold")
            ),
            FontAwesomeIconEntry(
                name = "stop",
                codepoint = 0xF04D,
                styles = solidOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M48 80H336V432H48Z",
                aliases = emptySet(),
                tags = setOf("media", "halt", "square")
            ),
            FontAwesomeIconEntry(
                name = "trash",
                codepoint = 0xF1F8,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M160 32H288L312 80H416V128H32V80H136Z M80 160H368L344 480H104Z",
                aliases = setOf("delete", "bin"),
                tags = setOf("remove", "discard", "garbage")
            ),
            FontAwesomeIconEntry(
                name = "pen",
                codepoint = 0xF304,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M368 48L464 144L176 432L48 464L80 336Z",
                aliases = setOf("edit", "pencil"),
                tags = setOf("write", "modify", "update")
            ),
            FontAwesomeIconEntry(
                name = "download",
                codepoint = 0xF019,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M224 32H288V240H368L256 368L144 240H224Z M48 384H464V464H48Z",
                aliases = setOf("save"),
                tags = setOf("export", "arrow", "import")
            ),
            FontAwesomeIconEntry(
                name = "upload",
                codepoint = 0xF093,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 32L368 160H288V352H224V160H144Z M48 384H464V464H48Z",
                aliases = emptySet(),
                tags = setOf("share", "arrow", "publish")
            ),
            FontAwesomeIconEntry(
                name = "folder",
                codepoint = 0xF07B,
                styles = solidAndRegular,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M32 64H208L256 128H480V448H32Z",
                aliases = setOf("directory"),
                tags = setOf("files", "storage", "project")
            ),
            FontAwesomeIconEntry(
                name = "file",
                codepoint = 0xF15B,
                styles = solidAndRegular,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M48 32H240L336 128V480H48Z M224 64V144H304Z",
                aliases = setOf("document"),
                tags = setOf("page", "paper", "note")
            ),
            FontAwesomeIconEntry(
                name = "bars",
                codepoint = 0xF0C9,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M32 96H416V160H32Z M32 224H416V288H32Z M32 352H416V416H32Z",
                aliases = setOf("menu", "hamburger"),
                tags = setOf("navigation", "list", "drawer")
            ),
            FontAwesomeIconEntry(
                name = "arrow-left",
                codepoint = 0xF060,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M224 64L272 112L160 224H416V288H160L272 400L224 448L32 256Z",
                aliases = setOf("back"),
                tags = setOf("previous", "navigation", "direction")
            ),
            FontAwesomeIconEntry(
                name = "arrow-right",
                codepoint = 0xF061,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M224 64L416 256L224 448L176 400L288 288H32V224H288L176 112Z",
                aliases = setOf("forward", "next"),
                tags = setOf("navigation", "direction")
            ),
            FontAwesomeIconEntry(
                name = "circle-info",
                codepoint = 0xF05A,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 32L416 96L480 256L416 416L256 480L96 416L32 256L96 96Z M232 144H280V192H232Z M232 224H280V368H232Z",
                aliases = setOf("info", "info-circle"),
                tags = setOf("help", "details", "about")
            ),
            FontAwesomeIconEntry(
                name = "triangle-exclamation",
                codepoint = 0xF071,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 32L496 464H16Z M232 176H280V320H232Z M232 352H280V400H232Z",
                aliases = setOf("warning", "exclamation-triangle"),
                tags = setOf("alert", "caution", "danger")
            ),
            FontAwesomeIconEntry(
                name = "lock",
                codepoint = 0xF023,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M128 192V128L160 64L224 32L288 64L320 128V192H384V480H64V192Z M176 192H272V128L256 96H192L176 128Z",
                aliases = setOf("secure"),
                tags = setOf("security", "password", "private")
            ),
            FontAwesomeIconEntry(
                name = "github",
                codepoint = 0xF09B,
                styles = brandsOnly,
                viewBoxWidth = 496,
                viewBoxHeight = 512,
                svgPath = "M248 32L400 88L464 256L400 416L296 472V384L264 344L344 312L368 232L344 168L352 104L296 136H200L144 104L152 168L128 232L152 312L232 344L200 384V472L96 416L32 256L96 88Z",
                aliases = emptySet(),
                tags = setOf("brand", "git", "code", "repository")
            ),
            FontAwesomeIconEntry(
                name = "android",
                codepoint = 0xF17B,
                styles = brandsOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M128 192H448V384H128Z M160 176L192 96L288 64L384 96L416 176Z",
                aliases = emptySet(),
                tags = setOf("brand", "mobile", "os")
            ),
            FontAwesomeIconEntry(
                name = "apple",
                codepoint = 0xF179,
                styles = brandsOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M256 32L240 112L176 128L192 48Z M192 144L272 128L336 176L304 256L352 352L288 464L224 448L192 464L128 464L64 352L48 240L112 144Z",
                aliases = emptySet(),
                tags = setOf("brand", "macos", "ios")
            ),
            FontAwesomeIconEntry(
                name = "hammer",
                codepoint = 0xF6E3,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M352 32L528 208L464 272L288 96Z M296 152L360 216L112 464L48 400Z",
                aliases = emptySet(),
                tags = setOf("build", "tool", "mallet", "construct")
            ),
            FontAwesomeIconEntry(
                name = "bug",
                codepoint = 0xF188,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M192 144H320L368 208V368L312 464H200L144 368V208Z M192 112L216 48H296L320 112Z M192 48L144 16L128 40L176 72Z M320 48L368 16L384 40L336 72Z M48 160H144V192H48Z M32 272H128V304H32Z M48 384H144V416H48Z M368 160H464V192H368Z M384 272H480V304H384Z M368 384H464V416H368Z",
                aliases = emptySet(),
                tags = setOf("debug", "insect", "error", "issue")
            ),
            FontAwesomeIconEntry(
                name = "rocket",
                codepoint = 0xF135,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M464 48L432 208L320 320L192 192L304 80Z M192 192H96L48 272H144Z M320 320V416L240 464V368Z M144 320L192 368L80 432Z M320 144L288 176L320 208L352 176Z",
                aliases = emptySet(),
                tags = setOf("launch", "deploy", "release", "space")
            ),
            FontAwesomeIconEntry(
                name = "wand-magic-sparkles",
                codepoint = 0xE2CA,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M448 32L512 96L128 480L64 416Z M144 48L168 112L232 136L168 160L144 224L120 160L56 136L120 112Z M464 256L488 312L544 336L488 360L464 416L440 360L384 336L440 312Z M304 32L320 72L360 88L320 104L304 144L288 104L248 88L288 72Z",
                aliases = setOf("magic"),
                tags = setOf("wizard", "generate", "effects", "sparkle")
            ),
            FontAwesomeIconEntry(
                name = "folder-open",
                codepoint = 0xF07C,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M32 64H208L256 128H464V208H128L32 384Z M144 240H544L464 448H32Z",
                aliases = emptySet(),
                tags = setOf("directory", "files", "browse", "project")
            ),
            FontAwesomeIconEntry(
                name = "layer-group",
                codepoint = 0xF5FD,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M288 32L544 144L288 256L32 144Z M32 240L104 208L288 288L472 208L544 240L288 352Z M32 336L104 304L288 384L472 304L544 336L288 448Z",
                aliases = setOf("layers"),
                tags = setOf("stack", "depth", "design", "ui")
            ),
            FontAwesomeIconEntry(
                name = "up-right-from-square",
                codepoint = 0xF35D,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M48 96H224V160H112V400H352V288H416V464H48Z M320 48H464V192H400V152L240 312L192 264L352 104H320Z",
                aliases = setOf("external-link-alt"),
                tags = setOf("open", "export", "link", "external")
            ),
            FontAwesomeIconEntry(
                name = "code-branch",
                codepoint = 0xF126,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M64 144H128V368H64Z M128 288H256L320 224V144H384V256L288 352H128Z M32 80L96 32L160 80V144L96 192L32 144Z M32 368L96 320L160 368V432L96 480L32 432Z M288 80L352 32L416 80V144L352 192L288 144Z",
                aliases = setOf("branch", "git"),
                tags = setOf("version", "control", "fork", "merge")
            ),
            FontAwesomeIconEntry(
                name = "circle-play",
                codepoint = 0xF144,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 32L416 96L480 256L416 416L256 480L96 416L32 256L96 96Z M208 160V352L368 256Z",
                aliases = setOf("play-circle"),
                tags = setOf("media", "video", "start", "run")
            ),
            FontAwesomeIconEntry(
                name = "puzzle-piece",
                codepoint = 0xF12E,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M192 96L224 48H288L320 96V128H416V224L464 240V304L416 320V448H288L272 400H208L192 448H64V320L112 304V240L64 224V128H192Z",
                aliases = setOf("plugin", "extension"),
                tags = setOf("module", "addon", "jigsaw", "component")
            ),
            FontAwesomeIconEntry(
                name = "mobile-screen-button",
                codepoint = 0xF3CD,
                styles = solidOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M64 32H320V480H64Z M112 80V368H272V80Z M168 408V440H216V408Z",
                aliases = setOf("mobile-alt"),
                tags = setOf("phone", "device", "smartphone", "ios", "android")
            ),
            FontAwesomeIconEntry(
                name = "gamepad",
                codepoint = 0xF11B,
                styles = solidOnly,
                viewBoxWidth = 640,
                viewBoxHeight = 512,
                svgPath = "M128 96H512L608 288L544 416L432 352H208L96 416L32 288Z M128 216V248H176V296H208V248H256V216H208V168H176V216Z M432 176V208H464V176Z M480 232V264H512V232Z M384 232V264H416V232Z M432 288V320H464V288Z",
                aliases = setOf("controller"),
                tags = setOf("game", "play", "joystick", "console")
            ),
            FontAwesomeIconEntry(
                name = "robot",
                codepoint = 0xF544,
                styles = solidOnly,
                viewBoxWidth = 640,
                viewBoxHeight = 512,
                svgPath = "M128 128H512V448H128Z M296 32H344V128H296Z M64 224H128V352H64Z M512 224H576V352H512Z M208 224V288H272V224Z M368 224V288H432V224Z M224 344V384H416V344Z",
                aliases = setOf("bot", "ai"),
                tags = setOf("automation", "assistant", "machine", "android")
            ),
            FontAwesomeIconEntry(
                name = "cube",
                codepoint = 0xF1B2,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 32L456 144L256 248L56 144Z M48 176L240 276V480L48 376Z M464 176L272 276V480L464 376Z",
                aliases = setOf("box", "3d"),
                tags = setOf("model", "mesh", "object", "package")
            ),
            FontAwesomeIconEntry(
                name = "cubes",
                codepoint = 0xF1B3,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M288 32L384 80L288 128L192 80Z M184 96L280 144V240L184 192Z M392 96L296 144V240L392 192Z M144 256L240 304L144 352L48 304Z M40 320L136 368V464L40 416Z M248 320L152 368V464L248 416Z M432 256L528 304L432 352L336 304Z M328 320L424 368V464L328 416Z M536 320L440 368V464L536 416Z",
                aliases = setOf("blocks", "boxes"),
                tags = setOf("3d", "models", "modules", "group")
            ),
            FontAwesomeIconEntry(
                name = "video",
                codepoint = 0xF03D,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M32 96H368V416H32Z M400 208L544 112V400L400 304Z",
                aliases = setOf("camera", "movie"),
                tags = setOf("media", "record", "film", "stream")
            ),
            FontAwesomeIconEntry(
                name = "lightbulb",
                codepoint = 0xF0EB,
                styles = solidOnly,
                viewBoxWidth = 384,
                viewBoxHeight = 512,
                svgPath = "M192 32L304 80L352 192L304 288L272 352H112L80 288L32 192L80 80Z M128 384H256V432H128Z M144 448H240L216 480H168Z",
                aliases = setOf("idea", "lamp"),
                tags = setOf("tip", "insight", "light", "energy")
            ),
            FontAwesomeIconEntry(
                name = "image",
                codepoint = 0xF03E,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M32 64H480V448H32Z M80 112V400H432V112Z M128 160H192V224H128Z M96 384L176 288L224 336L320 208L416 384Z",
                aliases = setOf("photo", "picture"),
                tags = setOf("media", "gallery", "graphics", "texture")
            ),
            FontAwesomeIconEntry(
                name = "bone",
                codepoint = 0xF5D7,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M112 112L176 160V208H400V160L464 112L528 160L496 256L528 352L464 400L400 352V304H176V352L112 400L48 352L80 256L48 160Z",
                aliases = setOf("skeleton"),
                tags = setOf("rig", "animation", "anatomy", "joint")
            ),
            FontAwesomeIconEntry(
                name = "volume-high",
                codepoint = 0xF028,
                styles = solidOnly,
                viewBoxWidth = 640,
                viewBoxHeight = 512,
                svgPath = "M32 176H144L288 64V448L144 336H32Z M368 144L416 192V320L368 368L336 336L376 296V216L336 176Z M464 64L544 144V368L464 448L432 416L504 344V168L432 96Z",
                aliases = setOf("volume-up", "sound"),
                tags = setOf("audio", "speaker", "loud", "music")
            ),
            FontAwesomeIconEntry(
                name = "atom",
                codepoint = 0xF5D2,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M256 208L304 256L256 304L208 256Z M256 32L352 144V368L256 480L160 368V144Z M256 96L208 160V352L256 416L304 352V160Z M32 256L144 160H368L480 256L368 352H144Z M96 256L160 304H352L416 256L352 208H160Z",
                aliases = setOf("physics", "science"),
                tags = setOf("react", "molecule", "particle", "energy")
            ),
            FontAwesomeIconEntry(
                name = "rotate-left",
                codepoint = 0xF2EA,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M128 192L192 256H64V128L112 176L192 96H320L448 224V352L320 480H192L64 352H128L224 416H288L384 320V256L288 160H224Z",
                aliases = setOf("undo"),
                tags = setOf("history", "revert", "back", "arrow")
            ),
            FontAwesomeIconEntry(
                name = "rotate-right",
                codepoint = 0xF2F9,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M384 192L320 256H448V128L400 176L320 96H192L64 224V352L192 480H320L448 352H384L288 416H224L128 320V256L224 160H288Z",
                aliases = setOf("redo"),
                tags = setOf("history", "repeat", "forward", "arrow")
            ),
            FontAwesomeIconEntry(
                name = "toggle-on",
                codepoint = 0xF205,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M160 96H416L544 192V320L416 416H160L32 320V192Z M416 160L320 208V304L416 352L496 304V208Z",
                aliases = setOf("switch-on"),
                tags = setOf("enabled", "active", "boolean", "settings")
            ),
            FontAwesomeIconEntry(
                name = "toggle-off",
                codepoint = 0xF204,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M160 96H416L544 192V320L416 416H160L32 320V192Z M160 152L96 208V304L160 360H416L480 304V208L416 152Z M160 184L224 224V288L160 328L112 288V224Z",
                aliases = setOf("switch-off"),
                tags = setOf("disabled", "inactive", "boolean", "settings")
            ),
            FontAwesomeIconEntry(
                name = "chevron-down",
                codepoint = 0xF078,
                styles = solidOnly,
                viewBoxWidth = 512,
                viewBoxHeight = 512,
                svgPath = "M64 160L128 112L256 272L384 112L448 160L256 400Z",
                aliases = emptySet(),
                tags = setOf("arrow", "expand", "collapse", "dropdown")
            ),
            FontAwesomeIconEntry(
                name = "chevron-right",
                codepoint = 0xF054,
                styles = solidOnly,
                viewBoxWidth = 320,
                viewBoxHeight = 512,
                svgPath = "M80 64L128 32L288 256L128 480L80 448L208 256Z",
                aliases = emptySet(),
                tags = setOf("arrow", "next", "expand", "navigation")
            ),
            FontAwesomeIconEntry(
                name = "eye",
                codepoint = 0xF06E,
                styles = solidOnly,
                viewBoxWidth = 576,
                viewBoxHeight = 512,
                svgPath = "M288 96L448 160L544 256L448 352L288 416L128 352L32 256L128 160Z M288 160L192 208V304L288 352L384 304V208Z M288 208L336 256L288 304L240 256Z",
                aliases = setOf("visible", "show"),
                tags = setOf("view", "watch", "preview", "reveal")
            ),
            FontAwesomeIconEntry(
                name = "eye-slash",
                codepoint = 0xF070,
                styles = solidOnly,
                viewBoxWidth = 640,
                viewBoxHeight = 512,
                svgPath = "M320 96L480 160L576 256L480 352L320 416L160 352L64 256L160 160Z M320 160L224 208V304L320 352L416 304V208Z M96 48L576 432L544 480L64 96Z",
                aliases = setOf("hidden", "hide"),
                tags = setOf("invisible", "private", "mask", "blind")
            ),
            FontAwesomeIconEntry(
                name = "border-all",
                codepoint = 0xF84C,
                styles = solidOnly,
                viewBoxWidth = 448,
                viewBoxHeight = 512,
                svgPath = "M32 64H416V448H32Z M80 112V232H200V112Z M248 112V232H368V112Z M80 280V400H200V280Z M248 280V400H368V280Z",
                aliases = setOf("grid", "table"),
                tags = setOf("wireframe", "layout", "cells", "bounds")
            )
        )

        return entries.associateBy { it.name }
    }
}
