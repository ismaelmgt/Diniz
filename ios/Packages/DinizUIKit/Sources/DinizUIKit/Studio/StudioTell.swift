import DinizDomain
import SwiftUI

// MARK: - Raconter (C11)

/// Raconter : un aperçu de l'œuvre au-dessus du texte ; la première ligne devient le bandeau. Un @ propose la personne,
/// et « La créditer » l'ajoute aux crédits (mentionner n'est pas créditer). Une participation de duel n'a ni crédits ni
/// salon : son texte, puis « Suivant » vers l'envoi.
struct StudioTellView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    let onDone: () -> Void
    @Environment(\.dinizPeopleSearch) private var search
    @State private var suggestions: [Person] = []
    @State private var isCrediting = false
    @FocusState private var writing: Bool

    private var isDuel: Bool { !session.draft.battleID.isEmpty }

    private var text: Binding<String> {
        Binding(get: { session.draft.text }, set: {
            session.draft.text = String($0.prefix(2200))
            session.scheduleSave()
        })
    }

    /// Le mot en cours, s'il commence par @ : on propose les comptes qui correspondent.
    private var mention: String? {
        guard let last = session.draft.text.split(separator: " ", omittingEmptySubsequences: false).last,
              last.hasPrefix("@"), last.count >= 2 else { return nil }
        return String(last.dropFirst())
    }

    var body: some View {
        VStack(spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Raconter"), trailing: String(localized: "Suivant"), trailingEnabled: canGoOn, onLeading: onBack, onTrailing: {
                writing = false
                onNext()
            })
            StudioSteps(current: isDuel ? .shape : .tell, isDuel: isDuel)
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    StudioLabel(text: String(localized: "Ce que verront les gens"))
                    HStack(alignment: .top, spacing: 14) {
                        StudioWorkCard(session: session)
                            .frame(width: 150, height: 188)
                        VStack(alignment: .leading, spacing: 8) {
                            Text("La première ligne devient le bandeau, à la place du titre, dans la typo des œuvres.")
                            Text("Le reste se déplie sur l'œuvre quand on touche le bandeau.")
                        }
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(.white.opacity(0.55))
                        .fixedSize(horizontal: false, vertical: true)
                    }
                    ZStack(alignment: .topLeading) {
                        if session.draft.text.isEmpty {
                            Text(session.isTrack ? String(localized: "Le titre du morceau…") : String(localized: "Un texte, si tu veux…"))
                                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                                .foregroundStyle(.white.opacity(0.4))
                                .padding(.top, 8).padding(.leading, 5)
                                .accessibilityHidden(true)
                        }
                        TextEditor(text: text)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .scrollContentBackground(.hidden)
                            .frame(minHeight: 120)
                            .focused($writing)
                            .accessibilityLabel("Texte de la publication")
                    }
                    if !suggestions.isEmpty, !isDuel { suggestionList }
                    HStack {
                        Text(isDuel ? "" : String(localized: "Mentionner n'est pas créditer : on te le propose."))
                        Spacer()
                        Text("\(session.draft.text.count) / 2 200")
                    }
                    .font(DinizFont.interface(DinizFontSize.label + 0.5))
                    .foregroundStyle(.white.opacity(0.45))
                    if !isDuel {
                        StudioRow(title: String(localized: "Crédits"), detail: creditsSummary) { isCrediting = true }
                            .padding(.horizontal, -DinizSpacing.lg)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.lg)
                .padding(.bottom, DinizSpacing.xl)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .foregroundStyle(.white)
        .task(id: mention) {
            guard let query = mention else {
                suggestions = []
                return
            }
            try? await Task.sleep(for: .milliseconds(250))
            suggestions = Array(await search(query).prefix(3))
        }
        .sheet(isPresented: $isCrediting, onDismiss: { session.scheduleSave() }) {
            Group {
                StudioCreditsView(session: session)
                    .presentationDetents([.large])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
        .dinizSwipeDownClosesKeyboard()
    }

    /// Le texte est facultatif : seul un morceau sans photo en a besoin, son titre devient l'étiquette du disque.
    private var canGoOn: Bool {
        let needsText = session.isTrack && session.items.isEmpty
        return !needsText || !session.draft.text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private var suggestionList: some View {
        VStack(spacing: 0) {
            ForEach(Array(suggestions.enumerated()), id: \.element.handle) { index, person in
                HStack(spacing: 10) {
                    DinizAvatar(url: person.avatarURL, name: person.displayName, size: 30)
                    VStack(alignment: .leading, spacing: 0) {
                        Text("@\(person.handle)").font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        Text(person.displayName).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(.white.opacity(0.55))
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { complete(person) }
                    Spacer()
                    if index == 0, !session.draft.credits.contains(where: { $0.handle == person.handle }) {
                        Text("La créditer")
                            .font(DinizFont.interface(DinizFontSize.caption + 0.5, weight: .semibold))
                            .onTapGesture {
                                complete(person)
                                session.draft.credits.append(CreditDraft(handle: person.handle, role: ""))
                                session.scheduleSave()
                                isCrediting = true
                            }
                            .accessibilityAddTraits(.isButton)
                    }
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 10)
                .overlay(alignment: .top) { if index > 0 { Rectangle().fill(.white.opacity(0.06)).frame(height: 1) } }
            }
        }
        .background(RoundedRectangle(cornerRadius: 12).fill(Color(dinizHex: 0x1A1A1D)))
    }

    /// Le mot en cours devient l'@identifiant choisi.
    private func complete(_ person: Person) {
        var words = session.draft.text.split(separator: " ", omittingEmptySubsequences: false).map(String.init)
        if !words.isEmpty { words[words.count - 1] = "@" + person.handle }
        text.wrappedValue = words.joined(separator: " ") + " "
        suggestions = []
    }

    private var creditsSummary: String {
        let named = session.draft.credits.filter { !$0.handle.isEmpty }
        guard !named.isEmpty else { return String(localized: "Avec qui tu as créé") }
        return named.map { "@\($0.handle)" + ($0.role.isEmpty ? "" : " · \($0.role)") }.joined(separator: ", ")
    }
}

/// L'œuvre telle qu'elle paraîtra, en petit : son premier média (ou sa page, ou son disque), la première ligne du
/// texte en bandeau, et les points d'une série.
struct StudioWorkCard: View {
    let session: StudioSession

    var body: some View {
        ZStack(alignment: .bottomLeading) {
            Color.white.opacity(0.06)
            if let page = session.draft.page {
                StudioPagePreview(page: page, signature: "", compact: true)
            } else if session.isTrack {
                HabillageView(
                    habillage: session.draft.habillage ?? .platine, cover: session.items.first?.preview, coverURL: nil,
                    title: session.draft.text, isPlaying: false
                )
                .padding(6)
            } else if let item = session.items.first {
                // Avec son filtre, ses réglages, son cadrage et ses textes : c'est ce que les gens verront.
                Color.clear
                    .overlay {
                        StudioPhotoPreview(item: item, aspect: session.draft.aspect, filters: session.center.filters, showsOriginal: false, fills: true)
                    }
                    .overlay {
                        StudioTextCanvas(
                            texts: .constant(item.edit.texts), contentAspect: StudioText.contentAspect(item, aspect: session.draft.aspect),
                            isEditing: false, selection: .constant(nil), fills: true, onChange: {}, onEdit: { _ in }
                        )
                    }
                    .clipped()
                    .allowsHitTesting(false)
            }
            if let line = session.draft.text.components(separatedBy: "\n").first, !line.isEmpty, session.draft.page == nil {
                Text(line)
                    .font(DinizFont.oeuvre(19))
                    .foregroundStyle(.white)
                    .shadow(color: .black.opacity(0.5), radius: 6)
                    .lineLimit(3)
                    .padding(.horizontal, 10)
                    .padding(.bottom, session.items.count > 1 ? 24 : 10)
            }
            if session.items.count > 1 {
                HStack(spacing: 4) {
                    ForEach(0..<min(session.items.count, 10), id: \.self) { index in
                        Circle().fill(.white.opacity(index == 0 ? 1 : 0.45)).frame(width: 5, height: 5)
                    }
                }
                .padding(10)
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: 10))
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Aperçu de l'œuvre"))
    }
}

// MARK: - Crédits (C12)

/// Avec qui tu as créé : une recherche, puis chaque personne avec ses rôles (plusieurs possibles). Le crédit d'un son
/// repris est posé d'office et ne se retire pas.
struct StudioCreditsView: View {
    @Bindable var session: StudioSession
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var other: Int?
    @State private var otherRole = ""

    static let roles = [
        String(localized: "Lumière"), String(localized: "Image"), String(localized: "Son"), String(localized: "Montage"), String(localized: "Texte"),
    ]

    var body: some View {
        VStack(spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Crédits"), trailing: "OK", onLeading: { dismiss() }) {
                session.draft.credits = session.draft.credits.filter { !$0.handle.isEmpty }
                dismiss()
            }
            StudioSteps(current: .tell)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    Text("Avec qui tu as créé ?")
                        .font(DinizFont.oeuvre(28))
                        .padding(.bottom, 14)
                    DinizPersonField(String(localized: "Cherche un nom ou un @"), handle: Binding(get: { query }, set: { picked in
                        query = ""
                        let handle = picked.trimmingCharacters(in: CharacterSet(charactersIn: "@ ")).lowercased()
                        guard !handle.isEmpty, !session.draft.credits.contains(where: { $0.handle == handle }) else { return }
                        session.draft.credits.append(CreditDraft(handle: handle, role: ""))
                    }))
                    .padding(.bottom, 6)
                    ForEach(Array(session.draft.credits.enumerated()), id: \.offset) { index, credit in
                        creditRow(index, credit)
                    }
                    ForEach(session.reusedSoundCredits, id: \.self) { line in
                        HStack(spacing: 10) {
                            Image(systemName: "lock").font(.system(size: 14)).foregroundStyle(.white.opacity(0.55))
                            Text(line).font(DinizFont.interface(DinizFontSize.body))
                            Spacer()
                            Text("son repris · crédit d'office").font(DinizFont.interface(DinizFontSize.label + 1)).foregroundStyle(.white.opacity(0.55))
                        }
                        .padding(.vertical, 14)
                        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
                    }
                    Text("Chaque personne créditée confirme. Tant qu'elle n'a pas confirmé, son nom s'affiche en attente.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(.white.opacity(0.55))
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.vertical, 16)
                        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.lg)
            }
            .scrollDismissesKeyboard(.interactively)
        }
        .foregroundStyle(.white)
        .background(Color(dinizHex: 0x0A0A0B).ignoresSafeArea())
        .dinizSwipeDownClosesKeyboard()
    }

    private func creditRow(_ index: Int, _ credit: CreditDraft) -> some View {
        let chosen = Set(credit.role.components(separatedBy: " · ").filter { !$0.isEmpty })
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Text("@\(credit.handle)").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                Spacer()
                Text("attend son accord")
                    .font(DinizFont.interface(DinizFontSize.label + 1))
                    .foregroundStyle(.white.opacity(0.55))
                Text("Retirer")
                    .font(DinizFont.interface(DinizFontSize.label + 1))
                    .foregroundStyle(.white.opacity(0.7))
                    .onTapGesture { session.draft.credits.remove(at: index) }
                    .accessibilityAddTraits(.isButton)
            }
            StudioFlow(spacing: 14) {
                ForEach(Self.roles + Array(chosen.subtracting(Self.roles)), id: \.self) { role in
                    roleWord(role, isOn: chosen.contains(role)) { toggle(role, at: index) }
                }
                roleWord(String(localized: "Autre…"), isOn: false) { other = index }
            }
            if other == index {
                TextField(String(localized: "Un autre rôle"), text: $otherRole)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .submitLabel(.done)
                    .onSubmit {
                        let role = otherRole.trimmingCharacters(in: .whitespaces)
                        if !role.isEmpty { toggle(role, at: index) }
                        otherRole = ""
                        other = nil
                    }
            }
        }
        .padding(.vertical, 14)
        .overlay(alignment: .top) { Rectangle().fill(.white.opacity(0.08)).frame(height: 1) }
    }

    private func roleWord(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.caption + 0.5, weight: isOn ? .semibold : .regular))
            .foregroundStyle(.white.opacity(isOn ? 1 : 0.55))
            .padding(.bottom, 2)
            .overlay(alignment: .bottom) { if isOn { Rectangle().fill(.white).frame(height: 1.5) } }
            .onTapGesture(perform: action)
            .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
    }

    /// Plusieurs rôles par personne : ils partent ensemble, « Son · Montage » (40 signes au plus).
    private func toggle(_ role: String, at index: Int) {
        var roles = session.draft.credits[index].role.components(separatedBy: " · ").filter { !$0.isEmpty }
        if let found = roles.firstIndex(of: role) { roles.remove(at: found) } else { roles.append(role) }
        session.draft.credits[index].role = String(roles.joined(separator: " · ").prefix(40))
    }
}

// MARK: - Diffuser (C13)

/// Diffuser : son domaine (ou Libre), quand (maintenant ou programmée), si les autres peuvent la
/// remixer, et sa protection (réglée dans Paramètres › Protection des œuvres). « Aperçu » montre l'œuvre telle quelle.
struct StudioShareView: View {
    @Bindable var session: StudioSession
    let domains: [ArtDomain]
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var isScheduling = false
    @State private var isDescribing = false
    @State private var protection: WorkProtection?

    var body: some View {
        VStack(spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Diffuser"), trailing: String(localized: "Aperçu"), onLeading: onBack, onTrailing: onNext)
            StudioSteps(current: .share)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if session.reply == nil {
                        StudioLabel(text: String(localized: "Domaine")).padding(.horizontal, DinizSpacing.lg)
                        StudioWords(options: domains.map(Optional.some) + [nil], selection: Binding(get: { session.draft.salon }, set: {
                            session.draft.salon = $0
                            session.scheduleSave()
                        }), label: { $0?.label ?? String(localized: "Libre") }, size: DinizFontSize.bodyLarge - 0.5, spacing: 18, underlineRow: false)
                        .padding(.horizontal, DinizSpacing.lg)
                        Text(whereNote)
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(.white.opacity(0.55))
                            .padding(.horizontal, DinizSpacing.lg)
                            .padding(.bottom, 14)
                        // Avec un domaine : Diniz peut la mettre en duel dans l'arène (ouverte par défaut).
                        if let salon = session.draft.salon, session.draft.battleID.isEmpty {
                            HStack {
                                Text("Ouverte aux battles").font(DinizFont.interface(DinizFontSize.bodyLarge - 0.5))
                                Spacer()
                                StudioWords(options: [true, false], selection: Binding(get: { session.draft.battleOpen }, set: {
                                    session.draft.battleOpen = $0
                                    session.scheduleSave()
                                }), label: { $0 ? String(localized: "Oui") : String(localized: "Non") }, size: DinizFontSize.body, spacing: 16, underlineRow: false)
                                .fixedSize()
                            }
                            .padding(.horizontal, DinizSpacing.lg)
                            Text(session.draft.battleOpen
                                ? String(localized: "Diniz peut la mettre en duel avec une œuvre de ton niveau, en \(salon.label). Tu es prévenu avant le vote et tu peux la retirer.")
                                : String(localized: "Elle n'entrera jamais en battle."))
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(.white.opacity(0.55))
                                .fixedSize(horizontal: false, vertical: true)
                                .padding(.horizontal, DinizSpacing.lg)
                                .padding(.bottom, 14)
                        }
                    }
                    StudioLabel(text: String(localized: "Quand")).padding(.horizontal, DinizSpacing.lg)
                    StudioWords(options: [false, true], selection: Binding(get: { session.draft.scheduledAt != nil }, set: { later in
                        if later { isScheduling = true } else { session.draft.scheduledAt = nil }
                    }), label: { $0 ? String(localized: "Programmer") : String(localized: "Maintenant") })
                    .padding(.horizontal, DinizSpacing.lg)
                    if let date = session.draft.scheduledAt {
                        Label(StudioScheduleSheet.longDate(date), systemImage: "clock")
                            .font(DinizFont.interface(DinizFontSize.body))
                            .padding(.horizontal, DinizSpacing.lg)
                            .padding(.top, 8)
                            .onTapGesture { isScheduling = true }
                    }
                    Spacer().frame(height: 14)
                    StudioLabel(text: String(localized: "Les autres peuvent")).padding(.horizontal, DinizSpacing.lg)
                    HStack {
                        Text("La remixer").font(DinizFont.interface(DinizFontSize.bodyLarge - 0.5))
                        Spacer()
                        StudioWords(options: [true, false], selection: Binding(get: { session.draft.remixOpen }, set: {
                            session.draft.remixOpen = $0
                            session.scheduleSave()
                        }), label: { $0 ? String(localized: "Ouvert") : String(localized: "Fermé") }, size: DinizFontSize.body, spacing: 16, underlineRow: false)
                        .fixedSize()
                    }
                    .padding(.horizontal, DinizSpacing.lg)
                    Text("Ouvert : on peut la reprendre dans une nouvelle œuvre, toujours avec ton nom dessus.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(.white.opacity(0.55))
                        .padding(.horizontal, DinizSpacing.lg)
                        .padding(.bottom, 14)
                    // Seulement quand le serveur dit avoir le registre KHIS Rights : on ne promet pas une protection qu'on n'a
                    // pas (même règle que la ligne de Paramètres).
                    if let protection, protection.isAvailable {
                        StudioLabel(text: String(localized: "Protection")).padding(.horizontal, DinizSpacing.lg)
                        protectionBlock(isOn: protection.isEnabled)
                    }
                    if session.draft.page == nil { StudioRow(
                        title: String(localized: "Décrire l'image"),
                        detail: session.draft.altText.isEmpty ? String(localized: "pour qui ne voit pas") : session.draft.altText
                    ) { isDescribing = true } }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 4)
            }
        }
        .foregroundStyle(.white)
        .task { protection = try? await session.center.repository.protection() }
        .sheet(isPresented: $isScheduling) {
            Group {
                StudioScheduleSheet(date: Binding(get: { session.draft.scheduledAt ?? .now.addingTimeInterval(3 * 3600) }, set: {
                    session.draft.scheduledAt = $0
                }))
                .presentationDetents([.large])
                .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
        .sheet(isPresented: $isDescribing, onDismiss: { session.scheduleSave() }) {
            Group {
                AltTextSheet(text: $session.draft.altText).presentationDetents([.medium]).preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
    }

    private var whereNote: String {
        if let salon = session.draft.salon {
            return String(localized: "Le Général et ton profil. Son aura compte en \(salon.label).")
        }
        return String(localized: "Libre : le Général et ton profil seulement.")
    }

    private func protectionBlock(isOn on: Bool) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: on ? "checkmark.shield" : "shield.slash").font(.system(size: 18))
            VStack(alignment: .leading, spacing: 3) {
                Text(on ? String(localized: "Protégée à la publication") : String(localized: "Pas protégée"))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge - 0.5, weight: .semibold))
                Text(on
                     ? String(localized: "Son empreinte, son titre et sa date sont enregistrés dans KHIS Rights : la preuve que l'œuvre est à toi, depuis ce jour-là.")
                     : String(localized: "La protection de chaque publication est désactivée."))
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(.white.opacity(0.55))
                    .fixedSize(horizontal: false, vertical: true)
                Text("Réglé dans Paramètres › Protection des œuvres")
                    .font(DinizFont.interface(DinizFontSize.label + 1))
                    .foregroundStyle(.white.opacity(0.45))
                    .padding(.top, 2)
            }
        }
        .padding(.horizontal, DinizSpacing.lg)
        .padding(.vertical, 12)
        .accessibilityElement(children: .combine)
    }
}

// MARK: - Aperçu, puis Publier (C15)

/// L'aperçu exact, comme dans le fil ou le profil ; en bas, le résumé et « Publier » (ou « Programmer »,
/// « Envoyer » pour un duel). Publier ferme le studio tout de suite : la barre en haut de l'app suit la suite.
struct StudioPreviewView: View {
    @Bindable var session: StudioSession
    let domains: [ArtDomain]
    let onBack: () -> Void
    let onDone: () -> Void
    @State private var place: Place = .feed
    @State private var isSending = false
    @State private var message: String?
    @State private var isDescribing = false
    @AppStorage(DinizPreferences.describeReminderKey) private var remindToDescribe = true
    /// La clé de cette demande de publication : la répéter (double appui, réseau coupé) ne publie qu'une fois.
    @State private var key = UUID().uuidString

    enum Place: CaseIterable { case feed, profile }

    private var isDuel: Bool { !session.draft.battleID.isEmpty }

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.black.ignoresSafeArea()
            preview.ignoresSafeArea()
            // Une page de texte : un voile court en haut, comme dans le fil ; sans lui, la barre blanche se perd sur un
            // papier clair.
            let page = session.draft.page
            LinearGradient(
                stops: page == nil
                    ? [.init(color: .black.opacity(0.55), location: 0), .init(color: .clear, location: 0.5)]
                    : [.init(color: .black.opacity(page?.isLightPaper == true ? 0.42 : 0.3), location: 0), .init(color: .clear, location: 0.13)],
                startPoint: .top, endPoint: .bottom
            )
            .allowsHitTesting(false)
            .ignoresSafeArea()
            VStack(spacing: 0) {
                HStack {
                    StudioBarWord(title: "‹", action: onBack).accessibilityLabel(String(localized: "Retour"))
                    Spacer()
                    if !isDuel {
                        StudioWords(options: Place.allCases, selection: $place, label: label(of:), size: DinizFontSize.body + 0.5, spacing: 18, underlineRow: false)
                            .fixedSize()
                    }
                    Spacer()
                    Color.clear.frame(width: 64, height: 44)
                }
                .padding(.horizontal, DinizSpacing.sm)
                Spacer()
                sheet
            }
        }
        .foregroundStyle(.white)
            .sheet(isPresented: $isDescribing, onDismiss: { session.scheduleSave() }) {
            Group {
                AltTextSheet(text: $session.draft.altText) { Task { await send() } }
                    .presentationDetents([.medium])
                    .preferredColorScheme(.dark)
            }
            .dinizLayer(.work)
        }
    }

    private func label(of place: Place) -> String {
        switch place {
        case .feed: String(localized: "Fil")
        case .profile: String(localized: "Profil")
        }
    }

    @ViewBuilder
    private var preview: some View {
        switch place {
        case .profile:
            // Dans mon profil : la première case de la grille, à côté de mes œuvres.
            VStack {
                Spacer().frame(height: 120)
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 2), count: 3), spacing: 2) {
                    StudioWorkCard(session: session).aspectRatio(4 / 5, contentMode: .fill)
                    ForEach(0..<5, id: \.self) { _ in Color.white.opacity(0.06).aspectRatio(4 / 5, contentMode: .fill) }
                }
                Spacer()
            }
        case .feed:
            ZStack(alignment: .bottomLeading) {
                if let page = session.draft.page {
                    // Comme dans le fil : la page en plein écran, sur son papier.
                    Color(dinizHex: page.paper)
                    StudioPagePreview(page: page, signature: "", compact: false)
                        .padding(.top, 96)
                        .padding(.trailing, 56)
                        .padding(.bottom, 230)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                    // Le son qui accompagne le texte, comme dans le fil.
                    StudioPreviewSound(session: session)
                } else if session.isTrack, let habillage = session.draft.habillage {
                    HabillageView(habillage: habillage, cover: session.items.first?.preview, coverURL: nil, title: session.draft.text, isPlaying: true)
                        .padding(.horizontal, 24)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else if !session.items.isEmpty {
                    // Comme dans le fil : la vidéo tourne, le montage se lit, le son s'entend.
                    StudioPreviewPlayback(session: session)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                }
                VStack(alignment: .leading, spacing: 8) {
                    Text(session.draft.text.components(separatedBy: "\n").first ?? "")
                        .font(DinizFont.oeuvre(34))
                        .shadow(color: .black.opacity(0.45), radius: 12, y: 2)
                }
                .padding(.horizontal, 16)
                .padding(.trailing, 64)
                .padding(.bottom, 210)
            }
        }
    }

    /// Le résumé et l'action, sur une feuille sombre en bas.
    private var sheet: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text(summary)
                .font(DinizFont.interface(DinizFontSize.caption + 0.5))
                .foregroundStyle(.white.opacity(0.55))
                .fixedSize(horizontal: false, vertical: true)
            if let message {
                Text(message).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraTextOnMedia)
            } else if session.hasFailedUpload {
                // « Publier » reste grisé : on dit pourquoi (la vignette marquée, au choix des médias, désigne lequel).
                Text("Un média de cette publication n'a pas pu être envoyé : remplace-le, puis réessaie.")
                    .font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.auraTextOnMedia)
            }
            HStack(alignment: .firstTextBaseline) {
                Text(actionTitle)
                    .font(DinizFont.interface(26, weight: .semibold))
                    .dinizTracking(-0.4)
                    .padding(.bottom, 2)
                    .overlay(alignment: .bottom) { Rectangle().fill(.white).frame(height: 2) }
                    .opacity(session.isDeclared && !isSending ? 1 : 0.4)
                    .onTapGesture { if session.isDeclared, !isSending { publishTapped() } }
                    .accessibilityAddTraits(.isButton)
                Spacer()
                if isSending { ProgressView().tint(.white) }
            }
        }
        .padding(.horizontal, 20)
        .padding(.top, 18)
        .padding(.bottom, 30)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(UnevenRoundedRectangle(topLeadingRadius: 18, topTrailingRadius: 18).fill(Color(dinizHex: 0x0A0A0B)).ignoresSafeArea(edges: .bottom))
    }

    private var actionTitle: String {
        if isDuel { return String(localized: "Envoyer") }
        return session.draft.scheduledAt != nil ? String(localized: "Programmer") : String(localized: "Publier")
    }

    private var summary: String {
        var first: [String] = []
        if isDuel {
            first.append(String(localized: "Participation au duel · anonyme jusqu'à la fin du vote"))
        } else {
            first.append(session.draft.salon?.label ?? String(localized: "Libre"))
            first.append(session.draft.scheduledAt.map(StudioScheduleSheet.inlineDate) ?? String(localized: "maintenant"))
        }
        if session.draft.page != nil {
            first.append(String(localized: "un texte"))
        } else if session.isTrack {
            first.append(session.draft.habillage?.label ?? String(localized: "un morceau"))
        } else {
            first.append(session.items.count > 1 ? String(localized: "\(session.items.count) médias") : String(localized: "1 média"))
        }
        var lines = [first.joined(separator: " · ")]
        let credits = session.draft.credits.filter { !$0.handle.isEmpty }
        if !credits.isEmpty {
            let waiting = String(localized: " (attend son accord)")
            lines.append(String(localized: "Crédits : ") + credits.map { "@\($0.handle)" + waiting }.joined(separator: ", "))
        }
        return lines.joined(separator: "\n")
    }

    /// Une image sans description : la demander d'abord, si le rappel est activé (Paramètres › Décrire les images).
    private func publishTapped() {
        let undescribed = session.draft.page == nil && !session.items.isEmpty
            && session.draft.altText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        if remindToDescribe, undescribed {
            isDescribing = true
        } else {
            Task { await send() }
        }
    }

    private func send() async {
        isSending = true
        defer { isSending = false }
        message = nil
        session.draft.credits = session.draft.credits.filter { !$0.handle.isEmpty }
        await session.flush()
        do {
            if let date = session.draft.scheduledAt, !isDuel {
                try await session.center.schedule(session.draft, at: date)
            } else {
                try await session.center.publish(session.draft, key: key, thumbnail: session.items.first?.preview)
            }
            onDone()
        } catch DinizFailure.rejected(let reason) {
            message = reason
        } catch {
            message = String(localized: "Le serveur est injoignable. Ton brouillon est gardé : réessaie dans un instant.")
        }
    }
}
