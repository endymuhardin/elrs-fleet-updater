package io.github.endymuhardin.elrsfleet

import android.app.Activity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView

/** The app's only screen. The panel colour shows the state at a glance. */
class Screen(private val activity: Activity, private val events: Events) {

    interface Events {
        fun onPrimary()
        fun onSecondary()
        fun onShare()
        fun onRetryDownload()
        fun onVersionChosen(release: ElrsRelease?)
    }

    val root: View = activity.layoutInflater.inflate(R.layout.screen, null)

    private val panel: LinearLayout = root.findViewById(R.id.panel)
    private val headline: TextView = root.findViewById(R.id.headline)
    private val versionsLine: TextView = root.findViewById(R.id.versions_line)
    private val message: TextView = root.findViewById(R.id.message)
    private val progress: ProgressBar = root.findViewById(R.id.progress)
    private val notice: TextView = root.findViewById(R.id.notice)
    private val facts: LinearLayout = root.findViewById(R.id.facts)
    private val toggleOptions: Button = root.findViewById(R.id.toggle_options)
    private val options: LinearLayout = root.findViewById(R.id.options)
    private val phrase: EditText = root.findViewById(R.id.phrase)
    private val versions: Spinner = root.findViewById(R.id.versions)
    private val versionsMessage: TextView = root.findViewById(R.id.versions_message)
    private val retry: Button = root.findViewById(R.id.retry_versions)
    private val downloadMessage: TextView = root.findViewById(R.id.download_message)
    private val primary: Button = root.findViewById(R.id.action)
    private val secondary: Button = root.findViewById(R.id.secondary)

    private var state: ScreenState = ScreenState.Ready
    private var releases: List<ElrsRelease> = emptyList()
    private var filesReady = false

    init {
        primary.setOnClickListener { events.onPrimary() }
        secondary.setOnClickListener { events.onSecondary() }
        retry.setOnClickListener { events.onRetryDownload() }
        toggleOptions.setOnClickListener { showOptions(options.visibility != View.VISIBLE) }
        versions.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            // Position 0 is the prompt.
            override fun onItemSelected(parent: AdapterView<*>, view: View?, position: Int, id: Long) =
                events.onVersionChosen(if (position > 0) releases[position - 1] else null)

            override fun onNothingSelected(parent: AdapterView<*>) = Unit
        }
        applyInsets()
    }

    fun show(newState: ScreenState) {
        state = newState
        versionsLine.visibility = View.GONE
        progress.visibility = View.GONE
        notice.visibility = visible(newState == ScreenState.Ready)
        facts.removeAllViews()
        options.removeAllViews()
        toggleOptions.visibility = View.GONE
        options.visibility = View.GONE
        root.keepScreenOn = newState is ScreenState.Uploading
        when (newState) {
            ScreenState.Ready -> panel(R.color.state_ready, text(R.string.ready_title), text(R.string.ready_message))
            ScreenState.Joining -> working(text(R.string.joining_title), text(R.string.joining_message))
            ScreenState.Reading -> working(text(R.string.reading_title), text(R.string.reading_message))
            is ScreenState.Review -> showReview(newState)
            is ScreenState.UpToDate -> {
                panel(R.color.state_current, newState.report.productName, text(R.string.message_current))
                showVersionsLine(newState.report.version)
                showReport(newState.report)
            }
            is ScreenState.NotSupported -> {
                val body = activity.getString(R.string.message_not_supported, newState.reason)
                panel(R.color.state_problem, newState.report.productName, body)
                showVersionsLine(newState.report.version)
                showReport(newState.report)
            }
            is ScreenState.OldFirmware -> {
                panel(R.color.state_update, newState.productName, activity.getString(R.string.message_old_firmware, newState.reason))
                showVersionsLine(newState.version)
            }
            is ScreenState.Uploading -> {
                working(newState.report.productName, text(R.string.uploading_message))
                showVersionsLine(change(newState.report.version, newState.version.toString()))
                progress.isIndeterminate = false
                progress.progress = 0
            }
            is ScreenState.WaitingForCheck -> showWaiting(newState)
            is ScreenState.Completed -> {
                panel(R.color.state_current, newState.report.productName, text(if (newState.newBinding) R.string.message_completed_phrase else R.string.message_completed))
                showVersionsLine(change(newState.previousVersion, newState.report.version))
                showReport(newState.report)
            }
            is ScreenState.SettingsDiffer -> {
                val body = activity.getString(R.string.message_settings_differ, newState.differences.joinToString("\n"))
                panel(R.color.state_update, newState.report.productName, body)
                showVersionsLine(change(newState.previousVersion, newState.report.version))
                showReport(newState.report)
            }
            is ScreenState.Problem -> panel(R.color.state_problem, text(R.string.problem_title), newState.message)
        }
        updateControls()
    }

    /** Empty to keep each device's own binding. */
    fun bindingPhrase(): String = phrase.text.toString()

    fun showUploadProgress(percent: Int) {
        progress.progress = percent
    }

    fun showLoadingVersions() = showVersionsMessage(text(R.string.loading_versions), canRetry = false)

    fun showVersionsError(error: String) = showVersionsMessage(error, canRetry = true)

    fun showReleases(loaded: List<ElrsRelease>) {
        releases = loaded
        val labels = listOf(text(R.string.choose_version)) +
            loaded.map { activity.getString(R.string.version_item, it.version) }
        versions.adapter = ArrayAdapter(activity, R.layout.item_version, labels)
        versions.visibility = View.VISIBLE
        versionsMessage.visibility = View.GONE
        retry.visibility = View.GONE
    }

    fun showNoFiles() = showDownload(null, canRetry = false, ready = false)

    fun showDownloading(version: ElrsVersion, percent: Int) =
        showDownload(activity.getString(R.string.downloading, version, percent), canRetry = false, ready = false)

    fun showDownloadError(error: String) = showDownload(error, canRetry = true, ready = false)

    fun showFilesReady() = showDownload(null, canRetry = false, ready = true)

    private fun showDownload(value: String?, canRetry: Boolean, ready: Boolean) {
        filesReady = ready
        downloadMessage.text = value
        downloadMessage.visibility = visible(value != null)
        retry.visibility = visible(canRetry)
        updateControls()
    }

    private fun updateControls() {
        val current = state
        // States with no device in progress: the version can change, and the main button starts a scan.
        val idle = when (current) {
            ScreenState.Ready, is ScreenState.UpToDate, is ScreenState.NotSupported, is ScreenState.Completed,
            is ScreenState.SettingsDiffer, is ScreenState.OldFirmware, is ScreenState.Problem -> true
            ScreenState.Joining, ScreenState.Reading, is ScreenState.Review, is ScreenState.Uploading,
            is ScreenState.WaitingForCheck -> false
        }
        versions.isEnabled = idle
        phrase.isEnabled = idle
        primary.isEnabled = if (idle) filesReady else current !is ScreenState.Uploading
        primary.text = when (current) {
            ScreenState.Ready, is ScreenState.Problem -> text(R.string.scan)
            ScreenState.Joining, ScreenState.Reading -> text(R.string.cancel)
            is ScreenState.Review ->
                if (current.report.version == current.version.toString()) {
                    text(R.string.set_phrase)
                } else {
                    activity.getString(R.string.install_version, current.version)
                }
            is ScreenState.Uploading -> text(R.string.uploading_button)
            is ScreenState.WaitingForCheck -> text(R.string.check_update)
            else -> text(R.string.next_device)
        }
        val second = when (current) {
            is ScreenState.Review -> R.string.cancel
            is ScreenState.WaitingForCheck -> R.string.skip_check
            else -> if (idle) R.string.quit else null
        }
        secondary.visibility = if (second == null) View.INVISIBLE else View.VISIBLE
        if (second != null) secondary.setText(second)
    }

    private fun showReview(review: ScreenState.Review) {
        val current = checkNotNull(ElrsVersion.parseStable(review.report.version)) { "Not a stable release" }
        val body = text(
            when {
                current.major < review.version.major ->
                    if (review.newBinding) R.string.message_major_upgrade_phrase else R.string.message_major_upgrade
                review.newBinding -> R.string.message_new_phrase
                current > review.version -> R.string.message_downgrade
                else -> R.string.message_upgrade
            },
        )
        panel(R.color.state_update, review.report.productName, body)
        showVersionsLine(change(review.report.version, review.version.toString()))
        showReport(review.report)
    }

    private fun showWaiting(waiting: ScreenState.WaitingForCheck) {
        val receiver = waiting.report.moduleType == ModuleType.RX
        val instructions = text(if (receiver) R.string.check_message_rx else R.string.check_message_tx)
        if (waiting.problem == null) {
            panel(R.color.state_ready, text(R.string.check_title), instructions)
        } else {
            val body = activity.getString(R.string.check_problem, waiting.problem, instructions)
            panel(R.color.state_problem, text(R.string.problem_title), body)
        }
    }

    private fun showReport(report: DeviceReport) {
        addRow(facts, R.string.fact_type, text(if (report.moduleType == ModuleType.RX) R.string.type_rx else R.string.type_tx))
        addRow(facts, R.string.fact_region, report.regulatoryDomain)
        addRow(facts, R.string.fact_binding, report.uidType)
        if (report.pwmOutputs > 0) addRow(facts, R.string.fact_pwm, report.pwmOutputs.toString())
        addRow(facts, R.string.fact_layout, text(if (report.customHardware) R.string.layout_custom else R.string.layout_standard))
        addRow(options, R.string.fact_firmware_build, report.target)
        ReportText.options(report).forEach { (name, value) -> addRow(options, name, value) }
        val share = LayoutInflater.from(activity).inflate(R.layout.button_share, options, false)
        share.setOnClickListener { events.onShare() }
        options.addView(share)
        toggleOptions.visibility = View.VISIBLE
        showOptions(false)
    }

    private fun working(title: String, body: String) {
        panel(R.color.state_working, title, body)
        progress.isIndeterminate = true
        progress.visibility = View.VISIBLE
    }

    private fun showVersionsLine(value: String) {
        versionsLine.text = value
        versionsLine.visibility = View.VISIBLE
    }

    private fun change(from: String, to: String): String =
        if (from == to) to else activity.getString(R.string.version_change, from, to)

    private fun panel(background: Int, title: String, body: String) {
        val lightPanel = background == R.color.state_update
        val foreground = activity.getColor(if (lightPanel) R.color.ink else R.color.on_dark)
        panel.setBackgroundColor(activity.getColor(background))
        headline.text = title
        message.text = body
        listOf(headline, versionsLine, message).forEach { it.setTextColor(foreground) }
        setSystemBars(darkStatusIcons = lightPanel)
    }

    private fun showOptions(show: Boolean) {
        options.visibility = visible(show)
        toggleOptions.setText(if (show) R.string.hide_options else R.string.show_options)
    }

    private fun showVersionsMessage(value: String, canRetry: Boolean) {
        versions.visibility = View.GONE
        versionsMessage.text = value
        versionsMessage.visibility = View.VISIBLE
        retry.visibility = visible(canRetry)
    }

    private fun addRow(parent: ViewGroup, name: Int, value: String) = addRow(parent, text(name), value)

    private fun addRow(parent: ViewGroup, name: String, value: String) {
        val row = LayoutInflater.from(activity).inflate(R.layout.item_fact, parent, false)
        row.findViewById<TextView>(R.id.fact_name).text = name
        row.findViewById<TextView>(R.id.fact_value).text = value
        parent.addView(row)
    }

    @Suppress("DEPRECATION")
    private fun setSystemBars(darkStatusIcons: Boolean) {
        root.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR or
            if (darkStatusIcons) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
    }

    /** The panel runs behind the status bar; everything else stays clear of the system bars. */
    @Suppress("DEPRECATION")
    private fun applyInsets() {
        val side = dp(20)
        panel.setPadding(side, dp(24), side, dp(24))
        root.setOnApplyWindowInsetsListener { view, insets ->
            panel.setPadding(side, insets.systemWindowInsetTop + dp(24), side, dp(24))
            view.setPadding(insets.systemWindowInsetLeft, 0, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            insets
        }
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()

    private fun text(id: Int): String = activity.getString(id)

    private fun visible(show: Boolean): Int = if (show) View.VISIBLE else View.GONE
}
