plugins {
    alias(libs.plugins.diniz.android.feature)
}

/**
 * Les appels audio : le bouton « Appeler » d'une conversation (par [app.diniz.core.designsystem.component.DinizCalls]),
 * l'écran d'appel, la sonnerie et le service qui garde le micro. Le son et le chiffrement sont dans :core:calls ; l'app
 * ne lie les deux qu'en debug (`debugImplementation`), comme `DINIZ_CALLS` sur l'iPhone : rien des appels n'entre dans
 * l'APK de prod tant que la démarche réglementaire n'est pas terminée.
 */
android {
    namespace = "app.diniz.feature.calls"
}

dependencies {
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
}
