package io.github.endymuhardin.elrsfleet

import android.app.Activity
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.security.SecureRandom
import java.util.concurrent.CancellationException
import java.util.concurrent.Executors

class MainActivity : Activity(), Screen.Events {

    /** IDLE: no device in progress. REVIEW: joined, waiting for the user. WAITING: sent, not checked yet. */
    private enum class Phase { IDLE, SCANNING, REVIEW, UPLOADING, WAITING, CHECKING }

    /**
     * One device being updated. [before] is what it reported, [expected] adds the new binding if there is one.
     * [discriminator] is unique to the image built for it.
     */
    private class Job(
        val before: DeviceReport,
        val expected: DeviceReport,
        val version: ElrsVersion,
        val discriminator: Int,
        val file: UploadFile,
        val network: Network,
    ) {
        val newBinding = expected !== before
    }

    private class ReadResult(val report: DeviceReport, val shareable: String, val job: Job?, val refusal: String?)

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val random = SecureRandom()
    private lateinit var hotspot: ElrsHotspot
    private lateinit var screen: Screen
    private lateinit var store: ReleaseStore

    private var phase = Phase.IDLE
    /** Changes with every step, so late results of a cancelled one are dropped. */
    private var stepId = 0
    private var job: Job? = null
    private var shareText: String? = null

    private var releasesLoaded = false
    private var chosen: ElrsRelease? = null
    private var files: ReleaseFiles? = null
    /** The download in progress, read by the worker to know when to stop. */
    @Volatile private var downloadId = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hotspot = ElrsHotspot(applicationContext, main)
        store = ReleaseStore(File(filesDir, "releases"))
        screen = Screen(this, this)
        setContentView(screen.root)
        screen.show(ScreenState.Ready)
        loadReleases()
    }

    override fun onDestroy() {
        stepId++
        downloadId++
        hotspot.leave()
        worker.shutdownNow()
        files?.close()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Android 13")
    override fun onBackPressed() {
        if (phase == Phase.UPLOADING) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onPrimary() {
        when (phase) {
            Phase.IDLE -> startScan()
            Phase.SCANNING -> finish(ScreenState.Ready)
            Phase.REVIEW -> upload()
            Phase.UPLOADING -> Unit
            Phase.WAITING -> join(Phase.CHECKING)
            Phase.CHECKING -> waitForCheck(null)
        }
    }

    override fun onSecondary() {
        when (phase) {
            Phase.IDLE -> finishAndRemoveTask()
            Phase.REVIEW, Phase.WAITING -> finish(ScreenState.Ready)
            Phase.SCANNING, Phase.UPLOADING, Phase.CHECKING -> Unit
        }
    }

    override fun onShare() {
        val text = checkNotNull(shareText) { "No report to share" }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.share_report)))
    }

    // Release files

    override fun onRetryDownload() = if (releasesLoaded) download() else loadReleases()

    override fun onVersionChosen(release: ElrsRelease?) {
        if (release == chosen) return
        chosen = release
        download()
    }

    private fun loadReleases() {
        screen.showLoadingVersions()
        worker.execute {
            val result = runCatching { ReleaseClient.fetch() }
            main.post { if (!isDestroyed) showReleases(result) }
        }
    }

    private fun showReleases(result: Result<List<ElrsRelease>>) {
        result.onSuccess {
            releasesLoaded = true
            screen.showReleases(it)
            screen.showNoFiles()
        }.onFailure { error ->
            Log.e(TAG, "Loading the release list failed", error)
            screen.showVersionsError(describe(error))
        }
    }

    private fun download() {
        val id = ++downloadId
        files?.close()
        files = null
        val release = chosen ?: return screen.showNoFiles()
        screen.showDownloading(release.version, 0)
        worker.execute {
            val result = runCatching {
                store.open(release) { percent ->
                    main.post { if (id == downloadId) screen.showDownloading(release.version, percent) }
                    id == downloadId
                }
            }
            main.post { if (id == downloadId) showDownload(result) else result.getOrNull()?.close() }
        }
    }

    private fun showDownload(result: Result<ReleaseFiles>) {
        result.onSuccess {
            files = it
            screen.showFilesReady()
        }.onFailure { error ->
            if (error is CancellationException) return
            Log.e(TAG, "Download failed", error)
            screen.showDownloadError(describe(error))
        }
    }

    // One device

    private fun startScan() {
        if (BindingPhrase.hasOuterSpace(screen.bindingPhrase())) {
            finish(ScreenState.Problem(getString(R.string.phrase_space)))
        } else {
            join(Phase.SCANNING)
        }
    }

    private fun join(newPhase: Phase) {
        if (!getSystemService(WifiManager::class.java).isWifiEnabled) {
            fail(newPhase, getString(R.string.wifi_off))
            return
        }
        if (newPhase == Phase.SCANNING) {
            job = null
            shareText = null
        }
        phase = newPhase
        val id = ++stepId
        screen.show(ScreenState.Joining)
        hotspot.join(object : ElrsHotspot.Listener {
            private var joined = false

            override fun onJoined(network: Network) {
                if (joined) return
                joined = true
                screen.show(ScreenState.Reading)
                if (newPhase == Phase.SCANNING) read(id, network) else check(id, network)
            }

            override fun onUnavailable() = fail(newPhase, getString(R.string.join_unavailable))

            // While uploading, the HTTP request reports the outcome.
            override fun onLost() {
                if (phase != Phase.UPLOADING) fail(newPhase, getString(R.string.connection_lost))
            }
        })
    }

    private fun read(id: Int, network: Network) {
        val release = checkNotNull(chosen) { "No version chosen" }
        val source = checkNotNull(files) { "No release files" }
        val discriminator = random.nextInt(Int.MAX_VALUE - 1) + 1
        val phrase = screen.bindingPhrase()
        val newUid = if (phrase.isEmpty()) null else BindingPhrase.uid(phrase)
        step(id, { readAndBuild(network, source, release.version, newUid, discriminator) }) { result ->
            result.onSuccess { showRead(it, release.version) }.onFailure { error ->
                if (error is OldFirmwareException) {
                    finish(ScreenState.OldFirmware(error.productName, error.version, error.reason))
                } else {
                    fail(Phase.SCANNING, describe(error))
                }
            }
        }
    }

    /** [newUid] is null to keep the device's own binding. */
    private fun readAndBuild(
        network: Network,
        source: ReleaseFiles,
        version: ElrsVersion,
        newUid: List<Int>?,
        discriminator: Int,
    ): ReadResult {
        val raw = ElrsClient(network).read()
        val report = DeviceReportParser.parse(raw)
        val shareable = ReportText.shareable(report, raw)
        return try {
            val change = versionChange(report.version, version)
            if (change == VersionChange.UNKNOWN) {
                throw NotSupportedException(getString(R.string.message_not_stable, report.version))
            }
            if (change == VersionChange.DOWNGRADE) checkDowngrade(report.version)
            val expected = if (newUid == null || report.isBoundTo(newUid)) report else report.withBinding(newUid)
            if (change == VersionChange.SAME && expected === report) return ReadResult(report, shareable, null, null)
            val file = source.buildUpload(expected, version, discriminator)
            ReadResult(report, shareable, Job(report, expected, version, discriminator, file, network), null)
        } catch (e: NotSupportedException) {
            ReadResult(report, shareable, null, e.message)
        }
    }

    private fun showRead(read: ReadResult, version: ElrsVersion) {
        shareText = read.shareable
        logReport(read.shareable)
        when {
            read.refusal != null -> finish(ScreenState.NotSupported(read.report, read.refusal))
            read.job == null -> finish(ScreenState.UpToDate(read.report))
            else -> {
                job = read.job
                phase = Phase.REVIEW
                Log.i(TAG, "Ready to install $version, ${read.job.file.name}, ${read.job.file.bytes.size} bytes")
                screen.show(ScreenState.Review(read.report, version, read.job.newBinding))
            }
        }
    }

    private fun upload() {
        val current = checkNotNull(job) { "No device to update" }
        phase = Phase.UPLOADING
        val id = ++stepId
        Log.i(TAG, "Upload started")
        screen.show(ScreenState.Uploading(current.before, current.version))
        var shown = -1
        val send = {
            ElrsClient(current.network).upload(current.file) { percent ->
                if (percent != shown) {
                    shown = percent
                    main.post { if (id == stepId) screen.showUploadProgress(percent) }
                }
            }
        }
        step(id, send) { result ->
            result.onSuccess { confirmed ->
                Log.i(TAG, if (confirmed) "Upload confirmed by the device" else "Upload sent, no answer from the device")
                waitForCheck(null)
            }.onFailure { finish(ScreenState.Problem(getString(R.string.upload_failed, describe(it)))) }
        }
    }

    private fun check(id: Int, network: Network) {
        val current = checkNotNull(job) { "No update to check" }
        val read = {
            val raw = ElrsClient(network).read()
            val report = DeviceReportParser.parse(raw)
            report to ReportText.shareable(report, raw)
        }
        step(id, read) { result ->
            result.onSuccess { (report, shareable) -> showCheck(current, report, shareable) }
                .onFailure { waitForCheck(describe(it)) }
        }
    }

    private fun showCheck(current: Job, report: DeviceReport, shareable: String) {
        shareText = shareable
        logReport(shareable)
        val previous = current.before.version
        val result = UpdateCheck.compare(current.expected, report, current.version, current.discriminator)
        Log.i(TAG, "Check: ${result.javaClass.simpleName}, $previous to ${report.version}")
        when (result) {
            CheckResult.Completed -> finish(ScreenState.Completed(report, previous, current.newBinding))
            is CheckResult.SettingsDiffer -> {
                Log.w(TAG, "Settings differ: ${result.differences}")
                finish(ScreenState.SettingsDiffer(report, previous, result.differences))
            }
            is CheckResult.NotUpdated ->
                waitForCheck(getString(R.string.check_not_updated, result.productName, result.version))
        }
    }

    /** Runs [work] on the worker thread and passes its result on, unless the step was cancelled meanwhile. */
    private fun <T> step(id: Int, work: () -> T, done: (Result<T>) -> Unit) {
        worker.execute {
            val result = runCatching(work)
            main.post {
                if (id == stepId) {
                    result.onFailure { Log.e(TAG, "$phase failed", it) }
                    done(result)
                }
            }
        }
    }

    private fun fail(failed: Phase, message: String) =
        if (failed == Phase.CHECKING) waitForCheck(message) else finish(ScreenState.Problem(message))

    private fun waitForCheck(problem: String?) {
        val current = checkNotNull(job) { "No update to check" }
        stepId++
        phase = Phase.WAITING
        hotspot.leave()
        screen.show(ScreenState.WaitingForCheck(current.before, current.version, problem))
    }

    private fun finish(state: ScreenState) {
        stepId++
        phase = Phase.IDLE
        job = null
        hotspot.leave()
        screen.show(state)
    }

    private fun describe(error: Throwable): String = error.message ?: error.toString()

    /** Debug builds only: lets test reports be collected with adb. The text is already redacted. */
    private fun logReport(text: String) {
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0) return
        Log.i(REPORT_TAG, "BEGIN")
        text.lineSequence().forEach { line -> line.chunked(LOG_CHUNK).forEach { Log.i(REPORT_TAG, it) } }
        Log.i(REPORT_TAG, "END")
    }

    private companion object {
        const val TAG = "ElrsFleet"
        const val REPORT_TAG = "ElrsReport"
        const val LOG_CHUNK = 3000
    }
}
