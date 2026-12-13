import Foundation
import FirebaseAuth
import FirebaseFirestore
import FirebaseMessaging
import UserNotifications
import UIKit

/// Registra el token APNs/FCM bajo `/users/{uid}/fcmTokens/{token}`, la misma
/// ruta que Android y el worker de notificaciones ya utilizan.
final class PushNotificationService: NSObject, MessagingDelegate, UNUserNotificationCenterDelegate {
    static let shared = PushNotificationService()

    private override init() { super.init() }

    func configure() {
        Messaging.messaging().delegate = self
        UNUserNotificationCenter.current().delegate = self
    }

    func requestPermissionAndRegister() async {
        let center = UNUserNotificationCenter.current()
        let granted = (try? await center.requestAuthorization(options: [.alert, .badge, .sound])) ?? false
        guard granted else { return }
        await MainActor.run { UIApplication.shared.registerForRemoteNotifications() }
    }

    func registerCurrentToken() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        Messaging.messaging().token { token, error in
            guard error == nil, let token else { return }
            Firestore.firestore().collection("users").document(uid).collection("fcmTokens").document(token).setData([
                "createdAt": Int64(Date().timeIntervalSince1970 * 1_000), "platform": "ios", "appVersion": Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "unknown"
            ], merge: true)
        }
    }

    func unregisterCurrentToken(for uid: String) {
        Messaging.messaging().token { token, _ in
            guard let token else { return }
            Firestore.firestore().collection("users").document(uid).collection("fcmTokens").document(token).delete()
        }
    }

    func messaging(_ messaging: Messaging, didReceiveRegistrationToken fcmToken: String?) { registerCurrentToken() }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .sound, .badge] }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse) async {
        let data = response.notification.request.content.userInfo
        // Payload real del Worker (index.js → resolveAndValidateEvent):
        //   type: reel_like | reel_comment | post_like | post_comment |
        //         new_follower | follow_request | message
        //   ids:  reelId | postId | chatId | fromUserId (+ title/body)
        // Antes se leían claves legacy (targetId/like/follow) que el Worker
        // nunca envía, así que el tap abría destinos vacíos. Se mantienen
        // los alias antiguos por compatibilidad con pushes ya en vuelo.
        let type = (data["type"] as? String) ?? ""
        func id(_ keys: String...) -> String {
            for key in keys {
                if let value = data[key] as? String, !value.isEmpty { return value }
            }
            return ""
        }
        let reelId = id("reelId", "targetId")
        let postId = id("postId", "targetId")
        let chatId = id("chatId", "targetId")
        let profileId = id("fromUserId", "targetId", "userId")
        await MainActor.run {
            switch type {
            case "new_follower", "follow_request", "follow", "profile":
                guard !profileId.isEmpty else { break }
                NotificationCenter.default.post(name: .vividDeepLink, object: AppState.DeepLink.profile(profileId))
            case "message", "story_reply":
                guard !chatId.isEmpty else { break }
                NotificationCenter.default.post(name: .vividDeepLink, object: AppState.DeepLink.chat(chatId))
            case "post_like", "post_comment", "comment", "like", "post":
                guard !postId.isEmpty else { break }
                NotificationCenter.default.post(name: .vividDeepLink, object: AppState.DeepLink.post(postId))
            case "reel_like", "reel_comment", "reel":
                guard !reelId.isEmpty else { break }
                NotificationCenter.default.post(name: .vividDeepLink, object: AppState.DeepLink.reel(reelId))
            default:
                break
            }
        }
    }
}

extension Notification.Name {
    static let vividDeepLink = Notification.Name("vividDeepLink")
}
