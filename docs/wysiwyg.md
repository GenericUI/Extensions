# `:extensions:ui:wysiwyg` & `:extensions:ui:wysiwyg:dsl` — Pure-GenericUI Rich Text & Programmatic Styled Editor

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**CodeEditor (`codeeditor.md`)**](codeeditor.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md) · [**DSL Guide (`dsl.md`)**](dsl.md)

`:extensions:ui:wysiwyg` (`com.nexustools.genericui.ext.wysiwyg`) is a **Single Consolidated KMP Project** depending **strictly on `:common`** (zero `Canvas2D`, `ImageProcessing`, `Overlay`, `Alien`, or `Gpu` dependencies). It delivers both a single-line programmatically decorated field (**`WysiwygField`**) and a virtualized multi-line rich-text/code editor (**`WysiwygEditor`**) plus **`WysiwygToolbar`**, HTML/Markdown codecs, undo/redo transactions, and inline/block embedded GenericUI components across all **10 backends**.

---

## 1. Core Components & Architecture

- **`WysiwygField : Composite`**: Single-line WYSIWYG / syntax-decorated input (ideal for browser Omnibox URL bars, regex/SQL fields, and `@mention` inputs) layering a `DisplayRow` (`HStack`) and `StyledTextField` inside a `LayeredContainer`, supporting `WysiwygFocusStyleMode.PLAIN_ON_FOCUS` and `LIVE_STYLED_OVERLAY`.
- **`WysiwygEditor : Composite`**: Multi-line document & code-surface editor powered by `LazyColumn` (in `WysiwygEditMode.PROGRAMMATIC_STYLED` for virtualized 100k-line code editing) or `ScrollView` + `VStack` (in `WysiwygEditMode.USER_STYLED` for rich documents with headings, lists, blockquotes, tables, and embedded GenericUI widgets), paired with an OS IME proxy (`imeProxyField`).
- **`WysiwygToolbar`**: Rich-text formatting toolbar bound to `WysiwygCommandController` (bold, italic, underline, strikethrough, inline code, headings, lists, undo/redo).
- **`WysiwygDocument` & `WysiwygTransaction`**: Structured block/run model (`WysiwygParagraphBlock`, `WysiwygHeadingBlock`, `WysiwygListBlock`, `WysiwygCodeBlock`, `WysiwygQuoteBlock`, `WysiwygTableBlock`, `WysiwygEmbeddedBlock`) with undo/redo history and `WysiwygTextDecorator` span merging (`WysiwygSpanMerger`).
- **Codecs**: `WysiwygHtmlCodec` and `WysiwygMarkdownCodec` for round-trip HTML and Markdown import/export.

---

## 2. Gradle Plugin Configuration

```kotlin
genericui {
    extensions {
        dsl()     // Optional: enables :extensions:ui:wysiwyg:dsl
        wysiwyg() // Enables :extensions:ui:wysiwyg (:common only; zero canvas2d/gpu)
    }
}
```

---

## 3. Imperative & `:dsl` Usage Example

```kotlin
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygEditor
import com.nexustools.genericui.ext.wysiwyg.WysiwygField
import com.nexustools.genericui.ext.wysiwyg.WysiwygFocusStyleMode
import com.nexustools.genericui.ext.wysiwyg.WysiwygToolbar
import com.nexustools.genericui.ext.wysiwyg.dsl.wysiwygEditor
import com.nexustools.genericui.ext.wysiwyg.dsl.wysiwygField
import com.nexustools.genericui.ext.wysiwyg.dsl.wysiwygToolbar

// Imperative:
val omnibox = WysiwygField(
    initialText = "https://genericui.dev/docs",
    mode = WysiwygEditMode.PROGRAMMATIC_STYLED,
    focusStyleMode = WysiwygFocusStyleMode.PLAIN_ON_FOCUS
)
val editor = WysiwygEditor(initialText = "# Notes\n\nEdit **rich** text.", mode = WysiwygEditMode.USER_STYLED)
val toolbar = WysiwygToolbar(controller = editor.commandController)

// Declarative (:extensions:ui:wysiwyg:dsl):
// container.wysiwygToolbar(editor = editor)
// container.wysiwygEditor(initialText = "Hello", mode = WysiwygEditMode.USER_STYLED)
// container.wysiwygField(placeholder = "Enter URL or filter...")
```
