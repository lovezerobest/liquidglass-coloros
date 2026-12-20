buildscript {
    repositories { mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.10") }
}

plugins {
    id("com.android.application") version "9.2.1"
}

android {
    namespace = "com.liquidglass"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.liquidglass"
        minSdk = 33
        targetSdk = 37
        versionCode = 5
        versionName = "0.0.4-m1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    // Kotlin 源码放在 src/main/kotlin；AGP 9 的内置 Kotlin 已注册该目录，
    // 这里显式声明一次，避免换 AGP 版本时目录语义漂移。
    sourceSets {
        getByName("main") {
            java.srcDir("src/main/kotlin")
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation("io.github.kyant0:backdrop:2.0.1")
    implementation("org.jetbrains.compose.foundation:foundation:1.12.0")
    // 编译期可见，运行期由设备上的 LSPosed 提供（不进 APK）。
    compileOnly("io.github.libxposed:api:102.0.0")
    // 设置页与框架通信所需，会带上 interface 并合并 XposedProvider。
    // 必须排除传递进来的 api：LSPosed 自己也提供这套类，打进 APK 会让模块入口
    // 解析到 APK 里的副本，宿主侧加载模块时对不上，表现为模块静默不注入。
    implementation("io.github.libxposed:service:102.0.0") {
        exclude(group = "io.github.libxposed", module = "api")
    }
}
