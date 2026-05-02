package com.example.credentialprovider

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<TextView>(R.id.tvStatus).text =
            "Credential Provider Demo\nPackage: $packageName"

        findViewById<Button>(R.id.btnOpenSettings).setOnClickListener {
            val intent = Intent(Settings.ACTION_CREDENTIAL_PROVIDER)
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnClear).setOnClickListener {
            CredentialsRepo.clear()
        }
    }
}
