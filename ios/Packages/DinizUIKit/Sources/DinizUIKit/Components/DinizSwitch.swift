import SwiftUI

/// Bascule entre deux à quatre faces (Public · Pro, Salons · Projets, Projet · Équipe · Discussion).
/// Toute la surface de chaque option réagit au toucher, cadre compris, sur 44 pt de haut.
public struct DinizSwitch<Option: Hashable>: View {
    private let options: [Option]
    @Binding private var selection: Option
    private let label: (Option) -> String
    private let badge: (Option) -> Int
    @Namespace private var thumb

    /// - Parameter badge: nombre affiché à côté d'une option (non-lus) ; 0 : rien.
    public init(
        _ options: [Option], selection: Binding<Option>, label: @escaping (Option) -> String,
        badge: @escaping (Option) -> Int = { _ in 0 }
    ) {
        self.options = options
        _selection = selection
        self.label = label
        self.badge = badge
    }

    public var body: some View {
        HStack(spacing: 0) {
            ForEach(options, id: \.self) { option in
                let isOn = option == selection
                Button {
                    withAnimation(.snappy(duration: 0.25)) { selection = option }
                } label: {
                    HStack(spacing: 6) {
                        Text(label(option))
                            .font(DinizFont.interface(DinizFontSize.body, weight: isOn ? .semibold : .regular))
                        if badge(option) > 0 {
                            Text("\(badge(option))")
                                .font(DinizFont.interface(DinizFontSize.label, weight: .bold))
                                .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.onPrimary)
                                .frame(minWidth: 18, minHeight: 18)
                                .background(Capsule().fill(isOn ? DinizPalette.onPrimary : DinizPalette.textPrimary))
                        }
                    }
                    .foregroundStyle(isOn ? DinizPalette.onPrimary : DinizPalette.textSecondary)
                    .frame(maxWidth: .infinity, minHeight: 38)
                    .background {
                        if isOn {
                            RoundedRectangle(cornerRadius: 9).fill(DinizPalette.textPrimary)
                                .matchedGeometryEffect(id: "thumb", in: thumb)
                        }
                    }
                    .padding(3)
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.surface))
    }
}
