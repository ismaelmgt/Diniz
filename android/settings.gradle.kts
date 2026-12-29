pluginManagement {
    includeBuild("build-logic")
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
        // LiveKit (directs, debug seulement) tire `com.github.davidliu:audioswitch`, publié sur JitPack seulement :
        // JitPack ne sert que ce groupe-là, rien d'autre n'y est cherché.
        exclusiveContent {
            forRepository { maven("https://jitpack.io") }
            filter { includeGroup("com.github.davidliu") }
        }
    }
}

rootProject.name = "DINIZ"

include(":app")
include(":core:domain")
include(":core:designsystem")
include(":core:network")
include(":core:data")
include(":feature:feed")
include(":feature:echo")
include(":feature:battles")
include(":feature:profile")
include(":feature:messages")
// Les directs (LiveKit) : liés à l'app en debug seulement, jamais dans l'APK de prod.
include(":feature:live")
// Les appels audio (WebRTC) : liés à l'app en debug seulement, jamais dans l'APK de prod.
include(":core:calls")
include(":feature:calls")
