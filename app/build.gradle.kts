import com.android.build.api.artifact.SingleArtifact
import java.util.zip.ZipFile
import javax.imageio.ImageIO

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
        versionCode = 55
        versionName = "4.13.1"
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
            resValue("string", "app_name", "miaokongjianshu")
            buildConfigField("Boolean", "IS_WATCH_FLAVOR", "true")
        }
        create("phone") {
            dimension = "device"
            applicationId = "com.phone.gyrotouchpad"
            resValue("string", "app_name", "miaokongjianshu")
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

// Check the actual packaged images, not their filenames: R8 renames resources
// and AAPT can recompress PNGs. Only the five launcher densities are expected.
val verifyReleaseContents = tasks.register("verifyReleaseContents") {
    group = "verification"
    description = "Build both release APKs and check their packaged artwork."
}

androidComponents.onVariants(androidComponents.selector().withBuildType("release")) { variant ->
    val title = variant.name.replaceFirstChar { it.uppercase() }
    val apks = variant.artifacts.get(SingleArtifact.APK)
    val launchers = layout.projectDirectory.dir("src/main/res").asFileTree.matching {
        include("mipmap-*/ic_launcher.png")
    }
    val verify = tasks.register("verify${title}Contents") {
        group = "verification"
        inputs.dir(apks)
        inputs.files(launchers)
        doLast {
            val expected = launchers.files.associate { file ->
                val icon = ImageIO.read(file)
                val w = icon.width
                val h = icon.height
                (w to h) to icon.getRGB(0, 0, w, h, null, 0, w)
            }
            check(expected.size == 5) { "Expected five launcher sizes" }
            val apk = apks.get().asFile.listFiles { f -> f.extension == "apk" }.orEmpty().single()
            ZipFile(apk).use { zip ->
                val pending = expected.toMutableMap()
                zip.entries().asSequence().filterNot { it.isDirectory }.forEach { entry ->
                    val path = entry.name
                    check(!path.startsWith("assets/")) { "Unexpected packaged asset: $path" }
                    if (path.startsWith("res/") && !path.endsWith(".xml")) {
                        check(path.endsWith(".png")) { "Unexpected packaged resource: $path" }
                        val image = zip.getInputStream(entry).use { ImageIO.read(it) }
                        val w = image.width
                        val h = image.height
                        val pixels = image.getRGB(0, 0, w, h, null, 0, w)
                        check(pending.remove(w to h)?.contentEquals(pixels) == true) {
                            "Unrecognised or duplicate image: $path"
                        }
                    }
                }
                check(pending.isEmpty()) { "Missing launcher sizes: ${pending.keys}" }
            }
            logger.lifecycle("${apk.name}: all five launcher images verified, no additional artwork.")
        }
    }
    verifyReleaseContents.configure { dependsOn(verify) }
    tasks.matching { it.name == "assemble$title" }.configureEach { dependsOn(verify) }
}
