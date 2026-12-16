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

tasks.register<Delete>("clean") {
    description = "Deletes the build directory of the root project"
    group = "build"
    delete(rootProject.layout.buildDirectory)
}
