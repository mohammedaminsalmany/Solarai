// Solar for macOS 6.0.0 — App Lock PIN: salted PBKDF2-HMAC-SHA256 (CommonCrypto), never stored in
// plain text. Parity with Solar for Windows 6.0.0 AppLock.cs.
import Foundation
import CommonCrypto
import CryptoKit
import Security

public enum AppLock {
    public static let iterations: UInt32 = 12_000

    private static let pinRx = RegexBox("^\\d{4,8}$")

    public static func isValidPin(_ pin: String?) -> Bool {
        guard let pin = pin, !pin.isEmpty else { return false }
        return pinRx.matches(pin)
    }

    public static func createPin(_ pin: String) -> (hash: String, salt: String)? {
        guard isValidPin(pin) else { return nil }
        var saltBytes = [UInt8](repeating: 0, count: 16)
        let status = SecRandomCopyBytes(kSecRandomDefault, saltBytes.count, &saltBytes)
        if status != errSecSuccess {
            for i in 0..<saltBytes.count { saltBytes[i] = UInt8.random(in: 0...255) }
        }
        let saltData = Data(saltBytes)
        let hash = derive(pin: pin, salt: saltData)
        return (hash.base64EncodedString(), saltData.base64EncodedString())
    }

    public static func verifyPin(_ pin: String?, hashBase64: String?, saltBase64: String?) -> Bool {
        guard let pin = pin, !pin.isEmpty,
              let hashBase64 = hashBase64, !hashBase64.isEmpty,
              let saltBase64 = saltBase64, !saltBase64.isEmpty,
              let salt = Data(base64Encoded: saltBase64),
              let expected = Data(base64Encoded: hashBase64) else { return false }
        let actual = derive(pin: pin, salt: salt)
        return constantTimeEquals(expected, actual)
    }

    private static func derive(pin: String, salt: Data) -> Data {
        let pinData = Data(pin.utf8)
        var derived = [UInt8](repeating: 0, count: 32)
        let status: Int32 = pinData.withUnsafeBytes { pinPtr in
            salt.withUnsafeBytes { saltPtr in
                CCKeyDerivationPBKDF(
                    CCPBKDFAlgorithm(kCCPBKDF2),
                    pinPtr.bindMemory(to: Int8.self).baseAddress,
                    pinData.count,
                    saltPtr.bindMemory(to: UInt8.self).baseAddress,
                    salt.count,
                    CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256),
                    iterations,
                    &derived,
                    derived.count
                )
            }
        }
        if status != kCCSuccess {
            // CryptoKit fallback (HKDF over SHA-256) — only reached if CommonCrypto is unavailable.
            let key = SymmetricKey(data: pinData + salt)
            return Data(HKDF<SHA256>.deriveKey(inputKeyMaterial: key, info: Data("solar-applock".utf8), outputByteCount: 32))
        }
        return Data(derived)
    }

    private static func constantTimeEquals(_ a: Data, _ b: Data) -> Bool {
        guard a.count == b.count else { return false }
        var diff: UInt8 = 0
        for i in 0..<a.count { diff |= a[i] ^ b[i] }
        return diff == 0
    }
}
