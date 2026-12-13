import SwiftUI
import FirebaseCore
import FirebaseMessaging
import UIKit

final class VividAppDelegate: NSObject, UIApplicationDelegate {
    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        FirebaseApp.configure()
        PushNotificationService.shared.configure()
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        Messaging.messaging().apnsToken = deviceToken
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        // Sin entitlement aps-environment o sin firma válida APNs rechaza el
        // registro: los pushes nunca llegarán, pero la app no debe crashear.
        NSLog("[Vivid] Registro APNs falló: %@", error.localizedDescription)
    }
}

@main
struct VividApp: App {
    @UIApplicationDelegateAdaptor(VividAppDelegate.self) private var appDelegate
    @StateObject private var appState = AppState()

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(appState)
                .preferredColorScheme(.dark)
                .task { await appState.restoreSession() }
        }
    }
}
