@file:OptIn(ExperimentalWasmDsl::class)

import org.jetbrains.kotlin.gradle.ExperimentalWasmDsl
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidMultiplatformLibrary)
}

group = "io.github.snd_r.komelia.infra.onnxruntime.jvm"
version = "unspecified"

kotlin {
    android {
        namespace = "io.github.snd_r.komelia.infra.onnxruntime.jvm"
        compileSdk = libs.versions.android.compileSdk.get().toInt()
        minSdk = libs.versions.android.minSdk.get().toInt()
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }
    jvm {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.komeliaInfra.jni)
            api(projects.komeliaInfra.imageDecoder.vips)
            api(projects.komeliaInfra.onnxruntime.api)
            implementation(libs.kotlinx.coroutines.core)
            implementation(libs.kotlin.logging)
        }

        jvmMain.dependencies {
            implementation(libs.directories)
        }

        jvmTest.dependencies {
            implementation(libs.kotlin.test)
        }
    }
}

tasks.named<Test>("jvmTest") {
    systemProperty("ort.search.path", "/usr/lib")
    systemProperty("ort.execution.provider", "CPU")
    providers.gradleProperty("komelia.bench.pages").orNull?.let { systemProperty("komelia.bench.pages", it) }
    testLogging.showStandardStreams = true
}
