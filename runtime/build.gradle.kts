plugins { alias(libs.plugins.android.library) }
android {
    namespace = "com.coke.nestspace"
    compileSdk = 37
    ndkVersion = "30.0.16248370"
    defaultConfig {
        minSdk = 37
        ndk { abiFilters += "arm64-v8a" }
        consumerProguardFiles("consumer-rules.pro")
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.22.1" } }
    buildFeatures { aidl = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hiddenapibypass)
}
dependencies { testImplementation(libs.junit) }

// Only this small Java entry point shares the Unity player's class loader.
// D8 output is bundled as a signed asset, never fetched from the network.
val playerClasses = tasks.register<JavaCompile>("compilePlayerBridge") {
    source("src/player")
    classpath = files()
    options.release.set(17)
    destinationDirectory.set(layout.buildDirectory.dir("player/classes"))
}
val playerAssets = layout.buildDirectory.dir("generated/playerAssets")
val playerSdk = androidComponents.sdkComponents.sdkDirectory
val dexPlayer = tasks.register<JavaExec>("dexPlayerBridge") {
    val bridge = playerClasses.flatMap { it.destinationDirectory.file("io/linguaspace/player/TextBridge.class") }
    inputs.file(bridge)
    outputs.dir(playerAssets)
    classpath = files(playerSdk.map { it.file("build-tools/37.0.0/lib/d8.jar") })
    mainClass.set("com.android.tools.r8.D8")
    doFirst {
        val out = playerAssets.get().asFile.apply { mkdirs() }
        args("--min-api", "37", "--output", out.resolve("lingua-player.jar").absolutePath,
            bridge.get().asFile.absolutePath)
    }
}
androidComponents.onVariants { variant ->
    variant.sources.assets?.addStaticSourceDirectory("build/generated/playerAssets")
}
tasks.named("preBuild").configure { dependsOn(dexPlayer) }

