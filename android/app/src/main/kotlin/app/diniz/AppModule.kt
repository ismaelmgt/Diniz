package app.diniz

import android.content.Context
import app.diniz.core.designsystem.studio.PublicationCenter
import app.diniz.core.domain.PublicationRepository
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Ce que seule l'app assemble (le design system ne connaît pas Hilt), une fois pour tout le processus. */
@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    /**
     * Le centre des publications : un seul par processus, et non un par écran recréé (rotation, langue, thème). Sa file
     * d'envoi des originaux et son écoute du réseau ne tournent ainsi jamais en double.
     */
    @Provides
    @Singleton
    fun publicationCenter(@ApplicationContext context: Context, repository: PublicationRepository): PublicationCenter =
        PublicationCenter(context, repository)
}
