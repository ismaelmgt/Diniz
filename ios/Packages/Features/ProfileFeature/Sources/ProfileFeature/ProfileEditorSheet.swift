import PhotosUI
import SwiftUI
import UIKit
import DinizDomain
import DinizUIKit

/// Modifier le profil : photo, nom, pronoms, présentation et liens. L'identifiant, lui, ne change pas.
struct ProfileEditorSheet: View {
    let account: Account
    let viewModel: ProfileViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var draft: ProfileDraft
    @State private var links: [String]
    @State private var pick: PhotosPickerItem?
    @State private var preview: UIImage?

    init(account: Account, viewModel: ProfileViewModel) {
        self.account = account
        self.viewModel = viewModel
        _draft = State(initialValue: ProfileDraft(account))
        _links = State(initialValue: account.links.map(DinizProfileLinks.shown))
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: DinizSpacing.lg) {
                    photo
                    card {
                        field(String(localized: "Nom")) {
                            TextField("Ton nom", text: $draft.displayName)
                                .textContentType(.name)
                        }
                        divider
                        field(String(localized: "Pronoms")) {
                            TextField("Facultatif", text: $draft.pronouns)
                                .textInputAutocapitalization(.never)
                        }
                    }
                    label(String(localized: "Présentation"))
                    VStack(alignment: .trailing, spacing: DinizSpacing.xs) {
                        TextEditor(text: $draft.bio)
                            .font(DinizFont.interface(DinizFontSize.bodyLarge))
                            .scrollContentBackground(.hidden)
                            .frame(minHeight: 84)
                            .accessibilityLabel("Présentation")
                        Text("\(draft.bio.count) / \(ProfileDraft.bioLimit)")
                            .font(DinizFont.interface(DinizFontSize.caption))
                            .foregroundStyle(DinizPalette.textMuted)
                    }
                    .padding(DinizSpacing.md)
                    .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
                    .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
                    label(String(localized: "Liens · \(ProfileDraft.linksLimit) au plus"))
                    card {
                        ForEach(links.indices, id: \.self) { index in
                            if index > 0 { divider }
                            HStack(spacing: DinizSpacing.md) {
                                Image(systemName: "link").foregroundStyle(DinizPalette.textMuted).frame(width: 20)
                                TextField("monsite.fr", text: $links[index])
                                    .keyboardType(.URL)
                                    .textInputAutocapitalization(.never)
                                    .autocorrectionDisabled()
                                Button { links.remove(at: index) } label: {
                                    Image(systemName: "xmark").font(.system(size: 13, weight: .semibold))
                                        .foregroundStyle(DinizPalette.textMuted)
                                        .frame(width: 32, height: 32)
                                }
                                .buttonStyle(.plain)
                                .accessibilityLabel("Retirer ce lien")
                            }
                            .padding(.horizontal, DinizSpacing.md)
                            .frame(minHeight: 48)
                        }
                        if links.count < ProfileDraft.linksLimit {
                            if !links.isEmpty { divider }
                            Button { links.append("") } label: {
                                HStack(spacing: DinizSpacing.md) {
                                    Image(systemName: "plus").frame(width: 20)
                                    Text("Ajouter un lien")
                                    Spacer()
                                }
                                .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: .medium))
                                .foregroundStyle(DinizPalette.textPrimary)
                                .padding(.horizontal, DinizSpacing.md)
                                .frame(minHeight: 48)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    Text("Ton identifiant @\(account.handle) ne change pas. Pour épingler une œuvre, appui long dessus dans ton atelier.")
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textMuted)
                    if let message = viewModel.profileMessage {
                        Text(message)
                            .font(DinizFont.interface(DinizFontSize.body))
                            .foregroundStyle(DinizPalette.auraText)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .font(DinizFont.interface(DinizFontSize.bodyLarge))
                .foregroundStyle(DinizPalette.textPrimary)
                .padding(DinizSpacing.xl)
            }
            .scrollDismissesKeyboard(.interactively)
            .background(DinizPalette.background)
            .navigationTitle("Modifier le profil")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { DinizBarWord("Annuler") { dismiss() } }
                    .dinizPlain()
                ToolbarItem(placement: .confirmationAction) {
                    if viewModel.isSavingProfile {
                        ProgressView()
                    } else {
                        DinizBarWord("OK", isBold: true) { save() }
                            .disabled(draft.displayName.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
                .dinizPlain()
            }
        }
        .tint(DinizPalette.textPrimary)
        .onAppear { viewModel.clearProfileMessage() }
        .onChange(of: draft.bio) { _, bio in
            if bio.count > ProfileDraft.bioLimit { draft.bio = String(bio.prefix(ProfileDraft.bioLimit)) }
        }
        // Le nom : 60 signes au plus, comptés comme le serveur (sinon un refus sans rapport à l'enregistrement).
        .onChange(of: draft.displayName) { _, name in
            let kept = SessionViewModel.limitedDisplayName(name)
            if kept != name { draft.displayName = kept }
        }
        .onChange(of: pick) { _, item in
            guard let item else { return }
            Task { await usePhoto(item) }
        }
    }

    // MARK: - Photo

    private var photo: some View {
        VStack(spacing: DinizSpacing.sm) {
            ZStack {
                if let preview {
                    Image(uiImage: preview).resizable().scaledToFill()
                        .frame(width: 88, height: 88)
                        .clipShape(Circle())
                } else {
                    DinizAvatar(url: draft.removesPhoto ? nil : account.avatarURL, name: draft.displayName, size: 88)
                }
            }
            PhotosPicker(selection: $pick, matching: .images) {
                Text(hasPhoto ? "Changer la photo" : "Ajouter une photo")
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
            }
            if hasPhoto {
                Button("Retirer la photo") {
                    preview = nil
                    pick = nil
                    draft.photo = nil
                    draft.removesPhoto = true
                }
                .font(DinizFont.interface(DinizFontSize.body))
                .foregroundStyle(DinizPalette.textSecondary)
            }
        }
        .frame(maxWidth: .infinity)
    }

    private var hasPhoto: Bool { preview != nil || (account.avatarURL != nil && !draft.removesPhoto) }

    /// Photo choisie : réduite (le serveur la recadre en carré de 400 px), en JPEG.
    private func usePhoto(_ item: PhotosPickerItem) async {
        guard let data = try? await item.loadTransferable(type: Data.self), let image = UIImage(data: data) else { return }
        let side: CGFloat = 1200
        let scale = min(1, side / max(image.size.width, image.size.height))
        let size = CGSize(width: image.size.width * scale, height: image.size.height * scale)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        let resized = UIGraphicsImageRenderer(size: size, format: format).image { _ in image.draw(in: CGRect(origin: .zero, size: size)) }
        guard let jpeg = resized.jpegData(compressionQuality: 0.9) else { return }
        preview = resized
        draft.photo = MediaUpload(data: jpeg, filename: "photo.jpg")
        draft.removesPhoto = false
    }

    private func save() {
        draft.links = links.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
        draft.displayName = draft.displayName.trimmingCharacters(in: .whitespacesAndNewlines)
        Task { if await viewModel.saveProfile(draft) { dismiss() } }
    }

    // MARK: - Mise en forme

    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(spacing: 0) { content() }
            .background(RoundedRectangle(cornerRadius: 14).fill(DinizPalette.surface))
            .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(DinizPalette.border, lineWidth: 1))
            .clipShape(RoundedRectangle(cornerRadius: 14))
    }

    private func field<Content: View>(_ title: String, @ViewBuilder _ content: () -> Content) -> some View {
        HStack(spacing: DinizSpacing.md) {
            Text(title)
                .foregroundStyle(DinizPalette.textSecondary)
                .lineLimit(1)
                .minimumScaleFactor(0.7)
                .frame(width: 92, alignment: .leading)
            content()
        }
        .padding(.horizontal, DinizSpacing.md)
        .frame(minHeight: 50)
    }

    private var divider: some View {
        Rectangle().fill(DinizPalette.border).frame(height: 1).padding(.leading, DinizSpacing.md)
    }

    private func label(_ title: String) -> some View {
        Text(title.uppercased())
            .font(DinizFont.interface(DinizFontSize.label, weight: .medium))
            .dinizTracking(2)
            .foregroundStyle(DinizPalette.textMuted)
    }
}
