package app.diniz.feature.messages

import androidx.lifecycle.ViewModel
import app.diniz.core.designsystem.component.DinizCalls
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.components.SingletonComponent
import java.util.Optional
import javax.inject.Inject

/** Les appels audio, s'ils sont dans l'app (version de dev) : sinon [calls] est nul et « Appeler » n'apparaît pas. */
@HiltViewModel
class CallButtonViewModel @Inject constructor(calls: Optional<DinizCalls>) : ViewModel() {
    val calls: DinizCalls? = calls.orElse(null)
}

/** [DinizCalls] est facultatif : seul :feature:calls, lié en debug, le fournit. */
@Module
@InstallIn(SingletonComponent::class)
abstract class OptionalCallsModule {
    @BindsOptionalOf abstract fun calls(): DinizCalls
}
