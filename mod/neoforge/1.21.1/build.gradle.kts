plugins {
    `java-library`
    id("net.neoforged.moddev") version "2.0.148"
}

base {
    archivesName.set("saddle-neoforge-1.21.1")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

sourceSets.main {
    java.srcDir(rootProject.file("common/1.21.1/src/main/java"))
}

neoForge {
    version = "21.1.84"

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

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
