import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    `java-library`
    kotlin("jvm")
    `maven-publish`
}

java {
    sourceCompatibility = JavaVersion.VERSION_1_8
    targetCompatibility = JavaVersion.VERSION_1_8
    withSourcesJar()
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_1_8
    }
}

dependencies {
    // Kotlin types may appear in the public API, so the stdlib must be
    // visible to consumers too. kotlin("stdlib") follows the plugin version.
    api(kotlin("stdlib"))

    // Direct FTCUtils Logger use (no per-module Log wrapper): the
    // lightweight :logger module only, not all of FTCUtils core. api
    // because this module's logging.LogType implements FTCUtils'
    // LogType in its public API.
    api(libs.ftcutils.logger)

    testImplementation(libs.junit.jupiter)
}

tasks.test {
    useJUnitPlatform()
}

publishing {
    publications {
        create<MavenPublication>("release") {
            groupId = project.group.toString()
            artifactId = "dataflow"
            version = project.version.toString()

            afterEvaluate {
                from(components["java"])
            }
        }
    }
}
