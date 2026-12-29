package app.diniz.core.designsystem.label

import androidx.compose.material.icons.Icons
import app.diniz.core.domain.tr
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Apartment
import androidx.compose.material.icons.outlined.Handyman
import androidx.compose.material.icons.outlined.Checkroom
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.outlined.FormatPaint
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.EmojiPeople
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.ui.graphics.vector.ImageVector
import app.diniz.core.domain.ArtDomain
import app.diniz.core.domain.FeedMode

/** Libellé affiché dans les filtres de domaine. */
val ArtDomain.label: String
    get() = when (this) {
        ArtDomain.CINEMA -> tr("Cinéma")
        ArtDomain.MUSIQUE -> tr("Musique")
        ArtDomain.PHOTO -> tr("Photo")
        ArtDomain.DANSE -> tr("Danse")
        ArtDomain.THEATRE -> tr("Théâtre")
        ArtDomain.ECRITURE -> tr("Écriture")
        ArtDomain.PEINTURE -> tr("Peinture")
        ArtDomain.ILLUSTRATION -> tr("Illustration")
        ArtDomain.STREETART -> tr("Street art")
        ArtDomain.NUMERIQUE -> tr("Art numérique")
        ArtDomain.MODE -> tr("Mode")
        ArtDomain.ARTISANAT -> tr("Artisanat")
        ArtDomain.ARCHITECTURE -> tr("Architecture")
        ArtDomain.SOCIETE -> tr("Société")
    }

/** Le signe du domaine, quand il n'a pas encore d'image. */
val ArtDomain.icon: ImageVector
    get() = when (this) {
        ArtDomain.CINEMA -> Icons.Outlined.Movie
        ArtDomain.MUSIQUE -> Icons.Outlined.MusicNote
        ArtDomain.PHOTO -> Icons.Outlined.PhotoCamera
        ArtDomain.DANSE -> Icons.Outlined.EmojiPeople
        ArtDomain.THEATRE -> Icons.Outlined.TheaterComedy
        ArtDomain.ECRITURE -> Icons.Outlined.EditNote
        ArtDomain.PEINTURE -> Icons.Outlined.Brush
        ArtDomain.ILLUSTRATION -> Icons.Outlined.Draw
        ArtDomain.STREETART -> Icons.Outlined.FormatPaint
        ArtDomain.NUMERIQUE -> Icons.Outlined.ViewInAr
        ArtDomain.MODE -> Icons.Outlined.Checkroom
        ArtDomain.ARTISANAT -> Icons.Outlined.Handyman
        ArtDomain.ARCHITECTURE -> Icons.Outlined.Apartment
        ArtDomain.SOCIETE -> Icons.Outlined.Campaign
    }

val FeedMode.label: String
    get() = when (this) {
        FeedMode.POUR_TOI -> tr("Pour toi")
        FeedMode.ABONNEMENTS -> tr("Abonnements")
        FeedMode.RECENT -> tr("Récent")
    }

/** Domaine d'une œuvre, ou « Libre » pour une publication sans domaine. */
val ArtDomain?.salonLabel: String
    get() = this?.label ?: tr("Libre")
