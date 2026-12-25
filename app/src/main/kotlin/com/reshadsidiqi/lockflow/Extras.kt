@file:Suppress("DEPRECATION")

package com.reshadsidiqi.lockflow

import android.app.Activity
import android.app.TimePickerDialog
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.hardware.Camera
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.appcompat.app.AlertDialog
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Front camera photo after wrong attempts, kept in the app's private storage. */
object Intruder {
    private var busy = false

    /** Saves a preview frame instead of taking a picture, so there is no shutter sound. */
    private fun save(c: Context, data: ByteArray, size: Camera.Size, rotation: Int) {
        val out = ByteArrayOutputStream()
        YuvImage(data, ImageFormat.NV21, size.width, size.height, null)
            .compressToJpeg(Rect(0, 0, size.width, size.height), 90, out)
        val raw = BitmapFactory.decodeByteArray(out.toByteArray(), 0, out.size())
        val upright = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height,
            Matrix().apply { postRotate(rotation.toFloat()) }, true)
        File(dir(c), "${System.currentTimeMillis()}.jpg").outputStream().use { upright.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        photos(c).drop(50).forEach { it.delete() }
    }

    private fun dir(c: Context) = File(c.filesDir, "intruders").apply { mkdirs() }
    private fun photos(c: Context) = (dir(c).listFiles() ?: emptyArray<File>()).sortedByDescending { it.name }

    fun capture(context: Context) {
        val c = context.applicationContext
        if (c.checkSelfPermission(android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return
        if (busy) return
        var camera: Camera? = null
        var texture: SurfaceTexture? = null
        fun close() {
            camera?.release()
            camera = null
            texture?.release()
            texture = null
            busy = false
        }
        try {
            val info = Camera.CameraInfo()
            val id = (0 until Camera.getNumberOfCameras()).firstOrNull {
                Camera.getCameraInfo(it, info)
                info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT
            } ?: return
            Camera.getCameraInfo(id, info)
            busy = true
            val cam = Camera.open(id)
            camera = cam
            texture = SurfaceTexture(10)
            cam.setPreviewTexture(texture)
            cam.parameters = cam.parameters.apply {
                supportedPreviewSizes.filter { it.width <= 1280 }.maxByOrNull { it.width }?.let { setPreviewSize(it.width, it.height) }
            }
            cam.startPreview()
            val handler = Handler(Looper.getMainLooper())
            handler.postDelayed({
                try {
                    camera?.setOneShotPreviewCallback { data, source ->
                        try { save(c, data, source.parameters.previewSize, info.orientation) } catch (e: Exception) { }
                        close()
                    }
                } catch (e: Exception) { close() }
            }, 700)
            handler.postDelayed({ close() }, 5000)
        } catch (e: Exception) { close() }
    }

    fun show(a: Activity) {
        val files = photos(a)
        val format = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val labels = files.map { format.format(Date(it.nameWithoutExtension.toLong())) }.toTypedArray()
        val b = AlertDialog.Builder(a)
            .setTitle(if (files.isEmpty()) "هنوز عکسی نیست" else "عکس‌های مزاحم")
            .setNegativeButton("بستن", null)
        if (files.isNotEmpty()) {
            b.setItems(labels) { _, i ->
                val image = ImageView(a)
                image.adjustViewBounds = true
                image.setImageBitmap(BitmapFactory.decodeFile(files[i].path, BitmapFactory.Options()))
                AlertDialog.Builder(a).setView(image).setPositiveButton("بستن", null).show()
            }
            b.setPositiveButton("حذف همه") { _, _ -> files.forEach { it.delete() } }
        }
        b.show()
    }
}

/** Apps are locked only between "from" and "to"; without them, always. */
object Schedule {
    fun active(c: Context): Boolean {
        val p = LockService.prefs(c)
        val from = p.getString("from", null) ?: return true
        val to = p.getString("to", null) ?: return true
        val now = SimpleDateFormat("HH:mm", Locale.US).format(Calendar.getInstance().time)
        return if (from <= to) now >= from && now < to else now >= from || now < to
    }

    private fun pick(a: Activity, title: String, done: (String) -> Unit) {
        val dialog = TimePickerDialog(a, { _, h, m -> done(String.format(Locale.US, "%02d:%02d", h, m)) }, 8, 0, true)
        dialog.setTitle(title)
        dialog.show()
    }

    fun show(a: Activity) {
        val p = LockService.prefs(a)
        val from = p.getString("from", null)
        val message = if (from == null) "قفل همیشه فعال است."
            else "قفل فقط از $from تا ${p.getString("to", "")} فعال است."
        AlertDialog.Builder(a).setTitle("زمان‌بندی قفل").setMessage(message)
            .setPositiveButton("تعیین ساعت") { _, _ ->
                pick(a, "شروع") { start -> pick(a, "پایان") { end ->
                    p.edit().putString("from", start).putString("to", end).apply()
                } }
            }
            .setNeutralButton("همیشه") { _, _ -> p.edit().remove("from").remove("to").apply() }
            .setNegativeButton("بستن", null).show()
    }
}
