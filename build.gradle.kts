plugins {
    java
}

group = "top.shenjack"
version = "0.1.0"

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        content { includeGroupByRegex("com[.]velocitypowered.*") }
    }
}

dependencies {
    val velocity = "com.velocitypowered:velocity-api:4.3.0"
    compileOnly(velocity)
    testImplementation(velocity)
    testImplementation("net.kyori:adventure-nbt:5.2.0")
    testImplementation(platform("org.junit:junit-bom:5.13.4"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("velocity-plugin.json") { expand("version" to project.version) }
}

tasks.jar {
    from(files("LICENSE", "COPYING")) { into("META-INF") }
    manifest.attributes["Implementation-Version"] = project.version
}
