import Foundation
import Security
import CryptoKit

// Only encrypted session files leave the login keychain boundary on disk.
func key(create: Bool) -> SymmetricKey {
    let item: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "io.github.sondrel-x.vesper",
        kSecAttrAccount as String: "local-session-key-v1"
    ]
    var query = item
    query[kSecReturnData as String] = true
    var result: CFTypeRef?
    let status = SecItemCopyMatching(query as CFDictionary, &result)
    if status == errSecSuccess, let data = result as? Data, data.count == 32 {
        return SymmetricKey(data: data)
    }
    guard create && status == errSecItemNotFound else { exit(1) }
    let secret = SymmetricKey(size: .bits256)
    var record = item
    record[kSecValueData as String] = secret.withUnsafeBytes { Data($0) }
    let saved = SecItemAdd(record as CFDictionary, nil)
    if saved == errSecDuplicateItem { return key(create: false) }
    guard saved == errSecSuccess else { exit(1) }
    return secret
}

let input = FileHandle.standardInput.readDataToEndOfFile()
do {
    let output: Data
    switch CommandLine.arguments.last {
    case "--protect":
        guard let sealed = try AES.GCM.seal(input, using: key(create: true)).combined else { exit(1) }
        output = sealed
    case "--unprotect":
        output = try AES.GCM.open(AES.GCM.SealedBox(combined: input), using: key(create: false))
    default: exit(2)
    }
    FileHandle.standardOutput.write(output)
} catch { exit(1) }
