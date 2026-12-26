plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

application {
    applicationName = "culprit"
    mainClass.set("io.github.mideyy7.culprit.cli.MainKt")
}

dependencies {
    implementation(project(":culprit-model"))
    // The native terminal helpers print warnings on recent Java versions, and Culprit prints plain text.
    implementation(libs.clikt) {
        exclude(group = "com.github.ajalt.mordant", module = "mordant-jvm-jna")
        exclude(group = "com.github.ajalt.mordant", module = "mordant-jvm-ffm")
        exclude(group = "com.github.ajalt.mordant", module = "mordant-jvm-graal-ffi")
    }
    testImplementation(libs.junit)
}

// Ship the library inside the command, so an app being compared does not need to depend on it.
val library = files(rootProject.layout.buildDirectory.dir("repo")) {
    builtBy(
        ":culprit-model:publishMavenPublicationToBundledRepository",
        ":culprit-runtime:publishReleasePublicationToBundledRepository",
    )
}
distributions { main { contents { from(library) { into("repo") } } } }
