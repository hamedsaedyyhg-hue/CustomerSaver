package com.example.customersaver

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.text.InputType

class MainActivity : Activity() {

    private lateinit var status: TextView
    private lateinit var numberBox: EditText

    private val perms = arrayOf(
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.WRITE_CONTACTS,
        Manifest.permission.GET_ACCOUNTS,
        Manifest.permission.READ_CALL_LOG,
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.RECEIVE_SMS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 80, 48, 48)
            gravity = Gravity.START
        }

        root.addView(TextView(this).apply {
            text = "ثبت خودکار مشتری"
            textSize = 24f
        })

        status = TextView(this).apply { textSize = 16f; setPadding(0, 32, 0, 32) }
        root.addView(status)

        root.addView(TextView(this).apply { text = "شماره‌ی مشتری بعدی:" })
        numberBox = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(CustomerSaver.nextNumber(this@MainActivity).toString())
        }
        root.addView(numberBox)

        root.addView(Button(this).apply {
            text = "ذخیره‌ی شماره‌ی شروع"
            setOnClickListener {
                val n = numberBox.text.toString().toIntOrNull()
                if (n != null && n > 0) CustomerSaver.setNextNumber(this@MainActivity, n)
                refresh()
            }
        })

        root.addView(Button(this).apply {
            text = "انتخاب جیمیل برای ذخیره‌ی مخاطبین"
            setOnClickListener { chooseAccount() }
        })

        root.addView(Button(this).apply {
            text = "فعال‌سازی (دادن دسترسی‌ها)"
            setOnClickListener { requestPermissions(perms, 1) }
        })

        root.addView(Button(this).apply {
            text = "بررسی تماس‌های جدید همین حالا"
            setOnClickListener {
                Thread {
                    CustomerSaver.scanCalls(this@MainActivity)
                    runOnUiThread { refresh() }
                }.start()
            }
        })

        // فاصله‌ی انعطاف‌پذیر تا امضا بیاید پایین صفحه
        root.addView(android.view.View(this), LinearLayout.LayoutParams(0, 0, 1f).also {
            it.width = LinearLayout.LayoutParams.MATCH_PARENT
        })
        root.addView(TextView(this).apply {
            text = "فوری ساخته شده توسط تیم نخل نت 🌴"
            textSize = 11f
            setTextColor(Color.GRAY)
            gravity = Gravity.RIGHT
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        if (perms.all { CustomerSaver.has(this, it) }) {
            Thread {
                CustomerSaver.scanCalls(this)
                runOnUiThread { refresh() }
            }.start()
        }
        refresh()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(code, p, r)
        Thread {
            CustomerSaver.scanCalls(this)
            runOnUiThread { refresh() }
        }.start()
    }

    private fun chooseAccount() {
        if (!perms.all { CustomerSaver.has(this, it) }) {
            requestPermissions(perms, 1)
            return
        }
        val accounts = CustomerSaver.googleAccounts(this)
        val items = (accounts + "حافظه‌ی گوشی (بدون جیمیل)").toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("مخاطبین در کدام جیمیل ذخیره شوند؟")
            .setItems(items) { _, which ->
                if (which < accounts.size) CustomerSaver.setChosenAccount(this, accounts[which])
                else CustomerSaver.setChosenAccount(this, "")
                refresh()
            }
            .show()
    }

    private fun refresh() {
        val ok = perms.all { CustomerSaver.has(this, it) }
        val acc = if (ok) CustomerSaver.googleAccountName(this) else null
        val chosen = CustomerSaver.chosenAccount(this)
        val where = when {
            !ok -> "—"
            chosen == null -> "⚠️ هنوز انتخاب نکرده‌اید. تا انتخاب نکنید مخاطبی ذخیره نمی‌شود"
            chosen == "" -> "حافظه‌ی گوشی (طبق انتخاب شما)"
            else -> "جیمیل: $acc"
        }
        status.text = (if (ok) "وضعیت: فعال ✅" else "وضعیت: دسترسی‌ها داده نشده ❌") +
            "\nمحل ذخیره: $where" +
            "\nتعداد ذخیره‌شده: ${CustomerSaver.savedCount(this)}" +
            "\nمشتری بعدی: ${CustomerSaver.nextNumber(this)}"
        numberBox.setText(CustomerSaver.nextNumber(this).toString())
    }
}
