plugins {
    java
    id("com.gradleup.shadow") version "9.4.2"
}

group = "com.embeddedt"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    maven("https://maven.blamejared.com")
    maven("https://maven.fabricmc.net")
}

dependencies {
    compileOnly("org.jetbrains:annotations:26.1.0")

    implementation("dev.nolij:zson:0.6.0-dev.5:downgraded-17")
    implementation("net.fabricmc:mapping-io:0.8.0")
    implementation("com.github.ben-manes.caffeine:caffeine:3.2.4")
    implementation("org.jsoup:jsoup:1.18.3")

    testImplementation("org.junit.jupiter:junit-jupiter:5.13.4")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<AbstractArchiveTask> {
    archiveVersion.set("")
}

tasks.jar {
    archiveClassifier.set("plain")
}

tasks.shadowJar {
    archiveClassifier.set("")
    mergeServiceFiles()
    exclude("META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/MANIFEST.MF")
    manifest {
        attributes(
            "Main-Class" to "com.embeddedt.mcdevmcp.Main",
            "Implementation-Version" to version,
        )
    }
}

tasks.assemble {
    dependsOn(tasks.shadowJar)
}
