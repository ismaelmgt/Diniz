public protocol SignalRepository: Sendable {
    /// Met le visionnage en file ; l'envoi se fait par lots.
    func record(_ view: WorkView) async
    /// Envoie ce qui attend (passage en arrière-plan).
    func flush() async
}
