import XCTest

/// End-to-end smoke test for the CHUNITHM chart preview: the toolbar entry on a song detail page
/// opens the page, waits for the mapping chart and bundled art, shows the playable stage and can
/// enter/leave fullscreen. Requires network for the catalog and chart/audio downloads on a fresh
/// simulator, like the other catalog tests.
@MainActor
final class ChartPreviewUITests: XCTestCase {
    private func capture(_ app: XCUIApplication, name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func openCatalog() -> XCUIApplication {
        continueAfterFailure = false
        let app = XCUIApplication()
        app.launchArguments = ["-AppleLanguages", "(zh-Hans)", "-AppleLocale", "zh_CN"]
        app.launch()

        let onboarding = app.buttons["onboarding-download"]
        if onboarding.waitForExistence(timeout: 10) {
            onboarding.tap()
        }
        let tab = app.tabBars.buttons["歌曲"]
        XCTAssertTrue(tab.waitForExistence(timeout: 300), "The catalog must finish its first resource download")
        tab.tap()
        return app
    }

    func testOpenChartPreviewFromSongDetail() {
        let app = openCatalog()
        let search = app.searchFields.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 20))
        search.tap()
        search.typeText("After the rain")

        let row = app.buttons.matching(NSPredicate(format: "identifier BEGINSWITH %@", "song-row-")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 90))
        row.tap()

        let preview = app.buttons["song-chart-preview"]
        XCTAssertTrue(preview.waitForExistence(timeout: 15), "Song detail must expose the chart preview action")
        capture(app, name: "song-detail-with-preview-action")
        preview.tap()

        let stage = app.otherElements["chart-preview-stage"]
        XCTAssertTrue(stage.waitForExistence(timeout: 150), "The chart, art and stage must become ready")
        let play = app.buttons["chart-preview-play"]
        XCTAssertTrue(play.waitForExistence(timeout: 30))
        // First preview converts the bundled SFX FLACs and decodes the track; the stage stays on a
        // "loading music" overlay until then. Playback starts automatically when it clears.
        XCTAssertTrue(app.staticTexts["正在加载音乐…"].waitForNonExistence(timeout: 120),
                      "The music track must finish preparing")
        XCTAssertFalse(app.staticTexts["音乐不可用，已切换到静音预览"].exists)
        // Let the auto-playing preview advance far enough to draw a real section of the chart.
        sleep(5)
        capture(app, name: "chart-preview-ready")

        // Pause and resume through the transport control.
        play.tap()
        sleep(1)
        capture(app, name: "chart-preview-paused")
        play.tap()
        sleep(2)

        // Fullscreen player: exit control must appear, and dismissing it restores the inline stage.
        let fullscreen = app.buttons["chart-preview-fullscreen"]
        XCTAssertTrue(fullscreen.waitForExistence(timeout: 5))
        fullscreen.tap()
        let exit = app.buttons["chart-preview-fullscreen-exit"]
        XCTAssertTrue(exit.waitForExistence(timeout: 10))
        sleep(3)
        capture(app, name: "chart-preview-fullscreen")
        // Tap the stage to reveal the fullscreen density timeline (gesture-enabled by default).
        app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        sleep(1)
        capture(app, name: "chart-preview-fullscreen-timeline")
        exit.tap()
        XCTAssertTrue(app.buttons["chart-preview-back"].waitForExistence(timeout: 10))

        app.buttons["chart-preview-back"].tap()
        XCTAssertTrue(app.buttons["song-chart-preview"].waitForExistence(timeout: 10))
    }
}
