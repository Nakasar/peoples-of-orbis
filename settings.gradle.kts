pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Télécharge automatiquement un JDK 25 si aucun n'est installé (toolchain).
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositories {
        maven {
            name = "HytaleRelease"
            url = uri("https://maven.hytale.com/release")
            content { includeGroup("com.hypixel.hytale") }
        }
        // Pre-releases du serveur (ex. 0.8.0-pre.8 = Hytale 8.0.0)
        maven {
            name = "HytalePreRelease"
            url = uri("https://maven.hytale.com/pre-release")
            content { includeGroup("com.hypixel.hytale") }
        }
        mavenCentral { content { excludeGroup("com.hypixel.hytale") } }
    }
}

rootProject.name = "peoples-of-orbis"
