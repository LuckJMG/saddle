plugins {
    `java-library`
}

base {
    archivesName.set("saddle-core")
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}

dependencies {
    api("com.google.code.gson:gson:2.10.1")
    // Minecraft provides Log4j 2 at runtime; 2.17.0 keeps the API inside what Minecraft 1.18+ ships.
    compileOnly("org.apache.logging.log4j:log4j-core:2.17.0")

    testImplementation(platform("org.junit:junit-bom:5.11.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.apache.logging.log4j:log4j-core:2.17.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}
