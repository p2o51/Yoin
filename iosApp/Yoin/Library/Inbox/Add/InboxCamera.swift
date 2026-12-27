@preconcurrency import AVFoundation
import SwiftUI
import UIKit
import YoinShared

/*
 * The add panel's camera (Android InboxViewfinderAndroid.kt), behind a seam: `InboxCameraDoor` says whether there is one
 * and makes it, `InboxCameraSource` shows it, reads what it rests on and takes the photo. The live one is AVFoundation;
 * a drawn one stands in where there is no camera (the simulator, tests, screenshots). Its frames are read on the device
 * for an album's barcode, a QR code with a music link, or a Yoin tide code; nothing leaves it from here.
 */

/// A code and where it is: its corners from its own upper left clockwise, 0…1 across the viewfinder.
struct InboxSighting: Equatable, Sendable {
    var code: InboxPictureCode
    var corners: [CGPoint]
}

@MainActor
protocol InboxCameraSource: AnyObject {
    /// What it rests on now; nil when it has seen nothing for a moment.
    var onSighting: (InboxSighting?) -> Void { get set }
    /// Its first real picture is there (a camera's first frames are black).
    var onLit: () -> Void { get set }
    /// true: no camera answered, or something else has it (another app, a call). false: it is back, by itself.
    var onAway: (Bool) -> Void { get set }
    func start()
    func stop()
    /// Its picture, filling what it is given.
    var view: AnyView { get }
    /// What the viewfinder shows, as a photo; the picture holds still from here on.
    func take() async -> InboxShotPicture?
    /// The picture moves again (the photo couldn't be written).
    func resume()
}

/// Whether there is a camera to use, and how to get one.
struct InboxCameraDoor {
    /// nil: never asked.
    var access: @MainActor () -> InboxCameraAccess?
    var ask: @MainActor () async -> Bool
    var make: @MainActor () -> InboxCameraSource

    @MainActor static var app: InboxCameraDoor {
        #if DEBUG
        if let demo = InboxAddDemo.camera { return demo }
        #endif
        return InboxCameraDoor(
            access: {
                switch AVCaptureDevice.authorizationStatus(for: .video) {
                case .authorized: InboxLiveCamera.device == nil ? .unavailable : .granted
                case .denied, .restricted: .denied
                default: nil
                }
            },
            ask: { await AVCaptureDevice.requestAccess(for: .video) },
            make: { InboxLiveCamera() })
    }
}

/// What the viewfinder and the stage around it share.
@MainActor @Observable
final class InboxFinderState {
    private(set) var source: InboxCameraSource?
    private(set) var sighting: InboxSighting?
    /// The shutter was pressed; the photo is being written.
    private(set) var taking = false
    private(set) var lit = false
    /// Something else has the camera. The source stays, and comes back by itself.
    private(set) var away = false

    /// [access]: whether the viewfinder may show; nil when it isn't up. One that came back by itself goes on; 重试 while it
    /// is away makes a new one.
    func follow(_ access: InboxCameraAccess?, _ door: InboxCameraDoor, onAway: @escaping @MainActor (Bool) -> Void) {
        switch access {
        case .granted: if source == nil || away || taking { start(door, onAway: onAway) }
        case .unavailable: break
        case .denied, nil: stop()
        }
    }

    private func start(_ door: InboxCameraDoor, onAway: @escaping @MainActor (Bool) -> Void) {
        stop()
        let made = door.make()
        source = made
        sighting = nil
        taking = false
        lit = false
        away = false
        made.onSighting = { [weak self] seen in
            guard let self, !taking, !away else { return }
            if sighting != seen { sighting = seen }
        }
        made.onLit = { [weak self] in self?.lit = true }
        made.onAway = { [weak self] now in
            guard let self else { return }
            away = now
            if now {
                sighting = nil
                lit = false
            }
            onAway(now)
        }
        made.start()
    }

    func stop() {
        source?.stop()
        source = nil
    }

    func take(_ done: @escaping @MainActor (InboxShotPicture) -> Void) {
        guard let source, !taking, !away else { return }
        taking = true
        Task {
            let photo = await source.take()
            guard self.source === source else { return }
            if let photo {
                done(photo)
            } else {
                source.resume()
                taking = false
            }
        }
    }
}

// MARK: - What an interruption comes to

/// What the live camera does about what the system tells it, apart from the camera itself.
struct InboxCameraWatch {
    enum Event: Equatable, Sendable {
        /// Taken away; [background]: only because Yoin isn't in front.
        case interrupted(background: Bool)
        case ended
        /// The session broke (the media services were reset, say).
        case broke
        /// It was started, and doesn't run.
        case notStarted

        init?(_ note: Notification) {
            switch note.name {
            case AVCaptureSession.wasInterruptedNotification:
                let why = (note.userInfo?[AVCaptureSessionInterruptionReasonKey] as? Int).flatMap(AVCaptureSession.InterruptionReason.init)
                self = .interrupted(background: why == .videoDeviceNotAvailableInBackground)
            case AVCaptureSession.interruptionEndedNotification: self = .ended
            case AVCaptureSession.runtimeErrorNotification: self = .broke
            default: return nil
            }
        }
    }

    struct Answer: Equatable {
        /// A photo being taken won't come.
        var dropsPhoto = false
        var starts = false
        /// To say: gone, or back; nil: nothing new.
        var away: Bool?
    }

    private(set) var away = false
    /// It was started again after breaking: once, until an interruption has come and gone.
    private var again = false

    mutating func on(_ event: Event) -> Answer {
        switch event {
        // Yoin in the background: nobody is looking, and it comes back with Yoin.
        case .interrupted(background: true): return Answer(dropsPhoto: true)
        case .interrupted(background: false): return gone()
        case .ended:
            defer { away = false }
            again = false
            // The system starts it again itself, but for one that broke meanwhile.
            return Answer(starts: true, away: away ? false : nil)
        case .broke:
            if away || again { return gone() }
            again = true
            return Answer(dropsPhoto: true, starts: true)
        case .notStarted: return gone()
        }
    }

    private mutating func gone() -> Answer {
        defer { away = true }
        return Answer(dropsPhoto: true, away: away ? nil : true)
    }
}

/// The photo being waited for: answered once, by its own capture or by none coming.
@MainActor
final class InboxPhotoWait {
    private var id: Int64?
    private var next: CheckedContinuation<Data?, Never>?

    func photo(_ id: Int64, _ capture: () -> Void) async -> Data? {
        drop()
        return await withCheckedContinuation { next in
            self.id = id
            self.next = next
            capture()
        }
    }

    func waits(for id: Int64) -> Bool { self.id == id }

    /// [id]'s photo is there (nil: it failed). One given up on earlier answers nobody.
    func answer(_ id: Int64, _ data: Data?) {
        guard self.id == id else { return }
        let next = next
        self.id = nil
        self.next = nil
        next?.resume(returning: data)
    }

    func drop() { if let id { answer(id, nil) } }
}

// MARK: - The live camera

/// AVFoundation's camera. The preview, the photo and what is read are one view: the preview layer's own mapping cuts the
/// photo to what it showed and says where a code lies in it.
final class InboxLiveCamera: NSObject, InboxCameraSource {
    @MainActor var onSighting: (InboxSighting?) -> Void = { _ in }
    @MainActor var onLit: () -> Void = {}
    @MainActor var onAway: (Bool) -> Void = { _ in }

    static var device: AVCaptureDevice? {
        AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) ?? AVCaptureDevice.default(for: .video)
    }

    // Set up, run and asked on [work] alone, once the preview has the session.
    nonisolated(unsafe) private let session = AVCaptureSession()
    nonisolated(unsafe) private let photo = AVCapturePhotoOutput()
    nonisolated(unsafe) private let codes = AVCaptureMetadataOutput()
    nonisolated(unsafe) private let frames = AVCaptureVideoDataOutput()
    private let work = DispatchQueue(label: "yoin.inbox.camera")
    private let reading = DispatchQueue(label: "yoin.inbox.camera.frames", qos: .userInitiated)
    private let reader = InboxFrameReader()
    @MainActor private var preview: InboxPreviewView?
    @MainActor private var turns: AVCaptureDevice.RotationCoordinator?
    @MainActor private var watching: [NSKeyValueObservation] = []
    @MainActor private var notes: [NSObjectProtocol] = []
    @MainActor private var forget: Task<Void, Never>?
    @MainActor private let waiting = InboxPhotoWait()
    @MainActor private var watch = InboxCameraWatch()
    /// How often it was started: only the last one's word counts.
    @MainActor private var starts = 0
    @MainActor private var stopped = false

    @MainActor var view: AnyView { AnyView(InboxPreview(camera: self)) }

    @MainActor
    fileprivate func makePreview() -> InboxPreviewView {
        if let preview { return preview }
        let made = InboxPreviewView()
        made.preview.session = session
        made.preview.videoGravity = .resizeAspectFill
        preview = made
        return made
    }

    @MainActor
    func start() {
        guard let device = Self.device else { return on(.notStarted) }
        let center = NotificationCenter.default
        for name in [AVCaptureSession.runtimeErrorNotification, AVCaptureSession.wasInterruptedNotification,
                     AVCaptureSession.interruptionEndedNotification] {
            notes.append(center.addObserver(forName: name, object: session, queue: .main) { [weak self] note in
                guard let event = InboxCameraWatch.Event(note) else { return }
                MainActor.assumeIsolated { self?.on(event) }
            })
        }
        // Before [work] has it: a layer taking a session changes the session, which mustn't happen while that is set up
        // or started elsewhere.
        _ = makePreview()
        reader.onLit = { [weak self] in Task { @MainActor in self?.onLit() } }
        reader.onTide = { [weak self] seen, frame in
            Task { @MainActor in
                guard let self, let size = self.preview?.bounds.size, size.height > 0 else { return }
                self.saw(InboxSighting(code: seen.code, corners: Self.filled(seen.corners, frame: frame, view: size.width / size.height)),
                    tide: true)
            }
        }
        work.async { [self] in
            let ok = configure(device)
            if ok { session.startRunning() }
            Task { @MainActor [self] in
                guard !stopped else { return }
                if ok { follow() } else { on(.notStarted) }
            }
        }
    }

    @MainActor
    private func on(_ event: InboxCameraWatch.Event) {
        guard !stopped else { return }
        let answer = watch.on(event)
        if answer.dropsPhoto { waiting.drop() }
        if answer.starts { startAgain() }
        if let away = answer.away { onAway(away) }
    }

    @MainActor
    private func startAgain() {
        starts += 1
        let mine = starts
        reading.async { [reader] in reader.again() }
        work.async { [self] in
            if !session.isRunning { session.startRunning() }
            // Interrupted, it is only waiting.
            guard !session.isRunning, !session.isInterrupted else { return }
            Task { @MainActor [self] in if starts == mine { on(.notStarted) } }
        }
    }

    nonisolated private func configure(_ device: AVCaptureDevice) -> Bool {
        guard let input = try? AVCaptureDeviceInput(device: device) else { return false }
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        session.sessionPreset = .photo
        // Beside another app on an iPad too, where the system allows it.
        if session.isMultitaskingCameraAccessSupported { session.isMultitaskingCameraAccessEnabled = true }
        guard session.canAddInput(input) else { return false }
        session.addInput(input)
        guard session.canAddOutput(photo), session.canAddOutput(codes), session.canAddOutput(frames) else { return false }
        session.addOutput(photo)
        photo.maxPhotoQualityPrioritization = .balanced
        session.addOutput(codes)
        codes.setMetadataObjectsDelegate(self, queue: .main)
        let wanted: [AVMetadataObject.ObjectType] = [.ean13, .ean8, .upce, .qr]
        codes.metadataObjectTypes = wanted.filter(codes.availableMetadataObjectTypes.contains)
        session.addOutput(frames)
        frames.alwaysDiscardsLateVideoFrames = true
        frames.setSampleBufferDelegate(reader, queue: reading)
        if (try? device.lockForConfiguration()) != nil {
            if device.isFocusModeSupported(.continuousAutoFocus) { device.focusMode = .continuousAutoFocus }
            device.unlockForConfiguration()
        }
        return true
    }

    /// The picture stays upright as the device turns: the preview, the frames read and the photo. Once it is set up.
    @MainActor
    private func follow() {
        guard let preview, turns == nil, let device = Self.device else { return }
        let coordinator = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: preview.preview)
        turns = coordinator
        turn()
        watching = [coordinator.observe(\.videoRotationAngleForHorizonLevelPreview) { [weak self] _, _ in
            Task { @MainActor in self?.turn() }
        }]
    }

    @MainActor
    private func turn() {
        guard let turns else { return }
        let angle = turns.videoRotationAngleForHorizonLevelPreview
        Self.turn(preview?.preview.connection, to: angle)
        work.async { [self] in Self.turn(frames.connection(with: .video), to: angle) }
    }

    nonisolated private static func turn(_ connection: AVCaptureConnection?, to angle: CGFloat) {
        guard let connection, connection.isVideoRotationAngleSupported(angle) else { return }
        connection.videoRotationAngle = angle
    }

    @MainActor
    func stop() {
        stopped = true
        for note in notes { NotificationCenter.default.removeObserver(note) }
        notes = []
        watching = []
        forget?.cancel()
        waiting.drop()
        let session = session
        work.async { session.stopRunning() }
    }

    @MainActor
    func resume() { preview?.preview.connection?.isEnabled = true }

    @MainActor
    func take() async -> InboxShotPicture? {
        // Set up, and nobody else has it.
        guard let turns, !watch.away, let layer = preview?.preview else { return nil }
        // What the viewfinder shows, across the picture the camera takes.
        let shown = layer.metadataOutputRectConverted(fromLayerRect: layer.bounds)
        let angle = turns.videoRotationAngleForHorizonLevelCapture
        let settings = AVCapturePhotoSettings(format: [AVVideoCodecKey: AVVideoCodecType.jpeg])
        settings.photoQualityPrioritization = .balanced
        let id = settings.uniqueID
        let data = await waiting.photo(id) {
            nonisolated(unsafe) let settings = settings
            work.async { [self] in
                let connection = photo.connection(with: .video)
                // Without a running one, asking for a photo is an exception.
                let ok = session.isRunning && connection?.isActive == true
                if ok {
                    Self.turn(connection, to: angle)
                    photo.capturePhoto(with: settings, delegate: self)
                }
                Task { @MainActor [self] in
                    guard ok else { return waiting.answer(id, nil) }
                    // The frame it was pressed on stays until the photo itself is there.
                    if waiting.waits(for: id) { preview?.preview.connection?.isEnabled = false }
                }
            }
        }
        guard let data else { return nil }
        return await Task.detached(priority: .userInitiated) { Self.cut(data, to: shown) }.value
    }

    /// [data] cut to [shown] (0…1 of the picture as the sensor has it) and the right way up, small print kept.
    nonisolated static func cut(_ data: Data, to shown: CGRect) -> InboxShotPicture? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let whole = CGImageSourceCreateImageAtIndex(source, 0, nil) else { return nil }
        let info = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any]
        let turned = (info?[kCGImagePropertyOrientation] as? UInt32).flatMap(CGImagePropertyOrientation.init) ?? .up
        let w = CGFloat(whole.width), h = CGFloat(whole.height)
        let part = CGRect(x: shown.minX * w, y: shown.minY * h, width: shown.width * w, height: shown.height * h)
            .integral.intersection(CGRect(x: 0, y: 0, width: w, height: h))
        guard !part.isEmpty, let cut = whole.cropping(to: part) else { return nil }
        let side = CGFloat(2400)
        let upright = UIImage(cgImage: cut, scale: 1, orientation: UIImage.Orientation(turned))
        let k = min(1, side / max(upright.size.width, upright.size.height))
        let size = CGSize(width: (upright.size.width * k).rounded(), height: (upright.size.height * k).rounded())
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let image = UIGraphicsImageRenderer(size: size, format: format).image { _ in upright.draw(in: CGRect(origin: .zero, size: size)) }
        guard let jpeg = image.jpegData(compressionQuality: 0.9) else { return nil }
        return InboxShotPicture(data: jpeg, image: image)
    }

    /// [points] of a picture [frame] wide for its height, where they lie across a view [view] wide for its own that the
    /// picture fills.
    nonisolated static func filled(_ points: [CGPoint], frame: CGFloat, view: CGFloat) -> [CGPoint] {
        guard frame > 0, view > 0 else { return points }
        return points.map { p in
            frame < view ? CGPoint(x: p.x, y: (p.y - 0.5) * view / frame + 0.5)
                : CGPoint(x: (p.x - 0.5) * frame / view + 0.5, y: p.y)
        }
    }

    @MainActor
    private func saw(_ seen: InboxSighting?, tide: Bool = false) {
        guard let seen else { return }
        onSighting(seen)
        // Nothing seen is only ever silence from the camera.
        forget?.cancel()
        forget = Task { [weak self] in
            try? await Task.sleep(for: .milliseconds(tide ? 900 : 300))
            if !Task.isCancelled { self?.onSighting(nil) }
        }
    }
}

private extension UIImage.Orientation {
    nonisolated init(_ o: CGImagePropertyOrientation) {
        self = switch o {
        case .up: .up
        case .upMirrored: .upMirrored
        case .down: .down
        case .downMirrored: .downMirrored
        case .left: .left
        case .leftMirrored: .leftMirrored
        case .right: .right
        case .rightMirrored: .rightMirrored
        }
    }
}

extension InboxLiveCamera: AVCaptureMetadataOutputObjectsDelegate {
    nonisolated func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject], from connection: AVCaptureConnection) {
        // Asked for on the main queue.
        nonisolated(unsafe) let objects = objects
        MainActor.assumeIsolated {
            guard let layer = preview?.preview, layer.bounds.width > 0 else { return }
            for case let object as AVMetadataMachineReadableCodeObject in objects {
                guard let text = object.stringValue, let code = InboxPictureCode.of([(text, object.type == .qr)]),
                      let here = layer.transformedMetadataObject(for: object) as? AVMetadataMachineReadableCodeObject,
                      layer.bounds.contains(CGPoint(x: here.bounds.midX, y: here.bounds.midY)) else { continue }
                let size = layer.bounds.size
                return saw(InboxSighting(code: code, corners: here.corners.map { CGPoint(x: $0.x / size.width, y: $0.y / size.height) }))
            }
        }
    }
}

extension InboxLiveCamera: AVCapturePhotoCaptureDelegate {
    nonisolated func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        let data = error == nil ? photo.fileDataRepresentation() : nil
        let id = photo.resolvedSettings.uniqueID
        Task { @MainActor in waiting.answer(id, data) }
    }

    /// One that failed before there was a photo to hand over.
    nonisolated func photoOutput(_ output: AVCapturePhotoOutput, didFinishCaptureFor settings: AVCaptureResolvedPhotoSettings, error: Error?) {
        guard error != nil else { return }
        let id = settings.uniqueID
        Task { @MainActor in waiting.answer(id, nil) }
    }
}

/// Reads the camera's frames for a tide code, a few a second, on its own queue; and says when the first real one came.
private final class InboxFrameReader: NSObject, AVCaptureVideoDataOutputSampleBufferDelegate, @unchecked Sendable {
    var onLit: @Sendable () -> Void = {}
    /// What it read, and how wide the frame is for its height.
    var onTide: @Sendable (InboxSighting, CGFloat) -> Void = { _, _ in }
    private let tide = TideScanner(reticle: 0.5)
    private var dark = 0
    private var last: CMTime = .zero
    /// Darker than this (of 255) is no picture yet, for this many frames at most: a room can be dark too.
    private static let black = 14, darkFrames = 12
    private static let across = 720

    /// It starts over: black frames first, again.
    func again() { dark = 0 }

    func captureOutput(_ output: AVCaptureOutput, didOutput sample: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let buffer = CMSampleBufferGetImageBuffer(sample) else { return }
        CVPixelBufferLockBaseAddress(buffer, .readOnly)
        defer { CVPixelBufferUnlockBaseAddress(buffer, .readOnly) }
        // The first plane is the brightness (the camera's own 4:2:0).
        guard CVPixelBufferIsPlanar(buffer), let base = CVPixelBufferGetBaseAddressOfPlane(buffer, 0) else {
            if dark >= 0 { dark = -1; onLit() }
            return
        }
        let w = CVPixelBufferGetWidthOfPlane(buffer, 0), h = CVPixelBufferGetHeightOfPlane(buffer, 0)
        let row = CVPixelBufferGetBytesPerRowOfPlane(buffer, 0)
        let bytes = base.assumingMemoryBound(to: UInt8.self)
        if dark >= 0 {
            var sum = 0, count = 0
            for y in stride(from: 0, to: h, by: 32) { for x in stride(from: 0, to: w, by: 32) { sum += Int(bytes[y * row + x]); count += 1 } }
            dark += 1
            if dark > Self.darkFrames || (count > 0 && sum / count > Self.black) {
                dark = -1
                onLit()
            }
        }
        let at = CMSampleBufferGetPresentationTimeStamp(sample)
        guard CMTimeGetSeconds(CMTimeSubtract(at, last)) > 0.12 else { return }
        last = at
        let by = max(1, w / Self.across)
        let gw = w / by, gh = h / by
        var luma = [UInt8](repeating: 0, count: gw * gh)
        for y in 0..<gh { for x in 0..<gw { luma[y * gw + x] = bytes[y * by * row + x * by] } }
        guard let read = tide.offer(frame: InboxPictureReader.gray(luma, width: gw, height: gh)) else { return }
        let corners = read.corners.map(\.doubleValue)
        let points = stride(from: 0, to: corners.count - 1, by: 2).map {
            CGPoint(x: corners[$0] / Double(gw), y: corners[$0 + 1] / Double(gh))
        }
        onTide(InboxSighting(code: .tide(String(read.id)), corners: points), CGFloat(gw) / CGFloat(gh))
    }
}

final class InboxPreviewView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
}

private struct InboxPreview: UIViewRepresentable {
    var camera: InboxLiveCamera
    func makeUIView(context: Context) -> InboxPreviewView { camera.makePreview() }
    func updateUIView(_ view: InboxPreviewView, context: Context) {}
}
