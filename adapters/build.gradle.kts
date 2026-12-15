plugins { alias(libs.plugins.android.library) }
android {
    namespace = "io.linguaspace.adapters"
    compileSdk = 37
    defaultConfig { minSdk = 37 }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(project(":translation"))
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
}
