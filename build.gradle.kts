import org.gradle.plugins.signing.Sign

plugins {
    kotlin("jvm") version "2.3.21"
    kotlin("plugin.serialization") version "2.3.21"
    id("com.vanniktech.maven.publish") version "0.36.0"

}

group = "io.github.kallyas"
version = "0.1.1"

repositories {
    mavenCentral()
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.6.3")

    testImplementation(kotlin("test"))
}

kotlin {
    jvmToolchain(21)
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<Sign>().configureEach {
    onlyIf {
        gradle.startParameter.taskNames.none { taskName ->
            taskName.contains("publishToMavenLocal", ignoreCase = true) ||
                taskName.contains("publishMavenPublicationToMavenLocal", ignoreCase = true)
        }
    }
}

mavenPublishing {
    publishToMavenCentral()
    signAllPublications()
    coordinates(group.toString(), "drferrorhandler", version.toString())

    pom {
        name = "DRF Error Handler"
        description = "A small Kotlin/JVM parser that normalizes Django REST Framework error responses."
        inceptionYear = "2026"
        url = "https://github.com/kallyas/drferrorhandler"

        licenses {
            license {
                name = "MIT License"
                url = "https://opensource.org/licenses/MIT"
                distribution = "https://opensource.org/licenses/MIT"
            }
        }

        developers {
            developer {
                id = "kallyas"
                name = "kallyas"
                email = "kallyasmedia@gmail.com"
                organization = "kallyas"
                organizationUrl = "https://github.com/kallyas"
                url = "https://github.com/kallyas"
            }
        }

        scm {
            url = "https://github.com/kallyas/drferrorhandler"
            connection = "scm:git:git://github.com/kallyas/drferrorhandler.git"
            developerConnection = "scm:git:ssh://git@github.com/kallyas/drferrorhandler.git"
        }
    }
}
