import CoreLocation
import XCTest

@testable import tracelet_ios
@testable import TraceletSDK

private final class WhenInUseLocationManager: CLLocationManager {
    override var authorizationStatus: CLAuthorizationStatus { .authorizedWhenInUse }
}

final class PluginBackgroundRestoreTests: XCTestCase {
    func testWhenInUseBackgroundLaunchKeepsRecordingEnabled() {
        let plugin = TraceletIosPlugin()
        let sdk = TraceletSdk.shared
        let config = ["app": ["stopOnTerminate": false]]
        _ = sdk.ready(config: config)
        _ = sdk.reset(config)
        _ = sdk.ready(config: config)
        let originalManager = sdk.locationEngine.locationManager
        defer {
            UserDefaults.standard.removeObject(forKey: "com.tracelet.recording_paused")
            sdk.locationEngine.locationManager = originalManager
            _ = sdk.reset()
        }

        sdk.locationEngine.locationManager = WhenInUseLocationManager()
        sdk.stateManager.enabled = true
        sdk.stateManager.sessionTrackingMode = .continuous
        XCTAssertFalse(sdk.locationEngine.isTracking)
        XCTAssertFalse(sdk.configManager.getStopOnTerminate())
        XCTAssertEqual(sdk.locationEngine.getAuthorizationStatus(), 2)

        plugin.restoreContinuousTrackingOnBackgroundLaunch()

        XCTAssertTrue(sdk.stateManager.enabled)
    }
}
