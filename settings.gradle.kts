pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
 repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
 repositories { google(); maven { url = uri("https://repo1.maven.org/maven2") }; mavenCentral(); maven { url = uri("https://jitpack.io") } }
}
// RootEncoder is built from its pinned upstream source so CastDoo can apply the
// stream-only watermark renderer patch without maintaining an external fork.
val rootEncoderSource = file("third_party/RootEncoder")
if (!rootEncoderSource.resolve(".castdoo-patched").isFile) {
    val bootstrap = ProcessBuilder("bash", "scripts/prepare-rootencoder.sh")
        .directory(rootDir)
        .inheritIO()
        .start()
    check(bootstrap.waitFor() == 0) { "Could not prepare the pinned RootEncoder source" }
}
check(rootEncoderSource.resolve("settings.gradle.kts").isFile) {
    "Pinned RootEncoder source checkout is incomplete"
}
includeBuild(rootEncoderSource) {
    dependencySubstitution {
        substitute(module("com.github.pedroSG94.RootEncoder:library")).using(project(":library"))
    }
}

rootProject.name = "CastDoo"
include(":android", ":admin")
