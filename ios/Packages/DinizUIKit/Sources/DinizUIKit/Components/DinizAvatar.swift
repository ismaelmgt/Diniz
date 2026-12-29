import SwiftUI

/// Photo de profil ronde ; sans photo, les initiales du nom sur un rond plein.
public struct DinizAvatar: View {
    private let url: URL?
    private let name: String
    private let size: CGFloat
    /// Sur une œuvre (fond sombre) : rond translucide et initiales blanches.
    private let onMedia: Bool

    public init(url: URL?, name: String, size: CGFloat, onMedia: Bool = false) {
        self.url = url
        self.name = name
        self.size = size
        self.onMedia = onMedia
    }

    public var body: some View {
        ZStack {
            Circle().fill(onMedia ? Color.white.opacity(0.18) : DinizPalette.textPrimary)
            Text(initials)
                .font(DinizFont.interface(max(size * 0.36, 11), weight: .semibold))
                .foregroundStyle(onMedia ? Color.white : DinizPalette.onPrimary)
            if let url {
                DinizCachedImage(url: url, fills: true)
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .accessibilityHidden(true)
    }

    private var initials: String {
        let letters = name.split(separator: " ").prefix(2).compactMap(\.first)
        return letters.isEmpty ? "·" : String(letters).uppercased()
    }
}

/// Les liens d'un profil ; un toucher demande d'abord « Tu quittes DINIZ ».
public struct DinizProfileLinks: View {
    private let links: [String]
    @State private var leaving: String?
    @Environment(\.openURL) private var openURL

    public init(links: [String]) {
        self.links = links
    }

    public var body: some View {
        if !links.isEmpty {
            HStack(spacing: DinizSpacing.lg) {
                ForEach(links, id: \.self) { link in
                    Button { leaving = link } label: {
                        Label(Self.shown(link), systemImage: "link")
                            .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                            .foregroundStyle(DinizPalette.textPrimary)
                            .lineLimit(1)
                            .labelStyle(LinkLabelStyle())
                    }
                    .buttonStyle(.plain)
                }
            }
            .sheet(isPresented: Binding(get: { leaving != nil }, set: { if !$0 { leaving = nil } })) {
                Group {
                    DinizConfirmSheet(
                        title: String(localized: "Tu quittes Diniz"),
                        lines: [("arrow.up.right.square", leaving.map(Self.shown) ?? "")],
                        action: String(localized: "Ouvrir")
                    ) {
                        if let leaving, let url = URL(string: leaving) { openURL(url) }
                        leaving = nil
                    }
                }
                .dinizLayer(.transient)
            }
        }
    }

    /// « nora.photo » plutôt que « https://nora.photo/ ».
    public static func shown(_ link: String) -> String {
        var value = link
        for prefix in ["https://", "http://", "www."] where value.hasPrefix(prefix) { value.removeFirst(prefix.count) }
        while value.hasSuffix("/") { value.removeLast() }
        return value
    }
}

private struct LinkLabelStyle: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 5) {
            configuration.icon.foregroundStyle(DinizPalette.textMuted).font(.system(size: 13, weight: .medium))
            configuration.title
        }
    }
}
