plugins {
    id("com.android.library")
}

android {
    namespace = "com.naivety.zhicolor.artwork"
    compileSdk = 37
    defaultConfig { minSdk = 31 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
}

dependencies {
    implementation(project(":artwork-contract"))
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260522")
}
