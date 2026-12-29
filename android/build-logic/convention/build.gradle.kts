plugins {
    `kotlin-dsl`
}

dependencies {
    compileOnly(libs.android.gradle.plugin)
    compileOnly(libs.kotlin.gradle.plugin)
    compileOnly(libs.compose.gradle.plugin)
    compileOnly(libs.ksp.gradle.plugin)
    compileOnly(libs.hilt.gradle.plugin)
}

gradlePlugin {
    plugins {
        register("androidApplication") {
            id = "diniz.android.application"
            implementationClass = "DinizAndroidApplicationPlugin"
        }
        register("androidLibrary") {
            id = "diniz.android.library"
            implementationClass = "DinizAndroidLibraryPlugin"
        }
        register("androidCore") {
            id = "diniz.android.core"
            implementationClass = "DinizAndroidCorePlugin"
        }
        register("androidFeature") {
            id = "diniz.android.feature"
            implementationClass = "DinizAndroidFeaturePlugin"
        }
        register("jvmLibrary") {
            id = "diniz.jvm.library"
            implementationClass = "DinizJvmLibraryPlugin"
        }
    }
}
