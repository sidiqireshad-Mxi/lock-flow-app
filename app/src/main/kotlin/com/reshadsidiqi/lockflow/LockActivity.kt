package com.reshadsidiqi.lockflow

import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import java.security.MessageDigest
import java.security.SecureRandom

class LockActivity : FragmentActivity() {
    private var first: String? = null
    private var wrong = 0
    private var blockedUntil = 0L
    private var done = false
    private var setup = false
    private var usePattern = false
    private var autoFinger: (() -> Unit)? = null
    private lateinit var heading: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val p = LockService.prefs(this)
        setup = !p.contains("pin") || intent.getBooleanExtra("change", false)
        usePattern = p.getBoolean("pattern", false)
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(64, 64, 64, 64)
        box.setBackgroundColor(0xFF0F1B33.toInt())
        box.layoutDirection = View.LAYOUT_DIRECTION_RTL
        heading = TextView(this)
        heading.textSize = 22f
        heading.setTextColor(-1)
        heading.gravity = Gravity.CENTER
        heading.text = hint()
        val pin = EditText(this)
        pin.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
        pin.setTextColor(-1)
        pin.gravity = Gravity.CENTER
        val ok = Button(this)
        ok.text = "تأیید"
        MainActivity.style(ok)
        val pattern = PatternView(this) { submit(it) }
        box.addView(heading)
        box.addView(pin, -1, -2)
        box.addView(ok, -1, -2)
        val size = (280 * resources.displayMetrics.density).toInt()
        box.addView(pattern, size, size)
        ok.setOnClickListener {
            val typed = pin.text.toString()
            pin.setText("")
            submit(typed)
        }
        val mode = Button(this)
        MainActivity.style(mode)
        fun refresh() {
            pin.visibility = if (usePattern) View.GONE else View.VISIBLE
            ok.visibility = pin.visibility
            pattern.visibility = if (usePattern) View.VISIBLE else View.GONE
            mode.text = if (usePattern) "استفاده از رمز عددی" else "استفاده از الگو"
        }
        mode.setOnClickListener {
            usePattern = !usePattern
            first = null
            heading.text = hint()
            refresh()
        }
        if (setup) box.addView(mode, -1, -2)
        refresh()

        @Suppress("DEPRECATION")
        val canFinger = BiometricManager.from(this).canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
        if (!setup && canFinger) {
            val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = success()
                })
            val info = BiometricPrompt.PromptInfo.Builder().setTitle("Lock Flow").setNegativeButtonText("انصراف").build()
            val finger = Button(this)
            finger.text = "اثر انگشت"
            MainActivity.style(finger)
            finger.setOnClickListener { prompt.authenticate(info) }
            box.addView(finger, -1, -2)
            if (savedInstanceState == null) autoFinger = { prompt.authenticate(info) }
        }
        setContentView(box)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) return
        LockService.hideCover()
        autoFinger?.let { action -> window.decorView.postDelayed({ action() }, 150) }
        autoFinger = null
    }

    private fun hint(): String = if (usePattern) {
        if (setup) "الگو بکشید (حداقل ۴ نقطه)" else "الگو را بکشید"
    } else {
        if (setup) "یک رمز عددی بسازید (حداقل ۴ رقم)" else "رمز را وارد کنید"
    }

    private fun hash(s: String): String =
        Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(s.toByteArray()), Base64.NO_WRAP)

    private fun submit(s: String) {
        val p = LockService.prefs(this)
        if (setup) {
            if (s.length < 4) heading.text = hint()
            else if (first == null) { first = s; heading.text = "دوباره تکرار کنید" }
            else if (first == s) {
                val salt = ByteArray(16)
                SecureRandom().nextBytes(salt)
                val t = Base64.encodeToString(salt, Base64.NO_WRAP)
                p.edit().putString("salt", t).putString("pin", hash(t + s)).putBoolean("pattern", usePattern).apply()
                success()
            } else { first = null; heading.text = "یکسان نبود. " + hint() }
            return
        }
        if (SystemClock.elapsedRealtime() < blockedUntil) heading.text = "۳۰ ثانیه صبر کنید"
        else if (hash(p.getString("salt", "") + s) == p.getString("pin", "")) {
            p.edit().remove("fails").apply()
            success()
        }
        else {
            heading.text = "اشتباه است، دوباره امتحان کنید"
            val fails = p.getInt("fails", 0) + 1
            p.edit().putInt("fails", fails).apply()
            if (fails % 3 == 0) Intruder.capture(this)
            if (++wrong % 5 == 0) blockedUntil = SystemClock.elapsedRealtime() + 30000
        }
    }

    private fun success() {
        done = true
        val pkg = intent.getStringExtra("pkg")
        if (pkg == null) MainActivity.authed = true else LockService.unlocked = pkg
        finish()
    }

    @Deprecated("Back must go to the home screen, not to the locked app")
    override fun onBackPressed() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    override fun onStop() {
        super.onStop()
        if (!done && !isChangingConfigurations) finish()
    }
}
