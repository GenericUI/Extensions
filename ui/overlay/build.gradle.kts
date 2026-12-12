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
        namespace = "com.nexustools.genericui.extensions.ui.overlay"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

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
        nodejs()
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
        nodejs()
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":common"))
        }
        val commonJest = maybeCreate("commonJest").apply {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")

            }
        }
    }
}

val syncPrecompileOverlayStyleScss by tasks.registering {
    val scssFile = layout.projectDirectory.file("src/commonMain/resources/styles/style.scss")
    val targetKtFile = layout.projectDirectory.file(
        "src/commonMain/kotlin/com/nexustools/genericui/ext/overlay/OverlayPrecompiledStyleSheet.kt"
    )
    inputs.file(scssFile)
    outputs.file(targetKtFile)
    doLast {
        val scssSource = scssFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n").trim()
        val escapedScss = scssSource.replace("$", "\${'$'}")
        val currentKt = targetKtFile.asFile.readText(Charsets.UTF_8).replace("\r\n", "\n")
        val beginMarker = "// BEGIN_PRECOMPILED_OVERLAY_SCSS"
        val endMarker = "// END_PRECOMPILED_OVERLAY_SCSS"
        val beginIdx = currentKt.indexOf(beginMarker)
        val endIdx = currentKt.indexOf(endMarker)
        if (beginIdx >= 0 && endIdx > beginIdx) {
            val replacementBlock = buildString {
                append(beginMarker).append("\n")
                append("    const val STYLE_SCSS_SOURCE: String = \"\"\"\n")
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
    dependsOn(syncPrecompileOverlayStyleScss)
}
