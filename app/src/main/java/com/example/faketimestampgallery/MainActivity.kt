package com.example.faketimestampgallery

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.faketimestampgallery.databinding.ActivityMainBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class MainActivity : AppCompatActivity(), SensorEventListener, LocationListener {

    private lateinit var binding: ActivityMainBinding
    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager

    private var lat = -6.4061
    private var lng = 107.4629
    private var speedKmh = 0.0
    private var altitudeM = 66.8
    private var azimuthDeg = 0f

    private var accuracyText = "3,80"
    private var streetText = "Jalan Kampung Baru Timur"
    private var areaText = "Cikampek Kota"
    private var ownerText = "Dery Kusuma Putra"

    private var lastGeocodedLat = Double.NaN
    private var lastGeocodedLng = Double.NaN
    private val geocodeExecutor = Executors.newSingleThreadExecutor()

    private var currentVideoUri: Uri? = null
    private var liveClockMillis: Long = System.currentTimeMillis()
    private var isEditingDateText = false

    private var lastAccelTs = 0L
    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private val handler = Handler(Looper.getMainLooper())
    private val indoDateFormatter = SimpleDateFormat("EEEE, dd MMMM yyyy HH:mm:ss", Locale("id", "ID"))

    private val positionOptions = listOf(
        "Atas Kiri",
        "Atas Tengah",
        "Atas Kanan",
        "Bawah Kiri",
        "Bawah Tengah",
        "Bawah Kanan"
    )

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted && binding.cbUseRealGps.isChecked) {
            startRealGpsUpdates()
        } else if (!granted) {
            binding.cbUseRealGps.isChecked = false
            Toast.makeText(this, "Izin lokasi GPS ditolak", Toast.LENGTH_SHORT).show()
        }
    }

    private val clockRunnable = object : Runnable {
        override fun run() {
            var changed = false

            if (binding.cbLiveClock.isChecked) {
                liveClockMillis += 1000L
                if (!isEditingDateText && !binding.etCustomDateTime.hasFocus()) {
                    binding.etCustomDateTime.setText(indoDateFormatter.format(Date(liveClockMillis)))
                }
                changed = true
            }

            if (binding.cbAutoCoords.isChecked && !binding.cbUseRealGps.isChecked) {
                val rad = Math.toRadians(azimuthDeg.toDouble())
                val stepMeters = 1.5
                lat += (stepMeters / 111_320.0) * cos(rad)
                lng += (stepMeters / (111_320.0 * cos(Math.toRadians(lat)))) * sin(rad)
                if (speedKmh < 4.5) speedKmh = 5.4
                syncInputsFromState()
                changed = true
            }

            if (changed) {
                refreshOverlayText()
            }
            handler.postDelayed(this, 1000L)
        }
    }

    private val pickMediaLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        val mime = contentResolver.getType(uri) ?: ""
        if (mime.startsWith("video/")) {
            currentVideoUri = uri
            binding.ivGalleryPhoto.visibility = View.GONE
            binding.vvGalleryVideo.visibility = View.VISIBLE
            binding.vvGalleryVideo.setVideoURI(uri)
            binding.vvGalleryVideo.setOnPreparedListener { mp ->
                mp.isLooping = true
                binding.vvGalleryVideo.start()
            }
        } else {
            currentVideoUri = null
            binding.vvGalleryVideo.stopPlayback()
            binding.vvGalleryVideo.visibility = View.GONE
            binding.ivGalleryPhoto.visibility = View.VISIBLE
            binding.ivGalleryPhoto.setImageURI(uri)
        }
    }

    private val pickLogoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let { binding.ivLogoOverlay.setImageURI(it) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager

        binding.tvOverlayInfo.elevation = 10f
        binding.mapOverlay.elevation = 10f
        binding.ivLogoOverlay.elevation = 10f
        binding.compassOverlay.elevation = 10f

        liveClockMillis = System.currentTimeMillis()
        binding.etCustomDateTime.setText(indoDateFormatter.format(Date(liveClockMillis)))

        setupPositionControls()
        setupFreeDragControls()
        setupControls()

        syncInputsFromState()
        refreshOverlayText()
        reverseGeocodeLocation(lat, lng, force = true)
        enforceLicenseGate()
    }

    private fun enforceLicenseGate() {
        val savedKey = LicenseManager.getSavedLicenseKey(this)
        if (savedKey.isNotBlank()) {
            LicenseManager.checkLicense(this, savedKey, activateIfUnbound = false) { result ->
                runOnUiThread {
                    if (!result.valid) {
                        showLicenseDialog(savedKey, result.message)
                    }
                }
            }
        } else {
            showLicenseDialog("", "Masukkan kode lisensi untuk mengaktifkan aplikasi.")
        }
    }

    private fun showLicenseDialog(prefillKey: String, infoMessage: String) {
        val input = EditText(this).apply {
            hint = "Kode Lisensi"
            setText(prefillKey)
        }
        val devId = LicenseManager.getDeviceId(this)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Aktivasi Lisensi")
            .setMessage("$infoMessage\n\nDevice ID: $devId")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Aktifkan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val key = input.text.toString().trim()
                if (key.isEmpty()) {
                    Toast.makeText(this, "Kode lisensi wajib diisi", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                Toast.makeText(this, "Memeriksa lisensi...", Toast.LENGTH_SHORT).show()
                LicenseManager.checkLicense(this, key, activateIfUnbound = true) { result ->
                    runOnUiThread {
                        if (result.valid) {
                            Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        } else {
                            Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun setupPositionControls() {
        bindPositionSpinner(binding.spPosText, binding.tvOverlayInfo, defaultIndex = 5)
        bindPositionSpinner(binding.spPosMap, binding.mapOverlay, defaultIndex = 3)
        bindPositionSpinner(binding.spPosLogo, binding.ivLogoOverlay, defaultIndex = 0)
        bindPositionSpinner(binding.spPosCompass, binding.compassOverlay, defaultIndex = 2)
    }

    private fun bindPositionSpinner(spinner: Spinner, targetView: View, defaultIndex: Int) {
        val adapter = object : ArrayAdapter<String>(
            this,
            android.R.layout.simple_spinner_item,
            positionOptions
        ) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                return super.getView(position, convertView, parent).apply {
                    (this as? TextView)?.setTextColor(Color.WHITE)
                }
            }

            override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View {
                return super.getDropDownView(position, convertView, parent).apply {
                    setBackgroundColor(Color.parseColor("#2C2C2C"))
                    (this as? TextView)?.setTextColor(Color.WHITE)
                }
            }
        }
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(defaultIndex)

        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                applyPresetPosition(targetView, position)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun applyPresetPosition(view: View, positionIndex: Int) {
        val params = view.layoutParams as FrameLayout.LayoutParams
        params.gravity = when (positionIndex) {
            0 -> Gravity.TOP or Gravity.START
            1 -> Gravity.TOP or Gravity.CENTER_HORIZONTAL
            2 -> Gravity.TOP or Gravity.END
            3 -> Gravity.BOTTOM or Gravity.START
            4 -> Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            5 -> Gravity.BOTTOM or Gravity.END
            else -> Gravity.BOTTOM or Gravity.END
        }
        view.translationX = 0f
        view.translationY = 0f
        view.layoutParams = params
    }

    private fun setupFreeDragControls() {
        enableFreeDrag(binding.tvOverlayInfo)
        enableFreeDrag(binding.mapOverlay)
        enableFreeDrag(binding.ivLogoOverlay)
        enableFreeDrag(binding.compassOverlay)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun enableFreeDrag(view: View) {
        var dX = 0f
        var dY = 0f

        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dX = v.x - event.rawX
                    dY = v.y - event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val parent = v.parent as View
                    val maxX = (parent.width - v.width).coerceAtLeast(0).toFloat()
                    val maxY = (parent.height - v.height).coerceAtLeast(0).toFloat()
                    v.x = (event.rawX + dX).coerceIn(0f, maxX)
                    v.y = (event.rawY + dY).coerceIn(0f, maxY)
                    true
                }
                else -> false
            }
        }
    }
    private fun setupControls() {
        binding.btnPickPhoto.setOnClickListener { pickMediaLauncher.launch("*/*") }
        binding.btnPickLogo.setOnClickListener { pickLogoLauncher.launch("image/*") }
        binding.btnSaveResult.setOnClickListener { saveCanvasToGallery() }

        binding.cbUseRealGps.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                requestOrStartGps()
            } else {
                stopRealGpsUpdates()
            }
        }

        binding.btnApplyManual.setOnClickListener {
            binding.cbUseRealGps.isChecked = false
            stopRealGpsUpdates()

            val parsedDate = parseManualDate(binding.etCustomDateTime.text.toString().trim())
            if (parsedDate != null) {
                liveClockMillis = parsedDate.time
            }

            lat = binding.etLat.text.toString().replace(",", ".").toDoubleOrNull() ?: lat
            lng = binding.etLng.text.toString().replace(",", ".").toDoubleOrNull() ?: lng
            speedKmh = binding.etSpeed.text.toString().replace(",", ".").toDoubleOrNull() ?: speedKmh
            altitudeM = binding.etAltitude.text.toString().replace(",", ".").toDoubleOrNull() ?: altitudeM

            if (binding.etStreet.text.isNotBlank()) streetText = binding.etStreet.text.toString().trim()
            if (binding.etArea.text.isNotBlank()) areaText = binding.etArea.text.toString().trim()
            if (binding.etAccuracy.text.isNotBlank()) accuracyText = binding.etAccuracy.text.toString().trim()
            if (binding.etUserName.text.isNotBlank()) ownerText = binding.etUserName.text.toString().trim()

            isEditingDateText = false
            syncInputsFromState()
            refreshOverlayText()
            reverseGeocodeLocation(lat, lng, force = true)
            Toast.makeText(this, "Data fake diterapkan (waktu & koordinat tetap hidup)", Toast.LENGTH_SHORT).show()
        }

        binding.sbTextSize.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            binding.tvOverlayInfo.textSize = progress.coerceAtLeast(8).toFloat()
        })

        binding.sbMapScale.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            val scale = (progress + 50) / 100f
            binding.mapOverlay.scaleX = scale
            binding.mapOverlay.scaleY = scale
        })
        binding.sbMapAlpha.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            binding.mapOverlay.alpha = progress / 100f
        })

        binding.sbLogoScale.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            val scale = (progress + 50) / 100f
            binding.ivLogoOverlay.scaleX = scale
            binding.ivLogoOverlay.scaleY = scale
        })
        binding.sbLogoAlpha.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            binding.ivLogoOverlay.alpha = progress / 100f
        })

        binding.sbCompassScale.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            val scale = (progress + 50) / 100f
            binding.compassOverlay.scaleX = scale
            binding.compassOverlay.scaleY = scale
        })
        binding.sbCompassAlpha.setOnSeekBarChangeListener(simpleSeekBar { progress ->
            binding.compassOverlay.alpha = progress / 100f
        })
    }

    private fun reverseGeocodeLocation(targetLat: Double, targetLng: Double, force: Boolean = false) {
        if (!force && !lastGeocodedLat.isNaN() && !lastGeocodedLng.isNaN()) {
            val movedDeg = hypot(targetLat - lastGeocodedLat, targetLng - lastGeocodedLng)
            if (movedDeg < 0.0025) return
        }
        lastGeocodedLat = targetLat
        lastGeocodedLng = targetLng

        geocodeExecutor.execute {
            try {
                if (!Geocoder.isPresent()) return@execute
                val geocoder = Geocoder(this, Locale("id", "ID"))

                @Suppress("DEPRECATION")
                val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    var resultList: List<android.location.Address>? = null
                    val latch = java.util.concurrent.CountDownLatch(1)
                    geocoder.getFromLocation(targetLat, targetLng, 1) { list ->
                        resultList = list
                        latch.countDown()
                    }
                    latch.await(3, java.util.concurrent.TimeUnit.SECONDS)
                    resultList
                } else {
                    geocoder.getFromLocation(targetLat, targetLng, 1)
                }

                val addr = addresses?.firstOrNull() ?: return@execute
                val roadCandidate = listOfNotNull(
                    addr.thoroughfare?.takeIf { it.isNotBlank() },
                    addr.subThoroughfare?.takeIf { it.isNotBlank() }
                ).joinToString(" ").ifBlank {
                    addr.featureName?.takeIf { it.isNotBlank() } ?: streetText
                }

                val areaCandidate = listOfNotNull(
                    addr.locality?.takeIf { it.isNotBlank() },
                    addr.subAdminArea?.takeIf { it.isNotBlank() }
                ).distinct().joinToString(" ").ifBlank {
                    addr.subLocality?.takeIf { it.isNotBlank() } ?: areaText
                }

                runOnUiThread {
                    streetText = roadCandidate
                    areaText = areaCandidate
                    binding.etStreet.setText(streetText)
                    binding.etArea.setText(areaText)
                    refreshOverlayText()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun parseManualDate(raw: String): Date? {
        if (raw.isBlank()) return null
        val patterns = listOf(
            "EEEE, dd MMMM yyyy HH:mm:ss",
            "dd MMMM yyyy HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "dd/MM/yyyy HH:mm:ss",
            "HH:mm:ss"
        )
        for (p in patterns) {
            try {
                val sdf = SimpleDateFormat(p, Locale("id", "ID")).apply { isLenient = true }
                val parsed = sdf.parse(raw)
                if (parsed != null) {
                    if (p == "HH:mm:ss") {
                        val currentCal = java.util.Calendar.getInstance().apply { timeInMillis = liveClockMillis }
                        val timeCal = java.util.Calendar.getInstance().apply { time = parsed }
                        currentCal.set(java.util.Calendar.HOUR_OF_DAY, timeCal.get(java.util.Calendar.HOUR_OF_DAY))
                        currentCal.set(java.util.Calendar.MINUTE, timeCal.get(java.util.Calendar.MINUTE))
                        currentCal.set(java.util.Calendar.SECOND, timeCal.get(java.util.Calendar.SECOND))
                        return currentCal.time
                    }
                    return parsed
                }
            } catch (_: Exception) {
            }
        }
        return null
    }

    private fun requestOrStartGps() {
        val fineGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarseGranted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (fineGranted || coarseGranted) {
            startRealGpsUpdates()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRealGpsUpdates() {
        try {
            val lastKnown = locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
            lastKnown?.let { onLocationChanged(it) }

            if (locationManager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1500L, 1f, this)
            }
            if (locationManager.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000L, 2f, this)
            }
            Toast.makeText(this, "GPS asli HP aktif", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengakses GPS: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopRealGpsUpdates() {
        try {
            locationManager.removeUpdates(this)
        } catch (_: Exception) {
        }
    }

    override fun onLocationChanged(location: Location) {
        if (!binding.cbUseRealGps.isChecked) return
        lat = location.latitude
        lng = location.longitude
        if (location.hasSpeed()) {
            speedKmh = (location.speed * 3.6).toDouble()
        }
        if (location.hasAltitude()) {
            altitudeM = location.altitude
        }
        if (location.hasAccuracy()) {
            accuracyText = String.format(Locale("id", "ID"), "%.2f", location.accuracy)
        }
        syncInputsFromState()
        refreshOverlayText()
        reverseGeocodeLocation(lat, lng)
    }

    private fun syncInputsFromState() {
        binding.etLat.setText(String.format(Locale.US, "%.4f", lat))
        binding.etLng.setText(String.format(Locale.US, "%.4f", lng))
        binding.etSpeed.setText(String.format(Locale.US, "%.1f", speedKmh))
        binding.etAltitude.setText(String.format(Locale.US, "%.1f", altitudeM))
    }

    private fun formatCoordPair(latVal: Double, lngVal: Double): String {
        val latDir = if (latVal < 0) "S" else "N"
        val lngDir = if (lngVal < 0) "W" else "E"
        val latFmt = String.format(Locale("id", "ID"), "%.4f", abs(latVal))
        val lngFmt = String.format(Locale("id", "ID"), "%.4f", abs(lngVal))
        return "${latFmt}${latDir} ${lngFmt}${lngDir} ±${accuracyText}m"
    }

    private fun refreshOverlayText() {
        val dt = if (binding.cbLiveClock.isChecked) {
            indoDateFormatter.format(Date(liveClockMillis))
        } else {
            binding.etCustomDateTime.text.toString().ifBlank {
                indoDateFormatter.format(Date(liveClockMillis))
            }
        }
        val speedFmt = String.format(Locale("id", "ID"), "%.1f", speedKmh)
        val altFmt = String.format(Locale("id", "ID"), "%.1f", altitudeM)

        binding.tvOverlayInfo.text = """
            $dt
            ${formatCoordPair(lat, lng)}
            $streetText
            $areaText
            Altitude:${altFmt}msnm
            Speed:${speedFmt}km/h
            $ownerText
        """.trimIndent()

        binding.mapOverlay.setLocation(lat, lng, streetText, areaText)
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || !binding.cbMotionSensor.isChecked) return

        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                SensorManager.getOrientation(rotationMatrix, orientationAngles)
                val deg = Math.toDegrees(orientationAngles[0].toDouble()).toFloat()
                azimuthDeg = ((deg % 360f) + 360f) % 360f
                binding.compassOverlay.setAzimuth(azimuthDeg)
                binding.mapOverlay.setLocation(lat, lng, streetText, areaText)
            }

            Sensor.TYPE_LINEAR_ACCELERATION -> {
                if (binding.cbUseRealGps.isChecked) return
                val now = event.timestamp
                if (lastAccelTs != 0L) {
                    val dtSec = ((now - lastAccelTs) / 1_000_000_000.0).coerceIn(0.0, 0.5)
                    val ax = event.values[0].toDouble()
                    val ay = event.values[1].toDouble()
                    val az = event.values[2].toDouble()

                    val rad = Math.toRadians(azimuthDeg.toDouble())
                    val forwardAcc = ay * cos(rad) + ax * sin(rad)
                    if (abs(forwardAcc) > 0.25) {
                        val deltaMeters = forwardAcc * dtSec * dtSec * 4.0
                        lat += (deltaMeters / 111_320.0) * cos(rad)
                        lng += (deltaMeters / (111_320.0 * cos(Math.toRadians(lat)))) * sin(rad)
                        speedKmh = (speedKmh + forwardAcc * dtSec * 3.6).coerceIn(0.0, 180.0)
                    } else {
                        speedKmh = (speedKmh * 0.92).let { if (it < 0.1) 0.0 else it }
                    }

                    if (abs(az) > 0.35) {
                        altitudeM += az * dtSec * 1.5
                    }

                    syncInputsFromState()
                    refreshOverlayText()
                }
                lastAccelTs = now
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun saveCanvasToGallery() {
        val activeVideo = currentVideoUri
        if (binding.vvGalleryVideo.visibility == View.VISIBLE && activeVideo != null) {
            binding.btnSaveResult.isEnabled = false
            val overlays = listOf(
                binding.tvOverlayInfo,
                binding.mapOverlay,
                binding.ivLogoOverlay,
                binding.compassOverlay
            )
            VideoExporter.exportOverlayVideo(
                context = this,
                videoUri = activeVideo,
                overlayViews = overlays,
                onProgress = { msg ->
                    runOnUiThread {
                        binding.btnSaveResult.text = msg
                    }
                },
                onFinished = { _, message ->
                    runOnUiThread {
                        binding.btnSaveResult.isEnabled = true
                        binding.btnSaveResult.text = "Simpan"
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    }
                }
            )
            return
        }

        val view = binding.canvasContainer
        if (view.width <= 0 || view.height <= 0) return

        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "FakeTS_${System.currentTimeMillis()}.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/FakeTimestampGallery")
        }

        val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            Toast.makeText(this, "Tersimpan ke Galeri", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Gagal menyimpan gambar", Toast.LENGTH_SHORT).show()
        }
        bitmap.recycle()
    }

    override fun onResume() {
        super.onResume()
        if (binding.vvGalleryVideo.visibility == View.VISIBLE) {
            binding.vvGalleryVideo.start()
        }
        if (binding.cbUseRealGps.isChecked) {
            requestOrStartGps()
        }
        handler.post(clockRunnable)
        sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.also {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
        sensorManager.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.also {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        super.onPause()
        if (binding.vvGalleryVideo.visibility == View.VISIBLE) {
            binding.vvGalleryVideo.pause()
        }
        stopRealGpsUpdates()
        handler.removeCallbacks(clockRunnable)
        sensorManager.unregisterListener(this)
    }

    private fun simpleSeekBar(onChange: (Int) -> Unit) =
        object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                onChange(progress)
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        }
}
