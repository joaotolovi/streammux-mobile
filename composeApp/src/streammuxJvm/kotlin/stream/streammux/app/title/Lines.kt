package stream.streammux.app.title

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request

/** Reads server-sent events with [client]; [heard] is called where this was called from. */
internal suspend fun listenWith(client: OkHttpClient, url: String, headers: Map<String, String>, heard: (event: String, data: String) -> Boolean) = coroutineScope {
    val request = Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
    val call = client.newBuilder().callTimeout(0, TimeUnit.MILLISECONDS).readTimeout(60, TimeUnit.SECONDS).build().newCall(request)
    val lines = Channel<String>(Channel.UNLIMITED)
    launch(Dispatchers.IO) {
        try {
            call.execute().use { answer ->
                val source = answer.body?.source()
                if (answer.isSuccessful && source != null) while (true) lines.send(source.readUtf8Line() ?: break)
            }
        } catch (_: IOException) {
            // Closed by the page, or lost.
        } finally {
            lines.close()
        }
    }
    val reader = EventReader(heard)
    try {
        for (line in lines) if (!reader.line(line)) break
    } finally {
        call.cancel()
    }
}
