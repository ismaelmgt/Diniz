import SwiftUI
import DinizDomain
import DinizUIKit

/// Une décision de modération qui me concerne, lue depuis l'activité. L'auteur lit la règle et la motivation, et peut
/// contester pendant six mois ; celui qui avait signalé lit la suite donnée. Jamais qui a modéré, ni qui a signalé.
struct ModerationNoticeSheet: View {
    @Bindable var viewModel: NotificationsViewModel
    let decisionID: String
    @Environment(\.dismiss) private var dismiss
    @State private var notice: ModerationNotice?
    @State private var failed = false
    @State private var isAppealing = false
    @State private var statement = ""
    @State private var refusal: String?
    @State private var isSending = false
    @FocusState private var isWriting: Bool

    /// Comme le serveur : une phrase au moins.
    private static let minimum = 20

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            if let notice {
                content(notice)
            } else if failed {
                DinizLoadFailure(String(localized: "Impossible de charger cette décision")) { Task { await load() } }
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, minHeight: 120)
            }
        }
        .padding(.horizontal, DinizSpacing.xl)
        .padding(.top, DinizSpacing.xl)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(DinizPalette.background)
        .dinizSwipeDownClosesKeyboard()
        .dinizFittedSheet()
        .task { await load() }
    }

    @ViewBuilder
    private func content(_ notice: ModerationNotice) -> some View {
        Text(title(notice))
            .font(DinizFont.interface(22, weight: .bold))
            .dinizTracking(-0.4)
            .foregroundStyle(DinizPalette.textPrimary)
            .fixedSize(horizontal: false, vertical: true)
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            if !notice.targetLabel.isEmpty {
                line("doc.text", "« \(notice.targetLabel) »")
            }
            line("calendar", notice.createdAt.formatted(date: .long, time: .omitted))
            if notice.isAuthor {
                if notice.isAutomated {
                    line("cpu", String(localized: "Décision de l'examen automatique. Si tu la contestes, une personne la revoit."))
                }
                if !notice.rule.isEmpty {
                    line("book.closed", notice.rule)
                }
            } else {
                line("flag", outcome(notice))
            }
        }
        if notice.isAuthor, !notice.statement.isEmpty {
            Text(notice.statement)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(DinizSpacing.md)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
        }
        if let appeal = notice.appeal {
            appealState(appeal)
        }
        if isAppealing {
            appealForm(notice)
        } else {
            buttons(notice)
        }
    }

    private func line(_ icon: String, _ text: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: DinizSpacing.md) {
            Image(systemName: icon)
                .font(.system(size: 15, weight: .regular))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(width: 22)
                .accessibilityHidden(true)
            Text(text)
                .font(DinizFont.interface(DinizFontSize.body + 1))
                .foregroundStyle(DinizPalette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    // MARK: - Le recours

    @ViewBuilder
    private func appealState(_ appeal: ModerationNotice.Appeal) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.xs) {
            Text(appealTitle(appeal))
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            if !appeal.response.isEmpty {
                Text(appeal.response)
                    .font(DinizFont.interface(DinizFontSize.body + 1))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(DinizSpacing.md)
        .overlay(RoundedRectangle(cornerRadius: DinizRadius.md).strokeBorder(DinizPalette.border, lineWidth: 1))
    }

    private func appealTitle(_ appeal: ModerationNotice.Appeal) -> String {
        switch appeal.outcome {
        case nil:
            String(localized: "Ton recours du \(appeal.createdAt.formatted(date: .abbreviated, time: .omitted)) est en examen.")
        case .upheld?:
            String(localized: "Recours examiné : la décision est maintenue.")
        case .overturned?:
            String(localized: "Recours examiné : la décision est levée.")
        }
    }

    @ViewBuilder
    private func appealForm(_ notice: ModerationNotice) -> some View {
        VStack(alignment: .leading, spacing: DinizSpacing.sm) {
            TextField(
                String(localized: "Pourquoi cette décision te paraît injuste ?"), text: $statement, axis: .vertical
            )
            .font(DinizFont.interface(DinizFontSize.bodyLarge))
            .foregroundStyle(DinizPalette.textPrimary)
            .lineLimit(3...8)
            .focused($isWriting)
            .padding(DinizSpacing.md)
            .background(RoundedRectangle(cornerRadius: DinizRadius.md).fill(DinizPalette.surface))
            Text(refusal ?? String(localized: "Une phrase au moins. Une personne de l'équipe lira ta réponse."))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(refusal == nil ? DinizPalette.textSecondary : DinizPalette.live)
                .fixedSize(horizontal: false, vertical: true)
        }
        VStack(spacing: DinizSpacing.xs) {
            primary(String(localized: "Envoyer le recours"), enabled: canSend) { Task { await send(notice) } }
            secondary(String(localized: "Annuler")) {
                isAppealing = false
                refusal = nil
            }
        }
    }

    private var canSend: Bool {
        !isSending && statement.trimmingCharacters(in: .whitespacesAndNewlines).count >= Self.minimum
    }

    private func send(_ notice: ModerationNotice) async {
        isSending = true
        refusal = await viewModel.appeal(decisionID: notice.id, statement: statement.trimmingCharacters(in: .whitespacesAndNewlines))
        isSending = false
        if refusal == nil {
            isAppealing = false
            statement = ""
            await load()
        }
    }

    // MARK: - Les boutons

    @ViewBuilder
    private func buttons(_ notice: ModerationNotice) -> some View {
        VStack(spacing: DinizSpacing.xs) {
            if notice.canAppeal, let until = notice.appealUntil {
                primary(String(localized: "Contester")) {
                    isAppealing = true
                    isWriting = true
                }
                Text("Tu peux contester jusqu'au \(until.formatted(date: .long, time: .omitted)).")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(maxWidth: .infinity)
                    .padding(.bottom, DinizSpacing.xs)
                secondary(String(localized: "Fermer")) { dismiss() }
            } else {
                primary(String(localized: "Fermer")) { dismiss() }
            }
        }
        .padding(.top, DinizSpacing.sm)
    }

    private func primary(_ title: String, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Capsule().fill(DinizPalette.textPrimary))
                .opacity(enabled ? 1 : 0.4)
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    private func secondary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }

    // MARK: - Les mots

    private func load() async {
        failed = false
        if let found = await viewModel.moderationNotice(id: decisionID) {
            notice = found
        } else if notice == nil {
            failed = true
        }
    }

    private func title(_ n: ModerationNotice) -> String {
        guard n.isAuthor else { return String(localized: "Ton signalement a été examiné") }
        switch (n.action, n.target) {
        case (.remove, .sound): return String(localized: "Ton son a été retiré")
        case (.mask, .sound): return String(localized: "Ton son est coupé le temps de l'examen")
        case (.remove, _): return String(localized: "Ton œuvre a été retirée")
        case (.mask, _): return String(localized: "Ton œuvre est masquée le temps de l'examen")
        case (.blur, _): return String(localized: "Ton œuvre est floutée derrière un avertissement")
        case (.warn, _): return String(localized: "Un avertissement de l'équipe")
        case (.suspend, _):
            if let days = n.days { return String(localized: "Ton compte est suspendu \(days) jours") }
            return String(localized: "Ton compte est suspendu")
        case (.restore, .account), (.restore, .message): return String(localized: "Ta suspension est levée")
        case (.restore, _): return String(localized: "Ton œuvre est rendue")
        case (.dismiss, _): return String(localized: "Rien n'a été retiré")
        }
    }

    /// Ce que lit celui qui avait signalé : la suite donnée, sans la motivation.
    private func outcome(_ n: ModerationNotice) -> String {
        switch n.action {
        case .remove: String(localized: "Ce que tu as signalé a été retiré.")
        case .mask: String(localized: "Ce que tu as signalé est masqué le temps de l'examen.")
        case .blur: String(localized: "Ce que tu as signalé est désormais flouté derrière un avertissement.")
        case .warn: String(localized: "Son auteur a reçu un avertissement.")
        case .suspend: String(localized: "Le compte en cause a été suspendu.")
        case .restore: String(localized: "Après examen, ce que tu as signalé a été rendu.")
        case .dismiss: String(localized: "Après examen, rien n'a été retiré : cela respecte les règles de Diniz.")
        }
    }
}
