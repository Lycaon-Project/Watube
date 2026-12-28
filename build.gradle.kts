buildscript {
    dependencies {
        // Libraries AGP brings to the build (never to the app) in versions with a known
        // vulnerability: raised to a fixed one. A line goes once AGP asks for as much itself.
        constraints {
            // CVE-2026-5588, CVE-2026-8763, CVE-2026-13506
            classpath("org.bouncycastle:bcprov-jdk18on:1.87")
            classpath("org.bouncycastle:bcpkix-jdk18on:1.87")
            classpath("org.bouncycastle:bcutil-jdk18on:1.87")
            classpath("com.google.guava:guava:33.8.0-jre") // CVE-2026-102554
            classpath("org.apache.commons:commons-lang3:3.22.0") // CVE-2025-48924
            classpath("org.bitbucket.b_c:jose4j:0.9.7") // CVE-2024-29371
            classpath("org.jdom:jdom2:2.0.6.1") // CVE-2021-33813
        }
    }
}

plugins {
    // Every plugin is loaded once, on the shared classpath of the root project, so that its DSL
    // extensions are visible in the modules that apply it (:app, :baselineprofile).
    alias(libs.plugins.androidApplication) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.androidTest) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.google.protobuf) apply false
    // The serialization plugin is not shipped by AGP (unlike the Kotlin Android and Parcelize
    // plugins, which AGP 9 puts on the classpath itself): it is loaded here with its version,
    // and :app applies it by alias.
    alias(libs.plugins.kotlin.serialization) apply false
    // androidx.navigation.safeargs.kotlin is a code generator with no DSL extension of its own:
    // it is applied directly in :app, its only user.
}

// Tools the build runs beside the plugins (KSP processors, Android lint, benchmark), never shipped
// in the app: same rule as the constraints above. The app's own classpaths are left alone.
val fixedBuildTools = mapOf(
    "org.bouncycastle:bcprov-jdk18on" to "1.87", // CVE-2026-5588, CVE-2026-8763, CVE-2026-13506
    "org.bouncycastle:bcpkix-jdk18on" to "1.87",
    "org.bouncycastle:bcutil-jdk18on" to "1.87",
    "com.google.guava:guava" to "33.8.0-jre", // CVE-2026-102554
    "org.apache.commons:commons-lang3" to "3.22.0", // CVE-2025-48924
    "org.apache.httpcomponents:httpclient" to "4.5.14", // CVE-2020-13956
    "com.squareup.wire:wire-runtime" to "6.4.5", // CVE-2026-63126
    "com.squareup.wire:wire-runtime-jvm" to "6.4.5"
)

subprojects {
    val isTestModule = name == "baselineprofile"
    configurations.configureEach {
        val isBuildTool = name.contains("ksp") || name.startsWith("androidLint") ||
            name.startsWith("_internal")
        if (!isBuildTool && !isTestModule) return@configureEach
        resolutionStrategy.eachDependency {
            // Guava has a second flavour, for what runs on a device: never swapped for this one
            if (requested.version?.endsWith("-android") == true) return@eachDependency
            fixedBuildTools["${requested.group}:${requested.name}"]?.let { useVersion(it) }
        }
    }
}

tasks.register<Delete>("clean") {
    description = "Deletes the build directory of the root project"
    group = "build"
    delete(rootProject.layout.buildDirectory)
}
