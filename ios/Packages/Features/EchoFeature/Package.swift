// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "EchoFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "EchoFeature", targets: ["EchoFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
    ],
    targets: [
        .target(name: "EchoFeature", dependencies: [.product(name: "DinizDomain", package: "DinizDomain"), .product(name: "DinizUIKit", package: "DinizUIKit")])
    ],
    swiftLanguageModes: [.v6]
)
