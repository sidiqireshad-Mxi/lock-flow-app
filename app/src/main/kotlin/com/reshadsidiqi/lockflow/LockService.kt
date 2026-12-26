package com.reshadsidiqi.lockflow

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothDevice
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

class LockService : AccessibilityService() {
    private var last: String? = null
    private var level = -1
    private val timer = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            checkUpdate(this@LockService)
            timer.postDelayed(this, 900000L)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> { unlocked = null; last = null; Automation.run(this@LockService, "screenOff", "") }
                Intent.ACTION_SCREEN_ON -> { checkUpdate(this@LockService); Automation.run(this@LockService, "screenOn", "") }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val now = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                    if (level >= 0 && now != level) Automation.run(this@LockService, "level", now.toString())
                    level = now
                }
                Intent.ACTION_USER_PRESENT -> Automation.run(this@LockService, "present", "")
                Intent.ACTION_HEADSET_PLUG -> if (!isInitialStickyBroadcast)
                    Automation.run(this@LockService, if (i.getIntExtra("state", 0) == 1) "headOn" else "headOff", "")
                Intent.ACTION_POWER_CONNECTED -> Automation.run(this@LockService, "plug", "")
                Intent.ACTION_POWER_DISCONNECTED -> Automation.run(this@LockService, "unplug", "")
                Intent.ACTION_BATTERY_LOW -> Automation.run(this@LockService, "low", "")
                BluetoothDevice.ACTION_ACL_CONNECTED -> Automation.run(this@LockService, "btOn", "")
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> Automation.run(this@LockService, "btOff", "")
                Intent.ACTION_TIME_TICK -> Automation.run(this@LockService, "time", SimpleDateFormat("HH:mm", Locale.US).format(Date()))
            }
        }
    }

    private val wifi = object : ConnectivityManager.NetworkCallback() {
        private fun fire(trigger: String) {
            Handler(Looper.getMainLooper()).post { Automation.run(this@LockService, trigger, "") }
        }
        override fun onAvailable(network: Network) = fire("wifiOn")
        override fun onLost(network: Network) = fire("wifiOff")
    }

    override fun onServiceConnected() {
        val filter = IntentFilter()
        listOf(Intent.ACTION_SCREEN_OFF, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED,
            Intent.ACTION_BATTERY_LOW, Intent.ACTION_TIME_TICK,
            Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT, Intent.ACTION_HEADSET_PLUG, Intent.ACTION_BATTERY_CHANGED,
            BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED).forEach { filter.addAction(it) }
        registerReceiver(receiver, filter)
        timer.post(tick)
        instance = this
        getSystemService(ConnectivityManager::class.java).registerNetworkCallback(
            NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi)
    }

    override fun onUnbind(intent: Intent?): Boolean {
        timer.removeCallbacks(tick)
        instance = null
        try { unregisterReceiver(receiver) } catch (ignored: Exception) { }
        try { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(wifi) } catch (ignored: Exception) { }
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val p = event?.packageName?.toString() ?: return
        val keyboard = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        if (p == packageName || p == "com.android.systemui" || p == "android" || keyboard?.startsWith("$p/") == true) return
        if (p != last) {
            last?.let { Automation.run(this, "appClose", it) }
            last = p
            Automation.run(this, "app", p)
        }
        if (p == unlocked) return
        unlocked = null
        if (prefs(this).getStringSet("apps", emptySet())?.contains(p) == true && Schedule.active(this)) {
            showCover()
            startActivity(Intent(this, LockActivity::class.java).putExtra("pkg", p).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION))
        }
    }

    override fun onInterrupt() { }

    /** Hides the locked app at once, while the lock screen is still starting. */
    private fun showCover() {
        if (cover != null) return
        val manager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val view = View(this)
        view.setBackgroundColor(0xFF0F1B33.toInt())
        manager.addView(view, WindowManager.LayoutParams(-1, -1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.OPAQUE))
        coverManager = manager
        cover = view
        Handler(Looper.getMainLooper()).postDelayed({ hideCover() }, 1500)
    }

    companion object {
        var unlocked: String? = null
        var instance: LockService? = null
        private var cover: View? = null
        private var coverManager: WindowManager? = null

        fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("lockflow", Context.MODE_PRIVATE)

        fun hideCover() {
            val view = cover ?: return
            try { coverManager?.removeView(view) } catch (ignored: Exception) { }
            cover = null
        }

        /** Reads the redirect of releases/latest, which avoids the GitHub API's hourly limit. */
        fun checkUpdate(context: Context, force: Boolean = false, result: ((String) -> Unit)? = null) {
            val c = context.applicationContext
            val p = prefs(c)
            if (!force && System.currentTimeMillis() - p.getLong("checked", 0) < 600000L) return
            p.edit().putLong("checked", System.currentTimeMillis()).apply()
            thread {
                var message = "بررسی ناموفق بود؛ اینترنت را بررسی کنید"
                try {
                    val h = URL("https://github.com/sidiqireshad-Mxi/lock-flow-app/releases/latest")
                        .openConnection() as HttpURLConnection
                    h.instanceFollowRedirects = false
                    h.connectTimeout = 10000
                    h.readTimeout = 10000
                    val page = h.getHeaderField("Location")
                    val latest = page.substringAfterLast("/v").toInt()
                    message = "برنامه به‌روز است"
                    if (latest > BuildConfig.VERSION_CODE) {
                        message = "نسخه 1.0.$latest آماده است؛ اعلان را لمس کنید"
                        if (force || latest != p.getInt("notified", 0)) {
                            val n = c.getSystemService(NotificationManager::class.java)
                            val b = if (Build.VERSION.SDK_INT >= 26) {
                                n.createNotificationChannel(NotificationChannel("update2", "آپدیت", NotificationManager.IMPORTANCE_HIGH))
                                Notification.Builder(c, "update2")
                            } else Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH)
                            val open = Intent(Intent.ACTION_VIEW, Uri.parse(page))
                            n.notify(1, b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                                .setContentTitle("نسخه جدید Lock Flow آماده است")
                                .setContentText("برای دانلود لمس کنید")
                                .setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE))
                                .setAutoCancel(true).build())
                            p.edit().putInt("notified", latest).apply()
                        }
                    }
                } catch (ignored: Exception) { }
                if (result != null) Handler(Looper.getMainLooper()).post { result(message) }
            }
        }
    }
}
