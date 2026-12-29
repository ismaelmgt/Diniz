import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Le thème d'une conversation : tout son fond, mes bulles et celles des autres ; « » : celui de DINIZ (les couleurs
/// de l'app, en clair comme en sombre). Un thème coloré impose son mode (sombre sur un fond profond, clair sur le sable),
/// pour que textes, barre du haut et champ d'écriture restent lisibles dessus.
struct ChatTheme {
    let key: String

    static let all = ["", "aube", "nuit", "sable", "ocean"]

    var name: String {
        switch key {
        case "aube": String(localized: "Aube")
        case "nuit": String(localized: "Nuit")
        case "sable": String(localized: "Sable")
        case "ocean": String(localized: "Océan")
        default: String(localized: "Diniz")
        }
    }

    /// Le fond de toute la conversation ; `nil` : celui de l'app.
    var background: AnyShapeStyle? {
        switch key {
        case "aube": Self.gradient(0x24184F, 0x4A2A78, 0x7A3B78)
        case "nuit": Self.gradient(0x0B1026, 0x1A2350)
        case "sable": Self.gradient(0xF6EBDD, 0xEAD6BC)
        case "ocean": Self.gradient(0x062A33, 0x0E4C5A)
        default: nil
        }
    }

    /// Le mode qu'impose le fond ; `nil` : celui du téléphone.
    var scheme: ColorScheme? {
        switch key {
        case "aube", "nuit", "ocean": .dark
        case "sable": .light
        default: nil
        }
    }

    var mine: AnyShapeStyle {
        switch key {
        case "aube": Self.gradient(0x7B4FD0, 0xC2569B)
        case "nuit": AnyShapeStyle(Self.color(0x3F5BD6))
        case "sable": AnyShapeStyle(Self.color(0x9C6B3F))
        case "ocean": AnyShapeStyle(Self.color(0x157F95))
        default: AnyShapeStyle(DinizPalette.textPrimary)
        }
    }

    var onMine: Color {
        switch key {
        case "aube", "nuit", "ocean", "sable": .white
        default: DinizPalette.onPrimary
        }
    }

    /// Les bulles des autres : un voile sur le fond du thème, ou la surface de l'app.
    var theirs: AnyShapeStyle {
        switch key {
        case "aube", "nuit", "ocean": AnyShapeStyle(Color.white.opacity(0.14))
        case "sable": AnyShapeStyle(Color.white.opacity(0.78))
        default: AnyShapeStyle(DinizPalette.surfaceRaised)
        }
    }

    private static func color(_ hex: UInt32) -> Color {
        Color(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }

    private static func gradient(_ hexes: UInt32...) -> AnyShapeStyle {
        AnyShapeStyle(LinearGradient(colors: hexes.map(color), startPoint: .topLeading, endPoint: .bottomTrailing))
    }
}

/// Un message dans la conversation : sa bulle (texte, photos, vocal, œuvre), la citation, les réactions.
struct MessageRow: View {
    let message: ChatMessage
    let theme: ChatTheme
    /// En groupe (ou en équipe) : les autres ont leur photo à gauche de leurs bulles.
    let inGroup: Bool
    /// Un groupe animé : la photo en haut, « nom · heure » au-dessus de chaque message, la bulle aux coins égaux.
    var isAnimated = false
    /// En groupe : le nom et la photo de l'auteur au début de sa suite de messages.
    let showsAuthor: Bool
    /// En groupe : l'aura reçue par le message, sous sa bulle.
    var showsAura = false
    let onLongPress: () -> Void
    let onOpenMedia: (ChatMedia) -> Void
    let onOpenWork: (ChatWork) -> Void

    var body: some View {
        if message.kind == .system {
            Text(message.text)
                .font(DinizFont.interface(DinizFontSize.caption))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
                .frame(maxWidth: .infinity)
                .padding(.vertical, DinizSpacing.sm)
        } else {
            HStack(alignment: isAnimated ? .top : .bottom, spacing: isAnimated ? 10 : DinizSpacing.sm) {
                if message.isMine { Spacer(minLength: 60) }
                if !message.isMine, showsAuthor, let author = message.author {
                    DinizAvatar(url: author.avatarURL, name: author.displayName, size: avatarSize)
                } else if !message.isMine && showsAuthorSpace {
                    Color.clear.frame(width: avatarSize, height: 1)
                }
                VStack(alignment: message.isMine ? .trailing : .leading, spacing: 4) {
                    if !message.isMine, showsAuthor, let author = message.author {
                        if isAnimated {
                            Text(verbatim: "\(author.displayName) · \(message.createdAt.formatted(date: .omitted, time: .shortened))")
                                .font(DinizFont.interface(DinizFontSize.caption))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .lineLimit(1)
                        } else {
                            Text(author.displayName)
                                .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                                .foregroundStyle(DinizPalette.textSecondary)
                                .padding(.leading, 4)
                        }
                    }
                    if message.forwarded {
                        Label(String(localized: "Transféré"), systemImage: "arrowshape.turn.up.right")
                            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                    // L'appui long passe à côté des gestes de la bulle (lecture d'un vocal, photo, œuvre) et du défilement,
                    // au lieu d'attendre qu'ils renoncent : il marche sur tous les messages.
                    content
                        .contentShape(Rectangle())
                        .simultaneousGesture(
                            LongPressGesture(minimumDuration: 0.35).onEnded { _ in
                                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                                onLongPress()
                            }
                        )
                    if !message.reactions.isEmpty { reactions }
                    if showsAura, message.aura.total != 0 || message.aura.mine != 0 { MessageAuraLine(aura: message.aura) }
                }
                if !message.isMine { Spacer(minLength: 60) }
            }
            .accessibilityElement(children: .combine)
            .accessibilityAction(named: Text("Actions sur le message")) { onLongPress() }
        }
    }

    /// En groupe, la place de la photo reste vide sous la première bulle d'une suite.
    private var showsAuthorSpace: Bool { inGroup && message.author != nil && !showsAuthor && message.kind != .system }

    private var avatarSize: CGFloat { isAnimated ? 30 : 28 }

    @ViewBuilder
    private var content: some View {
        switch message.kind {
        case .media:
            VStack(alignment: message.isMine ? .trailing : .leading, spacing: 4) {
                ChatMediaGrid(media: message.media, onOpen: onOpenMedia)
                if !message.text.isEmpty || message.replyTo != nil { textBubble }
            }
        case .voice:
            VoiceBubble(message: message, theme: theme)
        case .work:
            VStack(alignment: message.isMine ? .trailing : .leading, spacing: 4) {
                if let work = message.work { WorkCardBubble(work: work) { onOpenWork(work) } }
                if !message.text.isEmpty { textBubble }
            }
        default:
            textBubble
        }
    }

    private var textBubble: some View {
        VStack(alignment: .leading, spacing: 6) {
            if let reply = message.replyTo { quote(reply) }
            if !message.text.isEmpty {
                Text(message.text)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .lineSpacing(2)
                    // Les lignes partent du côté où le message commence ; la bulle, elle, garde sa place.
                    .multilineTextAlignment(DinizLanguage.readingAlignment(of: message.text))
                    .padding(.horizontal, message.replyTo == nil ? 0 : 8)
            }
        }
        .foregroundStyle(message.isMine ? theme.onMine : DinizPalette.textPrimary)
        .padding(.horizontal, message.replyTo == nil ? 14 : 6)
        .padding(.top, message.replyTo == nil ? 10 : 6)
        .padding(.bottom, 10)
        .background(bubbleShape.fill(message.isMine ? theme.mine : theme.theirs))
        .frame(maxWidth: 290, alignment: message.isMine ? .trailing : .leading)
    }

    private func quote(_ reply: ChatReply) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(reply.authorName)
                .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
            Text(reply.preview)
                .font(DinizFont.interface(DinizFontSize.body))
                .lineLimit(2)
                .opacity(0.8)
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 7)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 14).fill((message.isMine ? theme.onMine : DinizPalette.textPrimary).opacity(0.1)))
    }

    private var bubbleShape: UnevenRoundedRectangle {
        // Dans un groupe animé, les bulles des autres ont les quatre coins égaux : on y lit, on n'y converse pas.
        if isAnimated, !message.isMine {
            return UnevenRoundedRectangle(topLeadingRadius: 16, bottomLeadingRadius: 16, bottomTrailingRadius: 16, topTrailingRadius: 16)
        }
        return message.isMine
            ? UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: 20, bottomTrailingRadius: 6, topTrailingRadius: 20)
            : UnevenRoundedRectangle(topLeadingRadius: 20, bottomLeadingRadius: 6, bottomTrailingRadius: 20, topTrailingRadius: 20)
    }

    private var reactions: some View {
        HStack(spacing: 4) {
            ForEach(message.reactions) { reaction in
                Text(reaction.count > 1 ? "\(reaction.emoji) \(reaction.count)" : reaction.emoji)
                    .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
            }
        }
        .padding(.horizontal, 8)
        .frame(height: 24)
        .background(Capsule().fill(DinizPalette.surfaceRaised))
        .overlay(Capsule().strokeBorder(DinizPalette.background, lineWidth: 2))
        .offset(y: -10)
        .padding(.bottom, -10)
        .accessibilityLabel(String(localized: "Réactions : \(message.reactions.map(\.emoji).joined(separator: " "))"))
    }
}

/// Les photos et vidéos d'un message : une seule en grand, plusieurs en grille ; floutées jusqu'au toucher.
struct ChatMediaGrid: View {
    let media: [ChatMedia]
    let onOpen: (ChatMedia) -> Void

    var body: some View {
        let columns = media.count == 1 ? 1 : 2
        let width: CGFloat = media.count == 1 ? 220 : 128
        let height: CGFloat = media.count == 1 ? 260 : 150
        LazyVGrid(columns: Array(repeating: GridItem(.fixed(width), spacing: 4), count: columns), spacing: 4) {
            ForEach(media) { item in
                Button { onOpen(item) } label: {
                    ChatMediaThumb(media: item)
                        .frame(width: width, height: height)
                        .clipShape(RoundedRectangle(cornerRadius: 18))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(item.kind == .video ? String(localized: "Vidéo") : String(localized: "Photo"))
            }
        }
        .fixedSize()
    }
}

/// L'aperçu d'une photo ou d'une vidéo, flouté s'il le faut.
struct ChatMediaThumb: View {
    let media: ChatMedia

    var body: some View {
        ZStack {
            DinizPalette.surfaceRaised
            if media.kind == .video {
                if let poster = media.posterURL {
                    Color.clear.overlay { DinizCachedImage(url: poster, fills: true) }
                } else if let url = media.thumbnailURL {
                    VideoThumbnail(url: url)
                }
            } else if let url = media.thumbnailURL {
                Color.clear.overlay { DinizCachedImage(url: url, fills: true) }
            } else {
                Image(systemName: "photo").foregroundStyle(DinizPalette.textMuted)
            }
            if media.blurred {
                Rectangle().fill(.ultraThinMaterial)
                VStack(spacing: 6) {
                    Image(systemName: "eye.slash")
                    Text("Toucher pour voir")
                        .font(DinizFont.interface(DinizFontSize.caption, weight: .semibold))
                }
                .foregroundStyle(DinizPalette.textPrimary)
            }
        }
        .clipped()
    }
}

/// Une œuvre partagée : sa couverture, son titre, son auteur, « Voir l'œuvre ».
struct WorkCardBubble: View {
    let work: ChatWork
    let onOpen: () -> Void

    var body: some View {
        Button(action: onOpen) {
            VStack(spacing: 0) {
                ZStack(alignment: .bottomLeading) {
                    DinizPalette.surfaceRaised
                    if let cover = work.coverURL {
                        Color.clear.overlay { DinizCachedImage(url: cover, fills: true) }
                    }
                    LinearGradient(colors: [.clear, .black.opacity(0.78)], startPoint: .center, endPoint: .bottom)
                    VStack(alignment: .leading, spacing: 3) {
                        Text(work.available ? work.title : String(localized: "Œuvre indisponible"))
                            .font(DinizFont.oeuvre(26))
                            .lineLimit(2)
                        if work.available { Text(details).font(DinizFont.interface(DinizFontSize.caption)).opacity(0.82) }
                    }
                    .foregroundStyle(.white)
                    .padding(14)
                }
                .frame(width: 236, height: 262)
                .clipped()
                if work.available {
                    HStack {
                        Text("Voir l'œuvre").font(DinizFont.interface(DinizFontSize.body + 1, weight: .semibold))
                        Spacer()
                        Image(systemName: "chevron.right").font(.system(size: 13, weight: .semibold))
                    }
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.horizontal, 14)
                    .frame(height: 42)
                }
            }
            .frame(width: 236)
            .background(DinizPalette.surface)
            .clipShape(RoundedRectangle(cornerRadius: 18))
            .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(DinizPalette.border, lineWidth: 0.5))
        }
        .buttonStyle(.plain)
        .disabled(!work.available)
    }

    /// « Nadia · Cinéma · 6 min ».
    private var details: String {
        var parts = [work.creator.displayName]
        if let domain = work.domain { parts.append(domain.label) }
        if work.duration >= 1 {
            parts.append(Duration.seconds(work.duration).formatted(.units(allowed: [.minutes, .seconds], width: .abbreviated, maximumUnitCount: 1)))
        }
        return parts.joined(separator: " · ")
    }
}
