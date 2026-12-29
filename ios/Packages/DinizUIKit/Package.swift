// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "DinizUIKit",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "DinizUIKit", targets: ["DinizUIKit"])],
    dependencies: [
        .package(path: "../DinizDomain"),
    ],
    targets: [
        .target(
            name: "DinizUIKit",
            dependencies: [.product(name: "DinizDomain", package: "DinizDomain")],
            resources: [.copy("Resources/Fonts")]
        )
    ],
    swiftLanguageModes: [.v6]
)
