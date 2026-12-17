// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
}

// Arranca los dos backends locales (solo Windows).
tasks.register<Exec>("iniciarBackends") {
    workingDir(rootDir)
    environment("JAVA_HOME", System.getProperty("java.home"))
    commandLine("cmd", "/c", ".\\tiotec.cmd", "iniciar")
}

tasks.register<Exec>("detenerBackends") {
    workingDir(rootDir)
    commandLine("cmd", "/c", ".\\tiotec.cmd", "detener")
}