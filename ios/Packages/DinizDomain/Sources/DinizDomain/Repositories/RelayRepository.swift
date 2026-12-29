/// Le relais : faire passer l'œuvre d'un autre dans le « Pour toi » de mes abonnés, « relayé par » moi.
public protocol RelayRepository: Sendable {
    /// Ce que j'ai relayé, le plus récent d'abord.
    func relayedIDs() async throws -> [String]
    func relay(workID: String) async throws
    func unrelay(workID: String) async throws
}
