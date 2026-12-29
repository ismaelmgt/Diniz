/// Erreur d'accès aux données. Le message affiché à l'utilisateur est choisi par le ViewModel.
public enum RepositoryError: Error, Equatable {
    case unexpectedStatus(Int)
}
