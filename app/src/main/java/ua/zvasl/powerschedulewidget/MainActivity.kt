package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.widget.*
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private val executor = Executors.newSingleThreadExecutor()
    private lateinit var keyInput: EditText
    private lateinit var regionInput: EditText
    private lateinit var queueInput: EditText
    private lateinit var intervalSpinner: Spinner
    private lateinit var statusView: TextView
    private lateinit var intervalsView: TextView
    private lateinit var updatedView: TextView
    private var currentData: ScheduleData? = null
    private var showingTomorrow = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = SecureStore.prefs(this)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 28, 24, 24); setBackgroundColor(Color.rgb(16,17,20)) }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        content.addView(label("Графік відключень", 27f, Color.WHITE))
        content.addView(label("Тернопільська область · Lapka API", 14f, 0xFFB8BBC2.toInt()))
        statusView = label("Перевіряємо графік…", 22f, 0xFFFFD166.toInt()).apply { setPadding(0,22,0,8) }
        content.addView(statusView)
        val tabs = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        tabs.addView(Button(this).apply { text="Сьогодні"; setOnClickListener { showingTomorrow=false; showData() } }, LinearLayout.LayoutParams(0,48,1f))
        tabs.addView(Button(this).apply { text="Завтра"; setOnClickListener { showingTomorrow=true; showData() } }, LinearLayout.LayoutParams(0,48,1f))
        content.addView(tabs)
        intervalsView = label("Немає завантажених даних",16f,Color.WHITE).apply { setPadding(0,14,0,10) }
        content.addView(intervalsView)
        updatedView = label("",12f,0xFF9EA3AD.toInt()); content.addView(updatedView)
        content.addView(Button(this).apply { text="Відкрити офіційний графік ↗"; setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://poweron.toe.com.ua/"))) } })
        content.addView(label("Налаштування",21f,Color.WHITE).apply { setPadding(0,24,0,8) })
        content.addView(label("Особистий API-ключ Lapka — зберігається зашифрованим на телефоні",13f,0xFFB8BBC2.toInt()))
        content.addView(label("API-КЛЮЧ LAPKA",13f,0xFFFFD166.toInt()))
        keyInput = EditText(this).apply {
            hint = "Вставте ключ lpk_live_…"
            setHintTextColor(0xFF9EA3AD.toInt())
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE)
            textSize = 16f
            setSingleLine(true)
        }
        content.addView(keyInput, LinearLayout.LayoutParams(-1,56))
        val keySaved = SecureStore.apiKey(this).orEmpty().isNotBlank()
        content.addView(label(if (keySaved) "API-ключ уже збережено на цьому телефоні. Введіть новий лише для заміни." else "API-ключ ще не додано.",12f,0xFF9EA3AD.toInt()))
        content.addView(label("Код області API",13f,0xFFB8BBC2.toInt()))
        regionInput = EditText(this).apply {
            setText(prefs.getString("region_slug","ternopil").orEmpty().ifBlank { "ternopil" })
            hint = "Наприклад: ternopil"; setHintTextColor(0xFF9EA3AD.toInt())
            setTextColor(Color.WHITE); textSize = 16f; setSingleLine(true)
        }
        content.addView(regionInput, LinearLayout.LayoutParams(-1,52))
        content.addView(label("Черга",13f,0xFFB8BBC2.toInt()))
        queueInput = EditText(this).apply {
            setText(prefs.getString("queue_id","3.1").orEmpty().ifBlank { "3.1" })
            hint = "Наприклад: 3.1"; setHintTextColor(0xFF9EA3AD.toInt())
            setTextColor(Color.WHITE); textSize = 16f; setSingleLine(true)
        }
        content.addView(queueInput, LinearLayout.LayoutParams(-1,52))
        content.addView(label("Частота оновлення",13f,0xFFB8BBC2.toInt()))
        intervalSpinner = Spinner(this).apply { adapter=ArrayAdapter(this@MainActivity,android.R.layout.simple_spinner_dropdown_item,listOf("15 хв","30 хв","60 хв","120 хв")) }
        content.addView(intervalSpinner, LinearLayout.LayoutParams(-1,48))
        content.addView(Button(this).apply { text="Зберегти налаштування"; setOnClickListener { saveSettings() } })
        content.addView(Button(this).apply { text="Оновити зараз"; setOnClickListener { saveSettings(); refresh() } })
        content.addView(label("Створіть ключ у кабінеті Lapka після входу через Telegram. Не надсилайте його в чат.",12f,0xFF9EA3AD.toInt()))
        root.addView(scroll,LinearLayout.LayoutParams(-1,0,1f)); setContentView(root)
        intervalSpinner.setSelection(listOf(15,30,60,120).indexOf(prefs.getInt("refresh_minutes",30)).coerceAtLeast(0))
        refresh()
    }

    private fun label(value:String,size:Float,color:Int)=TextView(this).apply { text=value; textSize=size; setTextColor(color); setPadding(0,5,0,5) }

    private fun saveSettings() {
        if (keyInput.text.toString().isNotBlank()) SecureStore.saveApiKey(this,keyInput.text.toString().trim())
        val mins=listOf(15,30,60,120)[intervalSpinner.selectedItemPosition]
        SecureStore.prefs(this).edit().putString("region_slug",regionInput.text.toString().trim().ifBlank{"ternopil"})
            .putString("queue_id",queueInput.text.toString().trim().ifBlank{"3.1"}).putInt("refresh_minutes",mins).apply()
        ScheduleRefreshWorker.enqueue(this)
        Toast.makeText(this,"Налаштування збережено",Toast.LENGTH_SHORT).show()
    }

    private fun refresh() {
        statusView.text="Оновлюємо дані Lapka…"
        executor.execute {
            try {
                val data=ScheduleRepository.fetch(this)
                runOnUiThread { currentData=data; showData(); WidgetUpdater.render(this,data) }
            } catch(e:Exception) {
                runOnUiThread { statusView.text=e.message ?: "Не вдалося отримати графік"; intervalsView.text="Перевірте ключ та інтернет-з'єднання."; updatedView.text=""; WidgetUpdater.render(this,null,statusView.text.toString()) }
            }
        }
    }

    private fun showData() {
        val data=currentData ?: return
        val published=data.tomorrowPublished
        statusView.text=if(showingTomorrow) { if(published) "Графік на завтра опубліковано" else "Графік ще не опублікований" } else if(data.isOffNow) "НЕМАЄ СВІТЛА" else "Є СВІТЛО"
        statusView.setTextColor(if(!showingTomorrow && data.isOffNow) 0xFFFF5B62.toInt() else if(showingTomorrow && !published) 0xFFFFD166.toInt() else 0xFF53D58A.toInt())
        val list=if(showingTomorrow) data.tomorrowIntervals else data.todayIntervals
        intervalsView.text=if(showingTomorrow && !published) "Lapka ще не отримала опублікований графік на завтра." else if(list.isEmpty()) "За опублікованим графіком відключень немає." else list.joinToString("\n"){"•  $it"}
        updatedView.text="Джерело: ${data.source}\nОновлено: ${data.updatedAt.ifBlank{"час не вказано"}}"
    }

    override fun onDestroy() { executor.shutdown(); super.onDestroy() }
}
