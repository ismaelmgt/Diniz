import SwiftUI
import DinizDomain
import DinizUIKit

/// Signaler un compte depuis un autre écran que son profil (le « ••• » d'une story) : la même feuille.
public struct AccountReportSheet: View {
    let handle: String
    let name: String
    let reporter: Reporter

    public init(handle: String, name: String, reporter: Reporter) {
        self.handle = handle
        self.name = name
        self.reporter = reporter
    }

    public var body: some View {
        ReportSheet(kind: .account, target: handle, subject: String(localized: "Compte de \(name) (@\(handle))"), reporter: reporter)
    }
}

/// Signaler une œuvre, un compte ou un problème : un motif, quelques mots si besoin, envoyer.
struct ReportSheet: View {
    let kind: ReportKind
    let target: String
    /// Ce qui est signalé, en clair (« cette œuvre », « @lina »).
    let subject: String
    let reporter: Reporter
    @Environment(\.dismiss) private var dismiss
    @State private var reason: ReportReason?
    @State private var details = ""
    @State private var isSending = false
    @State private var isSent = false
    @State private var message: String?

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    if isSent { sent } else { form }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.xxl)
            }
            .background(DinizPalette.background)
            .navigationTitle(kind == .problem ? String(localized: "Signaler un problème") : String(localized: "Signaler"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { DinizCloseButton { dismiss() } }
                    .dinizPlain()
            }
        }
        .tint(DinizPalette.textPrimary)
    }

    private var form: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(subject)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .padding(.top, DinizSpacing.md)
            SettingsHeader(title: String(localized: "POURQUOI"))
            ForEach(kind.reasons, id: \.self) { option in
                Button { reason = option } label: {
                    HStack {
                        Text(option.label)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Spacer()
                        if reason == option { Image(systemName: "checkmark").foregroundStyle(DinizPalette.textPrimary) }
                    }
                    .padding(.vertical, DinizSpacing.md)
                    .contentShape(Rectangle())
                    .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(reason == option ? .isSelected : [])
            }
            SettingsHeader(title: kind == .problem ? String(localized: "CE QUI SE PASSE") : String(localized: "PRÉCISIONS (FACULTATIF)"))
            TextField("Quelques mots", text: $details, axis: .vertical)
                .lineLimit(3...6)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(DinizSpacing.md)
                .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
                .onChange(of: details) { _, text in if text.count > 1000 { details = String(text.prefix(1000)) } }
            if let message {
                Text(message)
                    .font(DinizFont.interface(DinizFontSize.body))
                    .foregroundStyle(DinizPalette.auraText)
                    .padding(.top, DinizSpacing.md)
            }
            Button { Task { await send() } } label: {
                Group {
                    if isSending { ProgressView().tint(DinizPalette.onPrimary) } else { Text("Envoyer") }
                }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .background(Capsule().fill(DinizPalette.textPrimary))
            }
            .buttonStyle(.plain)
            .disabled(!canSend || isSending)
            .opacity(canSend ? 1 : 0.4)
            .padding(.top, DinizSpacing.xl)
            Text("Ton signalement reste privé : la personne signalée ne sait pas qu'il vient de toi.")
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textMuted)
                .padding(.top, DinizSpacing.md)
        }
        .multilineTextAlignment(.leading)
    }

    private var sent: some View {
        VStack(spacing: DinizSpacing.md) {
            Image(systemName: "checkmark.circle")
                .font(.system(size: 40))
                .foregroundStyle(DinizPalette.textPrimary)
            Text("Merci, c'est reçu")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text("Tu le retrouves dans Paramètres → Aide et signalement.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
            Button("Fermer") { dismiss() }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(.top, DinizSpacing.md)
        }
        .frame(maxWidth: .infinity)
        .padding(.top, DinizSpacing.xxl)
    }

    private var canSend: Bool {
        reason != nil && (kind != .problem || !details.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    private func send() async {
        guard let reason else { return }
        isSending = true
        defer { isSending = false }
        message = await reporter.send(kind: kind, target: target, reason: reason, details: details)
        if message == nil { isSent = true }
    }
}
