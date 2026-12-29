import SwiftUI
import DinizUIKit

// MARK: - Santé et quotas

/// L'état des services dont DINIZ dépend, et ce qu'il en consomme face aux limites.
struct HealthView: View {
    @Bindable var store: ModerationStore

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: DinizSpacing.md) {
                VStack(alignment: .leading, spacing: 2) {
                    SectionLabel(text: String(localized: "DINIZ · MONITEUR"))
                    ScreenTitle(text: String(localized: "Santé et quotas"))
                }
                ForEach(store.health?.services ?? []) { service in card(service) }
                if let checked = store.health?.checkedAt {
                    Text("Vérifié à \(checked.formatted(.dateTime.hour().minute()))")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                Text("Dès 80 % d'une limite, un bandeau s'affiche en haut de la pile. Les alertes par e-mail viendront avec un service d'envoi ; les notifications demandent le programme Apple payant.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            .foregroundStyle(DinizPalette.textPrimary)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.md)
            .padding(.bottom, 96)
        }
        .refreshable { await store.refresh() }
    }

    private func card(_ service: ServiceHealth) -> some View {
        let alarming = service.state == "warn" || service.state == "down"
        return VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 10) {
                Circle().fill(alarming ? Warn.color : service.state == "off" ? DinizPalette.textMuted : DinizPalette.textPrimary).frame(width: 8, height: 8)
                Text(Labels.service(service.key)).font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                Spacer()
                Text(service.key == "pending" ? "\(service.count)" : Labels.state(service.state))
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                    .foregroundStyle(alarming ? Warn.color : DinizPalette.textSecondary)
            }
            ForEach(service.meters, id: \.key) { meter in
                VStack(alignment: .leading, spacing: 4) {
                    HStack {
                        Text(Labels.meter(meter.key))
                        Spacer()
                        Text(meter.key == "disk" ? "\(meter.used) %" : "\(meter.used.formatted()) / \(meter.limit.formatted())")
                    }
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    GeometryReader { box in
                        ZStack(alignment: .leading) {
                            Capsule().fill(DinizPalette.border)
                            Capsule().fill(meter.ratio >= 0.8 ? Warn.color : DinizPalette.textPrimary).frame(width: box.size.width * min(meter.ratio, 1))
                        }
                    }
                    .frame(height: 4)
                }
                .accessibilityElement(children: .combine)
            }
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
        .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(alarming ? Warn.border : DinizPalette.border, lineWidth: 1))
    }
}
