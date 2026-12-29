import SwiftUI

/// Onglets soulignés, discrets : rien de rempli, un trait sous l'onglet affiché
/// (Public · Pro, Mes projets · Découvrir · Talents). Toute la hauteur de chaque onglet réagit au toucher.
/// Un dernier onglet peut n'être qu'une icône, tout à droite (mes enregistrements sur mon profil).
public struct DinizTabs<Option: Hashable>: View {
    /// Onglet réduit à son icône, calé à droite ; `label` est lu par les lecteurs d'écran.
    public struct IconTab {
        let option: Option
        let systemImage: String
        let label: String

        public init(_ option: Option, systemImage: String, label: String) {
            self.option = option
            self.systemImage = systemImage
            self.label = label
        }
    }

    private let options: [Option]
    @Binding private var selection: Option
    private let label: (Option) -> String
    private let inset: CGFloat
    private let iconTab: IconTab?
    @Namespace private var underline

    /// - Parameters:
    ///   - inset: marge à gauche et à droite quand les onglets vont d'un bord à l'autre de l'écran.
    ///   - iconTab: onglet en icône seule, tout à droite ; `nil` : aucun.
    public init(
        _ options: [Option], selection: Binding<Option>, inset: CGFloat = 0, iconTab: IconTab? = nil,
        label: @escaping (Option) -> String
    ) {
        self.options = options
        _selection = selection
        self.inset = inset
        self.iconTab = iconTab
        self.label = label
    }

    public var body: some View {
        HStack(spacing: DinizSpacing.xl) {
            ForEach(options, id: \.self) { option in
                let isOn = option == selection
                Button {
                    withAnimation(.snappy(duration: 0.22)) { selection = option }
                } label: {
                    Text(label(option))
                        .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isOn ? .semibold : .regular))
                        .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted)
                        // Un onglet tient sur une ligne, même dans une langue aux mots longs (« Erwähnungen ») : il
                        // rétrécit un peu plutôt que de se couper.
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                        .padding(.vertical, 11)
                        .overlay(alignment: .bottom) {
                            if isOn {
                                Rectangle().fill(DinizPalette.textPrimary).frame(height: 2)
                                    .matchedGeometryEffect(id: "trait", in: underline)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
            Spacer(minLength: 0)
            if let iconTab {
                let isOn = iconTab.option == selection
                Button {
                    withAnimation(.snappy(duration: 0.22)) { selection = iconTab.option }
                } label: {
                    Image(systemName: isOn ? iconTab.systemImage + ".fill" : iconTab.systemImage)
                        .font(.system(size: 17, weight: .regular))
                        .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted)
                        .frame(minWidth: 28)
                        .padding(.vertical, 11)
                        .overlay(alignment: .bottom) {
                            if isOn {
                                Rectangle().fill(DinizPalette.textPrimary).frame(height: 2)
                                    .matchedGeometryEffect(id: "trait", in: underline)
                            }
                        }
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(iconTab.label)
                .accessibilityAddTraits(isOn ? .isSelected : [])
            }
        }
        .padding(.horizontal, inset)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }
}
