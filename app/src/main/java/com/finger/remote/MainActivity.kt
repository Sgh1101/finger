package com.finger.remote

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

class MainActivity : ThemedActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        findViewById<android.view.View>(R.id.btnController).setOnClickListener {
            startActivity(Intent(this, ControllerActivity::class.java))
        }
        findViewById<android.view.View>(R.id.btnReceiver).setOnClickListener {
            startActivity(Intent(this, ReceiverActivity::class.java))
        }
        findViewById<android.view.View>(R.id.btnTheme).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        runCatching {
            val v = packageManager.getPackageInfo(packageName, 0).versionName
            findViewById<android.widget.TextView>(R.id.txtVersion).text = "v$v"
        }
    }
}
