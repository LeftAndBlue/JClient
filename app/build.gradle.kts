import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.androidx.baselineprofile)
}

val versionProps = Properties().apply {
    val file = rootProject.file("version.properties")
    check(file.exists()) { "缺少 version.properties" }
    file.inputStream().use { load(it) }
}
val appVersionName: String = versionProps.getProperty("versionName").trim()
val appVersionCode: Int = versionProps.getProperty("versionCode").trim().toInt()

val keystoreProps = Properties().apply {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        file.inputStream().use { load(it) }
    }
}

val envKeystoreFile = System.getenv("JCLIENT_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val envKeystorePass = System.getenv("JCLIENT_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val envKeyAlias = System.getenv("JCLIENT_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val envKeyPass = System.getenv("JCLIENT_KEY_PASSWORD")?.takeIf { it.isNotBlank() }

val hasEnvSigning = envKeystoreFile != null && envKeystorePass != null && envKeyAlias != null && envKeyPass != null
val hasLocalSigning = keystoreProps.getProperty("storeFile")?.isNotBlank() == true &&
    keystoreProps.getProperty("storePassword")?.isNotBlank() == true &&
    keystoreProps.getProperty("keyAlias")?.isNotBlank() == true &&
    keystoreProps.getProperty("keyPassword")?.isNotBlank() == true

android {
    namespace = "com.jmgo.jellylite"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.jmgo.jellylite"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersionCode
        versionName = appVersionName

        buildConfigField("String", "UPDATE_OWNER", "\"LeftAndBlue\"")
        buildConfigField("String", "UPDATE_REPO", "\"JClient\"")
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (hasEnvSigning || hasLocalSigning) {
            create("release") {
                if (hasEnvSigning) {
                    storeFile = file(envKeystoreFile!!)
                    storePassword = envKeystorePass
                    keyAlias = envKeyAlias
                    keyPassword = envKeyPass
                } else {
                    storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                    storePassword = keystoreProps.getProperty("storePassword")
                    keyAlias = keystoreProps.getProperty("keyAlias")
                    keyPassword = keystoreProps.getProperty("keyPassword")
                }
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasEnvSigning || hasLocalSigning) {
                signingConfigs.getByName("release")
            } else {
                logger.warn("未检测到正式签名配置，release 暂时回退至 debug 签名")
                signingConfigs.getByName("debug")
            }
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs {
            // 压缩 APK 内原生 so，贴合 DESIGN §1.1 的 18-25 MB 单包目标
            useLegacyPackaging = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(project(":tvremote"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.coil)
    implementation(libs.coil.network.okhttp)
    implementation(libs.libmpv)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls)
    implementation(libs.androidx.media3.ui)
    implementation(libs.androidx.media3.datasource.okhttp)
    implementation(libs.androidx.metrics.performance)
    implementation(libs.androidx.profileinstaller)

    baselineProfile(project(":baselineprofile"))

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

baselineProfile {
    automaticGenerationDuringBuild = false
    saveInSrc = true
}
