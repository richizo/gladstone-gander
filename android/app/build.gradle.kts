plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
}

// trava só o que vai no APK; é esse arquivo que o OSV-Scanner lê
configurations.matching { it.name == "releaseRuntimeClasspath" }.configureEach {
    resolutionStrategy.activateDependencyLocking()
}

android {
    namespace = "io.github.richizo.gander"
    compileSdk = 37

    defaultConfig {
        applicationId = "io.github.richizo.gander"
        minSdk = 30
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        create("release") {
            storeFile = providers.gradleProperty("ganderStoreFile").orNull?.let { file(it) }
            storePassword = providers.gradleProperty("ganderStorePassword").orNull
            keyAlias = providers.gradleProperty("ganderKeyAlias").orNull
            keyPassword = providers.gradleProperty("ganderKeyPassword").orNull
        }
    }

    // bloco cifrado que só a Play lê e que muda a cada build
    dependenciesInfo {
        includeInApk = false
    }

    buildTypes {
        // release não é depurável, então o banco não sai por `adb run-as`
        release {
            // sem a chave oficial (build local) assina com a de debug para poder instalar
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile != null }
                ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.compose)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.json)
}
