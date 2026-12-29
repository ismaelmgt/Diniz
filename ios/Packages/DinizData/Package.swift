// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "DinizData",
    platforms: [.iOS("26.0"), .macOS(.v14)],
    products: [.library(name: "DinizData", targets: ["DinizData"])],
    dependencies: [
        .package(path: "../DinizDomain"),
        .package(path: "../DinizNetwork"),
    ],
    targets: [
        .target(
            name: "DinizData",
            dependencies: [
                .product(name: "DinizDomain", package: "DinizDomain"),
                .product(name: "DinizNetwork", package: "DinizNetwork"),
            ]
        )
    ],
    swiftLanguageModes: [.v6]
)
