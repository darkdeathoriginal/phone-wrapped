package app.phonewrapped

import android.content.ContentValues
import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.view.Surface
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * Renders the Wrapped to an MP4 in Movies/Phone Wrapped.
 *
 * Each frame is drawn by the GPU into a texture, then copied to the encoder's surface with its exact timestamp,
 * so the video is smooth however long a frame takes to draw.
 */
class Exporter(private val ctx: Context, private val renderer: Renderer, private val name: String) {
    @Volatile var cancelled = false

    /** Call on a background thread. Throws [CancellationException] if cancelled. */
    fun run(progress: (Float) -> Unit): Uri {
        val cr = ctx.contentResolver
        val uri = cr.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4"); put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/Phone Wrapped"); put(MediaStore.Video.Media.IS_PENDING, 1)
        }) ?: error("The phone would not create a video file")
        try {
            cr.openFileDescriptor(uri, "rw")!!.use { fd ->
                val muxer = MediaMuxer(fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                try { encode(muxer, progress) } finally { muxer.release() }
            }
            cr.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Throwable) { cr.delete(uri, null, null); throw e }
    }

    private fun encode(muxer: MediaMuxer, progress: (Float) -> Unit) {
        val fps = 60; val w = W.toInt(); val h = H.toInt()
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var input: Surface? = null; var egl: Egl? = null
        try {
            codec.configure(MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            input = codec.createInputSurface(); egl = Egl(input, w, h); codec.start()
            val info = MediaCodec.BufferInfo(); var track = -1; var started = false
            fun drain(toEnd: Boolean) {
                var idle = 0
                while (true) {
                    val i = codec.dequeueOutputBuffer(info, if (toEnd) 10_000 else 0)
                    when {
                        i == MediaCodec.INFO_TRY_AGAIN_LATER -> { if (!toEnd) return; if (++idle > 1000) error("The video encoder stopped responding") }
                        i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = muxer.addTrack(codec.outputFormat); muxer.start(); started = true }
                        i >= 0 -> {
                            idle = 0
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0) muxer.writeSampleData(track, codec.getOutputBuffer(i)!!, info)
                            codec.releaseOutputBuffer(i, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }
            val frames = (renderer.duration * fps).toInt()
            for (n in 0 until frames) {
                if (cancelled) throw CancellationException()
                egl.frame(n * 1_000_000_000L / fps) { renderer.draw(it, n / fps.toFloat()) }
                drain(false)
                if (n % 10 == 0) progress(n / frames.toFloat())
            }
            codec.signalEndOfInputStream(); drain(true); progress(1f)
            if (started) muxer.stop()
        } finally {
            egl?.release(); input?.release()
            try { codec.stop() } catch (_: IllegalStateException) { }
            codec.release()
        }
    }

    private class Egl(out: Surface, private val w: Int, private val h: Int) {
        private val display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY).also { EGL14.eglInitialize(it, IntArray(1), 0, IntArray(1), 0) }
        private val config = arrayOfNulls<EGLConfig>(1).also {
            val attrs = intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGLExt.EGL_RECORDABLE_ANDROID, 1, EGL14.EGL_NONE)
            EGL14.eglChooseConfig(display, attrs, 0, it, 0, 1, IntArray(1), 0)
        }[0] ?: error("No graphics mode for video")
        private val context = EGL14.eglCreateContext(display, config, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0)
        private val window = EGL14.eglCreateWindowSurface(display, config, out, intArrayOf(EGL14.EGL_NONE), 0)
        private val ready = Semaphore(0)
        private val thread = HandlerThread("frames").apply { start() }
        private val texture: SurfaceTexture
        private val canvasSurface: Surface
        private val matrix = FloatArray(16)
        private val program: Int
        private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

        init {
            check(EGL14.eglMakeCurrent(display, window, window, context)) { "Could not start graphics for the video" }
            val id = IntArray(1); GLES20.glGenTextures(1, id, 0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id[0])
            for (f in intArrayOf(GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_TEXTURE_MAG_FILTER)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, f, GLES20.GL_LINEAR)
            texture = SurfaceTexture(id[0]).apply { setDefaultBufferSize(w, h); setOnFrameAvailableListener({ ready.release() }, Handler(thread.looper)) }
            canvasSurface = Surface(texture)
            fun shader(type: Int, src: String) = GLES20.glCreateShader(type).also { s ->
                GLES20.glShaderSource(s, src); GLES20.glCompileShader(s)
                val ok = IntArray(1); GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] != 0) { GLES20.glGetShaderInfoLog(s) }
            }
            program = GLES20.glCreateProgram().also {
                GLES20.glAttachShader(it, shader(GLES20.GL_VERTEX_SHADER, "attribute vec2 p;uniform mat4 m;varying vec2 v;void main(){gl_Position=vec4(p,0.,1.);v=(m*vec4(p*.5+.5,0.,1.)).xy;}"))
                GLES20.glAttachShader(it, shader(GLES20.GL_FRAGMENT_SHADER, "#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying vec2 v;uniform samplerExternalOES s;void main(){gl_FragColor=vec4(texture2D(s,v).rgb,1.);}"))
                GLES20.glLinkProgram(it); GLES20.glUseProgram(it)
            }
        }

        fun frame(nanos: Long, draw: (android.graphics.Canvas) -> Unit) {
            val c = canvasSurface.lockHardwareCanvas()
            try { draw(c) } finally { canvasSurface.unlockCanvasAndPost(c) }
            check(ready.tryAcquire(5, TimeUnit.SECONDS)) { "A video frame did not finish drawing" }
            texture.updateTexImage(); texture.getTransformMatrix(matrix)
            GLES20.glViewport(0, 0, w, h)
            GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(program, "m"), 1, false, matrix, 0)
            val a = GLES20.glGetAttribLocation(program, "p"); GLES20.glEnableVertexAttribArray(a); GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 0, quad)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            EGLExt.eglPresentationTimeANDROID(display, window, nanos)
            check(EGL14.eglSwapBuffers(display, window)) { "The video encoder rejected a frame" }
        }

        fun release() {
            canvasSurface.release(); texture.release(); thread.quitSafely()
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            EGL14.eglDestroySurface(display, window); EGL14.eglDestroyContext(display, context); EGL14.eglReleaseThread()
        }
    }
}
