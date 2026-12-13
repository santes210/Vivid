import CryptoKit
import Foundation
import FirebaseAuth

struct UploadedMedia: Equatable {
    let url: String
    let storageKey: String
    let contentType: String
}

/// Cliente del mismo broker Cloudflare → Backblaze B2 que utiliza Android.
/// No usa Firebase Storage y nunca expone credenciales B2: autentica cada
/// petición al Worker con el ID token del usuario de Firebase.
///
/// Misma resiliencia que WorkerStorageProvider (Android):
///  - Sin VIVID_WORKER_URL: error controlado (.workerNotConfigured), nunca
///    fatalError. La app sigue funcionando vía Firestore; solo falla storage.
///  - 401: una vez, fuerza refresh del ID token y repite la petición.
///  - 408/429/5xx y errores de red: hasta 2 reintentos con backoff.
///  - storage/complete es best-effort salvo 403/413 (cuota/tamaño), igual
///    que en Android: el archivo ya está en B2, no se da por fallida la
///    subida por un fallo transitorio al registrar la cuota.
final class MediaStorageRepository {
    private let workerBaseURL: URL?
    private let auth: Auth
    private let session: URLSession

    init(workerBaseURL: URL? = nil, auth: Auth = Auth.auth(), session: URLSession = .shared) {
        let configuredURL = workerBaseURL
            ?? URL(string: Bundle.main.object(forInfoDictionaryKey: "VIVID_WORKER_URL") as? String ?? "")
        // Solo exigimos https cuando hay URL; si falta, se conserva nil y
        // workerRequest lanzará .workerNotConfigured al usarse (no al init).
        self.workerBaseURL = configuredURL.flatMap { $0.scheme == "https" ? $0 : nil }
        self.auth = auth
        self.session = session
    }

    func upload(localURL: URL, path: String, contentType: String? = nil) async throws -> UploadedMedia {
        guard !path.isEmpty else { throw FirebaseRepositoryError.invalidInput("La ruta remota está vacía.") }
        let size = try fileSize(localURL)
        guard size > 0 else { throw FirebaseRepositoryError.invalidInput("El archivo está vacío.") }
        let type = contentType ?? Self.contentType(for: localURL)

        let ticket = try await workerRequest(path: "storage/upload-url", body: ["key": path, "contentType": type, "sizeBytes": size])
        guard let uploadURLString = ticket["uploadUrl"] as? String,
              let uploadURL = URL(string: uploadURLString),
              let uploadToken = ticket["uploadAuthToken"] as? String else {
            throw FirebaseRepositoryError.missingValue
        }
        let remoteKey = (ticket["remoteKey"] as? String).flatMap { $0.isEmpty ? nil : $0 } ?? path
        let sha1 = try sha1Hex(of: localURL)
        var request = URLRequest(url: uploadURL)
        request.httpMethod = "POST"
        request.setValue(uploadToken, forHTTPHeaderField: "Authorization")
        request.setValue(Self.b2EncodedFileName(remoteKey), forHTTPHeaderField: "X-Bz-File-Name")
        request.setValue(type, forHTTPHeaderField: "Content-Type")
        request.setValue(sha1, forHTTPHeaderField: "X-Bz-Content-Sha1")
        // Subir un vídeo puede tardar minutos: mismo techo que el
        // writeTimeout de 10 min de OkHttp en Android.
        request.timeoutInterval = 600
        let (_, response) = try await session.upload(for: request, fromFile: localURL)
        guard let http = response as? HTTPURLResponse, 200..<300 ~= http.statusCode else {
            let status = (response as? HTTPURLResponse)?.statusCode ?? -1
            throw FirebaseRepositoryError.workerHttp(status: status, message: "Backblaze rechazó la subida (\(status)).")
        }

        // Registra cuota/tamaño real en el Worker antes de publicar metadata.
        // Best-effort como en Android, salvo cuota (403) o tamaño (413):
        // en esos casos el archivo sobra en B2 y hay que borrarlo.
        do {
            _ = try await workerRequest(path: "storage/complete", body: ["key": remoteKey, "uploadId": "\(sha1):\(size)", "sizeBytes": size, "contentType": type])
        } catch let error as FirebaseRepositoryError {
            switch error {
            case .workerHttp(let status, _) where status == 403 || status == 413:
                try? await delete(path: remoteKey)
                throw error
            default:
                NSLog("[Vivid] storage/complete best-effort falló: %@", error.localizedDescription)
            }
        }
        let signed = try await workerRequest(path: "storage/sign", body: ["key": remoteKey, "ttlSec": 604_800])
        guard let signedURL = signed["signedUrl"] as? String, !signedURL.isEmpty else { throw FirebaseRepositoryError.missingValue }
        return UploadedMedia(url: signedURL, storageKey: remoteKey, contentType: type)
    }

    func signedDownloadURL(for path: String, ttlSeconds: Int = 604_800) async throws -> String {
        let result = try await workerRequest(path: "storage/sign", body: ["key": path, "ttlSec": min(max(ttlSeconds, 1), 604_800)])
        guard let url = result["signedUrl"] as? String else { throw FirebaseRepositoryError.missingValue }
        return url
    }

    func delete(path: String) async throws {
        guard !path.isEmpty else { return }
        _ = try await workerRequest(path: "storage/delete", body: ["key": path])
    }

    private func workerRequest(path: String, body: [String: Any]) async throws -> [String: Any] {
        guard let workerBaseURL else { throw FirebaseRepositoryError.workerNotConfigured }
        var forceRefresh = false
        var refreshed = false
        var transientFailures = 0

        while true {
            if Task.isCancelled { throw CancellationError() }
            let token = try await idToken(forceRefresh: forceRefresh)
            let endpoint = workerBaseURL.appendingPathComponent(path)
            var request = URLRequest(url: endpoint)
            request.httpMethod = "POST"
            request.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.timeoutInterval = 30
            request.httpBody = try JSONSerialization.data(withJSONObject: body)

            let data: Data
            let response: URLResponse
            do {
                (data, response) = try await session.data(for: request)
            } catch let error as URLError {
                // Sin conexión/timeout del Worker: mismo backoff que Android.
                guard transientFailures < 2 else { throw error }
                transientFailures += 1
                try await Task.sleep(nanoseconds: UInt64(backoffSeconds(transientFailures) * 1_000_000_000))
                continue
            }
            guard let http = response as? HTTPURLResponse else { throw FirebaseRepositoryError.missingValue }
            let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]

            if http.statusCode == 401 && !refreshed {
                // ID token caducado: se renueva una vez y se repite. Seguro en
                // todas las rutas storage (son tickets/metadatos, no bytes).
                refreshed = true
                forceRefresh = true
                continue
            }
            if 200..<300 ~= http.statusCode { return json }

            let message = (json["error"] as? String) ?? "El Worker de almacenamiento no respondió correctamente (\(http.statusCode))."
            if Self.transientStatusCodes.contains(http.statusCode), transientFailures < 2 {
                transientFailures += 1
                try await Task.sleep(nanoseconds: UInt64(backoffSeconds(transientFailures) * 1_000_000_000))
                continue
            }
            throw FirebaseRepositoryError.workerHttp(status: http.statusCode, message: message)
        }
    }

    private func idToken(forceRefresh: Bool = false) async throws -> String {
        guard let user = auth.currentUser else { throw FirebaseRepositoryError.unauthenticated }
        return try await withCheckedThrowingContinuation { continuation in
            user.getIDTokenForcingRefresh(forceRefresh) { token, error in
                if let error { continuation.resume(throwing: error) }
                else if let token { continuation.resume(returning: token) }
                else { continuation.resume(throwing: FirebaseRepositoryError.missingValue) }
            }
        }
    }

    private func backoffSeconds(_ failure: Int) -> Double {
        // 0,5 s tras el 1er fallo transitorio, 1,5 s tras el 2º (como Android:
        // 500 ms * 2^(n-1) con un mínimo creciente; aquí 0.5 / 1.5 explícito).
        failure <= 1 ? 0.5 : 1.5
    }

    private func fileSize(_ url: URL) throws -> Int { try url.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0 }

    private func sha1Hex(of url: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var hash = Insecure.SHA1()
        while true {
            let data = try handle.read(upToCount: 1_048_576) ?? Data()
            if data.isEmpty { break }
            hash.update(data: data)
        }
        return hash.finalize().map { String(format: "%02x", $0) }.joined()
    }

    private static func b2EncodedFileName(_ key: String) -> String {
        key.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: "-._~"))) ?? key
    }

    private static let transientStatusCodes: Set<Int> = [408, 429, 500, 502, 503, 504]

    static func contentType(for url: URL) -> String {
        switch url.pathExtension.lowercased() {
        case "jpg", "jpeg": return "image/jpeg"
        case "png": return "image/png"
        case "webp": return "image/webp"
        case "gif": return "image/gif"
        case "mp4": return "video/mp4"
        case "m4a": return "audio/mp4"
        case "mp3": return "audio/mpeg"
        case "aac": return "audio/aac"
        case "ogg": return "audio/ogg"
        case "wav": return "audio/wav"
        default: return "application/octet-stream"
        }
    }
}
