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
        namespace = "com.nexustools.genericui.extensions.ui.codeeditor"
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
                api(project(":extensions:ui:wysiwyg"))
                api("com.nexustools.knode.extensions.ast:common:0.1.0-SNAPSHOT")
                api("com.nexustools.knode.extensions:codeanalysis:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions:nulllogger:0.1.0-SNAPSHOT")
                api(libs.kotlinx.coroutines.core)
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
                implementation("com.nexustools.knode.extensions.ast:kotlin:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:javascript:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:typescript:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:python:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:css:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:json:0.1.0-SNAPSHOT")
            }
        }
        val commonJestElectricRunner = maybeCreate("commonJestElectricRunner").apply {
            dependencies {
                implementation(project(":tests"))
                implementation("com.nexustools.knode.jest:core:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:kotlin:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:java:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:javascript:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:typescript:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:python:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:c:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:cpp:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:csharp:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:rust:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:go:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:glsl:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:html:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:css:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:json:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:yaml:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:toml:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:markdown:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:sql:0.1.0-SNAPSHOT")
                implementation("com.nexustools.knode.extensions.ast:shell:0.1.0-SNAPSHOT")
            }
        }
    }
}
