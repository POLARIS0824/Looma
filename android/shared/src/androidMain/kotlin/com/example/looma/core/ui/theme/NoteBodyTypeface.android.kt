package com.example.looma.core.ui.theme

import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import com.example.looma.shared.resources.Res
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Volatile
private var cachedNoteBodyTypeface: Typeface? = null

@Composable
fun rememberNoteBodyTypeface(): Typeface {
    val cached = cachedNoteBodyTypeface
    if (cached != null) return cached
    val context = LocalContext.current
    val appContext = context.applicationContext ?: context
    return produceState<Typeface>(initialValue = Typeface.SANS_SERIF, key1 = appContext) {
        val loaded = cachedNoteBodyTypeface ?: withContext(Dispatchers.IO) {
            runCatching {
                val fontsDir = File(appContext.cacheDir, "fonts").apply { mkdirs() }
                val target = File(fontsDir, "google_sans_flex.ttf")
                if (!target.exists() || target.length() == 0L) {
                    val bytes = Res.readBytes("font/google_sans_flex.ttf")
                    val temp = File(fontsDir, "google_sans_flex.ttf.tmp")
                    temp.writeBytes(bytes)
                    if (!temp.renameTo(target)) {
                        target.writeBytes(bytes)
                        temp.delete()
                    }
                }
                Typeface.createFromFile(target)
            }.getOrNull() ?: Typeface.SANS_SERIF
        }.also { cachedNoteBodyTypeface = it }
        value = loaded
    }.value
}
