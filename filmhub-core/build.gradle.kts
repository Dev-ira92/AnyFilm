plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.euthopiar.core"
    compileSdk = 36
    buildFeatures { buildConfig = true }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        buildConfigField("String", "SUBDL_API_KEY", "\"\"")
        buildConfigField("String", "TRAKT_CLIENT_ID", "\"\"")
        buildConfigField("String", "TRAKT_CLIENT_SECRET", "\"\"")
        buildConfigField("String", "SIMKL_CLIENT_ID", "\"\"")
        buildConfigField("String", "TMDB_API_KEY", "\"\"")
        buildConfigField("String", "FREEKZ_KEY_TOKEN", "\"\"")
        buildConfigField("String", "SUPABASE_URL", "\"\"")
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"\"")
        buildConfigField("String", "GOOGLE_WEB_CLIENT_ID", "\"\"")
        buildConfigField("String", "GIFT_RECEIPT_PUBLIC_KEY", "\"\"")
        buildConfigField("String", "GIFT_WORKER_BASE_URL", "\"https://euthopiar-gifts.sehgalvansh716.workers.dev\"")
        buildConfigField("String", "STATIC_CATALOG_BASE_URL", "\"https://thearcreactorguy.github.io/Euthopiar-Catalogs\"")
        buildConfigField("boolean", "IS_SIDELOAD_BUILD", "true")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(files("libs/quickjs-kt.jar"))
    compileOnly(files("libs/lib-nuvio-engine-android-0.1.6.aar"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:logging-interceptor:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("com.fasterxml.jackson.module:jackson-module-kotlin:2.16.1")
    implementation("com.dylibso.chicory:runtime:1.0.0")
    implementation("com.google.android.material:material:1.12.0")
    compileOnly(platform("androidx.compose:compose-bom:2024.11.00"))
    compileOnly("androidx.compose.runtime:runtime")
}
