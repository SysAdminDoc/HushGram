import org.gradle.api.artifacts.repositories.MavenArtifactRepository

rootProject.name = "hushgram"

pluginManagement {
    val allowLocalPlugins = providers.gradleProperty("allowMavenLocal")
        .map(String::toBoolean)
        .getOrElse(false)
    repositories {
        // Local plugin artifacts are useful while developing the plugin, but they must never
        // silently override the reviewed repositories used for a release build.
        if (allowLocalPlugins) mavenLocal()
        gradlePluginPortal()
        google()
        // No GitHub Packages here: the Morphe patcher has been on Maven Central since 2026-12-09, and
        // nothing else this build fetches lives there, so the build needs no GitHub token.
        // baksmali and smali come from a source build, resolved as com.github.MorpheApp.smali
        // rather than from Maven Central. The comment used to name iBotPeaches/smali, which the
        // build stopped using when the patches plugin switched forks at 1.3.2.
        //
        // google/smali 3.0.10 shipped officially on 2026-08-20, so "until official releases come
        // out again" is no longer the reason to keep this. The reason is that the pin has to be
        // whatever the patcher was built against: two copies of dexlib2 on the R8 classpath fail
        // buildAndroid with "Classpath type already present".
        maven { url = uri("https://jitpack.io") }
    }
}

// The morphe-patches-gradle-plugin (2.0.0 to 2.3.1) brings kotlin-gradle-plugin 2.4.21, outside
// CVE-2026-53914 (GHSA-r937-wjx7-w2jp); 1.3.4 brought 2.4.10, inside it. Without a force this
// classpath resolved kotlin-stdlib and kotlin-reflect 2.4.10, the Kotlin Gradle 9.8.2 embedded
// (9.9.4 embeds 2.4.21), and stdlib-jdk7/jdk8 2.2.10 for AGP 9.1.0's tools. Every
// org.jetbrains.kotlin request here is held to the plugin's 2.4.21, which is also the runtime
// patcher 2.8.2 keeps in :patches:patcherProvidedClasspath. Nothing in this tree requests a
// Kotlin plugin by id, so pluginManagement's eachPlugin has nothing to rewrite: the version has
// to be forced on the settings classpath itself. Move it with the plugin's kotlin-gradle-plugin;
// gradle/verification-metadata.xml says which version actually resolved.
//
// The settings classpath brings Bouncy Castle 1.80.2, by way of the patcher's 1.77 pin and the
// 1.80.2 that AGP 9.5.3's build tools ask for: 1.77 is inside all seven advisories (CVE-2025-8916
// 1.44 to 1.78, CVE-2026-5588 1.67 to 1.83, CVE-2025-14813, CVE-2026-0636 fixed in 1.84,
// CVE-2026-8763, CVE-2026-13506 fixed in 1.85, CVE-2026-97873 fixed in 1.86) and 1.80.2 is
// inside the last three. 1.87 (2026-11-11) is the newest release.
// :patches and :extensions:instagram each force their own graphs to
// the reviewed release, but neither reaches this one: a force on a project configuration cannot
// touch the classpath the plugins themselves resolve on, and that classpath is where the
// signing code actually runs. 1.87 is spelled out here rather than read from
// gradle/libs.versions.toml because the version catalog does not exist yet at this point in the
// build; the catalog pins the same value and says why it is that one. Move both together.
buildscript {
    configurations.all {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.jetbrains.kotlin") {
                useVersion("2.4.21")
            }
            if (requested.group == "org.bouncycastle") {
                useVersion("1.87")
            }
            if (requested.group == "com.google.guava" && requested.name == "guava") {
                // The settings graph resolved 33.5.0-jre on 2026-10-01. Project overrides do
                // not reach it. Match the reviewed catalog pin (GHSA-xxph-c9ww-hj94, GHSA-v5x9-67m3-7m56).
                useVersion("33.8.0-jre")
            }
            // AGP's settings classpath: fixed in jose4j 0.9.6 and JDOM 2.0.6.1.
            // https://github.com/advisories/GHSA-3677-xxcr-wjqv
            // https://github.com/advisories/GHSA-2363-cqg2-863c
            if (requested.group == "org.bitbucket.b_c" && requested.name == "jose4j") {
                useVersion("0.9.7")
            }
            if (requested.group == "org.jdom" && requested.name == "jdom2") {
                useVersion("2.0.6.1")
            }
            // Settings plugins bring Commons Compress, which requested affected Lang 3.16.0.
            // https://www.openwall.com/lists/oss-security/2025/07/11/1
            if (requested.group == "org.apache.commons" && requested.name == "commons-lang3") {
                useVersion("3.22.0")
            }
        }
    }
}

val allowMavenLocal = providers.gradleProperty("allowMavenLocal")
    .map(String::toBoolean)
    .getOrElse(false)

plugins {
    id("software.morphe.patches") version "2.3.1"
}

settings {
    extensions {
        defaultNamespace = "app.hushgram.extension"

        // Must resolve to an absolute path (not relative),
        // otherwise the extensions in subfolders will fail to find the proguard config.
        proguardFiles(rootProject.projectDir.resolve("extensions/proguard-rules.pro").toString())
    }
}

if (!allowMavenLocal) {
    val localMavenUrl = file(System.getProperty("user.home"))
        .resolve(".m2/repository")
        .toURI()
        .toString()
        .removeSuffix("/")
    val localRepositories = dependencyResolutionManagement.repositories.filter { repository ->
        repository is MavenArtifactRepository
                && repository.url.toString().removeSuffix("/") == localMavenUrl
    }
    localRepositories.forEach { repository ->
        dependencyResolutionManagement.repositories.remove(repository)
    }
}

// The Morphe settings plugin (2.3.1) adds the GitHub Packages registry here whenever GITHUB_ACTOR and
// GITHUB_TOKEN (or gpr.user and gpr.key) are set, with the token as its password. Nothing resolves
// from it since the patcher moved to Maven Central, so it is taken out again: a token in the
// environment is never sent anywhere, and a build resolves the same with or without one.
val gitHubPackages = dependencyResolutionManagement.repositories.filter { repository ->
    repository is MavenArtifactRepository && repository.url.host == "maven.pkg.github.com"
}
gitHubPackages.forEach { repository ->
    dependencyResolutionManagement.repositories.remove(repository)
}

include(":patches:stub")
