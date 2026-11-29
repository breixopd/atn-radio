pluginManagement {
    repositories {
        google()
        val centralMirror = System.getenv("ATN_MAVEN_CENTRAL_MIRROR")
        if (centralMirror == null) mavenCentral() else maven { url = uri(centralMirror) }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        val centralMirror = System.getenv("ATN_MAVEN_CENTRAL_MIRROR")
        if (centralMirror == null) mavenCentral() else maven { url = uri(centralMirror) }
    }
}

rootProject.name = "ATN Radio"
include(":app")
