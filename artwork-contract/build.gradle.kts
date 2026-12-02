plugins {
    id("com.android.library")
}

android {
    namespace = "com.naivety.zhicolor.artwork.contract"
    compileSdk = 37
    defaultConfig { minSdk = 31 }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
