// swift-tools-version:5.9
// The iOS Notification Service Extension (ios-notification-service/), as a Swift package an app's
// extension target adds from its channel branch, ios-extension-v{major}. See that folder's README.
import PackageDescription

let package = Package(
  name: "OptikpiPush",
  platforms: [.iOS(.v15)],
  products: [
    .library(name: "OptikpiNotificationService", targets: ["OptikpiNotificationService"])
  ],
  targets: [
    .target(
      name: "OptikpiNotificationService",
      path: "ios-notification-service",
      exclude: ["README.md"]
    )
  ]
)
