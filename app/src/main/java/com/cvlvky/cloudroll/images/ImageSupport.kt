package com.cvlvky.cloudroll.images

import android.graphics.Bitmap
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.asImage
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.decode.ImageSource
import coil3.fetch.SourceFetchResult
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.Options
import coil3.size.pxOrElse
import coil3.svg.SvgDecoder
import com.awxkee.jxlcoder.JxlCoder
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex

/**
 * The one image loader of the app. Android decodes JPEG, PNG, WebP, GIF, BMP, ICO, HEIC/HEIF,
 * AVIF (Android 12+) and camera RAW files itself; on top of that this adds animation (GIF, WebP,
 * HEIF), SVG drawings and JPEG XL. Decoded pictures are kept in a memory cache sized to the phone.
 */
object ImageSupport {
    fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(AnimatedImageDecoder.Factory())
                add(SvgDecoder.Factory())
                add(JxlDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.25)
                    .build()
            }
            .build()
}

/** JPEG XL, through libjxl (jxl-coder). Decodes straight to the size it is shown at. */
class JxlDecoder(private val source: ImageSource, private val options: Options) : Decoder {
    override suspend fun decode(): DecodeResult {
        val bytes = source.use { it.source().readByteArray() }
        val w = options.size.width.pxOrElse { 0 }
        val h = options.size.height.pxOrElse { 0 }
        val sampled = w in 1..8192 && h in 1..8192
        val bitmap: Bitmap = if (sampled) JxlCoder.decodeSampled(bytes, w, h) else JxlCoder.decode(bytes)
        return DecodeResult(image = bitmap.asImage(), isSampled = sampled)
    }

    class Factory : Decoder.Factory {
        override fun create(result: SourceFetchResult, options: Options, imageLoader: ImageLoader): Decoder? {
            val mime = result.mimeType
            if (mime == "image/jxl" || isJxl(result.source.source())) return JxlDecoder(result.source, options)
            return null
        }
    }

    companion object {
        private val CODESTREAM = "ff0a".decodeHex()
        private val CONTAINER = "0000000c4a584c200d0a870a".decodeHex()

        /** A JPEG XL file starts with FF 0A (bare) or a "JXL " box (container). */
        fun isJxl(source: BufferedSource): Boolean = try {
            val peek = source.peek()
            peek.rangeEquals(0, CODESTREAM) || source.peek().rangeEquals(0, CONTAINER)
        } catch (e: Exception) {
            false
        }
    }
}
