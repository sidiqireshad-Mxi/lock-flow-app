package com.reshadsidiqi.lockflow

import android.accessibilityservice.AccessibilityService
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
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
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.TreeMap

/** A rule runs all its actions, in order, when any one of its triggers happens. */
object Automation {
    private val TRIGGERS = listOf("plug" to "وصل شدن شارژر", "unplug" to "جدا شدن شارژر", "low" to "کم شدن باتری",
        "level" to "رسیدن باتری به درصد…", "time" to "ساعت مشخص", "app" to "باز شدن برنامه", "appClose" to "خارج شدن از برنامه",
        "wifiOn" to "وصل شدن وای‌فای", "wifiOff" to "قطع شدن وای‌فای", "btOn" to "وصل شدن بلوتوث", "btOff" to "قطع شدن بلوتوث",
        "headOn" to "وصل شدن هدفون", "headOff" to "جدا شدن هدفون", "screenOn" to "روشن شدن صفحه",
        "screenOff" to "خاموش شدن صفحه", "present" to "باز کردن قفل گوشی")
    private val ACTIONS = listOf("locOn" to "روشن کردن GPS", "locOff" to "خاموش کردن GPS",
        "rotateOn" to "چرخش خودکار روشن", "rotateOff" to "چرخش خودکار خاموش", "timeout" to "زمان خاموشی صفحه (ثانیه)",
        "next" to "آهنگ بعدی", "notify" to "اعلان با متن دلخواه", "speak" to "خواندن متن با صدا", "open" to "باز کردن برنامه",
        "url" to "باز کردن لینک", "bright" to "تنظیم روشنایی (٪)", "dndOn" to "روشن کردن مزاحم نشوید",
        "dndOff" to "خاموش کردن مزاحم نشوید", "vibe" to "لرزاندن گوشی", "mute" to "قطع صدای رسانه", "loud" to "صدای رسانه تا آخر",
        "vibrate" to "حالت لرزش", "normal" to "زنگ عادی", "torchOn" to "روشن کردن چراغ‌قوه", "torchOff" to "خاموش کردن چراغ‌قوه",
        "play" to "پخش موسیقی", "pause" to "توقف موسیقی", "home" to "رفتن به صفحه اصلی", "lockScreen" to "قفل صفحه (اندروید ۹+)")
    private val DELAYS = listOf(0 to "بلافاصله", 10 to "بعد از ۱۰ ثانیه", 60 to "بعد از ۱ دقیقه", 300 to "بعد از ۵ دقیقه")
    private val CONDITIONS = listOf("any" to "همیشه", "charging" to "فقط هنگام شارژ",
        "battery" to "فقط وقتی شارژ نمی‌شود", "night" to "فقط شب (۲۲ تا ۶)")
    private var tts: TextToSpeech? = null

    private fun item(id: String, arg: String, label: String) = JSONObject().put("id", id).put("arg", arg).put("label", label)

    private fun rule(t: List<JSONObject>, a: List<JSONObject>, delay: Int, condition: String) = JSONObject()
        .put("on", true).put("t", JSONArray(t)).put("a", JSONArray(a)).put("d", delay).put("c", condition)

    private fun items(r: JSONObject, key: String): List<JSONObject> =
        r.getJSONArray(key).let { array -> List(array.length()) { array.getJSONObject(it) } }

    private fun rules(c: Context): MutableList<JSONObject> {
        val p = LockService.prefs(c)
        val saved = p.getString("rules2", null)
        if (saved != null) {
            val array = JSONArray(saved)
            return MutableList(array.length()) { array.getJSONObject(it) }
        }
        // Rules written by earlier versions, one per line
        return (p.getString("rules", "") ?: "").split("\n").filter { it.isNotEmpty() }.map { line ->
            val r = line.split("|", limit = 5)
            val x = r[2].split(";")
            val names = r[4].split(" ← ", limit = 2)
            rule(listOf(item(r[0], r[1], names[0])), listOf(item(x[0], r[3], names.getOrElse(1) { x[0] })),
                x.getOrNull(1)?.toIntOrNull() ?: 0, x.getOrElse(2) { "any" })
        }.toMutableList()
    }

    private fun save(c: Context, list: List<JSONObject>) =
        LockService.prefs(c).edit().putString("rules2", JSONArray(list).toString()).apply()

    private fun describe(r: JSONObject) = (if (r.optBoolean("on", true)) "" else "⏸ ") + "وقتی " +
        items(r, "t").joinToString(" یا ") { it.getString("label") } + " ← " +
        items(r, "a").joinToString(" + ") { it.getString("label") }

    fun show(a: Activity, apps: TreeMap<String, String>) {
        val list = rules(a)
        val labels = list.map { describe(it) }
        val b = AlertDialog.Builder(a)
            .setTitle(if (labels.isEmpty()) "هنوز قانونی ندارید" else "قانون‌ها")
            .setPositiveButton("قانون جدید") { _, _ -> pickTriggers(a, apps, mutableListOf()) }
            .setNegativeButton("بستن", null)
        if (labels.isNotEmpty()) b.setItems(labels.toTypedArray()) { _, i ->
            choose(a, labels[i], listOf("فعال / غیرفعال", "اجرای آزمایشی", "حذف")) { choice ->
                when (choice) {
                    0 -> list[i].put("on", !list[i].optBoolean("on", true))
                    1 -> perform(a, list[i])
                    else -> list.removeAt(i)
                }
                save(a, list)
                show(a, apps)
            }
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
            "level", "bright", "timeout", "notify", "speak", "url" -> {
                val input = EditText(a)
                val number = id == "level" || id == "bright" || id == "timeout"
                if (number) input.inputType = android.text.InputType.TYPE_CLASS_NUMBER
                AlertDialog.Builder(a).setTitle(if (id == "timeout") "ثانیه (۱۵ تا ۱۸۰۰)" else if (number) "عدد ۱ تا ۱۰۰" else "متن یا آدرس")
                    .setView(input).setPositiveButton("ادامه") { _, _ ->
                        var s = input.text.toString().replace("|", " ").replace("\n", " ").trim()
                        if (number) s = (s.toIntOrNull() ?: 50).coerceIn(if (id == "timeout") 15 else 1, if (id == "timeout") 1800 else 100).toString()
                        done(s, s)
                    }.show()
            }
            else -> done("", "")
        }
    }

    private fun more(a: Activity, next: () -> Unit, again: () -> Unit) {
        choose(a, "ادامه؟", listOf("مرحله بعد", "➕ افزودن یکی دیگر")) { if (it == 0) next() else again() }
    }

    private fun pickTriggers(a: Activity, apps: TreeMap<String, String>, triggers: MutableList<JSONObject>) {
        choose(a, "وقتی…", TRIGGERS.map { it.second }) { t ->
            ask(a, apps, TRIGGERS[t].first) { arg, shown ->
                triggers.add(item(TRIGGERS[t].first, arg, "${TRIGGERS[t].second} $shown".trim()))
                more(a, { pickActions(a, apps, triggers, mutableListOf()) }, { pickTriggers(a, apps, triggers) })
            }
        }
    }

    private fun pickActions(a: Activity, apps: TreeMap<String, String>, triggers: List<JSONObject>,
                            actions: MutableList<JSONObject>) {
        choose(a, "آنگاه…", ACTIONS.map { it.second }) { i ->
            ask(a, apps, ACTIONS[i].first) { arg, shown ->
                actions.add(item(ACTIONS[i].first, arg, "${ACTIONS[i].second} $shown".trim()))
                more(a, {
                    choose(a, "چه زمانی؟", DELAYS.map { it.second }) { d ->
                        choose(a, "شرط", CONDITIONS.map { it.second }) { k ->
                            val list = rules(a)
                            list.add(rule(triggers, actions, DELAYS[d].first, CONDITIONS[k].first))
                            save(a, list)
                            show(a, apps)
                            requestAccess(a, actions.map { it.getString("id") })
                        }
                    }
                }, { pickActions(a, apps, triggers, actions) })
            }
        }
    }

    private fun requestAccess(a: Activity, ids: List<String>) {
        if (ids.any { it.startsWith("loc") } &&
            a.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") != PackageManager.PERMISSION_GRANTED) {
            AlertDialog.Builder(a).setTitle("اجازه GPS")
                .setMessage("یک بار با ADB اجرا کنید:\n\nadb shell pm grant ${a.packageName} android.permission.WRITE_SECURE_SETTINGS")
                .setPositiveButton("باشه", null).show()
        } else if (ids.any { it.startsWith("dnd") } &&
            !a.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
            a.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        } else if (ids.any { it == "bright" || it == "timeout" || it.startsWith("rotate") } && !Settings.System.canWrite(a)) {
            a.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + a.packageName)))
        }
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

    private fun perform(c: Context, r: JSONObject) {
        val handler = Handler(Looper.getMainLooper())
        items(r, "a").forEachIndexed { i, x ->
            handler.postDelayed({
                try {
                    act(c, x.getString("id"), x.getString("arg"), x.getString("label"), x.toString().hashCode())
                } catch (ignored: Exception) { }
            }, r.getInt("d") * 1000L + i * 800L)
        }
    }

    fun run(c: Context, trigger: String, arg: String) {
        for (r in rules(c)) {
            val matches = items(r, "t").any { it.getString("id") == trigger && it.getString("arg") == arg }
            if (matches && r.optBoolean("on", true) && allowed(c, r.getString("c"))) perform(c, r)
        }
    }

    private fun act(c: Context, action: String, value: String, label: String, id: Int) {
        val audio = c.getSystemService(AudioManager::class.java)
        val notifications = c.getSystemService(NotificationManager::class.java)
        val service = LockService.instance
        when (action) {
            "locOn", "locOff" -> { Settings.Secure.putInt(c.contentResolver, "location_mode", if (action == "locOn") 3 else 0) }
            "rotateOn", "rotateOff" -> {
                Settings.System.putInt(c.contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (action == "rotateOn") 1 else 0)
            }
            "timeout" -> { Settings.System.putInt(c.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, value.toInt() * 1000) }
            "next" -> {
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT))
                audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT))
            }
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
