package com.astryxtv.composelauncher.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.astryxtv.composelauncher.model.WeatherScene
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

data class HourlyItem(
    val hour: String,
    val tempC: Int,
    val precipProb: Int,
    val icon: String,
)

data class DailyItem(
    val day: String,
    val condition: String,
    val icon: String,
    val lowC: Int,
    val highC: Int,
    val precipProb: Int,
)

data class WeatherData(
    val tempC: Int,
    val feelsLikeC: Int,
    val highC: Int,
    val lowC: Int,
    val humidity: Int,
    val windKmh: Int,
    val precipProb: Int,
    val condition: String,
    val icon: String,
    val scene: WeatherScene,
    val sunrise: String,
    val sunset: String,
    val updatedHm: String,
    val hourly: List<HourlyItem>,
    val daily: List<DailyItem>,
)

object WeatherRepository {
    const val MAX_WALLPAPER_BYTES = 16 * 1024 * 1024
    private const val MAX_WEATHER_JSON_BYTES = 2 * 1024 * 1024
    private const val MAX_IMAGE_DIM = 8192

    fun isConfinedRegularFile(path: String, cacheDir: String): Boolean {
        val p = path.trim()
        val c = cacheDir.trim()
        if (p.isEmpty() || c.isEmpty()) return false
        return try {
            val canonCache = File(c).canonicalFile.path + File.separator
            val target = File(p).canonicalFile
            target.path.startsWith(canonCache) && target.isFile && target.length() <= MAX_WALLPAPER_BYTES
        } catch (_: Throwable) {
            false
        }
    }

    fun validateImageHeader(bytes: ByteArray): Result<Pair<Int, Int>> {
        if (bytes.isEmpty() || bytes.size > MAX_WALLPAPER_BYTES) {
            return Result.failure(IllegalArgumentException("Image payload size out of bounds"))
        }
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        val w = opts.outWidth
        val h = opts.outHeight
        if (w <= 0 || h <= 0) {
            return Result.failure(IllegalArgumentException("Unsupported or corrupted image header"))
        }
        if (w > MAX_IMAGE_DIM || h > MAX_IMAGE_DIM || w.toLong() * h.toLong() > 33_554_432L) {
            return Result.failure(IllegalArgumentException("Image dimensions ${w}x${h} exceed safety limits"))
        }
        return Result.success(w to h)
    }

    fun decodeCode(code: Int): Pair<String, String> = when (code) {
        0 -> "Clear Sky" to "☀"
        1 -> "Mainly Clear" to "🌤"
        2 -> "Partly Cloudy" to "⛅"
        3 -> "Overcast" to "☁"
        in 4..48 -> "Foggy" to "🌫"
        in 49..57 -> "Light Drizzle" to "🌦"
        in 58..67 -> "Rain" to "🌧"
        in 68..77 -> "Snow" to "❄"
        in 78..82 -> "Rain Showers" to "🌧"
        else -> "Thunderstorm" to "⛈"
    }

    fun scenePhotoUrl(scene: WeatherScene): String = when (scene) {
        WeatherScene.ClearDay, WeatherScene.Auto ->
            "https://images.unsplash.com/photo-1513002749550-c59d786b8e6c?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Golden ->
            "https://images.unsplash.com/photo-1495616811223-4d98c6e9c869?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.ClearNight ->
            "https://images.unsplash.com/photo-1519681393784-d120267933ba?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Cloudy ->
            "https://images.unsplash.com/photo-1534088568595-a066f410bcda?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Fog ->
            "https://images.unsplash.com/photo-1487621167305-5d248087c724?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Rain ->
            "https://images.unsplash.com/photo-1515694346937-94d85e41e6f0?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Storm ->
            "https://images.unsplash.com/photo-1605727216801-e27ce1d0cc28?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.Snow ->
            "https://images.unsplash.com/photo-1491002052546-bf38f186af56?auto=format&fit=crop&w=2560&q=90"
        WeatherScene.LiveUkSat ->
            "https://view.eumetsat.int/geoserver/wms?service=WMS&version=1.3.0&request=GetMap&layers=mtg_fd:rgb_geocolour&bbox=35,-16,61,30&width=2560&height=1440&crs=EPSG:4326&format=image/png"
        WeatherScene.LiveEarth ->
            "https://cdn.star.nesdis.noaa.gov/GOES19/ABI/FD/GEOCOLOR/1808x1808.jpg"
        else -> ""
    }

    private fun fetchBoundedUrl(urlStr: String, maxBytes: Int): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            val parsed = URL(urlStr)
            if (!parsed.protocol.equals("https", ignoreCase = true)) return null
            conn = (parsed.openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 10000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Manticore-Compose-Launcher/1.3.0")
            }
            if (!conn.url.protocol.equals("https", ignoreCase = true)) return null
            if (conn.responseCode !in 200..299) return null
            val cl = conn.contentLength
            if (cl > maxBytes) return null
            val out = ByteArrayOutputStream(if (cl > 0) cl else 16_384)
            conn.inputStream.use { inp ->
                val buf = ByteArray(16_384)
                var total = 0
                while (true) {
                    val n = inp.read(buf)
                    if (n <= 0) break
                    total += n
                    if (total > maxBytes) return null
                    out.write(buf, 0, n)
                }
            }
            out.toByteArray()
        } catch (_: Throwable) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    fun geocodeCity(query: String): Triple<String, Double, Double>? {
        val q = query.trim().filter { !it.isISOControl() }.take(120).trim()
        if (q.isEmpty()) return null
        val encoded = URLEncoder.encode(q, "UTF-8")
        val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
        val raw = fetchBoundedUrl(url, MAX_WEATHER_JSON_BYTES) ?: return null
        return try {
            val root = JSONObject(String(raw, Charsets.UTF_8))
            val arr = root.optJSONArray("results") ?: return null
            if (arr.length() == 0) return null
            val item = arr.getJSONObject(0)
            val name = item.optString("name", q)
            val cc = item.optString("country_code", "")
            val label = if (cc.isNotEmpty()) "$name · $cc" else name
            Triple(label, item.getDouble("latitude"), item.getDouble("longitude"))
        } catch (_: Throwable) {
            null
        }
    }

    private fun hmFromIso(s: String): String {
        val idx = s.indexOf('T')
        return if (idx >= 0 && idx + 6 <= s.length) s.substring(idx + 1, idx + 6) else s.take(5)
    }

    private fun toMins(hm: String): Int {
        val parts = hm.split(':')
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return h * 60 + m
    }

    fun fetchWeatherFor(lat: Double, lon: Double): WeatherData? {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            return null
        }
        val url = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,wind_speed_10m,weather_code,is_day" +
                "&hourly=temperature_2m,precipitation_probability,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max,sunrise,sunset" +
                "&timezone=auto&forecast_days=5",
            lat,
            lon,
        )
        val raw = fetchBoundedUrl(url, MAX_WEATHER_JSON_BYTES) ?: return null
        return try {
            val root = JSONObject(String(raw, Charsets.UTF_8))
            val cur = root.optJSONObject("current") ?: return null
            if (!cur.has("temperature_2m")) return null
            val tempC = cur.getDouble("temperature_2m").roundToInt()
            val feelsLikeC = cur.optDouble("apparent_temperature", tempC.toDouble()).roundToInt()
            val humidity = cur.optDouble("relative_humidity_2m", 0.0).roundToInt()
            val windKmh = cur.optDouble("wind_speed_10m", 0.0).roundToInt()
            val wcode = cur.optInt("weather_code", 0)
            val isDay = cur.optInt("is_day", 1) == 1
            val (condition, icon) = decodeCode(wcode)

            val dailyObj = root.optJSONObject("daily")
            val highC = dailyObj?.optJSONArray("temperature_2m_max")?.optDouble(0, tempC.toDouble())?.roundToInt() ?: tempC
            val lowC = dailyObj?.optJSONArray("temperature_2m_min")?.optDouble(0, tempC.toDouble())?.roundToInt() ?: tempC
            val precipProb = dailyObj?.optJSONArray("precipitation_probability_max")?.optDouble(0, 0.0)?.roundToInt() ?: 0
            val sunrise = dailyObj?.optJSONArray("sunrise")?.optString(0)?.let(::hmFromIso) ?: "07:30"
            val sunset = dailyObj?.optJSONArray("sunset")?.optString(0)?.let(::hmFromIso) ?: "16:05"

            val curTimeIso = cur.optString("time", "")
            val updatedHm = if (curTimeIso.contains('T')) {
                hmFromIso(curTimeIso)
            } else {
                LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm", Locale.US))
            }
            val nowM = toMins(updatedHm)
            fun cyclicMinDiff(a: Int, b: Int): Int {
                val d = abs(a - b) % 1440
                return minOf(d, 1440 - d)
            }
            val isGolden = cyclicMinDiff(nowM, toMins(sunrise)) <= 45 || cyclicMinDiff(nowM, toMins(sunset)) <= 45

            val scene = when (wcode) {
                in 83..99 -> WeatherScene.Storm
                in 49..67, in 78..82 -> WeatherScene.Rain
                in 68..77 -> WeatherScene.Snow
                in 4..48 -> WeatherScene.Fog
                3 -> if (!isDay) WeatherScene.ClearNight else WeatherScene.Cloudy
                else -> when {
                    isGolden -> WeatherScene.Golden
                    isDay -> WeatherScene.ClearDay
                    else -> WeatherScene.ClearNight
                }
            }

            val hourly = ArrayList<HourlyItem>()
            val hb = root.optJSONObject("hourly")
            if (hb != null) {
                val times = hb.optJSONArray("time")
                val temps = hb.optJSONArray("temperature_2m")
                val probs = hb.optJSONArray("precipitation_probability")
                val codes = hb.optJSONArray("weather_code")
                val len = times?.length() ?: 0
                val curTimeStr = cur.optString("time", "")
                val prefix = if (curTimeStr.length >= 13) curTimeStr.substring(0, 13) else ""
                var start = 0
                if (prefix.isNotEmpty() && times != null) {
                    for (i in 0 until len) {
                        if (times.optString(i, "").startsWith(prefix)) {
                            start = i
                            break
                        }
                    }
                }
                for (i in start until minOf(start + 8, len)) {
                    val (_, ic) = decodeCode(codes?.optInt(i, 0) ?: 0)
                    hourly.add(
                        HourlyItem(
                            hour = if (i == start) "Now" else hmFromIso(times!!.optString(i, "")),
                            tempC = (temps?.optDouble(i, tempC.toDouble()) ?: tempC.toDouble()).roundToInt(),
                            precipProb = (probs?.optDouble(i, 0.0) ?: 0.0).roundToInt(),
                            icon = ic,
                        ),
                    )
                }
            }

            val dailyItems = ArrayList<DailyItem>()
            if (dailyObj != null) {
                val times = dailyObj.optJSONArray("time")
                val highs = dailyObj.optJSONArray("temperature_2m_max")
                val lows = dailyObj.optJSONArray("temperature_2m_min")
                val probs = dailyObj.optJSONArray("precipitation_probability_max")
                val codes = dailyObj.optJSONArray("weather_code")
                val len = minOf(5, times?.length() ?: 0)
                val fmt = DateTimeFormatter.ofPattern("EEE dd MMM", Locale.US)
                for (i in 0 until len) {
                    val (cond, ic) = decodeCode(codes?.optInt(i, 0) ?: 0)
                    val rawDate = times!!.optString(i, "")
                    val day = when (i) {
                        0 -> "Today"
                        1 -> "Tomorrow"
                        else -> try {
                            LocalDate.parse(rawDate).format(fmt)
                        } catch (_: Throwable) {
                            rawDate
                        }
                    }
                    dailyItems.add(
                        DailyItem(
                            day = day,
                            condition = cond,
                            icon = ic,
                            lowC = (lows?.optDouble(i, lowC.toDouble()) ?: lowC.toDouble()).roundToInt(),
                            highC = (highs?.optDouble(i, highC.toDouble()) ?: highC.toDouble()).roundToInt(),
                            precipProb = (probs?.optDouble(i, 0.0) ?: 0.0).roundToInt(),
                        ),
                    )
                }
            }

            WeatherData(
                tempC = tempC,
                feelsLikeC = feelsLikeC,
                highC = highC,
                lowC = lowC,
                humidity = humidity,
                windKmh = windKmh,
                precipProb = precipProb,
                condition = condition,
                icon = icon,
                scene = scene,
                sunrise = sunrise,
                sunset = sunset,
                updatedHm = updatedHm,
                hourly = hourly,
                daily = dailyItems,
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun fetchWallpaperImage(
        scene: WeatherScene,
        blurLevel: Int,
        customPath: String,
        cacheDir: String,
        lightweight: Boolean,
    ): ImageBitmap? {
        if (scene.isProceduralShader()) return null
        val isLiveSat = scene == WeatherScene.LiveUkSat || scene == WeatherScene.LiveEarth
        val cacheFile = File(cacheDir, "wp_${scene.name}.bin")

        val loadedFromCache: Boolean
        val bytes: ByteArray = when {
            scene == WeatherScene.CustomLocal -> {
                if (!isConfinedRegularFile(customPath, cacheDir)) return null
                loadedFromCache = false
                runCatching { File(customPath).readBytes() }.getOrNull() ?: return null
            }
            !isLiveSat && cacheFile.isFile && cacheFile.length() in 1..MAX_WALLPAPER_BYTES -> {
                loadedFromCache = true
                runCatching { cacheFile.readBytes() }.getOrNull() ?: run {
                    cacheFile.delete()
                    return null
                }
            }
            else -> {
                loadedFromCache = false
                val url = scenePhotoUrl(scene)
                if (url.isEmpty()) return null
                val downloaded = fetchBoundedUrl(url, MAX_WALLPAPER_BYTES) ?: return null
                if (!isLiveSat) {
                    try {
                        val dir = File(cacheDir).apply { mkdirs() }
                        val tmp = File(dir, "wp_${scene.name}.tmp")
                        tmp.writeBytes(downloaded)
                        if (!tmp.renameTo(cacheFile)) {
                            cacheFile.delete()
                            if (!tmp.renameTo(cacheFile)) tmp.delete()
                        }
                    } catch (_: Throwable) {
                    }
                }
                downloaded
            }
        }

        val dims = validateImageHeader(bytes).getOrElse {
            if (loadedFromCache) cacheFile.delete()
            return null
        }

        val maxW = if (lightweight) 1280 else 1920
        val maxH = if (lightweight) 720 else 1080
        val blurClamped = blurLevel.coerceIn(0, 5)
        val decodeMaxW = if (blurClamped > 0) (maxW / 2).coerceAtLeast(320) else maxW
        val decodeMaxH = if (blurClamped > 0) (maxH / 2).coerceAtLeast(180) else maxH
        var inSample = 1
        while (dims.first / (inSample * 2) >= decodeMaxW && dims.second / (inSample * 2) >= decodeMaxH) {
            inSample *= 2
        }
        val decOpts = BitmapFactory.Options().apply {
            inSampleSize = inSample
            // Opaque wallpapers need no alpha: RGB_565 halves RAM and GPU texture bandwidth
            inPreferredConfig = Bitmap.Config.RGB_565
            inMutable = true
        }
        var bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decOpts) ?: run {
            if (loadedFromCache) cacheFile.delete()
            return null
        }
        if (bmp.width > maxW || bmp.height > maxH) {
            val scale = minOf(maxW.toFloat() / bmp.width, maxH.toFloat() / bmp.height)
            val tw = (bmp.width * scale).roundToInt().coerceAtLeast(1)
            val th = (bmp.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bmp, tw, th, true)
            if (scaled !== bmp) bmp.recycle()
            bmp = scaled
        }

        if (blurClamped > 0) {
            val bw = (bmp.width / 4).coerceAtLeast(1)
            val bh = (bmp.height / 4).coerceAtLeast(1)
            val small = Bitmap.createScaledBitmap(bmp, bw, bh, true)
            if (small !== bmp) bmp.recycle()
            bmp = fastBoxBlur(small, (blurClamped * 2).coerceAtLeast(1))
            val outW = (bw * 2).coerceAtLeast(1)
            val outH = (bh * 2).coerceAtLeast(1)
            val up = Bitmap.createScaledBitmap(bmp, outW, outH, true)
            if (up !== bmp) bmp.recycle()
            bmp = up
        }

        if (scene != WeatherScene.LiveEarth) {
            if (!bmp.isMutable) {
                val targetCfg = if (bmp.config == Bitmap.Config.RGB_565) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                val mutableCopy = bmp.copy(targetCfg, true)
                bmp.recycle()
                bmp = mutableCopy ?: return null
            }
            val w = bmp.width.toFloat()
            val h = bmp.height.toFloat()
            val canvas = Canvas(bmp)
            val paint = Paint(Paint.DITHER_FLAG)
            if (scene == WeatherScene.LiveUkSat) {
                // Darken top 0.88x -> bottom 0.68x using zero-alloc Skia multiply gradient
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    AndroidColor.rgb(224, 224, 224),
                    AndroidColor.rgb(173, 173, 173),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
            } else {
                // Darken top 0.64x -> bottom 0.36x + subtle cool midnight blue atmosphere
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.MULTIPLY)
                paint.shader = LinearGradient(
                    0f, 0f, 0f, h,
                    AndroidColor.rgb(163, 163, 163),
                    AndroidColor.rgb(92, 92, 92),
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRect(0f, 0f, w, h, paint)
                paint.xfermode = null
                paint.shader = null
                paint.color = AndroidColor.argb(18, 18, 28, 64)
                canvas.drawRect(0f, 0f, w, h, paint)
            }
        }
        // Promote finalized immutable wallpaper to GPU-only HARDWARE bitmap (drops duplicate CPU copy)
        val hw = try {
            bmp.copy(Bitmap.Config.HARDWARE, false)
        } catch (_: Throwable) {
            null
        }
        if (hw != null) {
            bmp.recycle()
            bmp = hw
        }
        return bmp.asImageBitmap()
    }

    private fun fastBoxBlur(src: Bitmap, radius: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pix = IntArray(w * h)
        src.getPixels(pix, 0, w, 0, 0, w, h)
        src.recycle()
        val tmp = IntArray(w * h)
        val r = radius.coerceIn(1, 12)
        val div = r * 2 + 1

        repeat(2) {
            for (y in 0 until h) {
                var rs = 0
                var gs = 0
                var bs = 0
                val row = y * w
                for (i in -r..r) {
                    val c = pix[row + i.coerceIn(0, w - 1)]
                    rs += (c ushr 16) and 0xFF
                    gs += (c ushr 8) and 0xFF
                    bs += c and 0xFF
                }
                for (x in 0 until w) {
                    tmp[row + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val add = pix[row + (x + r + 1).coerceIn(0, w - 1)]
                    val rem = pix[row + (x - r).coerceIn(0, w - 1)]
                    rs += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gs += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bs += (add and 0xFF) - (rem and 0xFF)
                }
            }
            for (x in 0 until w) {
                var rs = 0
                var gs = 0
                var bs = 0
                for (i in -r..r) {
                    val c = tmp[i.coerceIn(0, h - 1) * w + x]
                    rs += (c ushr 16) and 0xFF
                    gs += (c ushr 8) and 0xFF
                    bs += c and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = (0xFF shl 24) or ((rs / div) shl 16) or ((gs / div) shl 8) or (bs / div)
                    val add = tmp[(y + r + 1).coerceIn(0, h - 1) * w + x]
                    val rem = tmp[(y - r).coerceIn(0, h - 1) * w + x]
                    rs += ((add ushr 16) and 0xFF) - ((rem ushr 16) and 0xFF)
                    gs += ((add ushr 8) and 0xFF) - ((rem ushr 8) and 0xFF)
                    bs += (add and 0xFF) - (rem and 0xFF)
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
        out.setPixels(pix, 0, w, 0, 0, w, h)
        return out
    }
}
