plugins {
    `java-library`
    id("fabric-loom") version "1.13.6"
}

base {
    archivesName.set("saddle-fabric-1.21.1")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

sourceSets.main {
    java.srcDir(rootProject.file("common/1.21.1/src/main/java"))
    resources.srcDir(rootProject.file("common/resources"))
}

loom {
    runs {
        named("server") {
            programArg("--nogui")
            property("saddle.enabled", "true")
        }
        named("client") {
            property("saddle.enabled", "true")
        }
    }
}

dependencies {
    minecraft("com.mojang:minecraft:1.21.1")
    mappings(loom.officialMojangMappings())
    modImplementation("net.fabricmc:fabric-loader:0.16.10")
    modImplementation("net.fabricmc.fabric-api:fabric-api:0.116.19+1.21.1")

    implementation(project(":core"))
    include(project(":core"))
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(21)
}
