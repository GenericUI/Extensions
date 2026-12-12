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
        namespace = "com.nexustools.genericui.extensions.media.media.webview"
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

    mingwX64 {
        binaries.all {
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
    linuxX64()
    linuxArm64()
    macosArm64()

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
                api(project(":extensions:ui:webview"))
                api(project(":extensions:media:media"))
                api(libs.kotlinx.coroutines.core)
            }
        }

        val systemMain by creating {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }

        // Desktop-ONLY source sets: Alien + Media + NJS (:common, :jvm, :native)
        val desktopCommonMain by creating {
            dependsOn(systemMain)
            dependencies {
                api(project(":extensions:ui:webview"))
                api(project(":extensions:media:media"))
                api(project(":extensions:media:media:alien"))
                api("com.nexustools.njs:common:1.0")
            }
        }

        val jvmMain by getting {
            dependsOn(desktopCommonMain)
            dependencies {
                api(project(":desktop"))
                api(project(":jvm"))
                implementation(libs.kotlinx.coroutinesSwing)
            }
        }

        val nativeDesktopMain by creating {
            dependsOn(desktopCommonMain)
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

        // Mobile & Web source sets: NEVER depend on com.nexustools.njs:* or :extensions:ui:alien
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
            dependencies {
                implementation("com.nexustools.knode.modules:fs:0.1.0-SNAPSHOT")
            }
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

tasks.withType<com.nexustools.knode.jest.gradle.KJestExecTask>().configureEach {
    timeout.set(Duration.ofMinutes(5))
}
