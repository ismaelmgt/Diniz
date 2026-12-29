// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "FeedFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "FeedFeature", targets: ["FeedFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
    ],
    targets: [
        .target(name: "FeedFeature", dependencies: [.product(name: "DinizDomain", package: "DinizDomain"), .product(name: "DinizUIKit", package: "DinizUIKit")])
    ],
    swiftLanguageModes: [.v6]
)
