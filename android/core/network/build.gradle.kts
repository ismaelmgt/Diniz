plugins {
    alias(libs.plugins.diniz.android.core)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.openapi.generator)
}

android {
    namespace = "app.diniz.core.network"
    buildFeatures { buildConfig = true }
    // L'adresse du serveur, par type de build. Le temps réel (`/v1/live`) la suit : http → ws, https → wss.
    buildTypes {
        // Émulateur Android → serveur local de la machine (10.0.2.2), en HTTP (permis en debug seulement).
        getByName("debug") { buildConfigField("String", "API_BASE_URL", "\"http://10.0.2.2:8000/\"") }
        // La prod : la machine du serveur derrière Caddy, en HTTPS (la même adresse que l'iPhone, ios/Config/Info-Release.plist).
        getByName("release") { buildConfigField("String", "API_BASE_URL", "\"https://diniz.example.org/\"") }
    }
}

// Client généré à chaque compilation depuis le contrat (code-first, ADR 0001).
val generatedDir = layout.buildDirectory.dir("generated/openapi")

openApiGenerate {
    generatorName.set("kotlin")
    library.set("jvm-retrofit2")
    inputSpec.set(rootProject.file("../api/openapi.json").toURI().toString())
    outputDir.set(generatedDir.map { it.asFile.absolutePath })
    packageName.set("app.diniz.core.network.generated")
    apiPackage.set("app.diniz.core.network.generated.api")
    modelPackage.set("app.diniz.core.network.generated.model")
    globalProperties.set(mapOf("apis" to "", "models" to "", "apiTests" to "false", "modelTests" to "false", "supportingFiles" to "CollectionFormats.kt"))
    configOptions.set(
        mapOf(
            "serializationLibrary" to "kotlinx_serialization",
            "useCoroutines" to "true",
            "dateLibrary" to "string",
            "enumPropertyNaming" to "UPPERCASE",
            "omitGradleWrapper" to "true",
        ),
    )
    typeMappings.set(mapOf("UUID" to "kotlin.String", "URI" to "kotlin.String", "number" to "kotlin.Double"))
    importMappings.set(mapOf("UUID" to "kotlin.String", "URI" to "kotlin.String"))
}

android {
    sourceSets {
        getByName("main") {
            kotlin.directories.add(generatedDir.get().dir("src/main/kotlin").asFile.absolutePath)
        }
    }
}

tasks.named("preBuild") { dependsOn("openApiGenerate") }

dependencies {
    api(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    api(libs.okhttp)
    api(libs.kotlinx.serialization.json)
}
