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
        // F-Droid compatible: only free-software repositories. The app has no
        // native dependencies (platform codecs only since v0.3.0), so no
        // jitpack/jcenter/FFmpegKit repos are needed anymore.
        google()
        mavenCentral()
    }
}
rootProject.name = "VideomatorNG"
include(":app")