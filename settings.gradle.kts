pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        maven("https://repo.fastmcmirror.org/content/repositories/releases/")
        maven("https://api.xposed.info/")
        exclusiveContent {
            forRepository {
                maven("https://jitpack.io")
            }
            filter {
                includeGroup("com.github.itoseo.coui-kit")
            }
        }
    }
}
rootProject.name = "ZHIColor"
include(":app")
include(":bridge-core", ":libxposed-api-stubs")
include(":lyricon-central")
include(":artwork-contract")
include(":artwork-engine")
