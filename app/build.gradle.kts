import java.io.File
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

ksp { arg("room.schemaLocation", "$projectDir/schemas") }

val localProps = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) file.inputStream().use(::load)
}

fun releaseSigningOption(envName: String, propName: String, trim: Boolean = true): String? {
    val raw = System.getenv(envName)?.takeIf { it.isNotEmpty() }
        ?: localProps.getProperty(propName)?.takeIf { it.isNotEmpty() }
        ?: return null
    val value = if (trim) raw.trim() else raw
    return value.takeIf { it.isNotEmpty() }
}

val releaseStoreFilePath = releaseSigningOption("SINGALARM_STORE_FILE", "singalarm.release.storeFile")
val releaseStorePassword = releaseSigningOption("SINGALARM_STORE_PASSWORD", "singalarm.release.storePassword", trim = false)
val releaseKeyAlias = releaseSigningOption("SINGALARM_KEY_ALIAS", "singalarm.release.keyAlias")
val releaseKeyPassword = releaseSigningOption("SINGALARM_KEY_PASSWORD", "singalarm.release.keyPassword", trim = false)
val releaseSigningValues = listOf(releaseStoreFilePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
val hasAnyReleaseSigning = releaseSigningValues.any { it != null }
val hasAllReleaseSigning = releaseSigningValues.all { it != null }

val resolvedReleaseStoreFile: File? = releaseStoreFilePath?.let { path ->
    File(path).let { if (it.isAbsolute) it else rootProject.file(path) }
}
val releaseSigningError: String? = when {
    hasAnyReleaseSigning && !hasAllReleaseSigning ->
        "Incomplete release signing configuration. Provide all 4 values via env " +
            "(SINGALARM_STORE_FILE, SINGALARM_STORE_PASSWORD, SINGALARM_KEY_ALIAS, SINGALARM_KEY_PASSWORD) " +
            "or local.properties (singalarm.release.*), or omit all 4 to fall back to debug signing."
    hasAllReleaseSigning && (resolvedReleaseStoreFile == null || !resolvedReleaseStoreFile.isFile) ->
        "Release keystore file not found: ${resolvedReleaseStoreFile?.path}"
    else -> null
}
val useConfiguredReleaseSigning = hasAllReleaseSigning && releaseSigningError == null

android {
    namespace = "com.singalarm"
    compileSdk = 35
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.singalarm"
        minSdk = 31
        targetSdk = 35
        versionCode = 2
        versionName = "0.1.1-test.1"
    }
    signingConfigs {
        if (useConfiguredReleaseSigning && resolvedReleaseStoreFile != null) {
            create("release") {
                storeFile = resolvedReleaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = when {
                useConfiguredReleaseSigning -> signingConfigs.getByName("release")
                !hasAnyReleaseSigning -> signingConfigs.getByName("debug")
                else -> null
            }
        }
    }
    buildFeatures { compose = true }
    androidResources {
        localeFilters += listOf("en", "zh-rCN", "ja", "ko")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

val signingValidationError = releaseSigningError
if (signingValidationError != null) {
    tasks.matching { it.name.contains("Release") }.configureEach {
        doFirst {
            throw GradleException(signingValidationError)
        }
    }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.room:room-ktx:2.7.1")
    ksp("androidx.room:room-compiler:2.7.1")
    testImplementation("junit:junit:4.13.2")
}
