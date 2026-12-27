plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "bike.watch"
    compileSdk = 35
    // What goes on the watch. A debug build is never compiled ahead of time, and the pulse then keeps a whole core busy.
    // Same key as debug, so either installs over the other.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug"); isMinifyEnabled = false } }
    defaultConfig { applicationId = "bike.companion.watch"; minSdk = 30; targetSdk = 34; versionCode = 17; versionName = "0.17" }
    sourceSets["main"].apply { kotlin.srcDir("../dial/src"); assets.srcDir("../dial/assets"); res.srcDir("../dial/res") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies { implementation(project(":shared")) }
