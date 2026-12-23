package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class SettingsBackupActivity : Activity() {
    private val createCode = 7301
    private val openCode = 7302

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 36, 32, 32)
            setBackgroundColor(0xFF101114.toInt())
        }
        root.addView(TextView(this).apply {
            text = "Резервна копія налаштувань"
            textSize = 22f
            setTextColor(-1)
        })
        root.addView(TextView(this).apply {
            text = "Файл містить налаштування застосунку та віджетів. API-ключ Lapka не експортується. Збережіть файл у пам’яті телефона або хмарі."
            textSize = 15f
            setTextColor(0xFFB8BBC2.toInt())
            setPadding(0, 18, 0, 18)
        })
        root.addView(Button(this).apply {
            text = "Експортувати налаштування"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "PowerScheduleWidget-settings-backup.json")
                }
                startActivityForResult(intent, createCode)
            }
        })
        root.addView(Button(this).apply {
            text = "Відновити з файлу"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                }
                startActivityForResult(intent, openCode)
            }
        })
        root.addView(Button(this).apply {
            text = "Назад"
            setOnClickListener { finish() }
        })
        setContentView(root)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        try {
            if (requestCode == createCode) {
                val root = JSONObject().put("format", "PowerScheduleWidgetBackup")
                    .put("version", 1).put("createdAt", System.currentTimeMillis())
                val values = JSONObject()
                SecureStore.prefs(this).all.forEach { (key, value) ->
                    if (key.contains("key", true) || key.contains("token", true) || key.contains("secret", true)) return@forEach
                    when (value) {
                        is String -> values.put(key, JSONObject().put("type", "string").put("value", value))
                        is Boolean -> values.put(key, JSONObject().put("type", "boolean").put("value", value))
                        is Int -> values.put(key, JSONObject().put("type", "int").put("value", value))
                        is Long -> values.put(key, JSONObject().put("type", "long").put("value", value))
                        is Float -> values.put(key, JSONObject().put("type", "float").put("value", value.toDouble()))
                        is Set<*> -> values.put(key, JSONObject().put("type", "strings").put("value", JSONArray(value.filterIsInstance<String>())))
                    }
                }
                root.put("settings", values)
                contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use { it.write(root.toString(2)) }
                    ?: error("Не вдалося створити файл")
                Toast.makeText(this, "Резервну копію збережено", Toast.LENGTH_LONG).show()
            } else if (requestCode == openCode) {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Не вдалося прочитати файл")
                val root = JSONObject(json)
                require(root.optString("format") == "PowerScheduleWidgetBackup") { "Це не файл резервної копії PowerScheduleWidget" }
                require(root.optInt("version") == 1) { "Непідтримувана версія резервної копії" }
                val values = root.getJSONObject("settings")
                val editor = SecureStore.prefs(this).edit().clear()
                val keys = values.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (key.contains("key", true) || key.contains("token", true) || key.contains("secret", true)) continue
                    val item = values.getJSONObject(key)
                    when (item.getString("type")) {
                        "string" -> editor.putString(key, item.getString("value"))
                        "boolean" -> editor.putBoolean(key, item.getBoolean("value"))
                        "int" -> editor.putInt(key, item.getInt("value"))
                        "long" -> editor.putLong(key, item.getLong("value"))
                        "float" -> editor.putFloat(key, item.getDouble("value").toFloat())
                        "strings" -> {
                            val array = item.getJSONArray("value")
                            val set = (0 until array.length()).map { array.getString(it) }.toSet()
                            editor.putStringSet(key, set)
                        }
                    }
                }
                editor.apply()
                WidgetUpdater.render(this, ScheduleRepository.cached(this))
                ScheduleRefreshWorker.enqueue(this)
                ScheduleRefreshWorker.runNow(this)
                Toast.makeText(this, "Налаштування відновлено. Графік оновлюється.", Toast.LENGTH_LONG).show()
                finish()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Помилка резервної копії: ${e.message ?: "невідомо"}", Toast.LENGTH_LONG).show()
        }
    }
}