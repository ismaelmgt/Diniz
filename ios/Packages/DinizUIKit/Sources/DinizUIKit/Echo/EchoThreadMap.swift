import SwiftUI
import DinizDomain

/// Le plan d'un fil, en panneau par-dessus l'œuvre affichée : le départ, puis chaque chemin jusqu'au bout, en arbre.
/// Toucher une œuvre y va, le départ compris.
public struct EchoThreadMap: View {
    private let workID: String
    private let currentID: String?
    private let onOpen: (String) -> Void
    @Environment(\.dinizEcho) private var center
    @Environment(\.dismiss) private var dismiss
    @State private var thread: EchoThread?
    @State private var failed = false

    private static let indent: CGFloat = 26
    private static let rowHeight: CGFloat = 76
    private static let thumbWidth: CGFloat = 46
    private static let thumbHeight: CGFloat = 62

    /// - Parameters:
    ///   - workID: une œuvre du fil (son départ ou n'importe quelle suite).
    ///   - currentID: l'œuvre affichée, marquée « Tu es ici ».
    ///   - onOpen: l'œuvre choisie.
    public init(workID: String, currentID: String? = nil, onOpen: @escaping (String) -> Void) {
        self.workID = workID
        self.currentID = currentID
        self.onOpen = onOpen
    }

    public var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 4) {
                    Text("Plan du fil")
                        .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                    if let thread, let root = thread.nodes.first {
                        Text(summary(thread, creator: root.card.creatorName))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                }
                Spacer()
                DinizCloseButton { dismiss() }
                    .padding(.trailing, -10)
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.sm)
            if let thread {
                content(thread)
            } else if failed {
                DinizLoadFailure(String(localized: "Impossible d'ouvrir le plan du fil")) { Task { await load() } }
            } else {
                ProgressView().tint(DinizPalette.textSecondary).frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .foregroundStyle(DinizPalette.textPrimary)
        .background(DinizPalette.background.ignoresSafeArea())
        .task { await load() }
    }

    private func content(_ thread: EchoThread) -> some View {
        let rows = MapRow.rows(thread.nodes)
        return ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                ForEach(rows) { row in
                    Button { open(row.node.id) } label: { rowView(row) }
                        .buttonStyle(.plain)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xl)
        }
    }

    private func rowView(_ row: MapRow) -> some View {
        let isCurrent = row.node.id == currentID
        return HStack(spacing: DinizSpacing.md) {
            EchoThumb(media: row.node.card.media)
                .frame(width: Self.thumbWidth, height: Self.thumbHeight)
                .clipShape(RoundedRectangle(cornerRadius: 9))
                .overlay(RoundedRectangle(cornerRadius: 9).strokeBorder(DinizPalette.textPrimary, lineWidth: isCurrent ? 2 : 0))
            VStack(alignment: .leading, spacing: 3) {
                Text(row.node.label)
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                if let domain = row.node.card.domain {
                    Label(domain.label, systemImage: domain.symbolName)
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
            }
            Spacer(minLength: DinizSpacing.sm)
            if isCurrent {
                Text("Tu es ici")
                    .font(DinizFont.interface(DinizFontSize.label, weight: .semibold))
                    .foregroundStyle(DinizPalette.textSecondary)
            }
            Image(systemName: "chevron.right")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(DinizPalette.textMuted)
        }
        .padding(.leading, CGFloat(row.node.depth) * Self.indent)
        .frame(height: Self.rowHeight)
        .background(alignment: .leading) { connectors(row) }
        .contentShape(Rectangle())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([row.node.label, row.node.card.domain?.label, isCurrent ? String(localized: "affichée") : nil].compactMap { $0 }.joined(separator: ", "))
        .accessibilityAddTraits(.isButton)
    }

    /// Les traits de l'arbre : la ligne qui descend de l'œuvre continuée, le coude vers chaque suite, et les lignes
    /// des chemins qui se poursuivent plus bas.
    private func connectors(_ row: MapRow) -> some View {
        Canvas { context, size in
            let mid = size.height / 2
            var path = Path()
            func column(_ level: Int) -> CGFloat { CGFloat(level - 1) * Self.indent + 12 }
            for level in 1..<max(row.node.depth, 1) where row.continues[level - 1] {
                path.move(to: CGPoint(x: column(level), y: 0))
                path.addLine(to: CGPoint(x: column(level), y: size.height))
            }
            if row.node.depth > 0 {
                let x = column(row.node.depth)
                path.move(to: CGPoint(x: x, y: 0))
                path.addLine(to: CGPoint(x: x, y: row.continues[row.node.depth - 1] ? size.height : mid - 8))
                path.move(to: CGPoint(x: x, y: mid - 8))
                path.addQuadCurve(to: CGPoint(x: x + 8, y: mid), control: CGPoint(x: x, y: mid))
                path.addLine(to: CGPoint(x: CGFloat(row.node.depth) * Self.indent, y: mid))
            }
            if row.hasChildren {
                let x = column(row.node.depth + 1)
                path.move(to: CGPoint(x: x, y: mid + Self.thumbHeight / 2))
                path.addLine(to: CGPoint(x: x, y: size.height))
            }
            context.stroke(path, with: .color(DinizPalette.border), lineWidth: 1.5)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private func summary(_ thread: EchoThread, creator: String) -> String {
        let works = thread.nodes.count
        var parts = [creator, works == 1 ? String(localized: "1 œuvre") : String(localized: "\(works) œuvres")]
        if thread.paths > 1 { parts.append(String(localized: "\(thread.paths)\u{00A0}chemins")) }
        if thread.levels > 0 { parts.append(thread.levels == 1 ? String(localized: "1 niveau") : String(localized: "\(thread.levels) niveaux")) }
        return parts.joined(separator: " · ")
    }

    private func open(_ id: String) {
        dismiss()
        onOpen(id)
    }

    private func load() async {
        guard let center else { return }
        failed = false
        if let found = try? await center.thread(of: workID) {
            thread = found
        } else {
            failed = true
        }
    }
}

/// Une ligne du plan, avec ce qu'il faut pour tracer l'arbre.
private struct MapRow: Identifiable {
    let node: EchoThreadNode
    /// Pour chaque niveau de 1 à sa profondeur : un chemin de ce niveau se poursuit plus bas (une variante suivante).
    let continues: [Bool]
    let hasChildren: Bool
    var id: String { node.id }

    /// Les nœuds arrivent dans l'ordre de lecture (chaque chemin jusqu'au bout) : on en déduit les traits.
    static func rows(_ nodes: [EchoThreadNode]) -> [MapRow] {
        nodes.enumerated().map { index, node in
            let later = nodes.dropFirst(index + 1)
            let continues = (0..<max(node.depth, 0)).map { offset -> Bool in
                let level = offset + 1
                for next in later {
                    if next.depth < level { return false }
                    if next.depth == level { return true }
                }
                return false
            }
            return MapRow(node: node, continues: continues, hasChildren: later.first?.depth == node.depth + 1)
        }
    }
}
