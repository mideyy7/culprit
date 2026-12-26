plugins {
    alias(libs.plugins.kotlin.jvm)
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
    implementation(libs.clikt)
    testImplementation(libs.junit)
}
