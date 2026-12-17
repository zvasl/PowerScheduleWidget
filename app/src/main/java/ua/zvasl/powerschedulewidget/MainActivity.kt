package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.app.NotificationManager
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private data class RegionOption(val title: String, val slug: String) {
        override fun toString() = title
    }

    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var keyInput: EditText
    private lateinit var regionSpinner: Spinner
    private lateinit var queueSpinner: Spinner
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = SecureStore.prefs(this)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(Color.rgb(16, 17, 20))
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)

        content.addView(label("Графік відключень", 27f, Color.WHITE))
        content.addView(label("Обраний регіон · Lapka API", 14f, 0xFFB8BBC2.toInt()))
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

        content.addView(label("Налаштування", 21f, Color.WHITE).apply { setPadding(0, 24, 0, 8) })
        content.addView(label("Особистий API-ключ Lapka — зберігається зашифрованим на телефоні", 13f, 0xFFB8BBC2.toInt()))
        content.addView(label("API-КЛЮЧ LAPKA", 13f, 0xFFFFD166.toInt()))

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
        content.addView(keyInput, LinearLayout.LayoutParams(-1, dp(56)))
        val keySaved = SecureStore.apiKey(this).orEmpty().isNotBlank()
        keyStatusView = label(
            if (keySaved) "Ключ уже збережено. Введіть новий лише для заміни." else "Ключ ще не додано. Натисніть поле та вставте свій ключ.",
            12f, 0xFF9EA3AD.toInt()
        )
        content.addView(keyStatusView)

        content.addView(label("Область", 13f, 0xFFB8BBC2.toInt()))
        regionSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(regions.map { it.title })
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        content.addView(regionSpinner, LinearLayout.LayoutParams(-1, dp(56)))

        content.addView(label("Черга", 13f, 0xFFB8BBC2.toInt()))
        queueSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(queues)
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        content.addView(queueSpinner, LinearLayout.LayoutParams(-1, dp(56)))

        content.addView(label("Частота оновлення", 13f, 0xFFB8BBC2.toInt()))
        intervalSpinner = Spinner(this).apply {
            adapter = spinnerAdapter(listOf("15 хв", "30 хв", "60 хв", "120 хв"))
            background = fieldBackground()
            minimumHeight = dp(54)
        }
        content.addView(intervalSpinner, LinearLayout.LayoutParams(-1, dp(56)))

        content.addView(label("Сповіщення", 16f, Color.WHITE).apply { setPadding(0, dp(18), 0, dp(6)) })
        notificationSwitch = Switch(this).apply {
            text = "Сповіщати про зміни графіка"
            setTextColor(Color.WHITE)
            textSize = 15f
            isChecked = prefs.getBoolean("notifications_enabled", true)
            setOnCheckedChangeListener { _, enabled ->
                SecureStore.prefs(this@MainActivity).edit()
                    .putBoolean("notifications_enabled", enabled).apply()
                updateNotificationPermissionUi()
            }
        }
        content.addView(notificationSwitch)
        notificationStatusView = label("", 12f, 0xFFFFD166.toInt())
        content.addView(notificationStatusView)
        notificationSettingsButton = Button(this).apply {
            text = "Відкрити налаштування дозволів"
            setOnClickListener {
                val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                }
                startActivity(intent)
            }
        }
        content.addView(notificationSettingsButton)

        addScaleSettings(content)

        content.addView(Button(this).apply { text = "Зберегти налаштування"; setOnClickListener { saveSettings() } })
        content.addView(Button(this).apply { text = "Оновити зараз"; setOnClickListener { saveSettings(); refresh() } })
        content.addView(label("Щоб отримати особистий ключ, відкрийте кабінет розробника Lapka та увійдіть через Telegram:", 12f, 0xFFB8BBC2.toInt()))
        content.addView(label("ВІДКРИТИ КАБІНЕТ LAPKA · ВХІД ЧЕРЕЗ TELEGRAM ↗", 14f, 0xFFFFD166.toInt()).apply {
            setPadding(0, dp(10), 0, dp(10))
            paint.isUnderlineText = true
            setOnClickListener {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://api.lapka.help/")))
            }
        })
        content.addView(label("Після створення вставте ключ у поле вище. Не надсилайте його нікому.", 12f, 0xFF9EA3AD.toInt()))

        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)

        val savedRegion = prefs.getString("region_slug", "ternopil") ?: "ternopil"
        regionSpinner.setSelection(regions.indexOfFirst { it.slug == savedRegion }.takeIf { it >= 0 } ?: regions.indexOfFirst { it.slug == "ternopil" })
        val savedQueue = prefs.getString("queue_id", "3.1") ?: "3.1"
        queueSpinner.setSelection(queues.indexOf(savedQueue).coerceAtLeast(0))
        intervalSpinner.setSelection(listOf(15, 30, 60, 120).indexOf(prefs.getInt("refresh_minutes", 30)).coerceAtLeast(0))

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
    }

    override fun onResume() {
        super.onResume()
        if (::notificationStatusView.isInitialized) updateNotificationPermissionUi()
        refresh()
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

    private fun addScaleSettings(content: LinearLayout) {
        content.addView(label("Масштаб елементів віджета", 19f, Color.WHITE).apply {
            setPadding(0, dp(24), 0, dp(6))
        })
        content.addView(label(
            "Налаштуйте кожен елемент окремо. Значення 100% відповідає початковому вигляду версії 0.7.21.",
            12f, 0xFFB8BBC2.toInt()
        ))

        data class ScaleControl(val key: String, val title: String, val base: Int)
        val controls = listOf(
            ScaleControl("scale_title", "Назва «Графік відключень»", 100),
            ScaleControl("scale_tabs", "Вкладки «Сьогодні / Завтра»", 100),
            ScaleControl("scale_date", "Дата", 100),
            ScaleControl("scale_status", "Статус «Є світло / Немає світла»", 100),
            ScaleControl("scale_intervals", "Години відключень", 100),
            ScaleControl("scale_updated", "Час останнього оновлення", 100),
            ScaleControl("scale_refresh_button", "Кнопка «Оновити»", 100),
            ScaleControl("scale_refresh_icon", "Іконка оновлення", 100),
            ScaleControl("scale_settings_icon", "Іконка налаштувань", 100)
        )
        val prefs = SecureStore.prefs(this)
        val bars = mutableListOf<Pair<SeekBar, TextView>>()

        controls.forEach { control ->
            content.addView(label(control.title, 14f, Color.WHITE).apply {
                setPadding(0, dp(12), 0, dp(2))
            })
            val valueLabel = label("${prefs.getInt(control.key, 100)}%", 12f, 0xFFFFD166.toInt())
            content.addView(valueLabel)
            val seek = SeekBar(this).apply {
                max = 80
                progress = (prefs.getInt(control.key, 100).coerceIn(70, 150) - 70)
                contentDescription = control.title
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                        valueLabel.text = "${progress + 70}%"
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar) {
                        prefs.edit().putInt(control.key, seekBar.progress + 70).apply()
                        WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
                    }
                })
            }
            bars.add(seek to valueLabel)
            content.addView(seek, LinearLayout.LayoutParams(-1, dp(42)))
        }

        content.addView(Button(this).apply {
            text = "Скинути масштаб до вигляду 0.7.21"
            setOnClickListener {
                val editor = prefs.edit()
                controls.forEach { editor.putInt(it.key, 100) }
                editor.apply()
                bars.forEach { (seek, value) ->
                    seek.progress = 30
                    value.text = "100%"
                }
                WidgetUpdater.render(this@MainActivity, ScheduleRepository.cached(this@MainActivity))
                Toast.makeText(this@MainActivity, "Початковий масштаб 0.7.21 відновлено", Toast.LENGTH_SHORT).show()
            }
        })
    }

    private fun saveSettings() {
        val selectedRegion = regions[regionSpinner.selectedItemPosition]
        val selectedQueue = queues[queueSpinner.selectedItemPosition]
        val newKey = keyInput.text.toString().trim()
        if (newKey.isNotBlank()) SecureStore.saveApiKey(this, newKey)
        val hasSavedKey = SecureStore.apiKey(this).orEmpty().isNotBlank()
        keyStatusView.text = if (hasSavedKey) {
            "Ключ збережено на цьому телефоні."
        } else {
            "Ключ не додано. Вставте особистий ключ Lapka."
        }
        val mins = listOf(15, 30, 60, 120)[intervalSpinner.selectedItemPosition]
        SecureStore.prefs(this).edit()
            .putString("region_slug", selectedRegion.slug)
            .putString("queue_id", selectedQueue)
            .putInt("refresh_minutes", mins)
            .apply()
        ScheduleRefreshWorker.enqueue(this)
        ScheduleRefreshWorker.runNow(this)
        keyInput.text.clear()
        Toast.makeText(this, "Налаштування збережено", Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        executor.execute {
            try {
                val data = ScheduleRepository.fetch(this)
                runOnUiThread { currentData = data; showData(); WidgetUpdater.render(this, data) }
            } catch (e: Exception) {
                runOnUiThread {
                    val cached = currentData ?: ScheduleRepository.cached(this)
                    if (cached != null) {
                        currentData = cached
                        showData()
                        updatedView.text = "Кеш · оновлено о ${cached.updatedAt}"
                        WidgetUpdater.render(this, cached)
                    } else {
                        statusView.text = e.message ?: "Не вдалося отримати графік"
                        if (SecureStore.apiKey(this).isNullOrBlank()) {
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
        intervalsView.text = if (showingTomorrow && !published) "Lapka ще не отримала опублікований графік на завтра."
        else if (list.isEmpty()) "За опублікованим графіком відключень немає."
        else list.joinToString("\n") { "•  $it" }
        updatedView.text = "Джерело: ${data.source}\nОновлено: ${data.updatedAt.ifBlank { "час не вказано" }}"
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
