plugins {
    `java-library`
    id("net.neoforged.moddev.legacyforge") version "2.0.148"
}

base {
    archivesName.set("saddle-forge-1.20.1")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(17)
    }
}

sourceSets.main {
    java.srcDir(rootProject.file("common/1.20.1/src/main/java"))
    resources.srcDir(rootProject.file("common/resources"))
}

legacyForge {
    version = "1.20.1-47.3.0"

    runs {
        create("server") {
            server()
            programArgument("--nogui")
            systemProperty("saddle.enabled", "true")
        }
        create("client") {
            client()
            systemProperty("saddle.enabled", "true")
        }
    }

    mods {
        create("saddle") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    implementation(project(":core"))
    jarJar(project(":core"))
    add("additionalRuntimeClasspath", project(":core"))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(17)
}
