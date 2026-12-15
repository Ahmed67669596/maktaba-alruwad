plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.maktaba.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.maktaba.app"
        minSdk = 21
        targetSdk = 34
        versionCode = 25
        versionName = "2.7.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    composeOptions {
        kotlinCompilerExtensionVersion = "1.5.14"
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.06.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.navigation:navigation-compose:2.7.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.6.2")
    // كل مكتبات lifecycle موحّدة على 2.6.2 عمداً — لا تخلط الإصدارات:
    // d8 في build-tools 34 يفشل بـ NPE على LiveData$1 في livedata-core 2.8.2
    // (بيانات Kotlin 2.0 الوصفية)، بينما 2.6.2 تُحوَّل بنجاح. navigation-compose
    // ينشئ SavedStateHandle الذي يرث LiveData، وبدون livedata-core يقع التطبيق
    // فور التشغيل بـ NoClassDefFoundError.
    implementation("androidx.lifecycle:lifecycle-livedata-core:2.6.2")
    implementation("androidx.arch.core:core-runtime:2.1.0")
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // OCR عربي على الجهاز للكتب الممسوحة (ML Kit لا يدعم العربية)
    implementation("com.rmtheis:tess-two:9.1.0")
    // إشعارات FCM الفورية — تهيئة يدوية بـ FirebaseOptions في push/Push.kt،
    // بدون إضافة google-services ولا google-services.json. البناء اليدوي
    // يستخدم AARs مثبتة الإصدار في tools/deps (انظر BUILD-NOTES).
    implementation("com.google.firebase:firebase-messaging:24.0.0")
    // مشغّل الصوت/الفيديو المحلي (القصائد المنشدة/الصوتيات/الفيديوهات).
    // بدون media3-ui: عناصر التحكم مرسومة بتصميم التطبيق فوق SurfaceView.
    // البناء اليدوي يستخدم AARs مثبتة الإصدار في tools/deps.
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-common:1.4.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
