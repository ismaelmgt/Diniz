plugins {
    alias(libs.plugins.diniz.android.application)
}

android {
    namespace = "app.diniz"
    defaultConfig {
        applicationId = "app.diniz.android"
        versionCode = 1
        versionName = "0.1.0"
    }
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(project(":feature:feed"))
    implementation(project(":feature:echo"))
    implementation(project(":feature:battles"))
    implementation(project(":feature:profile"))
    implementation(project(":feature:messages"))
    // Les directs (LiveKit et son WebRTC) : version de dev seulement, comme `DINIZ_LIVE` sur l'iPhone. Jamais
    // `implementation` : l'APK de prod n'en contient rien tant que la démarche réglementaire n'est pas terminée.
    debugImplementation(project(":feature:live"))
    // Les appels audio (WebRTC, X25519 + ML-KEM) : version de dev seulement, comme `DINIZ_CALLS` sur l'iPhone (même
    // raison : WebRTC est un moyen de cryptologie, la démarche réglementaire n'est pas terminée).
    debugImplementation(project(":core:calls"))
    debugImplementation(project(":feature:calls"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    // Même bibliothèque que les modules d'écrans : la racine lit le compte connecté (ouverture des profils).
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
}
