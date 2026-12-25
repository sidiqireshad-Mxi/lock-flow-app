package com.reshadsidiqi.lockflow

import android.app.Activity
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckedTextView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import java.util.TreeMap

class MainActivity : Activity() {
    companion object {
        var authed = false

        fun style(b: Button) {
            val d = b.resources.displayMetrics.density
            val shape = GradientDrawable()
            shape.setColor(0xFF14B8A6.toInt())
            shape.cornerRadius = 14 * d
            b.background = InsetDrawable(shape, 0, (4 * d).toInt(), 0, (4 * d).toInt())
            b.setTextColor(0xFF0F1B33.toInt())
            b.setPadding(0, (14 * d).toInt(), 0, (14 * d).toInt())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.layoutDirection = View.LAYOUT_DIRECTION_RTL
        box.setPadding(32, 32, 32, 32)
        fun button(label: String, action: () -> Unit) {
            val b = Button(this)
            b.text = label
            style(b)
            b.setOnClickListener { action() }
            box.addView(b)
        }

        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = TreeMap<String, String>()
        for (r in packageManager.queryIntentActivities(launcher, 0)) {
            val pkg = r.activityInfo.packageName
            if (pkg != packageName) apps["${r.loadLabel(packageManager)}\n$pkg"] = pkg
        }
        val packages = apps.values.toList()

        button("فعال‌سازی سرویس قفل (دسترسی‌پذیری)") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        button("تغییر رمز") { startActivity(Intent(this, LockActivity::class.java).putExtra("change", true)) }
        button("اتوماسیون") { Automation.show(this, apps) }
        val info = TextView(this)
        info.text = "برنامه‌هایی را که می‌خواهید قفل شوند انتخاب کنید. نسخه ${BuildConfig.VERSION_NAME}"
        val list = ListView(this)
        box.addView(info)
        box.addView(list, -1, -1)
        setContentView(box)

        val icon = (40 * resources.displayMetrics.density).toInt()
        list.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        list.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_multiple_choice, apps.keys.toList()) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as CheckedTextView
                row.text = getItem(position)?.substringBefore("\n")
                row.compoundDrawablePadding = icon / 3
                val image = try { packageManager.getApplicationIcon(packages[position]) } catch (e: Exception) { null }
                image?.setBounds(0, 0, icon, icon)
                row.setCompoundDrawablesRelative(image, null, null, null)
                return row
            }
        }
        val locked = LockService.prefs(this).getStringSet("apps", emptySet()) ?: emptySet<String>()
        packages.forEachIndexed { i, pkg -> list.setItemChecked(i, pkg in locked) }
        list.setOnItemClickListener { _, _, _, _ ->
            val set = packages.filterIndexed { i, _ -> list.isItemChecked(i) }.toSet()
            LockService.prefs(this).edit().putStringSet("apps", set).apply()
        }

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        LockService.checkUpdate(this)
    }

    override fun onStart() {
        super.onStart()
        if (!authed) startActivity(Intent(this, LockActivity::class.java))
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) authed = false
    }
}
