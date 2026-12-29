import SwiftUI
import UniformTypeIdentifiers
import DinizDomain
import DinizUIKit

/// Importer depuis Instagram : l'archive .zip, puis le choix de ce qui arrive sur DINIZ.
struct ImportScreen: View {
    @Bindable var viewModel: ImportViewModel
    @State private var isPicking = false
    @State private var editing: ImportItem?

    var body: some View {
        Group {
            switch viewModel.step {
            case .intro: intro
            case .sending: sending
            case .review: review
            case .done(let count): done(count)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(DinizPalette.background)
        .navigationTitle("Importer depuis Instagram")
        .navigationBarTitleDisplayMode(.inline)
        .task { await viewModel.start() }
        .fileImporter(isPresented: $isPicking, allowedContentTypes: [.zip]) { result in
            if case .success(let url) = result { Task { await viewModel.send(archive: url) } }
        }
        .sheet(item: $editing) { item in
            Group {
            ImportEditSheet(
                title: viewModel.title(of: item), domain: viewModel.domain(of: item), domains: viewModel.domains
            ) { title, domain in
                viewModel.edit(item.id, title: title, domain: domain)
                editing = nil
            }
            .presentationDetents([.medium])
            }
            .dinizLayer(.work)
        }
    }

    // MARK: - Étapes

    private var intro: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Retrouve ton travail ici")
                    .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                    .dinizTracking(-0.8)
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(.top, DinizSpacing.lg)
                Text("Tu choisis ce qui arrive sur Diniz. Rien n'est publié sans toi.")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .padding(.top, DinizSpacing.xs)
                header(String(localized: "DANS INSTAGRAM"))
                step(1, String(localized: "Paramètres → Espace Comptes → Vos informations et autorisations → Télécharger vos informations"))
                step(2, String(localized: "Exporter vers l'appareil, en ne gardant que les publications et les reels. HTML ou JSON : le JSON garde aussi tes légendes"))
                step(3, String(localized: "Instagram t'envoie un fichier .zip : enregistre-le dans Fichiers"))
                if let message = viewModel.message {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                        .padding(.top, DinizSpacing.lg)
                }
                primary(String(localized: "Choisir le fichier .zip"), icon: "doc.zipper") { isPicking = true }
                    .padding(.top, DinizSpacing.xl)
                Text("Seuls tes photos, vidéos et légendes sont lus. Messages et abonnés sont ignorés.")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textMuted)
                    .multilineTextAlignment(.center)
                    .frame(maxWidth: .infinity)
                    .padding(.top, DinizSpacing.sm)
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
    }

    private var sending: some View {
        VStack(spacing: DinizSpacing.md) {
            ProgressView().tint(DinizPalette.textPrimary)
            Text("Lecture de l'archive…")
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text("Une grosse archive peut prendre quelques minutes. Garde l'app ouverte.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
        }
        .padding(DinizSpacing.xl)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var review: some View {
        VStack(spacing: 0) {
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    HStack {
                        Text(viewModel.items.count == 1 ? "1 publication" : "\(viewModel.items.count) publications")
                            .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                            .foregroundStyle(DinizPalette.textPrimary)
                        Spacer()
                        Button(viewModel.selected.count == viewModel.items.count ? String(localized: "Tout décocher") : String(localized: "Tout cocher")) {
                            viewModel.toggleAll()
                        }
                        .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                        .foregroundStyle(DinizPalette.textSecondary)
                    }
                    .padding(.top, DinizSpacing.lg)
                    if let note = viewModel.note {
                        Text(note)
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textMuted)
                            .padding(.top, 2)
                    }
                    header(String(localized: "DOMAINE"))
                    DomainChips(domains: viewModel.domains, selected: viewModel.domain) { viewModel.select(domain: $0) }
                    header(String(localized: "TES PUBLICATIONS"))
                    ForEach(viewModel.items) { item in row(item) }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.horizontal, DinizSpacing.xl)
                .padding(.bottom, DinizSpacing.lg)
            }
            VStack(spacing: DinizSpacing.sm) {
                if let message = viewModel.message {
                    Text(message)
                        .font(DinizFont.interface(DinizFontSize.body))
                        .foregroundStyle(DinizPalette.auraText)
                        .multilineTextAlignment(.center)
                }
                let count = viewModel.selected.count
                primary(
                    viewModel.isPublishing ? String(localized: "Publication…") : (count == 1 ? String(localized: "Publier 1 œuvre") : String(localized: "Publier \(count) œuvres")),
                    enabled: count > 0 && !viewModel.isPublishing
                ) { Task { await viewModel.publish() } }
                if viewModel.selected.count < viewModel.items.count {
                    secondary(String(localized: "Écarter les autres")) { Task { await viewModel.discardUnselected() } }
                }
            }
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.vertical, DinizSpacing.md)
            .background(DinizPalette.background)
        }
    }

    private func done(_ count: Int) -> some View {
        VStack(spacing: DinizSpacing.md) {
            Spacer()
            Image(systemName: "checkmark")
                .font(.system(size: 24, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(width: 56, height: 56)
                .background(Circle().fill(DinizPalette.textPrimary))
                .accessibilityHidden(true)
            Text(count == 1 ? String(localized: "1 œuvre publiée") : String(localized: "\(count) œuvres publiées"))
                .font(DinizFont.interface(DinizFontSize.title, weight: .bold))
                .foregroundStyle(DinizPalette.textPrimary)
            Text(viewModel.items.isEmpty
                 ? "Elles sont dans ton atelier et dans le fil."
                 : "Elles sont dans ton atelier et dans le fil. \(viewModel.items.count) t'attendent encore dans la liste d'import.")
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
                .multilineTextAlignment(.center)
            Spacer()
            if !viewModel.items.isEmpty { primary(String(localized: "Continuer l'import")) { viewModel.continueImport() } }
        }
        .padding(DinizSpacing.xl)
    }

    // MARK: - Éléments

    private func row(_ item: ImportItem) -> some View {
        let on = viewModel.selected.contains(item.id)
        return HStack(spacing: DinizSpacing.md) {
            Button { viewModel.toggle(item.id) } label: {
                HStack(spacing: DinizSpacing.md) {
                    Image(systemName: on ? "checkmark.circle.fill" : "circle")
                        .font(.system(size: 22))
                        .foregroundStyle(on ? DinizPalette.textPrimary : DinizPalette.textMuted)
                    ImportThumb(media: item.media).frame(width: 44, height: 58)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(viewModel.title(of: item))
                            .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                            .foregroundStyle(on ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                            .lineLimit(1)
                        Text(item.takenAt.formatted(.dateTime.day().month(.wide).year()) + " · "
                             + (viewModel.domain(of: item)?.label ?? String(localized: "Libre")))
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textSecondary)
                    }
                    Spacer(minLength: 0)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityAddTraits(on ? .isSelected : [])
            Button { editing = item } label: {
                Image(systemName: "pencil")
                    .foregroundStyle(DinizPalette.textSecondary)
                    .frame(width: 44, height: 44)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Modifier le titre et le domaine")
        }
        .padding(.vertical, DinizSpacing.xs)
        .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
    }

    private func header(_ title: String) -> some View {
        Text(title)
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
            .padding(.top, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.sm)
            .accessibilityAddTraits(.isHeader)
    }

    private func step(_ number: Int, _ text: String) -> some View {
        HStack(alignment: .top, spacing: DinizSpacing.md) {
            Text("\(number)")
                .font(DinizFont.interface(DinizFontSize.caption, weight: .bold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(width: 24, height: 24)
                .background(Circle().fill(DinizPalette.textPrimary))
            Text(text)
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textPrimary)
        }
        .padding(.vertical, DinizSpacing.xs)
        .accessibilityElement(children: .combine)
    }

    private func primary(_ title: String, icon: String? = nil, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label { Text(title) } icon: { if let icon { Image(systemName: icon) } }
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.onPrimary)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Capsule().fill(DinizPalette.textPrimary))
                .opacity(enabled ? 1 : 0.35)
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
    }

    private func secondary(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
                .frame(maxWidth: .infinity, minHeight: 48)
                .overlay(Capsule().strokeBorder(DinizPalette.border, lineWidth: 1))
        }
        .buttonStyle(.plain)
    }
}

/// « Libre » (par défaut) ou un domaine, en pastilles : un seul choisi.
private struct DomainChips: View {
    let domains: [ArtDomain]
    let selected: ArtDomain?
    let onSelect: (ArtDomain?) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: DinizSpacing.xs) {
                ForEach([nil] + domains.map(Optional.some), id: \.self) { domain in
                    let on = domain == selected
                    Button { onSelect(domain) } label: {
                        Text(domain?.label ?? String(localized: "Libre"))
                            .font(DinizFont.interface(DinizFontSize.body, weight: .medium))
                            .foregroundStyle(on ? DinizPalette.onPrimary : DinizPalette.textPrimary)
                            .padding(.horizontal, DinizSpacing.md)
                            .frame(height: 34)
                            .background(Capsule().fill(on ? DinizPalette.textPrimary : Color.clear))
                            .contentShape(Capsule())
                            .overlay(Capsule().strokeBorder(on ? Color.clear : DinizPalette.border, lineWidth: 1))
                    }
                    .buttonStyle(.plain)
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
    }
}

/// Modifier le titre et le domaine d'une publication.
private struct ImportEditSheet: View {
    @State var title: String
    @State var domain: ArtDomain?
    let domains: [ArtDomain]
    let onSave: (String, ArtDomain?) -> Void

    init(title: String, domain: ArtDomain?, domains: [ArtDomain], onSave: @escaping (String, ArtDomain?) -> Void) {
        _title = State(initialValue: title)
        _domain = State(initialValue: domain)
        self.domains = domains
        self.onSave = onSave
    }

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.lg) {
            Text("Texte et domaine")
                .font(DinizFont.interface(DinizFontSize.workTitle, weight: .bold))
                .foregroundStyle(DinizPalette.textPrimary)
            // Le texte complet de la publication (jusqu'à 2 200 caractères), sur plusieurs lignes.
            VStack(alignment: .trailing, spacing: DinizSpacing.xs) {
                TextField("Texte de la publication", text: $title, axis: .vertical)
                    .lineLimit(5...12)
                    .font(DinizFont.interface(DinizFontSize.bodyLarge))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .padding(DinizSpacing.md)
                    .background(
                        RoundedRectangle(cornerRadius: DinizRadius.md)
                            .strokeBorder(DinizPalette.border, lineWidth: 1)
                    )
                    .onChange(of: title) { _, text in if text.count > 2200 { title = String(text.prefix(2200)) } }
                Text("\(title.count) / 2 200")
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textMuted)
            }
            DomainChips(domains: domains, selected: domain) { domain = $0 }
            Button { onSave(title, domain) } label: {
                Text("Enregistrer")
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .semibold))
                    .foregroundStyle(DinizPalette.onPrimary)
                    .frame(maxWidth: .infinity, minHeight: 52)
                    .background(Capsule().fill(DinizPalette.textPrimary))
                    .opacity(title.trimmingCharacters(in: .whitespaces).isEmpty ? 0.35 : 1)
            }
            .buttonStyle(.plain)
            .disabled(title.trimmingCharacters(in: .whitespaces).isEmpty)
            Spacer(minLength: 0)
        }
        .padding(DinizSpacing.xl)
        .background(DinizPalette.background)
    }
}

private struct ImportThumb: View {
    let media: WorkMedia

    var body: some View {
        (Color(dinizHexString: media.dominantColorHex) ?? DinizPalette.surfaceRaised)
            .overlay {
                if media.kind == .image {
                    AsyncImage(url: media.url) { phase in
                        if let image = phase.image { image.resizable().scaledToFill() } else { Color.clear }
                    }
                } else {
                    VideoThumbnail(url: media.url)
                }
            }
            .clipShape(RoundedRectangle(cornerRadius: DinizRadius.sm))
            .accessibilityHidden(true)
    }
}
