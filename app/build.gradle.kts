import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProperties = Properties().apply {
    val propsFile = rootProject.file("keystore.properties")
    if (propsFile.exists()) {
        load(propsFile.inputStream())
    }
}

val localProperties = Properties().apply {
    val propsFile = rootProject.file("local.properties")
    if (propsFile.exists()) {
        load(propsFile.inputStream())
    }
}

fun signingProp(name: String, envVar: String, default: String): String =
    keystoreProperties.getProperty(name) ?: System.getenv(envVar) ?: default

fun stripQuotes(raw: String): String =
    when {
        raw.length >= 2 &&
            ((raw.startsWith('"') && raw.endsWith('"')) ||
                (raw.startsWith('\'') && raw.endsWith('\''))) ->
            raw.substring(1, raw.length - 1)
        else -> raw
    }

fun localProp(key: String, default: String = "", vararg aliases: String): String {
    val candidates = listOf(key) + aliases
    for (candidate in candidates) {
        val raw = localProperties.getProperty(candidate)?.trim().orEmpty()
        if (raw.isNotBlank()) return stripQuotes(raw)
    }
    return default
}

fun localBool(key: String, default: Boolean = false, vararg aliases: String): Boolean {
    val raw = localProp(key, aliases = aliases)
    return if (raw.isBlank()) default else raw.equals("true", ignoreCase = true)
}

fun buildConfigString(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "dev.stackward"
    // Compose 1.13 (compose-bom bump, #145) needs compile SDK 37.1; targetSdk is unchanged.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.stackward"
        minSdk = 28
        targetSdk = 35
        versionCode = 29
        versionName = "0.5.29-dogfood"

        buildConfigField("boolean", "DEV_PREFILL", "false")
        buildConfigField("String", "DEV_HOST", "\"\"")
        buildConfigField("String", "DEV_PORT", "\"\"")
        buildConfigField("String", "DEV_USERNAME", "\"\"")
        buildConfigField("String", "DEV_SSH_PASSWORD", "\"\"")
        buildConfigField("String", "DEV_KNOCK_SEQUENCE", "\"\"")
        buildConfigField("boolean", "DEV_USE_JUMP_HOST", "false")
        buildConfigField("String", "DEV_JUMP_HOST", "\"\"")
        buildConfigField("String", "DEV_JUMP_PORT", "\"\"")
    }

    signingConfigs {
        // The release key is never in the repo (#125). It comes from keystore.properties (local) or the
        // DOGFOOD_* environment variables (the Release APK workflow sets them from GitHub secrets).
        // Without it, CI/test builds fall back to the throwaway debug key and are never published.
        if (signingProp("dogfood.storeFile", "DOGFOOD_STORE_FILE", "").isNotEmpty()) {
            create("dogfood") {
                storeFile = file(signingProp("dogfood.storeFile", "DOGFOOD_STORE_FILE", ""))
                storePassword = signingProp("dogfood.storePassword", "DOGFOOD_STORE_PASSWORD", "")
                keyAlias = signingProp("dogfood.keyAlias", "DOGFOOD_KEY_ALIAS", "")
                keyPassword = signingProp("dogfood.keyPassword", "DOGFOOD_KEY_PASSWORD", "")
                enableV1Signing = true
                enableV2Signing = true
                enableV3Signing = false
            }
        }
    }

    val releaseSigning = signingConfigs.findByName("dogfood") ?: signingConfigs.getByName("debug")

    buildTypes {
        debug {
            val devPrefill = localBool("stackward.dev.prefill")
            buildConfigField("boolean", "DEV_PREFILL", devPrefill.toString())
            if (devPrefill) {
                buildConfigField("String", "DEV_HOST", buildConfigString(localProp("stackward.dev.host")))
                buildConfigField("String", "DEV_PORT", buildConfigString(localProp("stackward.dev.port", "22")))
                buildConfigField("String", "DEV_USERNAME", buildConfigString(localProp("stackward.dev.username")))
                buildConfigField(
                    "String",
                    "DEV_SSH_PASSWORD",
                    buildConfigString(
                        localProp("stackward.dev.sshPassword", aliases = arrayOf("stackward.dev.ssh_password")),
                    ),
                )
                buildConfigField(
                    "String",
                    "DEV_KNOCK_SEQUENCE",
                    buildConfigString(
                        localProp("stackward.dev.knockSequence", aliases = arrayOf("stackward.dev.knock_sequence")),
                    ),
                )
                buildConfigField(
                    "boolean",
                    "DEV_USE_JUMP_HOST",
                    localBool(
                        "stackward.dev.useJumpHost",
                        aliases = arrayOf("stackward.dev.use_jump_host"),
                    ).toString(),
                )
                buildConfigField(
                    "String",
                    "DEV_JUMP_HOST",
                    buildConfigString(
                        localProp("stackward.dev.jumpHost", aliases = arrayOf("stackward.dev.jump_host")),
                    ),
                )
                buildConfigField(
                    "String",
                    "DEV_JUMP_PORT",
                    buildConfigString(
                        localProp(
                            "stackward.dev.jumpPort",
                            default = "22",
                            aliases = arrayOf("stackward.dev.jump_port"),
                        ),
                    ),
                )
            }
        }
        release {
            isMinifyEnabled = false
            signingConfig = releaseSigning
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("dogfood") {
            initWith(getByName("release"))
            // Separate package ID avoids signature conflicts with older installs.
            applicationIdSuffix = ".dogfood"
            isDebuggable = false
            ndk {
                abiFilters.clear()
                abiFilters += "arm64-v8a"
            }
            matchingFallbacks += listOf("release")
            signingConfig = releaseSigning
        }
        // Tiny install-probe APK (no native libs) to diagnose sideload failures.
        create("smoke") {
            initWith(getByName("release"))
            applicationIdSuffix = ".smoke"
            versionNameSuffix = "-smoke"
            isDebuggable = false
            matchingFallbacks += listOf("release")
            signingConfig = releaseSigning
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // Compress native libs and extract at install time. Avoids Pixel
            // PackageInstaller failures with large uncompressed MediaPipe .so files.
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/versions/9/OSGI-INF/MANIFEST.MF"
            // BouncyCastle ships LICENSE/NOTICE in bcprov, bcpkix, and bcutil.
            excludes += "/META-INF/LICENSE.md"
            excludes += "/META-INF/NOTICE.md"
        }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }
}

androidComponents {
    onVariants(selector().withBuildType("smoke")) { variant ->
        // Strip every .so so the probe APK is small and has no 16 KB / ELF concerns.
        variant.packaging.jniLibs.excludes.add("**/*.so")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.12.00")

    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.fragment:fragment-ktx:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")

    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.biometric:biometric:1.4.0")
    implementation("androidx.security:security-crypto:1.1.0")

    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // SSH — Phase 1 (full BC replaces Android's stripped provider for X25519/Ed25519)
    implementation("com.hierynomus:sshj:0.50.0")
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.87")

    implementation("com.google.code.gson:gson:2.15.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")

    debugImplementation("androidx.compose.ui:ui-tooling")
}
