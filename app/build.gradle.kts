import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.personal.lenssticker"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.personal.lenssticker"
        // 기준 기기: 갤럭시 S25 Ultra (안드로이드 15+). 33 이상이라 사진 권한이 READ_MEDIA_* 로 나뉜다.
        minSdk = 33
        targetSdk = 36
        // GitHub Actions 빌드 번호로 올린다 (덮어 설치가 되려면 매번 커져야 함)
        versionCode = (System.getenv("LS_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("LS_VERSION_NAME") ?: "0.1.0"
    }

    // 서명 키는 저장소 밖(work/_keys/lens-sticker)에 두고, Actions 에서는 시크릿으로 받는다.
    val keystorePath: String? = System.getenv("LS_KEYSTORE")
    signingConfigs {
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storeType = "pkcs12"
                storePassword = System.getenv("LS_KEYSTORE_PASSWORD")
                keyAlias = "lenssticker"
                keyPassword = System.getenv("LS_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (keystorePath != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")

    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")

    // 덮임 확인: CameraX 분석만 쓴다 (미리보기, 찍기 없음)
    val camerax = "1.5.1"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")

    // 새 사진의 찍은 기기, 시각, 초점 거리
    implementation("androidx.exifinterface:exifinterface:1.4.1")

    // 게이트 지오펜스와 정밀 위치 (Play 서비스 위치, 앱에는 인터넷 권한 없음)
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // 시간 계산과 저장 꼴 시험 (Actions 에서만 돈다)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
