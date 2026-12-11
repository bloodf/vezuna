import java.io.File

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.compose") version "1.12.2"
    alias(libs.plugins.kover)
}

val lvlPublicKey = providers.gradleProperty("VEZUNA_LVL_PUBLIC_KEY")
    .orElse(providers.environmentVariable("VEZUNA_LVL_PUBLIC_KEY"))
    .orElse("")

// Release signing comes from Gradle properties or same-named environment variables; never commit values.
fun signingValue(name: String): String? =
    providers.gradleProperty(name).orElse(providers.environmentVariable(name)).orNull?.takeIf { it.isNotBlank() }

val releaseStoreFile = signingValue("VEZUNA_UPLOAD_STORE_FILE")
val releaseStorePassword = signingValue("VEZUNA_UPLOAD_STORE_PASSWORD")
val releaseKeyAlias = signingValue("VEZUNA_UPLOAD_KEY_ALIAS")
val releaseKeyPassword = signingValue("VEZUNA_UPLOAD_KEY_PASSWORD")
val releaseSigningConfigured = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { it != null }
// Debug and test builds fall back to 1 / 1.0; release tasks refuse to run unless both are set explicitly (verifyReleaseVersion).
val rawVersionCode = providers.gradleProperty("VEZUNA_VERSION_CODE").orNull
val rawVersionName = providers.gradleProperty("VEZUNA_VERSION_NAME").orNull?.takeIf { it.isNotBlank() }
val releaseVersionCode = rawVersionCode?.toIntOrNull() ?: 1
val releaseVersionName = rawVersionName ?: "1.0"

android {
    assetPacks += listOf(":model_asset_pack")
    namespace = "app.vezuna"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.vezuna"
        minSdk = 26
        targetSdk = 37
        versionCode = releaseVersionCode
        versionName = releaseVersionName
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "LVL_PUBLIC_KEY", "\"${lvlPublicKey.get()}\"")
    }

    signingConfigs {
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        debug {
            buildConfigField("boolean", "DEBUG_PREMIUM_BYPASS", "true")
        }
        create("localPad") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".padtest"
            versionNameSuffix = "-padtest"
            matchingFallbacks += listOf("debug")
            // Local bundletool tests must not depend on a real Play license.
            // This override belongs only to this separately installed debug variant.
            buildConfigField("String", "LVL_PUBLIC_KEY", "\"\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "DEBUG_PREMIUM_BYPASS", "false")
            if (releaseSigningConfigured) signingConfig = signingConfigs.getByName("release")
        }
    }
    // Research instrumentation must explicitly target the separately installed app.
    testBuildType = providers.gradleProperty("vezuna.localPadInstrumentation").map { value ->
        require(value == "true" || value == "false") {
            "vezuna.localPadInstrumentation must be true or false"
        }
        if (value == "true") "localPad" else "debug"
    }.getOrElse("debug")
    if (testBuildType == "localPad") {
        sourceSets.getByName("androidTest").kotlin.srcDir("src/localPadResearchAndroidTest/java")
    }
    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.srcDir("${rootDir}/shared/build/intermediates/assets/androidMain")
    sourceSets["androidTest"].assets.srcDir(layout.buildDirectory.dir("generated/modelSmokeAssets").get().asFile)
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE", "META-INF/LICENSE.txt", "META-INF/NOTICE", "META-INF/NOTICE.txt")
    }
}

dependencies {
    implementation(project(":shared"))
    implementation(libs.compose.runtime)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(compose.components.resources)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.datetime)
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.11.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("com.google.android.play:asset-delivery:2.3.0")

    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("junit:junit:4.13.2")

    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation(libs.llamatik.android.core)
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core-ktx:1.7.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.4.1")
}

tasks.named("preBuild") { dependsOn(":shared:copyAndroidMainComposeResourcesToAndroidAssets") }

val verifyReleaseSigning = tasks.register("verifyReleaseSigning") {
    val configured = releaseSigningConfigured
    val storeFileResolved = releaseStoreFile?.let { file(it) }
    doLast {
        check(configured) {
            "Release signing not configured. Set VEZUNA_UPLOAD_STORE_FILE, VEZUNA_UPLOAD_STORE_PASSWORD, VEZUNA_UPLOAD_KEY_ALIAS, VEZUNA_UPLOAD_KEY_PASSWORD (see docs/RELEASING.md)."
        }
        check(storeFileResolved!!.isFile) { "Keystore not found: $storeFileResolved" }
    }
}
val verifyReleaseVersion = tasks.register("verifyReleaseVersion") {
    val code = rawVersionCode
    val name = rawVersionName
    doLast {
        check(code != null && (code.toIntOrNull() ?: 0) > 0) {
            "Release version code missing or not a positive integer. Pass -PVEZUNA_VERSION_CODE=<n> (see docs/RELEASING.md)."
        }
        check(name != null) {
            "Release version name missing. Pass -PVEZUNA_VERSION_NAME=<x.y> (see docs/RELEASING.md)."
        }
    }
}
tasks.configureEach {
    if (name == "packageRelease" || name == "bundleRelease") dependsOn(verifyReleaseSigning, verifyReleaseVersion)
}

// Proves streaming model installs never need a model-sized heap.
tasks.withType<Test>().configureEach { maxHeapSize = "512m" }

// Coverage of the Android shell (JVM unit tests only; instrumented tests are not measured). UI and generated code are excluded.
kover {
    reports {
        filters {
            excludes {
                annotatedBy("androidx.compose.runtime.Composable")
                classes("*.BuildConfig", "*.R", "*.R\$*", "*ComposableSingletons*", "*\$\$serializer")
            }
        }
        // Measured 11.5% line coverage on 2026-11-02: most of the shell is Activities and platform glue that only instrumented
        // tests reach. The floor stops regressions; raise it as JVM tests are added. The 80% gate stays on :shared domain/data.
        verify {
            rule { minBound(11) }
        }
    }
}
