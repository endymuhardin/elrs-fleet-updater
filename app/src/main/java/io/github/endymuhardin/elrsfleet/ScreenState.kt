package io.github.endymuhardin.elrsfleet

sealed interface ScreenState {
    data object Ready : ScreenState
    data object Joining : ScreenState
    data object Reading : ScreenState
    class Review(val report: DeviceReport, val version: ElrsVersion, val newBinding: Boolean) : ScreenState
    class UpToDate(val report: DeviceReport) : ScreenState
    class NotSupported(val report: DeviceReport, val reason: String) : ScreenState
    class OldFirmware(val productName: String, val version: String, val reason: String) : ScreenState
    class Uploading(val report: DeviceReport, val version: ElrsVersion) : ScreenState
    /** Waits for the user to start the device's Wi-Fi again. [problem] says why the last check failed. */
    class WaitingForCheck(val report: DeviceReport, val version: ElrsVersion, val problem: String?) : ScreenState
    class Completed(val report: DeviceReport, val previousVersion: String, val newBinding: Boolean) : ScreenState
    class SettingsDiffer(val report: DeviceReport, val previousVersion: String, val differences: List<String>) : ScreenState
    class Problem(val message: String) : ScreenState
}
