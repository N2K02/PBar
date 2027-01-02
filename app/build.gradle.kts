import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = providers.gradleProperty("appVersion").orElse("1.0").get()
val versionParts = appVersion.split(".")
val versionCodeValue = (versionParts.getOrNull(0)?.toIntOrNull() ?: 1) * 10 + (versionParts.getOrNull(1)?.toIntOrNull() ?: 0)

android {
    ndkVersion = "28.2.13676358"
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("generated/nativeAppJni").get().asFile)
    namespace = "com.n2k02.pbar"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.n2k02.pbar"
        minSdk = 26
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

// Immutable shared dashboard AAR verified by library PR and signed release consumer.
val themeVersion = "0.1.0-exp-bbf520932885"
configurations.configureEach {
    resolutionStrategy.force("dev.n2k02:theme:$themeVersion")
}
dependencies {
    implementation("dev.n2k02:theme:$themeVersion") { version { strictly(themeVersion) } }
    implementation("dev.n2k02:updater:0.1.0-exp-3de2e7f2c331") { version { strictly("0.1.0-exp-3de2e7f2c331") } }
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
            // Only the independently verified exact experimental artifact is exempt from the stable minimum.
            if (version == "0.1.0-exp-3de2e7f2c331") return@forEach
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
            mapOf("theme" to themeVersion, "updater" to "0.1.0-exp-3de2e7f2c331").forEach { (artifact, version) ->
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

// Immutable artifacts verified by the shared updater/core publication and independent readback.
// Check original AAR bytes, not an AGP-transformed classes JAR, and enforce the resolved runtime graph.
val verifiedThemeSha256 = "dcb9757972cdc9c35683446157456371b9269a3ceb307e1c4f830e2b3878b812"
val verifiedUpdaterVersion = "0.1.0-exp-3de2e7f2c331"
val verifiedUpdaterSha256 = "e43e422e92539bf870eb2dd0bd4e2c20a121e082e5e4bb79f49e06c5e6b4451f"
val verifiedNetworkCoreVersion = "0.1.0-exp-504f687a4a62"
val verifiedNetworkCoreSha256 = "298842d3409e41eabb88a9b21e39bf59fed641d81588f48f4f8a75f93d39d8ed"
// PBar uses NetworkCore only for shared updater downloads.
// Substitute only the exact published full edge. Reject mixed engines rather than
// allowing packaging exclusions to conceal overlapping classes or native sonames.
configurations.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("dev.n2k02:networkcore:$verifiedNetworkCoreVersion"))
            .using(module("dev.n2k02:networkcore-updater:$verifiedNetworkCoreVersion"))
    }
}
val verifySharedUpdateArtifacts = tasks.register("verifySharedUpdateArtifacts") {
    group = "verification"
    doLast {
        val pins = listOf(
            Triple("theme", themeVersion, verifiedThemeSha256),
            Triple("updater", verifiedUpdaterVersion, verifiedUpdaterSha256),
            Triple("networkcore-updater", verifiedNetworkCoreVersion, verifiedNetworkCoreSha256),
        )
        for ((artifact, version, expectedSha) in pins) {
            val dep = dependencies.create("dev.n2k02:$artifact:$version@aar")
            val file = configurations.detachedConfiguration(dep).apply { isTransitive = false }.singleFile
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
            }
            val actualSha = digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
            check(actualSha == expectedSha) { "dev.n2k02:$artifact:$version AAR checksum mismatch" }
            logger.lifecycle("Verified original AAR dev.n2k02:$artifact:$version SHA-256 $actualSha")
        }
        // NetworkCore is an updater implementation dependency: runtime presence is mandatory,
        // it is not required to leak into the consumer compile API.
        for (name in listOf("debugCompileClasspath", "debugRuntimeClasspath", "releaseCompileClasspath", "releaseRuntimeClasspath")) {
            val graph = configurations.getByName(name).incoming.resolutionResult
            val selected = graph.allComponents.mapNotNull { it.moduleVersion }.filter { it.group == "dev.n2k02" }
            check(selected.none { it.name == "networkcore" }) { "$name contains the incompatible full NetworkCore" }
            for ((artifact, version, _) in pins) {
                val versions = selected.filter { it.name == artifact }.map { it.version }.distinct()
                check(versions == listOf(version) || (artifact == "networkcore-updater" && name.endsWith("CompileClasspath") && versions.isEmpty())) {
                    "$name resolved unverified dev.n2k02:$artifact $versions"
                }
            }
            if (name.endsWith("RuntimeClasspath")) {
                val edges = graph.allDependencies.filterIsInstance<org.gradle.api.artifacts.result.ResolvedDependencyResult>()
                    .filter { it.from.moduleVersion?.let { m -> m.group == "dev.n2k02" && m.name == "updater" } == true }
                    .filter { (it.requested as? org.gradle.api.artifacts.component.ModuleComponentSelector)?.let { req ->
                        req.group == "dev.n2k02" && req.module == "networkcore" && req.version == verifiedNetworkCoreVersion
                    } == true }
                check(edges.isNotEmpty() && edges.all { it.selected.moduleVersion?.let { m ->
                    m.group == "dev.n2k02" && m.name == "networkcore-updater" && m.version == verifiedNetworkCoreVersion
                } == true }) { "$name must substitute the exact published updater edge" }
            }
        }
    }
}
tasks.matching { it.name == "preBuild" || it.name == "check" }.configureEach {
    dependsOn(verifySharedUpdateArtifacts)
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
