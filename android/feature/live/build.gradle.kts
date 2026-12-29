plugins {
    alias(libs.plugins.diniz.android.feature)
}

/**
 * Les directs : l'artiste filme son atelier, ses abonnés regardent (sans commentaires). La vidéo passe par LiveKit
 * (serveur sur la machine du serveur). Seul module à dépendre de LiveKit, et l'app ne le lie qu'en debug (`debugImplementation`) :
 * ni LiveKit ni son WebRTC n'entrent dans l'APK de prod tant que la démarche réglementaire n'est pas terminée.
 */
android {
    namespace = "app.diniz.feature.live"
}

dependencies {
    // Dépendance validée le 28 nov. 2026. Son WebRTC est préfixé (livekit.org.webrtc, libjingle à part) : il ne se
    // mêle pas de celui des appels (io.github.webrtc-sdk:android, org.webrtc), qui est dans :core:calls.
    implementation(libs.livekit.android)
    // X25519 + ML-KEM-768 + ML-DSA-65 : la clé du direct, octet pour octet comme l'iPhone (LiveCrypto.swift).
    implementation(libs.bouncycastle.prov)
    implementation(libs.androidx.activity.compose)
    // La dérivation et la transcription signée, vérifiées sans Android (vecteurs fixes communs avec l'iPhone).
    testImplementation(libs.kotlin.test.junit)
}
