import Foundation
import FirebaseFirestore

/// Puentes pequeños para las APIs callback de Firebase. Mantienen los
/// repositorios en async/await sin añadir dependencias externas.
enum FirebaseAsync {
    static func write(_ operation: (@escaping (Error?) -> Void) -> Void) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            operation { error in
                if let error { continuation.resume(throwing: error) }
                else { continuation.resume() }
            }
        }
    }

    static func value<T>(_ operation: (@escaping (T?, Error?) -> Void) -> Void) async throws -> T {
        try await withCheckedThrowingContinuation { continuation in
            operation { value, error in
                if let error { continuation.resume(throwing: error) }
                else if let value { continuation.resume(returning: value) }
                else { continuation.resume(throwing: FirebaseRepositoryError.missingValue) }
            }
        }
    }
}

enum FirebaseRepositoryError: LocalizedError {
    case unauthenticated
    case invalidInput(String)
    case missingValue
    /// VIVID_WORKER_URL no configurada en el build (antes: fatalError/crash).
    case workerNotConfigured
    /// El Worker respondió con error; se conserva el status para decidir
    /// reintentos (401) o rechazos definitivos (403 cuota / 413 tamaño).
    case workerHttp(status: Int, message: String)

    var errorDescription: String? {
        switch self {
        case .unauthenticated: return "Necesitas iniciar sesión para realizar esta acción."
        case .invalidInput(let message): return message
        case .missingValue: return "Firebase no devolvió el resultado esperado."
        case .workerNotConfigured:
            return "VIVID_WORKER_URL no está configurada. Configúrala al compilar la app iOS."
        case .workerHttp(_, let message): return message
        }
    }
}

extension DocumentReference {
    func setDataAsync(_ data: [String: Any], merge: Bool = false) async throws {
        try await FirebaseAsync.write { completion in setData(data, merge: merge, completion: completion) }
    }

    func updateDataAsync(_ fields: [AnyHashable: Any]) async throws {
        try await FirebaseAsync.write { completion in updateData(fields, completion: completion) }
    }

    func deleteAsync() async throws {
        try await FirebaseAsync.write { completion in delete(completion: completion) }
    }
}

extension WriteBatch {
    func commitAsync() async throws {
        try await FirebaseAsync.write { completion in commit(completion: completion) }
    }
}
