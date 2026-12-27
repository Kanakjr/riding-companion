plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "bike.phone"
    compileSdk = 35
    defaultConfig { applicationId = "bike.companion.phone"; minSdk = 31; targetSdk = 34; versionCode = 13; versionName = "0.13" }
    sourceSets["main"].apply { kotlin.srcDir("../dial/src"); assets.srcDir("../dial/assets"); res.srcDir("../dial/res") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation(project(":maps")) }
