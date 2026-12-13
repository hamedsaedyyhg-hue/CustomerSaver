package com.example.customersaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

class PhoneReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        if (state != TelephonyManager.EXTRA_STATE_IDLE) return   // یعنی تماس تمام شد
        val pending = goAsync()
        Thread {
            try {
                Thread.sleep(3000) // صبر کن تا تماس در لیست تماس‌ها ثبت شود
                CustomerSaver.scanCalls(context.applicationContext)
            } finally { pending.finish() }
        }.start()
    }
}
