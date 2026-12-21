plugins {
  id("com.android.library")
}

// OptiKPI push, Java Android: see ../README.md
android {
  namespace = "com.optikpi.push"
  compileSdk = 35

  defaultConfig {
    minSdk = 24
    consumerProguardFiles("consumer-rules.pro")
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  // PushTrackerReportTest subclasses ContextWrapper: android.jar's stubs would throw.
  testOptions.unitTests.isReturnDefaultValues = true
}

// The shared android-rich sources (carousel, banner overlay, timer, progress), through the
// typed DSL: AGP 9.3 rejects the old `android { sourceSets["main"] }` accessor with a class
// cast, and the variant API's res directories don't reach R on AGP 8.
extensions.configure<com.android.build.api.dsl.LibraryExtension> {
  sourceSets.getByName("main") {
    java.srcDir("../../android-rich/src/main/java")
    res.srcDir("../../android-rich/src/main/res")
  }
}

dependencies {
  implementation("androidx.core:core:1.13.1")
  implementation("com.google.firebase:firebase-messaging:24.1.0")

  testImplementation("junit:junit:4.13.2")
  // android.jar's org.json is a stub in local unit tests.
  testImplementation("org.json:json:20240303")
}
