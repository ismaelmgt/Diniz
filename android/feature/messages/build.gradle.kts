plugins {
    alias(libs.plugins.diniz.android.feature)
}

android {
    namespace = "app.diniz.feature.messages"
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
