import Observation
import XCTest
@testable import Yoin

/// The shell's path tells its readers of a change once the new pages are in it (AppModel.path). SwiftUI sometimes
/// draws right inside that notice: told beforehand, the shell drew the old path, took that for the news, and the
/// page never came, Home staying up under the album's bar (iOS 27.2, an album from Search; YOI-224).
@MainActor
final class PathNoticeTests: XCTestCase {
    /// Reads the path as a view does, and again inside each notice, as SwiftUI does when it draws there.
    @MainActor private final class Reader {
        let model: AppModel
        private(set) var shown: [Route] = []
        private(set) var draws = 0

        init(_ model: AppModel) {
            self.model = model
            draw()
        }

        private func draw() {
            draws += 1
            shown = withObservationTracking { model.path } onChange: { [weak self] in
                MainActor.assumeIsolated { self?.draw() }
            }
        }
    }

    private func model() -> AppModel {
        let model = AppModel()
        model.isPad = false
        model.path = []
        return model
    }

    func test_should_showTheNewPage_when_theShellDrawsInsideTheNotice() {
        let model = model()
        let reader = Reader(model)
        let album = MockLibrary.allAlbums[0]

        model.open(album)
        XCTAssertEqual(reader.shown, [.album(album)], "a page pushed")
        model.openArtist("Kaito Mori")
        XCTAssertEqual(reader.shown, model.path, "another over it")
        model.back()
        XCTAssertEqual(reader.shown, [.album(album)], "back")
        model.path = [.settings]
        XCTAssertEqual(reader.shown, [.settings], "a link's own path")
        model.path.removeAll()
        XCTAssertEqual(reader.shown, [], "back to the shell")
    }

    /// NavigationStack writes the path it was given back through its binding.
    func test_should_tellNobody_when_theSamePathIsWrittenBack() {
        let model = model()
        model.path = [.album(MockLibrary.allAlbums[0])]
        let reader = Reader(model)
        let same = model.path
        model.path = same
        XCTAssertEqual(reader.draws, 1)
    }
}
