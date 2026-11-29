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
        namespace = "com.nexustools.genericui.extensions.graphics.gpu"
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
        val commonMain by getting {
            dependencies {
                api(project(":common"))
                api(libs.kotlinx.coroutines.core)
            }
        }

        val systemMain = maybeCreate("systemMain").apply {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }

        val jvmMain by getting {
            dependsOn(systemMain)
            dependencies {
                api(project(":desktop"))
                implementation(libs.kotlinx.coroutinesSwing)
                implementation(libs.lwjgl.core)
                compileOnly(libs.lwjgl.jawt)
                compileOnly(libs.lwjgl.egl)
                compileOnly(libs.lwjgl.opengles)
                compileOnly(libs.lwjgl.opengl)
                implementation(libs.lwjgl.vulkan)
                implementation(libs.lwjgl.shaderc)
                implementation(libs.lwjgl.vma)
            }
        }

        val nativeDesktopMain = maybeCreate("nativeDesktopMain").apply {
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
                implementation(libs.androidx.recyclerview)
                implementation(libs.google.material)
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
            }
        }

        val jvmTest by getting {
            dependsOn(commonTest)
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
            dependsOn(commonTest)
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
