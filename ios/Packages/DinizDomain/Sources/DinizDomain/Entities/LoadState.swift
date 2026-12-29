/// État de chargement d'une donnée distante.
public enum LoadState: Equatable, Sendable {
    case idle
    case loading
    case loaded
    case failed
}
