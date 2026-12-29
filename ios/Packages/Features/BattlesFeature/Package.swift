// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "BattlesFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "BattlesFeature", targets: ["BattlesFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
    ],
    targets: [
        .target(name: "BattlesFeature", dependencies: [.product(name: "DinizDomain", package: "DinizDomain"), .product(name: "DinizUIKit", package: "DinizUIKit")])
    ],
    swiftLanguageModes: [.v6]
)
