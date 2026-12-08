plugins {
    id("com.android.application")
}

android {
    namespace = "com.watch.gyrotouchpad"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.watch.gyrotouchpad"
        minSdk = 28
        targetSdk = 35
        versionCode = 43
        versionName = "4.10.6"
    }

    buildFeatures {
        buildConfig = true
        resValues = true
    }

    flavorDimensions += "device"
    productFlavors {
        create("watch") {
            dimension = "device"
            applicationId = "com.watch.gyrotouchpad"
            resValue("string", "app_name", "妙控键鼠")
            buildConfigField("Boolean", "IS_WATCH_FLAVOR", "true")
        }
        create("phone") {
            dimension = "device"
            applicationId = "com.phone.gyrotouchpad"
            resValue("string", "app_name", "妙控键鼠")
            buildConfigField("Boolean", "IS_WATCH_FLAVOR", "false")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
