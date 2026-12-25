plugins {
    alias(libs.plugins.android.library) apply false
}

apply(from = "scripts/build-inputs.gradle")

// Lint refuses a source larger than idea.max.intellisense.filesize (set in gradle.properties for the
// generated translation table), but the build cache keys lint's analysis on sources only. After the
// limit was raised for the 0.0.24 gate, the refusal still came back from the cache. Keying every
// lint analysis on the limit makes a changed limit run lint again.
val lintSourceSizeLimit = providers.systemProperty("idea.max.intellisense.filesize")
allprojects {
    tasks.matching { it.name.startsWith("lint") && it.name.contains("Analyze") }.configureEach {
        inputs.property("lintSourceSizeLimit", lintSourceSizeLimit).optional(true)
    }
}

// One Bouncy Castle version across every module, because the request arrives in more places
// than any single module can see. The patcher pins 1.77 and the Android build tools ask for
// 1.79, and both are inside CVE-2025-8916 (1.44 to 1.79) and CVE-2026-5588 (1.49 to 1.84);
// the reviewed release is the one gradle/libs.versions.toml pins, which says why it is that
// one. None of this reaches the payload injected into Instagram. It is the build and signing
// classpath, and the repository's rule is that a known-affected component does not stay in a
// reproducible graph.
//
// Per module this was applied twice and still missed three graphs: :extensions:shared's release
// runtime classpath, which has no force of its own, and two configurations the Android plugin
// makes for itself. The settings classpath is forced separately in settings.gradle.kts, which
// resolves before this file exists.
val reviewedBouncyCastle = libs.versions.bouncycastle.get()
val reviewedGuava = libs.versions.guava.get()
// AGP's host test tools no longer need rules here. AGP 9.5 renamed their configurations
// (unified-test-platform-gradle-work-action now) and brings Android Test Engine without gRPC or
// Netty, and that graph carries no Commons Lang or HttpClient. A listing on 2026-12-25 found no
// Netty on any resolved classpath. Lint's tool classpath still carries Commons Lang 3.16.0 and
// HttpClient 4.5.6; HttpClient is reviewed in scripts/dependency-advisory-exceptions.txt.
allprojects {
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.bouncycastle") {
                useVersion(reviewedBouncyCastle)
                because("The build classpath must use the reviewed Bouncy Castle release.")
            }
            if (requested.group == "com.google.guava" && requested.name == "guava") {
                // Include tool-created test graphs in modules without a direct Guava request.
                useVersion(reviewedGuava)
                because("The resolved dependency audit must use the reviewed Guava release.")
            }
        }
    }
}
