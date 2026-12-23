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
                val prefs = SecureStore.prefs(this)
                val root = JSONObject().put("format", "PowerScheduleWidgetBackup")
                    .put("version", 1).put("createdAt", System.currentTimeMillis())
                val values = JSONObject()
                prefs.all.forEach { (key, value) ->
                    if (isSensitiveSettingKey(key)) return@forEach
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
                Toast.makeText(this, "Резервну копію збережено (${values.length()} параметрів)", Toast.LENGTH_LONG).show()
            } else if (requestCode == openCode) {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("Не вдалося прочитати файл")
                val root = JSONObject(json)
                require(root.optString("format") == "PowerScheduleWidgetBackup") {
                    "Це не файл резервної копії PowerScheduleWidget"
                }
                require(root.optInt("version") == 1) { "Непідтримувана версія резервної копії" }

                // Decode and validate every entry before touching the current preferences.
                // This prevents a damaged or unsupported backup from partially replacing settings.
                val values = root.getJSONObject("settings")
                val restored = LinkedHashMap<String, Any>()
                val keys = values.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    if (isSensitiveSettingKey(key)) continue
                    val item = values.getJSONObject(key)
                    val value: Any = when (item.getString("type")) {
                        "string" -> item.getString("value")
                        "boolean" -> item.getBoolean("value")
                        "int" -> item.getInt("value")
                        "long" -> item.getLong("value")
                        "float" -> item.getDouble("value").toFloat()
                        "strings" -> {
                            val array = item.getJSONArray("value")
                            (0 until array.length()).map { array.getString(it) }.toSet()
                        }
                        else -> error("Невідомий тип параметра: $key")
                    }
                    restored[key] = value
                }
                require(restored.isNotEmpty()) { "У резервній копії немає налаштувань" }

                // Commit synchronously so the next Activity and background worker cannot
                // observe an empty or only partly-written preferences file.
                val editor = SecureStore.prefs(this).edit().clear()
                restored.forEach { (key, value) ->
                    when (value) {
                        is String -> editor.putString(key, value)
                        is Boolean -> editor.putBoolean(key, value)
                        is Int -> editor.putInt(key, value)
                        is Long -> editor.putLong(key, value)
                        is Float -> editor.putFloat(key, value)
                        is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
                check(editor.commit()) { "Не вдалося записати налаштування у пам’ять телефона" }

                WidgetUpdater.render(this, ScheduleRepository.cached(this))
                ScheduleRefreshWorker.enqueue(this)
                ScheduleRefreshWorker.runNow(this)

                Toast.makeText(
                    this,
                    "Відновлено ${restored.size} параметрів. Перезапускаємо налаштування…",
                    Toast.LENGTH_LONG
                ).show()

                // Recreate MainActivity so its controls are populated from restored values,
                // rather than leaving stale spinner/slider values on the previous screen.
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                finish()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Помилка резервної копії: ${e.message ?: "невідомо"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun isSensitiveSettingKey(key: String): Boolean =
        key.contains("key", true) || key.contains("token", true) || key.contains("secret", true)
}
