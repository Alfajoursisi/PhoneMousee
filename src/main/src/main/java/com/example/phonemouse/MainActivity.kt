package com.example.phonemouse

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.math.abs

// Protocolo UDP (texto simple):
//   "M dx dy"  -> mover el cursor dx, dy píxeles
//   "L"        -> clic izquierdo
//   "R"        -> clic derecho
class MainActivity : AppCompatActivity() {

    private val sender = Executors.newSingleThreadExecutor()
    private var socket: DatagramSocket? = null

    private lateinit var ipField: EditText
    private lateinit var portField: EditText

    // Sensibilidad: súbela si el cursor va lento, bájala si va muy rápido.
    private val sensitivity = 1.8f

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("cfg", MODE_PRIVATE)

        ipField = EditText(this).apply {
            hint = "IP de la PS4 (o de la PC para probar)"
            setText(prefs.getString("ip", "192.168.1.100"))
            inputType = InputType.TYPE_CLASS_TEXT
        }
        portField = EditText(this).apply {
            hint = "Puerto"
            setText(prefs.getString("port", "9021"))
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val pad = Pad(this).apply {
            setBackgroundColor(Color.DKGRAY)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
            addView(ipField)
            addView(portField)
            addView(pad)
        }
        setContentView(root)
    }

    override fun onPause() {
        super.onPause()
        getSharedPreferences("cfg", MODE_PRIVATE).edit()
            .putString("ip", ipField.text.toString().trim())
            .putString("port", portField.text.toString().trim())
            .apply()
    }

    override fun onDestroy() {
        super.onDestroy()
        sender.execute { socket?.close() }
        sender.shutdown()
    }

    private fun send(msg: String) {
        val host = ipField.text.toString().trim()
        val port = portField.text.toString().toIntOrNull() ?: return
        sender.execute {
            try {
                val s = socket ?: DatagramSocket().also { socket = it }
                val data = msg.toByteArray()
                s.send(DatagramPacket(data, data.size, InetAddress.getByName(host), port))
            } catch (_: Exception) {
                // IP inválida o sin red: se ignora
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    inner class Pad(ctx: Context) : View(ctx) {
        private var lastX = 0f
        private var lastY = 0f
        private var accX = 0f
        private var accY = 0f
        private var downTime = 0L
        private var totalMove = 0f
        private var maxPointers = 0

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.x
                    lastY = e.y
                    accX = 0f
                    accY = 0f
                    downTime = e.eventTime
                    totalMove = 0f
                    maxPointers = 1
                }

                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (e.pointerCount > maxPointers) maxPointers = e.pointerCount
                }

                MotionEvent.ACTION_POINTER_UP -> {
                    // Al soltar un dedo, reubicar la referencia en el que queda
                    val remaining = if (e.actionIndex == 0) 1 else 0
                    lastX = e.getX(remaining)
                    lastY = e.getY(remaining)
                }

                MotionEvent.ACTION_MOVE -> {
                    if (e.pointerCount == 1) {
                        val rawDx = e.x - lastX
                        val rawDy = e.y - lastY
                        totalMove += abs(rawDx) + abs(rawDy)
                        accX += rawDx * sensitivity
                        accY += rawDy * sensitivity
                        val ix = accX.toInt()
                        val iy = accY.toInt()
                        if (ix != 0 || iy != 0) {
                            send("M $ix $iy")
                            accX -= ix
                            accY -= iy
                        }
                        lastX = e.x
                        lastY = e.y
                    }
                }

                MotionEvent.ACTION_UP -> {
                    val quick = e.eventTime - downTime < 250
                    if (quick && totalMove < 20f) {
                        when (maxPointers) {
                            1 -> send("L") // toque con un dedo = clic izquierdo
                            2 -> send("R") // toque con dos dedos = clic derecho
                        }
                    }
                }
            }
            return true
        }
    }
}
