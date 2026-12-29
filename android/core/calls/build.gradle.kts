plugins {
    alias(libs.plugins.diniz.android.core)
}

/**
 * Les appels audio à deux (protocole commun avec l'iPhone) : signalisation, WebRTC (pair à pair) et l'échange de clés
 * hybride X25519 + ML-KEM-768. Seul module à dépendre de WebRTC (`io.github.webrtc-sdk:android`), et l'app ne le lie
 * qu'en debug (`debugImplementation`), comme `DINIZ_CALLS` sur l'iPhone : ni WebRTC ni ce chiffrement n'entrent dans
 * l'APK de prod tant que la démarche réglementaire n'est pas terminée. L'écran et les services sont dans :feature:calls.
 */
android {
    namespace = "app.diniz.core.calls"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:network"))
    implementation(project(":core:data"))
    implementation(libs.webrtc.android)
    implementation(libs.bouncycastle.prov)
    // Le chiffrement des appels, vérifié sans Android (aller-retour, tailles, vecteurs fixes).
    testImplementation(libs.kotlin.test.junit)
}
