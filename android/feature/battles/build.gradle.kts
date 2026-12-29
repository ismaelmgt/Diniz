plugins {
    alias(libs.plugins.diniz.android.feature)
}

android {
    namespace = "app.diniz.feature.battles"
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
