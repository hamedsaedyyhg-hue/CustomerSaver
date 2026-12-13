package com.example.customersaver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val msgs = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (msgs.isEmpty()) return
        val sender = msgs[0].originatingAddress
        val body = msgs.joinToString("") { it.messageBody ?: "" }
        val pending = goAsync()
        Thread {
            try { CustomerSaver.handleSms(context.applicationContext, sender, body) }
            finally { pending.finish() }
        }.start()
    }
}
