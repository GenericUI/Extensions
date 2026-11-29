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
        namespace = "com.nexustools.genericui.extensions.physics.box2d"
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
    }

    @OptIn(ExperimentalWasmDsl::class)
    wasmJs {
        browser()
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":common"))
            api(project(":extensions:graphics:gpu"))
            api(project(":extensions:graphics:canvas2d"))
            api(project(":extensions:graphics:canvas3d"))
            api(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
        }
        jvmTest {
            dependsOn(commonTest.get())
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
    }
}
