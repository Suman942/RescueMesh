plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "org.rescuemesh.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "org.rescuemesh.app"
        minSdk = 29
        targetSdk = 35
        versionCode = 1
        versionName = "0.1"
        resValue("string", "default_staging_url", providers.gradleProperty("rescueMeshStagingUrl").orElse("").get())
        resValue("bool", "allow_enrollment_reset", providers.gradleProperty("rescueMeshAllowEnrollmentReset").orElse("false").get())
    }
    buildTypes {
        debug {
            resValue("bool", "allow_enrollment_reset", "true")
            resValue(
                "string",
                "default_staging_url",
                providers.gradleProperty("rescueMeshStagingUrl")
                    .orElse("https://rescuemesh-backend-lwri.onrender.com").get(),
            )
        }
    }
    buildFeatures {
        compose = true
        resValues = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { jvmToolchain(17) }

ksp {
    arg("room.schemaLocation", "${project.projectDir}/schemas")
}

dependencies {
    implementation(project(":mesh-sdk"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.0")
    implementation("androidx.room:room-runtime:2.7.1")
    implementation("androidx.work:work-runtime:2.10.5")
    ksp("androidx.room:room-compiler:2.7.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
