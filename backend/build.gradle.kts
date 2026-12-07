plugins {
    java
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.spotless)
    alias(libs.plugins.graalvm.native)
}

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

dependencies {
    implementation(platform(libs.spring.boot.bom))
    testImplementation(platform(libs.testcontainers.bom))

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)  // compile-time too: PostgresErrors reads the server error's constraint name

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation(libs.archunit)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
    // Strict lint for our code only; Spring's generated AOT sources are excluded.
    if (name == "compileJava" || name == "compileTestJava") {
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
    }
}

tasks.test {
    useJUnitPlatform { excludeTags("measurement") }
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
}

// Not part of `check`: a timed load run of the real services on PostgreSQL with the production pool size.
val measureServiceLoad by tasks.registering(Test::class) {
    description = "Measures use-case throughput, latency, pool use and heap on PostgreSQL."
    group = "verification"
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform { includeTags("measurement") }
    maxHeapSize = "256m"
    // ./gradlew :backend:measureServiceLoad -Pclients=100 -Pseconds=30 -Ppool=5
    listOf("clients", "seconds", "pool").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it) }
    }
    outputs.upToDateWhen { false }
    testLogging { showStandardStreams = true }
}

tasks.bootRun {
    // Local runs use the compose.yaml database; deployed environments set their own variables.
    systemProperty("spring.profiles.active", System.getenv("SPRING_PROFILES_ACTIVE") ?: "local")
}

tasks.bootJar {
    archiveFileName = "ward-admissions.jar"
}

spotless {
    java {
        target("src/**/*.java")
        palantirJavaFormat()
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

tasks.jar {
    enabled = false
}

// Native executable (GraalVM, `./gradlew :backend:nativeCompile`) is evaluated as a
// cold-start option for free hosting; the JVM image remains the default build.
graalvmNative {
    toolchainDetection = false
    binaries.named("main") {
        imageName = "ward-admissions"
        buildArgs.addAll("--parallelism=2", "-march=compatibility")
    }
}
