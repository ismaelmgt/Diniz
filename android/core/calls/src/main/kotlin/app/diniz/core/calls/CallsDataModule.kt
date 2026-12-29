package app.diniz.core.calls

import app.diniz.core.domain.VoiceCalls
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

/** Les appels audio à deux : un seul gestionnaire pour toute l'app (version de dev seulement). */
@Module
@InstallIn(SingletonComponent::class)
object CallsDataModule {
    @Provides fun voiceCalls(manager: VoiceCallManager): VoiceCalls = manager
}
