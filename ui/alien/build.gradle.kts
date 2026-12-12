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
        namespace = "com.nexustools.genericui.extensions.ui.alien"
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

    macosArm64()

    mingwX64()

    linuxX64()
    linuxArm64()

    js {
        browser()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        val commonMain by getting {
            dependencies {
                api(project(":common"))
                api(project(":extensions:graphics:canvas2d"))
                api(project(":extensions:graphics:imageprocessing"))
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
        }

        val androidMain by getting {
            dependsOn(systemMain)
        }

        val nativeDesktopMain by creating {
            dependsOn(systemMain)
        }

        val mingwMain = maybeCreate("mingwMain").apply {
            dependsOn(nativeDesktopMain)
        }

        val mingwX64Main by getting {
            dependsOn(mingwMain)
        }

        val macosMain = maybeCreate("macosMain").apply {
            dependsOn(nativeDesktopMain)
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
        }

        val iosMain = maybeCreate("iosMain").apply {
            dependsOn(mobileMain)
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

        val jvmJest = maybeCreate("jvmJest").apply {
            dependsOn(commonJest)
            dependencies {
            }
        }

        val androidJest = maybeCreate("androidJest").apply {
            dependsOn(commonJest)
            dependencies {
                implementation(project(":tests:android-host-harness"))
            }
        }

        val nativeDesktopJest = maybeCreate("nativeDesktopJest").apply {
            dependsOn(commonJest)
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
            dependsOn(commonJest)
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

val syncPrecompileAlienBootstrapScss by tasks.registering {
    val scssFile = layout.projectDirectory.file("src/commonMain/resources/styles/bootstrap.scss")
    val targetKtFile = layout.projectDirectory.file(
        "src/commonMain/kotlin/com/nexustools/genericui/ext/alien/AlienPrecompiledBootstrapStyleSheet.kt"
    )
    inputs.file(scssFile)
    outputs.file(targetKtFile)
    doLast {
        val scssSource = scssFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n").trim()
        val escapedScss = scssSource.replace("$", "\${'$'}")
        val currentKt = targetKtFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val beginMarker = "// BEGIN_PRECOMPILED_BOOTSTRAP_SCSS"
        val endMarker = "// END_PRECOMPILED_BOOTSTRAP_SCSS"
        val beginIdx = currentKt.indexOf(beginMarker)
        val endIdx = currentKt.indexOf(endMarker)
        if (beginIdx >= 0 && endIdx > beginIdx) {
            val replacementBlock = buildString {
                append(beginMarker).append("\n")
                append("    const val BOOTSTRAP_SCSS_SOURCE: String = \"\"\"\n")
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

tasks.matching { it.name.startsWith("compile") || it.name.contains("SourcesJar") }.configureEach {
    dependsOn(syncPrecompileAlienBootstrapScss)
}
