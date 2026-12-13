package com.example.customersaver

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import java.util.Locale

object CustomerSaver {

    // آخر اسم مشتری. اگر ایموجی مثلثِ قرمز را نمی‌خواهید، این را بکنید ""
    private const val NAME_SUFFIX = " 🔺"
    private const val NAME_PREFIX = "مشتری "
    private const val FIRST_NUMBER = 401

    // کلمه‌هایی که پیامک تبلیغاتی یا بانکی را نشان می‌دهند
    private val BLOCK_WORDS = listOf(
        "لغو 11", "لغو۱۱", "لغو11", "تخفیف", "فروش ویژه", "جشنواره", "قرعه", "عضویت", "هدیه",
        "مانده", "واریز", "برداشت", "بانک", "رمز", "کد تایید", "کد تأیید", "کد فعال", "کدفعال",
        "تراکنش", "حساب", "کارت", "پویا"
    )

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences("customer_saver", Context.MODE_PRIVATE)

    fun has(ctx: Context, perm: String) =
        ctx.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED

    fun nextNumber(ctx: Context): Int = prefs(ctx).getInt("next", FIRST_NUMBER)

    fun setNextNumber(ctx: Context, n: Int) {
        prefs(ctx).edit().putInt("next", n).apply()
    }

    fun savedCount(ctx: Context): Int = prefs(ctx).getInt("count", 0)

    /** شماره را به شکل 09xxxxxxxxx یا عدد خام برمی‌گرداند */
    fun normalize(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var d = raw.filter { it.isDigit() || it == '+' }
        if (d.startsWith("+98")) d = "0" + d.substring(3)
        else if (d.startsWith("0098")) d = "0" + d.substring(4)
        else if (d.startsWith("98") && d.length == 12) d = "0" + d.substring(2)
        d = d.filter { it.isDigit() }
        if (d.length < 7) return null   // شماره کوتاه / سرشماره
        return d
    }

    private fun isIranMobile(n: String) = Regex("^09\\d{9}$").matches(n)

    private fun looksLikeAdOrBank(text: String): Boolean =
        BLOCK_WORDS.any { text.contains(it) }

    // ---------- پیامک ----------
    fun handleSms(ctx: Context, sender: String?, body: String?) {
        try { handleSmsInner(ctx, sender, body) } catch (e: Exception) { }
    }

    private fun handleSmsInner(ctx: Context, sender: String?, body: String?) {
        val n = normalize(sender) ?: return
        if (!isIranMobile(n)) return              // فقط شماره‌ی سیمکارت ایرانی
        if (looksLikeAdOrBank(body ?: "")) return // تبلیغاتی و بانکی نباشد
        saveNumber(ctx, n)
    }

    // ---------- تماس‌ها ----------
    @Synchronized
    fun scanCalls(ctx: Context) {
        try { scanCallsInner(ctx) } catch (e: Exception) { }
    }

    private fun scanCallsInner(ctx: Context) {
        if (!has(ctx, Manifest.permission.READ_CALL_LOG)) return
        val p = prefs(ctx)
        val last = p.getLong("lastCall", -1L)
        val uri = CallLog.Calls.CONTENT_URI

        if (last < 0) {
            // اولین بار: فقط نقطه‌ی شروع را ثبت کن تا تماس‌های قدیمی وارد نشوند
            var max = 0L
            ctx.contentResolver.query(uri, arrayOf(CallLog.Calls._ID), null, null,
                CallLog.Calls._ID + " DESC")?.use {
                if (it.moveToFirst()) max = it.getLong(0)
            }
            p.edit().putLong("lastCall", max).apply()
            return
        }
        if (chosenAccount(ctx) == null) return   // تا انتخاب نکرده‌اید ذخیره نکن

        var newLast = last
        ctx.contentResolver.query(
            uri,
            arrayOf(CallLog.Calls._ID, CallLog.Calls.NUMBER),
            CallLog.Calls._ID + " > ?", arrayOf(last.toString()),
            CallLog.Calls._ID + " ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val n = normalize(c.getString(1))
                if (n != null) saveNumber(ctx, n)
                if (id > newLast) newLast = id
            }
        }
        if (newLast != last) p.edit().putLong("lastCall", newLast).apply()
    }

    // ---------- ذخیره ----------
    @Synchronized
    fun saveNumber(ctx: Context, number: String): Boolean {
        if (!has(ctx, Manifest.permission.WRITE_CONTACTS) ||
            !has(ctx, Manifest.permission.READ_CONTACTS)) return false

        if (chosenAccount(ctx) == null) return false   // هنوز محل ذخیره انتخاب نشده
        val p = prefs(ctx)
        val known = p.getStringSet("known", emptySet())!!.toMutableSet()
        if (number in known) return false
        if (existsInContacts(ctx, number)) {          // قبلاً در مخاطبین هست
            known.add(number)
            p.edit().putStringSet("known", known).apply()
            return false
        }

        val num = p.getInt("next", FIRST_NUMBER)
        val name = NAME_PREFIX + String.format(Locale.US, "%04d", num) + NAME_SUFFIX
        val account = googleAccountName(ctx)          // null = حافظه گوشی

        val ops = arrayListOf<ContentProviderOperation>()
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, if (account != null) "com.google" else null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, account)
                .build()
        )
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name)
                .build()
        )
        ops.add(
            ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                .withValue(ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE,
                    ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                .build()
        )

        return try {
            ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
            known.add(number)
            p.edit()
                .putStringSet("known", known)
                .putInt("next", num + 1)
                .putInt("count", p.getInt("count", 0) + 1)
                .apply()
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun existsInContacts(ctx: Context, number: String): Boolean {
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID),
                null, null, null)?.use { it.count > 0 } ?: false
        } catch (e: Exception) {
            false
        }
    }

    /** لیست جیمیل‌هایی که روی گوشی هست */
    fun googleAccounts(ctx: Context): List<String> {
        val res = mutableListOf<String>()
        try {
            AccountManager.get(ctx).getAccountsByType("com.google").forEach { res.add(it.name) }
        } catch (e: Exception) { }
        if (res.isEmpty()) {
            try {
                ctx.contentResolver.query(
                    ContactsContract.RawContacts.CONTENT_URI,
                    arrayOf(ContactsContract.RawContacts.ACCOUNT_NAME),
                    ContactsContract.RawContacts.ACCOUNT_TYPE + "=?", arrayOf("com.google"), null
                )?.use { c ->
                    while (c.moveToNext()) {
                        val n = c.getString(0)
                        if (!n.isNullOrBlank()) res.add(n)
                    }
                }
            } catch (e: Exception) { }
        }
        return res.distinct()
    }

    /** null = هنوز انتخاب نشده، "" = حافظه گوشی، غیر از این = اسم جیمیل */
    fun chosenAccount(ctx: Context): String? = prefs(ctx).getString("account", null)

    fun setChosenAccount(ctx: Context, name: String) {
        prefs(ctx).edit().putString("account", name).apply()
    }

    /** اسم اکانتی که مخاطب در آن ذخیره می‌شود؛ null یعنی حافظه‌ی گوشی */
    fun googleAccountName(ctx: Context): String? {
        val chosen = chosenAccount(ctx)
        return if (chosen.isNullOrEmpty()) null else chosen
    }
}
