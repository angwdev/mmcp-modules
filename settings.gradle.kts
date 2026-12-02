// MMCP's own modules: one Paper plugin per integration (modules/<id>/ -> modules/<id>/build/libs/mmcp-<id>.jar),
// each an MMCP addon built only against the published API (net.angw:mmcp-api) and its target plugin.
//
// MMCP's artifacts come from a clone of https://github.com/angwdev/mmcp beside this one (../mmcp or ../MMCP, or
// -PmmcpCoreDir=<path>) when there is one, so API changes are picked up without publishing; otherwise from GitHub
// Packages (a token with read:packages as gpr.user / gpr.key in ~/.gradle/gradle.properties).
pluginManagement {
    val mmcpVersion: String by settings
    val core = (providers.gradleProperty("mmcpCoreDir").orNull?.let { listOf(it) } ?: listOf("../mmcp", "../MMCP"))
        .map { file(it) }
        .firstOrNull { it.resolve("build-logic/settings.gradle.kts").isFile }
    if (core != null) includeBuild(core.resolve("build-logic"))
    repositories {
        gradlePluginPortal()
        maven("https://maven.pkg.github.com/angwdev/mmcp") {
            credentials {
                username = providers.gradleProperty("gpr.user").orNull ?: System.getenv("GITHUB_ACTOR")
                password = providers.gradleProperty("gpr.key").orNull ?: System.getenv("GITHUB_TOKEN")
            }
            content { includeGroupByRegex("net\\.angw.*") }
        }
    }
    plugins {
        id("net.angw.mmcp.java") version mmcpVersion
        id("net.angw.mmcp.addon") version mmcpVersion
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://maven.enginehub.org/repo/")
        maven("https://maven.pkg.github.com/angwdev/mmcp") {
            credentials {
                username = providers.gradleProperty("gpr.user").orNull ?: System.getenv("GITHUB_ACTOR")
                password = providers.gradleProperty("gpr.key").orNull ?: System.getenv("GITHUB_TOKEN")
            }
            content { includeGroupByRegex("net\\.angw.*") }
        }
    }
}

rootProject.name = "mmcp-modules"

// The core clone also provides net.angw:mmcp-api and net.angw:mmcp-docs (Gradle substitutes them).
(providers.gradleProperty("mmcpCoreDir").orNull?.let { listOf(it) } ?: listOf("../mmcp", "../MMCP"))
    .map { file(it) }
    .firstOrNull { it.resolve("build-logic/settings.gradle.kts").isFile }
    ?.let { includeBuild(it) }

// Every folder under modules/ with a module.properties is a module: adding one needs no edit here.
file("modules").listFiles { f -> f.isDirectory && f.resolve("module.properties").isFile }
    ?.sortedBy { it.name }
    ?.forEach { include(":${it.name}"); project(":${it.name}").projectDir = it }
