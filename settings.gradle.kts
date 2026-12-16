// ============================================================================
// Watube Settings — build system based on LibreTube upstream, tuned for
// Android Studio sync + AGP 9.5.3 / Gradle 9.9.4 performance.
// ============================================================================

@file:Suppress("UnstableApiUsage")

pluginManagement {
    repositories {
        // Order matters for performance: most-used repositories first
        google {
            content {
                // Only fetch Google/Android plugins from here
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}

// Auto-provision JDK toolchains (downloads JDK if needed)
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    // Fail if any module tries to declare its own repositories
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)

    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }

        // Maven Central WITHOUT excluding com.google.* : protobuf et guava y vivent
        mavenCentral {
            content {
                excludeGroupByRegex("com\\.android.*")
                excludeGroupByRegex("androidx.*")
            }
        }

        // JitPack builds GitHub sources on demand: only these groups may come from it, and they
        // may come from nowhere else (no look-alike artifact published on another repository)
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter {
                // Watube Extrato only: it carries its own JSON code, so nothing else comes from here
                includeGroup("com.github.Lycaon-Project")
            }
        }

        // opt-in only (-PenableMavenLocal): a ~/.m2 artifact can silently shadow a
        // published dependency, which is a supply-chain risk for a release build
        if (gradle.startParameter.projectProperties.containsKey("enableMavenLocal")) {
            mavenLocal()
        }
    }
}

// Le nom du projet racine sert de nom de workspace dans Android Studio
rootProject.name = "Watube"

include(":app")
include(":baselineprofile")

// Watube Extrato: the pinned JitPack commit, the local checkout as a fallback, and a warning when
// the repository holds a newer commit than the pinned one.
apply(from = "gradle/extractor.settings.gradle.kts")
