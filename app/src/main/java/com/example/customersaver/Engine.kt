package com.example.customersaver

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.Telephony

object Engine {

    // 🔺 ایموجی مثلث قرمز؛ اگر خواستی عوضش کنی همین‌جا تغییر بده
    private const val TRIANGLE = "\uD83D\uDD3A"
    private const val NAME_PREFIX = "مشتری "

    private val lock = Any()
    private val iranMobile = Regex("^09\\d{9}$")

    // پیامک‌هایی که شامل این کلمات باشن (تبلیغاتی/بانکی/کد تایید) نادیده گرفته می‌شن
    private val spamWords = listOf(
        "لغو11", "لغو 11", "لغو۱۱", "لغو ۱۱",
        "http", "www.", ".ir", ".com",
        "کد تایید", "کد تأیید", "کد فعال", "رمز یکبار", "رمز پویا", "رمز دوم",
        "واریز", "برداشت", "مانده", "بانک", "قرعه", "جشنواره",
        "همراه اول", "ایرانسل", "رایتل"
    )

    private val needed = listOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_SMS
    )

    private fun prefs(c: Context) = c.getSharedPreferences("cs", Context.MODE_PRIVATE)

    fun hasPerms(c: Context) =
        needed.all { c.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    fun nextNumber(c: Context) = prefs(c).getInt("next", 401)
    fun nextName(c: Context) = formatName(nextNumber(c))
    fun total(c: Context) = prefs(c).getInt("total", 0)
    fun setNext(c: Context, n: Int) = prefs(c).edit().putInt("next", n).apply()

    // همه تماس‌ها و پیامک‌های قبلی هم پردازش بشن
    fun importOld(c: Context) =
        prefs(c).edit().putLong("lastCall", 0).putLong("lastSms", 0).putBoolean("init", true).apply()

    private fun formatName(n: Int) = NAME_PREFIX + n.toString().padStart(4, '0') + " " + TRIANGLE

    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val digits = raw.filter { it in '0'..'9' }
        if (digits.isEmpty()) return null
        val plus = raw.trim().startsWith("+")
        return when {
            plus && digits.startsWith("98") -> "0" + digits.substring(2)
            digits.startsWith("0098") -> "0" + digits.substring(4)
            digits.length == 12 && digits.startsWith("98") -> "0" + digits.substring(2)
            digits.length == 10 && digits.startsWith("9") -> "0$digits"
            plus -> "+$digits"
            else -> digits
        }
    }

    private fun exists(c: Context, num: String): Boolean {
        val variants = mutableListOf(num)
        if (iranMobile.matches(num)) variants.add("+98" + num.substring(1))
        for (v in variants) {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(v)
            )
            c.contentResolver.query(
                uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null
            )?.use { if (it.count > 0) return true }
        }
        return false
    }

    private fun save(c: Context, num: String): Boolean {
        val p = prefs(c)
        val n = p.getInt("next", 401)
        val name = formatName(n)
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE
                    )
                    .withValue(
                        ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name
                    )
                    .build()
            )
            ops.add(
                ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
                    )
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, num)
                    .withValue(
                        ContactsContract.CommonDataKinds.Phone.TYPE,
                        ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                    )
                    .build()
            )
            c.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            p.edit().putInt("next", n + 1).putInt("total", p.getInt("total", 0) + 1).apply()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun maxId(c: Context, uri: Uri, col: String): Long {
        c.contentResolver.query(uri, arrayOf(col), null, null, "$col DESC")?.use {
            if (it.moveToFirst()) return it.getLong(0)
        }
        return 0
    }

    private fun scanCalls(c: Context): Int {
        val p = prefs(c)
        val last = p.getLong("lastCall", 0)
        var maxSeen = last
        var added = 0
        c.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
            "${CallLog.Calls._ID} > ?", arrayOf(last.toString()),
            "${CallLog.Calls._ID} ASC"
        )?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getLong(0)
                val num = normalize(cur.getString(1))
                if (num != null && num.length >= 7 && !exists(c, num)) {
                    if (save(c, num)) added++
                }
                if (id > maxSeen) maxSeen = id
            }
        }
        p.edit().putLong("lastCall", maxSeen).apply()
        return added
    }

    private fun scanSms(c: Context): Int {
        val p = prefs(c)
        val last = p.getLong("lastSms", 0)
        var maxSeen = last
        var added = 0
        c.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
            "${Telephony.Sms._ID} > ?", arrayOf(last.toString()),
            "${Telephony.Sms._ID} ASC"
        )?.use { cur ->
            while (cur.moveToNext()) {
                val id = cur.getLong(0)
                val num = normalize(cur.getString(1))
                val body = cur.getString(2) ?: ""
                // فقط شماره موبایل ایرانی (09...) و نه سرشماره‌های تبلیغاتی/بانکی
                val isSpam = spamWords.any { body.contains(it, ignoreCase = true) }
                if (num != null && iranMobile.matches(num) && !isSpam && !exists(c, num)) {
                    if (save(c, num)) added++
                }
                if (id > maxSeen) maxSeen = id
            }
        }
        p.edit().putLong("lastSms", maxSeen).apply()
        return added
    }

    /** تماس‌ها و پیامک‌های جدید رو بررسی و ذخیره می‌کنه. تعداد مخاطب جدید رو برمی‌گردونه. */
    fun runAll(c: Context): Int {
        synchronized(lock) {
            if (!hasPerms(c)) return 0
            val p = prefs(c)
            if (!p.getBoolean("init", false)) {
                // بار اول: سابقه قبلی نادیده گرفته می‌شه، از همین لحظه به بعد ثبت می‌کنه
                p.edit()
                    .putLong("lastCall", maxId(c, CallLog.Calls.CONTENT_URI, CallLog.Calls._ID))
                    .putLong("lastSms", maxId(c, Telephony.Sms.Inbox.CONTENT_URI, Telephony.Sms._ID))
                    .putBoolean("init", true)
                    .apply()
                return 0
            }
            return try {
                scanCalls(c) + scanSms(c)
            } catch (e: Exception) {
                0
            }
        }
    }

    fun runLater(c: Context, r: BroadcastReceiver, delayMs: Long) {
        val pending = r.goAsync()
        val app = c.applicationContext
        Thread {
            try {
                Thread.sleep(delayMs)
                runAll(app)
            } catch (e: Exception) {
            } finally {
                pending.finish()
            }
        }.start()
    }
}
