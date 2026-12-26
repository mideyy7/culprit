plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    `maven-publish`
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    api(libs.serialization.json)
    testImplementation(libs.junit)
}

publishing {
    publications { create<MavenPublication>("maven") { from(components["java"]) } }
    repositories { maven { name = "bundled"; url = uri(rootProject.layout.buildDirectory.dir("repo")) } }
}
