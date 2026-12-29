import SwiftUI
import DinizDomain
import DinizUIKit

/// Apparence : thème (système, clair, sombre).
struct AppearancePage: View {
    @AppStorage(DinizPreferences.themeKey) private var theme = DinizTheme.system

    var body: some View {
        SettingsPage(title: String(localized: "Apparence")) {
            SettingsHeader(title: String(localized: "THÈME"))
            ForEach(DinizTheme.allCases, id: \.self) { option in
                SettingsCheckRow(title: option.label, isOn: theme == option) { theme = option }
            }
            SettingsNote(String(localized: "Système suit le réglage clair ou sombre de ton appareil."))
        }
    }
}

/// Langue : la liste des langues de DINIZ, la coche sur celle en cours (celle du téléphone si DINIZ la parle, sinon le
/// français, ou celle choisie ici). iOS ne change la langue d'une app qu'à son ouverture : le choix vaut à la prochaine.
struct LanguagePage: View {
    @State private var selected = DinizLanguage.chosen ?? DinizLanguage.current
    private let languages = DinizLanguage.available.sorted {
        DinizLanguage.name(of: $0).localizedStandardCompare(DinizLanguage.name(of: $1)) == .orderedAscending
    }

    var body: some View {
        SettingsPage(title: String(localized: "Langue")) {
            SettingsHeader(title: String(localized: "LANGUE DE Diniz").localizedUppercase)
            // La phrase en tête : la liste est longue, elle ne doit pas se perdre en bas.
            if selected != DinizLanguage.current {
                SettingsNote(
                    String(localized: "Diniz passera en \(DinizLanguage.name(of: selected)) à sa prochaine ouverture : ferme-la puis rouvre-la."),
                    tone: DinizPalette.textPrimary
                )
            }
            ForEach(languages, id: \.self) { code in
                SettingsCheckRow(title: DinizLanguage.name(of: code), isOn: selected == code) {
                    selected = code
                    DinizLanguage.choose(code)
                }
            }
        }
    }
}

/// Lecture et données : lecture automatique, son au démarrage, cache.
struct PlaybackPage: View {
    let support: SupportViewModel
    @AppStorage(DinizPreferences.autoplayKey) private var autoplay = DinizAutoplay.always
    @AppStorage(DinizPreferences.mutedKey) private var isMuted = false
    @AppStorage(DinizPreferences.autoScrollKey) private var autoScroll = false
    @AppStorage(DinizPreferences.autoScrollPhotoKey) private var photoSeconds = 8
    @AppStorage(DinizPreferences.infiniteAutoKey) private var infiniteAuto = false
    @AppStorage(DinizPreferences.infinitePathKey) private var infinitePath = InfiniteAutoPath.depth
    @AppStorage(DinizPreferences.infiniteForkKey) private var infiniteFork = InfiniteAutoFork.artist
    @AppStorage(DinizPreferences.infiniteLengthKey) private var infiniteLength = 10
    @AppStorage(DinizPreferences.qualityWifiKey) private var wifiQuality = DinizMediaQuality.defaultFor(.wifi)
    @AppStorage(DinizPreferences.qualityCellularKey) private var cellularQuality = DinizMediaQuality.defaultFor(.cellular)
    @AppStorage(DinizPreferences.qualityAbroadKey) private var abroadQuality = DinizMediaQuality.defaultFor(.abroad)
    @AppStorage(DinizPreferences.limitedPlanKey) private var limitedPlan = false

    var body: some View {
        SettingsPage(title: String(localized: "Lecture et données")) {
            SettingsHeader(title: String(localized: "DÉFILEMENT AUTOMATIQUE"))
            Toggle(isOn: $autoScroll) {
                SettingsLabel(title: String(localized: "Dans le Général"), detail: String(localized: "Chaque œuvre laisse place à la suivante"))
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
            if autoScroll {
                SettingsChoice(
                    selection: $photoSeconds, options: DinizPreferences.autoScrollPhotoChoices,
                    label: \.photoDurationLabel
                )
                SettingsNote(String(localized: "Une photo reste ce temps-là ; une vidéo va jusqu'au bout. Toucher l'écran met en pause."))
            }
            Toggle(isOn: $infiniteAuto) {
                SettingsLabel(title: String(localized: "Dans l'Infinite"), detail: String(localized: "De suite en suite, puis le fil suivant"))
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
            if infiniteAuto {
                SettingsHeader(title: String(localized: "LE CHEMIN"))
                SettingsChoice(selection: $infinitePath, options: InfiniteAutoPath.allCases, label: \.label)
                if infinitePath == .depth {
                    SettingsHeader(title: String(localized: "AUX EMBRANCHEMENTS"))
                    ForEach(InfiniteAutoFork.allCases, id: \.self) { fork in
                        SettingsCheckRow(title: fork.label, isOn: infiniteFork == fork) { infiniteFork = fork }
                    }
                    SettingsHeader(title: String(localized: "LA LONGUEUR D'UN FIL"))
                    SettingsChoice(selection: $infiniteLength, options: [5, 10, 0], label: \.threadLengthLabel)
                }
                SettingsNote(String(localized: "Une œuvre déjà vue n'est jamais rejouée ; un fil compte 200 œuvres au plus."))
            }
            SettingsHeader(title: String(localized: "QUALITÉ DES MÉDIAS"))
            SettingsLabel(title: String(localized: "Wi‑Fi"), detail: nil)
                .padding(.top, DinizSpacing.sm)
            SettingsChoice(selection: $wifiQuality, options: DinizMediaQuality.allCases, label: \.label)
            SettingsLabel(title: String(localized: "Données mobiles"), detail: nil)
                .padding(.top, DinizSpacing.sm)
            SettingsChoice(selection: $cellularQuality, options: DinizMediaQuality.allCases, label: \.label)
                .disabled(limitedPlan)
                .opacity(limitedPlan ? 0.4 : 1)
            SettingsLabel(title: String(localized: "À l'étranger"), detail: String(localized: "Quand le Mode données réduites d'iOS est allumé"))
                .padding(.top, DinizSpacing.sm)
            SettingsChoice(selection: $abroadQuality, options: DinizMediaQuality.allCases, label: \.label)
                .disabled(limitedPlan)
                .opacity(limitedPlan ? 0.4 : 1)
            Toggle(isOn: $limitedPlan) {
                SettingsLabel(title: String(localized: "Forfait limité"), detail: String(localized: "Carte prépayée : tout en économie hors Wi‑Fi"))
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
            SettingsNote(String(localized: "Adaptative : la vidéo suit le débit pendant la lecture. Économie : photos et vidéos plus légères, sans lecture automatique ni préchargement. Ton appareil ne dit pas quand tu es à l'étranger : en voyage, allume le Mode données réduites (Réglages › Données cellulaires)."))
            SettingsHeader(title: String(localized: "LECTURE AUTOMATIQUE DES VIDÉOS"))
            SettingsChoice(selection: $autoplay, options: DinizAutoplay.allCases, label: \.label)
            SettingsNote(String(localized: "Wi‑Fi : sur le réseau mobile, une vidéo attend que tu la touches."))
            SettingsHeader(title: String(localized: "SON"))
            Toggle(isOn: Binding(get: { !isMuted }, set: { isMuted = !$0 })) {
                SettingsLabel(title: String(localized: "Son au démarrage"), detail: String(localized: "Le bouton muet d'une vidéo change aussi ce réglage"))
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
            SettingsHeader(title: String(localized: "STOCKAGE"))
            HStack {
                SettingsLabel(
                    title: String(localized: "Cache"), detail: support.cacheBytes.formatted(.byteCount(style: .file))
                )
                Spacer()
                SettingsPillButton(title: String(localized: "Vider")) { support.clearCache() }
                    .disabled(support.cacheBytes == 0)
            }
            .padding(.vertical, DinizSpacing.md)
            SettingsNote(String(localized: "Les œuvres déjà vues se rechargeront depuis le réseau."))
        }
        .onAppear { support.measureCache() }
    }
}

/// Aide et signalement : signaler un problème, suivre ses signalements, relire la charte.
struct HelpPage: View {
    let support: SupportViewModel
    @State private var isReporting = false

    var body: some View {
        SettingsPage(title: String(localized: "Aide et signalement")) {
            SettingsHeader(title: String(localized: "SIGNALER"))
            Button { isReporting = true } label: {
                SettingsRow(icon: "exclamationmark.bubble", title: String(localized: "Signaler un problème"), detail: String(localized: "Un bug, quelque chose qui ne va pas"))
            }
            .buttonStyle(.plain)
            SettingsNote(String(localized: "Une œuvre : « i » puis Signaler. Un compte : « … » sur son profil."))
            SettingsHeader(title: String(localized: "MES SIGNALEMENTS"))
            if support.reports.isEmpty {
                SettingsNote(String(localized: "Aucun signalement envoyé."))
            }
            ForEach(support.reports) { report in
                HStack(alignment: .firstTextBaseline) {
                    SettingsLabel(
                        title: report.targetLabel,
                        detail: "\(report.reason.label) · \(report.createdAt.formatted(date: .abbreviated, time: .omitted))"
                    )
                    Spacer()
                    Text(report.isReviewed ? String(localized: "Examiné") : String(localized: "Reçu"))
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .medium))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                .padding(.vertical, DinizSpacing.md)
                .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                .accessibilityElement(children: .combine)
            }
            SettingsHeader(title: String(localized: "RÈGLES"))
            NavigationLink { CharterPage() } label: {
                SettingsRow(icon: "text.book.closed", title: String(localized: "Charte de Diniz"), detail: nil)
            }
        }
        .task { await support.loadReports() }
        .sheet(isPresented: $isReporting, onDismiss: { Task { await support.loadReports() } }) {
            Group {
                ReportSheet(kind: .problem, target: "", subject: String(localized: "Décris ce qui ne va pas : l'équipe le lira."), reporter: support.reporter)
                    .presentationDetents([.large])
            }
            .dinizLayer(.reading)
        }
    }
}

/// Mes données : télécharger son archive, importer depuis Instagram.
struct MyDataPage: View {
    let support: SupportViewModel
    let imports: ImportViewModel

    var body: some View {
        SettingsPage(title: String(localized: "Mes données")) {
            SettingsHeader(title: String(localized: "EXPORTER"))
            ArchiveButton(support: support)
            SettingsNote(String(localized: "Un fichier zip : tes œuvres en original, leurs textes et crédits, les auras reçues et données."))
            SettingsHeader(title: String(localized: "IMPORTER"))
            NavigationLink { ImportScreen(viewModel: imports) } label: {
                SettingsRow(icon: "square.and.arrow.down", title: String(localized: "Importer depuis Instagram"), detail: String(localized: "Tes publications, avec ton accord"))
            }
            if let message = support.message {
                SettingsNote(message, tone: DinizPalette.auraText)
            }
        }
    }
}

/// Supprimer le compte : ce qui disparaît, l'archive d'abord, puis confirmation par l'identifiant.
struct DeleteAccountPage: View {
    let support: SupportViewModel
    let handle: String
    @State private var typed = ""

    var body: some View {
        SettingsPage(title: String(localized: "Supprimer le compte")) {
            VStack(alignment: .leading, spacing: DinizSpacing.sm) {
                Text("Tes œuvres, ton aura et tes abonnements disparaissent. Les auras que tu as données restent chez ceux qui les ont reçues.")
                Text("Ton compte devient invisible tout de suite et il est effacé dans 30 jours. Si tu te reconnectes d'ici là, tout revient.")
            }
            .font(DinizFont.interface(DinizFontSize.body))
            .foregroundStyle(DinizPalette.textSecondary)
            .padding(.top, DinizSpacing.lg)
            SettingsHeader(title: String(localized: "AVANT DE PARTIR"))
            ArchiveButton(support: support)
            SettingsHeader(title: String(localized: "CONFIRMER"))
            TextField("Tape @\(handle)", text: $typed)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(DinizSpacing.md)
                .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
            if let message = support.message {
                SettingsNote(message, tone: DinizPalette.auraText)
            }
            Button { Task { await support.deleteAccount(confirmHandle: typed) } } label: {
                Group {
                    if support.isDeleting { ProgressView().tint(DinizPalette.onLive) } else { Text("Supprimer mon compte") }
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onLive)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Capsule().fill(DinizPalette.live))
            }
            .buttonStyle(.plain)
            .disabled(!matches || support.isDeleting)
            .opacity(matches ? 1 : 0.4)
            .padding(.top, DinizSpacing.xl)
        }
    }

    private var matches: Bool {
        typed.trimmingCharacters(in: .whitespaces).lowercased().replacingOccurrences(of: "@", with: "") == handle
    }
}

// MARK: - Éléments communs des pages

/// Page de paramètres : défilement, marges, titre.
struct SettingsPage<Content: View>: View {
    let title: String
    @ViewBuilder let content: Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) { content }
            .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
    }
}

/// Une option d'un choix exclusif, en ligne : son nom, la coche sur celle en cours (thème, langue).
struct SettingsCheckRow: View {
    let title: String
    let isOn: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                Spacer()
                if isOn {
                    Image(systemName: "checkmark").foregroundStyle(DinizPalette.textPrimary)
                }
            }
            .padding(.vertical, DinizSpacing.md)
            .contentShape(Rectangle())
            .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}

/// Choix exclusif en capsules (lecture auto).
struct SettingsChoice<Option: Hashable>: View {
    @Binding var selection: Option
    let options: [Option]
    let label: KeyPath<Option, String>

    var body: some View {
        HStack(spacing: DinizSpacing.xs) {
            ForEach(options, id: \.self) { option in
                let isOn = option == selection
                Button { selection = option } label: {
                    Text(option[keyPath: label])
                        .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .foregroundStyle(isOn ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .background(Capsule().fill(isOn ? DinizPalette.textPrimary : DinizPalette.surface))
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .padding(.vertical, DinizSpacing.sm)
    }
}

struct SettingsLabel: View {
    let title: String
    let detail: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
            if let detail {
                Text(detail)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
        }
    }
}

struct SettingsNote: View {
    let text: String
    var tone = DinizPalette.textMuted

    init(_ text: String, tone: Color = DinizPalette.textMuted) {
        self.text = text
        self.tone = tone
    }

    var body: some View {
        Text(text)
            .font(DinizFont.interface(DinizFontSize.caption))
            .foregroundStyle(tone)
            .padding(.top, DinizSpacing.xs)
    }
}

struct SettingsPillButton: View {
    let title: String
    let action: () -> Void

    var body: some View {
        Button(title, action: action)
            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.md)
            .frame(height: 32)
            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
            .buttonStyle(.plain)
    }
}

/// Préparer l'archive, puis la partager (Fichiers, AirDrop, mail…).
private struct ArchiveButton: View {
    let support: SupportViewModel

    var body: some View {
        if let url = support.archiveURL {
            ShareLink(item: url) {
                SettingsRow(icon: "square.and.arrow.up", title: String(localized: "Enregistrer mon archive"), detail: String(localized: "Prête"))
            }
            .buttonStyle(.plain)
        } else {
            Button { Task { await support.prepareArchive() } } label: {
                SettingsRow(
                    icon: "arrow.down.to.line", title: String(localized: "Télécharger mon archive"),
                    detail: support.isPreparingArchive ? String(localized: "Préparation…") : nil
                )
            }
            .buttonStyle(.plain)
            .disabled(support.isPreparingArchive)
        }
    }
}

private extension Int {
    /// « 8 s » : la durée d'une photo dans le défilement automatique.
    var photoDurationLabel: String { String(localized: "\(self) s") }

    /// « 5 œuvres », « 10 œuvres », « Le fil entier » (0).
    var threadLengthLabel: String { self == 0 ? String(localized: "Le fil entier") : String(localized: "\(self) œuvres") }
}

/// Paramètres › Décrire les images : la description lue à la place d'une image par le lecteur d'écran (VoiceOver,
/// TalkBack), pour qui ne la voit pas. Le rappel avant de publier, et la pastille « ALT » pour la lire soi-même.
struct ImageDescriptionsPage: View {
    @AppStorage(DinizPreferences.describeReminderKey) private var remind = true
    @AppStorage(DinizPreferences.showDescriptionsKey) private var show = false

    var body: some View {
        SettingsPage(title: String(localized: "Décrire les images")) {
            Text("Une description dit ce qu'on voit sur l'image. Le lecteur d'écran la lit à voix haute aux personnes aveugles ou malvoyantes, à la place de l'image.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.vertical, DinizSpacing.lg)
            SettingsHeader(title: String(localized: "MES PUBLICATIONS"))
            Toggle(isOn: $remind) {
                SettingsLabel(
                    title: String(localized: "Me rappeler de décrire"),
                    detail: String(localized: "Avant de publier une image sans description, on te la demande une fois")
                )
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
            SettingsNote(String(localized: "Tu l'écris dans Diffuser, avant de publier. Ensuite : « ••• » sur ton œuvre, puis Modifier."))
            SettingsHeader(title: String(localized: "EN REGARDANT"))
            Toggle(isOn: $show) {
                SettingsLabel(
                    title: String(localized: "Montrer les descriptions"),
                    detail: String(localized: "Une pastille ALT sur les images décrites ; la toucher affiche la description")
                )
            }
            .tint(DinizPalette.textPrimary)
            .padding(.vertical, DinizSpacing.md)
        }
    }
}
