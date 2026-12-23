package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class UpdateHistoryActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(20), dp(18), dp(18))
            setBackgroundColor(Color.rgb(16, 17, 20))
        }
        val title = TextView(this).apply {
            text = "Журнал оновлень"
            textSize = 24f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(8))
        }
        root.addView(title)
        root.addView(TextView(this).apply {
            text = "Зберігаються останні 60 спроб. Ручні оновлення не стирають помилки автоматичних."
            textSize = 13f
            setTextColor(0xFFB8BBC2.toInt())
            setPadding(0, 0, 0, dp(12))
        })
        val entries = UpdateHistory.entries(this)
        val allText = entries.joinToString("\n")
        root.addView(Button(this).apply {
            text = "Копіювати весь журнал"
            isAllCaps = false
            isEnabled = entries.isNotEmpty()
            setOnClickListener { copyText("Журнал оновлень", allText) }
        }, LinearLayout.LayoutParams(-1, dp(48)))

        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        if (entries.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Записів поки немає. Після наступної спроби оновлення результат з’явиться тут."
                textSize = 15f
                setTextColor(Color.WHITE)
                setPadding(0, dp(12), 0, dp(12))
            })
        } else {
            entries.forEachIndexed { index, entry ->
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(10), dp(8), dp(10), dp(8))
                    setBackgroundColor(0xFF252830.toInt())
                }
                val text = TextView(this).apply {
                    this.text = entry
                    textSize = 13f
                    setTextColor(if (entry.contains("| ПОМИЛКА |")) 0xFFFF777D.toInt() else 0xFFE5E7EB.toInt())
                    textIsSelectable = true
                    setTextIsSelectable(true)
                }
                card.addView(text)
                card.addView(Button(this).apply {
                    this.text = "Копіювати цей запис"
                    isAllCaps = false
                    setOnClickListener { copyText("Запис журналу", entry) }
                }, LinearLayout.LayoutParams(-1, dp(42)))
                list.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                    bottomMargin = dp(8)
                })
            }
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(Button(this).apply {
            text = "Закрити"
            isAllCaps = false
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        setContentView(root)
    }

    private fun copyText(label: String, value: String) {
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(this, "Скопійовано в буфер обміну", Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
