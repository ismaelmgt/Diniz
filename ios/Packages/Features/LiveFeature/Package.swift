// swift-tools-version: 6.0
import PackageDescription

/// Les directs : l'artiste filme son atelier, ses abonnés regardent (sans commentaires). La vidéo passe par LiveKit
/// (serveur sur la machine du serveur). Comme les appels, ce paquet n'entre pas dans une version App Store tant que la démarche
/// réglementaire n'est pas terminée (WebRTC chiffre avec ses propres algorithmes) : l'app ne le lie qu'avec `DINIZ_LIVE`.
let package = Package(
    name: "LiveFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "LiveFeature", targets: ["LiveFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
        // Dépendance validée le 28 nov. 2026 : la version publiée depuis au moins deux semaines (2.19.0, le 27 oct.).
        .package(url: "https://github.com/livekit/client-sdk-swift", exact: "2.19.0"),
    ],
    targets: [
        .target(
            name: "LiveFeature",
            dependencies: [
                .product(name: "DinizDomain", package: "DinizDomain"),
                .product(name: "DinizUIKit", package: "DinizUIKit"),
                .product(name: "LiveKit", package: "client-sdk-swift"),
            ]
        )
    ],
    swiftLanguageModes: [.v6]
)
