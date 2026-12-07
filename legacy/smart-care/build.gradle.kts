import java.security.MessageDigest

// The original Smart Care console application (Advanced Programming, 2025/26),
// kept unchanged as the historical baseline. Only this build file is new: the
// submission had no build tool and was compiled and tested inside Eclipse.
plugins {
    java
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

dependencies {
    testImplementation(platform(libs.junit.bom))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
}

// Fails the build if any original source file differs from the submitted bytes.
val verifyOriginalSources = tasks.register("verifyOriginalSources") {
    description = "Checks the legacy sources against the SHA-256 sums of the original submission."
    group = "verification"
    val sums = layout.projectDirectory.file("ORIGINAL-SHA256SUMS")
    val sources = layout.projectDirectory.dir("src")
    inputs.file(sums)
    inputs.dir(sources)
    doLast {
        val digest = { f: File ->
            MessageDigest.getInstance("SHA-256").digest(f.readBytes())
                .joinToString("") { "%02x".format(it) }
        }
        val files = sources.asFileTree.files.filter { it.name.endsWith(".java") }.associateBy { it.name }
        val expected = sums.asFile.readLines().filter { it.isNotBlank() }.map {
            val (hash, name) = it.trim().split(Regex("\\s+\\*?"), limit = 2)
            name to hash
        }
        check(expected.size == files.size) { "Expected ${expected.size} legacy files, found ${files.size}" }
        expected.forEach { (name, hash) ->
            val file = files[name] ?: error("Missing legacy file $name")
            check(digest(file) == hash) { "$name differs from the original submission" }
        }
    }
}

tasks.check { dependsOn(verifyOriginalSources) }

// Runs the original interactive console menu.
tasks.register<JavaExec>("run") {
    group = "application"
    description = "Runs the original Smart Care console application."
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass = "AbCode.Main"
    standardInput = System.`in`
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
}
