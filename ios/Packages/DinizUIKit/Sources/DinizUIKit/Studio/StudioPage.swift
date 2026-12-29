import DinizDomain
import SwiftUI

/// Un texte (C10) : un poème, une page, mis en forme ; ou plusieurs pages, qui se liront comme un carrousel (autant
/// qu'un carrousel a de médias). On l'écrit sur la page elle-même ; la mise en page (Page, Grand titre, Citation,
/// Manuscrit) et le papier (les six de DINIZ) se choisissent en dessous et valent pour toutes les pages. Le texte reste
/// un vrai texte : lisible par tous, cherchable, traduisible.
struct StudioPageView: View {
    @Bindable var session: StudioSession
    let onBack: () -> Void
    let onNext: () -> Void
    @State private var tool: Tool = .write
    /// La page qu'on écrit.
    @State private var index = 0
    @FocusState private var focus: Field?
    /// Un son peut accompagner le texte, joué pendant qu'on le lit : le même que sur des photos.
    @State private var music = StudioMusicPlayback()
    /// Autant de pages qu'un carrousel a de médias.
    static let pagesLimit = 10
    @Environment(\.horizontalSizeClass) private var sizeClass
    /// iPad : la page s'écrit en grand, à la même mise en page (agrandie d'un bloc, ses proportions gardées).
    private var scale: CGFloat { sizeClass == .regular ? 1.6 : 1 }

    enum Tool: CaseIterable { case write, layout, paper }
    enum Field { case heading, body }

    private var pages: [TextPage] { session.draft.pages.isEmpty ? [TextPage()] : session.draft.pages }
    private var page: TextPage { pages[min(index, pages.count - 1)] }

    /// Le titre ou le texte de la page qu'on écrit.
    private func update(_ change: (inout TextPage) -> Void) {
        var all = pages
        change(&all[min(index, all.count - 1)])
        session.draft.pages = all
        session.scheduleSave()
    }

    /// La mise en page et le papier : les mêmes pour toutes les pages, pour que le texte se lise d'un seul tenant.
    private func updateAll(_ change: (inout TextPage) -> Void) {
        var all = pages
        for i in all.indices { change(&all[i]) }
        session.draft.pages = all
        session.scheduleSave()
    }

    private func addPage() {
        guard pages.count < Self.pagesLimit else { return }
        var all = pages
        all.insert(TextPage(layout: page.layout, paper: page.paper), at: index + 1)
        session.draft.pages = all
        index += 1
        tool = .write
        focus = .body
        session.scheduleSave()
    }

    private func removePage() {
        guard pages.count > 1 else { return }
        var all = pages
        all.remove(at: index)
        session.draft.pages = all
        index = min(index, all.count - 1)
        session.scheduleSave()
    }

    /// Les pages restées vides ne partent pas.
    private func dropEmptyPages() {
        let written = pages.filter(\.isWritten)
        session.draft.pages = written.isEmpty ? [pages[0]] : written
        index = 0
        session.scheduleSave()
    }

    var body: some View {
        VStack(spacing: 0) {
            StudioBar(leading: "‹", title: String(localized: "Un texte"), trailing: String(localized: "Suivant"), trailingEnabled: pages.contains(where: \.isWritten), onLeading: onBack) {
                focus = nil
                dropEmptyPages()
                onNext()
            }
            StudioSteps(current: .shape)
            ScrollView {
                VStack(spacing: 18) {
                    musicRow
                    editablePage
                        .frame(width: 300, height: 375)
                        .scaleEffect(scale)
                        .frame(width: 300 * scale, height: 375 * scale)
                        .id(index)
                    pageStrip
                    switch tool {
                    case .write:
                        Text("Touche le titre ou le texte de la page pour écrire.")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(.white.opacity(0.55))
                            .multilineTextAlignment(.center)
                            .padding(.horizontal, DinizSpacing.lg)
                    case .layout:
                        VStack(alignment: .leading, spacing: 6) {
                            StudioLabel(text: String(localized: "Mise en page"))
                            StudioWords(options: TextPage.Layout.allCases, selection: Binding(get: { page.layout }, set: { value in updateAll { $0.layout = value } }),
                                        label: label(of:), size: DinizFontSize.body + 0.5, spacing: 18)
                        }
                        .padding(.horizontal, DinizSpacing.lg)
                    case .paper:
                        VStack(alignment: .leading, spacing: 10) {
                            StudioLabel(text: String(localized: "Papier"))
                            HStack(spacing: 12) {
                                ForEach(TextPage.papers, id: \.self) { paper in
                                    Circle()
                                        .fill(Color(dinizHex: paper))
                                        .frame(width: 34, height: 34)
                                        .overlay(Circle().stroke(.white.opacity(0.2), lineWidth: 1))
                                        .padding(3)
                                        .overlay(Circle().stroke(.white, lineWidth: page.paper == paper ? 2 : 0))
                                        .onTapGesture { updateAll { $0.paper = paper } }
                                        .accessibilityLabel(String(localized: "Papier"))
                                        .accessibilityAddTraits(page.paper == paper ? [.isButton, .isSelected] : .isButton)
                                }
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, DinizSpacing.lg)
                    }
                    Text("Écrit dans les deux polices de Diniz. Le texte reste un vrai texte : lisible par tous, cherchable, traduisible.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(.white.opacity(0.55))
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, DinizSpacing.lg)
                }
                .padding(.bottom, 90)
            }
            .scrollDismissesKeyboard(.interactively)
            // Au centre quand les trois mots tiennent ; plus longs que l'écran, ils défilent depuis le premier.
            ViewThatFits(in: .horizontal) {
                toolWords.fixedSize()
                toolWords
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.horizontal, DinizSpacing.lg)
            }
            .padding(.bottom, 12)
        }
        .foregroundStyle(.white)
        .dinizSwipeDownClosesKeyboard()
        .studioMusic(music, session: session)
    }

    private var toolWords: some View {
        StudioWords(options: Tool.allCases, selection: Binding(get: { tool }, set: { picked in
            tool = picked
            if picked == .write { focus = page.heading.isEmpty ? .heading : .body } else { focus = nil }
        }), label: label(of:), size: DinizFontSize.bodyLarge, spacing: 26, underlineRow: false)
    }

    /// Au-dessus de la page, calés sur ses bords : la pastille du son posé (à gauche) et la note qui ouvre la musique
    /// (à droite), comme sur l'aperçu des photos, sans rien cacher de ce qu'on écrit.
    private var musicRow: some View {
        HStack(spacing: 8) {
            music.pill(session)
            Spacer(minLength: 0)
            StudioMusicNote {
                focus = nil
                music.openFromNote(session)
            }
        }
        .frame(width: 300 * scale, height: 44)
        .padding(.top, 6)
    }

    /// Les pages du texte, en une ligne qui tient toujours dans la largeur de la page, même à 10 pages :
    /// « ‹ Page 3 / 9 › » pour aller d'une page à l'autre, « + Page » pour en ajouter une après celle-ci, « Retirer » pour
    /// enlever celle qu'on écrit.
    private var pageStrip: some View {
        HStack(spacing: 4) {
            stripArrow("chevron.left", label: String(localized: "Page précédente"), enabled: index > 0) { go(to: index - 1) }
            Text(verbatim: "\(index + 1) / \(pages.count)")
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .monospacedDigit()
                .frame(minWidth: 44)
                .accessibilityLabel(String(localized: "Page \(index + 1) sur \(pages.count)"))
            stripArrow("chevron.right", label: String(localized: "Page suivante"), enabled: index < pages.count - 1) { go(to: index + 1) }
            Spacer(minLength: 8)
            if pages.count < Self.pagesLimit {
                Text("+ Page")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 12)
                    .frame(height: 32)
                    .background(Capsule().stroke(.white.opacity(0.35), lineWidth: 1))
                    .contentShape(Capsule())
                    .onTapGesture(perform: addPage)
                    .accessibilityAddTraits(.isButton)
            }
            if pages.count > 1 {
                Text("Retirer")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(.white.opacity(0.6))
                    .lineLimit(1)
                    .fixedSize()
                    .padding(.leading, 10)
                    .frame(minHeight: 32)
                    .contentShape(Rectangle())
                    .onTapGesture(perform: removePage)
                    .accessibilityLabel(String(localized: "Retirer la page \(index + 1)"))
                    .accessibilityAddTraits(.isButton)
            }
        }
        // Calée sur les bords de la page.
        .frame(width: 300 * scale)
    }

    private func go(to target: Int) {
        guard pages.indices.contains(target) else { return }
        index = target
        if tool == .write { focus = pages[target].heading.isEmpty ? .heading : .body }
    }

    private func stripArrow(_ symbol: String, label: String, enabled: Bool, action: @escaping () -> Void) -> some View {
        Image(systemName: symbol)
            .font(.system(size: 15, weight: .semibold))
            .frame(width: 32, height: 32)
            .opacity(enabled ? 1 : 0.25)
            .contentShape(Rectangle())
            .onTapGesture { if enabled { action() } }
            .accessibilityLabel(label)
            .accessibilityAddTraits(.isButton)
    }

    /// La page elle-même, où l'on écrit : son titre et son texte, dans sa mise en page et sur son papier.
    private var editablePage: some View {
        let ink: Color = page.isLightPaper ? Color(dinizHex: 0x16140F) : Color(dinizHex: 0xF2EEE6)
        return VStack(alignment: page.layout == .citation ? .center : .leading, spacing: 14) {
            if page.layout == .citation { Spacer(minLength: 0) }
            TextField("", text: Binding(get: { page.heading }, set: { value in update { $0.heading = String(value.prefix(TextPage.headingLimit)) } }),
                      prompt: Text("Un titre").foregroundStyle(ink.opacity(0.35)), axis: .vertical)
                .font(StudioPagePreview.headingFont(page.layout, compact: false))
                .multilineTextAlignment(page.layout == .citation ? .center : .leading)
                .focused($focus, equals: .heading)
            TextField("", text: Binding(get: { page.body }, set: { value in update { $0.body = String(value.prefix(TextPage.bodyLimit)) } }),
                      prompt: Text("Le texte de la page").foregroundStyle(ink.opacity(0.35)), axis: .vertical)
                .font(StudioPagePreview.bodyFont(page.layout, compact: false))
                .multilineTextAlignment(page.layout == .citation ? .center : .leading)
                .lineSpacing(4)
                .focused($focus, equals: .body)
            Spacer(minLength: 0)
            Text(verbatim: "@" + String(localized: "toi").uppercased() + " · " + String(Calendar.current.component(.year, from: .now)))
                .font(DinizFont.interface(11))
                .dinizTracking(1.4)
                .opacity(0.55)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
        .foregroundStyle(ink)
        .tint(ink)
        .padding(.horizontal, 30)
        .padding(.vertical, 34)
        .background(Color(dinizHex: page.paper).shadow(color: .black.opacity(0.45), radius: 15, y: 10))
    }

    private func label(of tool: Tool) -> String {
        switch tool {
        case .write: String(localized: "Écrire")
        case .layout: String(localized: "Mise en page")
        case .paper: String(localized: "Papier")
        }
    }

    private func label(of layout: TextPage.Layout) -> String {
        switch layout {
        case .page: String(localized: "Page")
        case .titre: String(localized: "Grand titre")
        case .citation: String(localized: "Citation")
        case .manuscrit: String(localized: "Manuscrit")
        }
    }
}

/// Une page dessinée en vrai texte (aperçus, fil) : la même mise en page que l'image de couverture du serveur.
struct StudioPagePreview: View {
    let page: TextPage
    let signature: String
    let compact: Bool

    static func headingFont(_ layout: TextPage.Layout, compact: Bool) -> Font {
        let scale: CGFloat = compact ? 0.5 : 1
        switch layout {
        case .titre: return DinizFont.oeuvre(46 * scale)
        case .citation: return DinizFont.interface(13 * scale)
        case .manuscrit: return .custom("Caveat-Bold", size: 30 * scale)
        case .page: return DinizFont.oeuvre(30 * scale)
        }
    }

    static func bodyFont(_ layout: TextPage.Layout, compact: Bool) -> Font {
        let scale: CGFloat = compact ? 0.5 : 1
        switch layout {
        case .citation: return DinizFont.oeuvre(24 * scale)
        case .manuscrit: return .custom("Caveat-Bold", size: 20 * scale)
        default: return DinizFont.interface(13.5 * scale)
        }
    }

    var body: some View {
        let ink: Color = page.isLightPaper ? Color(dinizHex: 0x16140F) : Color(dinizHex: 0xF2EEE6)
        VStack(alignment: page.layout == .citation ? .center : .leading, spacing: compact ? 6 : 14) {
            if page.layout == .citation {
                Spacer(minLength: 0)
                Text("« \(page.body) »").font(Self.bodyFont(.citation, compact: compact)).multilineTextAlignment(.center)
                if !page.heading.isEmpty { Text(page.heading).font(Self.headingFont(.citation, compact: compact)) }
            } else {
                if !page.heading.isEmpty { Text(page.heading).font(Self.headingFont(page.layout, compact: compact)) }
                Text(page.body).font(Self.bodyFont(page.layout, compact: compact)).lineSpacing(compact ? 1 : 4)
            }
            Spacer(minLength: 0)
            if !signature.isEmpty {
                Text(signature.uppercased()).font(DinizFont.interface(compact ? 7 : 11)).opacity(0.55)
            }
        }
        .foregroundStyle(ink)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .padding(compact ? 12 : 30)
        .background(Color(dinizHex: page.paper))
        .accessibilityElement(children: .combine)
    }
}
