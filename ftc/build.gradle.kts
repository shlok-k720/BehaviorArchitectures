import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
    kotlin("android")
    `maven-publish`
}

android {
    namespace = "com.rmsftc.ftc"
    compileSdk = 30

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_1_8
        // FTC SDK 12.0.0 and Sloth/Sinister are compiled with Kotlin 2.4
        // (metadata 2.4.0); this project's compiler is 2.1.20, which reads
        // metadata up to 2.2.0. Without this flag those classes are
        // "incompatible" and the FIR checker crashes reporting them
        // ("source must not be null" in FirIncompatibleClassTypeChecker).
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

dependencies {
    // The core types are part of this module's public API.
    api(project(":fsm"))
    api(project(":cmd1"))
    api(project(":behaviorTrees"))
    api(project(":cmd2"))
    api(project(":dataflow"))
    api(project(":actors"))
    api(project(":goap"))

    // Re-export all of FTCUtils' runtime modules, so a consumer only
    // has to depend on this artifact (BehaviorArchitectures:ftc) and
    // still gets FTCUtils on its compile and runtime classpaths --
    // no separate FTCUtils dependency line needed. Explicit api on
    // each module, rather than relying on ftcutils:ftc re-exporting
    // core/telemetry/health/power itself, so the guarantee is BA's
    // own and survives FTCUtils changing its internal wiring.
    // Deliberately NOT test-utils: it drags JUnit/Mockito into robot
    // apps; consumers add it themselves as testImplementation.
    api(libs.ftcutils.core)
    api(libs.ftcutils.logger)
    api(libs.ftcutils.telemetry)
    api(libs.ftcutils.health)
    api(libs.ftcutils.power)
    api(libs.ftcutils.ftc)

    // Kotlin types appear in the public API, so the stdlib must reach consumers.
    api(kotlin("stdlib"))

    // Provided by the host robot app at runtime. Compile against the same
    // version the consuming Quickstart uses; never use implementation here.
    // Tests load real SDK classes (LinearOpMode, Telemetry) at runtime, so
    // the SDK must be on the test runtime classpath too, not just compile.
    compileOnly(libs.bundles.ftc)
    testImplementation(libs.bundles.ftc)

    // FTCUtils' published classes reference these in their signatures
    // (DaemonManager.DaemonFinder implements Sinister's Scanner; core's
    // Pose/Vector/DriveVector extend Pedro types) but FTCUtils declares
    // them runtime/compileOnly, so they are not on this module's compile
    // classpath by default. Without them the Kotlin FIR checker crashes
    // ("source must not be null") on the unresolvable supertypes.
    compileOnly(libs.sloth)
    compileOnly(libs.pedropathing.core)

    // Optional: uncomment if you wire up FTC Dashboard graphing in the OpModes.
    // compileOnly("com.acmerobotics.dashboard:dashboard:0.4.16")

    // JUnit 4 for the local unit tests (the template ExampleUnitTest uses
    // org.junit.Test / org.junit.Assert).
    testImplementation(libs.junit)
    // JUnit 5 for the moved builder tests and the converter/manager tests.
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.junit.platform.suite)
    // Lets the JUnit 4 tests keep running under the JUnit Platform.
    testImplementation(libs.junit.vintage.engine)
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = project.group.toString()
            artifactId = "ftc"
            version = project.version.toString()

            afterEvaluate {
                from(components["release"])
            }
        }
    }
}