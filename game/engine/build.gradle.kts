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
        namespace = "com.nexustools.genericui.extensions.game.engine"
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
                api(project(":extensions:game:gamepad"))
                api(libs.kotlinx.coroutines.core)
            }
        }
        val systemMain = maybeCreate("systemMain").apply {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }
        jvmMain {
            dependsOn(systemMain)
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
        }
        androidMain {
            dependsOn(systemMain)
            kotlin.srcDir("src/jvmAndAndroidMain/kotlin")
        }
        val appleMain = maybeCreate("appleMain").apply {
            dependsOn(systemMain)
        }
        val mingwMain = maybeCreate("mingwMain").apply {
            dependsOn(systemMain)
        }
        val linuxMain = maybeCreate("linuxMain").apply {
            dependsOn(systemMain)
        }
        iosArm64Main.get().dependsOn(appleMain)
        iosSimulatorArm64Main.get().dependsOn(appleMain)
        macosArm64Main.get().dependsOn(appleMain)
        mingwX64Main.get().dependsOn(mingwMain)
        linuxX64Main.get().dependsOn(linuxMain)
        linuxArm64Main.get().dependsOn(linuxMain)

        val webMain = maybeCreate("webMain").apply {
            dependsOn(commonMain)
        }
        jsMain.get().dependsOn(webMain)
        wasmJsMain.get().dependsOn(webMain)

        val commonJest = maybeCreate("commonJest").apply {
            dependencies {
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")

            }
        }
    }
}
