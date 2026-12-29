package app.diniz

import android.app.Application
import app.diniz.core.designsystem.component.DinizCalls
import dagger.hilt.android.HiltAndroidApp
import java.util.Optional
import javax.inject.Inject

@HiltAndroidApp
class DinizApp : Application() {
    /** Les appels audio (version de dev seulement) : un appel qui arrive par le temps réel sonne tant que l'app tourne. */
    @Inject lateinit var calls: Optional<DinizCalls>

    override fun onCreate() {
        super.onCreate()
        calls.ifPresent { it.start(this) }
    }
}
