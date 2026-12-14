val saddleVersion = providers.gradleProperty("saddleVersion").orElse("1.0.1-SNAPSHOT").get()

allprojects {
    group = "dev.saddle"
    version = saddleVersion

    repositories {
        mavenCentral()
    }
}

subprojects {
    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
    }

    tasks.withType<ProcessResources>().configureEach {
        val props = mapOf("version" to project.version.toString())
        inputs.properties(props)
        filesMatching(listOf("META-INF/neoforge.mods.toml", "META-INF/mods.toml", "fabric.mod.json")) {
            expand(props)
        }
    }
}
