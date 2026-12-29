import DinizDomain
import SwiftUI

/// « Remix de @artiste · Titre » : le crédit d'un remix, sur l'œuvre comme dans le montage. Il ne s'enlève pas.
public struct RemixCreditText: View {
    let origin: RemixOrigin
    let size: CGFloat

    public init(origin: RemixOrigin, size: CGFloat = DinizFontSize.body) {
        self.origin = origin
        self.size = size
    }

    public var body: some View {
        (Text("Remix de ")
            + Text(verbatim: "@\(origin.handle)").fontWeight(.semibold)
            + Text(verbatim: origin.title.isEmpty ? "" : " · ")
            + Text(verbatim: origin.title).font(DinizFont.oeuvre(size + 2)))
            .font(DinizFont.interface(size))
            .lineLimit(1)
    }
}

/// Sur une œuvre remixée, sous son texte : le crédit dans une pastille ; un toucher ouvre le profil de l'artiste d'origine.
struct RemixCreditPill: View {
    let origin: RemixOrigin
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            HStack(spacing: DinizSpacing.sm) {
                Image(systemName: "arrow.triangle.2.circlepath")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(DinizPalette.auraTextOnMedia)
                RemixCreditText(origin: origin)
                Image(systemName: "chevron.right")
                    .font(.system(size: 11, weight: .bold))
            }
            .foregroundStyle(.white)
            .padding(.horizontal, DinizSpacing.md)
            .frame(minHeight: 36)
            .background(Capsule().fill(.black.opacity(0.55)))
            .overlay(Capsule().strokeBorder(DinizPalette.auraTextOnMedia.opacity(0.45), lineWidth: 1))
            .contentShape(Capsule())
        }
        .buttonStyle(.plain)
        .accessibilityHint("Ouvre le profil de l'artiste d'origine")
    }
}

/// En haut du montage d'un remix : à qui est l'original, et que son nom restera sur la publication.
struct RemixMontageBanner: View {
    let origin: RemixOrigin

    var body: some View {
        HStack(alignment: .top, spacing: DinizSpacing.sm) {
            Image(systemName: "arrow.triangle.2.circlepath")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(DinizPalette.auraTextOnMedia)
            (Text("Remix de ")
                + Text(verbatim: "@\(origin.handle)").fontWeight(.semibold)
                + Text(verbatim: origin.title.isEmpty ? "" : " · ")
                + Text(verbatim: origin.title).font(DinizFont.oeuvre(DinizFontSize.body))
                + Text(". Son nom reste sur ta publication."))
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(.white)
                .fixedSize(horizontal: false, vertical: true)
            Spacer(minLength: 0)
        }
        .padding(.horizontal, DinizSpacing.md)
        .padding(.vertical, DinizSpacing.sm)
        .background(RoundedRectangle(cornerRadius: 12).fill(DinizPalette.aura.opacity(0.16)))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(DinizPalette.auraTextOnMedia.opacity(0.35), lineWidth: 1))
        .padding(.horizontal, DinizSpacing.lg)
        .accessibilityElement(children: .combine)
    }
}
