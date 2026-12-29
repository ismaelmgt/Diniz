import SwiftUI
import DinizUIKit

// MARK: - Comptes

/// Un compte cherché par son identifiant, les comptes suspendus (et « Lever »), le journal des décisions.
struct AccountsView: View {
    @Bindable var store: ModerationStore
    @State private var handle = ""
    @State private var path: [CaseRoute] = []
    @State private var lifting: SuspendedAccount?

    var body: some View {
        NavigationStack(path: $path) {
            ScrollView {
                VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                    VStack(alignment: .leading, spacing: 2) {
                        SectionLabel(text: String(localized: "DINIZ · MONITEUR"))
                        ScreenTitle(text: String(localized: "Comptes"))
                    }
                    search
                    suspendedList
                    journal
                }
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.top, DinizSpacing.md)
                .padding(.bottom, 96)
            }
            .background(DinizPalette.background.ignoresSafeArea())
            .dinizSwipeDownClosesKeyboard()
            .refreshable { await store.refresh() }
            .toolbar(.hidden, for: .navigationBar)
            .navigationDestination(for: CaseRoute.self) { route in
                CaseView(store: store, kind: route.kind, target: route.target, title: route.title)
            }
        }
        .sheet(item: $lifting) { account in
            DecisionSheet(store: store, kind: "account", target: account.handle, action: "restore", fallbackReason: "other")
        }
    }

    private var search: some View {
        HStack(spacing: 10) {
            Image(systemName: "magnifyingglass").foregroundStyle(DinizPalette.textSecondary)
            TextField(String(localized: "Un compte : @identifiant"), text: $handle)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .submitLabel(.search)
                .onSubmit(open)
        }
        .font(DinizFont.interface(DinizFontSize.bodyLarge))
        .modifier(FieldStyle())
    }

    private func open() {
        let value = handle.trimmingCharacters(in: .whitespaces).lowercased().replacingOccurrences(of: "@", with: "")
        guard !value.isEmpty else { return }
        path.append(CaseRoute(kind: "account", target: value, title: "@\(value)"))
    }

    @ViewBuilder
    private var suspendedList: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionLabel(text: String(localized: "SUSPENDUS · \(store.suspended.count)"))
            if store.suspended.isEmpty {
                Text("Aucun compte suspendu.").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            }
            ForEach(store.suspended) { account in
                HStack(spacing: 12) {
                    NavigationLink(value: CaseRoute(kind: "account", target: account.handle, title: "@\(account.handle)")) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text("@\(account.handle)").font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                            Text(line(account)).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                            if let days = account.decision?.days, days > 0 { progress(account, days: days) }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    Button { lifting = account } label: {
                        Text("Lever")
                            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
                            .frame(minHeight: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
                .padding(12)
                .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
                .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            }
        }
    }

    private func line(_ account: SuspendedAccount) -> String {
        let left = max(0, Calendar.current.dateComponents([.day], from: .now, to: account.until).day ?? 0)
        let reason = account.decision.map { Labels.reason($0.reason) } ?? ""
        var parts = [reason, left <= 1 ? String(localized: "sort demain") : String(localized: "encore \(left) j")]
        if account.appealOpen { parts.append(String(localized: "recours ouvert")) }
        return parts.filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private func progress(_ account: SuspendedAccount, days: Int) -> some View {
        let total = Double(days) * 86_400
        let left = max(0, account.until.timeIntervalSinceNow)
        let done = total > 0 ? min(1, max(0, 1 - left / total)) : 0
        return GeometryReader { box in
            ZStack(alignment: .leading) {
                Capsule().fill(DinizPalette.border)
                Capsule().fill(DinizPalette.textSecondary).frame(width: box.size.width * done)
            }
        }
        .frame(height: 4)
        .accessibilityHidden(true)
    }

    private var journal: some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionLabel(text: String(localized: "JOURNAL DES DÉCISIONS"))
            if store.journal.isEmpty {
                Text("Aucune décision pour l'instant.").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
            } else {
                VStack(spacing: 0) {
                    ForEach(store.journal.prefix(40)) { entry in
                        NavigationLink(value: CaseRoute(kind: entry.decision.targetKind, target: entry.decision.target, title: entry.decision.targetLabel)) {
                            HStack(alignment: .firstTextBaseline, spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text("\(entry.decision.automated ? Labels.doneByScreening(entry.decision.action) : Labels.done(entry.decision.action)) · \(Labels.reason(entry.decision.reason))")
                                        .font(DinizFont.interface(DinizFontSize.body))
                                    Text(entry.decision.targetLabel)
                                        .font(DinizFont.interface(DinizFontSize.caption))
                                        .foregroundStyle(DinizPalette.textSecondary)
                                        .lineLimit(1)
                                }
                                Spacer(minLength: 0)
                                Text(who(entry)).font(DinizFont.interface(DinizFontSize.caption)).foregroundStyle(DinizPalette.textSecondary).lineLimit(1)
                            }
                            .padding(.horizontal, 14)
                            .padding(.vertical, 10)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        Rectangle().fill(DinizPalette.border).frame(height: 0.5)
                    }
                }
                .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
                .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
                Text("Une ligne rouvre le dossier ; toute correction devient une nouvelle décision, motivée.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
        }
    }

    private func who(_ entry: JournalEntry) -> String {
        let at = Calendar.current.isDateInToday(entry.decision.createdAt)
            ? entry.decision.createdAt.formatted(.dateTime.hour().minute())
            : entry.decision.createdAt.formatted(.dateTime.day().month(.abbreviated))
        let by: String
        if entry.moderatorHandle.isEmpty {
            by = String(localized: "examen")
        } else if entry.moderatorHandle == store.me?.handle {
            by = String(localized: "toi")
        } else {
            by = "@\(entry.moderatorHandle)"
        }
        return "\(by) · \(at)"
    }
}
