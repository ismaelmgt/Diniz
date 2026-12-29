import SwiftUI
import DinizUIKit

// MARK: - La pile

/// Tout ce qui attend une personne, un dossier à la fois : le plus urgent en grand, ce qui suit en dessous. Une
/// décision prise, le suivant monte seul. La pile vide, tout est vu.
struct PileView: View {
    @Bindable var store: ModerationStore
    let openHealth: () -> Void
    /// Le dossier ouvert ; `nil` : le premier de la pile.
    @State private var focus: String?
    @State private var deciding: DecisionRequest?
    @State private var settling: SettleRequest?

    private var pile: [PileItem] { store.pile }
    private var current: PileItem? { pile.first { $0.id == focus } ?? pile.first }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                    header
                    if let alarm = store.alarm { banner(alarm) }
                    if let current {
                        card(current).id(current.id)
                        next(after: current)
                    } else if store.isLoading, store.checkedAt == nil {
                        ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 200)
                    } else {
                        empty
                    }
                    if store.appealsForOthers > 0 { othersNote }
                }
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.top, DinizSpacing.md)
                // La barre d'onglets flotte au-dessus du bas de l'écran : rien ne doit passer dessous.
                .padding(.bottom, 96)
            }
            .background(DinizPalette.background.ignoresSafeArea())
            .refreshable { await store.refresh() }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: CaseRoute.self) { route in
                CaseView(store: store, kind: route.kind, target: route.target, title: route.title)
            }
        }
        .sheet(item: $deciding) { request in
            DecisionSheet(
                store: store, kind: request.kind, target: request.target, action: request.action,
                actions: request.actions, fallbackReason: request.reason
            ) { focus = nil }
        }
        .sheet(item: $settling) { request in
            AppealSheet(store: store, appeal: request.appeal, overturn: request.overturn) { focus = nil }
        }
    }

    // MARK: En-tête

    private var header: some View {
        HStack(alignment: .lastTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text("DINIZ · MONITEUR")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold)).dinizTracking(2)
                    .foregroundStyle(DinizPalette.textSecondary)
                Text(pile.isEmpty ? String(localized: "Pile") : String(localized: "Pile · \(pile.count)"))
                    .font(DinizFont.interface(28, weight: .semibold))
                    .accessibilityAddTraits(.isHeader)
            }
            Spacer()
            Text(store.doneToday == 1 ? String(localized: "1 traité aujourd'hui") : String(localized: "\(store.doneToday) traités aujourd'hui"))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
        }
    }

    private func banner(_ service: ServiceHealth) -> some View {
        Button(action: openHealth) {
            HStack(spacing: 10) {
                Image(systemName: "exclamationmark.triangle").foregroundStyle(Warn.color)
                Text(alarmText(service))
                    .font(DinizFont.interface(DinizFontSize.body))
                    .multilineTextAlignment(.leading)
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.system(size: 12, weight: .semibold)).foregroundStyle(DinizPalette.textSecondary)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 10)
            .background(RoundedRectangle(cornerRadius: 12).fill(Warn.background))
            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Warn.border, lineWidth: 1))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    private func alarmText(_ service: ServiceHealth) -> String {
        if service.key == "sightengine", let day = service.meters.first(where: { $0.key == "day" }) {
            let worst = service.meters.max { $0.ratio < $1.ratio } ?? day
            let percent = Int((min(worst.ratio, 9.99) * 100).rounded())
            return worst.key == "month"
                ? String(localized: "Sightengine à \(percent) % du mois")
                : String(localized: "Sightengine à \(percent) % du jour")
        }
        if service.key == "pending" { return String(localized: "\(service.count) œuvres attendent l'examen automatique") }
        return String(localized: "\(Labels.service(service.key)) : \(Labels.state(service.state))")
    }

    // MARK: Le dossier ouvert

    @ViewBuilder
    private func card(_ item: PileItem) -> some View {
        switch item {
        case .report(let c):
            ReportCard(
                store: store, item: c, canPostpone: item.canPostpone,
                decide: { action, actions, reason in
                    deciding = DecisionRequest(kind: c.targetKind, target: c.target, action: action, actions: actions, reason: reason)
                },
                postpone: { postpone(item) }
            )
        case .appeal(let a):
            AppealCard(appeal: a, settle: { overturn in settling = SettleRequest(appeal: a, overturn: overturn) }, postpone: { postpone(item) })
        case .automated(let a):
            AutomatedCard(
                store: store, item: a,
                correct: {
                    let others = ["restore", "blur", "remove"].filter { $0 != a.action }
                    deciding = DecisionRequest(kind: "work", target: a.contentId, action: others[0], actions: others, reason: a.reason)
                },
                postpone: { postpone(item) }
            )
        case .problem(let p):
            ProblemCard(store: store, problem: p, postpone: { postpone(item) })
        }
    }

    private func postpone(_ item: PileItem) {
        store.postpone(item)
        focus = nil
    }

    @ViewBuilder
    private func next(after current: PileItem) -> some View {
        let rest = pile.filter { $0.id != current.id }.prefix(3)
        if !rest.isEmpty {
            VStack(alignment: .leading, spacing: 8) {
                SectionLabel(text: String(localized: "ENSUITE"))
                ForEach(Array(rest)) { item in
                    Button { focus = item.id } label: {
                        HStack {
                            Text(summary(item)).font(DinizFont.interface(DinizFontSize.body)).lineLimit(1)
                            Spacer()
                            Text(Labels.age(item.since)).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary)
                        }
                        .frame(minHeight: 36)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                if pile.count > 4 {
                    Text(String(localized: "et \(pile.count - 4) de plus"))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
        }
    }

    private func summary(_ item: PileItem) -> String {
        switch item {
        case .report(let c): "\(Labels.kind(c.targetKind)) · \(c.reasons.first.map(Labels.reason) ?? "")"
        case .appeal(let a): a.decision.automated ? String(localized: "Recours · contre l'examen automatique") : String(localized: "Recours · contre une décision")
        case .automated(let a): String(localized: "Examen auto · \(Labels.doneByScreening(a.action))")
        case .problem: String(localized: "Problème de l'app")
        }
    }

    private var empty: some View {
        VStack(spacing: DinizSpacing.md) {
            Image(systemName: "checkmark.circle").font(.system(size: 48, weight: .light))
            Text("Tout est vu").font(DinizFont.interface(24, weight: .semibold))
            if let checked = store.checkedAt {
                Text("Vérifié à \(checked.formatted(.dateTime.hour().minute())). Tire vers le bas pour revoir.")
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .multilineTextAlignment(.center)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.top, 80)
    }

    private var othersNote: some View {
        HStack(alignment: .top, spacing: 10) {
            Image(systemName: "lock").foregroundStyle(DinizPalette.textSecondary)
            Text(store.appealsForOthers == 1
                 ? String(localized: "1 recours contre ta propre décision : un autre modérateur le tranche, il n'est pas dans ta pile.")
                 : String(localized: "\(store.appealsForOthers) recours contre tes propres décisions : un autre modérateur les tranche, ils ne sont pas dans ta pile."))
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
        }
        .padding(14)
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
    }
}

/// Ouvrir le dossier complet d'une cible (historique, signalements, toutes les décisions).
struct CaseRoute: Hashable {
    let kind: String
    let target: String
    let title: String
}

struct DecisionRequest: Identifiable {
    let kind: String
    let target: String
    let action: String
    let actions: [String]
    let reason: String
    var id: String { "\(kind):\(target):\(action)" }
}

struct SettleRequest: Identifiable {
    let appeal: AppealCase
    let overturn: Bool
    var id: String { "\(appeal.id):\(overturn)" }
}

// MARK: - Les cartes

/// Un signalement : la cible telle quelle, ses motifs, et les trois décisions les plus courantes.
private struct ReportCard: View {
    @Bindable var store: ModerationStore
    let item: CaseItem
    let canPostpone: Bool
    let decide: (_ action: String, _ actions: [String], _ reason: String) -> Void
    let postpone: () -> Void
    @State private var detail: CaseDetail?
    @State private var unblurred = false

    private var blurred: Bool { detail?.decisions.first?.action == "blur" }
    private var reason: String { item.reasons.first ?? "other" }

    var body: some View {
        PileCard {
            CardHeader(
                badge: Labels.severity(item.severity), badgeStyle: item.severity >= 4 ? .alarm : .plain,
                kind: String(localized: "SIGNALEMENT · \(Labels.kind(item.targetKind).uppercased())"), since: item.oldestAt
            )
            if let detail {
                TargetView(detail: detail, blurred: blurred && !unblurred, toggleBlur: blurred ? { unblurred.toggle() } : nil)
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 120)
            }
            Chips(texts: reasonChips)
            if let first = detail?.reports.first(where: { !$0.details.isEmpty }) {
                Text("« \(first.details) »").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
            QuickActions(actions: quick, label: label) { decide($0, [$0], reason) }
            HStack {
                Button(String(localized: "Autre décision")) { decide(all.first ?? "dismiss", all, reason) }
                Spacer()
                NavigationLink(value: CaseRoute(kind: item.targetKind, target: item.target, title: item.targetLabel)) {
                    Text("Tout le dossier")
                }
            }
            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
            .foregroundStyle(DinizPalette.textSecondary)
            .buttonStyle(.plain)
            .frame(minHeight: 36)
            if canPostpone { PostponeButton(action: postpone) }
        }
        .task(id: item.id) {
            unblurred = false
            detail = nil
            await store.claim(item)
            detail = await store.caseDetail(kind: item.targetKind, target: item.target)
        }
    }

    private var reasonChips: [String] {
        var chips = item.reasons.map(Labels.reason)
        chips.append(item.reports == 1 ? String(localized: "1 signalement") : String(localized: "\(item.reports) signalements"))
        if item.verifiedReporters > 0 {
            chips.append(item.verifiedReporters == 1 ? String(localized: "1 signaleur vérifié") : String(localized: "\(item.verifiedReporters) signaleurs vérifiés"))
        }
        if let past = detail?.decisions.count, past > 0 {
            chips.append(past == 1 ? String(localized: "1 décision passée") : String(localized: "\(past) décisions passées"))
        }
        if item.inReview { chips.append(String(localized: "En cours")) }
        return chips
    }

    private var quick: [String] {
        switch item.targetKind {
        case "work": blurred ? ["dismiss", "remove"] : ["dismiss", "blur", "remove"]
        case "sound": ["dismiss", "remove"]
        default: ["dismiss", "warn", "suspend"]
        }
    }

    private var all: [String] {
        switch item.targetKind {
        case "work": ["dismiss", "warn", "blur", "mask", "remove", "restore"]
        case "account": ["dismiss", "warn", "suspend", "restore"]
        case "sound": ["dismiss", "warn", "mask", "remove", "restore"]
        default: ["dismiss", "warn", "suspend"]
        }
    }

    private func label(_ action: String) -> String {
        switch (action, item.targetKind) {
        case ("dismiss", "work") where blurred: String(localized: "Garder floutée")
        case ("dismiss", "sound"): String(localized: "Rendre le son")
        case ("dismiss", _): String(localized: "Classer")
        case ("suspend", _): String(localized: "Suspendre")
        default: Labels.action(action)
        }
    }
}

/// Un recours que je peux trancher : la décision contestée, ce que l'auteur oppose, et les deux issues.
private struct AppealCard: View {
    let appeal: AppealCase
    let settle: (_ overturn: Bool) -> Void
    let postpone: () -> Void
    @State private var unblurred = false

    var body: some View {
        PileCard {
            CardHeader(
                badge: String(localized: "RECOURS"), badgeStyle: .aura,
                kind: appeal.decision.automated ? String(localized: "CONTRE L'EXAMEN AUTO") : String(localized: "CONTRE UNE DÉCISION"),
                since: appeal.appeal.createdAt
            )
            TargetView(
                detail: appeal.file, blurred: appeal.decision.action == "blur" && !unblurred,
                toggleBlur: appeal.decision.action == "blur" ? { unblurred.toggle() } : nil
            )
            Text("Décision contestée : \(Labels.done(appeal.decision.action)), le \(appeal.decision.createdAt.formatted(.dateTime.day().month(.wide)))")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
            Text("« \(appeal.appeal.statement) »")
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .padding(12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surfaceRaised))
            QuickActions(actions: ["upheld", "overturned"], label: { $0 == "upheld" ? String(localized: "Maintenir") : String(localized: "Lever la décision") }) {
                settle($0 == "overturned")
            }
            PostponeButton(action: postpone)
        }
    }
}

/// Une décision de l'examen automatique que personne n'a encore revue : elle tient, ou on la corrige.
private struct AutomatedCard: View {
    @Bindable var store: ModerationStore
    let item: AutomatedItem
    let correct: () -> Void
    let postpone: () -> Void
    @State private var unblurred = false

    var body: some View {
        PileCard {
            CardHeader(badge: String(localized: "EXAMEN AUTO"), badgeStyle: .plain, kind: Labels.doneByScreening(item.action).uppercased(), since: item.createdAt)
            HStack(alignment: .top, spacing: 12) {
                MediaThumb(path: item.thumbnailUrl)
                    .blur(radius: unblurred ? 0 : 18)
                    .frame(width: 110, height: 138)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                VStack(alignment: .leading, spacing: 6) {
                    Text(item.title.isEmpty ? String(localized: "Sans texte") : item.title)
                        .font(DinizFont.oeuvre(19))
                        .lineLimit(3)
                    Text(item.authorHandle.isEmpty ? "" : "@\(item.authorHandle)")
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.textSecondary)
                    Button(unblurred ? String(localized: "Remettre le flou") : String(localized: "Voir sans le flou")) { unblurred.toggle() }
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        .underline()
                        .buttonStyle(.plain)
                        .frame(minHeight: 44)
                }
            }
            Chips(texts: item.scores.sorted { $0.value > $1.value }.map { "\(Labels.score($0.key)) \($0.value.formatted(.number.precision(.fractionLength(2))))" })
            QuickActions(actions: ["check", "correct"], label: { $0 == "check" ? String(localized: "Elle tient") : String(localized: "Corriger") }) { choice in
                if choice == "check" { Task { await store.check(item) } } else { correct() }
            }
            PostponeButton(action: postpone)
        }
    }
}

/// Un problème de l'app signalé par un membre : on le lit, on le note ailleurs si besoin, puis « Vu ».
private struct ProblemCard: View {
    @Bindable var store: ModerationStore
    let problem: Problem
    let postpone: () -> Void

    var body: some View {
        PileCard {
            CardHeader(badge: String(localized: "PROBLÈME"), badgeStyle: .plain, kind: String(localized: "DE L'APP"), since: problem.createdAt)
            Text(problem.details.isEmpty ? String(localized: "Sans description.") : "« \(problem.details) »")
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
            if !problem.reporterHandle.isEmpty {
                Text("@\(problem.reporterHandle)").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
            QuickActions(actions: ["done"], label: { _ in String(localized: "Vu") }) { _ in
                Task { await store.closeProblem(problem) }
            }
            PostponeButton(action: postpone)
        }
    }
}

// MARK: - Pièces des cartes

private struct PileCard<Content: View>: View {
    @ViewBuilder let content: Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) { content }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 20).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 20).strokeBorder(DinizPalette.border, lineWidth: 1))
    }
}

private struct CardHeader: View {
    enum Style { case alarm, aura, plain }
    let badge: String
    let badgeStyle: Style
    let kind: String
    let since: Date

    var body: some View {
        HStack(spacing: 8) {
            Text(badge)
                .font(DinizFont.interface(DinizFontSize.label, weight: .bold)).dinizTracking(1)
                .padding(.horizontal, 8)
                .padding(.vertical, 4)
                .foregroundStyle(foreground)
                .background(RoundedRectangle(cornerRadius: 6).fill(background))
            Text(kind)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold)).dinizTracking(1)
                .foregroundStyle(DinizPalette.textSecondary)
                .lineLimit(1)
            Spacer(minLength: 0)
            Text(String(localized: "il y a \(Labels.age(since))"))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
        }
    }

    private var background: Color {
        switch badgeStyle {
        case .alarm: DinizPalette.live
        case .aura: DinizPalette.aura.opacity(0.22)
        case .plain: DinizPalette.surfaceRaised
        }
    }

    private var foreground: Color {
        switch badgeStyle {
        case .alarm: DinizPalette.onLive
        case .aura: DinizPalette.auraText
        case .plain: DinizPalette.textPrimary
        }
    }
}

/// La cible d'un dossier : l'œuvre (floutée si elle l'est), le compte, ou le message.
struct TargetView: View {
    let detail: CaseDetail
    let blurred: Bool
    let toggleBlur: (() -> Void)?

    var body: some View {
        if let work = detail.work {
            VStack(alignment: .leading, spacing: 8) {
                // Une image n'a pas d'affiche (le serveur l'envoie vide) : on prend l'image elle-même.
                MediaThumb(path: (work.media.posterUrl ?? "").isEmpty ? work.media.url : work.media.posterUrl ?? "")
                    .blur(radius: blurred ? 22 : 0)
                    .frame(maxWidth: .infinity)
                    .frame(height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay {
                        if let toggleBlur {
                            Button(blurred ? String(localized: "Voir sans le flou") : String(localized: "Remettre le flou"), action: toggleBlur)
                                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                                .padding(.horizontal, 14)
                                .frame(minHeight: 36)
                                .background(Capsule().fill(DinizPalette.background.opacity(0.75)))
                                .buttonStyle(.plain)
                        }
                    }
                Text(work.title.isEmpty ? String(localized: "Sans texte") : work.title)
                    .font(DinizFont.oeuvre(21))
                    .lineLimit(3)
                Text(stateLine).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
        } else if let account = detail.account {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 12) {
                    DinizAvatar(url: mediaURL(account.avatarUrl ?? ""), name: account.displayName, size: 56)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(account.displayName).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        Text("@\(account.handle)").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                        if let until = detail.suspendedUntil {
                            Text("Suspendu jusqu'au \(until.formatted(.dateTime.day().month(.wide)))")
                                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                        }
                    }
                }
                if let text = detail.messageText {
                    Text(text.isEmpty ? String(localized: "Photo, vidéo ou message vocal") : text)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .padding(12)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surfaceRaised))
                }
            }
        } else {
            Text(detail.targetLabel).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
        }
    }

    private var stateLine: String {
        let who = detail.account.map { "@\($0.handle)" } ?? ""
        switch detail.workState {
        case "removed": return String(localized: "\(who) · retirée")
        case "masked": return String(localized: "\(who) · masquée")
        case "pending": return String(localized: "\(who) · en attente d'examen")
        default: return blurred ? String(localized: "\(who) · floutée") : who
        }
    }
}

private struct Chips: View {
    let texts: [String]

    var body: some View {
        FlowLayout(spacing: 6) {
            ForEach(Array(texts.enumerated()), id: \.offset) { _, text in
                Text(text)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(RoundedRectangle(cornerRadius: 8).fill(DinizPalette.surfaceRaised))
            }
        }
    }
}

/// Les décisions d'un geste : la dernière en plein (la plus forte), les autres en trait.
private struct QuickActions: View {
    let actions: [String]
    let label: (String) -> String
    let pick: (String) -> Void

    var body: some View {
        HStack(spacing: 8) {
            ForEach(Array(actions.enumerated()), id: \.element) { index, action in
                let filled = index == actions.count - 1
                Button { pick(action) } label: {
                    Text(label(action))
                        .font(DinizFont.interface(DinizFontSize.body, weight: filled ? .semibold : .regular))
                        .lineLimit(1)
                        .minimumScaleFactor(0.8)
                        .foregroundStyle(filled ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .background(RoundedRectangle(cornerRadius: 14).fill(filled ? DinizPalette.textPrimary : Color.clear))
                        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(filled ? Color.clear : DinizPalette.border, lineWidth: 1))
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
            }
        }
    }
}

private struct PostponeButton: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Label(String(localized: "Pas sûr : remettre en fin de pile"), systemImage: "arrow.turn.down.right")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(maxWidth: .infinity, minHeight: 44)
                .overlay(Capsule().strokeBorder(DinizPalette.border, style: StrokeStyle(lineWidth: 1, dash: [4, 3])))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

struct SectionLabel: View {
    let text: String

    var body: some View {
        Text(text).font(DinizFont.interface(DinizFontSize.label, weight: .medium)).dinizTracking(2).foregroundStyle(DinizPalette.textMuted)
    }
}

// MARK: - Trancher un recours

/// Maintenir ou lever une décision contestée : la réponse type est déjà écrite, l'auteur la lira.
struct AppealSheet: View {
    @Bindable var store: ModerationStore
    let appeal: AppealCase
    let overturn: Bool
    let onDone: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var response = ""

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text(overturn ? String(localized: "Lever la décision") : String(localized: "Maintenir la décision"))
                .font(DinizFont.interface(22, weight: .bold))
                .dinizTracking(-0.4)
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                line(overturn ? "arrow.uturn.backward" : "checkmark.seal",
                     overturn ? String(localized: "L'œuvre est rendue, ou la suspension levée, par une nouvelle décision.") : String(localized: "La décision reste telle quelle."))
                line("bubble.left", String(localized: "L'auteur lit ta réponse ; il peut encore saisir un organisme de règlement ou le juge."))
            }
            TextField(String(localized: "Ta réponse, que l'auteur lira (une phrase au moins)"), text: $response, axis: .vertical)
                .lineLimit(3...8)
                .padding(.vertical, 8)
                .modifier(FieldStyle())
            VStack(spacing: DinizSpacing.xs) {
                Button(action: send) {
                    Text(overturn ? String(localized: "Lever et suivant") : String(localized: "Maintenir et suivant"))
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                        .foregroundStyle(DinizPalette.onPrimary)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Capsule().fill(DinizPalette.textPrimary))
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
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizSwipeDownClosesKeyboard()
        .dinizFittedSheet()
        .onAppear {
            response = (overturn ? store.templates?.appealOverturned : store.templates?.appealUpheld) ?? ""
        }
    }

    private var isReady: Bool { response.trimmingCharacters(in: .whitespacesAndNewlines).count >= 20 }

    private func line(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
            Image(systemName: icon).font(.system(size: 15)).foregroundStyle(DinizPalette.textSecondary).frame(width: 22).accessibilityHidden(true)
            Text(text).font(DinizFont.interface(DinizFontSize.body + 1)).foregroundStyle(DinizPalette.textSecondary).fixedSize(horizontal: false, vertical: true)
        }
    }

    private func send() {
        let text = response.trimmingCharacters(in: .whitespacesAndNewlines)
        Task {
            if await store.settle(appeal, overturn: overturn, response: text) {
                dismiss()
                onDone()
            }
        }
    }
}
