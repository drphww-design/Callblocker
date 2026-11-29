package com.example.callblocker

import android.Manifest
import android.app.role.RoleManager
import android.content.Context
import android.os.Bundle
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("settings", Context.MODE_PRIVATE) }
    private lateinit var logView: TextView

    private val askPermissions = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { requestScreeningRole() }

    private val askRole = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            layoutDirection = android.view.View.LAYOUT_DIRECTION_RTL
        }

        val switch = Switch(this).apply {
            text = "تفعيل حظر الأرقام غير المسجلة"
            isChecked = prefs.getBoolean("enabled", true)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("enabled", on).apply() }
        }

        val title = TextView(this).apply {
            text = "تطبيق الحظر على:"
            textSize = 18f
            setPadding(0, pad, 0, pad / 2)
        }

        val group = RadioGroup(this)
        val options = listOf(
            "كلتا الشريحتين" to CallBlockerService.MODE_BOTH,
            "الشريحة الأولى فقط" to CallBlockerService.MODE_SIM1,
            "الشريحة الثانية فقط" to CallBlockerService.MODE_SIM2
        )
        val saved = prefs.getInt("mode", CallBlockerService.MODE_BOTH)
        options.forEach { (label, mode) ->
            group.addView(RadioButton(this).apply {
                id = 1000 + mode
                text = label
                isChecked = mode == saved
            })
        }
        group.setOnCheckedChangeListener { _, id ->
            prefs.edit().putInt("mode", id - 1000).apply()
        }

        val grant = Button(this).apply {
            text = "منح الصلاحيات اللازمة"
            setOnClickListener {
                askPermissions.launch(
                    arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE)
                )
            }
        }

        val logTitle = TextView(this).apply {
            text = "آخر المكالمات الواردة:"
            textSize = 18f
            setPadding(0, pad, 0, pad / 2)
        }
        logView = TextView(this).apply {
            textSize = 13f
            setTextIsSelectable(true)
            layoutDirection = android.view.View.LAYOUT_DIRECTION_LTR
        }

        inner.addView(switch, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        inner.addView(title)
        inner.addView(group)
        inner.addView(grant, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = pad })
        inner.addView(logTitle)
        inner.addView(logView)

        val scroll = ScrollView(this)
        scroll.addView(inner)
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        val log = prefs.getString("log", "") ?: ""
        logView.text = if (log.isBlank()) "لا توجد مكالمات بعد" else log
    }

    private fun requestScreeningRole() {
        val rm = getSystemService(RoleManager::class.java)
        if (rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) &&
            !rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
        ) {
            askRole.launch(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING))
        }
    }
}
