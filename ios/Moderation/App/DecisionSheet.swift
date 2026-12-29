import SwiftUI
import DinizUIKit

/// Décider en un geste : l'action est choisie, la motivation type est déjà écrite (modifiable), un seul bouton envoie
/// et passe au suivant. Les conséquences sont dites ligne par ligne, comme dans toutes les feuilles DINIZ.
struct DecisionSheet: View {
    @Bindable var store: ModerationStore
    let kind: String
    let target: String
    /// Les actions qu'on peut choisir ici ; une seule : la feuille ne montre pas de choix.
    let actions: [String]
    /// Le motif signalé le plus grave, quand aucune motivation type n'en donne.
    let fallbackReason: String
    let onDone: () -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var action: String
    @State private var templateKey: String?
    @State private var reason = "other"
    @State private var rule = ""
    @State private var statement = ""
    @State private var days = 7

    init(
        store: ModerationStore, kind: String, target: String, action: String, actions: [String]? = nil,
        fallbackReason: String, onDone: @escaping () -> Void = {}
    ) {
        self.store = store
        self.kind = kind
        self.target = target
        self.actions = actions ?? [action]
        self.fallbackReason = fallbackReason
        self.onDone = onDone
        _action = State(initialValue: action)
    }

    private var templates: [Template] { store.templates(kind: kind, action: action) }

    /// La motivation type du motif signalé, s'il y en a une ; sinon la première.
    private var suggested: Template? { templates.first { $0.reason == fallbackReason } ?? templates.first }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                Text(Labels.action(action))
                    .font(DinizFont.interface(22, weight: .bold))
                    .dinizTracking(-0.4)
                if actions.count > 1 { actionPicker }
                VStack(alignment: .leading, spacing: DinizSpacing.md) {
                    ForEach(Array(consequences.enumerated()), id: \.offset) { _, line in
                        HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
                            Image(systemName: line.icon)
                                .font(.system(size: 15))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .frame(width: 22)
                                .accessibilityHidden(true)
                            Text(line.text)
                                .font(DinizFont.interface(DinizFontSize.body + 1))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
                if action == "suspend" { duration }
                if !templates.isEmpty { templateChips }
                fields
                buttons
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.md)
        }
        .scrollBounceBehavior(.basedOnSize)
        .background(DinizPalette.background)
        .dinizSwipeDownClosesKeyboard()
        .presentationDetents([.large])
        .onAppear { apply(suggested) }
        .onChange(of: action) { _, _ in apply(suggested) }
    }

    // MARK: Les pièces

    private var actionPicker: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: DinizSpacing.sm) {
                ForEach(actions, id: \.self) { code in
                    chip(Labels.action(code), isOn: action == code) { action = code }
                }
            }
        }
    }

    private var duration: some View {
        HStack(spacing: DinizSpacing.sm) {
            Text("Durée").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            ForEach([1, 7, 30, 90], id: \.self) { n in
                chip(n == 1 ? String(localized: "1 jour") : String(localized: "\(n) jours"), isOn: days == n) { days = n }
            }
        }
    }

    private var templateChips: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            Text("MOTIF").font(DinizFont.interface(DinizFontSize.label, weight: .medium)).dinizTracking(2)
                .foregroundStyle(DinizPalette.textMuted)
            FlowChips(items: templates.map { ($0.key, $0.label) }, selected: templateKey) { key in
                apply(templates.first { $0.key == key })
            }
        }
    }

    private var fields: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            if action != "dismiss" {
                TextField(String(localized: "Règle ou loi appliquée"), text: $rule)
                    .modifier(FieldStyle())
            }
            TextField(String(localized: "Motivation, que l'auteur lira (une phrase au moins)"), text: $statement, axis: .vertical)
                .lineLimit(3...8)
                .padding(.vertical, 8)
                .modifier(FieldStyle())
            Text(action == "dismiss"
                 ? String(localized: "Seuls les signaleurs l'apprennent, sans la motivation.")
                 : String(localized: "Gardée telle quelle, la motivation est lue dans la langue de l'auteur."))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
        }
    }

    private var buttons: some View {
        VStack(spacing: DinizSpacing.xs) {
            Button(action: send) {
                Text(Labels.actionNext(action))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(isDestructive ? Color.white : DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Capsule().fill(isDestructive ? DinizPalette.live : DinizPalette.textPrimary))
                    .opacity(isReady ? 1 : 0.4)
                    .contentShape(Capsule())
            }
            .buttonStyle(.plain)
            .disabled(!isReady || store.isWorking)
            Button { dismiss() } label: {
                Text("Annuler")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                    .frame(maxWidth: .infinity, minHeight: 48)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
        }
        .padding(.top, DinizSpacing.sm)
    }

    private func chip(_ title: String, isOn: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                .foregroundStyle(isOn ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                .padding(.horizontal, 12)
                .frame(minHeight: 36)
                .background(Capsule().fill(isOn ? DinizPalette.textPrimary : Color.clear))
                .overlay(Capsule().strokeBorder(isOn ? Color.clear : DinizPalette.border, lineWidth: 1))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }

    // MARK: La logique

    private func apply(_ template: Template?) {
        templateKey = template?.key
        reason = template?.reason ?? fallbackReason
        rule = template?.rule ?? ""
        statement = template?.statement ?? ""
    }

    private var isDestructive: Bool { action == "remove" || action == "suspend" }

    /// Comme le serveur : une motivation de 20 signes au moins, et la règle sauf pour classer sans suite.
    private var isReady: Bool {
        statement.trimmingCharacters(in: .whitespacesAndNewlines).count >= 20
            && (action == "dismiss" || !rule.trimmingCharacters(in: .whitespaces).isEmpty)
    }

    private var consequences: [(icon: String, text: String)] {
        let author = String(localized: "L'auteur lit la motivation et peut contester pendant six mois.")
        let reporters = String(localized: "Les signaleurs apprennent la suite donnée.")
        switch (action, kind) {
        case ("remove", "sound"): return [("speaker.slash", String(localized: "Le son est coupé sur toutes les œuvres qui le reprennent.")), ("bubble.left", author), ("flag", reporters)]
        case ("remove", _): return [("eye.slash", String(localized: "L'œuvre disparaît de DINIZ ; son aura est gelée.")), ("bubble.left", author), ("flag", reporters)]
        case ("mask", _): return [("eye.slash", String(localized: "Elle est cachée le temps de l'examen ; le dossier reste ouvert.")), ("bubble.left", author)]
        case ("blur", _): return [("drop", String(localized: "Elle reste en ligne, floutée derrière un avertissement.")), ("bubble.left", author), ("flag", reporters)]
        case ("warn", _): return [("exclamationmark.bubble", String(localized: "Rien n'est retiré : l'auteur reçoit un avertissement motivé.")), ("flag", reporters)]
        case ("suspend", _): return [("person.crop.circle.badge.xmark", String(localized: "Le compte ne peut plus publier ni écrire, et n'apparaît plus nulle part.")), ("bubble.left", author), ("flag", reporters)]
        case ("restore", "account"): return [("person.crop.circle.badge.checkmark", String(localized: "La suspension est levée tout de suite.")), ("bubble.left", String(localized: "L'auteur est prévenu."))]
        case ("restore", _): return [("arrow.uturn.backward", String(localized: "Elle revient en ligne, sans flou ni avertissement.")), ("bubble.left", String(localized: "L'auteur est prévenu."))]
        default: return [("checkmark.circle", String(localized: "Rien n'est retiré.")), ("flag", reporters)]
        }
    }

    private func send() {
        let body = DecisionBody(
            targetKind: kind, target: target, action: action, reason: reason,
            rule: action == "dismiss" ? "" : rule.trimmingCharacters(in: .whitespaces),
            statement: statement.trimmingCharacters(in: .whitespacesAndNewlines),
            days: action == "suspend" ? days : nil
        )
        Task {
            if await store.decide(body) {
                dismiss()
                onDone()
            }
        }
    }
}

/// Des puces qui passent à la ligne quand la largeur manque.
struct FlowChips: View {
    let items: [(key: String, label: String)]
    let selected: String?
    let pick: (String) -> Void

    var body: some View {
        FlowLayout(spacing: DinizSpacing.sm) {
            ForEach(items, id: \.key) { item in
                let isOn = item.key == selected
                Button { pick(item.key) } label: {
                    Text(item.label)
                        .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                        .foregroundStyle(isOn ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 36)
                        .background(Capsule().fill(isOn ? DinizPalette.textPrimary : Color.clear))
                        .overlay(Capsule().strokeBorder(isOn ? Color.clear : DinizPalette.border, lineWidth: 1))
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
    }
}

/// Une disposition en lignes : chaque vue à la suite, une nouvelle ligne quand la largeur est pleine.
struct FlowLayout: Layout {
    var spacing: CGFloat

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0, x + size.width > width {
                y += line + spacing
                x = 0
                line = 0
            }
            x += size.width + spacing
            line = max(line, size.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: min(widest, width), height: y + line)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, line: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX, x + size.width > bounds.maxX {
                y += line + spacing
                x = bounds.minX
                line = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            line = max(line, size.height)
        }
    }
}
