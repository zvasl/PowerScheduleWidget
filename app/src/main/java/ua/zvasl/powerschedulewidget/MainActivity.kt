package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.ToneGenerator
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.concurrent.Executors
import java.util.Locale

private object LapkaTestSession {
    @Volatile var enabled = false
        private set
    private val handler = Handler(Looper.getMainLooper())
    private var expiry: Runnable? = null
    private var onExpired: (() -> Unit)? = null

    fun activate(callback: () -> Unit) {
        enabled = true
        onExpired = callback
        touch()
    }

    fun touch() {
        if (!enabled) return
        expiry?.let { handler.removeCallbacks(it) }
        val task = Runnable {
            enabled = false
            onExpired?.invoke()
            onExpired = null
        }
        expiry = task
        handler.postDelayed(task, 15 * 60 * 1000L)
    }

    fun deactivate() {
        expiry?.let { handler.removeCallbacks(it) }
        expiry = null
        enabled = false
        onExpired = null
    }
}

class MainActivity : Activity() {
    private var versionTapCount = 0
    private val versionTapHandler = Handler(Looper.getMainLooper())
    private var versionTapReset: Runnable? = null
    private data class RegionOption(val title: String, val slug: String) {
        override fun toString() = title
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var keyInput: EditText
    private lateinit var sourceSpinner: Spinner
    private lateinit var lapkaPanel: LinearLayout
    private lateinit var scaleSettingsContainer: LinearLayout
    private var scaleDesign = "design1"
    private lateinit var regionSpinner: Spinner
    private lateinit var queueSpinner: Spinner
    private lateinit var powerOnQueueSpinner: Spinner
    private lateinit var powerOnPanel: LinearLayout
    private lateinit var widgetQueueSwitch: Switch
    private lateinit var powerOnQueueLabel: TextView
    private lateinit var lapkaQueueLabel: TextView
    private lateinit var intervalSpinner: Spinner
    private lateinit var statusView: TextView
    private lateinit var intervalsView: TextView
    private lateinit var updatedView: TextView
    private lateinit var keyStatusView: TextView
    private lateinit var notificationSwitch: Switch
    private lateinit var notificationStatusView: TextView
    private lateinit var notificationSettingsButton: Button
    private var currentData: ScheduleData? = null
    private var showingTomorrow = false
    private var settingsReady = false
    private val settingsHandler = Handler(Looper.getMainLooper())
    private var pendingSettingsSave: Runnable? = null
    private var previewTone: ToneGenerator? = null
    private var previewPlayer: MediaPlayer? = null
    private var pendingSoundPreview: Runnable? = null

    private val regions = listOf(
        RegionOption("Вінницька область", "vinnytsia"),
        RegionOption("Волинська область", "volyn"),
        RegionOption("Дніпропетровська область", "dnipro"),
        RegionOption("Донецька область", "donetsk"),
        RegionOption("Житомирська область", "zhytomyr"),
        RegionOption("Закарпатська область", "zakarpattia"),
        RegionOption("Запорізька область", "zaporizhzhia"),
        RegionOption("Івано-Франківська область", "ivano-frankivsk"),
        RegionOption("Київська область", "kyiv"),
        RegionOption("Кіровоградська область", "kirovohrad"),
        RegionOption("Львівська область", "lviv"),
        RegionOption("Миколаївська область", "mykolaiv"),
        RegionOption("Одеська область", "odesa"),
        RegionOption("Полтавська область", "poltava"),
        RegionOption("Рівненська область", "rivne"),
        RegionOption("Сумська область", "sumy"),
        RegionOption("Тернопільська область", "ternopil"),
        RegionOption("Харківська область", "kharkiv"),
        RegionOption("Херсонська область", "kherson"),
        RegionOption("Хмельницька область", "khmelnytskyi"),
        RegionOption("Черкаська область", "cherkasy"),
        RegionOption("Чернівецька область", "chernivtsi"),
        RegionOption("Чернігівська область", "chernihiv"),
        RegionOption("м. Київ", "kyiv-city")
    )

    private val queues = (1..6).flatMap { group -> (1..3).map { sub -> "$group.$sub" } }
    private val powerOnQueues = (1..6).flatMap { group -> (1..2).map { sub -> "$group.$sub" } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = SecureStore.prefs(this)
        val testMode = LapkaTestSession.enabled
        migrateScaleProfiles()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(16, 17, 20))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)

        content.addView(label("Графік відключень", 27f, Color.WHITE))
        val sourceCaption = label("Обраний регіон · Lapka API", 14f, 0xFFB8BBC2.toInt())
        content.addView(sourceCaption)
        statusView = label("Перевіряємо графік…", 22f, 0xFFFFD166.toInt()).apply { setPadding(0, 22, 0, 8) }
        content.addView(statusView)

        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.addView(Button(this).apply { text = "Сьогодні"; setOnClickListener { showingTomorrow = false; showData() } }, LinearLayout.LayoutParams(0, 48, 1f))
        tabs.addView(Button(this).apply { text = "Завтра"; setOnClickListener { showingTomorrow = true; showData() } }, LinearLayout.LayoutParams(0, 48, 1f))
        content.addView(tabs)

        intervalsView = label("Немає завантажених даних", 16f, Color.WHITE).apply { setPadding(0, 14, 0, 10) }
        content.addView(intervalsView)
        updatedView = label("", 12f, 0xFF9EA3AD.toInt())
        content.addView(updatedView)
        content.addView(Button(this).apply {
            text = "Відкрити офіційний графік ↗"
            setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://poweron.toe.com.ua/"))) }
        })
        content.addView(Button(this).apply {
            text = "Журнал оновлень · переглянути й копіювати"
            isAllCaps = false
            setOnClickListener { startActivity(Intent(this@MainActivity, UpdateHistoryActivity::class.java)) }
        })

        content.addView(label("Налаштування", 21f, Color.WHITE).apply { setPadding(0, 24, 0, 8) })
        if (testMode) {
            content.addView(Button(this).apply {
                text = "Вийти з тестового режиму Lapka"
                setOnClickListener {
                    LapkaTestSession.deactivate()
                    recreate()
                }
            }, LinearLayout.LayoutParams(-1, dp(46)))
        }
        val sourceLabel = label("Джерело графіка", 13f, 0xFFB8BBC2.toInt())
        sourceLabel.visibility = if (testMode) View.VISIBLE else View.GONE
        content.addView(sourceLabel)
        sourceSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(if (testMode) listOf("Lapka", "PowerOn") else listOf("PowerOn"))
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        sourceSpinner.visibility = if (testMode) View.VISIBLE else View.GONE
        content.addView(sourceSpinner, LinearLayout.LayoutParams(-1, dp(56)))
        lapkaPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(lapkaPanel)
        powerOnPanel = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(powerOnPanel)
        powerOnQueueLabel = label("Черга PowerOn", 13f, 0xFFB8BBC2.toInt())
        powerOnPanel.addView(powerOnQueueLabel)
        powerOnQueueSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(powerOnQueues)
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        powerOnPanel.addView(powerOnQueueSpinner, LinearLayout.LayoutParams(-1, dp(56)))
        widgetQueueSwitch = Switch(this).apply {
            text = "Дозволити вибір черги на віджеті"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = prefs.getBoolean("per_widget_queue_enabled", false)
        }
        content.addView(widgetQueueSwitch)
        widgetQueueSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("per_widget_queue_enabled", enabled).apply()
            updateQueueSelectionVisibility()
            WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
            ScheduleRefreshWorker.enqueue(this@MainActivity)
            ScheduleRefreshWorker.runNow(this@MainActivity, "settings_profile_or_design_change")
        }
        lapkaPanel.addView(label("Особистий API-ключ Lapka — зберігається зашифрованим на телефоні", 13f, 0xFFB8BBC2.toInt()))
        lapkaPanel.addView(label("API-КЛЮЧ LAPKA", 13f, 0xFFFFD166.toInt()))

        keyInput = EditText(this).apply {
            hint = "Вставте ключ lpk_live_…"
            setHintTextColor(0xFFB8BBC2.toInt())
            setTextColor(Color.WHITE)
            textSize = 16f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            gravity = Gravity.CENTER_VERTICAL
            setPadding(14, 8, 14, 8)
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        lapkaPanel.addView(keyInput, LinearLayout.LayoutParams(-1, dp(56)))
        val keySaved = SecureStore.apiKey(this).orEmpty().isNotBlank()
        keyStatusView = label(
            if (keySaved) "Ключ уже збережено. Введіть новий лише для заміни." else "Ключ ще не додано. Натисніть поле та вставте свій ключ.",
            12f, 0xFF9EA3AD.toInt()
        )
        lapkaPanel.addView(keyStatusView)

        lapkaPanel.addView(label("Область", 13f, 0xFFB8BBC2.toInt()))
        regionSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(regions.map { it.title })
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        lapkaPanel.addView(regionSpinner, LinearLayout.LayoutParams(-1, dp(56)))

        lapkaQueueLabel = label("Черга", 13f, 0xFFB8BBC2.toInt())
        lapkaPanel.addView(lapkaQueueLabel)
        queueSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(queues)
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        lapkaPanel.addView(queueSpinner, LinearLayout.LayoutParams(-1, dp(56)))

        content.addView(label("Частота оновлення", 13f, 0xFFB8BBC2.toInt()))
        intervalSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(listOf("Вимкнено · 0 хв", "5 хв", "15 хв", "30 хв", "60 хв", "120 хв"))
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        content.addView(intervalSpinner, LinearLayout.LayoutParams(-1, dp(56)))
        if (Build.VERSION.SDK_INT >= 31) {
            content.addView(label(
                "Для точнішого оновлення із заблокованим екраном дозвольте точні будильники Android.",
                12f, 0xFFB8BBC2.toInt()
            ))
            content.addView(Button(this).apply {
                text = "Дозволити точні фонові оновлення"
                isAllCaps = false
                setOnClickListener {
                    try {
                        startActivity(Intent(
                            android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        ))
                    } catch (_: Exception) {
                        startActivity(Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:$packageName")
                        ))
                    }
                }
            }, LinearLayout.LayoutParams(-1, dp(46)))
        }
        val manualRefreshSwitch = Switch(this).apply {
            text = "Ручне оновлення"
            setTextColor(Color.WHITE)
            isChecked = prefs.getBoolean("manual_refresh_enabled", true)
        }
        content.addView(manualRefreshSwitch, LinearLayout.LayoutParams(-1, dp(48)))
        manualRefreshSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("manual_refresh_enabled", enabled).apply()
        }

        val notificationSection = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        notificationSection.addView(label("Сповіщення", 16f, Color.WHITE).apply {
            setPadding(0, dp(18), 0, dp(6))
        })
        notificationSwitch = Switch(this).apply {
            text = "Сповіщати про зміни графіка"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = prefs.getBoolean("notifications_enabled", true)
            setOnCheckedChangeListener { _, enabled ->
                SecureStore.prefs(this@MainActivity).edit()
                    .putBoolean("notifications_enabled", enabled).apply()
                notificationSection.visibility = if (enabled) View.VISIBLE else View.GONE
                if (enabled) updateNotificationPermissionUi()
                scheduleAutomaticSettingsSave()
            }
        }
        notificationSection.addView(notificationSwitch)
        notificationStatusView = label("", 12f, 0xFFFFD166.toInt())
        notificationSection.addView(notificationStatusView)
        notificationSection.addView(Button(this).apply {
            text = "Тест сповіщення"
            setOnClickListener {
                val sent = ScheduleChangeNotification.show(this@MainActivity, 5102)
                Toast.makeText(
                    this@MainActivity,
                    if (sent) "Тестове сповіщення надіслано" else "Немає дозволу на сповіщення. Перевірте налаштування Android.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        notificationSettingsButton = Button(this).apply {
            text = "Відкрити налаштування дозволів"
            setOnClickListener {
                val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                }
                startActivity(intent)
            }
        }
        notificationSection.addView(notificationSettingsButton)
        addNotificationSoundSettings(notificationSection)
        notificationSection.visibility =
            if (prefs.getBoolean("notifications_enabled", true)) View.VISIBLE else View.GONE
        content.addView(notificationSection)
        addDesignSettings(content)

        lapkaPanel.addView(label("Щоб отримати особистий ключ, відкрийте кабінет розробника Lapka та увійдіть через Telegram:", 12f, 0xFFB8BBC2.toInt()))
        lapkaPanel.addView(label("ВІДКРИТИ КАБІНЕТ LAPKA · ВХІД ЧЕРЕЗ TELEGRAM ↗", 14f, 0xFFFFD166.toInt()).apply {
            setPadding(0, dp(10), 0, dp(10))
            paint.isUnderlineText = true
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://api.lapka.help/")))
            }
        })
        lapkaPanel.addView(label("Після створення вставте ключ у поле вище. Не надсилайте його нікому.", 12f, 0xFF9EA3AD.toInt()))

        // Keep the primary save/update action immediately above the app version footer.
        content.addView(Button(this).apply {
            text = "Зберегти й оновити"
            setOnClickListener { saveSettings() }
        }, LinearLayout.LayoutParams(-1, dp(52)))

        content.addView(Button(this).apply {
            text = "Резервна копія налаштувань"
            setOnClickListener { startActivity(Intent(this@MainActivity, SettingsBackupActivity::class.java)) }
        }, LinearLayout.LayoutParams(-1, dp(48)))

        // Show the installed app version at the bottom and leave room for Android navigation.
        val appVersion = packageManager.getPackageInfo(packageName, 0).versionName ?: "невідома"
        content.addView(label("Версія програми: $appVersion", 12f, 0xFF9EA3AD.toInt()).apply {
            setPadding(0, dp(24), 0, dp(8))
            isClickable = true
            setOnClickListener { handleVersionTap() }
        })
        content.addView(View(this), LinearLayout.LayoutParams(-1, dp(88)))

        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        showScheduleChangedDialogIfRequested(intent)

        val savedRegion = prefs.getString("region_slug", "ternopil") ?: "ternopil"
        regionSpinner.setSelection(regions.indexOfFirst { it.slug == savedRegion }.takeIf { it >= 0 } ?: regions.indexOfFirst { it.slug == "ternopil" })
        val savedQueue = prefs.getString("queue_id", "3.1") ?: "3.1"
        queueSpinner.setSelection(queues.indexOf(savedQueue).coerceAtLeast(0))
        val savedPowerOnQueue = prefs.getString("poweron_queue_id", "3.1") ?: "3.1"
        powerOnQueueSpinner.setSelection(powerOnQueues.indexOf(savedPowerOnQueue).coerceAtLeast(0))
        val selectedDesignSource = if (testMode) ScheduleRepository.source(this, scaleDesign) else "poweron"
        val initialRefreshMinutes = prefs.getInt("${selectedDesignSource}_refresh_minutes", 15)
        prefs.edit().putBoolean("automatic_refresh_enabled", initialRefreshMinutes > 0).apply()
        intervalSpinner.setSelection(listOf(0, 5, 15, 30, 60, 120).indexOf(initialRefreshMinutes).coerceAtLeast(0))
        sourceSpinner.setSelection(if (testMode && selectedDesignSource == "poweron") 1 else 0)
        fun updateSourcePanels() {
            val powerOn = !testMode || sourceSpinner.selectedItemPosition == 1
            lapkaPanel.visibility = if (testMode && !powerOn) View.VISIBLE else View.GONE
            powerOnPanel.visibility = if (powerOn) View.VISIBLE else View.GONE
            val refreshKey = if (powerOn) "poweron_refresh_minutes" else "lapka_refresh_minutes"
            val defaultRefresh = 15
            intervalSpinner.setSelection(listOf(0, 5, 15, 30, 60, 120).indexOf(prefs.getInt(refreshKey, defaultRefresh)).coerceAtLeast(0))
            sourceCaption.visibility = if (testMode) View.VISIBLE else View.GONE
            sourceCaption.text = if (powerOn) "Обране джерело · PowerOn" else "Обране джерело · Lapka API"
            if (::scaleSettingsContainer.isInitialized) renderScaleSettings()
        }
        sourceSpinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                updateSourcePanels()
                scheduleAutomaticSettingsSave()
            }
        }
        regionSpinner.onItemSelectedListener = automaticSaveListener()
        queueSpinner.onItemSelectedListener = automaticSaveListener()
        powerOnQueueSpinner.onItemSelectedListener = automaticSaveListener()
        intervalSpinner.onItemSelectedListener = automaticSaveListener()
        keyInput.setOnFocusChangeListener { _, hasFocus ->
            if (!hasFocus && keyInput.text.toString().isNotBlank()) scheduleAutomaticSettingsSave()
        }
        keyInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                scheduleAutomaticSettingsSave()
                keyInput.clearFocus()
                true
            } else false
        }
        updateSourcePanels()
        updateQueueSelectionVisibility()

        currentData = ScheduleRepository.cached(this)
        if (currentData != null) showData()
        updateNotificationPermissionUi()

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !prefs.getBoolean("notification_permission_requested", false)
        ) {
            prefs.edit().putBoolean("notification_permission_requested", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 5102)
        }
        settingsReady = true
    }

    override fun onResume() {
        super.onResume()
        if (::notificationStatusView.isInitialized) updateNotificationPermissionUi()
        // Returning to the settings screen must not start another API request or
        // reset the independent AlarmManager countdown. Refreshes are started by
        // explicit settings saves, widget actions, and the scheduled alarm.
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        showScheduleChangedDialogIfRequested(intent)
    }

    private fun showScheduleChangedDialogIfRequested(intent: Intent?) {
        if (intent?.getBooleanExtra(ScheduleChangeNotification.EXTRA_SHOW_DIALOG, false) != true) return
        intent.removeExtra(ScheduleChangeNotification.EXTRA_SHOW_DIALOG)
        android.app.AlertDialog.Builder(this)
            .setMessage("Графік відключень світла для твого регіону змінився! Знайди віджет «Графік світла», щоб побачити зміни в оновленому графіку.")
            .setPositiveButton("ОК") { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }

    /**
     * One shared sound profile for both widget designs.
     * The preview is played as the user changes voice or volume; no test button is needed.
     */
    private fun addNotificationSoundSettings(content: LinearLayout) {
        val prefs = SecureStore.prefs(this)
        val heading = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(18), 0, dp(4))
        }
        heading.addView(label("Звукові сповіщення", 18f, Color.WHITE), LinearLayout.LayoutParams(0, dp(48), 1f))
        val enabledSwitch = Switch(this).apply {
            contentDescription = "Звукові сповіщення"
            isChecked = prefs.getBoolean("sound_notifications_enabled", true)
        }
        heading.addView(enabledSwitch)
        content.addView(heading)
        content.addView(label("Ці параметри спільні для Design1 і Design2.", 12f, 0xFFB8BBC2.toInt()))
        val controls = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(controls)

        if (NotificationSoundSettings.voice(this) == "silent") {
            prefs.edit().putString("notification_voice", "female").apply()
        }
        controls.addView(label("Голос", 13f, 0xFFB8BBC2.toInt()))
        val voices = listOf("female", "male_1", "male_2", "signal", "system")
        val spinner = Spinner(this).apply {
            adapter = spinnerAdapter(listOf("Жіночий голос", "Чоловічий голос 1", "Чоловічий голос 2", "Лише сигнал", "Стандартний звук Android"))
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        controls.addView(spinner, LinearLayout.LayoutParams(-1, dp(56)))
        spinner.setSelection(voices.indexOf(NotificationSoundSettings.voice(this)).coerceAtLeast(0))
        var lastPosition = spinner.selectedItemPosition
        spinner.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position == lastPosition) return
                lastPosition = position
                if (voices[position] == "system") NotificationSoundSettings.saveCurrentSystemSound(this@MainActivity)
                prefs.edit().putString("notification_voice", voices[position]).apply()
                scheduleSoundPreview()
            }
        }

        val volumeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Гучність", 13f, 0xFFB8BBC2.toInt()), LinearLayout.LayoutParams(0, dp(32), 1f))
            addView(label("${NotificationSoundSettings.volume(this@MainActivity)}%", 13f, 0xFFFFD166.toInt()).also {
                it.tag = "notification_volume_label"
            }, LinearLayout.LayoutParams(dp(52), dp(32)))
        }
        controls.addView(volumeRow)
        val volume = SeekBar(this).apply {
            max = 100
            progress = NotificationSoundSettings.volume(this@MainActivity)
            contentDescription = "Гучність голосового сповіщення"
        }
        controls.addView(volume, LinearLayout.LayoutParams(-1, dp(34)))
        volume.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                volumeRow.findViewWithTag<TextView>("notification_volume_label")?.text = "${progress}%"
                if (fromUser) {
                    prefs.edit().putInt("notification_volume", progress).apply()
                    scheduleSoundPreview()
                }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
        controls.addView(label("Під час зміни гучності звук автоматично відтворюється для перевірки.", 12f, 0xFF9EA3AD.toInt()))
        controls.addView(label("Тихі години", 16f, Color.WHITE).apply { setPadding(0, dp(12), 0, dp(2)) })
        val quietSwitch = Switch(this).apply {
            text = "Не відтворювати звуки в заданий час"
            setTextColor(Color.WHITE)
            textSize = 14f
            isChecked = prefs.getBoolean("sound_quiet_enabled", false)
        }
        controls.addView(quietSwitch)
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val start = Button(this)
        val end = Button(this)
        fun saved(key: String, fallback: String) = prefs.getString(key, fallback) ?: fallback
        fun refreshTimes() {
            start.text = "З: ${saved("sound_quiet_start", NotificationSoundSettings.DEFAULT_START)}"
            end.text = "До: ${saved("sound_quiet_end", NotificationSoundSettings.DEFAULT_END)}"
            times.visibility = if (quietSwitch.isChecked) View.VISIBLE else View.GONE
        }
        fun choose(key: String, fallback: String) {
            val parts = saved(key, fallback).split(":")
            android.app.TimePickerDialog(this, { _, h, m ->
                prefs.edit().putString(key, "%02d:%02d".format(h, m)).apply()
                refreshTimes()
            }, parts.getOrNull(0)?.toIntOrNull() ?: 22, parts.getOrNull(1)?.toIntOrNull() ?: 0, true).show()
        }
        start.setOnClickListener { choose("sound_quiet_start", NotificationSoundSettings.DEFAULT_START) }
        end.setOnClickListener { choose("sound_quiet_end", NotificationSoundSettings.DEFAULT_END) }
        times.addView(start, LinearLayout.LayoutParams(0, dp(48), 1f))
        times.addView(end, LinearLayout.LayoutParams(0, dp(48), 1f))
        controls.addView(times)
        quietSwitch.setOnCheckedChangeListener { _, checked ->
            prefs.edit().putBoolean("sound_quiet_enabled", checked).apply()
            refreshTimes()
        }
        refreshTimes()
        controls.addView(label("Наприклад, 22:00–08:00. У цей час сповіщення залишаються, але без звуку.", 12f, 0xFF9EA3AD.toInt()))

        enabledSwitch.setOnCheckedChangeListener { _, enabled ->
            prefs.edit().putBoolean("sound_notifications_enabled", enabled).apply()
            controls.visibility = if (enabled) View.VISIBLE else View.GONE
            if (!enabled) {
                pendingSoundPreview?.let { settingsHandler.removeCallbacks(it) }
                pendingSoundPreview = null
                previewPlayer?.let { player ->
                    runCatching { if (player.isPlaying) player.stop() }
                    runCatching { player.release() }
                }
                previewPlayer = null
                previewTone?.let { tone -> runCatching { tone.stopTone() }; runCatching { tone.release() } }
                previewTone = null
            }
        }
        controls.visibility = if (enabledSwitch.isChecked) View.VISIBLE else View.GONE
    }

    private fun scheduleSoundPreview() {
        pendingSoundPreview?.let { settingsHandler.removeCallbacks(it) }
        val task = Runnable { previewNotificationSound() }
        pendingSoundPreview = task
        settingsHandler.postDelayed(task, 180)
    }

    private fun previewNotificationSound() {
        previewPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        previewPlayer = null
        previewTone?.release()
        previewTone = null

        val volume = NotificationSoundSettings.volume(this)
        if (volume <= 0) return

        val selected = NotificationSoundSettings.voice(this)
        if (selected == "silent") return

        fun playPreviewPlayer(player: MediaPlayer?) {
            if (player == null) return
            previewPlayer = player
            val level = volume / 100f
            player.setVolume(level, level)
            player.setOnCompletionListener {
                runCatching { it.release() }
                if (previewPlayer === it) previewPlayer = null
            }
            player.setOnErrorListener { mp, _, _ ->
                runCatching { mp.release() }
                if (previewPlayer === mp) previewPlayer = null
                true
            }
            runCatching { player.start() }.onFailure {
                runCatching { player.release() }
                if (previewPlayer === player) previewPlayer = null
            }
        }

        if (selected == "system") {
            val uri = NotificationSoundSettings.systemSoundUri(this) ?: return
            playPreviewPlayer(runCatching { NotificationAudioPlayback.fromUri(this, uri) }.getOrNull())
            return
        }

        val tone = runCatching {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, volume)
        }.getOrNull() ?: return
        previewTone = tone
        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
        settingsHandler.postDelayed({
            if (previewTone !== tone) return@postDelayed
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
            if (selected == "signal") return@postDelayed

            val soundRes = when (selected) {
                "male_1" -> R.raw.voice_male_1
                "male_2" -> R.raw.voice_male_2
                else -> R.raw.voice_female
            }
            settingsHandler.postDelayed({
                if (previewTone !== tone) return@postDelayed
                playPreviewPlayer(runCatching { NotificationAudioPlayback.fromRaw(this, soundRes) }.getOrNull())
            }, 140)
        }, 120)
    }

    private fun updateQueueSelectionVisibility() {
        if (!::widgetQueueSwitch.isInitialized) return
        val perWidget = widgetQueueSwitch.isChecked
        if (::powerOnQueueSpinner.isInitialized) {
            powerOnQueueSpinner.visibility = if (perWidget) View.GONE else View.VISIBLE
            powerOnQueueLabel.visibility = if (perWidget) View.GONE else View.VISIBLE
        }
        if (::queueSpinner.isInitialized) {
            queueSpinner.visibility = if (perWidget) View.GONE else View.VISIBLE
            lapkaQueueLabel.visibility = if (perWidget) View.GONE else View.VISIBLE
        }
    }

    private fun updateNotificationPermissionUi() {
        val enabled = SecureStore.prefs(this).getBoolean("notifications_enabled", true)
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val permissionGranted = Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        val notificationsAllowed = permissionGranted && manager.areNotificationsEnabled()
        notificationStatusView.text = when {
            !enabled -> "Сповіщення вимкнені в додатку."
            !notificationsAllowed -> "Немає дозволу на сповіщення. Увімкніть його в налаштуваннях Android."
            else -> "Сповіщення дозволені. Ви отримаєте повідомлення, якщо графік зміниться."
        }
        notificationStatusView.setTextColor(if (enabled && !notificationsAllowed) 0xFFFFD166.toInt() else 0xFF9EA3AD.toInt())
        notificationSettingsButton.visibility = if (enabled && !notificationsAllowed) View.VISIBLE else View.GONE
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun fieldBackground() = GradientDrawable().apply {
        setColor(0xFF25272D.toInt())
        setStroke(dp(1), 0xFF555B66.toInt())
        cornerRadius = dp(8).toFloat()
    }

    private fun spinnerAdapter(items: List<String>): ArrayAdapter<String> =
        object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, items) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                return (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    setPadding(dp(14), dp(8), dp(14), dp(8))
                }
            }
            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
                return (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE)
                    setBackgroundColor(0xFF25272D.toInt())
                    textSize = 16f
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
            }
        }.also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }

    private fun label(value: String, size: Float, color: Int) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        setPadding(0, 5, 0, 5)
    }

    private fun migrateScaleProfiles() {
        val prefs = SecureStore.prefs(this)
        val keys = listOf(
            "scale_all", "scale_title", "scale_tabs", "scale_date", "scale_status",
            "scale_status_icon", "scale_intervals", "scale_region", "scale_queue", "scale_widget_size",
            "scale_status_subtitle", "scale_no_outages", "scale_unpublished",
            "scale_total_count", "scale_scroll_arrow", "scale_updated",
            "scale_disclaimer", "scale_refresh_button", "scale_refresh_icon",
            "scale_settings_icon"
        )
        val editor = prefs.edit()
        listOf("design1", "design2").forEach { design ->
            keys.forEach { key ->
                val target = "${design}_${key}"
                val current = if (prefs.contains(target)) prefs.getInt(target, 100) else 100
                val lapkaKey = "lapka_${design}_${key}"
                val powerOnKey = "poweron_${design}_${key}"
                val lapkaValue = if (prefs.contains(lapkaKey)) prefs.getInt(lapkaKey, 100) else null
                val powerOnValue = if (prefs.contains(powerOnKey)) prefs.getInt(powerOnKey, 100) else null

                // Prefer an already-customized shared value. If an earlier build
                // created a default 100% shared value, recover a customized value
                // from either old source-specific profile instead of always taking
                // Lapka's default and silently discarding PowerOn's adjustments.
                val migrated = when {
                    current != 100 -> current
                    lapkaValue != null && lapkaValue != 100 -> lapkaValue
                    powerOnValue != null && powerOnValue != 100 -> powerOnValue
                    lapkaValue != null -> lapkaValue
                    powerOnValue != null -> powerOnValue
                    design == "design1" && prefs.contains(key) -> prefs.getInt(key, 100)
                    else -> 100
                }
                if (!prefs.contains(target) || (current == 100 && migrated != 100)) {
                    editor.putInt(target, migrated)
                }
            }
        }
        if (!prefs.contains("lapka_refresh_minutes") && prefs.contains("refresh_minutes")) {
            editor.putInt("lapka_refresh_minutes", prefs.getInt("refresh_minutes", 30))
        }
        // Preserve the previously selected source as the initial choice for both designs.
        listOf("design1", "design2").forEach { design ->
            val sourceKey = "schedule_source_$design"
            if (!prefs.contains(sourceKey)) editor.putString(sourceKey, prefs.getString("schedule_source", "lapka") ?: "lapka")
        }
        editor.putBoolean("design_scale_profiles_migrated", true).apply()
    }

    private fun addDesignSettings(content: LinearLayout) {
        content.addView(label("Дизайн віджета", 19f, Color.WHITE).apply { setPadding(0, dp(24), 0, dp(6)) })
        content.addView(label("Виберіть оформлення. Для кожного дизайну масштаби зберігаються окремо.", 12f, 0xFFB8BBC2.toInt()))
        val prefs = SecureStore.prefs(this)
        val selector = Spinner(this).apply { adapter = spinnerAdapter(listOf("Design1", "Design2")); background = fieldBackground(); minimumHeight = dp(54) }
        content.addView(selector, LinearLayout.LayoutParams(-1, dp(56)))
        scaleSettingsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(scaleSettingsContainer)
        scaleDesign = prefs.getString("widget_design", "design1") ?: "design1"
        if (scaleDesign != "design2") scaleDesign = "design1"
        selector.setSelection(if (scaleDesign == "design2") 1 else 0)
        renderScaleSettings()
        selector.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
                val next = if (position == 1) "design2" else "design1"
                if (next == scaleDesign) return
                scaleDesign = next
                prefs.edit().putString("widget_design", scaleDesign).apply()
                sourceSpinner.setSelection(if (ScheduleRepository.source(this@MainActivity, scaleDesign) == "poweron") 1 else 0)
                renderScaleSettings()
                currentData = ScheduleRepository.cached(this@MainActivity)
                WidgetUpdater.render(this@MainActivity, currentData)
                ScheduleRefreshWorker.enqueue(this@MainActivity)
                ScheduleRefreshWorker.runNow(this@MainActivity, "settings_profile_or_design_change")
                Toast.makeText(this@MainActivity, "Увімкнено ${if (scaleDesign == "design2") "Design2" else "Design1"}", Toast.LENGTH_SHORT).show()
            }
        }
    }
    private fun renderScaleSettings() {
        if (!::scaleSettingsContainer.isInitialized) return
        scaleSettingsContainer.removeAllViews()
        addScaleSettings(scaleSettingsContainer, scaleDesign)
    }

    private fun addScaleSettings(content: LinearLayout, design: String) {
        val scalePrefix = design
        val prefs = SecureStore.prefs(this)
        data class ScaleControl(val key: String, val title: String)
        val controls = listOf(
            ScaleControl("${scalePrefix}_scale_title", "Заголовок"),
            ScaleControl("${scalePrefix}_scale_region", "Назва області"),
            ScaleControl("${scalePrefix}_scale_queue", "Позначка черги"),
            ScaleControl("${scalePrefix}_scale_tabs", "Кнопки «Сьогодні / Завтра»"),
            ScaleControl("${scalePrefix}_scale_date", "Дата"),
            ScaleControl("${scalePrefix}_scale_status", "Статус світла"),
            ScaleControl("${scalePrefix}_scale_status_subtitle", "Пояснення під статусом"),
            ScaleControl("${scalePrefix}_scale_status_icon", "Іконка стану світла"),
            ScaleControl("${scalePrefix}_scale_intervals", "Години відключень"),
            ScaleControl("${scalePrefix}_scale_no_outages", "Повідомлення про відсутність відключень"),
            ScaleControl("${scalePrefix}_scale_unpublished", "Повідомлення про неопублікований графік"),
            ScaleControl("${scalePrefix}_scale_total_count", "Лічильник і підказка «Свайпни!»"),
            ScaleControl("${scalePrefix}_scale_scroll_arrow", "Стрілка прокручування"),
            ScaleControl("${scalePrefix}_scale_updated", "Час оновлення"),
            ScaleControl("${scalePrefix}_scale_disclaimer", "Дані можуть змінюватися"),
            ScaleControl("${scalePrefix}_scale_refresh_button", "Кнопка оновлення"),
            ScaleControl("${scalePrefix}_scale_refresh_icon", "Іконка оновлення"),
            ScaleControl("${scalePrefix}_scale_settings_icon", "Іконка налаштувань")
        )

        content.addView(label("Розмір усього віджета", 16f, Color.WHITE).apply {
            setPadding(0, dp(12), 0, dp(3))
        })
        content.addView(label("Змінює розмір усього віджета цілком, не змінюючи окремі налаштування тексту та іконок.", 12f, 0xFFB8BBC2.toInt()))
        val widgetSizeValue = label("${prefs.getInt("${scalePrefix}_scale_widget_size", 100)}%", 13f, 0xFFFFD166.toInt())
        val widgetSizeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Масштаб віджета", 14f, Color.WHITE), LinearLayout.LayoutParams(0, dp(30), 1f))
            addView(widgetSizeValue, LinearLayout.LayoutParams(dp(48), dp(30)))
        }
        content.addView(widgetSizeRow)
        val widgetSizeSeek = SeekBar(this).apply {
            max = 175
            progress = prefs.getInt("${scalePrefix}_scale_widget_size", 100).coerceIn(25, 200) - 25
            contentDescription = "Розмір усього віджета"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    widgetSizeValue.text = "${progress + 25}%"
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {
                    prefs.edit().putInt("${scalePrefix}_scale_widget_size", seekBar.progress + 25).apply()
                    WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
                }
            })
        }
        content.addView(widgetSizeSeek, LinearLayout.LayoutParams(-1, dp(30)))

        content.addView(label("Масштаб елементів", 18f, Color.WHITE).apply {
            setPadding(0, dp(14), 0, dp(4))
        })
        content.addView(label("Загальний масштаб застосовується до всіх елементів. Окремі розміри можна змінити нижче.", 12f, 0xFFB8BBC2.toInt()))

        val bars = mutableListOf<Pair<SeekBar, TextView>>()
        val globalValue = label("${prefs.getInt("${scalePrefix}_scale_all", 100)}%", 13f, 0xFFFFD166.toInt())
        val globalRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(label("Усі елементи", 14f, Color.WHITE), LinearLayout.LayoutParams(0, dp(30), 1f))
            addView(globalValue, LinearLayout.LayoutParams(dp(48), dp(30)))
        }
        content.addView(globalRow)
        val globalSeek = SeekBar(this).apply {
            max = 175
            progress = prefs.getInt("${scalePrefix}_scale_all", 100).coerceIn(25, 200) - 25
            contentDescription = "Загальний масштаб усіх елементів"
        }
        content.addView(globalSeek, LinearLayout.LayoutParams(-1, dp(30)))

        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val toggle = Button(this).apply {
            text = "Налаштувати окремі елементи ▾"
            isAllCaps = false
            setOnClickListener {
                val expanded = details.visibility != View.VISIBLE
                details.visibility = if (expanded) View.VISIBLE else View.GONE
                text = if (expanded) "Приховати окремі налаштування ▴" else "Налаштувати окремі елементи ▾"
            }
        }
        content.addView(toggle, LinearLayout.LayoutParams(-1, dp(42)))
        content.addView(details)

        fun updateGlobalValueColor() {
            val global = prefs.getInt("${scalePrefix}_scale_all", 100)
            val matches = controls.all { prefs.getInt(it.key, 100) == global }
            globalValue.setTextColor(if (matches) 0xFFFFD166.toInt() else 0xFF8A8F99.toInt())
        }
        globalSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                globalValue.text = "${progress + 25}%"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                val value = seekBar.progress + 25
                val editor = prefs.edit().putInt("${scalePrefix}_scale_all", value)
                controls.forEach { editor.putInt(it.key, value) }
                editor.apply()
                bars.forEach { (bar, text) ->
                    bar.progress = value - 25
                    text.text = "${value}%"
                }
                updateGlobalValueColor()
                WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
            }
        })

        controls.forEach { control ->
            val valueLabel = label("${prefs.getInt(control.key, 100)}%", 12f, 0xFFFFD166.toInt())
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(3), 0, 0)
                addView(label(control.title, 13f, Color.WHITE), LinearLayout.LayoutParams(0, dp(28), 1f))
                addView(valueLabel, LinearLayout.LayoutParams(dp(44), dp(28)))
            }
            details.addView(row)
            val seek = SeekBar(this).apply {
                max = 175
                progress = prefs.getInt(control.key, 100).coerceIn(25, 200) - 25
                contentDescription = control.title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        valueLabel.text = "${progress + 25}%"
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar) {
                        prefs.edit().putInt(control.key, seekBar.progress + 25).apply()
                        updateGlobalValueColor()
                        WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
                    }
                })
            }
            bars.add(seek to valueLabel)
            details.addView(seek, LinearLayout.LayoutParams(-1, dp(28)))
        }
        updateGlobalValueColor()

        content.addView(Button(this).apply {
            text = "Скинути масштаби"
            isAllCaps = false
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Скинути налаштування?")
                    .setMessage("Ви точно хочете скинути ці налаштування?")
                    .setPositiveButton("Так") { _, _ ->
                        val editor = prefs.edit().putInt("${scalePrefix}_scale_all", 100)
                            .putInt("${scalePrefix}_scale_widget_size", 100)
                        controls.forEach { editor.putInt(it.key, 100) }
                        widgetSizeSeek.progress = 75
                        widgetSizeValue.text = "100%"
                        editor.apply()
                        globalSeek.progress = 75
                        globalValue.text = "100%"
                        bars.forEach { (seek, value) ->
                            seek.progress = 75
                            value.text = "100%"
                        }
                        updateGlobalValueColor()
                        WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
                        Toast.makeText(this@MainActivity, "Масштаб скинуто до 100%", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Ні", null)
                    .show()
            }
        }, LinearLayout.LayoutParams(-1, dp(42)))
    }

    private fun automaticSaveListener() = object : android.widget.AdapterView.OnItemSelectedListener {
        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
        override fun onItemSelected(parent: android.widget.AdapterView<*>?, view: View?, position: Int, id: Long) {
            scheduleAutomaticSettingsSave()
        }
    }

    private fun scheduleAutomaticSettingsSave() {
        if (!settingsReady) return
        pendingSettingsSave?.let { settingsHandler.removeCallbacks(it) }
        val task = Runnable { saveSettings(clearKey = false, showToast = false) }
        pendingSettingsSave = task
        settingsHandler.postDelayed(task, 500)
    }

    private fun saveSettings(clearKey: Boolean = true, showToast: Boolean = true) {
        val prefs = SecureStore.prefs(this)
        val testMode = LapkaTestSession.enabled
        val selectedSource = if (testMode) {
            if (sourceSpinner.selectedItemPosition == 1) "poweron" else "lapka"
        } else {
            // Keep an already configured Lapka widget on its saved profile when the
            // test UI is hidden; normal-mode saves must not silently switch its source.
            ScheduleRepository.source(this, scaleDesign)
        }
        val selectedRegion = regions[regionSpinner.selectedItemPosition]
        val selectedQueue = queues[queueSpinner.selectedItemPosition]
        val selectedPowerOnQueue = powerOnQueues[powerOnQueueSpinner.selectedItemPosition]
        val newKey = if (testMode) keyInput.text.toString().trim() else ""
        if (newKey.isNotBlank()) SecureStore.saveApiKey(this, newKey)
        if (testMode) {
            val hasSavedKey = SecureStore.apiKey(this).orEmpty().isNotBlank()
            keyStatusView.text = if (hasSavedKey) {
                "Ключ збережено на цьому телефоні."
            } else {
                "Ключ не додано. Вставте особистий ключ Lapka."
            }
        }
        val mins = listOf(0, 5, 15, 30, 60, 120)[intervalSpinner.selectedItemPosition]
        val editor = prefs.edit()
        if (testMode) {
            editor.putString("schedule_source_${scaleDesign}", selectedSource)
                .putString("schedule_source", selectedSource)
                .putInt("${selectedSource}_refresh_minutes", mins)
                .putString("region_slug", selectedRegion.slug)
                .putString("queue_id", selectedQueue)
            if (selectedSource == "lapka") editor.putInt("refresh_minutes", mins)
        } else {
            // The visible interval control belongs to PowerOn in normal mode.
            // Do not overwrite Lapka's hidden refresh interval or its source profile.
            editor.putInt("poweron_refresh_minutes", mins)
        }
        // The selected interval is the single source of truth for automatic refresh.
        editor.putBoolean("automatic_refresh_enabled", mins > 0)
        editor.putString("poweron_queue_id", selectedPowerOnQueue)
        editor.apply()
        currentData = null
        statusView.text = "ОНОВЛЮЄМО ГРАФІК"
        statusView.setTextColor(0xFFFFD166.toInt())
        intervalsView.text = "Завантажуємо графік для нових налаштувань…"
        updatedView.text = ""
        WidgetUpdater.render(this, null, "Завантажуємо графік для нових налаштувань…")
        if (clearKey) keyInput.text.clear()
        ScheduleRefreshWorker.enqueue(this)
        refresh()
        if (showToast) Toast.makeText(this, "Налаштування збережено. Завантажуємо новий графік…", Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        // Any foreground/manual fetch restarts the five-minute countdown from completion.
        RefreshTimer.cancel(this)
        executor.execute {
            try {
                val data = ScheduleRepository.fetch(this)
                if (!ScheduleRepository.isCurrentData(this, data)) return@execute
                UpdateHistory.record(this, false, true, "Дані графіка успішно отримано")
                ScheduleRefreshWorker.enqueue(this)
                runOnUiThread {
                    if (!ScheduleRepository.isCurrentData(this, data)) return@runOnUiThread
                    currentData = data
                    showData()
                    WidgetUpdater.render(this, data)
                }
            } catch (e: StaleScheduleRequestException) {
                // Налаштування змінилися під час запиту: застарілу відповідь ігноруємо.
            } catch (e: Exception) {
                UpdateHistory.record(this, false, false, UpdateHistory.errorText(e))
                ScheduleRefreshWorker.enqueue(this)
                runOnUiThread {
                    val cached = ScheduleRepository.cached(this)
                    if (cached != null) {
                        currentData = cached
                        showData()
                        updatedView.text = "Кеш · оновлено о ${cached.updatedAt}\nПомилка оновлення: ${e.message ?: e.javaClass.simpleName}"
                        WidgetUpdater.render(this, cached)
                    } else {
                        statusView.text = e.message ?: "Не вдалося отримати графік"
                        if (ScheduleRepository.source(this) == "lapka" && SecureStore.apiKey(this).isNullOrBlank()) {
                            keyStatusView.text = "Ключ не знайдено у сховищі. Додайте його ще раз."
                        }
                        intervalsView.text = "Перевірте ключ та інтернет-з'єднання."
                        updatedView.text = ""
                        WidgetUpdater.render(this, null, statusView.text.toString())
                    }
                }
            }
        }
    }

    private fun showData() {
        val data = currentData ?: return
        val published = data.tomorrowPublished
        statusView.text = if (showingTomorrow) {
            if (published) "Графік на завтра опубліковано" else "Графік ще не опублікований"
        } else if (data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО"
        statusView.setTextColor(
            if (!showingTomorrow && data.isOffNow) 0xFFFF5B62.toInt()
            else if (showingTomorrow && !published) 0xFFFFD166.toInt()
            else 0xFF53D58A.toInt()
        )
        val list = if (showingTomorrow) data.tomorrowIntervals else data.todayIntervals
        intervalsView.text = if (showingTomorrow && !published) "${data.source} ще не отримало опублікований графік на завтра."
        else if (list.isEmpty()) "За опублікованим графіком відключень немає."
        else list.joinToString("\n") { "•  $it" }
        val activeTodayCount = IntervalFilter.activeToday(data.todayIntervals).size
        val skippedText = if (data.todaySkippedIndexes.isEmpty()) "немає" else data.todaySkippedIndexes.joinToString(", ")
        val sourceLine = if (LapkaTestSession.enabled) "Джерело: ${data.source}\n" else ""
        updatedView.text = "${sourceLine}Оновлено: ${data.updatedAt.ifBlank { "час не вказано" }}\nДіагностика: API ${data.todayRawCount}, оброблено ${data.todayIntervals.size}, активних ${activeTodayCount}, пропущені позиції: ${skippedText}"
    }

    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        if (LapkaTestSession.enabled) LapkaTestSession.touch()
        return super.dispatchTouchEvent(ev)
    }

    private fun handleVersionTap() {
        versionTapReset?.let { versionTapHandler.removeCallbacks(it) }
        versionTapCount++
        if (versionTapCount >= 10) {
            versionTapCount = 0
            val pin = EditText(this).apply {
                hint = "PIN-код"
                inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            }
            AlertDialog.Builder(this)
                .setTitle("Тестовий режим Lapka")
                .setMessage("Введіть PIN-код для доступу.")
                .setView(pin)
                .setNegativeButton("Скасувати", null)
                .setPositiveButton("Увійти") { _, _ ->
                    if (pin.text.toString() == "1970") {
                        LapkaTestSession.activate {
                            if (!isFinishing) runOnUiThread { recreate() }
                        }
                        recreate()
                    } else {
                        Toast.makeText(this, "Неправильний PIN-код", Toast.LENGTH_SHORT).show()
                    }
                }
                .show()
        } else {
            val reset = Runnable { versionTapCount = 0 }
            versionTapReset = reset
            versionTapHandler.postDelayed(reset, 5_000L)
        }
    }

    override fun onDestroy() {
        versionTapReset?.let { versionTapHandler.removeCallbacks(it) }
        if (isFinishing && LapkaTestSession.enabled) LapkaTestSession.deactivate()
        pendingSoundPreview?.let { settingsHandler.removeCallbacks(it) }
        previewPlayer?.let { player ->
            runCatching { if (player.isPlaying) player.stop() }
            runCatching { player.release() }
        }
        previewPlayer = null
        previewTone?.release()
        executor.shutdown()
        super.onDestroy()
    }
}
