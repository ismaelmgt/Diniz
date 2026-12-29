plugins {
    alias(libs.plugins.diniz.android.core)
}

android {
    namespace = "app.diniz.core.data"
}

dependencies {
    implementation(project(":core:domain"))
    implementation(project(":core:network"))
    // Les appels audio (WebRTC, Bouncy Castle) sont dans :core:calls, lié à l'app en debug seulement.
}
