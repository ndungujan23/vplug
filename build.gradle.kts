import java.time.Duration
import org.jetbrains.intellij.platform.gradle.IntelliJPlatformType
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("java")
    id("org.jetbrains.kotlin.jvm") version "2.3.21"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.3.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = providers.gradleProperty("pluginGroup").get()
version = providers.gradleProperty("version").get()

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

// The IDE already ships Kotlin stdlib, coroutines, slf4j and gson; bundling our own copies causes classloader conflicts.
configurations.all {
    exclude("org.slf4j", "slf4j-api")
    exclude("com.google.code.gson", "gson")
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk7")
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-jdk8")
    exclude("org.jetbrains.kotlin", "kotlin-stdlib-common")
    exclude("org.jetbrains.kotlinx", "kotlinx-coroutines-jdk8")
    exclude("org.jetbrains.kotlinx", "kotlinx-coroutines-core")
}

configurations
    .matching { it.name == "runtimeClasspath" || it.name == "testRuntimeClasspath" }
    .configureEach { exclude("org.jetbrains.kotlin", "kotlin-stdlib") }

// Opt-in only: -PlocalIdePath=/path/to/ide. Default builds are reproducible and download platformVersion.
val localIde = providers.gradleProperty("localIdePath").orNull?.let(::file)?.takeIf { it.exists() }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")

    testImplementation(kotlin("test"))
    testImplementation("junit:junit:4.13.2")

    intellijPlatform {
        if (localIde != null) {
            local(localIde)
        } else {
            create(
                providers.gradleProperty("platformType"),
                providers.gradleProperty("platformVersion"),
            ) { useCache = true }
        }

        bundledPlugins(
            providers.gradleProperty("platformPlugins").map { plugins ->
                plugins.split(',').map(String::trim).filter(String::isNotEmpty)
            }
        )

        pluginVerifier()
        testFramework(TestFrameworkType.Platform)
    }
}

// 2025.3 runs on JBR 21: bytecode must target Java 21 or the plugin fails to load there.
kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
        // Don't generate bridges for platform interface default methods: the verifier would flag every
        // deprecated/experimental default (ToolWindowFactory, TrustedProjectsListener...) as "used".
        jvmDefault.set(JvmDefaultMode.NO_COMPATIBILITY)
    }
}

intellijPlatform {
    projectName = providers.gradleProperty("pluginName").get()

    pluginConfiguration {
        version = providers.gradleProperty("version").get()
        ideaVersion {
            sinceBuild = providers.gradleProperty("pluginSinceBuild").get()
            untilBuild = provider { null }
        }
        changeNotes = provider { latestChangelogSection() }
    }

    signing {
        certificateChain = providers.environmentVariable("CERTIFICATE_CHAIN")
        privateKey = providers.environmentVariable("PRIVATE_KEY")
        password = providers.environmentVariable("PRIVATE_KEY_PASSWORD")
    }

    publishing {
        token = providers.environmentVariable("PUBLISH_TOKEN")
    }

    pluginVerification {
        ides {
            create(IntelliJPlatformType.WebStorm, "2025.3")
            create(IntelliJPlatformType.WebStorm, "2026.3")
            create(IntelliJPlatformType.IntellijIdeaUltimate, "2025.3")
        }
    }
}

/** Renders the topmost `## ` section of CHANGELOG.md as HTML for the Marketplace "What's New" tab. */
fun latestChangelogSection(): String {
    val changelog = file("CHANGELOG.md")
    if (!changelog.isFile) return ""
    val section = changelog.readLines()
        .dropWhile { !it.startsWith("## ") }
        .drop(1)
        .takeWhile { !it.startsWith("## ") }
        .map(String::trim)
        .filter(String::isNotEmpty)
    val items = section.filter { it.startsWith("- ") }.joinToString("") { line ->
        val text = line.removePrefix("- ")
            .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace(Regex("`([^`]+)`"), "<code>$1</code>")
            .replace(Regex("\\*\\*([^*]+)\\*\\*"), "<b>$1</b>")
        "<li>$text</li>"
    }
    return if (items.isEmpty()) "" else "<ul>$items</ul>"
}

tasks {
    // Gradle 9 rejects the implicit wiring between these two tasks in the IntelliJ Platform plugin.
    verifyPluginSignature {
        dependsOn(signPlugin)
    }

    test {
        useJUnit()
        include("**/*Test.class")
        timeout.set(Duration.ofMinutes(10))
        testLogging {
            events("passed", "skipped", "failed")
            showExceptions = true
            showStackTraces = true
            showCauses = true
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}
