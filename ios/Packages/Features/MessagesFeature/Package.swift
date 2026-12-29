// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "MessagesFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "MessagesFeature", targets: ["MessagesFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
    ],
    targets: [
        .target(
            name: "MessagesFeature",
            dependencies: [.product(name: "DinizDomain", package: "DinizDomain"), .product(name: "DinizUIKit", package: "DinizUIKit")],
            // La liste des émojis du panneau de réactions (tools/gen_emojis.py).
            resources: [.copy("Resources/emojis.json")]
        )
    ],
    swiftLanguageModes: [.v6]
)
