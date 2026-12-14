import org.gradle.api.plugins.BasePluginExtension
import org.gradle.api.plugins.JavaPluginExtension
import org.gradle.api.publish.PublishingExtension
import org.gradle.api.publish.maven.MavenPublication

val saddleVersion = providers.gradleProperty("saddleVersion").orElse("1.0.1-SNAPSHOT").get()
val saddleMavenRepo = providers.gradleProperty("saddleMavenRepo")
    .map { file(it) }
    .orElse(layout.buildDirectory.dir("maven-repo").map { it.asFile })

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

    plugins.withId("java-library") {
        apply(plugin = "maven-publish")

        extensions.configure<JavaPluginExtension> {
            withSourcesJar()
        }

        // Publish raw Mojang-mapped sourcesJar; Fabric Loom's remapSourcesJar is unnecessary and spikes heap.
        tasks.matching { it.name == "remapSourcesJar" }.configureEach {
            enabled = false
        }

        afterEvaluate {
            val archiveName = extensions.getByType<BasePluginExtension>().archivesName.get()
            extensions.configure<PublishingExtension> {
                publications {
                    create<MavenPublication>("maven") {
                        groupId = project.group.toString()
                        artifactId = archiveName
                        version = project.version.toString()

                        when {
                            project.path == ":core" -> from(components["java"])
                            plugins.hasPlugin("fabric-loom") -> {
                                artifact(tasks.named("remapJar"))
                                artifact(tasks.named("sourcesJar"))
                            }
                            plugins.hasPlugin("net.neoforged.moddev.legacyforge") -> {
                                artifact(tasks.named("reobfJar"))
                                artifact(tasks.named("sourcesJar"))
                            }
                            else -> {
                                artifact(tasks.named("jar"))
                                artifact(tasks.named("sourcesJar"))
                            }
                        }

                        pom {
                            name.set(archiveName)
                            description.set("Saddle: agent-first harness and toolset for Minecraft mod development")
                            url.set("https://github.com/LuckJMG/saddle")
                            licenses {
                                license {
                                    name.set("MIT License")
                                    url.set("https://opensource.org/licenses/MIT")
                                }
                            }
                        }
                    }
                }
                repositories {
                    maven {
                        name = "localRepo"
                        url = saddleMavenRepo.get().toURI()
                    }
                }
            }
        }
    }
}
