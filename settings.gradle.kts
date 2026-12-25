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
        // GeckoView (motor Firefox), usado quando a build inclui o Gecko (padrão; -PsemGecko tira).
        maven("https://maven.mozilla.org/maven2/") { content { includeGroup("org.mozilla.geckoview") } }
    }
}

rootProject.name = "HubWeb"
include(":app")
// Medição do tempo de abertura (Macrobenchmark): só entra quando pedida, para não pesar nas outras builds.
if (providers.gradleProperty("medicao").isPresent) include(":medicao")
