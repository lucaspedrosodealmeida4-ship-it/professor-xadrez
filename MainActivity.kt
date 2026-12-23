package com.professor.xadrez

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    companion object {
        private const val REQUEST_MEDIA_PROJECTION = 1001
    }

    private lateinit var projectionManager: MediaProjectionManager
    private var pendingData: Intent? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val prefs = getSharedPreferences("chess_ai_prefs", MODE_PRIVATE)
        val edtApiKey = findViewById<EditText>(R.id.edtApiKey)
        val edtBoardArea = findViewById<EditText>(R.id.edtBoardArea)
        val chkFlipped = findViewById<CheckBox>(R.id.chkFlipped)
        val chkTeacher = findViewById<CheckBox>(R.id.chkTeacherMode)
        val btnStart = findViewById<Button>(R.id.btnStartAll)
        val btnStop = findViewById<Button>(R.id.btnStopAll)

        edtApiKey.setText(prefs.getString("api_key", ""))
        edtBoardArea.setText(prefs.getString("board_area", "0,320,1080"))
        chkFlipped.isChecked = prefs.getBoolean("flipped", false)
        chkTeacher.isChecked = prefs.getBoolean("teacher_mode", true)

        btnStart.setOnClickListener {
            prefs.edit()
                .putString("api_key", edtApiKey.text.toString().trim())
                .putString("board_area", edtBoardArea.text.toString().trim())
                .putBoolean("flipped", chkFlipped.isChecked)
                .putBoolean("teacher_mode", chkTeacher.isChecked)
                .apply()

            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
                Toast.makeText(this, "Ative 'Sobrepor a outros apps' e volte", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            startActivityForResult(
                projectionManager.createScreenCaptureIntent(),
                REQUEST_MEDIA_PROJECTION
            )
        }

        btnStop.setOnClickListener {
            stopService(Intent(this, OverlayService::class.java))
            Toast.makeText(this, "Serviço parado", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_MEDIA_PROJECTION && resultCode == Activity.RESULT_OK && data != null) {
            pendingData = data
            val serviceIntent = Intent(this, OverlayService::class.java).apply {
                putExtra("resultCode", resultCode)
                putExtra("data", data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            moveTaskToBack(true)
        } else {
            Toast.makeText(this, "Permissão de captura de tela necessária", Toast.LENGTH_SHORT).show()
        }
    }
}
