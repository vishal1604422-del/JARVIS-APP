
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val vc: Int = (project.findProperty("verCode") as String?)?.toIntOrNull() ?: 1

android {
    namespace = "com.vishu.jarvis2"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.vishu.jarvis2"
        minSdk = 26
        targetSdk = 34
        versionCode = vc
        versionName = "5.$vc"
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
    dependencies {
        implementation("androidx.work:work-runtime-ktx:2.10.0")
    }
}
