package com.asbar.speedpanel

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.ImageView
import android.widget.EditText
import android.app.AlertDialog
import android.bluetooth.BluetoothManager
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import android.speech.tts.TextToSpeech

class MainActivity : Activity(), LocationListener {
    private lateinit var speedView: TextView
    private lateinit var statusView: TextView
    private lateinit var tripView: TextView
    private lateinit var statsView: TextView
    private val prefs by lazy { getSharedPreferences("trip", MODE_PRIVATE) }
    private val manager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private val handler = Handler(Looper.getMainLooper())

    private lateinit var carImage: ImageView
    private lateinit var speedGauge: Gauge
    private lateinit var rpmGauge: Gauge
    private lateinit var kmhLabel: TextView
    private lateinit var page: LinearLayout
    private val backgrounds = linkedMapOf("Dark" to "#0A0C12", "Black" to "#000000",
        "Navy" to "#0B1B33", "Maroon" to "#23101A")
    private lateinit var carView: TextView
    private var obd: Obd? = null
    private var tts: TextToSpeech? = null
    private var oilMeters = 0f
    private val colors = linkedMapOf("Green" to "#00DC96", "Blue" to "#3DA5FF",
        "Red" to "#FF4D5A", "Gold" to "#FFC247", "White" to "#FFFFFF")

    private var meters = 0f
    private var movingMs = 0L
    private var maxKmh = 0f
    private var last: Location? = null
    private var lastFixAt = 0L
    private var listening = false

    // GPS signal na ho to purani speed screen par na rahe
    private val watchdog = object : Runnable {
        override fun run() {
            if (SystemClock.elapsedRealtime() - lastFixAt > 3000) {
                speedView.text = "--"
                statusView.text = "GPS signal ka intezar..."
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        meters = prefs.getFloat("meters", 0f)
        movingMs = prefs.getLong("movingMs", 0L)
        maxKmh = prefs.getFloat("maxKmh", 0f)

        oilMeters = prefs.getFloat("oilMeters", 0f)
        speedView = label(110f, Color.WHITE)
        statusView = label(18f, Color.GRAY)
        tripView = label(48f, Color.rgb(0, 220, 150))
        statsView = label(22f, Color.LTGRAY)
        val reset = Button(this).apply {
            text = "Trip reset (dabaye rakhein)"
            setOnLongClickListener { resetTrip(); true }
        }

        val left = column()
        left.addView(speedView)
        kmhLabel = label(24f, Color.GRAY).apply { text = "km/h" }
        left.addView(kmhLabel)
        speedGauge = Gauge(this, "km/h", 180f)
        rpmGauge = Gauge(this, "RPM", 7000f)
        left.addView(speedGauge, 0, LinearLayout.LayoutParams(-1, 0, 1f))
        left.addView(rpmGauge, 1, LinearLayout.LayoutParams(-1, 0, 1f))
        speedView.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(t: android.text.Editable) {
                speedGauge.value = t.toString().toFloatOrNull()
            }
            override fun beforeTextChanged(t: CharSequence, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(t: CharSequence, a: Int, b: Int, c: Int) {}
        })
        left.addView(statusView)
        val right = column()
        right.addView(label(20f, Color.GRAY).apply { text = "TRIP" })
        right.addView(tripView)
        right.addView(statsView)
        right.addView(reset, LinearLayout.LayoutParams(-2, -2))

        val root = LinearLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(left, LinearLayout.LayoutParams(0, -1, 1f))
            addView(right, LinearLayout.LayoutParams(0, -1, 1f))
        }
        carImage = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        carView = label(22f, Color.WHITE).apply { text = "OBD connected nahi" }
        val middle = column()
        middle.setPadding(12, 12, 12, 12)
        middle.addView(carImage, LinearLayout.LayoutParams(-1, 0, 1f))
        middle.addView(carView)
        root.addView(middle, 1, LinearLayout.LayoutParams(0, -1, 1.3f))

        val bar = LinearLayout(this).apply { gravity = Gravity.CENTER }
        fun button(name: String, action: () -> Unit) =
            bar.addView(Button(this).apply { text = name; setOnClickListener { action() } })
        button("Car photo") {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "image/*" }, 2)
        }
        button("Color") { pickColor() }
        button("Style") {
            prefs.edit().putBoolean("gauge", !prefs.getBoolean("gauge", true)).apply()
            applyStyle()
        }
        button("Background") { pickBackground() }
        button("Welcome") { editWelcome() }
        button("OBD") { pickObd() }
        button("Oil") { editOil() }

        page = column()
                root.setBackgroundColor(Color.TRANSPARENT)
        page.addView(root, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(bar)
        setContentView(page)
        applyColor()
        applyStyle()
        loadPhoto()
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) speak() }
        speedView.text = "--"
        render()

        if (hasPermission()) startGps() else requestPermissions(
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 1)
    }

    private fun label(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
    }

    private fun column() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
    }

    private fun hasPermission() = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, results: IntArray) {
        if (hasPermission()) startGps()
        else statusView.text = "Settings mein precise location allow karein"
    }

    @SuppressLint("MissingPermission")
    private fun startGps() {
        if (listening) return
        if (!manager.allProviders.contains(LocationManager.GPS_PROVIDER)) {
            statusView.text = "Is panel mein GPS nahi mila"
            return
        }
        manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this)
        listening = true
        handler.post(watchdog)
    }

    override fun onLocationChanged(location: Location) {
        lastFixAt = SystemClock.elapsedRealtime()
        if (!location.hasAccuracy() || location.accuracy > 25f) {
            statusView.text = "GPS signal kamzor"
            speedView.text = "--"
            return
        }
        statusView.text = "GPS OK"
        val mps = if (location.hasSpeed()) location.speed else 0f
        val moving = mps > 1.0f // khari gaari ka GPS jhatka ignore
        val kmh = if (moving) mps * 3.6f else 0f
        speedView.text = Math.round(kmh).toString()

        val previous = last
        if (previous == null) {
            last = location
        } else if (moving) {
            meters += previous.distanceTo(location)
            oilMeters += previous.distanceTo(location)
            val gap = (location.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000
            if (gap < 5000) movingMs += gap
            last = location
        } else {
            last = location
        }
        if (kmh > maxKmh) maxKmh = kmh
        render()
    }

    private fun render() {
        tripView.text = "%.2f km".format(meters / 1000)
        val avg = if (movingMs > 0) meters / (movingMs / 1000f) * 3.6f else 0f
        val minutes = movingMs / 60000
        statsView.text = "Time: %d:%02d\nAverage: %.0f km/h\nMax: %.0f km/h"
            .format(minutes / 60, minutes % 60, avg, maxKmh)
        val left = prefs.getInt("oilKm", 5000) - (oilMeters / 1000).toInt()
        statsView.append(if (left > 0) "\nOil change: $left km baqi" else "\nOIL CHANGE DUE")
    }

    private fun resetTrip() {
        meters = 0f
        movingMs = 0L
        maxKmh = 0f
        last = null
        save()
        render()
    }

    private fun save() {
        prefs.edit().putFloat("meters", meters).putLong("movingMs", movingMs)
            .putFloat("maxKmh", maxKmh).putFloat("oilMeters", oilMeters).apply()
    }

    private fun applyColor() {
        val c = Color.parseColor(prefs.getString("color", "#00DC96"))
        speedView.setTextColor(c)
        tripView.setTextColor(c)
        speedGauge.accent = c
        rpmGauge.accent = c
    }

    private fun applyStyle() {
        val gauge = prefs.getBoolean("gauge", true)
        val round = if (gauge) android.view.View.VISIBLE else android.view.View.GONE
        val digital = if (gauge) android.view.View.GONE else android.view.View.VISIBLE
        speedGauge.visibility = round
        rpmGauge.visibility = round
        speedView.visibility = digital
        kmhLabel.visibility = digital
        page.setBackgroundColor(Color.parseColor(prefs.getString("background", "#0A0C12")))
    }

    private fun pickBackground() {
        AlertDialog.Builder(this).setTitle("Background")
            .setItems(backgrounds.keys.toTypedArray()) { _, i ->
                prefs.edit().putString("background", backgrounds.values.elementAt(i)).apply()
                applyStyle()
            }.show()
    }

    private fun pickColor() {
        AlertDialog.Builder(this).setTitle("Theme color")
            .setItems(colors.keys.toTypedArray()) { _, i ->
                prefs.edit().putString("color", colors.values.elementAt(i)).apply()
                applyColor()
            }.show()
    }

    private fun loadPhoto() {
        val uri = prefs.getString("photo", null) ?: return
        runCatching {
            val source = ImageDecoder.createSource(contentResolver, Uri.parse(uri))
            carImage.setImageBitmap(ImageDecoder.decodeBitmap(source) { d, info, _ ->
                d.setTargetSampleSize(maxOf(1, info.size.width / 800))
            })
        }
    }

    override fun onActivityResult(request: Int, result: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (request != 2 || result != RESULT_OK) return
        contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        prefs.edit().putString("photo", uri.toString()).apply()
        loadPhoto()
    }

    private fun speak() {
        tts?.speak(prefs.getString("welcome", "Welcome. Drive safely."),
            TextToSpeech.QUEUE_FLUSH, null, "welcome")
    }

    private fun ask(title: String, initial: String, done: (String) -> Unit) {
        val input = EditText(this).apply { setText(initial) }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("Save") { _, _ -> done(input.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun editWelcome() = ask("Welcome message",
        prefs.getString("welcome", "Welcome. Drive safely.")!!) {
        prefs.edit().putString("welcome", it).apply()
        speak()
    }

    private fun editOil() = ask("Oil change kitne km baad? (save se counter reset)",
        prefs.getInt("oilKm", 5000).toString()) {
        prefs.edit().putInt("oilKm", it.toIntOrNull() ?: 5000).apply()
        oilMeters = 0f
        save()
        render()
    }

    private fun pickObd() {
        if (android.os.Build.VERSION.SDK_INT >= 31 && checkSelfPermission(
                Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 3)
            return
        }
        val adapter = getSystemService(BluetoothManager::class.java).adapter
        val devices = adapter?.bondedDevices?.toList().orEmpty()
        if (devices.isEmpty()) {
            carView.text = "Pehle Bluetooth settings mein OBD pair karein"
            return
        }
        AlertDialog.Builder(this).setTitle("OBD adapter")
            .setItems(devices.map { it.name ?: it.address }.toTypedArray()) { _, i ->
                obd?.close()
                carView.text = "Connecting..."
                obd = Obd(devices[i],
                    { d -> runOnUiThread { show(d) } },
                    { m -> runOnUiThread { carView.text = m } }).also { it.start() }
            }.show()
    }

    private fun show(d: CarData) {
        fun v(x: Any?) = x?.toString() ?: "N/A"
        val average = if (d.maf != null && d.maf > 0 && d.speed != null) {
            val litresPerHour = d.maf / 14.7 / 745 * 3600
            "%.1f km/L (andaza)".format(d.speed / litresPerHour)
        } else "N/A"
        val engine = when (d.mil) {
            true -> "CHECK ENGINE ON\n${d.codes}"
            false -> "Check engine: OFF"
            null -> "Check engine: N/A"
        }
        val hot = if ((d.coolant ?: 0) >= 105) "  GARAM!" else ""
        rpmGauge.value = d.rpm?.toFloat()
        carView.text = "RPM: ${v(d.rpm)}\nWater/Coolant: ${v(d.coolant)} °C$hot\n" +
            "Oil temp: ${v(d.oil)} °C\nLive average: $average\n$engine"
    }

    override fun onProviderEnabled(provider: String) {}
    override fun onProviderDisabled(provider: String) {
        statusView.text = "Location off hai, on karein"
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    override fun onDestroy() {
        manager.removeUpdates(this)
        obd?.close()
        tts?.shutdown()
        handler.removeCallbacks(watchdog)
        super.onDestroy()
    }
}
