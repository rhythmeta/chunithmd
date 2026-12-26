import groovy.json.JsonGenerator
import groovy.json.JsonSlurper

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
}

abstract class GenerateTranslations : DefaultTask() {
    @get:InputFile abstract val catalog: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun generate() {
        val languages = mapOf(
            "zh-Hans" to "SimplifiedChinese", "zh-Hant" to "TraditionalChinese",
            "en" to "English", "ja" to "Japanese",
        )
        val json = JsonGenerator.Options().disableUnicodeEscaping().build()
        fun quote(text: String) = json.toJson(text).replace("$", "\\$")
        fun functionName(name: String) = name.replaceFirstChar { it.lowercase() } + "Strings"

        @Suppress("UNCHECKED_CAST")
        val rows = JsonSlurper().parse(catalog.get().asFile, "UTF-8") as Map<String, Map<String, String>>
        val sorted = rows.toSortedMap()
        val output = outputDir.file("Translations.kt").get().asFile
        output.bufferedWriter().use { writer ->
            writer.appendLine("// Generated from localization/strings.json.")
            writer.appendLine("package org.rhythmeta.chunithmd.shared.localization")
            writer.appendLine()
            writer.appendLine("internal val translations: Map<AppLanguage, Map<String, String>> = mapOf(")
            for (name in languages.values) {
                writer.appendLine("    AppLanguage.$name to ${functionName(name)}(),")
            }
            writer.appendLine(")")
            // Keep each language in a separate method to stay below the JVM bytecode limit.
            for ((tag, name) in languages) {
                writer.appendLine()
                writer.appendLine("private fun ${functionName(name)}(): Map<String, String> = mapOf(")
                for ((key, row) in sorted) {
                    writer.appendLine("    ${quote(key)} to ${quote(row.getValue(tag))},")
                }
                writer.appendLine(")")
            }
        }
    }
}

val generateTranslations = tasks.register<GenerateTranslations>("generateTranslations") {
    catalog.set(rootProject.layout.projectDirectory.file("../localization/strings.json"))
    outputDir.set(layout.buildDirectory.dir("generated/translations"))
}

kotlin {
    androidLibrary {
        namespace = "org.rhythmeta.chunithmd.shared"
        compileSdk = 37
        minSdk = 29
        withHostTest { }
    }
    iosArm64()
    iosSimulatorArm64()
    // Intel simulator slice: Xcode requests it for Release-configuration simulator builds
    // (ONLY_ACTIVE_ARCH = NO) and for "generic/platform=iOS Simulator" destinations.
    iosX64()

    targets.withType<org.jetbrains.kotlin.gradle.plugin.mpp.KotlinNativeTarget>().configureEach {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }

    sourceSets {
        commonMain { kotlin.srcDir(generateTranslations) }
        commonMain.dependencies {
            implementation(libs.kotlinx.serialization.json)
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-protobuf:1.11.0")
            implementation(libs.ktor.client.core)
            implementation(libs.okio)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
        }
        androidMain.dependencies {
            implementation(libs.ktor.client.okhttp)
            // 1.23.2 dispatches SME2 instructions on SME-only chips (e.g. SM8850), causing SIGILL.
            // https://github.com/microsoft/onnxruntime/issues/26377
            implementation("com.microsoft.onnxruntime:onnxruntime-android:1.30.0")
        }
        iosMain.dependencies {
            implementation(libs.ktor.client.darwin)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.ktor.client.mock)
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
        }
    }
}
