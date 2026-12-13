import Foundation
import FirebaseAuth

/// Equivalente iOS de `PushSender` (Android/WorkManager).
///
/// Tras confirmar la acción en Firestore, avisa al Cloudflare Worker
/// (POST /notify) para que valide y entregue el push FCM/APNs. El envío es
/// fire-and-forget con reintentos en memoria: un fallo aquí NUNCA debe
/// revertir ni bloquear la acción del usuario (un like ya guardado no se
/// deshace porque el Worker estuviera caído unos segundos).
///
/// Limitación conocida frente a Android: sin WorkManager, si el sistema
/// mata la app antes del reintento, el aviso se pierde. El Worker además
/// deduplica por evento, así que un reintento tardío es seguro.
final class PushNotificationSender: @unchecked Sendable {
    private let workerBaseURL: URL?
    private let auth: Auth
    private let session: URLSession
    private let maxAttempts = 3

    init(
        workerBaseURL: URL? = nil,
        auth: Auth = Auth.auth(),
        session: URLSession = .shared
    ) {
        let configuredURL = workerBaseURL
            ?? URL(string: Bundle.main.object(forInfoDictionaryKey: "VIVID_WORKER_URL") as? String ?? "")
        self.workerBaseURL = configuredURL.flatMap { $0.scheme == "https" ? $0 : nil }
        self.auth = auth
        self.session = session
    }

    func reelLike(reelId: String) {
        enqueue(["type": "reel_like", "reelId": reelId])
    }

    func reelComment(reelId: String, commentId: String) {
        enqueue(["type": "reel_comment", "reelId": reelId, "commentId": commentId])
    }

    func postLike(postId: String) {
        enqueue(["type": "post_like", "postId": postId])
    }

    func postComment(postId: String, commentId: String) {
        enqueue(["type": "post_comment", "postId": postId, "commentId": commentId])
    }

    func newFollower(targetUid: String) {
        enqueue(["type": "new_follower", "targetUid": targetUid])
    }

    func followRequest(targetUid: String) {
        enqueue(["type": "follow_request", "targetUid": targetUid])
    }

    func message(chatId: String, messageId: String) {
        enqueue(["type": "message", "chatId": chatId, "messageId": messageId])
    }

    private func enqueue(_ payload: [String: String]) {
        guard let workerBaseURL else {
            NSLog("[Vivid] VIVID_WORKER_URL no configurada; no se encola push %@", payload["type"] ?? "?")
            return
        }
        guard auth.currentUser != nil else { return }
        // Captura solo el payload y la URL (Sendable); auth/session se usan
        // vía self, que es @unchecked Sendable (Firebase Auth es thread-safe).
        Task { [self] in
            await send(payload, workerBaseURL: workerBaseURL)
        }
    }

    private func send(_ payload: [String: String], workerBaseURL: URL) async {
        var forceRefresh = false
        var refreshed = false
        for attempt in 1...maxAttempts {
            guard let user = auth.currentUser else { return }
            do {
                let token = try await idToken(for: user, forceRefresh: forceRefresh)
                var request = URLRequest(url: workerBaseURL.appendingPathComponent("notify"))
                request.httpMethod = "POST"
                request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
                request.setValue("application/json", forHTTPHeaderField: "Content-Type")
                request.timeoutInterval = 20
                request.httpBody = try JSONSerialization.data(withJSONObject: payload)
                let (_, response) = try await session.data(for: request)
                guard let http = response as? HTTPURLResponse else { return }
                switch http.statusCode {
                case 200..<300:
                    return
                case 401 where !refreshed:
                    refreshed = true
                    forceRefresh = true
                    continue
                case 408, 429, 500...599:
                    if attempt >= maxAttempts {
                        NSLog("[Vivid] /notify respondió %ld tras %d intentos para %@", http.statusCode, attempt, payload["type"] ?? "?")
                        return
                    }
                    try? await Task.sleep(nanoseconds: UInt64(attempt) * 1_000_000_000)
                    continue
                default:
                    NSLog("[Vivid] /notify respondió %ld para %@", http.statusCode, payload["type"] ?? "?")
                    return
                }
            } catch {
                if attempt >= maxAttempts {
                    NSLog("[Vivid] Error enviando push (%@): %@", payload["type"] ?? "?", String(describing: error))
                    return
                }
                try? await Task.sleep(nanoseconds: UInt64(attempt) * 1_000_000_000)
            }
        }
    }

    private func idToken(for user: User, forceRefresh: Bool) async throws -> String {
        try await withCheckedThrowingContinuation { continuation in
            user.getIDTokenForcingRefresh(forceRefresh) { token, error in
                if let error { continuation.resume(throwing: error) }
                else if let token { continuation.resume(returning: token) }
                else { continuation.resume(throwing: FirebaseRepositoryError.missingValue) }
            }
        }
    }
}
