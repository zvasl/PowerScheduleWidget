package ua.zvasl.powerschedulewidget

import android.app.Activity
import android.app.AlertDialog
import android.os.Bundle

class NotificationDialogActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlertDialog.Builder(this)
            .setMessage("Графік відключень світла для твого регіону змінився! Знайди віджет «Графік світла», щоб побачити зміни в оновленому графіку.")
            .setPositiveButton("ОК") { _, _ -> finish() }
            .setCancelable(false)
            .show()
    }
}
