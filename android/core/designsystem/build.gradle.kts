plugins {
    alias(libs.plugins.diniz.android.library)
}

android {
    namespace = "app.diniz.core.designsystem"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(libs.androidx.activity.compose)
    api(libs.compose.material.icons)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)
    // Le flux adaptatif (HLS) des vidéos : la qualité suit le débit pendant la lecture.
    implementation(libs.media3.hls)
    // Montage d'une vidéo : coupe, cadrage, mélange des sons (même famille que le lecteur).
    implementation(libs.media3.transformer)
    implementation(libs.media3.effect)
    // L'appareil des stories : aperçu, photo, vidéo d'une minute au plus.
    implementation(libs.camera.core)
    implementation(libs.camera.camera2)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.video)
    implementation(libs.camera.view)
    api(libs.coil.compose)
    implementation(libs.coil.network)
    // Les règles du montage, vérifiées sans Android.
    testImplementation(libs.kotlin.test.junit)
}
