pluginManagement {
    repositories {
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
    }
}

rootProject.name = "HandPilot"

include(
    ":core-runtime",
    ":core-avatar",
    ":core-security",
    ":core-self-improve",
    ":core-agent",
    ":core-sandbox",
    ":core-ecosystem",
    ":llama-engine",
    ":llama-engine-v82",
    ":engines-v82",
    ":sa3-engine",
    ":app"
)
