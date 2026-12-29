import CryptoKit
import SwiftUI
import UniformTypeIdentifiers
import DinizDomain
import DinizUIKit

/// Paramètres › Protection des œuvres : chaque publication inscrite dans KHIS Rights dès qu'elle paraît (empreinte,
/// titre, date), le rattrapage des œuvres déjà en ligne, la liste des œuvres protégées et « Vérifier un fichier ».
@MainActor
@Observable
final class WorkProtectionModel {
    private(set) var protection: WorkProtection?
    private(set) var works: [ProtectedWork] = []
    private(set) var check: FileCheck?
    private(set) var isWorking = false
    private(set) var message: String?
    private let repository: PublicationRepository

    init(repository: PublicationRepository) {
        self.repository = repository
    }

    func load() async {
        do {
            protection = try await repository.protection()
            message = nil
        } catch {
            message = Self.message(for: error)
        }
    }

    func setEnabled(_ enabled: Bool) async {
        guard protection?.isEnabled != enabled else { return }
        await run { self.protection = try await self.repository.setProtection(enabled: enabled) }
    }

    /// « Protéger aussi mes œuvres déjà en ligne ».
    func protectPublished() async {
        await run { self.protection = try await self.repository.protectPublishedWorks() }
    }

    func loadWorks() async {
        await run { self.works = try await self.repository.protectedWorks() }
    }

    /// L'empreinte du fichier est calculée ici ; seule elle part au serveur, jamais le fichier.
    func checkFile(at url: URL) async {
        check = nil
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let digest = Self.sha256(of: url) else {
            message = String(localized: "Ce fichier n'a pas pu être lu.")
            return
        }
        await run { self.check = try await self.repository.checkFile(sha256: digest) }
    }

    private func run(_ work: @escaping () async throws -> Void) async {
        guard !isWorking else { return }
        isWorking = true
        defer { isWorking = false }
        do {
            try await work()
            message = nil
        } catch {
            message = Self.message(for: error)
        }
    }

    private static func sha256(of url: URL) -> String? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        var hasher = SHA256()
        while let chunk = try? handle.read(upToCount: 1 << 20), !chunk.isEmpty {
            hasher.update(data: chunk)
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private static func message(for error: Error) -> String {
        switch error {
        case DinizFailure.rejected(let reason): reason
        default: String(localized: "Le serveur est injoignable. Réessaie dans un instant.")
        }
    }
}

/// La ligne « Protection des œuvres · Activée » de Compte et sécurité ; elle ouvre sa page. Elle n'apparaît que si le
/// serveur a le registre KHIS Rights : sans lui (ou tant qu'on ne sait pas), rien ne s'affiche.
struct WorkProtectionEntry: View {
    @Environment(\.publicationCenter) private var center
    @State private var model: WorkProtectionModel?

    var body: some View {
        Group {
            if let model, model.protection?.isAvailable == true {
                NavigationLink { WorkProtectionPage(model: model) } label: { row(detail(model)) }
            } else {
                // Rien à voir, mais une vue tout de même : sans elle, la lecture ci-dessous ne partirait pas.
                Color.clear.frame(height: 0).accessibilityHidden(true)
            }
        }
        .task {
            guard let center else { return }
            let current = model ?? WorkProtectionModel(repository: center.repository)
            model = current
            // Relu à chaque retour sur Paramètres tant qu'on ne sait pas (serveur injoignable la première fois).
            if current.protection == nil { await current.load() }
        }
    }

    private func row(_ detail: String?) -> some View {
        SettingsLine(title: String(localized: "Protection des œuvres"), value: detail, isStrong: true)
    }

    private func detail(_ model: WorkProtectionModel) -> String? {
        guard let protection = model.protection else { return nil }
        return protection.isEnabled ? String(localized: "Activée") : String(localized: "Désactivée")
    }
}

struct WorkProtectionPage: View {
    @Bindable var model: WorkProtectionModel
    @State private var isPickingFile = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                Text("Chaque œuvre, à ton nom, dès qu'elle paraît.")
                    .font(DinizFont.oeuvre(32))
                    .foregroundStyle(DinizPalette.textPrimary)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, DinizSpacing.sm)
                    .padding(.bottom, DinizSpacing.md)
                SettingsHeader(title: String(localized: "PROTÉGER CHAQUE PUBLICATION"))
                enabledChoice
                fact("checkmark.shield", String(localized: "Ce qui est enregistré"), String(localized: "L'empreinte de tes fichiers, le titre et la date. L'empreinte est une suite de chiffres : on ne peut pas refaire l'œuvre à partir d'elle."))
                fact("lock", String(localized: "Ce qui ne part jamais"), String(localized: "L'œuvre elle-même. Elle reste sur Diniz, rien de plus."))
                fact("text.book.closed", String(localized: "Où"), String(localized: "Dans KHIS Rights, le registre de KHIS. Chaque enregistrement y est scellé : on ne peut ni l'effacer ni l'antidater."))
                Rectangle().fill(DinizPalette.border).frame(height: 0.5).padding(.top, DinizSpacing.sm)
                if let unprotected = model.protection?.unprotected, unprotected > 0 {
                    Button { Task { await model.protectPublished() } } label: {
                        SettingsRow(
                            icon: "arrow.up.doc", title: String(localized: "Protéger aussi mes œuvres déjà en ligne"),
                            detail: String(localized: "\(unprotected) à protéger, avec la date d'aujourd'hui")
                        )
                    }
                    .buttonStyle(.plain)
                    .disabled(model.isWorking)
                }
                NavigationLink { ProtectedWorksPage(model: model) } label: {
                    SettingsRow(icon: "square.stack", title: String(localized: "Mes œuvres protégées"), detail: countLine)
                }
                .buttonStyle(.plain)
                Button { isPickingFile = true } label: {
                    SettingsRow(icon: "magnifyingglass", title: String(localized: "Vérifier un fichier"), detail: String(localized: "À qui il appartient"))
                }
                .buttonStyle(.plain)
                if let check = model.check { FileCheckResult(check: check) }
                if let message = model.message { SettingsNote(message, tone: DinizPalette.auraText) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, DinizSpacing.xl)
            .padding(.bottom, DinizSpacing.xxl)
        }
        .background(DinizPalette.background)
        .navigationTitle("Protection des œuvres")
        .navigationBarTitleDisplayMode(.inline)
        .fileImporter(isPresented: $isPickingFile, allowedContentTypes: [.item]) { result in
            if case .success(let url) = result { Task { await model.checkFile(at: url) } }
        }
        .task { await model.load() }
    }

    /// Activée · Désactivée : le choix souligné, comme dans la création.
    private var enabledChoice: some View {
        HStack(spacing: DinizSpacing.xl) {
            ForEach([true, false], id: \.self) { value in
                let isOn = model.protection?.isEnabled == value
                Text(value ? String(localized: "Activée") : String(localized: "Désactivée"))
                    .font(DinizFont.interface(DinizFontSize.bodyLarge, weight: isOn ? .semibold : .regular))
                    .foregroundStyle(isOn ? DinizPalette.textPrimary : DinizPalette.textSecondary)
                    .padding(.vertical, DinizSpacing.sm)
                    .overlay(alignment: .bottom) {
                        if isOn { Rectangle().fill(DinizPalette.textPrimary).frame(height: 2) }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture { Task { await model.setEnabled(value) } }
                    .accessibilityAddTraits(isOn ? [.isButton, .isSelected] : .isButton)
            }
            Spacer()
        }
        .padding(.bottom, DinizSpacing.sm)
    }

    private var countLine: String? {
        guard let protection = model.protection else { return nil }
        if protection.pending > 0 {
            return String(localized: "\(protection.registered) protégées · \(protection.pending) en attente du registre")
        }
        return String(localized: "\(protection.registered) protégées")
    }

    private func fact(_ icon: String, _ title: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: DinizSpacing.md) {
            Image(systemName: icon)
                .font(.system(size: 16))
                .foregroundStyle(DinizPalette.textSecondary)
                .frame(width: 24)
            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                    .foregroundStyle(DinizPalette.textPrimary)
                Text(text)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, DinizSpacing.sm)
        .accessibilityElement(children: .combine)
    }
}

/// Le verdict de « Vérifier un fichier ».
private struct FileCheckResult: View {
    let check: FileCheck

    var body: some View {
        VStack(alignment: .leading, spacing: DinizSpacing.xs) {
            Text(headline)
                .font(DinizFont.interface(DinizFontSize.body, weight: .semibold))
                .foregroundStyle(DinizPalette.textPrimary)
            if let detail {
                Text(detail)
                    .font(DinizFont.interface(DinizFontSize.caption))
                    .foregroundStyle(DinizPalette.textSecondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(.vertical, DinizSpacing.md)
        .accessibilityElement(children: .combine)
    }

    private var headline: String {
        guard check.isRegistered else { return String(localized: "Ce fichier n'est inscrit nulle part.") }
        if check.isMine { return String(localized: "C'est une de tes œuvres.") }
        if !check.creatorHandle.isEmpty { return String(localized: "Ce fichier appartient à @\(check.creatorHandle).") }
        return String(localized: "Ce fichier est inscrit au registre.")
    }

    private var detail: String? {
        guard check.isRegistered else {
            return String(localized: "Seul un fichier identique à celui publié sur Diniz est reconnu.")
        }
        var parts: [String] = []
        if !check.title.isEmpty { parts.append("« \(check.title) »") }
        if let date = check.registeredAt {
            parts.append(String(localized: "protégé depuis le \(date.formatted(date: .long, time: .shortened))"))
        }
        return parts.isEmpty ? nil : parts.joined(separator: " · ")
    }
}

/// Mes œuvres protégées, la dernière d'abord : leur titre et la date de leur inscription.
private struct ProtectedWorksPage: View {
    let model: WorkProtectionModel

    var body: some View {
        SettingsPage(title: String(localized: "Mes œuvres protégées")) {
            if model.works.isEmpty, !model.isWorking {
                SettingsNote(String(localized: "Aucune œuvre protégée pour l'instant."))
            }
            ForEach(model.works) { work in
                VStack(alignment: .leading, spacing: 2) {
                    Text(work.title)
                        .font(DinizFont.interface(DinizFontSize.bodyLarge))
                        .foregroundStyle(DinizPalette.textPrimary)
                        .lineLimit(1)
                    Text(line(work))
                        .font(DinizFont.interface(DinizFontSize.caption))
                        .foregroundStyle(DinizPalette.textSecondary)
                }
                .padding(.vertical, DinizSpacing.md)
                .frame(maxWidth: .infinity, alignment: .leading)
                .overlay(alignment: .bottom) { Rectangle().fill(DinizPalette.border).frame(height: 0.5) }
                .accessibilityElement(children: .combine)
            }
        }
        .task { await model.loadWorks() }
    }

    private func line(_ work: ProtectedWork) -> String {
        let files = work.fingerprints.count > 1 ? String(localized: "\(work.fingerprints.count) fichiers") : String(localized: "1 fichier")
        switch work.state {
        case .registered:
            let date = work.registeredAt.map { $0.formatted(date: .abbreviated, time: .shortened) } ?? ""
            return [String(localized: "Protégée le \(date)"), files].joined(separator: " · ")
        case .pending: return [String(localized: "En attente du registre"), files].joined(separator: " · ")
        case .off: return String(localized: "Pas protégée")
        }
    }
}
