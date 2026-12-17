package com.example.buzzword.vibration

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

// one reading: time, raw x/y/z, filtered buzz (felt), and how loud the buzz sounded (heard, 0 = no microphone)
data class AccelerometerSample(
    val timeNanos: Long,
    val x: Float, val y: Float, val z: Float,
    val buzzStrength: Float,
    val soundStrength: Float = 0f
)

// reads the accelerometer and extracts the buzz
class SensorHub(private val context: Context) : SensorEventListener {
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val gyroscope: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val proximity: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    private val microphone = Microphone { level -> latestSound = level }

    var onFlip: (() -> Unit)? = null    // the phone turned over (more than 150 degrees in 1.5 s)
    var onLift: (() -> Unit)? = null    // picked up: a sudden move, or something that was near is now far
    var onKnock: (() -> Unit)? = null   // later
    var onSample: ((AccelerometerSample) -> Unit)? = null   // every new reading

    // high-pass filter state, one slot per axis
    private val cutoffHz = 15f   // changes slower than this are ignored
    private val timeConstant = 1f / (2f * Math.PI.toFloat() * cutoffHz)
    private val previousInputs = FloatArray(3)
    private val previousOutputs = FloatArray(3)

    private var previousTimeNanos = 0L
    @Volatile private var latestSound = 0f   // how loud the buzz sounded in the last 10 ms
    private var latestZ = 0f
    private var latestTimeNanos = 0L

    // face down: gravity out of the screen (z < -8) and the proximity sensor says "near", for 1 second
    private var isNear = false
    private var faceDownSinceNanos = 0L   // 0 = not face down right now

    // flip: the turns of the last 1.5 s (gyroscope rate x time, per axis), added up
    private class Turn(val timeNanos: Long, val x: Float, val y: Float, val z: Float)
    private val recentTurns = ArrayDeque<Turn>()
    private var turnX = 0f
    private var turnY = 0f
    private var turnZ = 0f
    private var previousGyroNanos = 0L

    // flip without a gyroscope (e.g. the J330F has none): which way gravity points, over the last 1.5 s
    private class Direction(val timeNanos: Long, val x: Float, val y: Float, val z: Float)
    private val recentDirections = ArrayDeque<Direction>()

    // so one flip or one lift is reported once, not 100 times
    private var lastFlipNanos = 0L
    private var lastLiftNanos = 0L

    // sample as fast as the phone allows
    fun start() {
        previousTimeNanos = 0L
        latestSound = 0f
        // hear the buzz too, if the user allowed the microphone
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) microphone.start()
        previousGyroNanos = 0L
        recentTurns.clear()
        recentDirections.clear()
        turnX = 0f; turnY = 0f; turnZ = 0f
        accelerometer?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_FASTEST) }
        gyroscope?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        proximity?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        microphone.stop()
    }

    // true while the microphone is listening
    fun isHearing() = microphone.isRunning

    // face down for at least 1 second (a phone without a proximity sensor only uses gravity)
    fun isFaceDown() = faceDownSinceNanos != 0L && latestTimeNanos - faceDownSinceNanos >= FACE_DOWN_NANOS

    private fun updateFaceDown() {
        val down = latestZ < -8f && (isNear || proximity == null)
        if (!down) faceDownSinceNanos = 0L
        else if (faceDownSinceNanos == 0L) faceDownSinceNanos = latestTimeNanos
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> onAccelerometer(event)
            Sensor.TYPE_GYROSCOPE -> onGyroscope(event)
            Sensor.TYPE_PROXIMITY -> onProximity(event)
        }
    }

    // flip: add up the turns of the last 1.5 s. More than 150 degrees = flip
    private fun onGyroscope(event: SensorEvent) {
        val now = event.timestamp
        if (previousGyroNanos != 0L) {
            val seconds = (now - previousGyroNanos) / 1e9f
            val turn = Turn(now, event.values[0] * seconds, event.values[1] * seconds, event.values[2] * seconds)   // radians
            recentTurns.addLast(turn)
            turnX += turn.x; turnY += turn.y; turnZ += turn.z
        }
        previousGyroNanos = now
        while (recentTurns.isNotEmpty() && now - recentTurns.first().timeNanos > FLIP_WINDOW_NANOS) {
            val old = recentTurns.removeFirst()
            turnX -= old.x; turnY -= old.y; turnZ -= old.z
        }
        val degrees = Math.toDegrees(sqrt(turnX * turnX + turnY * turnY + turnZ * turnZ).toDouble())
        if (degrees > FLIP_DEGREES && now - lastFlipNanos > EVENT_PAUSE_NANOS) {
            lastFlipNanos = now
            recentTurns.clear()
            turnX = 0f; turnY = 0f; turnZ = 0f
            onFlip?.invoke()
        }
    }

    // flip without a gyroscope: the phone is turned over when the way gravity points turns more than 150 degrees in 1.5 s
    private fun checkFlipByGravity(now: Long, x: Float, y: Float, z: Float) {
        val length = sqrt(x * x + y * y + z * z)
        if (length < 1f) return
        if (recentDirections.isEmpty() || now - recentDirections.last().timeNanos >= DIRECTION_EVERY_NANOS) {
            recentDirections.addLast(Direction(now, x / length, y / length, z / length))   // one every 40 ms is plenty
        }
        while (recentDirections.isNotEmpty() && now - recentDirections.first().timeNanos > FLIP_WINDOW_NANOS) {
            recentDirections.removeFirst()
        }
        val newest = recentDirections.lastOrNull() ?: return
        val biggestTurn = recentDirections.maxOf { old ->
            val dot = (old.x * newest.x + old.y * newest.y + old.z * newest.z).coerceIn(-1f, 1f)
            Math.toDegrees(acos(dot).toDouble())
        }
        if (biggestTurn > FLIP_DEGREES && now - lastFlipNanos > EVENT_PAUSE_NANOS) {
            lastFlipNanos = now
            recentDirections.clear()
            onFlip?.invoke()
        }
    }

    // proximity: near = closer than its maximum range. Near -> far = lifted
    private fun onProximity(event: SensorEvent) {
        val wasNear = isNear
        isNear = event.values[0] < event.sensor.maximumRange
        updateFaceDown()
        if (wasNear && !isNear) lift(event.timestamp)
    }

    private fun lift(nowNanos: Long) {
        if (nowNanos - lastLiftNanos <= EVENT_PAUSE_NANOS) return
        lastLiftNanos = nowNanos
        onLift?.invoke()
    }

    private fun onAccelerometer(event: SensorEvent) {
        val (x, y, z) = event.values
        val isFirstSample = previousTimeNanos == 0L
        val secondsSinceLastSample = (event.timestamp - previousTimeNanos) / 1e9f
        previousTimeNanos = event.timestamp
        latestZ = z
        latestTimeNanos = event.timestamp
        updateFaceDown()
        if (gyroscope == null) checkFlipByGravity(event.timestamp, x, y, z)

        // sudden move: the total pull is far from plain gravity (9.8)
        if (abs(sqrt(x * x + y * y + z * z) - GRAVITY) > SUDDEN_MOVE) lift(event.timestamp)

        if (isFirstSample) {
            // first sample: just store it
            previousInputs[0] = x; previousInputs[1] = y; previousInputs[2] = z
            previousOutputs.fill(0f)
            return
        }

        // remove gravity; buzz = length of the vector
        val filteredX = highPass(0, x, secondsSinceLastSample)
        val filteredY = highPass(1, y, secondsSinceLastSample)
        val filteredZ = highPass(2, z, secondsSinceLastSample)
        val buzzStrength = sqrt(filteredX * filteredX + filteredY * filteredY + filteredZ * filteredZ)

        onSample?.invoke(AccelerometerSample(event.timestamp, x, y, z, buzzStrength, latestSound))
    }

    // keep fast changes only (gravity -> ~0)
    private fun highPass(axis: Int, input: Float, secondsSinceLastSample: Float): Float {
        val alpha = timeConstant / (timeConstant + secondsSinceLastSample)
        val output = alpha * (previousOutputs[axis] + input - previousInputs[axis])
        previousInputs[axis] = input
        previousOutputs[axis] = output
        return output
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    private companion object {
        const val GRAVITY = 9.81f
        const val SUDDEN_MOVE = 4f                    // m/s2 away from gravity
        const val FLIP_DEGREES = 150.0
        const val FLIP_WINDOW_NANOS = 1_500_000_000L  // 1.5 s
        const val FACE_DOWN_NANOS = 1_000_000_000L    // 1 s
        const val DIRECTION_EVERY_NANOS = 40_000_000L   // 40 ms
        const val EVENT_PAUSE_NANOS = 1_000_000_000L  // after a flip or lift, wait 1 s before the next one
    }
}
