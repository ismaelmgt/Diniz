package app.diniz.feature.profile

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import app.diniz.core.designsystem.i18n.localPattern
import app.diniz.core.designsystem.theme.DinizFontSize
import app.diniz.core.designsystem.theme.DinizSpacing
import app.diniz.core.designsystem.theme.DinizTextStyles
import app.diniz.core.designsystem.theme.DinizTheme
import app.diniz.core.domain.DinizFailure
import app.diniz.core.domain.FileCheck
import app.diniz.core.domain.ManageWorkProtection
import app.diniz.core.domain.ProtectedWork
import app.diniz.core.domain.WorkProtection
import app.diniz.core.domain.tr
import app.diniz.core.domain.trPlural
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.MessageDigest
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ProtectionState(
    val protection: WorkProtection? = null,
    val works: List<ProtectedWork> = emptyList(),
    val worksLoaded: Boolean = false,
    val check: FileCheck? = null,
    val isWorking: Boolean = false,
    val message: String? = null,
)

/**
 * Paramètres › Protection des œuvres : chaque publication inscrite dans KHIS Rights dès qu'elle paraît (empreinte,
 * titre, date), le rattrapage des œuvres déjà en ligne, la liste des œuvres protégées et « Vérifier un fichier ».
 */
@HiltViewModel
class ProtectionViewModel @Inject constructor(
    private val manage: ManageWorkProtection,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(ProtectionState())
    val state: StateFlow<ProtectionState> = _state.asStateFlow()

    fun load() = viewModelScope.launch {
        try {
            val protection = manage.protection()
            _state.update { it.copy(protection = protection, message = null) }
        } catch (failure: DinizFailure) {
            _state.update { it.copy(message = message(failure)) }
        }
    }

    fun setEnabled(enabled: Boolean) {
        if (_state.value.protection?.isEnabled == enabled) return
        perform { _state.update { it.copy(protection = manage.setEnabled(enabled)) } }
    }

    /** « Protéger aussi mes œuvres déjà en ligne ». */
    fun protectPublished() = perform { _state.update { it.copy(protection = manage.protectPublished()) } }

    fun loadWorks() = perform { _state.update { it.copy(works = manage.works(), worksLoaded = true) } }

    /** L'empreinte du fichier est calculée ici ; seule elle part au serveur, jamais le fichier. */
    fun checkFile(uri: Uri) {
        _state.update { it.copy(check = null) }
        viewModelScope.launch {
            val digest = withContext(Dispatchers.IO) { sha256(uri) }
            if (digest == null) {
                _state.update { it.copy(message = tr("Ce fichier n'a pas pu être lu.")) }
                return@launch
            }
            perform { _state.update { it.copy(check = manage.checkFile(digest)) } }
        }
    }

    private fun perform(work: suspend () -> Unit) {
        if (_state.value.isWorking) return
        _state.update { it.copy(isWorking = true) }
        viewModelScope.launch {
            try {
                work()
                _state.update { it.copy(isWorking = false, message = null) }
            } catch (failure: DinizFailure) {
                _state.update { it.copy(isWorking = false, message = message(failure)) }
            }
        }
    }

    private fun sha256(uri: Uri): String? = runCatching {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }
    }.getOrNull()

    private fun message(failure: DinizFailure) = when (failure) {
        is DinizFailure.Rejected -> failure.reason
        else -> tr("Le serveur est injoignable. Réessaie dans un instant.")
    }
}

/** La valeur de la ligne « Protection des œuvres » : Activée ou Désactivée, une fois l'état connu. */
internal fun WorkProtection.label(): String = if (isEnabled) tr("Activée") else tr("Désactivée")

/** Protection des œuvres (C22) : le choix, ce qui est enregistré et où, puis les trois actions. */
@Composable
internal fun ProtectionPage(viewModel: ProtectionViewModel, onOpenWorks: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::checkFile)
    }
    LaunchedEffect(Unit) { viewModel.load() }
    BasicText(
        tr("Chaque œuvre, à ton nom, dès qu'elle paraît."),
        style = DinizTextStyles.oeuvre(32.sp).copy(color = colors.textPrimary, lineHeight = 34.sp),
        modifier = Modifier.padding(top = DinizSpacing.sm, bottom = DinizSpacing.md),
    )
    SettingsHeader(tr("PROTÉGER CHAQUE PUBLICATION"))
    EnabledChoice(state.protection?.isEnabled, enabled = !state.isWorking, onSelect = viewModel::setEnabled)
    if (state.protection?.isAvailable == false) {
        SettingsNote(tr("Le registre KHIS Rights n'est pas encore branché sur ce serveur : tes œuvres attendent, elles partiront dès qu'il le sera."))
    }
    Spacer(Modifier.height(DinizSpacing.sm))
    Fact(
        Icons.Outlined.VerifiedUser, tr("Ce qui est enregistré"),
        tr("L'empreinte de tes fichiers, le titre et la date. L'empreinte est une suite de chiffres : on ne peut pas refaire l'œuvre à partir d'elle."),
    )
    Fact(Icons.Outlined.Lock, tr("Ce qui ne part jamais"), tr("L'œuvre elle-même. Elle reste sur Diniz, rien de plus."))
    Fact(
        Icons.AutoMirrored.Outlined.MenuBook, tr("Où"),
        tr("Dans KHIS Rights, le registre de KHIS. Chaque enregistrement y est scellé : on ne peut ni l'effacer ni l'antidater."),
    )
    // Comme l'iPhone : des lignes de réglage (pictogramme, titre, détail dessous, chevron) après un filet.
    Box(Modifier.padding(top = DinizSpacing.sm).fillMaxWidth().height(0.5.dp).background(colors.border))
    val unprotected = state.protection?.unprotected ?: 0
    if (unprotected > 0) {
        SettingsRow(
            Icons.Outlined.UploadFile, tr("Protéger aussi mes œuvres déjà en ligne"),
            tr("%1\$d à protéger, avec la date d'aujourd'hui", unprotected),
        ) { if (!state.isWorking) viewModel.protectPublished() }
    }
    SettingsRow(Icons.Outlined.Layers, tr("Mes œuvres protégées"), state.protection?.let(::countLine), onClick = onOpenWorks)
    SettingsRow(Icons.Outlined.Search, tr("Vérifier un fichier"), tr("À qui il appartient")) { picker.launch(arrayOf("*/*")) }
    state.check?.let { FileCheckResult(it) }
    state.message?.let { SettingsNote(it, alert = true) }
}

/** Mes œuvres protégées, la dernière d'abord : leur titre et la date de leur inscription. */
@Composable
internal fun ProtectedWorksPage(viewModel: ProtectionViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = DinizTheme.colors
    LaunchedEffect(Unit) { viewModel.loadWorks() }
    if (state.worksLoaded && state.works.isEmpty()) {
        SettingsNote(tr("Aucune œuvre protégée pour l'instant."))
    }
    val dates = androidx.compose.runtime.remember { localPattern("dMMMyyyyHHmm").withZone(ZoneId.systemDefault()) }
    state.works.forEach { work ->
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            Column(Modifier.padding(vertical = DinizSpacing.md), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                BasicText(
                    work.title.ifBlank { tr("Sans titre") }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = DinizTextStyles.ui(DinizFontSize.bodyLarge).copy(color = colors.textPrimary),
                )
                val files = trPlural("%1\$d fichiers", "%1\$d fichier", work.fingerprints.size)
                val line = when (work.state) {
                    ProtectedWork.State.REGISTERED ->
                        listOf(tr("Protégée le %1\$s", work.registeredAt?.let(dates::format).orEmpty()), files).joinToString(" · ")
                    ProtectedWork.State.PENDING -> listOf(tr("En attente du registre"), files).joinToString(" · ")
                    ProtectedWork.State.OFF -> tr("Pas protégée")
                }
                BasicText(line, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary))
            }
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
        }
    }
}

private fun countLine(protection: WorkProtection): String {
    val registered = trPlural("%1\$d protégées", "%1\$d protégée", protection.registered)
    return if (protection.pending > 0) tr("%1\$d protégées · %2\$d en attente du registre", protection.registered, protection.pending) else registered
}

/** Activée · Désactivée : le choix souligné, comme dans la création. */
@Composable
private fun EnabledChoice(current: Boolean?, enabled: Boolean, onSelect: (Boolean) -> Unit) {
    val colors = DinizTheme.colors
    Column(Modifier.padding(bottom = DinizSpacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            listOf(true, false).forEach { value ->
                val on = current == value
                Column(Modifier.width(IntrinsicSize.Max).selectable(on, enabled = enabled, role = Role.RadioButton) { onSelect(value) }) {
                    BasicText(
                        if (value) tr("Activée") else tr("Désactivée"),
                        style = DinizTextStyles.ui(DinizFontSize.bodyLarge, if (on) FontWeight.SemiBold else FontWeight.Normal)
                            .copy(color = if (on) colors.textPrimary else colors.textSecondary),
                        modifier = Modifier.padding(vertical = DinizSpacing.sm),
                    )
                    if (on) Box(Modifier.fillMaxWidth().height(2.dp).background(colors.textPrimary))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.border))
    }
}

/** Une ligne d'explication : son pictogramme, son titre, son texte. */
@Composable
private fun Fact(icon: ImageVector, title: String, text: String) {
    val colors = DinizTheme.colors
    Row(Modifier.fillMaxWidth().padding(vertical = DinizSpacing.sm).semantics(mergeDescendants = true) {}) {
        Image(
            rememberVectorPainter(icon), null,
            colorFilter = ColorFilter.tint(colors.textSecondary), modifier = Modifier.padding(top = 1.dp).size(18.dp),
        )
        Spacer(Modifier.width(DinizSpacing.md))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(title, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
            BasicText(text, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary, lineHeight = 17.sp))
        }
    }
}

/** Le verdict de « Vérifier un fichier ». */
@Composable
private fun FileCheckResult(check: FileCheck) {
    val colors = DinizTheme.colors
    val dates = androidx.compose.runtime.remember { localPattern("dMMMMyyyyHHmm").withZone(ZoneId.systemDefault()) }
    val headline = when {
        !check.isRegistered -> tr("Ce fichier n'est inscrit nulle part.")
        check.isMine -> tr("C'est une de tes œuvres.")
        check.creatorHandle.isNotEmpty() -> tr("Ce fichier appartient à @%1\$s.", check.creatorHandle)
        else -> tr("Ce fichier est inscrit au registre.")
    }
    val detail = if (!check.isRegistered) {
        tr("Seul un fichier identique à celui publié sur Diniz est reconnu.")
    } else {
        listOfNotNull(
            check.title.takeIf { it.isNotEmpty() }?.let { "« $it »" },
            check.registeredAt?.let { tr("protégé depuis le %1\$s", dates.format(it)) },
        ).joinToString(" · ").ifEmpty { null }
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(DinizSpacing.xs),
        modifier = Modifier.fillMaxWidth().padding(vertical = DinizSpacing.md)
            .semantics(mergeDescendants = true) { stateDescription = headline },
    ) {
        BasicText(headline, style = DinizTextStyles.ui(DinizFontSize.body, FontWeight.SemiBold).copy(color = colors.textPrimary))
        detail?.let { BasicText(it, style = DinizTextStyles.ui(DinizFontSize.caption).copy(color = colors.textSecondary)) }
    }
}
