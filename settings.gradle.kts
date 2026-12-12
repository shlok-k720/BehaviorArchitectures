pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") } // FTCUtils
        maven { url = uri("https://maven.brott.dev/") } // FTC Dashboard, if used
        maven { url = uri("https://repo.dairy.foundation/releases") } // frozenmilk Sloth
    }
}

rootProject.name = "BehaviorArchitectures"

include(":ftc")
include(":behaviorTrees")
include(":cmd1")
include(":cmd2")
include(":fsm")
include(":dataflow")
include(":actors")
include(":goap")
