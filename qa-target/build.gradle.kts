plugins { id("com.android.application") }
android {
 namespace = "dev.junseo.oneinstall.fixture"
 compileSdk = 36
 buildToolsVersion = "36.0.0"
 defaultConfig { applicationId = "dev.junseo.oneinstall.fixture"; minSdk = 30; targetSdk = 36; versionCode = 1; versionName = "1.0" }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
