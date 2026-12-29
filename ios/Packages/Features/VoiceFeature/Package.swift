// swift-tools-version: 6.0
import PackageDescription

/// Les appels audio à deux : CallKit, PushKit, WebRTC de téléphone à téléphone, chiffrés de bout en bout
/// (X25519 + ML-KEM-768). Le protocole est commun à l'iPhone, à Android et au serveur (module `voice`).
let package = Package(
    name: "VoiceFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "VoiceFeature", targets: ["VoiceFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
        // Dépendance validée : la version stable publiée depuis au moins deux semaines (157.0.0, le 5 nov. 2026).
        .package(url: "https://github.com/stasel/WebRTC", exact: "157.0.0"),
    ],
    targets: [
        .target(
            name: "VoiceFeature",
            dependencies: [
                .product(name: "DinizDomain", package: "DinizDomain"),
                .product(name: "DinizUIKit", package: "DinizUIKit"),
                .product(name: "WebRTC", package: "WebRTC"),
            ]
        )
    ],
    swiftLanguageModes: [.v6]
)
