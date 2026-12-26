import java.security.MessageDigest
import java.util.Base64
import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.nexustools.knode.jest")
}

kotlin {
    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    android {
        namespace = "com.nexustools.genericui.extensions.media"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTestBuilder {
            sourceSetTreeName = "jest"
        }.configure {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
        }

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    iosArm64()
    iosSimulatorArm64()

    macosArm64 {
        binaries.all {
            linkerOpts("-framework", "Network")
        }
    }

    mingwX64 {
        binaries.all {
            linkerOpts("-lole32", "-lcomdlg32", "-lgdi32", "-luser32", "-lmsimg32", "-lwinmm")
        }
    }

    linuxX64()
    linuxArm64()

    js {
        browser()
        nodejs()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        nodejs()
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":common"))
                api(project(":extensions:media:mediacontrols"))
                api(project(":extensions:data:schema"))
                api("com.nexustools.knode.extensions:schema:0.1.0-SNAPSHOT")
                api(libs.kotlinx.coroutines.core)
            }
        }

        val systemMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }

        val jvmMain by getting {
            dependsOn(systemMain)
            dependencies {
                api(project(":desktop"))
                api(project(":jvm"))
                api(libs.vlcj)
                implementation(libs.kotlinx.coroutinesSwing)
            }
        }

        val appleMain by creating {
            dependsOn(systemMain)
            dependencies {
                api(project(":apple"))
            }
        }

        val nativeDesktopMain by creating {
            dependsOn(systemMain)
            dependencies {
                api(project(":desktop"))
            }
        }

        val mingwMain = maybeCreate("mingwMain").apply {
            dependsOn(nativeDesktopMain)
        }

        val mingwX64Main by getting {
            dependsOn(mingwMain)
        }

        val macosMain = maybeCreate("macosMain").apply {
            dependsOn(nativeDesktopMain)
            dependsOn(appleMain)
            dependencies {
                api(project(":apple"))
            }
        }

        val macosArm64Main by getting {
            dependsOn(macosMain)
        }

        val linuxMain = maybeCreate("linuxMain").apply {
            dependsOn(nativeDesktopMain)
        }

        val linuxX64Main by getting {
            dependsOn(linuxMain)
        }

        val linuxArm64Main by getting {
            dependsOn(linuxMain)
        }

        val mobileMain by creating {
            dependsOn(systemMain)
            dependencies {
                api(project(":mobile"))
            }
        }

        val androidMain by getting {
            dependsOn(mobileMain)
            dependencies {
                api(project(":jvm"))
                implementation(libs.androidx.media3.common)
                implementation(libs.androidx.media3.datasource)
                implementation(libs.androidx.media3.exoplayer)
                implementation(libs.androidx.media3.exoplayer.hls)
                implementation(libs.androidx.media3.exoplayer.dash)
            }
        }

        val iosMain = maybeCreate("iosMain").apply {
            dependsOn(mobileMain)
            dependsOn(appleMain)
            dependencies {
                api(project(":apple"))
            }
        }

        val iosArm64Main by getting {
            dependsOn(iosMain)
        }

        val iosSimulatorArm64Main by getting {
            dependsOn(iosMain)
        }

        val webMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(project(":web"))
            }
        }

        val jsMain by getting {
            dependsOn(webMain)
        }

        val wasmJsMain by getting {
            dependsOn(webMain)
        }

        val commonJest = maybeCreate("commonJest").apply {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
            }
        }

        val systemJest = maybeCreate("systemJest").apply {
            dependsOn(commonJest)
        }

        val jvmJest = maybeCreate("jvmJest").apply {
            dependsOn(systemJest)
            dependencies {
            }
        }

        val appleJest = maybeCreate("appleJest").apply {
            dependsOn(systemJest)
        }

        val nativeDesktopJest = maybeCreate("nativeDesktopJest").apply {
            dependsOn(systemJest)
        }

        val mingwJest = maybeCreate("mingwJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val mingwX64Jest = maybeCreate("mingwX64Jest").apply {
            dependsOn(mingwJest)
        }

        val macosJest = maybeCreate("macosJest").apply {
            dependsOn(nativeDesktopJest)
            dependsOn(appleJest)
        }

        val macosArm64Jest = maybeCreate("macosArm64Jest").apply {
            dependsOn(macosJest)
        }

        val linuxJest = maybeCreate("linuxJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val linuxX64Jest = maybeCreate("linuxX64Jest").apply {
            dependsOn(linuxJest)
        }

        val linuxArm64Jest = maybeCreate("linuxArm64Jest").apply {
            dependsOn(linuxJest)
        }

        val mobileJest = maybeCreate("mobileJest").apply {
            dependsOn(systemJest)
        }

        val androidJest = maybeCreate("androidJest").apply {
            dependsOn(mobileJest)
            dependencies {
                implementation(project(":tests:android-host-harness"))
            }
        }

        val iosJest = maybeCreate("iosJest").apply {
            dependsOn(mobileJest)
            dependsOn(appleJest)
        }

        val iosArm64Jest = maybeCreate("iosArm64Jest").apply {
            dependsOn(iosJest)
        }

        val iosSimulatorArm64Jest = maybeCreate("iosSimulatorArm64Jest").apply {
            dependsOn(iosJest)
        }

        val webJest = maybeCreate("webJest").apply {
            dependsOn(commonJest)
        }

        val jsJest = maybeCreate("jsJest").apply {
            dependsOn(webJest)
        }

        val wasmJsJest = maybeCreate("wasmJsJest").apply {
            dependsOn(webJest)
        }

        val generatedMacosOpusKotlinDir = layout.buildDirectory.dir("generated/genericui/macosOpusVlcPluginKotlin/macosMain/kotlin")
        macosMain.kotlin.srcDir(generatedMacosOpusKotlinDir)

        val generatedMacosOpusJvmResDir = layout.buildDirectory.dir("generated/genericui/macosOpusVlcPluginJvmRes")
        jvmMain.resources.srcDir(generatedMacosOpusJvmResDir)
    }
}

val isMacHost = System.getProperty("os.name").orEmpty().lowercase().let {
    it.contains("mac") || it.contains("darwin")
}
val macosOpusSourceDir = layout.projectDirectory.dir("src/macosNative/c")
val macosOpusOutDir = layout.buildDirectory.dir("generated/genericui/macosOpusVlcPlugin")
val macosOpusDylibFile = macosOpusOutDir.map { it.file("libgenericui_opus_plugin.dylib") }
val macosOpusKotlinOutDir = layout.buildDirectory.dir("generated/genericui/macosOpusVlcPluginKotlin/macosMain/kotlin")
val macosOpusJvmResOutDir = layout.buildDirectory.dir("generated/genericui/macosOpusVlcPluginJvmRes")

val compileMacosOpusVlcPlugin = tasks.register("compileMacosOpusVlcPlugin") {
    val hostIsMac = isMacHost
    val srcDirProvider = macosOpusSourceDir
    val outDirProvider = macosOpusOutDir
    val dylibProvider = macosOpusDylibFile
    inputs.dir(srcDirProvider)
    outputs.dir(outDirProvider)
    doLast {
        val outDir = outDirProvider.get().asFile
        outDir.mkdirs()
        if (!hostIsMac) {
            return@doLast
        }
        val srcFile = srcDirProvider.file("genericui_macos_opus_plugin.c").asFile
        val outFile = dylibProvider.get().asFile
        val proc = ProcessBuilder(
            "clang",
            "-dynamiclib",
            "-O2",
            "-Wall",
            "-Wextra",
            "-Werror",
            "-arch", "arm64",
            "-framework", "AudioToolbox",
            "-install_name", "@rpath/libgenericui_opus_plugin.dylib",
            "-o", outFile.absolutePath,
            srcFile.absolutePath
        ).inheritIO().start()
        val exitCode = proc.waitFor()
        if (exitCode != 0) {
            error("Failed to compile libgenericui_opus_plugin.dylib (clang exit=$exitCode)")
        }
    }
}

val generateMacosOpusVlcPluginResources = tasks.register("generateMacosOpusVlcPluginResources") {
    dependsOn(compileMacosOpusVlcPlugin)
    val hostIsMac = isMacHost
    val outDirProvider = macosOpusOutDir
    val dylibProvider = macosOpusDylibFile
    val ktOutProvider = macosOpusKotlinOutDir
    val jvmResProvider = macosOpusJvmResOutDir
    inputs.dir(outDirProvider)
    outputs.dir(ktOutProvider)
    outputs.dir(jvmResProvider)
    doLast {
        val dylibFile = dylibProvider.get().asFile
        val ktFile = ktOutProvider.get()
            .file("com/nexustools/genericui/ext/media/desktop/libvlc/GeneratedMacosOpusVlcPlugin.kt")
            .asFile
        ktFile.parentFile.mkdirs()

        val jvmResDir = jvmResProvider.get()
            .file("META-INF/genericui/vlc-plugins/macos")
            .asFile
        jvmResDir.mkdirs()

        if (!hostIsMac || !dylibFile.isFile) {
            ktFile.writeText(
                """
                package com.nexustools.genericui.ext.media.desktop.libvlc

                internal object GeneratedMacosOpusVlcPlugin {
                    const val sha256: String = ""
                    fun loadBytes(): ByteArray = ByteArray(0)
                }
                """.trimIndent() + "\n"
            )
            return@doLast
        }

        val bytes = dylibFile.readBytes()
        val md = MessageDigest.getInstance("SHA-256")
        val sha256 = md.digest(bytes).joinToString("") { "%02x".format(it) }

        dylibFile.copyTo(File(jvmResDir, "libgenericui_opus_plugin.dylib"), overwrite = true)
        File(jvmResDir, "libgenericui_opus_plugin.dylib.sha256").writeText(sha256)

        val b64 = Base64.getEncoder().encodeToString(bytes)
        val chunks = b64.chunked(2048).joinToString(",\n        ") { "\"$it\"" }
        ktFile.writeText(
            """
            package com.nexustools.genericui.ext.media.desktop.libvlc

            internal object GeneratedMacosOpusVlcPlugin {
                const val sha256: String = "$sha256"

                private val chunks: Array<String> = arrayOf(
                    $chunks
                )

                fun loadBytes(): ByteArray {
                    val encoded = buildString {
                        for (c in chunks) append(c)
                    }
                    return decodeBase64(encoded)
                }

                private fun decodeBase64(input: String): ByteArray {
                    val len = input.length
                    if (len == 0) return ByteArray(0)
                    var pad = 0
                    if (input[len - 1] == '=') pad++
                    if (len >= 2 && input[len - 2] == '=') pad++
                    val out = ByteArray((len * 3) / 4 - pad)
                    var outIdx = 0
                    var i = 0
                    while (i + 3 < len) {
                        val b0 = b64Val(input[i])
                        val b1 = b64Val(input[i + 1])
                        val b2 = b64Val(input[i + 2])
                        val b3 = b64Val(input[i + 3])
                        out[outIdx++] = ((b0 shl 2) or (b1 ushr 4)).toByte()
                        if (input[i + 2] != '=' && outIdx < out.size) {
                            out[outIdx++] = (((b1 and 0x0f) shl 4) or (b2 ushr 2)).toByte()
                        }
                        if (input[i + 3] != '=' && outIdx < out.size) {
                            out[outIdx++] = (((b2 and 0x03) shl 6) or b3).toByte()
                        }
                        i += 4
                    }
                    return out
                }

                private fun b64Val(c: Char): Int = when (c) {
                    in 'A'..'Z' -> c - 'A'
                    in 'a'..'z' -> c - 'a' + 26
                    in '0'..'9' -> c - '0' + 52
                    '+' -> 62
                    '/' -> 63
                    else -> 0
                }
            }
            """.trimIndent() + "\n"
        )
    }
}

tasks.matching {
    it.name.startsWith("compileKotlinMacos") || it.name == "jvmProcessResources"
}.configureEach {
    dependsOn(generateMacosOpusVlcPluginResources)
}
