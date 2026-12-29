import Foundation
import Security
import YoinShared

/// How every request to Plex leaves, the shared client's and Yoin's own (covers, songs).
///
/// - A server at home is listed as `192-0-2-10.<hash>.plex.direct`, a name many routers won't answer because it means a
///   private address. The name itself says which: Yoin connects to that address, and still checks the certificate
///   against the name. (No name can be sent in the TLS greeting this way; a Plex server shows this certificate anyway.)
/// - A redirect is never followed: it would take the token along.
final class PlexNet: NSObject, PlexReach, URLSessionDataDelegate, @unchecked Sendable {
    static let shared = PlexNet()

    /// Where to find plex.tv instead: tests and debug runs against a made-up server.
    private let plexTv: URL?
    /// Certificates to trust besides the system's (tests).
    private let anchors: [SecCertificate]

    init(plexTv: URL? = PlexNet.debugPlexTv, anchors: [SecCertificate] = []) {
        self.plexTv = plexTv
        self.anchors = anchors
    }

    static var debugPlexTv: URL? {
        #if DEBUG
        PlexFake.launched?.url
        #else
        nil
        #endif
    }

    /// Covers and songs. No cookies, no cache of its own: `AudioCache` and `CoverArtwork` keep what is worth keeping.
    lazy var session: URLSession = {
        let c = URLSessionConfiguration.ephemeral
        c.urlCache = nil
        c.httpCookieStorage = nil
        // A converted song's first bytes wait for the server's encoder.
        c.timeoutIntervalForRequest = 30
        c.httpMaximumConnectionsPerHost = 8
        return URLSession(configuration: c, delegate: self, delegateQueue: nil)
    }()

    /// The request for [address], token in its headers, ready to send.
    func request(_ address: PlexMediaAddress) -> URLRequest? {
        guard let url = URL(string: address.url) else { return nil }
        let request = NSMutableURLRequest(url: url)
        for (name, value) in address.headers { request.setValue(value, forHTTPHeaderField: name) }
        prepare(request: request)
        return request as URLRequest
    }

    // MARK: PlexReach

    func prepare(request: NSMutableURLRequest) {
        guard let url = request.url, let host = url.host() else { return }
        if let plexTv, host == "plex.tv" {
            var c = URLComponents(url: url, resolvingAgainstBaseURL: false)
            c?.scheme = plexTv.scheme
            c?.host = plexTv.host()
            c?.port = plexTv.port
            request.url = c?.url
            return
        }
        guard let ip = Self.address(in: host) else { return }
        var c = URLComponents(url: url, resolvingAgainstBaseURL: false)
        c?.host = ip
        guard let direct = c?.url else { return }
        request.url = direct
        request.setValue(url.port.map { "\(host):\($0)" } ?? host, forHTTPHeaderField: "Host")
    }

    func check(task: URLSessionTask, challenge: URLAuthenticationChallenge) -> PlexTrust {
        guard let trust = challenge.protectionSpace.serverTrust,
              let name = Self.name(behind: challenge.protectionSpace.host, in: task.currentRequest) else { return .system }
        return Self.isTrusted(trust, as: name, anchors: anchors) ? .accept : .refuse
    }

    /// The IPv4 address a `*.plex.direct` name spells out.
    static func address(in host: String) -> String? {
        PlexAddressRules.shared.plexDirectIpv4(host: host)?.map(\.stringValue).joined(separator: ".")
    }

    /// The `*.plex.direct` name [request] was meant for before `prepare` put [ip] in its place.
    static func name(behind ip: String, in request: URLRequest?) -> String? {
        guard let said = request?.value(forHTTPHeaderField: "Host") else { return nil }
        let name = said.split(separator: ":").first.map(String.init) ?? said
        return address(in: name) == ip ? name : nil
    }

    static func isTrusted(_ trust: SecTrust, as name: String, anchors: [SecCertificate] = [], at date: Date? = nil) -> Bool {
        guard SecTrustSetPolicies(trust, SecPolicyCreateSSL(true, name as CFString)) == errSecSuccess else { return false }
        if !anchors.isEmpty { SecTrustSetAnchorCertificates(trust, anchors as CFArray) }
        if let date { SecTrustSetVerifyDate(trust, date as CFDate) }
        return SecTrustEvaluateWithError(trust, nil)
    }

    // MARK: URLSession

    func urlSession(_ session: URLSession, task: URLSessionTask, didReceive challenge: URLAuthenticationChallenge)
        async -> (URLSession.AuthChallengeDisposition, URLCredential?) {
        guard let trust = challenge.protectionSpace.serverTrust else { return (.performDefaultHandling, nil) }
        return switch check(task: task, challenge: challenge) {
        case .accept: (.useCredential, URLCredential(trust: trust))
        case .refuse: (.cancelAuthenticationChallenge, nil)
        default: (.performDefaultHandling, nil)
        }
    }

    func urlSession(_ session: URLSession, task: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest) async -> URLRequest? { nil }
}
