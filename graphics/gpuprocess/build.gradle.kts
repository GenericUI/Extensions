import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.time.Duration

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
    id("com.nexustools.knode.jest")
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_11)
        }
    }

    android {
        namespace = "com.nexustools.genericui.extensions.graphics.gpuprocess"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()

        withHostTest {}

        compilerOptions {
            jvmTarget = JvmTarget.JVM_11
        }
    }

    iosArm64()
    iosSimulatorArm64()

    macosArm64()

    mingwX64()

    linuxX64 {
        binaries.all {
            linkerOpts("-lrt")
        }
    }
    linuxArm64 {
        binaries.all {
            linkerOpts("-lrt")
        }
    }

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
                api(project(":extensions:graphics:gpu"))
                api("com.nexustools.knode:common:0.1.0-SNAPSHOT")
                api("com.nexustools.knode.extensions:binarycodecs:0.1.0-SNAPSHOT")
                api(libs.kotlinx.coroutines.core)
            }
        }

        val systemMain = maybeCreate("systemMain").apply {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
                api("com.nexustools.knode:system:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions:ipc:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:os:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:path:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.modules:child-process:0.1.0-SNAPSHOT")
            }
        }

        val desktopCommonMain = maybeCreate("desktopCommonMain").apply {
            dependsOn(systemMain)
            dependencies {
                api(project(":desktop"))
            }
        }

        val jvmMain by getting {
            dependsOn(desktopCommonMain)
            dependencies {
                api(project(":jvm"))
                implementation(libs.kotlinx.coroutinesSwing)
            }
        }

        val nativeDesktopMain = maybeCreate("nativeDesktopMain").apply {
            dependsOn(desktopCommonMain)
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

        val mobileMain = maybeCreate("mobileMain").apply {
            dependsOn(systemMain)
            dependencies {
                api(project(":mobile"))
            }
        }

        val androidMain by getting {
            dependsOn(mobileMain)
            dependencies {
                api(project(":jvm"))
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.appcompat)
                implementation(libs.kotlinx.coroutinesAndroid)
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

        val webMain = maybeCreate("webMain").apply {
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

        val commonTest by getting {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
                implementation(libs.kotlinx.coroutines.core)
            }
        }

        val systemTest = maybeCreate("systemTest").apply {
            dependsOn(commonTest)
        }

        val desktopCommonTest = maybeCreate("desktopCommonTest").apply {
            dependsOn(systemTest)
        }

        val jvmTest by getting {
            dependsOn(desktopCommonTest)
            dependencies {
                val lwjglVersion = libs.versions.lwjgl.get()
                val lwjglNatives = listOf(
                    "natives-windows",
                    "natives-linux",
                    "natives-linux-arm64",
                    "natives-macos-arm64"
                )
                for (classifier in lwjglNatives) {
                    runtimeOnly("org.lwjgl:lwjgl:$lwjglVersion:$classifier")
                    runtimeOnly("org.lwjgl:lwjgl-shaderc:$lwjglVersion:$classifier")
                    runtimeOnly("org.lwjgl:lwjgl-vma:$lwjglVersion:$classifier")
                }
                runtimeOnly("org.lwjgl:lwjgl-vulkan:$lwjglVersion:natives-macos-arm64")
            }
        }

        val nativeDesktopTest = maybeCreate("nativeDesktopTest").apply {
            dependsOn(desktopCommonTest)
        }
        val mingwTest = maybeCreate("mingwTest").apply {
            dependsOn(nativeDesktopTest)
        }
        val mingwX64Test by getting {
            dependsOn(mingwTest)
        }
        val linuxTest = maybeCreate("linuxTest").apply {
            dependsOn(nativeDesktopTest)
        }
        val linuxX64Test by getting {
            dependsOn(linuxTest)
        }
        val linuxArm64Test by getting {
            dependsOn(linuxTest)
        }
        val macosTest = maybeCreate("macosTest").apply {
            dependsOn(nativeDesktopTest)
        }
        val macosArm64Test by getting {
            dependsOn(macosTest)
        }

        val mobileTest = maybeCreate("mobileTest").apply {
            dependsOn(systemTest)
        }
        val androidHostTest by getting {
            dependsOn(mobileTest)
        }
        val iosTest = maybeCreate("iosTest").apply {
            dependsOn(mobileTest)
        }
        val iosArm64Test by getting {
            dependsOn(iosTest)
        }
        val iosSimulatorArm64Test by getting {
            dependsOn(iosTest)
        }

        val webTest = maybeCreate("webTest").apply {
            dependsOn(commonTest)
        }
        val jsTest by getting {
            dependsOn(webTest)
        }
        val wasmJsTest by getting {
            dependsOn(webTest)
        }
    }
}

tasks.withType<org.gradle.api.tasks.testing.AbstractTestTask>().configureEach {
    timeout.set(Duration.ofMinutes(5))
}
