import Foundation
import LocalAuthentication
import UIKit
import SwiftUI
import UniformTypeIdentifiers
import UserNotifications

private enum CompanionPrivacy {
    static let lock = "easycall.requireDeviceAuthentication"
    static let alerts = "easycall.showSenderNotifications"
    static var fa: Bool { EzcallLanguage.current == .fa }

    static func verify(_ context: LAContext) async -> Bool {
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: nil) else { return false }
        let reason = fa ? "برای دسترسی به ایزی‌کال هویت خود را تأیید کنید." : "Authenticate to access EasyCall."
        return (try? await context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason)) == true
    }
}

private struct WindowUnlockKey: EnvironmentKey {
    static let defaultValue = Binding.constant(false)
}

private extension EnvironmentValues {
    var windowUnlocked: Binding<Bool> {
        get { self[WindowUnlockKey.self] }
        set { self[WindowUnlockKey.self] = newValue }
    }
}

// Cover the whole window, including any presented sheet, before the system takes
// the app-switcher snapshot. This view has no effect on a system CallKit window.
private struct PrivacyCurtain: UIViewRepresentable {
    func makeUIView(context: Context) -> Observer { Observer() }
    func updateUIView(_ uiView: Observer, context: Context) {}

    final class Observer: UIView {
        private let cover = UIView()
        override func didMoveToWindow() {
            super.didMoveToWindow()
            let center = NotificationCenter.default
            center.removeObserver(self)
            cover.removeFromSuperview()
            guard let scene = window?.windowScene else { return }
            center.addObserver(self, selector: #selector(hideContents), name: UIScene.willDeactivateNotification, object: scene)
            center.addObserver(self, selector: #selector(showContents), name: UIScene.didActivateNotification, object: scene)
            if scene.activationState != .foregroundActive { hideContents() }
        }

        @objc private func hideContents() {
            guard let window else { return }
            cover.frame = window.bounds
            cover.backgroundColor = .systemBackground
            cover.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            window.addSubview(cover)
        }
        @objc private func showContents() { cover.removeFromSuperview() }
    }
}

/// A fresh authentication belongs to one window and one trip to the foreground.
/// CallKit and the connection service live outside this view.
struct ProtectedWindow<Content: View>: View {
    @AppStorage(CompanionPrivacy.lock) private var enabled = false
    @Environment(\.scenePhase) private var phase
    @State private var unlocked = false
    @State private var context: LAContext?
    @State private var failed = false
    let content: () -> Content

    var body: some View {
        Group {
            if enabled && !unlocked {
                VStack(spacing: 18) {
                    Image(systemName: "lock.fill").font(.largeTitle).accessibilityHidden(true)
                    Text(CompanionPrivacy.fa ? "ایزی‌کال قفل است" : "EasyCall is locked").font(.title2)
                    Button(CompanionPrivacy.fa ? "باز کردن قفل" : "Unlock", action: unlock)
                        .buttonStyle(.borderedProminent).disabled(context != nil)
                    if failed {
                        Text(CompanionPrivacy.fa ? "با رمز دستگاه دوباره امتحان کنید." : "Try again with your device passcode.")
                            .foregroundStyle(.secondary)
                    }
                }
                .padding()
                .task { if phase == .active { unlock() } }
            } else {
                content().privacySensitive(enabled).environment(\.windowUnlocked, $unlocked)
            }
        }
        .background { if enabled { PrivacyCurtain().allowsHitTesting(false) } }
        .onChange(of: phase) { value in
            if value == .background {
                context?.invalidate()
                context = nil
                unlocked = false
                failed = false
            } else if value == .active && !failed { unlock() }
        }
        .onChange(of: enabled) { on in
            if !on { unlocked = false; failed = false }
        }
    }

    private func unlock() {
        guard enabled, !unlocked, context == nil, phase == .active else { return }
        let auth = LAContext()
        context = auth
        failed = false
        Task { @MainActor in
            let ok = await CompanionPrivacy.verify(auth)
            guard context === auth, phase != .background else { return }
            context = nil
            unlocked = ok
            failed = !ok
        }
    }
}

struct AppLockSetting: View {
    @Environment(\.windowUnlocked) private var windowUnlocked
    @AppStorage(CompanionPrivacy.lock) private var enabled = false
    @State private var checking = false
    @State private var failed = false
    @Environment(\.scenePhase) private var phase

    var body: some View {
        Toggle(CompanionPrivacy.fa ? "قفل برنامه با بیومتریک یا رمز دستگاه" : "Require Face ID, Touch ID or passcode",
               isOn: Binding(get: { enabled }, set: { desired in
            guard !checking else { return }
            checking = true
            let auth = LAContext()
            Task { @MainActor in
                let ok = await CompanionPrivacy.verify(auth)
                checking = false
                if ok && phase != .background {
                    windowUnlocked.wrappedValue = desired
                    if desired { CompanionSession.clearNotices() }
                    enabled = desired
                } else { failed = true }
            }
        }))
        .disabled(checking)
        .alert(CompanionPrivacy.fa ? "تأیید هویت انجام نشد" : "Authentication failed", isPresented: $failed) {
            Button(CompanionPrivacy.fa ? "باشه" : "OK", role: .cancel) {}
        } message: {
            Text(CompanionPrivacy.fa ? "رمز دستگاه را بررسی کنید و دوباره امتحان کنید." : "Check your device passcode and try again.")
        }
        Text(CompanionPrivacy.fa ? "قفل پس از رفتن برنامه به پس‌زمینه فعال می‌شود. تماس‌های سیستمی، اعلان‌ها، ویجت‌ها و تکمیل خودکار مستقل هستند." :
            "Locks when EasyCall goes into the background. System calls, notifications, widgets and AutoFill remain available.")
            .font(.footnote).foregroundStyle(.secondary)
    }
}

enum CompanionNotifications {
    static var replyCategory: UNNotificationCategory {
        let reply = UNTextInputNotificationAction(identifier: "easycall-app-reply", title: ezText("Reply"),
            options: [.authenticationRequired], textInputButtonTitle: ezText("Send"), textInputPlaceholder: ezText("Reply"))
        return UNNotificationCategory(identifier: "easycall-mirror", actions: [reply], intentIdentifiers: [], options: [])
    }

    static func reportFailure() {
        let content = UNMutableNotificationContent()
        content.body = CompanionPrivacy.fa ? "پاسخ ارسال نشد. برنامهٔ مبدأ را بررسی کنید." : "Couldn't reply. Check the source app."
        let request = UNNotificationRequest(identifier: "easycall-mirror-failed", content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request, withCompletionHandler: nil)
    }
}

struct FilePacket: Encodable {
    let type: String
    let id: String
    var name: String?
    var bytes: Int?
    var alerts: Bool?
    var body: String?
}

private final class FileBuffer: @unchecked Sendable {
    // All writes and the final snapshot run on RecordingLanClient's serial queue.
    var data = Data()
}

@MainActor
final class CompanionSession: ObservableObject {
    nonisolated static let limit = 8 * 1024 * 1024
    struct Item {
        let id: String
        let name: String
        let bytes: Int
        let upload: Data?
        var accepted = false
    }
    @Published var ready = false
    @Published private(set) var item: Item?
    @Published private(set) var received: Data?
    @Published var result: Bool?
    var visible = false
    private var timeout: Task<Void, Never>?
    private var client: RecordingLanClient?
    private let sendPacket: (FilePacket) -> Bool

    init(send: @escaping (FilePacket) -> Bool) {
        sendPacket = send
    }

    func reply(id: String, text: String) {
        guard ready, UUID(uuidString: id)?.uuidString.lowercased() == id,
              UserDefaults.standard.bool(forKey: CompanionPrivacy.alerts),
              !UserDefaults.standard.bool(forKey: CompanionPrivacy.lock),
              !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty, text.utf16.count <= 1_000,
              sendPacket(FilePacket(type: "notice_reply", id: id, body: text)) else {
            CompanionNotifications.reportFailure()
            return
        }
    }

    func advertiseTools() {
        ready = sendPacket(FilePacket(type: "tools_ready", id: UUID().uuidString.lowercased(),
                                      alerts: UserDefaults.standard.bool(forKey: CompanionPrivacy.alerts)))
    }

    func disconnect() {
        ready = false
        interrupt()
    }

    func forget() {
        disconnect()
        finish(false)
        UserDefaults.standard.removeObject(forKey: CompanionPrivacy.alerts)
        Self.clearNotices()
    }

    static func clearNotices() {
        let center = UNUserNotificationCenter.current()
        center.getDeliveredNotifications { list in
            center.removeDeliveredNotifications(withIdentifiers: list.map(\.request.identifier).filter { $0.hasPrefix("easycall-mirror-") })
        }
    }

    func interrupt() {
        if item != nil && received == nil { finish(false) }
    }

    private func begin(_ item: Item) {
        result = nil
        self.item = item
        timeout = Task { [weak self] in
            do { try await Task.sleep(for: .seconds(90)) } catch { return }
            if self?.item?.id == item.id { self?.cancel() }
        }
    }

    func offer(_ data: Data, name: String) {
        guard ready, visible, item == nil, (1...Self.limit).contains(data.count) else { result = false; return }
        let id = UUID().uuidString.lowercased()
        let safe = Self.clean(name)
        begin(Item(id: id, name: safe, bytes: data.count, upload: data))
        if !sendPacket(FilePacket(type: "file_invite", id: id, name: safe, bytes: data.count)) { finish(false) }
    }

    func accept() {
        guard let entry = item, !entry.accepted, entry.upload == nil else { return }
        item?.accepted = true
        if !sendPacket(FilePacket(type: "file_accept", id: entry.id)) { finish(false) }
    }

    func cancel() {
        if let item, received == nil { _ = sendPacket(FilePacket(type: "file_cancel", id: item.id)) }
        finish(false)
    }

    func finish(_ ok: Bool) {
        timeout?.cancel()
        timeout = nil
        client?.cancel()
        client = nil
        item = nil
        received = nil
        result = ok
    }

    private static func clean(_ name: String) -> String {
        var excluded = CharacterSet.controlCharacters
        excluded.formUnion(CharacterSet(charactersIn: "/\\:"))
        let value = name.components(separatedBy: excluded).joined()
            .trimmingCharacters(in: CharacterSet(charactersIn: ". "))
        return value.isEmpty ? "file" : String(value.prefix(100))
    }

    func receive(_ packet: [String: Any]) {
        guard let type = packet["type"] as? String, let id = packet["id"] as? String,
              UUID(uuidString: id)?.uuidString.lowercased() == id else { return }
        if type == "notice_result" {
            if packet["ok"] as? Bool != true { CompanionNotifications.reportFailure() }
            return
        }
        if type == "app_notice" {
            guard UserDefaults.standard.bool(forKey: CompanionPrivacy.alerts),
                  let app = packet["app"] as? String, let title = packet["title"] as? String,
                  let body = packet["body"] as? String else { return }
            let content = UNMutableNotificationContent()
            content.title = String(app.prefix(64))
            if UserDefaults.standard.bool(forKey: CompanionPrivacy.lock) {
                content.body = CompanionPrivacy.fa ? "اعلان جدید از فرستنده" : "New notification from Sender"
            } else {
                if packet["canReply"] as? Bool == true { content.categoryIdentifier = "easycall-mirror" }
                content.body = [String(title.prefix(128)), String(body.prefix(420))].filter { !$0.isEmpty }.joined(separator: "\n")
            }
            content.threadIdentifier = "easycall-mirror"
            let request = UNNotificationRequest(identifier: "easycall-mirror-" + id, content: content, trigger: nil)
            UNUserNotificationCenter.current().add(request, withCompletionHandler: nil)
            return
        }
        if type == "file_invite" {
            if item?.id == id { return }
            guard visible, item == nil, let value = RecordingMeta.jsonInt64(packet["bytes"]),
                  let bytes = Int(exactly: value), (1...Self.limit).contains(bytes),
                  let name = packet["name"] as? String else {
                _ = sendPacket(FilePacket(type: "file_cancel", id: id))
                return
            }
            begin(Item(id: id, name: Self.clean(name), bytes: bytes, upload: nil))
            return
        }
        guard let entry = item, entry.id == id, received == nil else { return }
        if type == "file_cancel" { finish(false); return }
        guard type == "file_lan", client == nil, entry.accepted || entry.upload != nil,
              let offer = RecordingLanOffer.parse(packet), offer.recordingId == id,
              offer.bytes == Int64(entry.bytes) else { return }
        item?.accepted = true
        let buffer = FileBuffer()
        let transfer = RecordingLanClient(offer: offer, upload: entry.upload,
            onChunk: { buffer.data.append($0) }, onProgress: { _ in }, onFinished: { [weak self] ok in
                let data = buffer.data
                Task { @MainActor in
                    guard let self, self.item?.id == id else { return }
                    guard ok else { self.cancel(); return }
                    self.client = nil
                    self.timeout?.cancel()
                    _ = self.sendPacket(FilePacket(type: "file_done", id: id))
                    if entry.upload != nil { self.finish(true) }
                    else { self.received = data }
                }
            })
        client = transfer
        transfer.start()
    }
}

private struct TransferDocument: FileDocument {
    static var readableContentTypes: [UTType] { [.data] }
    let bytes: Data
    init(_ bytes: Data) { self.bytes = bytes }
    init(configuration: ReadConfiguration) throws { throw CocoaError(.fileReadUnsupportedScheme) }
    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: bytes) }
}

struct CompanionView: View {
    @ObservedObject var session: CompanionSession
    @AppStorage(CompanionPrivacy.alerts) private var alerts = false
    @Environment(\.scenePhase) private var phase
    @State private var picking = false
    @State private var saving = false
    @State private var loading = false
    @State private var fileError = false
    @State private var denied = false
    private var fa: Bool { CompanionPrivacy.fa }

    var body: some View {
        Form {
            Section {
                Toggle(fa ? "دریافت اعلان برنامه‌ها" : "Receive app notifications", isOn: Binding(get: { alerts }, set: { value in
                    if !value { alerts = false; return }
                    Task { @MainActor in
                        let granted = try? await UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound])
                        alerts = granted == true && session.ready
                        denied = !alerts
                    }
                })).disabled(!session.ready && !alerts)
            } footer: {
                Text(fa ? "برنامه‌ها را روی فرستنده انتخاب کنید. اعلان‌ها ممکن است حاوی اطلاعات خصوصی باشند." :
                    "Choose apps on the Sender. Notifications may contain private information.")
            }
            Section {
                if let item = session.item {
                    Text(item.name).lineLimit(3)
                    Text(ByteCountFormatter.string(fromByteCount: Int64(item.bytes), countStyle: .file))
                    if session.received != nil {
                        Button(fa ? "ذخیرهٔ فایل" : "Save file") { saving = true }
                    } else if item.accepted {
                        ProgressView(fa ? "در حال انتقال…" : "Transferring…")
                    } else if item.upload == nil {
                        Button(fa ? "پذیرش فایل" : "Accept file") { session.accept() }
                    } else {
                        Text(fa ? "منتظر تأیید…" : "Waiting for approval…")
                    }
                    Button(fa ? "لغو" : "Cancel", role: .cancel) { session.cancel() }
                } else {
                    Button(fa ? "ارسال فایل به فرستنده" : "Send file to Sender") { picking = true }
                        .disabled(!session.ready || loading)
                    if loading { ProgressView(fa ? "در حال خواندن فایل…" : "Reading file…") }
                    if !session.ready { Text(fa ? "اتصال و نسخهٔ فرستنده را بررسی کنید." : "Check your connection and update the Sender.") }
                    if let ok = session.result {
                        if ok { Text(fa ? "انتقال کامل شد" : "Transfer complete") }
                        else { Text(fa ? "انتقال متوقف شد. هر دو گوشی و وای‌فای را بررسی کنید." : "Transfer stopped. Check both phones and Wi-Fi.") }
                    }
                }
            } footer: {
                Text(fa ? "این صفحه را روی هر دو گوشی در یک وای‌فای باز نگه دارید. دریافت فایل تا ۸ مگابایت نیاز به تأیید دارد. تماس، انتقال را متوقف می‌کند." :
                    "Keep Sharing tools open on both phones on the same Wi-Fi. Files up to 8 MB require approval. Calls interrupt transfers.")
            }
        }
        .navigationTitle(fa ? "ابزارهای اشتراک‌گذاری" : "Sharing tools")
        .onChange(of: alerts) { allowed in
            if !allowed { CompanionSession.clearNotices() }
            if session.ready { session.advertiseTools() }
        }
        .onAppear { session.visible = phase == .active }
        .onChange(of: phase) { value in
            session.visible = value == .active
            if value == .background { session.interrupt() }
        }
        .onDisappear {
            session.visible = false
            if session.item != nil { session.cancel() }
        }
        .alert(fa ? "دریافت اعلان فعال نشد" : "Notifications unavailable", isPresented: $denied) {
            Button(fa ? "باشه" : "OK", role: .cancel) {}
        } message: {
            Text(fa ? "اتصال را بررسی کنید و در تنظیمات آیفون به برنامه اجازهٔ اعلان بدهید." :
                "Check the connection and allow notifications in iPhone Settings.")
        }
        .alert(fa ? "فایل خوانده نشد" : "Couldn’t read file", isPresented: $fileError) {
            Button(fa ? "باشه" : "OK", role: .cancel) {}
        } message: {
            Text(fa ? "یک فایل در دسترس و غیرخالی تا ۸ مگابایت انتخاب کنید." :
                "Choose a readable, nonempty file up to 8 MB.")
        }
        .fileImporter(isPresented: $picking, allowedContentTypes: [.data]) { selection in
            guard let url = try? selection.get() else { return }
            session.result = nil
            loading = true
            Task { @MainActor in
                let data = await Task.detached(priority: .userInitiated) { () -> Data? in
                    let scoped = url.startAccessingSecurityScopedResource()
                    defer { if scoped { url.stopAccessingSecurityScopedResource() } }
                    guard let input = try? FileHandle(forReadingFrom: url) else { return nil }
                    defer { try? input.close() }
                    do {
                        var result = Data()
                        while let part = try input.read(upToCount: 65_536), !part.isEmpty {
                            guard result.count + part.count <= CompanionSession.limit else { return nil }
                            result.append(part)
                        }
                        return result
                    } catch { return nil }
                }.value
                loading = false
                if let data, !data.isEmpty { session.offer(data, name: url.lastPathComponent) }
                else { fileError = true }
            }
        }
        .fileExporter(isPresented: $saving, document: session.received.map { TransferDocument($0) },
                      contentType: .data, defaultFilename: session.item?.name) { result in
            if case .success = result { session.finish(true) }
        }
    }
}
