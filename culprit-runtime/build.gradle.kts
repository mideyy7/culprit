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
    // compileOnly, so measuring an app never changes the Compose version it uses.
    // Any app with Compose UI tests already has these.
    compileOnly(platform(libs.compose.bom))
    compileOnly(libs.compose.runtime)
    compileOnly(libs.compose.ui.test.junit4)
    compileOnly(libs.androidx.test.runner)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.runner)
    debugImplementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.compose.material3)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.junit)
}

publishing {
    publications {
        register<MavenPublication>("release") { afterEvaluate { from(components["release"]) } }
    }
    repositories { maven { name = "bundled"; url = uri(rootProject.layout.buildDirectory.dir("repo")) } }
}
