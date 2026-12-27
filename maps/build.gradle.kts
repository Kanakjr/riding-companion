plugins { id("org.jetbrains.kotlin.jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    api(project(":shared"))
    api(fileTree("libs") { include("*.jar") })
    testImplementation("junit:junit:4.13.2")
}
// Real map files are large, so the tests that need them run only when told where they are.
tasks.test { environment("BIKE_MAPS", System.getenv("BIKE_MAPS") ?: ""); testLogging.showStandardStreams = true; outputs.upToDateWhen { false } }
