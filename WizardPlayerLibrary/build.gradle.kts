plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" // Must match kotlin version in libs.versions.toml
    id("kotlin-parcelize")
    id("maven-publish")
}

// The version of the library. Publishing it = pushing a git tag with this same number.
val libraryVersion = "1.0.0"

android {
    namespace = "com.wizardskull.library"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Travels inside the AAR: apps that shrink with R8 need nothing else
        consumerProguardFiles("consumer-rules.pro")
    }

    buildTypes {
        release {
            // Libraries should not minify on their own: the app's R8 pass does the shrinking.
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    lint {
        targetSdk = 35
    }
    testOptions {
        targetSdk = 35
    }
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

dependencies {

    // api: onMediaPlayerReady hands LibVLC's own LibVLC and MediaPlayer to the app
    api(libs.libvlc.all)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}


publishing {
    publications {
        register<MavenPublication>("release") {
            // JitPack serves it as com.github.fabian7593:Wizard-Player:<tag>
            groupId = "com.github.fabian7593"
            artifactId = "Wizard-Player"
            version = libraryVersion

            pom {
                name.set("Wizard Player")
                description.set("VLC-based video player for Android TV, phones and tablets, built with Jetpack Compose.")
                url.set("https://github.com/fabian7593/Wizard-Player")
                licenses {
                    license {
                        name.set("The Apache License, Version 2.0")
                        url.set("https://www.apache.org/licenses/LICENSE-2.0.txt")
                    }
                }
                developers {
                    developer {
                        id.set("fabian7593")
                        name.set("Arcane Coder")
                    }
                }
                scm {
                    url.set("https://github.com/fabian7593/Wizard-Player")
                }
            }

            afterEvaluate {
                from(components["release"])
            }
        }
    }
}