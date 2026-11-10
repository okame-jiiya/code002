plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.okamejiiya.localai"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.okamejiiya.localai"
        // LiteRT-LM の GPU 実行は Android 12 以降を想定（対象は Pixel 10 Pro 以上）
        minSdk = 31
        targetSdk = 36
        versionCode = 4
        versionName = "0.4.0"
        ndk {
            // 対象端末は 64bit ARM のみ。APK を小さくする
            abiFilters += "arm64-v8a"
        }
    }

    // CI で毎回ちがう鍵になると上書きインストールできないので、デバッグ用の鍵をリポジトリに置いて固定する
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    buildFeatures {
        compose = true
    }

    packaging {
        jniLibs {
            // ネイティブライブラリを展開せず APK から直接読む（LiteRT-LM 推奨）
            useLegacyPackaging = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        warningsAsErrors = false
        // 依存ライブラリの新版通知で CI を落とさない
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // 端末内で LLM を動かす Google 公式ランタイム（Gemma 4 対応）
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.19.1")
    // 写真検索の埋め込み（EmbeddingGemma 2 を端末内で動かす）
    implementation("com.google.mediapipe:tasks-retrieval:1.2.0")
    // オンライン検索の結果ページ・Web ページから文字を取り出す
    implementation("org.jsoup:jsoup:1.22.1")

    val composeBom = platform("androidx.compose:compose-bom:2025.08.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    testImplementation("junit:junit:4.13.2")
}
