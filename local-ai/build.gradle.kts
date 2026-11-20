plugins {
    id("com.android.application") version "8.13.0" apply false
    // LiteRT-LM 0.17 以降は Kotlin 2.4 のメタデータで配布されるため、Kotlin 2.4 系を使う
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
