package com.example.buzzword

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.buzzword.ui.theme.BuzzwordTheme
import com.example.buzzword.vibration.AccelerometerSample
import com.example.buzzword.vibration.Decoder
import com.example.buzzword.vibration.Encoder
import com.example.buzzword.vibration.ReceivedMessage
import com.example.buzzword.vibration.SensorHub
import com.example.buzzword.vibration.Use
import com.example.buzzword.vibration.VibrationMotor
import java.io.File
import java.time.LocalTime
import kotlinx.coroutines.delay

// test screen: record the accelerometer, buzz a pattern, save a CSV. Also shows face down, flip and lift
class CaptureActivity : ComponentActivity() {
    private lateinit var sensorHub: SensorHub
    private val samples = ArrayList<AccelerometerSample>()
    private var recordingStartNanos = 0L
    private var patternStartNanos = -1L   // -1 = not played yet

    private lateinit var vibrationMotor: VibrationMotor
    private val testMessage = "HELLO"   // default test: seat 1 -> seat 2
    private val testPattern = Encoder().encode(testMessage, from = 1, to = 2)
    private var tries = 0     // messages received
    private var correct = 0   // messages received right
    private var bitLengthMillis by mutableStateOf(Decoder.BIT_LENGTH_MILLIS)
    private var isRecording by mutableStateOf(false)
    private var statusText by mutableStateOf("Phone on the table, then Start.")
    private var faceDown by mutableStateOf(false)
    private val events = mutableStateListOf<String>()   // newest first: "12:03:45 Flip"

    // how strong the buzz is felt and heard right now (smoothed), shown to see that both sensors work
    private var smoothFeel = 0f
    private var smoothHear = 0f
    private var feelText by mutableStateOf("-")
    private var hearText by mutableStateOf("-")

    // the microphone needs the user's OK (only its loudness is used, nothing is recorded)
    private val micPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sensorHub = SensorHub(this)
        vibrationMotor = VibrationMotor(this)
        sensorHub.onSample = { sample ->
            if (isRecording) samples.add(sample)
            smoothFeel += 0.02f * (sample.buzzStrength - smoothFeel)
            smoothHear += 0.02f * (sample.soundStrength - smoothHear)
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
        }
        sensorHub.onFlip = { addEvent("Flip") }
        sensorHub.onLift = { addEvent("Lift") }

        setContent {
            BuzzwordTheme {
                Surface(Modifier.fillMaxSize()) {
                    LaunchedEffect(Unit) {
                        while (true) {
                            faceDown = sensorHub.isFaceDown()
                            feelText = "%.3f".format(smoothFeel)
                            hearText = if (sensorHub.isHearing()) "%.4f".format(smoothHear) else "off (allow the microphone)"
                            delay(200)
                        }
                    }
                    Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Feel: $feelText     Hear: $hearText")
                        Text("Face down: ${if (faceDown) "YES" else "no"}")
                        Text("Events: " + events.take(5).joinToString("   ").ifEmpty { "flip or lift the phone" })
                        Text("Test message: \"$testMessage\" (about ${buzzSeconds()} s at $bitLengthMillis ms)")
                        Button(onClick = { if (isRecording) stopAndSave() else startRecording() }) {
                            Text(if (isRecording) "Stop and save" else "Start recording")
                        }
                        Button(onClick = { changeBitLength() }) {
                            Text("Bit length: $bitLengthMillis ms (tap to change)")
                        }
                        Button(onClick = { playTestPattern() }, enabled = isRecording) {
                            Text("Buzz \"$testMessage\" (this phone)")
                        }
                        Text(statusText)
                    }
                }
            }
        }
    }

    // the sensors run while the screen is open, so flip, lift and face down always show
    override fun onResume() {
        super.onResume()
        sensorHub.start()
    }

    private fun addEvent(name: String) {
        events.add(0, "${LocalTime.now().withNano(0)} $name")
    }

    // cycle bit length: 100 - 150 - 200 ms
    private fun changeBitLength() {
        bitLengthMillis = if (bitLengthMillis == 200L) 100L else bitLengthMillis + 50   // 100 -> 150 -> 200
    }

    // how long the test message buzzes, in seconds
    private fun buzzSeconds() = testPattern.length * bitLengthMillis / 1000

    private fun startRecording() {
        samples.clear()
        patternStartNanos = -1L
        recordingStartNanos = SystemClock.elapsedRealtimeNanos()
        isRecording = true
        statusText = "Recording... wait 2 s, then Buzz \"$testMessage\"."
    }

    // buzz the pattern: 1 = motor on for 70% of the bit, 0 = off
    private fun playTestPattern() {
        vibrationMotor.playBits(testPattern, bitLengthMillis)
        patternStartNanos = SystemClock.elapsedRealtimeNanos()
        statusText = "Buzzing \"$testMessage\"... wait ${buzzSeconds() + 1} s, then Stop and save."
    }

    // 1 if this phone's motor was on at that time
    private fun isMotorOn(timeNanos: Long): Int {
        if (patternStartNanos < 0 || timeNanos < patternStartNanos) return 0
        val millisSincePattern = (timeNanos - patternStartNanos) / 1_000_000
        val bitIndex = (millisSincePattern / bitLengthMillis).toInt()
        val millisInsideBit = millisSincePattern % bitLengthMillis
        val motorOn = bitIndex < testPattern.length &&
                testPattern[bitIndex] == '1' &&
                millisInsideBit < bitLengthMillis * 7 / 10
        return if (motorOn) 1 else 0
    }

    // save the csv
    private fun stopAndSave() {
        isRecording = false
        val fileName = "capture_${System.currentTimeMillis() / 1000}_${bitLengthMillis}ms.csv"
        val file = File(getExternalFilesDir(null), fileName)
        file.printWriter().use { writer ->
            writer.println("time_ms,x,y,z,buzz,motor,sound")
            for (sample in samples) {
                val millisSinceStart = (sample.timeNanos - recordingStartNanos) / 1e6
                writer.println("$millisSinceStart,${sample.x},${sample.y},${sample.z}," +
                        "${sample.buzzStrength},${isMotorOn(sample.timeNanos)},${sample.soundStrength}")
            }
        }
        val recordedSeconds = ((samples.lastOrNull()?.timeNanos ?: recordingStartNanos) - recordingStartNanos) / 1e9
        val samplesPerSecond = if (recordedSeconds > 0) (samples.size / recordedSeconds).toInt() else 0
        statusText = "Saved ${samples.size} samples ($samplesPerSecond per second)\n$fileName\n\n" +
                decodeRecording()
    }

    // What one way of listening made of the recording, and how many wrong bits it had to fix
    private fun describe(name: String, message: ReceivedMessage?) = "$name: " +
        if (message == null) "nothing found"
        else "\"${message.text}\", ${if (message.isIntact) "CRC OK" else "CRC FAILED -> resend"}, ${message.fixedErrors} bits fixed"

    // Decode the message (feeling and hearing together) and count how many arrived right.
    // Also read it with each sensor alone, to see what the other one adds
    private fun decodeRecording(): String {
        val feelOnly = Decoder(bitLengthMillis, Use.FEEL).decodeMessage(samples)
        val hearOnly = if (samples.any { it.soundStrength > 0f }) Decoder(bitLengthMillis, Use.HEAR).decodeMessage(samples) else null
        val message = Decoder(bitLengthMillis).decodeMessage(samples)
        val separate = describe("Felt only", feelOnly) + "\n" +
            (if (hearOnly == null && samples.none { it.soundStrength > 0f }) "Heard only: no sound recorded" else describe("Heard only", hearOnly))
        if (message == null) return "$separate\nNo message found."
        tries++
        if (message.isIntact && message.text == testMessage.uppercase()) correct++
        return "$separate\n" +
            describe("Both", message) + "\n" +
            "From seat ${message.from} to seat ${message.to}\nCorrect: $correct of $tries"
    }

    // stop recording when the app leaves the screen
    override fun onPause() {
        super.onPause()
        if (isRecording) stopAndSave()
        sensorHub.stop()
    }
}
