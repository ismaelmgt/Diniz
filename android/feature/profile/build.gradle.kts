plugins {
    alias(libs.plugins.diniz.android.feature)
}

android {
    namespace = "app.diniz.feature.profile"
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
