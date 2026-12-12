# `:extensions:ui:aichat` & `:extensions:ui:aichat:dsl` — Multi-Provider AI Studio Chat, Tools & Provider Setup

> **Navigation**: [**GenericUI Root (`../../README.md`)**](../../README.md) · [**Extensions Index (`../README.md`)**](../README.md) · [**Root Extensions Guide (`../../docs/extensions.md`)**](../../docs/extensions.md) · [**Schema Extension (`../docs/schema.md`)**](../docs/schema.md) · [**Source Sets (`../../docs/sourcesets.md`)**](../../docs/sourcesets.md) · [**Backends (`../../docs/backends.md`)**](../../docs/backends.md) · [**Gradle Plugin (`../../docs/gradle-plugin.md`)**](../../docs/gradle-plugin.md)

`:extensions:ui:aichat` is a **Single Consolidated KMP Project** (`src/commonMain` across all GenericUI targets) built atop `:common`, `:extensions:data:schema`, and KNode's `:extensions:aitooling` + `:extensions:schema`. It renders KNode's headless `AiLiveChatSession<TContext>`, `LmStudioAiClient`, `ContextualToolRegistry`, and `AiToolingSettingsSchema` (`"knode.aitooling.settings"`) across all 10 GenericUI backends.

---

## 1. Architecture & Multi-Provider Streaming

```mermaid
flowchart TD
    Container["AiChatContainer / aiChat { ... }<br/>(TitleBar Actions, Unconfigured CTA, Quick Chips, AiReasoningControls)"]
    Setup["AiProviderSetupPanel & AiProviderSetupModal<br/>(SchemaForm over AiToolingSettingsSchema + Test Connection + Google OAuth)"]
    Profile["AiProviderProfile<br/>(ConfigDirectoryAiConfigStorage + SecureCredentialStoreAiSecretStore / PlainConfigSecretStore)"]
    Session["AiLiveChatSession&lt;TContext&gt;<br/>(AiLiveChatSessionListener, Tool Loop ≤ 8, Abort Controller)"]
    Client["LmStudioAiClient&lt;AiStreamClientHostContext&gt;<br/>(OpenAI, Claude, Gemini, Gemini OAuth, Grok, LM Studio, Custom Targets)"]
    Views["Timeline Views<br/>(AiChatMessageView + AiChatReasoningAccordion + AiChatToolCallCard + MarkdownView)"]

    Container --> Setup
    Setup --> Profile
    Container --> Session
    Profile --> Client
    Session --> Client
    Session --> Views
```

### Supported `ProviderType` Wire IDs (`knode.aitooling`)
| `ProviderType` | Wire ID | Protocol / Notes |
| :--- | :--- | :--- |
| `LM_STUDIO` | `lmstudio` | OpenAI-compatible local server (default `http://localhost:1234`) |
| `OPENAI` | `openai` | OpenAI Chat Completions + reasoning effort |
| `CLAUDE` | `claude` | Anthropic Messages API + thinking budget |
| `GEMINI` | `gemini` | Google Gemini API key streaming |
| `GEMINI_GOOGLE_ONE` | `gemini-googleone` | Google Gemini via `GoogleOAuthManager` PKCE OAuth tokens |
| `GROK` | `grok` | xAI Grok OpenAI-compatible streaming |
| `CUSTOM_OPENAI` | `custom-openai` | Configurable custom OpenAI-compatible targets |
| `CUSTOM_CLAUDE` | `custom-claude` | Configurable custom Anthropic-compatible targets |

---

## 2. Schema-Driven Setup UI & OS Secure Credential Storage

`AiProviderProfile(profileId, appName)` binds KNode `ConfigManager` to:
- **`ConfigDirectoryAiConfigStorage`**: stores non-secret configuration JSON in `ConfigDirectory(appName, "aichat/$profileId")`.
- **`SecureCredentialStoreAiSecretStore`**: routes all `secret = true` fields (API keys and OAuth tokens) into `SecureCredentialStore("$appName.aichat.$profileId")` when `SecureCredentialStore.isAvailable == true` (Windows Credential Manager, Apple Keychain, Android Keystore, Linux `libsecret`), falling back to `PlainConfigSecretStore` on Swing, Curses-JVM, and Web.

`AiProviderSetupPanel` (and `AiProviderSetupModal`) renders `AiToolingSettingsSchema.objectSchema` directly via `:extensions:data:schema`'s **`SchemaForm`** — there are no hand-built provider, key, URL, or model fields. It adds:
- A visible **secure-storage status badge** and warning `Alert` when keys are stored in plain config JSON (`!profile.isUsingSecureStorage`).
- **Save** and **Reset** persistence actions.
- **Test Connection** (runs one minimal `AiReasoningMode.NONE` streamed prompt against `LmStudioAiClient`).
- **Sign in with Google** (shown only when `GoogleOAuthClientCredentials` is supplied, invoking `GoogleOAuthManager`).

When `AiChatContainer` has no configured provider, it displays a **"Configure AI provider"** CTA banner opening `AiProviderSetupModal` instead of returning canned replies.

---

## 3. Single-Placement `TitleBar` Action Buttons (`bindHeaderActionsToTitleBar`)

`AiChatContainer` provides three header action buttons (`⚙️ AI Provider`, `🧰 Tools`, and `🗑️ Clear` via `headerActionButtons: List<Button>`). Calling `bindHeaderActionsToTitleBar(titleBar, capabilities)` embeds them directly into `titleBar` when `capabilities.canEmbedComponentsInTitleBar == true` and keeps/restores them in `headerToolbar` otherwise — guaranteed to render only once.

---

## 4. Gradle Plugin Configuration

Enabling `aiChat()` in the [GenericUI Gradle Plugin (`../../docs/gradle-plugin.md`)](../../docs/gradle-plugin.md) configures `:extensions:ui:aichat`, `:extensions:data:schema`, KNode `:extensions:aitooling` + `:extensions:schema`, and (when `dsl()` is active) `:extensions:ui:aichat:dsl`:

```kotlin
plugins {
    id("com.nexustools.genericui")
}

genericui {
    backends {
        allExceptSwing()
    }
    extensions {
        dsl()
        aiChat()
    }
}
```

---

## 5. Core API Reference

| Class / Object / Enum | Package | Description & Key Members |
| :--- | :--- | :--- |
| `AiProviderProfile` | `ext.aichat` | Scoped profile binding `ConfigManager`, `ConfigDirectoryAiConfigStorage`, and `SecureCredentialStoreAiSecretStore` / `PlainConfigSecretStore`; exposes `isUsingSecureStorage`, `isConfigured()`, `loadConfig()`, `saveConfig()`, `createClient()`. |
| `AiProviderSetupPanel` / `AiProviderSetupModal` | `ext.aichat` | `Composite` & `Modal` rendering `AiToolingSettingsSchema.objectSchema` through `SchemaForm`, with Save, Reset, Test Connection, optional Google OAuth sign-in, and secure-storage warning indicator. |
| `GoogleOAuthClientCredentials` | `ext.aichat` | Host-supplied `clientId`, `clientSecret`, `redirectPort`, `webStartUrl`. |
| `AiChatContainer` | `ext.aichat` | Full AI Studio chat UI wrapping `AiLiveChatSession<*>`, `AiReasoningControls`, unconfigured CTA, quick prompt chips, `TitleBar` action binding, and streaming timeline. |
| `AiReasoningControls` | `ext.aichat` | `Composite` combining a Fast Send `ToggleButton` (`AiReasoningMode.NONE`) with a reasoning-level `Select` built from `DEFAULT_REASONING_LEVEL_OPTIONS`. |
| `AiChatMessageView` | `ext.aichat` | Renders `AiChatTimelineEntry` / `AiChatMessage` with role badge, `AiChatMarkdownFormatter` + `MarkdownView`, `AiChatCodeBlockRenderer`, `AiChatReasoningAccordion`, and `AiChatToolCallCard`. |
| `AiChatToolCallCard` | `ext.aichat` | Displays live/completed tool status labels, partial-JSON argument `Badge` pills, decoded `previewBase64` snapshots via `ImageSource.fromBytes`, and expandable JSON inspector. |
| `AiChatReasoningAccordion` | `ext.aichat` | Collapsible `<think>` / reasoning accordion with live token count and mode indicator. |
| `aiChat` / `aiChatContainer` / `aiProviderSetupPanel` | `ext.aichat.dsl` | Declarative DSL builders in `:extensions:ui:aichat:dsl` configured via `AiChatDslConfigScope` (`provider`, `config`, `systemPrompt`, `welcomeMessage`, `reasoning`, `quickPrompt`, `tool`, `aiTool`, `tools`, `onPromptExecuted`). |

---

## 6. Imperative & DSL Examples

```kotlin
import com.nexustools.genericui.ext.aichat.AiChatContainer
import com.nexustools.genericui.ext.aichat.AiProviderProfile
import com.nexustools.genericui.ext.aichat.AiQuickPromptChip
import com.nexustools.genericui.ext.aichat.GoogleOAuthClientCredentials
import com.nexustools.knode.aitooling.tools.ContextualToolRegistry
import com.nexustools.knode.aitooling.tools.Tool

fun createAssistantChat(): AiChatContainer {
    val profile = AiProviderProfile(profileId = "studio", appName = "MyApp")
    val tools = ContextualToolRegistry<Unit>().apply {
        registerTool(
            Tool(
                name = "inspect_status",
                description = "Returns the current workspace status.",
                executor = { _, _ -> """{"ready":true}""" }
            )
        )
    }
    return AiChatContainer(
        profile = profile,
        toolRegistry = tools,
        googleOAuthCredentials = GoogleOAuthClientCredentials(
            clientId = "your-client-id",
            clientSecret = "your-client-secret"
        ),
        width = 440,
        height = 820
    ).apply {
        welcomeMessageMarkdown = "### Welcome to AI Studio\nConfigure a provider or run a quick prompt."
        setQuickPromptChips(
            listOf(AiQuickPromptChip("Inspect", "Call inspect_status and summarize."))
        )
        resetToWelcomeMessage()
    }
}
```

```kotlin
import com.nexustools.genericui.ext.aichat.dsl.aiChat
import com.nexustools.genericui.ext.dsl.buildDiv
import com.nexustools.knode.aitooling.config.ProviderType
import com.nexustools.knode.aitooling.providers.AiReasoningLevel

val drawer = buildDiv(classes = "h-100") {
    aiChat(profileId = "studio", appName = "MyApp", width = 440, height = 840) {
        provider(type = ProviderType.LM_STUDIO, baseUrl = "http://localhost:1234", model = "local-model")
        systemPrompt("You are a helpful engineering assistant.")
        welcomeMessage("Ask a question or invoke a tool.")
        reasoning(level = AiReasoningLevel.MEDIUM, fastSend = false, showControls = true)
        quickPrompt(id = "ping", label = "Ping", prompt = "Run ping_tool.", icon = "⚡")
        tool(name = "ping_tool", description = "Pings the local workspace") { """{"ok":true}""" }
    }
}
```
