package com.example.gpsstampcamera

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.os.BundleCompat
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var locationText: TextView
    private lateinit var savedText: TextView
    private lateinit var preview: ImageView
    private lateinit var captureButton: Button
    private lateinit var tracker: LocationTracker

    private val worker = Executors.newSingleThreadExecutor()

    /** Photo file the camera app is writing to, and the fix we had when the shutter was opened. */
    private var pendingPhoto: File? = null
    private var locationAtCapture: Location? = null

    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasLocationPermission()) tracker.start()
            else locationText.setText(R.string.no_location_permission)
        }

    private val takePicture =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val photo = pendingPhoto
            pendingPhoto = null
            if (success && photo != null && photo.length() > 0) {
                stampAndSave(photo, tracker.best ?: locationAtCapture)
            } else {
                photo?.delete()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        locationText = view<TextView>(R.id.locationText)
        savedText = view<TextView>(R.id.savedText)
        preview = view<ImageView>(R.id.preview)
        captureButton = view<Button>(R.id.captureButton)

        savedInstanceState?.let {
            pendingPhoto = it.getString(KEY_PHOTO)?.let(::File)
            locationAtCapture = BundleCompat.getParcelable(it, KEY_LOCATION, Location::class.java)
        }

        tracker = LocationTracker(this) { showLocation(it) }
        captureButton.setOnClickListener { capture() }

        val needed = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) needed += Manifest.permission.WRITE_EXTERNAL_STORAGE
        val missing = needed.filter { !isGranted(it) }
        if (missing.isNotEmpty()) permissionRequest.launch(missing.toTypedArray())
    }

    override fun onResume() {
        super.onResume()
        if (hasLocationPermission()) tracker.start()
    }

    override fun onPause() {
        super.onPause()
        tracker.stop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingPhoto?.let { outState.putString(KEY_PHOTO, it.path) }
        (tracker.best ?: locationAtCapture)?.let { outState.putParcelable(KEY_LOCATION, it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun capture() {
        if (tracker.best == null) {
            Toast.makeText(this, R.string.waiting_for_gps, Toast.LENGTH_SHORT).show()
        }
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        val photo = File(dir, "raw_${System.currentTimeMillis()}.jpg")
        val uri: Uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photo)
        pendingPhoto = photo
        locationAtCapture = tracker.best
        try {
            takePicture.launch(uri)
        } catch (e: ActivityNotFoundException) {
            pendingPhoto = null
            Toast.makeText(this, "No camera app found", Toast.LENGTH_LONG).show()
        }
    }

    private fun stampAndSave(photo: File, location: Location?) {
        captureButton.isEnabled = false
        savedText.text = "Stamping photo…"
        val takenAt = Date()
        worker.execute {
            val result = runCatching { PhotoStamper.process(applicationContext, photo, location, takenAt) }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                captureButton.isEnabled = true
                result.onSuccess { uri ->
                    preview.setImageURI(uri)
                    savedText.text = "Saved to Pictures/GPSStamp"
                }.onFailure { e ->
                    savedText.text = "Failed to save: ${e.message}"
                }
            }
        }
    }

    private fun showLocation(loc: Location) {
        val acc = if (loc.hasAccuracy()) String.format(Locale.US, "  (±%.0f m, %s)", loc.accuracy, loc.provider) else ""
        locationText.text = "${PhotoStamper.formatLat(loc.latitude)}\n${PhotoStamper.formatLon(loc.longitude)}$acc"
    }

    private fun <T : View> view(id: Int): T =
        requireNotNull(findViewById<T>(id)) { "View missing from layout" }

    private fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasLocationPermission() =
        isGranted(Manifest.permission.ACCESS_FINE_LOCATION) || isGranted(Manifest.permission.ACCESS_COARSE_LOCATION)

    companion object {
        private const val KEY_PHOTO = "pending_photo"
        private const val KEY_LOCATION = "capture_location"
    }
}
