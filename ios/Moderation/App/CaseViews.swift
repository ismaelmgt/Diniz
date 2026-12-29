import SwiftUI
import DinizUIKit

// MARK: - Un dossier complet

/// Tout le dossier d'une cible : elle telle quelle, ses signalements, les décisions passées, et toutes les décisions
/// possibles. On y vient de la pile (« Tout le dossier »), d'un compte cherché ou d'une ligne du journal.
struct CaseView: View {
    @Bindable var store: ModerationStore
    let kind: String
    let target: String
    let title: String
    @Environment(\.dismiss) private var dismiss
    @State private var detail: CaseDetail?
    @State private var unblurred = false
    @State private var deciding: DecisionRequest?

    private var actions: [String] {
        switch kind {
        case "work": ["dismiss", "warn", "blur", "mask", "remove", "restore"]
        case "account": ["dismiss", "warn", "suspend", "restore"]
        case "sound": ["dismiss", "warn", "mask", "remove", "restore"]
        default: ["dismiss", "warn", "suspend"]
        }
    }

    private var blurred: Bool { detail?.decisions.first?.action == "blur" }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                if let detail {
                    TargetView(detail: detail, blurred: blurred && !unblurred, toggleBlur: blurred ? { unblurred.toggle() } : nil)
                    if !detail.reports.isEmpty { reports(detail) }
                    if !detail.decisions.isEmpty { history(detail) }
                    decide(detail)
                } else {
                    ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity).padding(.top, 60)
                }
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.md)
        }
        .background(DinizPalette.background.ignoresSafeArea())
        .navigationTitle(Text(title.isEmpty ? Labels.kind(kind) : title))
        .navigationBarTitleDisplayMode(.inline)
        .toolbar(.visible, for: .navigationBar)
        // Le retour de l'app DINIZ : un chevron seul, sans la bulle de verre du système.
        .navigationBarBackButtonHidden()
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button { dismiss() } label: {
                    Image(systemName: "chevron.backward")
                        .font(.system(size: 20, weight: .semibold))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Retour")
            }
            .dinizPlain()
        }
        .task { await load() }
        .sheet(item: $deciding, onDismiss: { Task { await load() } }) { request in
            DecisionSheet(
                store: store, kind: request.kind, target: request.target, action: request.action,
                actions: request.actions, fallbackReason: request.reason
            )
        }
    }

    private func load() async {
        detail = await store.caseDetail(kind: kind, target: target)
    }

    private func reports(_ detail: CaseDetail) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionLabel(text: String(localized: "LES SIGNALEMENTS"))
            VStack(alignment: .leading, spacing: 8) {
                ForEach(detail.reports) { report in
                    VStack(alignment: .leading, spacing: 2) {
                        Text("\(Labels.reason(report.reason)) · \(Labels.age(report.createdAt))")
                            .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                        if !report.details.isEmpty {
                            Text("« \(report.details) »").font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                        }
                    }
                }
            }
            .padding(14)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
        }
    }

    private func history(_ detail: CaseDetail) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            SectionLabel(text: String(localized: "DÉCISIONS PASSÉES"))
            ForEach(detail.decisions) { decision in
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(Labels.done(decision.action)) · \(decision.automated ? String(localized: "examen automatique") : String(localized: "modérateur")) · \(Labels.age(decision.createdAt))")
                        .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    Text(decision.statement).font(DinizFont.interface(DinizFontSize.body)).foregroundStyle(DinizPalette.textSecondary)
                }
            }
        }
    }

    private func decide(_ detail: CaseDetail) -> some View {
        let reason = detail.reports.first?.reason ?? "other"
        return VStack(alignment: .leading, spacing: 8) {
            SectionLabel(text: String(localized: "DÉCIDER"))
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)], spacing: 8) {
                ForEach(actions, id: \.self) { code in
                    Button { deciding = DecisionRequest(kind: kind, target: target, action: code, actions: [code], reason: reason) } label: {
                        Text(Labels.action(code))
                            .font(DinizFont.interface(DinizFontSize.body))
                            .frame(maxWidth: .infinity, minHeight: 44)
                            .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(DinizPalette.border, lineWidth: 1))
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }
}

/// L'adresse complète d'un média du serveur.
func mediaURL(_ path: String) -> URL? {
    guard !path.isEmpty else { return nil }
    return URL(string: path, relativeTo: ModerationConfiguration.apiBaseURL)?.absoluteURL
}

/// La vignette d'un média du serveur, qui remplit son cadre ; une surface vide s'il n'en a pas.
struct MediaThumb: View {
    let path: String

    var body: some View {
        if let url = mediaURL(path) {
            DinizCachedImage(url: url, fills: true)
        } else {
            DinizPalette.border
        }
    }
}
