import DinizDomain
import DinizUIKit
import Foundation
import Network

/// Les rediffusions en route : l'enregistrement part par la file d'envoi des originaux (par morceaux, repris après une
/// coupure ou au prochain lancement), puis devient une story dès que le serveur l'a reçu en entier. Écrites sur
/// l'appareil : une rediffusion interrompue repart au lancement suivant ou au retour du réseau.
///
/// Tant que la file ne l'a pas pris (le serveur injoignable au moment de l'envoi), l'enregistrement reste sur l'iPhone,
/// dans un dossier à lui : il n'est effacé qu'une fois copié dans la file, ou refusé par le serveur.
@MainActor
final class LiveReplays {
    private struct Pending: Codable, Equatable {
        let streamID: String
        let uploadID: String
    }

    /// Un enregistrement que la file d'envoi n'a pas encore pris : son nom dans `directory`.
    private struct Waiting: Codable, Equatable {
        let streamID: String
        let file: String
    }

    private static let key = "app.diniz.live.replays"
    private static let waitingKey = "app.diniz.live.replays.waiting"
    private let streams: StreamRepository
    private let publications: DinizPublicationCenter
    private let directory: URL
    private var pending: [Pending]
    private var waiting: [Waiting]
    private var pump: Task<Void, Never>?
    private var isHanding = false
    private let monitor = NWPathMonitor()
    /// Une rediffusion vient de devenir une story : la rangée et les photos de profil se rechargent.
    var onPublished: (() -> Void)?

    init(streams: StreamRepository, publications: DinizPublicationCenter) {
        self.streams = streams
        self.publications = publications
        let support = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        directory = support.appendingPathComponent("DinizReplays", isDirectory: true)
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        let saved = UserDefaults.standard.data(forKey: Self.key)
        pending = saved.flatMap { try? JSONDecoder().decode([Pending].self, from: $0) } ?? []
        let held = UserDefaults.standard.data(forKey: Self.waitingKey)
        waiting = held.flatMap { try? JSONDecoder().decode([Waiting].self, from: $0) } ?? []
        // Le réseau revient : ce qui attendait repart.
        monitor.pathUpdateHandler = { [weak self] path in
            guard path.status == .satisfied else { return }
            Task { @MainActor in self?.resume() }
        }
        monitor.start(queue: DispatchQueue(label: "app.diniz.live.replays.network"))
    }

    /// Envoie l'enregistrement d'un direct terminé ; il devient sa story une fois reçu. Sans réseau, il attend sur
    /// l'iPhone et repart plus tard.
    func send(_ file: URL, streamID: String) async {
        // Hors du dossier temporaire (qu'iOS peut vider) tant qu'il n'est pas dans la file d'envoi.
        let name = "\(UUID().uuidString.lowercased()).mp4"
        let kept = directory.appendingPathComponent(name)
        guard (try? FileManager.default.moveItem(at: file, to: kept)) != nil else {
            // Pas de place pour le garder : il part tout de suite, ou il est perdu.
            if let uploadID = try? await publications.uploads.enqueue(file: file, mime: "video/mp4") {
                pending.append(Pending(streamID: streamID, uploadID: uploadID))
                persist()
            }
            try? FileManager.default.removeItem(at: file)
            resume()
            return
        }
        waiting.append(Waiting(streamID: streamID, file: name))
        persist()
        await hand()
        resume()
    }

    /// Reprend les rediffusions en attente (au lancement, au retour du réseau, puis après chaque envoi).
    func resume() {
        guard pump == nil, !pending.isEmpty || !waiting.isEmpty else { return }
        pump = Task { [weak self] in
            await self?.hand()
            await self?.drain()
            self?.pump = nil
        }
    }

    /// Passe à la file d'envoi les enregistrements qui attendent ; chacun quitte son dossier une fois copié dans la
    /// file. Sans réseau, ils restent là jusqu'à la prochaine fois.
    private func hand() async {
        // Un seul passage à la fois : un enregistrement n'entre pas deux fois dans la file.
        guard !isHanding else { return }
        isHanding = true
        defer { isHanding = false }
        while let next = waiting.first {
            let file = directory.appendingPathComponent(next.file)
            guard FileManager.default.fileExists(atPath: file.path) else {
                waiting.removeAll { $0 == next }
                persist()
                continue
            }
            do {
                let uploadID = try await publications.uploads.enqueue(file: file, mime: "video/mp4")
                pending.append(Pending(streamID: next.streamID, uploadID: uploadID))
            } catch DinizFailure.rejected {
                // Refusé par le serveur : il ne repartira pas.
            } catch {
                return
            }
            try? FileManager.default.removeItem(at: file)
            waiting.removeAll { $0 == next }
            persist()
        }
    }

    private func drain() async {
        while let next = pending.first {
            let ticket: UploadTicket
            do {
                ticket = try await publications.repository.uploadStatus(id: next.uploadID)
            } catch DinizFailure.rejected {
                drop(next)
                continue
            } catch {
                return  // pas de réseau : la rediffusion repartira au retour du réseau ou au prochain lancement
            }
            switch ticket.state {
            case .ready:
                do {
                    try await streams.replay(streamID: next.streamID, mediaID: ticket.mediaID)
                    drop(next)
                    onPublished?()
                } catch DinizFailure.rejected {
                    drop(next)
                } catch {
                    return
                }
            case .failed:
                drop(next)
            case .sending:
                publications.uploads.resume()
                try? await Task.sleep(for: .seconds(3))
            }
        }
    }

    private func drop(_ item: Pending) {
        pending.removeAll { $0 == item }
        persist()
    }

    private func persist() {
        UserDefaults.standard.set(try? JSONEncoder().encode(pending), forKey: Self.key)
        UserDefaults.standard.set(try? JSONEncoder().encode(waiting), forKey: Self.waitingKey)
    }
}
