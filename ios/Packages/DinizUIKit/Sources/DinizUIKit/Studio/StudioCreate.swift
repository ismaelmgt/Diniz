import DinizDomain
import SwiftUI

/// Ce qu'on montre : la forme choisie à l'accueil « Créer » (planche C1). Elle décide de ce que la pellicule propose
/// et des outils de « Façonner » ; la série ou le montage se décident d'eux-mêmes selon elle.
enum StudioForm: CaseIterable, Identifiable {
    case image, film, son, texte
    var id: Self { self }

    var title: String {
        switch self {
        case .image: String(localized: "Une image")
        case .film: String(localized: "Un film")
        case .son: String(localized: "Un son")
        case .texte: String(localized: "Un texte")
        }
    }

    /// La forme attendue dans un salon (pour une participation de duel).
    static func of(_ salon: ArtDomain?) -> StudioForm {
        switch salon {
        case .musique: .son
        case .cinema, .danse: .film
        case .ecriture: .texte
        default: .image
        }
    }

    var detail: String {
        switch self {
        case .image: String(localized: "Photo, peinture, dessin, seule ou en série")
        case .film: String(localized: "Une prise ou un montage, en vertical")
        case .son: String(localized: "Un morceau, sa pochette, son tourne-disque")
        case .texte: String(localized: "Un poème, une ou plusieurs pages")
        }
    }
}

/// Les étapes, en haut de chaque écran : Choisir · Façonner · Raconter · Diffuser (Choisir · Façonner · Envoyer pour
/// une participation de duel). L'étape en cours est soulignée.
struct StudioSteps: View {
    enum Step: Int { case choose, shape, tell, share }
    let current: Step
    var isDuel = false

    private var names: [String] {
        isDuel
            ? [String(localized: "Choisir"), String(localized: "Façonner"), String(localized: "Envoyer")]
            : [String(localized: "Choisir"), String(localized: "Façonner"), String(localized: "Raconter"), String(localized: "Diffuser")]
    }

    /// Sur une ligne, dans toutes les langues : quand les mots sont longs, ils rétrécissent tous ensemble.
    var body: some View {
        ViewThatFits(in: .horizontal) {
            words(scale: 1).fixedSize()
            words(scale: 0.9).fixedSize()
            words(scale: 0.8).fixedSize()
            words(scale: 0.8)
        }
        .padding(.horizontal, DinizSpacing.lg)
        .frame(maxWidth: .infinity)
        .padding(.bottom, 10)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Étape \(min(current.rawValue, names.count - 1) + 1) sur \(names.count)"))
    }

    private func words(scale: CGFloat) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 10 * scale) {
            ForEach(Array(names.enumerated()), id: \.offset) { index, name in
                if index > 0 { Text("·").foregroundStyle(.white.opacity(0.2)) }
                let isOn = index == min(current.rawValue, names.count - 1)
                Text(name)
                    .font(DinizFont.interface((DinizFontSize.label + 1) * scale, weight: isOn ? .semibold : .regular))
                    .foregroundStyle(.white.opacity(isOn ? 1 : 0.38))
                    .lineLimit(1)
                    .padding(.bottom, 3)
                    .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
                    // S'il faut vraiment couper, ce n'est jamais l'étape où l'on est.
                    .layoutPriority(isOn ? 1 : 0)
            }
        }
    }
}

/// L'accueil « Créer » (C1) : on part de ce qu'on montre, pas de la pellicule. En dessous, « Ça t'attend » (un duel
/// dont l'œuvre est attendue) et « Reprendre » (brouillons et programmées) n'apparaissent que s'il y a quelque chose.
/// Une suite ou un son repris ont leur propre accueil (C18, C19).
struct StudioCreateView: View {
    let session: StudioSession
    let onClose: () -> Void
    let onForm: (StudioForm) -> Void
    let onOpenDraft: (PublicationDraft) -> Void
    let onOpenDuel: (Battle) -> Void
    @Environment(\.dinizEcho) private var echo
    @State private var duels: [Battle] = []
    @State private var isPickingThread = false
    @State private var isShowingDrafts = false

    /// Une suite : pas de « Une suite » ni de salon, une forme au choix. Un son repris : une image ou un film.
    private var forms: [StudioForm] {
        if session.isUsingSound { return [.image, .film] }
        return StudioForm.allCases
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                StudioBarWord(title: "", action: onClose)
                    .overlay { Image(systemName: "xmark").font(.system(size: 18, weight: .regular)).allowsHitTesting(false) }
                    .accessibilityLabel(String(localized: "Fermer"))
                Spacer()
            }
            .padding(.horizontal, DinizSpacing.sm)
            .frame(height: 44)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    banner
                    Text(heading)
                        .font(DinizFont.oeuvre(session.reply == nil && !session.isUsingSound ? 38 : 30))
                        .foregroundStyle(.white)
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, 24)
                        .padding(.top, 6)
                        .padding(.bottom, 22)
                    ForEach(forms) { form in
                        Button { onForm(form) } label: { StudioFormRow(title: form.title, detail: detail(form)) { StudioFormVisual(form: form) } }
                            .buttonStyle(.plain)
                    }
                    if isPlainCreation, echo != nil {
                        // Une suite : choisir un de ses fils, puis « Continuer » sur l'œuvre où le reprendre.
                        Button { isPickingThread = true } label: {
                            StudioFormRow(title: String(localized: "Une suite"), detail: String(localized: "Continuer un de tes fils dans l'Infinite")) {
                                Image(systemName: "infinity").font(.system(size: 28, weight: .light))
                            }
                        }
                        .buttonStyle(.plain)
                    }
                    Rectangle().fill(.white.opacity(0.08)).frame(height: 1)
                    if let note { Text(note).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55))
                        .fixedSize(horizontal: false, vertical: true).padding(.horizontal, 24).padding(.vertical, 16) }
                    if isPlainCreation {
                        waiting
                        resume
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.bottom, DinizSpacing.xxl)
            }
        }
        .foregroundStyle(.white)
        .task {
            guard isPlainCreation else { return }
            await session.center.refreshDrafts()
            duels = await session.center.loadWaitingDuels?() ?? []
        }
        .sheet(isPresented: $isPickingThread) {
            Group {
                StudioThreadPicker()
                    .presentationDetents([.large])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.transient)
        }
        .sheet(isPresented: $isShowingDrafts) {
            Group {
                StudioDraftsScreen(center: session.center) { draft in
                    isShowingDrafts = false
                    onOpenDraft(draft)
                }
                .presentationDetents([.large])
                .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
    }

    /// « reste 5 h 12 » : le temps qu'il reste pour envoyer son œuvre.
    static func remaining(until date: Date) -> String {
        let minutes = max(0, Int(date.timeIntervalSinceNow / 60))
        return String(localized: "reste \(minutes / 60) h \(String(format: "%02d", minutes % 60))")
    }

    private var isPlainCreation: Bool {
        session.reply == nil && !session.isUsingSound && session.draft.battleID.isEmpty
    }

    private var heading: String {
        if session.reply != nil { return String(localized: "D'un art à l'autre : quelle forme pour la suite ?") }
        if session.isUsingSound { return String(localized: "Sur quoi poser ce son ?") }
        return String(localized: "Qu'est-ce que tu montres aujourd'hui ?")
    }

    private func detail(_ form: StudioForm) -> String {
        guard session.isUsingSound else { return form.detail }
        return form == .image
            ? String(localized: "Il joue en boucle sur ta photo ou ta série")
            : String(localized: "Il entre sur une piste Son de ton montage")
    }

    private var note: String? {
        if session.reply != nil {
            return String(localized: "Ensuite : Choisir, Façonner, Raconter. Pas de domaine à choisir : une suite vit dans l'Infinite, avec sa propre aura.")
        }
        if session.isUsingSound {
            return String(localized: "Le passage se choisit ensuite, à la demi-seconde. Si son auteur ferme son son plus tard, ton œuvre le garde.")
        }
        return nil
    }

    /// En tête des entrées particulières : ce qu'on continue, le son repris.
    @ViewBuilder
    private var banner: some View {
        if let reply = session.reply {
            StudioBanner(kicker: String(localized: "SUITE DE"), title: reply.subject.isEmpty ? String(localized: "Ton œuvre") : "« \(reply.subject) »",
                         detail: String(localized: "Elle paraîtra dans ton fil Infinite, après elle")) {
                Image(systemName: "infinity").font(.system(size: 18))
            }
        } else if session.isUsingSound {
            StudioBanner(kicker: String(localized: "SON REPRIS"), title: "♪ " + session.mixLabel,
                         detail: String(localized: "Son nom restera sur ton œuvre")) {
                Image(systemName: "music.note").font(.system(size: 18))
            }
        }
    }

    /// « Ça t'attend » : un duel dont mon œuvre est attendue.
    @ViewBuilder
    private var waiting: some View {
        if !duels.isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                StudioLabel(text: String(localized: "Ça t'attend")).padding(.horizontal, 24).padding(.top, 18).padding(.bottom, 4)
                ForEach(duels) { duel in
                    Button { onOpenDuel(duel) } label: {
                        HStack(spacing: 12) {
                            Image(systemName: "flag.2.crossed").font(.system(size: 12)).frame(width: 22, height: 22)
                                .background(Circle().fill(.white.opacity(0.12)))
                            VStack(alignment: .leading, spacing: 2) {
                                Text(String(localized: "Duel « \(duel.theme) »"))
                                    .font(DinizFont.interface(DinizFontSize.body + 0.5, weight: .semibold))
                                    .lineLimit(1)
                                Text("Ton œuvre est attendue").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55))
                            }
                            Spacer(minLength: 8)
                            Text(Self.remaining(until: duel.endsAt)).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.7))
                        }
                        .padding(.horizontal, 24)
                        .padding(.vertical, 11)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    /// « Reprendre » : les derniers brouillons et programmées ; « Tout voir › » ouvre la liste (C2).
    @ViewBuilder
    private var resume: some View {
        let drafts = session.center.drafts.filter { $0.state != .publie }
        if !drafts.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                StudioLabel(text: String(localized: "Reprendre")).padding(.horizontal, 24).padding(.top, 14)
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 14) {
                        ForEach(drafts.prefix(6)) { draft in
                            Button { onOpenDraft(draft) } label: {
                                HStack(spacing: 9) {
                                    DraftThumb(draft: draft).frame(width: 36, height: 45).clipShape(RoundedRectangle(cornerRadius: 6))
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(draft.displayTitle)
                                            .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                                            .lineLimit(1)
                                            .frame(maxWidth: 120, alignment: .leading)
                                        DraftWhen(draft: draft)
                                    }
                                }
                            }
                            .buttonStyle(.plain)
                        }
                        Button { isShowingDrafts = true } label: {
                            Text("Tout voir ›").font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.7))
                        }
                        .buttonStyle(.plain)
                    }
                    .padding(.horizontal, 24)
                }
            }
        }
    }
}

/// Une forme de l'accueil : son nom en grand, ce qu'elle couvre dessous, son dessin à droite.
struct StudioFormRow<Visual: View>: View {
    let title: String
    let detail: String
    @ViewBuilder let visual: Visual

    var body: some View {
        HStack(spacing: 14) {
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(DinizFont.interface(21, weight: .semibold))
                    .dinizTracking(-0.3)
                Text(detail)
                    .font(DinizFont.interface(DinizFontSize.caption + 0.5))
                    .foregroundStyle(.white.opacity(0.55))
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 8)
            visual.frame(width: 54, height: 48)
        }
        .padding(.horizontal, 24)
        .padding(.vertical, 13)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }
}

/// Le petit dessin de chaque forme (deux tirages, une pellicule, un disque, une page « Aa », l'infini).
struct StudioFormVisual: View {
    let form: StudioForm

    var body: some View {
        switch form {
        case .image:
            ZStack(alignment: .topLeading) {
                RoundedRectangle(cornerRadius: 5).fill(LinearGradient(colors: [Color(dinizHex: 0x7FA4C8), Color(dinizHex: 0x121B26)], startPoint: .top, endPoint: .bottom))
                    .frame(width: 34, height: 42).rotationEffect(.degrees(8)).offset(x: 14)
                RoundedRectangle(cornerRadius: 5).fill(LinearGradient(colors: [Color(dinizHex: 0xE8B27A), Color(dinizHex: 0x3A2A3A)], startPoint: .top, endPoint: .bottom))
                    .frame(width: 34, height: 42).offset(x: 4, y: 2)
                    .overlay(RoundedRectangle(cornerRadius: 5).stroke(Color(dinizHex: 0x0A0A0B), lineWidth: 1.5).offset(x: 4, y: 2))
            }
            .frame(width: 54, height: 46, alignment: .topLeading)
        case .film:
            HStack(spacing: 2) {
                ForEach([0xC9A27E, 0xE8B27A, 0x7FA4C8], id: \.self) { tone in
                    Rectangle().fill(Color(dinizHex: UInt32(tone)))
                }
            }
            .padding(.vertical, 4)
            .frame(width: 54, height: 40)
            .overlay(alignment: .top) { Rectangle().stroke(style: StrokeStyle(lineWidth: 4, dash: [2, 3])).foregroundStyle(.white.opacity(0.5)).frame(height: 0.1) }
            .overlay(alignment: .bottom) { Rectangle().stroke(style: StrokeStyle(lineWidth: 4, dash: [2, 3])).foregroundStyle(.white.opacity(0.5)).frame(height: 0.1) }
            .clipShape(RoundedRectangle(cornerRadius: 5))
        case .son:
            ZStack {
                Circle().fill(Color(dinizHex: 0x1B1B1D))
                Circle().stroke(Color(dinizHex: 0x111111), lineWidth: 3).padding(6)
                Circle().fill(Color(dinizHex: 0xE3C07A)).frame(width: 14, height: 14)
            }
            .frame(width: 46, height: 46)
        case .texte:
            Text("Aa")
                .font(DinizFont.oeuvre(22))
                .foregroundStyle(Color(dinizHex: 0x0A0A0B))
                .frame(width: 40, height: 48)
                .background(RoundedRectangle(cornerRadius: 4).fill(Color(dinizHex: 0xF2EEE6)))
        }
    }
}

/// Le bandeau d'une entrée particulière : ce qu'on continue, le son repris, le duel.
struct StudioBanner<Badge: View>: View {
    let kicker: String
    let title: String
    let detail: String
    @ViewBuilder let badge: Badge

    var body: some View {
        HStack(spacing: 12) {
            badge
                .frame(width: 36, height: 36)
                .background(RoundedRectangle(cornerRadius: 9).fill(.white.opacity(0.1)))
            VStack(alignment: .leading, spacing: 2) {
                StudioLabel(text: kicker)
                Text(title).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold)).lineLimit(1)
                Text(detail).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55)).lineLimit(2)
            }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 12)
        .background(RoundedRectangle(cornerRadius: 14).fill(Color(dinizHex: 0x161618)))
        .padding(.horizontal, 12)
        .padding(.bottom, 12)
        .accessibilityElement(children: .combine)
    }
}

/// « Une suite » : mes fils de l'Infinite ; en ouvrir un, puis « Continuer » sur l'œuvre où le reprendre.
struct StudioThreadPicker: View {
    @Environment(\.dinizEcho) private var echo
    @Environment(\.dismiss) private var dismiss
    @State private var handle: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Une suite"), onLeading: { dismiss() })
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Text("Ouvre un de tes fils, puis touche « Continuer » sur l'œuvre où le reprendre.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(.white.opacity(0.55))
                    if let handle { EchoProfileSection(handle: handle, isMine: true) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.lg)
            }
        }
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .task { handle = await echo?.currentHandle() }
    }
}
