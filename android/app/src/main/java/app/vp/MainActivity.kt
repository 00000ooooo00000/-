package app.vp

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.*
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var player: ExoPlayer
    private lateinit var input: EditText
    private lateinit var status: TextView
    private var updated = false

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true }
        input = EditText(this).apply { hint = "영상 링크"; setSingleLine() }
        status = TextView(this)
        player = ExoPlayer.Builder(this).build()
        box.addView(input)
        fun button(t: String, f: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { f() } })
        button("▶ 바로 재생") { task(::play) }
        button("⬇ 최고화질 다운로드") { task(::download) }
        button("직접 주소 복사") { task(::copy) }
        button("추출 엔진 업데이트") { task(needLink = false) {
            YoutubeDL.getInstance().updateYoutubeDL(this, YoutubeDL.UpdateChannel.STABLE); say("업데이트 완료") } }
        box.addView(status)
        box.addView(PlayerView(this).also { it.player = player }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(box)
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { input.setText(Regex("https?://\\S+").find(it)?.value ?: it) }
    }

    private fun say(t: String) = runOnUiThread { status.text = t }

    private fun task(f: (String) -> Unit) = task(true, f)
    private fun task(needLink: Boolean, f: (String) -> Unit) {
        val link = input.text.toString().trim()
        if (needLink && !link.startsWith("http")) { say("링크를 확인해주세요"); return }
        say("처리 중... (처음에는 오래 걸립니다)")
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                if (!updated) {
                    updated = true
                    try { YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE) }
                    catch (e: Exception) { }
                }
                f(link)
            } catch (e: Exception) { say("실패: ${e.message?.takeLast(300)}") }
        }
    }

    private fun isTweet(link: String) = "twitter.com/" in link || "x.com/" in link

    private fun <T> withFallback(link: String, block: (String?) -> T): T =
        try { block(null) } catch (e: Exception) {
            if (!isTweet(link)) throw e
            block("twitter:api=syndication")
        }

    private fun request(link: String, api: String?) = YoutubeDLRequest(link).apply {
        addOption("--no-playlist")
        if (isTweet(link)) addOption("--playlist-items", "1")
        if (api != null) addOption("--extractor-args", api)
    }

    private fun directUrls(link: String, sort: String) = withFallback(link) { api ->
        val r = request(link, api)
        r.addOption("-g"); r.addOption("-S", sort)
        r.addOption("-f", if (isTweet(link)) "b[protocol=https]/bv*+ba/b" else "bv*+ba/b")
        YoutubeDL.getInstance().execute(r).out.lines().filter { it.startsWith("http") }
    }

    private fun copy(link: String) {
        val text = directUrls(link, "res").joinToString("\n")
        runOnUiThread {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("url", text))
            status.text = "직접 주소를 복사했습니다"
        }
    }

    private fun play(link: String) {
        val urls = directUrls(link, "res:1080,vcodec:h264,acodec:aac")
        runOnUiThread {
            val factory = DefaultMediaSourceFactory(this)
            val s = urls.map { factory.createMediaSource(MediaItem.fromUri(it)) }
            player.setMediaSource(if (s.size > 1) MergingMediaSource(s[0], s[1]) else s[0])
            player.prepare(); player.play(); status.text = "재생 중"
        }
    }

    private fun download(link: String) {
        val dir = File(cacheDir, "dl").apply { deleteRecursively(); mkdirs() }
        withFallback(link) { api ->
            val r = request(link, api)
            r.addOption("-f", if (isTweet(link)) "b[protocol=https]/bv*+ba/b" else "bv*+ba/b")
            r.addOption("--merge-output-format", "mkv")
            r.addOption("-o", "${dir.absolutePath}/%(title).50B [%(id)s].%(ext)s")
            YoutubeDL.getInstance().execute(r, null) { p, _, _ -> say("받는 중 ${p.toInt().coerceAtLeast(0)}%") }
        }
        dir.listFiles()?.forEach { file ->
            val v = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
            contentResolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            file.delete()
        }
        say("다운로드 폴더에 저장했습니다")
    }

    override fun onStop() { super.onStop(); player.pause() }
    override fun onDestroy() { super.onDestroy(); player.release() }
}
