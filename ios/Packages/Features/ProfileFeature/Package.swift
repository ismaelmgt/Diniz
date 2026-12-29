// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "ProfileFeature",
    defaultLocalization: "fr",
    platforms: [.iOS("26.0")],
    products: [.library(name: "ProfileFeature", targets: ["ProfileFeature"])],
    dependencies: [
        .package(path: "../../DinizDomain"),
        .package(path: "../../DinizUIKit"),
    ],
    targets: [
        .target(name: "ProfileFeature", dependencies: [.product(name: "DinizDomain", package: "DinizDomain"), .product(name: "DinizUIKit", package: "DinizUIKit")])
    ],
    swiftLanguageModes: [.v6]
)
