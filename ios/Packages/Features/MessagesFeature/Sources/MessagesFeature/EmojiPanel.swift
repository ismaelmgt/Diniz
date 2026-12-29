import SwiftUI
import UIKit
import DinizUIKit

/// La liste des émojis d'Unicode (tools/gen_emojis.py), lue une fois, réduite à ce que ce système sait dessiner.
enum EmojiCatalog {
    struct Emoji: Decodable, Hashable {
        let e: String
        let v: Double
        /// Les cinq teintes de peau, de la plus claire à la plus foncée.
        let t: [String]?
        let tv: Double?
    }

    struct Group: Decodable, Identifiable {
        let id: String
        let emojis: [Emoji]
    }

    private struct File: Decodable {
        let groups: [Group]
    }

    static let groups: [Group] = load()

    private static func load() -> [Group] {
        guard let url = Bundle.module.url(forResource: "emojis", withExtension: "json"),
              let data = try? Data(contentsOf: url),
              let file = try? JSONDecoder().decode(File.self, from: data) else { return [] }
        let limit = supportedVersion
        return file.groups.map { group in
            Group(id: group.id, emojis: group.emojis.filter { $0.v <= limit })
        }
    }

    /// La dernière version d'Unicode qu'iOS dessine (sinon, des carrés vides).
    static var supportedVersion: Double {
        if #available(iOS 26.4, *) { return 17.0 }
        if #available(iOS 18.4, *) { return 16.0 }
        if #available(iOS 17.4, *) { return 15.1 }
        return 15.0
    }

    /// L'émoji dans la teinte choisie (0 à 4), s'il en a ; sinon tel quel.
    static func shown(_ emoji: Emoji, tone: Int) -> String {
        guard (0..<5).contains(tone), let tones = emoji.t, (emoji.tv ?? 99) <= supportedVersion else { return emoji.e }
        return tones[tone]
    }
}

/// Tous les émojis, sans clavier : les récents, puis les catégories d'Unicode ; une teinte de peau choisie une fois
/// s'applique partout. Rien ne s'y écrit : une réaction ne peut être qu'un émoji.
struct EmojiPanel: View {
    let onPick: (String) -> Void
    /// Teinte de peau : -1 le jaune des émojis, 0 à 4 de la plus claire à la plus foncée (préférence de cet appareil).
    @AppStorage("diniz.reactions.tone") private var tone = -1
    /// Les derniers émojis choisis ici, du plus récent au plus ancien (sur cet appareil).
    @AppStorage("diniz.reactions.recent") private var recentRaw = ""
    /// La catégorie en haut de la grille : la barre la montre, et la touchée y saute.
    @State private var position: String?

    private static let hands = ["👋", "👋🏻", "👋🏼", "👋🏽", "👋🏾", "👋🏿"]
    private let columns = Array(repeating: GridItem(.flexible(), spacing: 0), count: 8)

    private var recents: [String] { recentRaw.split(separator: "\n").map(String.init) }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.md) {
            HStack {
                Text("Toutes les réactions")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge + 1, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                Spacer()
                tonePicker
            }
            categoryBar
            ScrollView {
                // Une rangée par catégorie (les récents d'abord) : la barre du haut y saute par son identifiant.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(sections, id: \.id) { section in
                        VStack(alignment: .leading, spacing: 0) {
                            header(section.title)
                            LazyVGrid(columns: columns, spacing: 2) {
                                ForEach(section.emojis, id: \.self) { cell($0) }
                            }
                        }
                        .id(section.id)
                    }
                }
                .scrollTargetLayout()
            }
            .scrollPosition(id: $position, anchor: .top)
            .scrollIndicators(.hidden)
        }
        .frame(height: 460)
    }

    private var tonePicker: some View {
        HStack(spacing: 2) {
            ForEach(Array(Self.hands.enumerated()), id: \.offset) { index, hand in
                let value = index - 1
                Button { tone = value } label: {
                    Text(hand)
                        .font(.system(size: 20))
                        .frame(width: 30, height: 30)
                        .background(Circle().fill(tone == value ? DinizPalette.surfaceRaised : .clear))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Self.toneName(value))
                .accessibilityAddTraits(tone == value ? .isSelected : [])
            }
        }
    }

    private var categoryBar: some View {
        HStack(spacing: 0) {
            ForEach(categories, id: \.self) { id in
                let isOn = (position ?? categories.first) == id
                Button {
                    withAnimation(.snappy(duration: 0.25)) { position = id }
                } label: {
                    Image(systemName: Self.icon(id))
                        .font(.system(size: 16, weight: .regular))
                        .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textMuted)
                        .frame(maxWidth: .infinity, minHeight: 36)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(id == "recent" ? String(localized: "Récents") : Self.title(id))
            }
        }
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }

    private var categories: [String] { sections.map(\.id) }

    /// Les récents, puis chaque catégorie, dans la teinte choisie.
    private var sections: [(id: String, title: String, emojis: [String])] {
        let groups = EmojiCatalog.groups.map { group in
            (id: group.id, title: Self.title(group.id), emojis: group.emojis.map { EmojiCatalog.shown($0, tone: tone) })
        }
        return recents.isEmpty ? groups : [(id: "recent", title: String(localized: "Récents"), emojis: recents)] + groups
    }

    private func cell(_ emoji: String) -> some View {
        Button {
            remember(emoji)
            onPick(emoji)
        } label: {
            Text(emoji)
                .font(.system(size: 30))
                .frame(maxWidth: .infinity, minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(String(localized: "Réagir \(emoji)"))
    }

    private func header(_ title: String) -> some View {
        Text(title.uppercased())
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.vertical, DinizSpacing.sm)
            .background(DinizPalette.background)
            .accessibilityAddTraits(.isHeader)
    }

    private func remember(_ emoji: String) {
        let list = ([emoji] + recents.filter { $0 != emoji }).prefix(24)
        recentRaw = list.joined(separator: "\n")
    }

    static func title(_ id: String) -> String {
        switch id {
        case "smileys": String(localized: "Visages et émotions")
        case "people": String(localized: "Personnes")
        case "nature": String(localized: "Animaux et nature")
        case "food": String(localized: "Nourriture et boissons")
        case "travel": String(localized: "Voyages et lieux")
        case "activities": String(localized: "Activités")
        case "objects": String(localized: "Objets")
        case "symbols": String(localized: "Symboles")
        default: String(localized: "Drapeaux")
        }
    }

    private static func icon(_ id: String) -> String {
        switch id {
        case "recent": "clock"
        case "smileys": "face.smiling"
        case "people": "hand.wave"
        case "nature": "leaf"
        case "food": "fork.knife"
        case "travel": "car"
        case "activities": "soccerball"
        case "objects": "lightbulb"
        case "symbols": "heart"
        default: "flag"
        }
    }

    private static func toneName(_ value: Int) -> String {
        switch value {
        case 0: String(localized: "Peau claire")
        case 1: String(localized: "Peau moyennement claire")
        case 2: String(localized: "Peau mate")
        case 3: String(localized: "Peau moyennement foncée")
        case 4: String(localized: "Peau foncée")
        default: String(localized: "Sans teinte")
        }
    }
}
