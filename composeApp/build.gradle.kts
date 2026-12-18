plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

val androidRustAbis = providers.gradleProperty("androidAbis").getOrElse("arm64-v8a").split(',')
val nativeDesktopDirectory = layout.buildDirectory.dir("generated/rustDesktop")
val nativeAndroidDirectory = layout.buildDirectory.dir("generated/rustAndroid")
val nativeBuilder = rootProject.file("tools/build_native.py")
val pythonCommand = providers.gradleProperty("pythonExe").getOrElse(if (System.getProperty("os.name").startsWith("Windows")) "python" else "python3")
val rustSources = rootProject.fileTree("rust") { include("Cargo.toml", "Cargo.lock", "engine/**", "native/**") }
val penumbraSources = rootProject.fileTree("vendor/penumbra") {
    include("Cargo.toml", "LICENSE", "UPSTREAM_REVISION", "core/**")
    exclude("**/target/**")
}
val rustLicenseSources = rootProject.fileTree("third_party/native")

val buildRustHost by tasks.registering(Exec::class) {
    inputs.files(rustSources, rustLicenseSources, penumbraSources, nativeBuilder)
    inputs.property("hostOs", System.getProperty("os.name") + System.getProperty("os.arch"))
    outputs.dir(nativeDesktopDirectory)
    commandLine(pythonCommand, nativeBuilder, "--platform", "host", "--output", nativeDesktopDirectory.get().asFile)
}
val buildRustAndroid by tasks.registering(Exec::class) {
    inputs.files(rustSources, rustLicenseSources, penumbraSources, nativeBuilder)
    inputs.property("abis", androidRustAbis)
    outputs.dir(nativeAndroidDirectory)
    commandLine(pythonCommand, nativeBuilder, "--platform", "android", "--abis", androidRustAbis.joinToString(","), "--output", nativeAndroidDirectory.get().asFile)
}

kotlin {
    androidTarget()
    jvm("desktop")
    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        val jvmPlatformMain by creating { dependsOn(commonMain.get()) }
        val androidMain by getting
        androidMain.dependsOn(jvmPlatformMain)
        androidMain.dependencies { implementation(libs.androidx.activity.compose) }
        val desktopMain by getting
        desktopMain.dependsOn(jvmPlatformMain)
        desktopMain.resources.srcDir(files(nativeDesktopDirectory).builtBy(buildRustHost))
        desktopMain.dependencies { implementation(compose.desktop.currentOs) }
    }
}
android {
    namespace = "dev.amtx.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "dev.amtx.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters += androidRustAbis }
        proguardFiles("proguard-rules.pro")
    }
    sourceSets.getByName("main").jniLibs.srcDir(files(nativeAndroidDirectory).builtBy(buildRustAndroid))
    sourceSets.getByName("main").assets.apply {
        srcDir(files(nativeAndroidDirectory.map { it.dir("notices") }).builtBy(buildRustAndroid))
    }
}

tasks.matching { it.name == "desktopProcessResources" }.configureEach { dependsOn(buildRustHost) }
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(buildRustAndroid) }
tasks.withType<Test>().configureEach { jvmArgs("-Xcheck:jni") }

compose.desktop {
    application {
        mainClass = "dev.amtx.MainKt"
        buildTypes.release.proguard {
            isEnabled.set(true)
            optimize.set(true)
            obfuscate.set(false)
            configurationFiles.from(project.file("desktop-proguard-rules.pro"))
        }
        nativeDistributions {
            windows { iconFile.set(rootProject.file("artwork/amtx-icon.ico")) }
            packageName = "Amt-X"
            packageVersion = "0.1.0"
            // Build only the self-contained app image. The portable packager embeds
            // it in one executable; jpackage's EXE/MSI formats are installers.
            // Compose's jlink task already strips runtime debug data, native
            // commands, headers and man pages, retaining its minimal module set.
        }
    }
}
