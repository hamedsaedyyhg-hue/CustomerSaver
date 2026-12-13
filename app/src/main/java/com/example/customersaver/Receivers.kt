package com.example.customersaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Engine.runLater(context, this, 2500)
    }
}

class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
        if (state == TelephonyManager.EXTRA_STATE_IDLE) {
            // وقتی تماس تموم شد (چه جواب داده شده چه بی‌پاسخ) چند ثانیه صبر می‌کنیم تا ثبت بشه
            Engine.runLater(context, this, 3500)
        }
    }
}
