plugins {
    alias(libs.plugins.diniz.android.feature)
}

android {
    namespace = "app.diniz.feature.echo"
}

dependencies {
    implementation(libs.androidx.activity.compose)
}
