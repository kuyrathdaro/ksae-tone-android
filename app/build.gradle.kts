import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localPropertiesText = providers
    .fileContents(rootProject.layout.projectDirectory.file("local.properties"))
    .asText
    .orNull
val localProperties = Properties().apply {
    if (localPropertiesText != null) load(localPropertiesText.reader())
}

fun envValue(key: String, default: String): String =
    providers.gradleProperty(key).orNull?.trim()?.takeIf { it.isNotEmpty() }
        ?: localProperties.getProperty(key)?.trim()?.takeIf { it.isNotEmpty() }
        ?: default

fun quoteBuildConfig(value: String): String =
    "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val devApiUrl = envValue("ksae.api.dev", "http://10.0.2.2:8000")
val prodApiUrl = envValue("ksae.api.prod", "")

android {
    namespace = "com.ksaetone.app"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.ksaetone.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    flavorDimensions += "environment"
    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("String", "API_BASE_URL", quoteBuildConfig(devApiUrl))
            buildConfigField("boolean", "ALLOW_CUSTOM_API_URL", "true")
        }
        create("prod") {
            dimension = "environment"
            buildConfigField("String", "API_BASE_URL", quoteBuildConfig(prodApiUrl))
            buildConfigField("boolean", "ALLOW_CUSTOM_API_URL", "false")
        }
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.onnxruntime.android)
    testImplementation(libs.json)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}