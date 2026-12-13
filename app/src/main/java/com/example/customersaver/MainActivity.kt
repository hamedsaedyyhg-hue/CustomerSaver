package com.example.customersaver

import android.Manifest
import android.app.Activity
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

    private fun refresh() {
        val ok = perms.all { CustomerSaver.has(this, it) }
        val acc = if (ok) CustomerSaver.googleAccountName(this) else null
        val where = when {
            !ok -> "—"
            acc != null -> "اکانت گوگل: $acc"
            else -> "حافظه‌ی گوشی (اکانت گوگل پیدا نشد)"
        }
        status.text = (if (ok) "وضعیت: فعال ✅" else "وضعیت: دسترسی‌ها داده نشده ❌") +
            "\nمحل ذخیره: $where" +
            "\nتعداد ذخیره‌شده: ${CustomerSaver.savedCount(this)}" +
            "\nمشتری بعدی: ${CustomerSaver.nextNumber(this)}"
        numberBox.setText(CustomerSaver.nextNumber(this).toString())
    }
}
