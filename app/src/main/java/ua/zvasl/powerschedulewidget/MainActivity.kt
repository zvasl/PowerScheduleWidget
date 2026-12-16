package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 40, 28, 28)
            setBackgroundColor(0xFF101114.toInt())
        }

        val title = TextView(this).apply {
            text = "Графік відключень"
            textSize = 26f
            setTextColor(0xFFFFFFFF.toInt())
        }
        val subtitle = TextView(this).apply {
            text = "Тернопільська область · черга 3.1"
            textSize = 16f
            setTextColor(0xFFB8BBC2.toInt())
            setPadding(0, 12, 0, 28)
        }
        val status = TextView(this).apply {
            text = "Підключення до Lapka API ще не налаштовано"
            textSize = 16f
            setTextColor(0xFFFFD166.toInt())
            setPadding(0, 8, 0, 24)
        }
        val info = TextView(this).apply {
            text = "Наступний етап — захищене введення особистого API-ключа Lapka та отримання актуального графіка. Ключ не потрібно надсилати в чат або додавати до GitHub."
            textSize = 14f
            setTextColor(0xFFE2E3E7.toInt())
        }
        val refresh = Button(this).apply {
            text = "Налаштування"
            isEnabled = false
            contentDescription = "Налаштування будуть доступні в наступній версії"
        }

        root.addView(title, matchWrap())
        root.addView(subtitle, matchWrap())
        root.addView(status, matchWrap())
        root.addView(info, matchWrap())
        root.addView(refresh, matchWrap().apply { topMargin = 24 })
        setContentView(root)
    }

    private fun matchWrap() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}
