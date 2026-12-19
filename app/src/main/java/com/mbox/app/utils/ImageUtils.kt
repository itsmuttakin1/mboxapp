package com.mbox.app.utils

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.widget.ImageView
import androidx.exifinterface.media.ExifInterface
import coil.load
import com.mbox.app.R
import com.mbox.app.security.InputValidator
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min

object ImageUtils {

    private const val TARGET_MAX_PX = 256
    private const val MAX_ENCODED_BYTES = 115_000

    fun encodeUriToSafeBase64(context: Context, uri: Uri): Result<String> {
        return try {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri)?.lowercase() ?: ""
            if (mime.contains("svg") || mime.contains("html") || mime.contains("xml")) {
                return Result.failure(IllegalArgumentException("Unsupported image format. Choose JPEG, PNG, or WebP."))
            }

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return Result.failure(IllegalArgumentException("Invalid image file"))
            }

            val sampleSize = calculateSampleSize(bounds.outWidth, bounds.outHeight, TARGET_MAX_PX * 2)
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return Result.failure(IllegalArgumentException("Could not decode selected image"))

            val rotated = applyExifRotation(context, uri, decoded)
            val squared = centerCropSquare(rotated)
            val resized = Bitmap.createScaledBitmap(
                squared,
                min(TARGET_MAX_PX, squared.width),
                min(TARGET_MAX_PX, squared.height),
                true
            )

            var quality = 84
            var compressed: ByteArray
            do {
                val baos = ByteArrayOutputStream()
                resized.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                compressed = baos.toByteArray()
                quality -= 10
            } while (compressed.size > MAX_ENCODED_BYTES && quality >= 30)

            if (rotated != decoded) decoded.recycle()
            if (squared != rotated) rotated.recycle()
            if (resized != squared) squared.recycle()

            if (!InputValidator.isImageMagicBytes(compressed)) {
                return Result.failure(IllegalArgumentException("Encoded output failed image validation"))
            }

            val base64 = Base64.encodeToString(compressed, Base64.NO_WRAP)
            if (base64.length > InputValidator.MAX_BASE64_LENGTH) {
                return Result.failure(IllegalArgumentException("Image is too large even after compression"))
            }
            Result.success("data:image/jpeg;base64,$base64")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun decodeBase64Safe(encoded: String?): Bitmap? {
        if (encoded.isNullOrBlank() || encoded.length > InputValidator.MAX_BASE64_LENGTH * 2) return null
        return try {
            val clean = encoded.substringAfter("base64,", encoded)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            if (!InputValidator.isImageMagicBytes(bytes)) return null
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    fun loadAvatar(imageView: ImageView, photoBase64: String?) {
        val bitmap = decodeBase64Safe(photoBase64)
        if (bitmap != null) {
            imageView.setImageBitmap(bitmap)
        } else {
            imageView.setImageResource(R.drawable.ic_default_avatar)
        }
    }

    fun loadRemoteImage(imageView: ImageView, url: String?, placeholderRes: Int = R.drawable.bg_card_glass) {
        if (url.isNullOrBlank()) {
            imageView.setImageResource(placeholderRes)
            return
        }
        val shimmer = LtrShimmerDrawable()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            imageView.setRenderEffect(RenderEffect.createBlurEffect(12f, 12f, Shader.TileMode.CLAMP))
        }
        imageView.scaleX = 1.05f
        imageView.scaleY = 1.05f
        imageView.load(url) {
            crossfade(350)
            placeholder(shimmer)
            error(placeholderRes)
            listener(
                onSuccess = { _, _ ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        imageView.setRenderEffect(null)
                    }
                    imageView.animate().scaleX(1f).scaleY(1f).setDuration(280L).start()
                },
                onError = { _, _ ->
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        imageView.setRenderEffect(null)
                    }
                    imageView.scaleX = 1f
                    imageView.scaleY = 1f
                }
            )
        }
    }

    private fun calculateSampleSize(width: Int, height: Int, reqSize: Int): Int {
        var inSampleSize = 1
        while ((width / inSampleSize) > reqSize * 2 && (height / inSampleSize) > reqSize * 2) {
            inSampleSize *= 2
        }
        return max(1, inSampleSize)
    }

    private fun centerCropSquare(src: Bitmap): Bitmap {
        val size = min(src.width, src.height)
        val x = (src.width - size) / 2
        val y = (src.height - size) / 2
        return Bitmap.createBitmap(src, x, y, size, size)
    }

    private fun applyExifRotation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        return try {
            val orientation = context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL

            val degrees = when (orientation) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
            if (degrees == 0f) return bitmap
            val matrix = Matrix().apply { postRotate(degrees) }
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        } catch (_: Exception) {
            bitmap
        }
    }
}
