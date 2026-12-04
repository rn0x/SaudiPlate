plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("maven-publish")
}

android {
    namespace = "com.saudiplate.sdk"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        targetSdk = 35
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "consumer-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    androidResources {
        // ONNX files are read as byte arrays. Storing them uncompressed avoids a
        // second temporary copy for these already-compressed model files.
        noCompress += "onnx"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = false
    }

    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }

    sourceSets {
        getByName("androidTest").assets.srcDir("src/androidTest/assets")
    }
}

dependencies {
    api("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("androidx.annotation:annotation:1.9.1")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
}

publishing {
    publications {
        register<MavenPublication>("release") {
            groupId = "com.saudiplate"
            artifactId = "saudiplate-sdk"
            version = "1.0.0"
            afterEvaluate {
                from(components["release"])
            }
            pom {
                name.set("SaudiPlate SDK")
                description.set("On-device Saudi license-plate reading for Android using ONNX Runtime")
                url.set("https://github.com/rn0x/SaudiPlate")
                licenses {
                    license {
                        name.set("AGPL-3.0-only")
                        url.set("https://www.gnu.org/licenses/agpl-3.0.html")
                        distribution.set("repo")
                    }
                }
                scm {
                    connection.set("scm:git:https://github.com/rn0x/SaudiPlate.git")
                    developerConnection.set("scm:git:ssh://git@github.com/rn0x/SaudiPlate.git")
                    url.set("https://github.com/rn0x/SaudiPlate")
                }
            }
        }
    }
    repositories {
        maven {
            name = "localRepo"
            url = uri(rootProject.layout.projectDirectory.dir("maven-repo"))
        }
    }
}
