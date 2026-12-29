package app.diniz

import androidx.compose.runtime.Composable
import app.diniz.core.designsystem.component.DinizLiveScreens
import app.diniz.core.designsystem.studio.PublicationCenter
import app.diniz.feature.live.rememberLiveScreens

/**
 * Version de dev : les directs (LiveKit) sont là, comme `DINIZ_LIVE` sur l'iPhone. La version de prod a son propre
 * fichier (src/release), qui ne connaît pas `:feature:live` et rend `null`.
 */
@Composable
internal fun dinizLive(publications: PublicationCenter): DinizLiveScreens? = rememberLiveScreens(publications)
