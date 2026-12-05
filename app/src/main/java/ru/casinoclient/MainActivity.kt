package ru.casinoclient

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val projectionLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val service = Intent(this, CasinoOverlayService::class.java).apply {
                putExtra(CasinoOverlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(CasinoOverlayService.EXTRA_PROJECTION_DATA, result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service) else startService(service)
            Toast.makeText(this, "Распознавание включено", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Захват экрана не разрешён", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 28)
        }
        root.addView(TextView(this).apply {
            text = "Casino Client"
            textSize = 26f
        })
        root.addView(TextView(this).apply {
            text = "Помощник для игровой валюты Minecraft. Распознавание работает локально на телефоне."
            textSize = 15f
            setPadding(0, 12, 0, 24)
        })
        root.addView(makeButton("Разрешить отображение поверх игры") {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                startActivity(intent)
            } else Toast.makeText(this, "Разрешение уже выдано", Toast.LENGTH_SHORT).show()
        })
        root.addView(makeButton("Включить распознавание") {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала разрешите отображение поверх других приложений", Toast.LENGTH_LONG).show()
            } else {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projectionLauncher.launch(manager.createScreenCaptureIntent())
            }
        })
        root.addView(makeButton("Открыть Minecraft Bedrock") {
            val launch = packageManager.getLaunchIntentForPackage("com.mojang.minecraftpe")
            if (launch != null) startActivity(launch)
            else Toast.makeText(this, "Minecraft Bedrock не найден. Проверьте установку APK.", Toast.LENGTH_LONG).show()
        })
        root.addView(makeButton("Остановить Casino HUD") {
            stopService(Intent(this, CasinoOverlayService::class.java))
        })
        root.addView(TextView(this).apply {
            text = "После запуска распознавания подтвердите системное окно Android. Затем откройте Minecraft. Для перемещения HUD нажмите его кнопку «Переместить»."
            textSize = 13f
            setPadding(0, 20, 0, 0)
        })
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }
}
