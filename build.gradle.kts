plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.androidx.baselineprofile) apply false
    // 显式对齐 Kotlin Gradle Plugin 到 2.5.0（覆盖 AGP 9 内置版本与 serialization 插件一致）
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
    alias(libs.plugins.kotlin.serialization) apply false
}
