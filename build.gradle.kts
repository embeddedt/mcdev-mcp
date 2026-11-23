import java.io.File
import java.net.URI
import java.util.zip.ZipFile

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
    implementation("com.graphql-java:graphql-java:26.2")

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

fun comparePrimerVersions(a: String, b: String): Int {
    fun key(v: String): List<Int> = v.split('.', '-').map { it.toIntOrNull() ?: -1 }
    val ka = key(a)
    val kb = key(b)
    for (i in 0 until maxOf(ka.size, kb.size)) {
        val cmp = ka.getOrElse(i) { 0 }.compareTo(kb.getOrElse(i) { 0 })
        if (cmp != 0) return cmp
    }
    return a.compareTo(b)
}

tasks.register("updatePrimers") {
    group = "primers"
    description = "Fetch migration primers from neoforged/.github at the pinned ref and bundle them into resources."
    doLast {
        val zipUrl = "https://github.com/neoforged/.github/archive/${rootProject.properties["primer_commit_ref"].toString()}.zip"
        val outDir = file("src/main/resources/primers")
        logger.lifecycle("Downloading primers from $zipUrl")

        val tmpZip = File.createTempFile("neoforged-primers", ".zip")
        tmpZip.deleteOnExit()
        URI(zipUrl).toURL().openStream().use { input ->
            tmpZip.outputStream().use { output -> input.copyTo(output) }
        }

        val indexByVersion = linkedMapOf<String, String>()
        val forgeByVersion = linkedMapOf<String, String>()
        val attribution = linkedMapOf<String, ByteArray>()

        ZipFile(tmpZip).use { zip ->
            val marker = "/primers/"
            for (entry in zip.entries()) {
                if (entry.isDirectory) continue
                val idx = entry.name.indexOf(marker)
                if (idx < 0) continue
                val rel = entry.name.substring(idx + marker.length)
                val bytes = zip.getInputStream(entry).use { it.readBytes() }
                val slash = rel.indexOf('/')
                if (slash < 0) {
                    if (rel.startsWith("LICENSE", ignoreCase = true) || rel.equals("README.md", ignoreCase = true)) {
                        attribution[rel] = bytes
                    }
                    continue
                }
                val version = rel.substring(0, slash)
                when (rel.substring(slash + 1)) {
                    "index.md" -> indexByVersion[version] = String(bytes, Charsets.UTF_8)
                    "forge.md" -> forgeByVersion[version] = String(bytes, Charsets.UTF_8)
                }
            }
        }
        tmpZip.delete()

        if (indexByVersion.isEmpty()) {
            throw GradleException("No primers found in $zipUrl — did the repo layout change?")
        }

        outDir.deleteRecursively()
        outDir.mkdirs()

        val versions = indexByVersion.keys.sortedWith(::comparePrimerVersions)
        val indexLines = mutableListOf<String>()
        for (version in versions) {
            val index = indexByVersion.getValue(version)
            val forge = forgeByVersion[version]
            val merged = if (forge != null) index.trimEnd() + "\n\n" + forge else index
            outDir.resolve("$version.md").writeText(merged, Charsets.UTF_8)
            val title = merged.lineSequence().firstOrNull { it.startsWith("# ") }
                ?.removePrefix("# ")?.trim() ?: "Minecraft $version primer"
            indexLines.add("$version\tprimers/$version.md\t$title")
        }
        outDir.resolve("index.tsv").writeText(indexLines.joinToString("\n") + "\n", Charsets.UTF_8)

        for ((fname, bytes) in attribution) {
            outDir.resolve(fname).writeBytes(bytes)
        }

        logger.lifecycle("Wrote ${versions.size} primers + index.tsv + ${attribution.size} attribution files to $outDir")
    }
}
