package com.example.nexus

/**
 * MainActivity.kt
 * ──────────────────────────────────────────────────────
 * Sensores utilizados:
 *  - TYPE_PROXIMITY: detecta si la mano está cerca o lejos
 *  - TYPE_ACCELEROMETER: detecta movimiento brusco del celular
 * ──────────────────────────────────────────────────────
 */

import android.content.Intent              // Para navegar entre Activities (MenuActivity → MainActivity)
import android.hardware.Sensor             // Representa un sensor físico del dispositivo
import android.hardware.SensorEvent        // Contiene los datos que entrega un sensor al cambiar
import android.hardware.SensorEventListener // Interfaz para escuchar cambios de los sensores
import android.hardware.SensorManager      // Servicio del sistema para acceder a los sensores
import android.media.MediaPlayer           // Reproduce archivos de audio (música y voces)
import android.os.Bundle                   // Maneja el estado guardado de la Activity
import android.os.Handler                  // Permite ejecutar código con retraso o en bucle (loop del juego)
import android.os.Looper                   // Hilo principal de la app, necesario para el Handler
import android.os.VibrationEffect          // Define el patrón de vibración (duración, intensidad)
import android.os.Vibrator                 // Servicio del sistema para activar la vibración
import android.view.View                   // Clase base de los elementos visuales (barra de estabilidad)
import android.view.WindowManager          // Permite configurar la ventana (modo pantalla completa)
import android.view.animation.AnimationUtils // Carga animaciones XML desde res/anim/
import android.widget.ImageView            // Elemento visual para mostrar imágenes (Bocchi)
import android.widget.TextView             // Elemento visual para mostrar texto (timer, estado, récord)
import androidx.appcompat.app.AppCompatActivity // Clase base de la Activity con soporte de compatibilidad

class MainActivity : AppCompatActivity(), SensorEventListener {

    // ── Vistas: referencias a los elementos del layout XML ──
    private lateinit var entityImage: ImageView   // imagen central de Bocchi
    private lateinit var stateText: TextView      // texto del estado (CALMADA / INESTABLE / CRÍTICA)
    private lateinit var stabilityBar: View       // barra de estabilidad (relleno)
    private lateinit var stabilityBarBg: View     // barra de estabilidad (fondo)
    private lateinit var stabilityValue: TextView // número de estabilidad (0-100)
    private lateinit var timerText: TextView      // cronómetro de supervivencia
    private lateinit var recordText: TextView     // mejor tiempo guardado

    // ── Sensores ──
    private lateinit var sensorManager: SensorManager  // gestor de sensores del sistema
    private var proximitySensor: Sensor? = null         // sensor de proximidad
    private var accelerometerSensor: Sensor? = null     // acelerómetro

    // ── Sonidos ──
    private var mediaPlayerBg: MediaPlayer? = null      // música de fondo (loop infinito)
    private var mediaPlayerVoice: MediaPlayer? = null   // voces según estado

    // ── Estado del juego ──
    private var stability = 65f       // nivel de estabilidad actual (0-100), empieza en 65
    private var isHandNear = false    // true si la mano está cerca del sensor
    private var isGameOver = false    // true si el juego terminó
    private var currentState = "calm" // estado visual actual

    // ── Récord ──
    private var recordSeconds = 0     // mejor tiempo en segundos

    // ── Timer ──
    private var secondsAlive = 0                          // segundos sobrevividos
    private val handler = Handler(Looper.getMainLooper()) // manejador para loops en el hilo principal

    // ── Variable de referencia para la barra (reservada) ──
    private val BAR_MAX_DP = 260f

    // ────────────────────────────────────────────────────
    // CICLO DE VIDA
    // ────────────────────────────────────────────────────

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Activar modo pantalla completa
        window.setFlags(
            WindowManager.LayoutParams.FLAG_FULLSCREEN,
            WindowManager.LayoutParams.FLAG_FULLSCREEN
        )

        // Conectar vistas del XML con el código
        entityImage    = findViewById(R.id.entityImage)
        stateText      = findViewById(R.id.stateText)
        stabilityBar   = findViewById(R.id.stabilityBar)
        stabilityBarBg = findViewById(R.id.stabilityBarBg)
        stabilityValue = findViewById(R.id.stabilityValue)
        timerText      = findViewById(R.id.timerText)
        recordText     = findViewById(R.id.recordText)

        // Inicializar sensores
        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        proximitySensor = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
        accelerometerSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        // Iniciar el juego
        startGame()
    }

    /**
     * onResume: registra los sensores y reanuda la música
     * cuando la app vuelve a primer plano.
     */
    override fun onResume() {
        super.onResume()
        mediaPlayerBg?.start()
        proximitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
        accelerometerSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    /**
     * onPause: libera los sensores y pausa la música
     * cuando la app va a segundo plano.
     */
    override fun onPause() {
        super.onPause()
        mediaPlayerBg?.pause()
        sensorManager.unregisterListener(this)
        handler.removeCallbacksAndMessages(null)
    }

    /**
     * onDestroy: libera todos los recursos de audio
     * para evitar fugas de memoria.
     */
    override fun onDestroy() {
        super.onDestroy()
        mediaPlayerBg?.stop()
        mediaPlayerBg?.release()
        mediaPlayerBg = null
        mediaPlayerVoice?.stop()
        mediaPlayerVoice?.release()
        mediaPlayerVoice = null
    }

    // ────────────────────────────────────────────────────
    // LÓGICA DEL JUEGO
    // ────────────────────────────────────────────────────

    /**
     * startGame: reinicia todas las variables y arranca el juego.
     * Carga el récord guardado, inicia el loop de estabilidad y el timer.
     */
    private fun startGame() {
        startBgMusic()
        val prefs = getSharedPreferences("nexus_prefs", MODE_PRIVATE)
        recordSeconds = prefs.getInt("record", 0)
        updateRecordText()
        stability    = 65f
        isGameOver   = false
        secondsAlive = 0
        currentState = "calm"
        setEntityState("calm")
        startStabilityLoop()
        startTimer()
    }

    /**
     * startStabilityLoop: loop principal que corre cada 100ms.
     * Sube o baja la estabilidad según si la mano está cerca o lejos.
     */
    private fun startStabilityLoop() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (isGameOver) return

                if (isHandNear) {
                    stability -= 3.5f  // mano cerca → estabilidad baja rápido
                } else {
                    stability += 1.8f  // mano lejos → estabilidad sube moderado
                }

                // Clamp: limitar el valor entre 0 y 100
                stability = stability.coerceIn(0f, 100f)

                updateStabilityBar()
                updateStateByStability()

                handler.postDelayed(this, 100)
            }
        }, 100)
    }

    /**
     * updateStateByStability: decide qué estado mostrar según el nivel.
     * > 70  → CALMADA
     * 35-70 → INESTABLE
     * < 35  → CRÍTICA
     * <= 1  → GAME OVER
     */
    private fun updateStateByStability() {
        val newState = when {
            stability > 70f -> "calm"
            stability > 35f -> "unstable"
            else            -> "critical"
        }

        // Solo actualiza la UI si el estado cambió
        if (newState != currentState) {
            currentState = newState
            setEntityState(newState)
        }

        if (stability <= 1f && !isGameOver) {
            triggerGameOver()
        }
    }

    /**
     * startTimer: contador de segundos en formato MM:SS.
     */
    private fun startTimer() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (isGameOver) return
                secondsAlive++
                val min = secondsAlive / 60
                val sec = secondsAlive % 60
                timerText.text = "%02d:%02d".format(min, sec)
                handler.postDelayed(this, 1000)
            }
        }, 1000)
    }

    /**
     * triggerGameOver: activa el fin del juego.
     * Guarda el récord si se superó, y regresa al menú tras 3 segundos.
     */
    private fun triggerGameOver() {
        isGameOver = true
        setEntityState("critical")
        stateText.text = "☠ GAME OVER"
        stateText.setTextColor(0xFFFF2222.toInt())
        timerText.setTextColor(0xFFFF2222.toInt())

        // Guardar récord si el tiempo actual es mayor
        if (secondsAlive > recordSeconds) {
            recordSeconds = secondsAlive
            val prefs = getSharedPreferences("nexus_prefs", MODE_PRIVATE)
            prefs.edit().putInt("record", recordSeconds).apply()
        }

        updateRecordText()

        // Volver al menú después de 3 segundos
        handler.postDelayed({
            val intent = Intent(this, MenuActivity::class.java)
            intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
            startActivity(intent)
            finish()
        }, 3000)
    }

    // ────────────────────────────────────────────────────
    // SENSORES
    // ────────────────────────────────────────────────────

    /**
     * onSensorChanged: recibe datos de los sensores en tiempo real.
     *
     * Proximidad: distance < maxRange → CERCA, isHandNear = true
     *             distance = maxRange → LEJOS, isHandNear = false
     *
     * Acelerómetro: calcula magnitud √(x²+y²+z²)
     *               si supera 13 (gravedad normal ~9.8) → sacudón
     *               penaliza -25 estabilidad y vibra 80ms
     */
    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type == Sensor.TYPE_PROXIMITY) {
            val distance = event.values[0]
            val maxRange = proximitySensor!!.maximumRange
            isHandNear = distance < maxRange
        }

        if (event.sensor.type == Sensor.TYPE_ACCELEROMETER) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]

            // Magnitud total del movimiento (módulo del vector 3D)
            val force = Math.sqrt((x * x + y * y + z * z).toDouble()).toFloat()

            // Gravedad normal ~9.8, umbral de sacudón en 13
            if (force > 23f && !isGameOver) {
                stability -= 15f
                stability = stability.coerceIn(0f, 100f)

                // Vibración como retroalimentación táctil
                val vibrator = getSystemService(VIBRATOR_SERVICE) as Vibrator
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(
                        VibrationEffect.createOneShot(80, VibrationEffect.DEFAULT_AMPLITUDE)
                    )
                }
            }
        }
    }

    // Requerido por SensorEventListener, no se usa en este proyecto
    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    // ────────────────────────────────────────────────────
    // VISUAL Y AUDIO
    // ────────────────────────────────────────────────────

    /**
     * setEntityState: cambia imagen, animación, texto y voz
     * según el estado actual.
     * Nota: entity_critical y entity_unstable están intercambiados
     * intencionalmente para que cada imagen corresponda al estado correcto.
     */
    private fun setEntityState(state: String) {
        val fade = AnimationUtils.loadAnimation(this, R.anim.fade_in)
        entityImage.startAnimation(fade)

        when (state) {
            "calm" -> {
                entityImage.setImageResource(R.drawable.entity_calm)
                stateText.text = "CALMADA"
                stateText.setTextColor(0xFF44AAFF.toInt())
                entityImage.startAnimation(AnimationUtils.loadAnimation(this, R.anim.pulse_slow))
                playVoice(R.raw.voice_calm)
            }
            "unstable" -> {
                entityImage.setImageResource(R.drawable.entity_critical)
                stateText.text = "INESTABLE"
                stateText.setTextColor(0xFFFF8800.toInt())
                entityImage.startAnimation(AnimationUtils.loadAnimation(this, R.anim.pulse_fast))
                playVoice(R.raw.voice_unstable)
            }
            "critical" -> {
                entityImage.setImageResource(R.drawable.entity_unstable)
                stateText.text = "CRÍTICA"
                stateText.setTextColor(0xFFFF2222.toInt())
                entityImage.startAnimation(AnimationUtils.loadAnimation(this, R.anim.pulse_critical))
                playVoice(R.raw.voice_critical)
            }
        }
    }

    /**
     * updateStabilityBar: actualiza el ancho y color de la barra
     * proporcionalmente al valor actual (0-100).
     * Azul > 60 / Naranja > 30 / Rojo <= 30
     */
    private fun updateStabilityBar() {
        stabilityBar.post {
            val maxPx = stabilityBarBg.width
            val newWidth = ((stability / 100f) * maxPx).toInt()

            val params = stabilityBar.layoutParams
            params.width = newWidth
            stabilityBar.layoutParams = params

            stabilityValue.text = stability.toInt().toString()

            val color = when {
                stability > 60f -> 0xFF44AAFF.toInt()
                stability > 30f -> 0xFFFF8800.toInt()
                else            -> 0xFFFF2222.toInt()
            }
            stabilityBar.setBackgroundColor(color)
        }
    }

    /**
     * updateRecordText: muestra el récord guardado en formato MM:SS.
     */
    private fun updateRecordText() {
        val min = recordSeconds / 60
        val sec = recordSeconds % 60
        recordText.text = "RÉCORD: %02d:%02d".format(min, sec)
    }

    // ────────────────────────────────────────────────────
    // AUDIO
    // ────────────────────────────────────────────────────

    /**
     * startBgMusic: inicia la música de fondo en loop infinito al 40% de volumen.
     * Solo se crea una vez; si ya existe no la reinicia.
     */
    private fun startBgMusic() {
        if (mediaPlayerBg == null) {
            mediaPlayerBg = MediaPlayer.create(this, R.raw.bg_music)
            mediaPlayerBg?.isLooping = true
            mediaPlayerBg?.setVolume(0.4f, 0.4f)
            mediaPlayerBg?.start()
        }
    }

    /**
     * playVoice: reproduce una voz según el estado.
     * Detiene y libera la voz anterior antes de reproducir la nueva.
     */
    private fun playVoice(resId: Int) {
        mediaPlayerVoice?.stop()
        mediaPlayerVoice?.release()
        mediaPlayerVoice = MediaPlayer.create(this, resId)
        mediaPlayerVoice?.start()
    }

    /**
     * applyColorTint: limpia cualquier filtro de color sobre la imagen.
     * Se mantiene por compatibilidad con versiones anteriores del proyecto.
     */
    private fun applyColorTint(r: Float, g: Float, b: Float) {
        entityImage.clearColorFilter()
    }
}