// The Android Gradle plugin and its lint tool pull in old library versions with known CVEs. They only run
// at build time and are not part of the APK. Raise them here until AGP ships fixed versions, then delete.
buildscript {
    val patchedBuildTools = listOf(
        "com.google.guava:guava:33.7.2-jre",
        "org.apache.commons:commons-lang3:3.18.0",
        "org.apache.httpcomponents:httpclient:4.5.14",
        "org.bitbucket.b_c:jose4j:0.9.6",
        "org.bouncycastle:bcpkix-jdk18on:1.87",
        "org.bouncycastle:bcprov-jdk18on:1.87",
        "org.bouncycastle:bcutil-jdk18on:1.87",
        "org.jdom:jdom2:2.0.6.1",
    )
    extra["patchedBuildTools"] = patchedBuildTools
    dependencies {
        constraints {
            patchedBuildTools.forEach { add("classpath", it) }
        }
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
    // Held at 2.4.21: CodeQL cannot analyze Kotlin 2.5 yet, so the security scan fails on 2.5.0.
    // Go back to the current Kotlin release once CodeQL supports it: https://github.com/github/codeql/issues/23167
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

@Suppress("UNCHECKED_CAST")
val patchedBuildTools = extra["patchedBuildTools"] as List<String>

subprojects {
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        val patched = patchedBuildTools.associate { it.substringBeforeLast(':') to it.substringAfterLast(':') }
        resolutionStrategy.eachDependency {
            patched["${requested.group}:${requested.name}"]?.let {
                useVersion(it)
                because("fixes known CVEs in build-time tools")
            }
        }
    }
}
