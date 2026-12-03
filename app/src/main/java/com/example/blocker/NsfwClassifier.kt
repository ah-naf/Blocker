package com.example.blocker

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Writes R, G, B as channel / 255f for MODEL_INPUT x MODEL_INPUT pixels starting at [offset]. */
fun toModelInput(argb: IntArray, out: FloatArray, offset: Int) {
    var o = offset
    for (i in 0 until MODEL_INPUT * MODEL_INPUT) {
        val p = argb[i]
        out[o++] = ((p shr 16) and 0xFF) / 255f
        out[o++] = ((p shr 8) and 0xFF) / 255f
        out[o++] = (p and 0xFF) / 255f
    }
}

/** Not thread-safe: call only from the service's single worker thread. */
class NsfwClassifier(private val context: Context) : Closeable {
    private var interpreter: Interpreter? = null

    private fun interp(): Interpreter = interpreter ?: run {
        val fd = context.assets.openFd("nsfw.tflite")
        val model = fd.use { d ->
            FileInputStream(d.fileDescriptor).channel.use { ch ->
                ch.map(FileChannel.MapMode.READ_ONLY, d.startOffset, d.declaredLength)
            }
        }
        Interpreter(model, Interpreter.Options().setNumThreads(2)).also { interpreter = it }
    }

    fun classify(crops: List<Bitmap>): List<Scores> {
        val it = interp()
        val pixels = IntArray(MODEL_INPUT * MODEL_INPUT)
        val floats = FloatArray(MODEL_INPUT * MODEL_INPUT * 3)
        val input = ByteBuffer.allocateDirect(floats.size * 4).order(ByteOrder.nativeOrder())
        return crops.map { crop ->
            val scaled = Bitmap.createScaledBitmap(crop, MODEL_INPUT, MODEL_INPUT, true)
            try {
                scaled.getPixels(pixels, 0, MODEL_INPUT, 0, 0, MODEL_INPUT, MODEL_INPUT)
            } finally {
                if (scaled !== crop) scaled.recycle()
            }
            toModelInput(pixels, floats, 0)
            input.clear()
            input.asFloatBuffer().put(floats)
            val out = Array(1) { FloatArray(5) }
            it.run(input, out)
            Scores.from(out[0])
        }
    }

    override fun close() {
        interpreter?.close()
        interpreter = null
    }
}
