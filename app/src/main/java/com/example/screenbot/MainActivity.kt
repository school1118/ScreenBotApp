package com.example.screenbot

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private val REQUEST_CODE = 1001
    private val BATTERY_REQUEST_CODE = 1002

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = android.view.Gravity.CENTER
        layout.setPadding(50, 50, 50, 50)
        
        val statusText = TextView(this)
        statusText.text = "برای شروع، دکمه زیر را لمس کنید.\nبرنامه به صورت خودکار مجوزهای لازم را درخواست می‌کند."
        statusText.textSize = 18f
        statusText.setPadding(0, 0, 0, 50)
        
        val btn = Button(this)
        btn.text = "شروع و دریافت مجوزها"
        
        btn.setOnClickListener {
            // مرحله ۱: درخواست مجوز باتری
            requestIgnoreBatteryOptimization()
        }
        
        layout.addView(statusText)
        layout.addView(btn)
        setContentView(layout)
    }

    // مرحله ۱: مجوز باتری
    private fun requestIgnoreBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                val intent = Intent()
                intent.action = Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
                intent.data = Uri.parse("package:$packageName")
                startActivityForResult(intent, BATTERY_REQUEST_CODE)
            } else {
                requestScreenCapture() // اگر قبلاً داده شده، برو مرحله بعد
            }
        } else {
            requestScreenCapture()
        }
    }

    // مرحله ۲: مجوز اسکرین‌شات (باید کاربر تایید کند)
    private fun requestScreenCapture() {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(mgr.createScreenCaptureIntent(), REQUEST_CODE)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        
        if (requestCode == BATTERY_REQUEST_CODE) {
            // بعد از مجوز باتری، برو سراغ مجوز اسکرین‌شات
            requestScreenCapture()
        } 
        else if (requestCode == REQUEST_CODE && resultCode == Activity.RESULT_OK && data != null) {
            // مجوز اسکرین‌شات داده شد، سرویس را اجرا کن
            val intent = Intent(this, ScreenCaptureService::class.java)
            intent.putExtra("resultCode", resultCode)
            intent.putExtra("data", data)
            startForegroundService(intent)
            
            // بستن برنامه (سرویس در پس‌زمینه ادامه می‌دهد)
            finish()
        }
    }
}
