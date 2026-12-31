plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = providers.gradleProperty("appVersion").orElse("1.0").get()
val versionParts = appVersion.split(".")
val versionCodeValue = (versionParts.getOrNull(0)?.toIntOrNull() ?: 1) * 10 + (versionParts.getOrNull(1)?.toIntOrNull() ?: 0)

android {
    ndkVersion = "28.2.13676358"
    if (providers.gradleProperty("nativeReleaseTest").orNull == "true") testBuildType = "release"
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("generated/nativeAppJni").get().asFile)
    namespace = "com.n2k02.pbar"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.n2k02.pbar"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 37
        versionCode = (findProperty("appVersionCode") as String?)?.toIntOrNull() ?: versionCodeValue
        versionName = appVersion + ((findProperty("appVersionSuffix") as String?) ?: "")
    }

    buildTypes {
        release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro") }
        debug { versionNameSuffix = "-debug" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // AndroidX Test references these annotations in its minified instrumentation APK.
    androidTestImplementation("com.google.errorprone:error_prone_annotations:2.36.0")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3:1.6.0-alpha03")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
}

dependencies {
    implementation("dev.n2k02:theme:0.1.21")
    implementation("dev.n2k02:updater:0.1.54")
    testImplementation("junit:junit:4.13.2")
}

 
// Shared updater compatibility contract: every Android build must use a pinned
// dev.n2k02:updater version >= 0.1.19. This task is also available standalone.
val verifySharedUpdaterVersion = tasks.register("verifySharedUpdaterVersion") {
    group = "verification"
    description = "Reject missing, dynamic, or outdated shared Android updater dependencies"
    doLast {
        val updaterDependencies = configurations
            .filter { it.name == "implementation" || it.name == "api" || it.name.endsWith("Implementation") }
            .flatMap { it.dependencies }
            .filter { it.group == "dev.n2k02" && it.name == "updater" }
        check(updaterDependencies.isNotEmpty()) {
            "Missing dev.n2k02:updater dependency. Require a pinned version >= 0.1.19."
        }
        updaterDependencies.forEach { dependency ->
            val version = dependency.version ?: error("dev.n2k02:updater must have a pinned version >= 0.1.19")
            val segments = version.split('.').map { it.toIntOrNull() }
            check(segments.size >= 3 && segments.all { it != null }) {
                "dev.n2k02:updater:$version is not a pinned numeric release version."
            }
            val different = segments.filterNotNull().zip(listOf(0, 1, 19))
                .firstOrNull { (actual, minimum) -> actual != minimum }
            check(different == null || different.first > different.second) {
                "dev.n2k02:updater:$version is outdated; require >= 0.1.19."
            }
        }
    }
}
// preBuild precedes both release and debug APK builds; check covers verification.
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifySharedUpdaterVersion)
}

// Check the *resolved* Material 3 implementation, not just the requested dependency.
val verifyComposeMaterial3RuntimeAbi = tasks.register("verifyComposeMaterial3RuntimeAbi") {
    group = "verification"
    description = "Check resolved Material 3 ABI and published shared pins on compile/runtime classpaths"
    doLast {
        val expected = "1.6.0-alpha03"
        listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath").forEach { name ->
            val resolved = configurations.getByName(name).incoming.resolutionResult.allComponents
                .mapNotNull { it.moduleVersion }
            val modules = resolved.filter { it.group == "androidx.compose.material3" && it.name in setOf("material3", "material3-android") }
            check(modules.isNotEmpty() && modules.all { it.version == expected }) {
                "$name resolves Material 3 $modules, expected $expected (runtime ABI mismatch)"
            }
            mapOf("theme" to "0.1.21", "updater" to "0.1.54").forEach { (artifact, version) ->
                val actual = resolved.filter { it.group == "dev.n2k02" && it.name == artifact }
                check(actual.isNotEmpty() && actual.all { it.version == version }) {
                    "$name resolves dev.n2k02:$artifact $actual, expected $version"
                }
                logger.lifecycle("$name resolved dev.n2k02:$artifact:$version")
            }
        }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifyComposeMaterial3RuntimeAbi)
}

// Build our own bounded Rust module for each existing Android ABI. No prebuilt binaries are checked in.
val buildNativeApp by tasks.registering(Exec::class) {
    val source = rootProject.layout.projectDirectory.dir("native")
    val destination = layout.buildDirectory.dir("generated/nativeAppJni")
    workingDir(source.asFile)
    inputs.files(fileTree(source.asFile) { include("src/**", "Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "build-android.sh", "jni.c") })
    outputs.dir(destination)
    commandLine("bash", source.file("build-android.sh").asFile.absolutePath, destination.get().asFile.absolutePath)
}
tasks.matching { it.name == "preBuild" || it.name.matches(Regex("merge.*JniLibFolders")) }.configureEach {
    dependsOn(buildNativeApp)
}

// Hosted Linux unit tests must execute the real native module rather than only its fallback.
if (System.getProperty("os.name").startsWith("Linux")) {
    val hostNativeOutput = layout.buildDirectory.dir("generated/nativeHostTest")
    val buildHostNativeApp by tasks.registering(Exec::class) {
        dependsOn(buildNativeApp)
        val source = rootProject.layout.projectDirectory.dir("native")
        inputs.files(fileTree(source.asFile) { include("src/**", "Cargo.toml", "Cargo.lock", "rust-toolchain.toml", "test-host.sh", "jni.c") })
        outputs.dir(hostNativeOutput)
        commandLine("bash", source.file("test-host.sh").asFile.absolutePath, hostNativeOutput.get().asFile.absolutePath)
    }
    tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
        dependsOn(buildHostNativeApp)
        systemProperty("java.library.path", hostNativeOutput.get().asFile.absolutePath)
        systemProperty("n2k02.native.required", "true")
    }
}
