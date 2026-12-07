plugins {
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.graalvm.native) apply false
}

allprojects {
    group = "io.github.abdallahalhiary.wardadmissions"
    version = "0.1.0-SNAPSHOT"
}
