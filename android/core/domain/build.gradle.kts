plugins {
    alias(libs.plugins.diniz.jvm.library)
}

dependencies {
    // Déjà présente dans l'app (lifecycle) : déclarée ici pour la session de don (AuraGiftSession).
    implementation(libs.kotlinx.coroutines.core)
}
