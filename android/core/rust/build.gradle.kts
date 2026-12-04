// tmovie-core (private/rust/core), the core every TMovie app shares: libtmovie_core.so for each CPU plus the
// Kotlin that UniFFI writes for it (package com.thientech.tmovie.core.model). Nothing here is written by hand
// except the download ([com.thientech.tmovie.core.rust.Core]). Needs Rust, the Android targets and cargo-ndk
// (private/rust/README.md).
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.thientech.tmovie.core.rust"
    buildFeatures.compose = false  // no UI here (the root build turns Compose on for every library)
    defaultConfig.consumerProguardFiles("consumer-rules.pro")
}

val repoRoot = rootDir.parentFile
val cargo = File(System.getProperty("user.home"), ".cargo/bin/cargo").takeIf { it.exists() }?.path ?: "cargo"
val sdkDir = rootDir.resolve("local.properties").takeIf { it.exists() }
    ?.readLines()?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=') ?: System.getenv("ANDROID_HOME")
val jniOut = layout.buildDirectory.dir("rust/jniLibs")
val kotlinOut = layout.buildDirectory.dir("generated/uniffi")
val rustSources = fileTree(repoRoot.resolve("private/rust")) { exclude("**/target/**") }

val buildRustCore by tasks.registering(Exec::class) {
    description = "Builds tmovie-core for the app's CPUs with cargo-ndk."
    workingDir = repoRoot
    inputs.files(rustSources, repoRoot.resolve("Cargo.toml"), repoRoot.resolve("Cargo.lock"))
    outputs.dir(jniOut)
    environment("PATH", "${File(cargo).parent}${File.pathSeparator}${System.getenv("PATH")}")
    sdkDir?.let { environment("ANDROID_HOME", it) }
    commandLine(cargo, "ndk", "-t", "armeabi-v7a", "-t", "arm64-v8a", "-t", "x86_64", "-o", jniOut.get().asFile.path,
        "build", "-p", "tmovie-core", "--features", "ffi", "--profile", "android")
}

val generateBindings by tasks.registering(Exec::class) {
    description = "Writes the Kotlin for tmovie-core from the built library."
    dependsOn(buildRustCore)
    workingDir = repoRoot
    inputs.dir(jniOut)
    outputs.dir(kotlinOut)
    // The copy cargo-ndk makes is stripped of the symbols UniFFI reads, so read cargo's own output.
    commandLine(cargo, "run", "-q", "-p", "uniffi-bindgen", "--", "generate", "--no-format", "--language", "kotlin",
        "--library", repoRoot.resolve("target/aarch64-linux-android/android/libtmovie_core.so").path, "--out-dir", kotlinOut.get().asFile.path)
}

// Unit tests call the same Kotlin into a build of the library for this computer (JNA's desktop jar).
val buildHostCore by tasks.registering(Exec::class) {
    workingDir = repoRoot
    inputs.files(rustSources)
    outputs.dir(repoRoot.resolve("target/debug"))
    commandLine(cargo, "build", "-q", "-p", "tmovie-core", "--features", "ffi")
}
tasks.withType<Test>().configureEach {
    dependsOn(buildHostCore)
    systemProperty("jna.library.path", repoRoot.resolve("target/debug").path)
}

android.sourceSets["main"].jniLibs.srcDir(jniOut)
android.sourceSets["main"].kotlin.srcDir(kotlinOut)
tasks.named("preBuild") { dependsOn(generateBindings) }

dependencies {
    api(libs.jna) { artifact { type = "aar" } }
    api(libs.kotlinx.coroutines.android)
    api(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.jna)
}
