plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    `maven-publish`
}

android {
    namespace = "io.github.mideyy7.culprit"
    compileSdk = 37
    defaultConfig { minSdk = 26 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    testOptions { unitTests.isIncludeAndroidResources = true }
    publishing { singleVariant("release") }
}

dependencies {
    api(project(":culprit-model"))
    api(platform(libs.compose.bom))
    api(libs.compose.runtime)
    api(libs.compose.ui.test.junit4)
    implementation(libs.androidx.test.runner)

    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.compose.material3)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") { afterEvaluate { from(components["release"]) } }
    }
}
