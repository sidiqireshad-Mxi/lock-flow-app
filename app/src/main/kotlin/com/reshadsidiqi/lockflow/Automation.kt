package com.reshadsidiqi.lockflow

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.KeyEvent
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import java.util.Calendar
import java.util.Locale
import java.util.TreeMap

/** Rules are stored one per line: trigger|triggerArg|action;delaySeconds;condition|actionArg|label */
object Automation {
    private val TRIGGERS = listOf("plug" to "وصل شدن شارژر", "unplug" to "جدا شدن شارژر", "low" to "کم شدن باتری",
        "level" to "رسیدن باتری به درصد…", "time" to "ساعت مشخص", "app" to "باز شدن برنامه", "appClose" to "خارج شدن از برنامه",
        "wifiOn" to "وصل شدن وای‌فای", "wifiOff" to "قطع شدن وای‌فای", "btOn" to "وصل شدن بلوتوث", "btOff" to "قطع شدن بلوتوث",
        "headOn" to "وصل شدن هدفون", "headOff" to "جدا شدن هدفون", "screenOn" to "روشن شدن صفحه",
        "screenOff" to "خاموش شدن صفحه", "present" to "باز کردن قفل گوشی")
    private val ACTIONS = listOf("notify" to "اعلان با متن دلخواه", "speak" to "خواندن متن با صدا", "open" to "باز کردن برنامه",
        "url" to "باز کردن لینک", "bright" to "تنظیم روشنایی (٪)", "dndOn" to "روشن کردن مزاحم نشوید",
        "dndOff" to "خاموش کردن مزاحم نشوید", "vibe" to "لرزاندن گوشی", "mute" to "قطع صدای رسانه", "loud" to "صدای رسانه تا آخر",
        "vibrate" to "حالت لرزش", "normal" to "زنگ عادی", "torchOn" to "روشن کردن چراغ‌قوه", "torchOff" to "خاموش کردن چراغ‌قوه",
        "play" to "پخش موسیقی", "pause" to "توقف موسیقی", "home" to "رفتن به صفحه اصلی", "lockScreen" to "قفل صفحه (اندروید ۹+)")
    private val DELAYS = listOf(0 to "بلافاصله", 10 to "بعد از ۱۰ ثانیه", 60 to "بعد از ۱ دقیقه", 300 to "بعد از ۵ دقیقه")
    private val CONDITIONS = listOf("any" to "همیشه", "charging" to "فقط هنگام شارژ",
        "battery" to "فقط وقتی شارژ نمی‌شود", "night" to "فقط شب (۲۲ تا ۶)")
    private var tts: TextToSpeech? = null

    private fun rules(c: Context): MutableList<String> =
        (LockService.prefs(c).getString("rules", "") ?: "").split("\n").filter { it.isNotEmpty() }.toMutableList()

    private fun save(c: Context, list: List<String>) =
        LockService.prefs(c).edit().putString("rules", list.joinToString("\n")).apply()

    fun show(a: Activity, apps: TreeMap<String, String>) {
        val list = rules(a)
        val labels = list.map { it.split("|", limit = 5)[4] }
        val b = AlertDialog.Builder(a)
            .setTitle(if (labels.isEmpty()) "هنوز قانونی ندارید" else "برای حذف، قانون را لمس کنید")
            .setPositiveButton("قانون جدید") { _, _ -> add(a, apps) }
            .setNegativeButton("بستن", null)
        if (labels.isNotEmpty()) b.setItems(labels.toTypedArray()) { _, i ->
            AlertDialog.Builder(a).setMessage("این قانون حذف شود؟\n" + labels[i])
                .setPositiveButton("حذف") { _, _ -> list.removeAt(i); save(a, list); show(a, apps) }
                .setNegativeButton("خیر", null).show()
        }
        b.show()
    }

    private fun choose(a: Activity, title: String, items: List<String>, picked: (Int) -> Unit) {
        AlertDialog.Builder(a).setTitle(title).setItems(items.toTypedArray()) { _, i -> picked(i) }.show()
    }

    /** Asks for whatever extra value a trigger or action needs. */
    private fun ask(a: Activity, apps: TreeMap<String, String>, id: String, done: (String, String) -> Unit) {
        when (id) {
            "app", "appClose", "open" -> {
                val names = apps.keys.map { it.substringBefore("\n") }
                val packages = apps.values.toList()
                choose(a, "کدام برنامه؟", names) { done(packages[it], names[it]) }
            }
            "time" -> TimePickerDialog(a, { _, h, m ->
                val s = String.format(Locale.US, "%02d:%02d", h, m)
                done(s, s)
            }, 8, 0, true).show()
            "level", "bright", "notify", "speak", "url" -> {
                val input = EditText(a)
                if (id == "level" || id == "bright") input.inputType = android.text.InputType.TYPE_CLASS_NUMBER
                AlertDialog.Builder(a).setTitle(if (id == "level" || id == "bright") "عدد ۱ تا ۱۰۰" else "متن یا آدرس")
                    .setView(input).setPositiveButton("ادامه") { _, _ ->
                        var s = input.text.toString().replace("|", " ").replace("\n", " ").trim()
                        if (id == "level" || id == "bright") s = (s.toIntOrNull() ?: 50).coerceIn(1, 100).toString()
                        done(s, s)
                    }.show()
            }
            else -> done("", "")
        }
    }

    private fun add(a: Activity, apps: TreeMap<String, String>) {
        choose(a, "وقتی…", TRIGGERS.map { it.second }) { t ->
            ask(a, apps, TRIGGERS[t].first) { targ, tl ->
                choose(a, "آنگاه…", ACTIONS.map { it.second }) { i ->
                    val action = ACTIONS[i].first
                    ask(a, apps, action) { aarg, al ->
                        choose(a, "چه زمانی؟", DELAYS.map { it.second }) { d ->
                            choose(a, "شرط", CONDITIONS.map { it.second }) { k ->
                                val list = rules(a)
                                list.add("${TRIGGERS[t].first}|$targ|$action;${DELAYS[d].first};${CONDITIONS[k].first}|$aarg|" +
                                    "${TRIGGERS[t].second} $tl ← ${ACTIONS[i].second} $al (${DELAYS[d].second}، ${CONDITIONS[k].second})")
                                save(a, list)
                                requestAccess(a, action)
                                show(a, apps)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun requestAccess(a: Activity, action: String) {
        if (action.startsWith("dnd") && !a.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted)
            a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        if (action == "bright" && !Settings.System.canWrite(a))
            a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName)))
    }

    private fun allowed(c: Context, condition: String): Boolean {
        val charging = c.getSystemService(BatteryManager::class.java).isCharging
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (condition) {
            "charging" -> charging
            "battery" -> !charging
            "night" -> hour >= 22 || hour < 6
            else -> true
        }
    }

    fun run(c: Context, trigger: String, arg: String) {
        for (line in rules(c)) {
            val r = line.split("|", limit = 5)
            if (r[0] != trigger || r[1] != arg) continue
            val parts = r[2].split(";")
            val delay = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            Handler(Looper.getMainLooper()).postDelayed({
                try {
                    if (allowed(c, parts.getOrElse(2) { "any" })) act(c, parts[0], r[3], r[4], line.hashCode())
                } catch (ignored: Exception) { }
            }, delay * 1000)
        }
    }

    private fun act(c: Context, action: String, value: String, label: String, id: Int) {
        val audio = c.getSystemService(AudioManager::class.java)
        val notifications = c.getSystemService(NotificationManager::class.java)
        val service = c as? LockService
        when (action) {
            "mute" -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
            "loud" -> audio.setStreamVolume(AudioManager.STREAM_MUSIC, audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC), 0)
            "vibrate" -> audio.ringerMode = AudioManager.RINGER_MODE_VIBRATE
            "normal" -> audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
            "open" -> c.packageManager.getLaunchIntentForPackage(value)
                ?.let { c.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            "url" -> c.startActivity(Intent(Intent.ACTION_VIEW,
                Uri.parse(if (value.contains(":")) value else "https://$value")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "speak" -> {
                val current = tts
                if (current != null) {
                    current.speak(value, TextToSpeech.QUEUE_ADD, null, "lockflow")
                } else {
                    tts = TextToSpeech(c.applicationContext) { status ->
                        if (status == TextToSpeech.SUCCESS) {
                            tts?.speak(value, TextToSpeech.QUEUE_ADD, null, "lockflow")
                        } else {
                            tts = null
                        }
                        Unit
                    }
                }
            }
            "bright" -> {
                Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
                Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value.toInt() * 255 / 100)
            }
            "dndOn" -> notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
            "dndOff" -> notifications.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            "vibe" -> {
                @Suppress("DEPRECATION")
                (c.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(800)
            }
            "torchOn", "torchOff" -> {
                val cameras = c.getSystemService(CameraManager::class.java)
                val camera = cameras.cameraIdList.first {
                    cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
                cameras.setTorchMode(camera, action == "torchOn")
            }
            "play", "pause" -> {
                val key = if (action == "play") KeyEvent.KEYCODE_MEDIA_PLAY else KeyEvent.KEYCODE_MEDIA_PAUSE
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            }
            "home" -> { service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME) }
            "lockScreen" -> {
                if (Build.VERSION.SDK_INT >= 28) service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            }
            "notify" -> {
                val b = if (Build.VERSION.SDK_INT >= 26) {
                    notifications.createNotificationChannel(NotificationChannel("auto", "اتوماسیون", NotificationManager.IMPORTANCE_DEFAULT))
                    Notification.Builder(c, "auto")
                } else Notification.Builder(c)
                notifications.notify(id, b.setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle("Lock Flow").setContentText(value.ifEmpty { label }).build())
            }
        }
    }
}
