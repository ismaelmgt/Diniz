import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.kotlin.dsl.dependencies

/** Module Kotlin pur, sans Android (core:domain). */
class DinizJvmLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("org.jetbrains.kotlin.jvm")
        configureJava()
    }
}

/** Bibliothèque Android avec Compose (core:designsystem). */
class DinizAndroidLibraryPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        configureLibrary {
            configureAndroid(this)
            configureCompose(this)
        }
    }
}

/** Bibliothèque Android sans interface (core:network, core:data), avec Hilt. */
class DinizAndroidCorePlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        configureLibrary { configureAndroid(this) }
        configureHilt()
    }
}

/**
 * Feature : bibliothèque Android + Compose + Hilt, branchée sur le Domain et le design system.
 * Une feature n'a pas le droit de dépendre de core:data ou core:network (ADR 0001).
 */
class DinizAndroidFeaturePlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.library")
        configureLibrary {
            configureAndroid(this)
            configureCompose(this)
        }
        configureHilt()
        dependencies {
            add("implementation", project(":core:domain"))
            add("implementation", project(":core:designsystem"))
            add("implementation", libs.lib("androidx-lifecycle-viewmodel-compose"))
            add("implementation", libs.lib("androidx-lifecycle-runtime-compose"))
            add("implementation", libs.lib("androidx-hilt-lifecycle-viewmodel-compose"))
        }
    }
}

/** Application : assemble les features, seul module à tout connaître. */
class DinizAndroidApplicationPlugin : Plugin<Project> {
    override fun apply(target: Project) = with(target) {
        pluginManager.apply("com.android.application")
        configureApplication {
            configureAndroid(this)
            configureCompose(this)
            defaultConfig.targetSdk = libs.version("targetSdk").toInt()
        }
        configureHilt()
    }
}
