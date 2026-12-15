plugins { alias(libs.plugins.android.application) }
android {
    namespace = "io.linguaspace.sample"
    compileSdk = 37
    defaultConfig { minSdk = 37; targetSdk = 37; versionCode = 1; versionName = "1" }
    flavorDimensions += "fixture"
    productFlavors {
        create("atlas") { dimension = "fixture"; applicationIdSuffix = ".atlas"; resValue("string","title","Atlas") }
        create("harbor") { dimension = "fixture"; applicationIdSuffix = ".harbor"; resValue("string","title","Harbor") }
        create("forest") { dimension = "fixture"; applicationIdSuffix = ".forest"; resValue("string","title","Forest") }
    }
    buildFeatures { resValues = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
