import Darwin
import Foundation
import Security
import Shared
import Synchronization

nonisolated final class RhythmetaKeychain: RhythmetaSecretStore {
    private let service = "org.rhythmeta.chunithmd.account"
    private func query(_ key: String) -> [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: key]
    }
    func read(key: String) throws -> StoredSecret {
        var request = query(key)
        request[kSecReturnData as String] = true; request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return StoredSecret(value: nil) }
        guard status == errSecSuccess, let data = result as? Data else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
        return StoredSecret(value: String(data: data, encoding: .utf8))
    }
    func write(key: String, value: String?) throws {
        let request = query(key)
        guard let value else {
            let status = SecItemDelete(request as CFDictionary)
            guard status == errSecSuccess || status == errSecItemNotFound else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
            return
        }
        let attributes: [String: Any] = [kSecValueData as String: Data(value.utf8), kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(request as CFDictionary, attributes as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(request.merging(attributes) { _, new in new } as CFDictionary, nil) }
        guard status == errSecSuccess else { throw NSError(domain: NSOSStatusErrorDomain, code: Int(status)) }
    }
}

nonisolated final class RhythmetaSnapshotFiles: SnapshotFiles {
    private static let generation = Mutex<UInt64>(0)
    private let directory = URL.applicationSupportDirectory.appending(path: "RhythmetaPersonal", directoryHint: .isDirectory)

    private func url(_ name: String) throws -> URL {
        guard ["personal.pb.gz", "restore-pending.pb.gz"].contains(name) else { throw CocoaError(.fileReadInvalidFileName) }
        return directory.appending(path: name)
    }

    func read(name: String) throws -> SnapshotFile {
        let source = try url(name)
        guard FileManager.default.fileExists(atPath: source.path) else { return SnapshotFile(bytes: nil) }
        let size = try source.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
        guard size <= 64 * 1024 * 1024 else { throw CocoaError(.fileReadCorruptFile) }
        let data = try Data(contentsOf: source)
        let bytes = KotlinByteArray(size: Int32(data.count))
        for (index, byte) in data.enumerated() { bytes.set(index: Int32(index), value: Int8(bitPattern: byte)) }
        return SnapshotFile(bytes: bytes)
    }

    func write(name: String, bytes: KotlinByteArray) throws {
        let target = try url(name)
        let data = snapshotData(bytes)
        try Self.generation.withLock { generation in
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var excluded = directory; var values = URLResourceValues(); values.isExcludedFromBackup = true
            try excluded.setResourceValues(values)
            try data.write(to: target, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            generation &+= 1
        }
    }

    func delete(name: String) throws {
        let target = try url(name)
        try Self.generation.withLock { generation in
            if FileManager.default.fileExists(atPath: target.path) {
                try FileManager.default.removeItem(at: target)
                generation &+= 1
            }
        }
    }

    func snapshotGeneration() -> UInt64 {
        Self.generation.withLock { $0 }
    }

    func stageProfileSwitch(_ bytes: KotlinByteArray) throws -> URL {
        let stagingDirectory = try FileManager.default.url(
            for: .itemReplacementDirectory, in: .userDomainMask, appropriateFor: url("personal.pb.gz"), create: true
        )
        let staged = stagingDirectory.appending(path: "personal.pb.gz")
        do {
            try snapshotData(bytes).write(to: staged, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
            return staged
        } catch {
            try? FileManager.default.removeItem(at: stagingDirectory)
            throw error
        }
    }

    /// Runs on the main actor, alongside existing synchronous read-modify-write calls.
    @MainActor func commitProfileSwitch(_ staged: URL, replacing generation: UInt64) throws -> Bool {
        let target = try url("personal.pb.gz")
        let rollback = try url("restore-pending.pb.gz")
        return try Self.generation.withLockIfAvailable { current in
            guard !FileManager.default.fileExists(atPath: rollback.path) else {
                throw NSError(domain: NSCocoaErrorDomain, code: CocoaError.fileWriteUnknown.rawValue,
                              userInfo: [NSLocalizedDescriptionKey: tr("正在恢复备份，请稍后再试")])
            }
            guard current == generation else { return false }
            guard rename(staged.path, target.path) == 0 else {
                throw NSError(domain: NSPOSIXErrorDomain, code: Int(errno))
            }
            current &+= 1
            return true
        } ?? false
    }

    private func snapshotData(_ bytes: KotlinByteArray) -> Data {
        Data((0..<Int(bytes.size)).map { UInt8(bitPattern: bytes.get(index: Int32($0))) })
    }
}
