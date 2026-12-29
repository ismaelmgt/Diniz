import DinizDomain
import Observation
import SwiftUI

/// Les directs en cours de ceux que je suis : la rangée de Messages et les photos de profil les montrent. Fourni par
/// l'app seulement quand les directs sont allumés (`DINIZ_LIVE`).
@MainActor
@Observable
public final class StreamCenter {
    public private(set) var live: [LiveStream] = []
    public let repository: StreamRepository

    public init(repository: StreamRepository) {
        self.repository = repository
    }

    public func load() async {
        if let found = try? await repository.live() { live = found }
    }

    /// Relit les directs toutes les huit secondes tant que l'écran qui les montre est là (arrêté avec lui).
    public func follow() async {
        while !Task.isCancelled {
            await load()
            try? await Task.sleep(for: .seconds(8))
        }
    }

    /// Le direct en cours de cet artiste ; `nil` s'il n'est pas en direct.
    public func live(of handle: String) -> LiveStream? { live.first { $0.creator.handle == handle } }
}

/// Les écrans des directs, fournis par l'app (ils embarquent LiveKit, qui n'entre pas dans une version App Store tant
/// que la démarche réglementaire n'est pas terminée) : lancer le mien, regarder celui d'un autre.
public struct DinizLiveScreens {
    private let makeHost: @MainActor (@escaping () -> Void) -> AnyView
    private let makeViewer: @MainActor (LiveStream, @escaping () -> Void) -> AnyView

    public init(
        host: @escaping @MainActor (@escaping () -> Void) -> AnyView,
        viewer: @escaping @MainActor (LiveStream, @escaping () -> Void) -> AnyView
    ) {
        makeHost = host
        makeViewer = viewer
    }

    @MainActor public func host(onClose: @escaping () -> Void) -> AnyView { makeHost(onClose) }
    @MainActor public func viewer(_ stream: LiveStream, onClose: @escaping () -> Void) -> AnyView { makeViewer(stream, onClose) }
}

public extension EnvironmentValues {
    @Entry var dinizStreams: StreamCenter? = nil
    @Entry var dinizLive: DinizLiveScreens? = nil
}
