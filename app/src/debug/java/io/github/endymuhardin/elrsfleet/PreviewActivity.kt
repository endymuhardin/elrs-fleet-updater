package io.github.endymuhardin.elrsfleet

import android.app.Activity
import android.os.Bundle
import android.util.Log
import android.widget.EditText
import android.widget.Spinner
import java.io.File
import kotlin.concurrent.thread

/**
 * adb shell am start -n io.github.endymuhardin.elrsfleet/.PreviewActivity --es state review --ei pick 1
 * State "compare" runs [ImageSummary] on files/compare instead.
 */
class PreviewActivity : Activity(), Screen.Events {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = Screen(this, this)
        setContentView(screen.root)
        screen.root.keepScreenOn = true
        screen.showReleases(listOf(ElrsVersion(4, 1, 0), ElrsVersion(4, 0, 1), ElrsVersion(4, 0, 0)).map { ElrsRelease(it, "") })
        screen.root.findViewById<Spinner>(R.id.versions).setSelection(intent.getIntExtra("pick", 0))
        intent.getStringExtra("phrase")?.let { screen.root.findViewById<EditText>(R.id.phrase).setText(it) }
        when (intent.getStringExtra("files")) {
            "downloading" -> screen.showDownloading(NEW, 45)
            "error" -> screen.showDownloadError("Download failed: no internet connection")
            else -> screen.showFilesReady()
        }
        val old = DeviceReportParser.parse(RawResponses(SAMPLE, "{}"))
        val updated = DeviceReportParser.parse(RawResponses(SAMPLE.replace("4.0.1", "4.1.0"), "{}"))
        screen.show(
            when (val name = intent.getStringExtra("state")) {
                "ready" -> ScreenState.Ready
                "joining" -> ScreenState.Joining
                "review" -> ScreenState.Review(old, NEW, false)
                "phrase" -> ScreenState.Review(updated, NEW, true)
                "phrasedone" -> ScreenState.Completed(updated, "4.1.0", true)
                "current" -> ScreenState.UpToDate(updated)
                "unsupported" -> ScreenState.NotSupported(old, "This device has a custom pin layout. Update it manually.")
                "old" -> ScreenState.OldFirmware("Generic ESP8285 5xPWM 2.4GHz RX", "3.2.1", "Versions before 3.3.0 do not report the active binding, so it could be lost.")
                "review3" -> ScreenState.Review(DeviceReportParser.parse(RawResponses(SAMPLE.replace("4.0.1", "3.3.0"), "{}")), NEW, false)
                "uploading" -> ScreenState.Uploading(old, NEW)
                "waiting" -> ScreenState.WaitingForCheck(old, NEW, null)
                "checkfailed" -> ScreenState.WaitingForCheck(old, NEW, getString(R.string.join_unavailable))
                "completed" -> ScreenState.Completed(updated, "4.0.1", false)
                "differ" -> ScreenState.SettingsDiffer(updated, "4.0.1", listOf("rcvr-uart-baud: 115200, now 420000"))
                "compare" -> {
                    compare()
                    ScreenState.Reading
                }
                else -> error("Unknown state '$name'")
            },
        )
        screen.showUploadProgress(60)
    }

    private fun compare() = thread {
        Log.i("ElrsCompare", "started")
        ImageSummary.run(File(filesDir, "compare"))
        Log.i("ElrsCompare", "finished")
    }

    override fun onPrimary() = Unit
    override fun onSecondary() = Unit
    override fun onShare() = Unit
    override fun onRetryDownload() = Unit
    override fun onVersionChosen(release: ElrsRelease?) = Unit

    private companion object {
        val NEW = ElrsVersion(4, 1, 0)
        const val SAMPLE = """{"options":{"uid":[1,2,3,4,5,6],"wifi-on-interval":60,"rcvr-uart-baud":420000,
            "lock-on-first-connection":true,"is-airport":false,"domain":0},
            "config":{"uid":[1,2,3,4,5,6],"pwm":[{},{},{},{},{},{}]},
            "settings":{"product_name":"RadioMaster ER6 2.4GHz Diversity+6xPWM RX","lua_name":"RM ER6","uidtype":"Bound",
            "target":"UNIFIED_ESP32_2400_RX","version":"4.0.1","module-type":"RX","custom_hardware":false,
            "has_low_band":false,"has_high_band":true,"reg_domain_high":"ISM2G4"}}"""
    }
}
