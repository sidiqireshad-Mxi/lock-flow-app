package com.reshadsidiqi.lockflow

import android.accessibilityservice.AccessibilityService
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.view.KeyEvent
import android.media.AudioManager
import android.os.Build
import androidx.appcompat.app.AlertDialog
import java.util.Locale
import java.util.TreeMap

/** Rules are stored one per line: trigger|triggerArg|action|actionArg|label */
object Automation {
    private val TRIGGERS = arrayOf("وصل شدن شارژر", "جدا شدن شارژر", "کم شدن باتری", "ساعت مشخص", "باز شدن یک برنامه",
        "وصل شدن وای‌فای", "قطع شدن وای‌فای", "وصل شدن بلوتوث", "قطع شدن بلوتوث",
        "وصل شدن هدفون سیمی", "جدا شدن هدفون سیمی", "روشن شدن صفحه", "خاموش شدن صفحه", "باز کردن قفل گوشی")
    private val T = arrayOf("plug", "unplug", "low", "time", "app", "wifiOn", "wifiOff", "btOn", "btOff", "headOn", "headOff", "screenOn", "screenOff", "present")
    private val ACTIONS = arrayOf("قطع صدای رسانه", "صدای رسانه تا آخر", "حالت لرزش", "نمایش اعلان", "باز کردن یک برنامه",
        "روشن کردن چراغ‌قوه", "خاموش کردن چراغ‌قوه", "زنگ عادی", "پخش موسیقی", "توقف موسیقی", "رفتن به صفحه اصلی", "قفل کردن صفحه (اندروید ۹+)")
    private val A = arrayOf("mute", "loud", "vibrate", "notify", "open",
        "torchOn", "torchOff", "normal", "play", "pause", "home", "lockScreen")

    private fun rules(c: Context): MutableList<String> =
        (LockService.prefs(c).getString("rules", "") ?: "").split("\n").filter { it.isNotEmpty() }.toMutableList()

    private fun save(c: Context, list: List<String>) =
        LockService.prefs(c).edit().putString("rules", list.joinToString("\n")).apply()

    fun show(a: Activity, apps: TreeMap<String, String>) {
        val list = rules(a)
        val labels = list.map { it.split("|", limit = 5)[4] }.toTypedArray()
        val b = AlertDialog.Builder(a)
            .setTitle(if (labels.isEmpty()) "هنوز قانونی ندارید" else "برای حذف، قانون را لمس کنید")
            .setPositiveButton("قانون جدید") { _, _ -> add(a, apps) }
            .setNegativeButton("بستن", null)
        if (labels.isNotEmpty()) b.setItems(labels) { _, i ->
            AlertDialog.Builder(a).setMessage("این قانون حذف شود؟\n" + labels[i])
                .setPositiveButton("حذف") { _, _ -> list.removeAt(i); save(a, list); show(a, apps) }
                .setNegativeButton("خیر", null).show()
        }
        b.show()
    }

    private fun pickApp(a: Activity, apps: TreeMap<String, String>, picked: (String, String) -> Unit) {
        val names = apps.keys.map { it.substringBefore("\n") }.toTypedArray()
        val packages = apps.values.toList()
        AlertDialog.Builder(a).setTitle("کدام برنامه؟").setItems(names) { _, i -> picked(packages[i], names[i]) }.show()
    }

    private fun add(a: Activity, apps: TreeMap<String, String>) {
        AlertDialog.Builder(a).setTitle("وقتی…").setItems(TRIGGERS) { _, t ->
            fun chooseAction(targ: String, tl: String) {
                AlertDialog.Builder(a).setTitle("آنگاه…").setItems(ACTIONS) { _, i ->
                    fun finish(aarg: String, al: String) {
                        val list = rules(a)
                        list.add("${T[t]}|$targ|${A[i]}|$aarg|${TRIGGERS[t]} $tl ← ${ACTIONS[i]} $al")
                        save(a, list)
                        show(a, apps)
                    }
                    if (A[i] == "open") pickApp(a, apps) { pkg, name -> finish(pkg, name) } else finish("", "")
                }.show()
            }
            when (T[t]) {
                "app" -> pickApp(a, apps) { pkg, name -> chooseAction(pkg, name) }
                "time" -> TimePickerDialog(a, { _, h, m ->
                    val s = String.format(Locale.US, "%02d:%02d", h, m)
                    chooseAction(s, s)
                }, 8, 0, true).show()
                else -> chooseAction("", "")
            }
        }.show()
    }

    fun run(c: Context, trigger: String, arg: String) {
        for (line in rules(c)) {
            val r = line.split("|", limit = 5)
            if (r[0] != trigger || r[1] != arg) continue
            try {
                val audio = c.getSystemService(AudioManager::class.java)
                when (r[2]) {
                    "mute" -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                    "loud" -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
                    "vibrate" -> audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    "open" -> c.packageManager.getLaunchIntentForPackage(r[3])
                        ?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    "torchOn", "torchOff" -> {
                        val cameras = c.getSystemService(CameraManager::class.java)
                        val id = cameras.cameraIdList.first {
                            cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                        }
                        cameras.setTorchMode(id, r[2] == "torchOn")
                    }
                    "normal" -> audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    "play", "pause" -> {
                        val key = if (r[2] == "play") KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
                        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
                    }
                    "home" -> (c as? LockService)?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    "lockScreen" -> if (Build.VERSION.SDK_INT >= 28)
                        (c as? LockService)?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                    else -> {
                        val n = c.getSystemService(NotificationManager::class.java)
                        val b = if (Build.VERSION.SDK_INT >= 26) {
                            n.createNotificationChannel(NotificationChannel("auto", "اتوماسیون", NotificationManager.IMPORTANCE_DEFAULT))
                            Notification.Builder(c, "auto")
                        } else Notification.Builder(c)
                        n.notify(line.hashCode(), b.setSmallIcon(android.R.drawable.ic_dialog_info)
                            .setContentTitle("Lock Flow").setContentText(r[4]).build())
                    }
                }
            } catch (ignored: Exception) { }
        }
    }
}
