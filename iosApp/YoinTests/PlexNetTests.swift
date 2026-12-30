import XCTest
import Security
import YoinShared
@testable import Yoin

/// How requests to Plex leave (PlexNet): straight to the address a plex.direct name spells out, certificate still
/// checked against the name.
final class PlexNetTests: XCTestCase {
    private let server = "0123456789abcdef0123456789abcdef"
    /// A made-up authority and its certificate for `*.<hash>.plex.direct`; the keys were thrown away.
    private let authority = "MIIBHTCBxAIJAM3IQY29BdaIMAoGCCqGSM49BAMCMBcxFTATBgNVBAMMDFlvaW4gdGVzdCBDQTAeFw0yNjEyMjgxNjE3MjdaFw0yODExMjcxNjE3MjdaMBcxFTATBgNVBAMMDFlvaW4gdGVzdCBDQTBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABNQfUxBODYROyj6ISKanPlw+xBZLyJxHYZUSmLe80hXX8fvTEIEc/xk9xWCfd93X9ewzfOLEp8tsX7qyoJt3x9UwCgYIKoZIzj0EAwIDSAAwRQIgMC+wd+NLc5ChrkJgKD3PHbvsJfJE0Qdy8KJjM30hza4CIQDf+sBartR2sdwrJ//FMDD+PT4bhaOns9e1Z4UIcZLyIw=="
    private let certificate = "MIIBkTCCATegAwIBAgIJAK+PiqQGalAAMAoGCCqGSM49BAMCMBcxFTATBgNVBAMMDFlvaW4gdGVzdCBDQTAeFw0yNjEyMjgxNjE3MjdaFw0yODAxMjIxNjE3MjdaMBkxFzAVBgNVBAMMDnlvaW4gdGVzdCBsZWFmMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE2Q4FDQZ6KyUYcchYZ6SPyp/SNxzfC6IyYpT/2SNIWV36tO0Mysp79DeukPYEkgIfznwX8OffBdahN9thF49IV6NqMGgwOQYDVR0RBDIwMIIuKi4wMTIzNDU2Nzg5YWJjZGVmMDEyMzQ1Njc4OWFiY2RlZi5wbGV4LmRpcmVjdDATBgNVHSUEDDAKBggrBgEFBQcDATAJBgNVHRMEAjAAMAsGA1UdDwQEAwIHgDAKBggqhkjOPQQDAgNIADBFAiEArHAeqiRapgomlcvQTUAAotRFI8v20twD383nmSSac7ECIFXTyyIulhWZb6ZoUWZZFwJ7BYok1aNlDT50jGFGn56E"
    /// Within both certificates' time.
    private let day = Date(timeIntervalSince1970: 1_800_000_000)

    private func made(_ base64: String) throws -> SecCertificate {
        try XCTUnwrap(SecCertificateCreateWithData(nil, XCTUnwrap(Data(base64Encoded: base64)) as CFData))
    }

    private func trust() throws -> SecTrust {
        var trust: SecTrust?
        SecTrustCreateWithCertificates(try made(certificate), SecPolicyCreateBasicX509(), &trust)
        return try XCTUnwrap(trust)
    }

    func test_should_goStraightToTheAddress_when_theNameSpellsItOut() throws {
        let net = PlexNet(plexTv: nil)
        let request = NSMutableURLRequest(url: try XCTUnwrap(URL(string: "https://192-0-2-10.\(server).plex.direct:32400/identity?a=b")))
        net.prepare(request: request)
        XCTAssertEqual(request.url?.absoluteString, "https://192.0.2.10:32400/identity?a=b")
        XCTAssertEqual(request.value(forHTTPHeaderField: "Host"), "192-0-2-10.\(server).plex.direct:32400")
        XCTAssertEqual(PlexNet.name(behind: "192.0.2.10", in: request as URLRequest), "192-0-2-10.\(server).plex.direct")
        XCTAssertNil(PlexNet.name(behind: "192.0.2.11", in: request as URLRequest))
    }

    func test_should_leaveOtherHostsAlone_when_theyAreNoSuchName() throws {
        let net = PlexNet(plexTv: nil)
        for url in ["https://plex.tv/api/v2/user", "https://music.example.com/identity", "https://192-0-2-10.plex.direct.example.com/"] {
            let request = NSMutableURLRequest(url: try XCTUnwrap(URL(string: url)))
            net.prepare(request: request)
            XCTAssertEqual(request.url?.absoluteString, url)
            XCTAssertNil(request.value(forHTTPHeaderField: "Host"))
        }
    }

    func test_should_trustTheCertificate_when_itIsForThatName() throws {
        let anchors = [try made(authority)]
        XCTAssertTrue(PlexNet.isTrusted(try trust(), as: "192-0-2-10.\(server).plex.direct", anchors: anchors, at: day))
    }

    func test_should_refuseTheCertificate_when_itIsForAnotherNameOrFromAnyone() throws {
        let anchors = [try made(authority)]
        let other = String(server.reversed())
        XCTAssertFalse(PlexNet.isTrusted(try trust(), as: "192-0-2-10.\(other).plex.direct", anchors: anchors, at: day))
        XCTAssertFalse(PlexNet.isTrusted(try trust(), as: "192-0-2-10.\(server).plex.direct", at: day), "an unknown authority")
        XCTAssertFalse(PlexNet.isTrusted(try trust(), as: "192-0-2-10.\(server).plex.direct", anchors: anchors,
                                         at: day.addingTimeInterval(900 * 86_400)), "out of date")
    }

    @MainActor
    func test_should_sayTheNetworkChanged_when_itIsAnotherOne() {
        var changes = 0
        let watch = PlexNetworkWatch { changes += 1 }
        // Whatever this machine is on is told first, or not at all.
        watch.isOn("home")
        changes = 0
        watch.isOn("home")
        XCTAssertEqual(changes, 0)
        watch.isOn("cellular")
        XCTAssertEqual(changes, 1)
    }
}
