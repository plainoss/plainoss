pluginManagement {
    repositories {
        // Gradle's own plugins (kotlin-dsl) are only on the Plugin Portal. Asking Google Maven and Maven
        // Central first for them only adds requests that can fail (Central rate-limits CI runners), and a
        // failed lookup there failed the whole build as "plugin not found".
        exclusiveContent {
            forRepository { gradlePluginPortal() }
            filter { includeGroupByRegex("org\\.gradle(\\..*)?") }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

rootProject.name = "mobile-build-logic"
