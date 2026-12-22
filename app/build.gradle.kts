// 1. 补充缺失的导入（核心修复点）
import java.util.Properties
import java.io.FileInputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.kapt")
    alias(libs.plugins.google.services)
    alias(libs.plugins.firebase.crashlytics)
}

android {
    namespace = "com.cyeam.medicine"
    compileSdk = 36

    // 2. 简化Properties引用（核心修复点：去掉java.util.前缀）
    val localProperties = Properties()
    val localPropertiesFile = rootProject.file("local.properties")
    if (localPropertiesFile.exists()) {
        // 3. 简化FileInputStream引用（核心修复点：去掉java.io.前缀）
        FileInputStream(localPropertiesFile).use { localProperties.load(it) }
    }
    val storeFile = System.getenv("KEYSTORE_FILE") ?: localProperties.getProperty("signing.storeFile")
    val storePassword = System.getenv("KEYSTORE_PASSWORD") ?: localProperties.getProperty("signing.storePassword")
    val keyAlias = System.getenv("KEY_ALIAS") ?: localProperties.getProperty("signing.keyAlias")
    val keyPassword = System.getenv("KEY_PASSWORD") ?: localProperties.getProperty("signing.keyPassword")

    defaultConfig {
        applicationId = "com.cyeam.medicine"
        minSdk = 26
        targetSdk = 34
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 2
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "v1.0.1"
        buildConfigField("String", "APP_UPDATE_URL", "\"https://www.cyeam.com/api/apps/yaobunengting/update\"")

        androidResources {
            generateLocaleConfig = true
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Room 数据库配置
        kapt {
            arguments {
                arg("room.schemaLocation", "$projectDir/schemas")
            }
        }

    }

    signingConfigs {
        create("release") {
            storeFile?.let { this.storeFile = file(it) }
            storePassword?.let { this.storePassword = it }
            keyAlias?.let { this.keyAlias = it }
            keyPassword?.let { this.keyPassword = it }
        }
    }

    // 4. 修正buildTypes语法（Kotlin DSL规范）
    buildTypes {
        getByName("release") {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            // 补充：绑定签名配置（否则release包不会用自定义签名）
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    implementation(libs.firebase.crashlytics)

    // 基础库
    implementation("androidx.core:core-ktx:1.10.1")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.activity:activity-ktx:1.8.2")
    implementation("com.google.android.material:material:1.9.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")

    // Room 数据库
    val roomVersion = "2.6.1"
    implementation("androidx.room:room-runtime:$roomVersion")
    kapt("androidx.room:room-compiler:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")

    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.1")
    implementation("androidx.health.connect:connect-client:1.1.0")
    implementation("androidx.work:work-runtime-ktx:2.10.3")

    // ViewModel & LiveData
    val lifecycleVersion = "2.6.1"
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:$lifecycleVersion")
    implementation("androidx.lifecycle:lifecycle-livedata-ktx:$lifecycleVersion")

    // RecyclerView
    implementation("androidx.recyclerview:recyclerview:1.3.0")

    // 测试库
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}
