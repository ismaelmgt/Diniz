import DinizDomain
import DinizNetwork

public struct AuraRepositoryLive: AuraRepository {
    private let client: Client
    public init(client: Client) { self.client = client }

    public func mine(workID: String) async throws -> MyWorkAura {
        try await mapUnavailable {
            switch try await client.getMyWorkAura(path: .init(contentId: workID)) {
            case .ok(let response): return MyWorkAura(try response.body.json)
            case .unauthorized: throw DinizFailure.notSignedIn
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func setMine(workID: String, points: Int, watchedRatio: Double) async throws -> AuraGiftResult {
        try await mapUnavailable {
            let output = try await client.setMyWorkAura(
                path: .init(contentId: workID),
                body: .json(.init(points: points, watchedRatio: watchedRatio))
            )
            switch output {
            case .ok(let response):
                let gift = try response.body.json
                return AuraGiftResult(aura: WorkAura(gift.content), mine: MyWorkAura(gift.mine))
            case .unauthorized: throw DinizFailure.notSignedIn
            case .forbidden(let response): throw DinizFailure.rejected(try response.body.json.message)
            case .notFound(let response): throw DinizFailure.rejected(try response.body.json.message)
            default: throw DinizFailure.unavailable
            }
        }
    }

    public func creatorAura(accountID: String) async throws -> [DomainAura] {
        try await mapUnavailable {
            switch try await client.getCreatorAura(path: .init(accountId: accountID)) {
            case .ok(let response):
                return try response.body.json.domains.map(DomainAura.init)
            default: throw DinizFailure.unavailable
            }
        }
    }
}
