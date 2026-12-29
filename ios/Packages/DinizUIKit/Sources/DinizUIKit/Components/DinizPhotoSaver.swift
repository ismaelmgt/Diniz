import Foundation
import Photos

/// Enregistre un média reçu (une photo d'une discussion) dans la photothèque, en pleine qualité.
public enum DinizPhotoSaver {
    /// - Returns: `true` si la photo est enregistrée ; `false` si l'accès est refusé ou le téléchargement échoue.
    public static func save(_ url: URL) async -> Bool {
        let status = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        guard status == .authorized || status == .limited else { return false }
        guard let (data, _) = try? await URLSession.shared.data(from: url) else { return false }
        do {
            try await PHPhotoLibrary.shared().performChanges {
                PHAssetCreationRequest.forAsset().addResource(with: .photo, data: data, options: nil)
            }
            return true
        } catch {
            return false
        }
    }
}
