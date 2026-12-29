import CryptoKit
import DinizDomain
import Foundation
import Network
import Observation
import UIKit

/// La file d'envoi des originaux : par morceaux, dans l'ordre, dès qu'on choisit un média.
///
/// Elle est écrite sur le disque : si l'app se ferme, elle reprend au prochain lancement là où elle s'était arrêtée
/// (le serveur dit ce qu'il a déjà reçu) ; elle continue un moment quand l'app passe en fond, et repart au retour
/// du réseau.
@MainActor
@Observable
public final class StudioUploads {
    struct Job: Codable, Identifiable {
        let id: String
        let file: String
        let mime: String
        let size: Int
        let sha256: String
        var uploadID: String
        var sent: Int
        var isReady: Bool
        var failure: String
    }

    private let repository: PublicationRepository
    private(set) var jobs: [Job] = []
    private var pump: Task<Void, Never>?
    /// Une reprise programmée après une coupure, et le nombre de celles déjà tentées depuis le dernier envoi réussi.
    private var retry: Task<Void, Never>?
    private var retries = 0
    /// L'attente avant chaque reprise, de plus en plus longue ; au-delà, la file attend le retour du réseau (le chemin
    /// change) ou celui de l'app (`resume()`).
    private static let retryDelays: [Duration] = [.seconds(3), .seconds(6), .seconds(12), .seconds(30), .seconds(60), .seconds(120)]
    private let monitor = NWPathMonitor()
    private let directory: URL

    public init(repository: PublicationRepository) {
        self.repository = repository
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        directory = support.appendingPathComponent("DinizUploads", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        jobs = (try? JSONDecoder().decode([Job].self, from: Data(contentsOf: queueFile))) ?? []
        sweepOrphans()
        monitor.pathUpdateHandler = { [weak self] path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in self?.resume() }
        }
        monitor.start(queue: DispatchQueue(label: "app.diniz.uploads.network"))
    }

    private var queueFile: URL { directory.appendingPathComponent("queue.json") }

    /// Ajoute un fichier à la file et le déclare au serveur ; rend l'identifiant de l'envoi (le brouillon s'y réfère).
    public func enqueue(data: Data, mime: String) async throws -> String {
        let id = UUID().uuidString.lowercased()
        let name = "\(id).bin"
        try data.write(to: directory.appendingPathComponent(name), options: .atomic)
        let digest = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
        var job = Job(id: id, file: name, mime: mime, size: data.count, sha256: digest, uploadID: "", sent: 0, isReady: false, failure: "")
        let ticket = try await repository.startUpload(mime: mime, size: data.count, sha256: digest)
        job.uploadID = ticket.id
        job.sent = ticket.received
        job.isReady = ticket.state == .ready
        if job.isReady { try? FileManager.default.removeItem(at: directory.appendingPathComponent(name)) }
        jobs.append(job)
        persist()
        resume()
        return ticket.id
    }

    /// Ajoute un fichier de l'appareil à la file, tel quel (un export de studio : WAV, AIFF, vidéo…), sans le charger
    /// en mémoire : il est copié dans la file, son empreinte calculée par morceaux. Rend l'identifiant de l'envoi.
    public func enqueue(file source: URL, mime: String) async throws -> String {
        let id = UUID().uuidString.lowercased()
        let name = "\(id).bin"
        let copy = directory.appendingPathComponent(name)
        let (size, digest) = try await Task.detached(priority: .userInitiated) {
            let scoped = source.startAccessingSecurityScopedResource()
            defer { if scoped { source.stopAccessingSecurityScopedResource() } }
            try? FileManager.default.removeItem(at: copy)
            try FileManager.default.copyItem(at: source, to: copy)
            let handle = try FileHandle(forReadingFrom: copy)
            defer { try? handle.close() }
            var hasher = SHA256()
            var size = 0
            while let chunk = try handle.read(upToCount: 4 * 1024 * 1024), !chunk.isEmpty {
                hasher.update(data: chunk)
                size += chunk.count
            }
            return (size, hasher.finalize().map { String(format: "%02x", $0) }.joined())
        }.value
        var job = Job(id: id, file: name, mime: mime, size: size, sha256: digest, uploadID: "", sent: 0, isReady: false, failure: "")
        let ticket: UploadTicket
        do {
            ticket = try await repository.startUpload(mime: mime, size: size, sha256: digest)
        } catch {
            try? FileManager.default.removeItem(at: copy)
            throw error
        }
        job.uploadID = ticket.id
        job.sent = ticket.received
        job.isReady = ticket.state == .ready
        if job.isReady { try? FileManager.default.removeItem(at: copy) }
        jobs.append(job)
        persist()
        resume()
        return ticket.id
    }

    /// L'empreinte SHA-256 d'un fichier de l'appareil, calculée par morceaux (vérifier un fichier sans l'envoyer).
    public nonisolated static func fingerprint(of source: URL) async throws -> String {
        try await Task.detached(priority: .userInitiated) {
            let scoped = source.startAccessingSecurityScopedResource()
            defer { if scoped { source.stopAccessingSecurityScopedResource() } }
            let handle = try FileHandle(forReadingFrom: source)
            defer { try? handle.close() }
            var hasher = SHA256()
            while let chunk = try handle.read(upToCount: 4 * 1024 * 1024), !chunk.isEmpty {
                hasher.update(data: chunk)
            }
            return hasher.finalize().map { String(format: "%02x", $0) }.joined()
        }.value
    }

    /// Où en est l'envoi d'un original, de 0 à 1 (1 : reçu et vérifié). `nil` : inconnu de cette file.
    public func progress(_ uploadID: String) -> Double? {
        guard let job = jobs.first(where: { $0.uploadID == uploadID }) else { return nil }
        if job.isReady { return 1 }
        return job.size > 0 ? min(Double(job.sent) / Double(job.size), 0.99) : 0
    }

    public func failure(_ uploadID: String) -> String? {
        jobs.first(where: { $0.uploadID == uploadID && !$0.failure.isEmpty })?.failure
    }

    /// Ce qui reste à envoyer, tous fichiers confondus, de 0 à 1.
    public func overallProgress(_ uploadIDs: [String]) -> Double {
        let known = uploadIDs.compactMap { id in jobs.first { $0.uploadID == id } }
        guard !known.isEmpty else { return 1 }
        let total = known.reduce(0) { $0 + $1.size }
        let sent = known.reduce(0) { $0 + ($1.isReady ? $1.size : $1.sent) }
        return total > 0 ? Double(sent) / Double(total) : 1
    }

    /// Relance l'envoi s'il ne tourne pas déjà (au lancement, au retour du réseau, au retour dans l'app) : les reprises
    /// programmées repartent de la plus courte.
    public func resume() {
        retry?.cancel()
        retry = nil
        retries = 0
        restart()
    }

    private func restart() {
        guard pump == nil, jobs.contains(where: { !$0.isReady && $0.failure.isEmpty }) else { return }
        pump = Task { [weak self] in
            await self?.drain()
            self?.pump = nil
        }
    }

    /// Le réseau a lâché en route : la file réessaie d'elle-même un peu plus tard, sans attendre que le chemin réseau
    /// change (un serveur injoignable sur un Wi-Fi qui reste « bon » ne le ferait jamais).
    private func scheduleRetry() {
        guard retry == nil, retries < Self.retryDelays.count else { return }
        let delay = Self.retryDelays[retries]
        retries += 1
        retry = Task { [weak self] in
            try? await Task.sleep(for: delay)
            guard !Task.isCancelled else { return }
            self?.retry = nil
            self?.restart()
        }
    }

    private func drain() async {
        // Quand l'app passe en fond, iOS lui laisse un moment pour finir ce qu'elle envoie.
        let background = UIApplication.shared.beginBackgroundTask(withName: "app.diniz.uploads")
        defer { UIApplication.shared.endBackgroundTask(background) }
        while let index = jobs.firstIndex(where: { !$0.isReady && $0.failure.isEmpty }) {
            do {
                try await send(index)
                retries = 0
            } catch let failure as DinizFailure {
                if case .rejected(let message) = failure {
                    // Refusé ou inconnu du serveur (envoi expiré, compte effacé…) : la copie locale n'a plus d'usage.
                    jobs[index].failure = message
                    removeFile(of: jobs[index])
                    persist()
                    continue
                }
                scheduleRetry()  // réseau perdu : la file réessaie bientôt, et repartira de toute façon à son retour
                return
            } catch {
                scheduleRetry()
                return
            }
        }
        cleanFinished()
    }

    private func send(_ index: Int) async throws {
        var job = jobs[index]
        let url = directory.appendingPathComponent(job.file)
        // Ce que le serveur a déjà reçu fait foi (une coupure a pu perdre la fin d'un morceau).
        let status = try await repository.uploadStatus(id: job.uploadID)
        job.sent = status.received
        if status.state == .ready { job.isReady = true }
        if status.state == .failed { job.failure = status.failure.isEmpty ? String(localized: "L'envoi a échoué.") : status.failure }
        jobs[index] = job
        if job.isReady || !job.failure.isEmpty { removeFile(of: job) }
        guard !job.isReady, job.failure.isEmpty else { return persist() }
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        while job.sent < job.size {
            try handle.seek(toOffset: UInt64(job.sent))
            let chunk = handle.readData(ofLength: min(status.chunkSize, job.size - job.sent))
            let ticket = try await repository.sendChunk(uploadID: job.uploadID, offset: job.sent, data: chunk)
            job.sent = ticket.received
            jobs[index] = job
            persist()
        }
        let done = try await repository.completeUpload(id: job.uploadID)
        job.isReady = done.state == .ready
        job.failure = done.state == .failed ? done.failure : ""
        jobs[index] = job
        if job.isReady || !job.failure.isEmpty { try? FileManager.default.removeItem(at: url) }
        persist()
    }

    /// Les envois finis (ou refusés) depuis longtemps sortent de la file (leur fichier local est déjà effacé).
    private func cleanFinished() {
        let finished = jobs.filter { $0.isReady || !$0.failure.isEmpty }
        if finished.count > 60 {
            jobs.removeAll { job in finished.prefix(finished.count - 60).contains { $0.id == job.id } }
            persist()
        }
    }

    private func removeFile(of job: Job) {
        try? FileManager.default.removeItem(at: directory.appendingPathComponent(job.file))
    }

    /// Un fichier que plus aucun envoi en cours n'attend (envoi fini, refusé, ou jamais déclaré) quitte l'appareil.
    private func sweepOrphans() {
        let waiting = Set(jobs.filter { !$0.isReady && $0.failure.isEmpty }.map(\.file))
        let files = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        for name in files where name != queueFile.lastPathComponent && !waiting.contains(name) {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }

    private func persist() {
        try? JSONEncoder().encode(jobs).write(to: queueFile, options: .atomic)
    }
}
