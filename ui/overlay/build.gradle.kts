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
            }
        }
        val systemMain = maybeCreate("systemMain").apply {
            dependsOn(commonMain)
            dependencies {
                api(project(":system"))
            }
        }
        jvmMain.get().dependsOn(systemMain)
        androidMain.get().dependsOn(systemMain)
        iosArm64Main.get().dependsOn(systemMain)
        iosSimulatorArm64Main.get().dependsOn(systemMain)
        macosArm64Main.get().dependsOn(systemMain)
        mingwX64Main.get().dependsOn(systemMain)
        linuxX64Main.get().dependsOn(systemMain)
        linuxArm64Main.get().dependsOn(systemMain)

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
        val systemJest = maybeCreate("systemJest").apply {
            dependsOn(commonJest)
        }
        val jvmJest = maybeCreate("jvmJest").apply {
            dependsOn(systemJest)
        }
        val androidJest = maybeCreate("androidJest").apply {
            dependsOn(systemJest)
        }
        val iosArm64Jest = maybeCreate("iosArm64Jest").apply {
            dependsOn(systemJest)
        }
        val iosSimulatorArm64Jest = maybeCreate("iosSimulatorArm64Jest").apply {
            dependsOn(systemJest)
        }
        val macosArm64Jest = maybeCreate("macosArm64Jest").apply {
            dependsOn(systemJest)
        }
        val mingwX64Jest = maybeCreate("mingwX64Jest").apply {
            dependsOn(systemJest)
        }
        val linuxX64Jest = maybeCreate("linuxX64Jest").apply {
            dependsOn(systemJest)
        }
        val linuxArm64Jest = maybeCreate("linuxArm64Jest").apply {
            dependsOn(systemJest)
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
