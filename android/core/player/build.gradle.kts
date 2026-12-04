plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android { namespace = "com.thientech.tmovie.core.player" }

dependencies {
    api(project(":core:data"))
    implementation(project(":core:designsystem"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.session)
}

// tmovie-core (rust/, shared with the web) as libtmovie_core.so for every app that uses the player: phone and TV.
// Needs Rust with the Android targets and cargo-ndk (see rust/README.md); the .so lands in build/rustJniLibs.
val rustJniLibs = layout.buildDirectory.dir("rustJniLibs")
val repoRoot = rootDir.parentFile
val cargoBin = File(System.getProperty("user.home"), ".cargo/bin")
val sdkDir = rootDir.resolve("local.properties").takeIf { it.exists() }
    ?.readLines()?.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=') ?: System.getenv("ANDROID_HOME")
val buildRustCore by tasks.registering(Exec::class) {
    description = "Builds rust/android for the app's CPUs with cargo-ndk."
    workingDir = repoRoot
    inputs.files(fileTree(repoRoot.resolve("rust")) { exclude("**/target/**") }, repoRoot.resolve("Cargo.toml"), repoRoot.resolve("Cargo.lock"))
    outputs.dir(rustJniLibs)
    environment("PATH", "${cargoBin.path}${File.pathSeparator}${System.getenv("PATH")}")
    sdkDir?.let { environment("ANDROID_HOME", it) }
    commandLine(
        cargoBin.resolve("cargo").takeIf { it.exists() }?.path ?: "cargo", "ndk", "-t", "armeabi-v7a", "-t", "arm64-v8a", "-t", "x86_64", "-o", rustJniLibs.get().asFile.path,
        "build", "-p", "tmovie-android", "--profile", "android",
    )
}
android.sourceSets["main"].jniLibs.srcDir(rustJniLibs)
tasks.named("preBuild") { dependsOn(buildRustCore) }
