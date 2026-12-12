import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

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
        namespace = "com.nexustools.genericui.extensions.ui.webview"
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

    val desktopNativeTargets = listOf(
        mingwX64(),
        linuxX64(),
        linuxArm64(),
        macosArm64()
    )

    desktopNativeTargets.forEach { target ->
        target.binaries {
            if (target.name.startsWith("mingw")) {
                all {
                    linkerOpts(
                        "-lole32",
                        "-lcomdlg32",
                        "-lgdi32",
                        "-luser32",
                        "-lws2_32",
                        "-lsecur32",
                        "-lcrypt32",
                        "-lwinhttp",
                        "-lshell32",
                        "-luuid",
                        "-lwindowscodecs",
                        "-liphlpapi",
                        "-lcomctl32",
                        "-luxtheme",
                        "-ldwmapi",
                        "-lmsimg32"
                    )
                }
            }
            executable("webviewProcess") {
                baseName = "genericui-webview-process"
                entryPoint = "com.nexustools.genericui.ext.webview.desktop.process.main"
            }
        }
        val capName = target.name.replaceFirstChar { it.uppercaseChar() }
        val jestNativeSuffix = when (target.name) {
            "mingwX64" -> "WindowsX64"
            "macosArm64" -> "MacosArm64"
            "macosX64" -> "MacosX64"
            "linuxX64" -> "LinuxX64"
            "linuxArm64" -> "LinuxArm64"
            else -> capName
        }
        tasks.withType(com.nexustools.knode.jest.gradle.KJestExecTask::class.java).configureEach {
            if (name == "jest$jestNativeSuffix" || name.startsWith("jestElectricRunner") && name.endsWith(capName)) {
                dependsOn("linkWebviewProcessDebugExecutable$capName")
            }
        }
    }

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
                api(libs.kotlinx.coroutines.core)
            }
        }

        val systemMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }

        // Desktop-ONLY source sets: Alien + Canvas2D + IPC + NJS (:common, :jvm, :native)
        val desktopCommonMain by creating {
            dependsOn(systemMain)
            dependencies {
                api(project(":desktop"))
                api(project(":extensions:ui:alien"))
                api("com.nexustools.knode:common:0.1.0-SNAPSHOT")
                api("com.nexustools.knode.extensions:binarycodecs:0.1.0-SNAPSHOT")
                api("com.nexustools.knode.extensions:ipc:0.1.0-SNAPSHOT")
                api("com.nexustools.knode.extensions:htmlparser:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions:fetchcache:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:fs:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:path:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:url:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:net:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:tls:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:dns:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:http:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:https:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:fetch:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:crypto:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:zlib:0.1.0-SNAPSHOT")
                api(project(":extensions:graphics:canvas2d"))
                implementation(project(":extensions:graphics:canvas2d:alien"))
                api("com.nexustools.njs:common:1.0")
            }
        }

        val jvmMain by getting {
            dependsOn(desktopCommonMain)
            dependencies {
                api(project(":desktop"))
                api(project(":jvm"))
                api("com.nexustools.njs:common:1.0")
                api("com.nexustools.njs:jvm:1.0")
                implementation(libs.kotlinx.coroutinesSwing)
            }
        }

        val nativeDesktopMain by creating {
            dependsOn(desktopCommonMain)
            dependencies {
                api(project(":desktop"))
                api("com.nexustools.njs:common:1.0")
                api("com.nexustools.njs:native:1.0")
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

        // Mobile & Web source sets: NEVER depend on com.nexustools.njs:*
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
            }
        }

        val iosMain = maybeCreate("iosMain").apply {
            dependsOn(mobileMain)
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

        // Test source sets
        val commonJest = maybeCreate("commonJest").apply {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
            }
        }

        val systemJest = maybeCreate("systemJest").apply {
            dependsOn(commonJest)
        }

        val desktopCommonJest = maybeCreate("desktopCommonJest").apply {
            dependsOn(systemJest)
        }

        val jvmJest = maybeCreate("jvmJest").apply {
            dependsOn(desktopCommonJest)
        }

        val nativeDesktopJest = maybeCreate("nativeDesktopJest").apply {
            dependsOn(desktopCommonJest)
        }

        val mingwJest = maybeCreate("mingwJest").apply {
            dependsOn(nativeDesktopJest)
        }

        val mingwX64Jest = maybeCreate("mingwX64Jest").apply {
            dependsOn(mingwJest)
        }

        val macosJest = maybeCreate("macosJest").apply {
            dependsOn(nativeDesktopJest)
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
    }
}

val syncPrecompileWebViewUaScss by tasks.registering {
    val scssFile = layout.projectDirectory.file("src/commonMain/resources/styles/web.scss")
    val targetKtFile = layout.projectDirectory.file(
        "src/commonMain/kotlin/com/nexustools/genericui/ext/webview/WebPrecompiledUaStyleSheet.kt"
    )
    inputs.file(scssFile)
    outputs.file(targetKtFile)
    doLast {
        val scssSource = scssFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n").trim()
        val escapedScss = scssSource.replace("$", "\${'$'}")
        val currentKt = targetKtFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val beginMarker = "// BEGIN_PRECOMPILED_WEB_UA_SCSS"
        val endMarker = "// END_PRECOMPILED_WEB_UA_SCSS"
        val beginIdx = currentKt.indexOf(beginMarker)
        val endIdx = currentKt.indexOf(endMarker)
        if (beginIdx >= 0 && endIdx > beginIdx) {
            val replacementBlock = buildString {
                append(beginMarker).append("\n")
                append("    const val WEB_UA_SCSS_SOURCE: String = \"\"\"\n")
                append(escapedScss).append("\n")
                append("\"\"\"\n")
                append("    ").append(endMarker)
            }
            val updatedKt = currentKt.substring(0, beginIdx) +
                replacementBlock +
                currentKt.substring(endIdx + endMarker.length)
            if (updatedKt != currentKt) {
                targetKtFile.asFile.writeText(updatedKt, Charsets.UTF_8)
            }
        }
    }
}

tasks.matching { it.name.startsWith("compile") || it.name.contains("SourcesJar") || it.name == "verifyKNodeJestOnlyTests" }.configureEach {
    dependsOn(syncPrecompileWebViewUaScss)
}

tasks.withType<com.nexustools.knode.jest.gradle.KJestExecTask>().configureEach {
    timeout.set(Duration.ofMinutes(10))
}
