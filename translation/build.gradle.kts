plugins { alias(libs.plugins.android.library) }
android {
    namespace = "io.linguaspace.translation"
    compileSdk = 37
    defaultConfig { minSdk = 37 }
    buildFeatures { aidl = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    testImplementation(libs.junit)
    testImplementation(libs.json)
}
