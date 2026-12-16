group = "com.optikpi.push.flutter"
version = "0.1.0"

plugins {
    id("com.android.library")
}

// Carousel and banner overlay on Android (../../android-rich, shared with the Java and React
// Native SDKs). Its code uses com.optikpi.push.R, hence this namespace.
android {
    namespace = "com.optikpi.push"
    // flutter_local_notifications needs 37 or later.
    compileSdk = maxOf(flutter.compileSdkVersion, 37)

    defaultConfig {
        minSdk = 24
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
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
