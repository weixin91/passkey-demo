package com.example.credentialprovider

import android.os.Bundle
import android.widget.Button
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

class SettingsActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<Switch>(R.id.switchLock).apply {
            isChecked = CredentialsRepo.isLocked
            setOnCheckedChangeListener { _, isChecked ->
                CredentialsRepo.isLocked = isChecked
                Toast.makeText(
                    this@SettingsActivity,
                    if (isChecked) "Provider locked" else "Provider unlocked",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        findViewById<Button>(R.id.btnClearAll).setOnClickListener {
            CredentialsRepo.clear()
            Toast.makeText(this, "All credentials cleared", Toast.LENGTH_SHORT).show()
        }
    }
}
