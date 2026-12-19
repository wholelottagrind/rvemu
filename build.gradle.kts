plugins {
    kotlin("jvm") version "2.3.20"
    application
}

group = "rvemu"
version = "1.0.0"

repositories {
    mavenCentral()
}

dependencies {
    testImplementation(kotlin("test"))
    testImplementation("org.junit.jupiter:junit-jupiter-params")
}

kotlin {
    jvmToolchain(21)
}

application {
    mainClass = "rvemu.MainKt"
    applicationName = "rvemu"
}

tasks.test {
    useJUnitPlatform()
    inputs.dir("testdata")
    inputs.dir("testprogs")
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

distributions {
    main {
        contents {
            from("README.md", "SPEC.md")
            from("docs") { into("docs") }
            from("testdata") { into("testdata") }
            from("testprogs") { into("testprogs") }
        }
    }
}
