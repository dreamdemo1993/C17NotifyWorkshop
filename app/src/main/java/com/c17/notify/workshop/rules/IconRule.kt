package com.c17.notify.workshop.rules

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.util.Base64

/** Immutable compressed data. Decoded pixels are shared only while in the bounded cache or in use. */
class IconAsset private constructor(
    private val bytes: ByteArray,
    private val longestEdge: Int = 0,
) {
    // Keys do not keep old catalogs or compressed data alive after a sync.
    private val cacheIdentity = Any()
    private data class CacheKey(val identity: Any, val sample: Int)

    private object Pixels : android.util.LruCache<CacheKey, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: CacheKey, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(256)
    }

    val bitmap: Bitmap
        get() = decodeBitmap(1)

    internal fun preview(edgePx: Int): Bitmap = decodeBitmap(sampleFor(longestEdge, edgePx))

    private fun decodeBitmap(sample: Int): Bitmap {
        val key = CacheKey(cacheIdentity, sample)
        return Pixels.get(key) ?: synchronized(this) {
            Pixels.get(key) ?: run {
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
                    ?: throw IconDecodeException("The icon payload is not a supported bitmap")
                Pixels.put(key, decoded)
                decoded
            }
        }
    }

    override fun equals(other: Any?): Boolean =
        this === other || other is IconAsset && bytes.contentEquals(other.bytes)

    override fun hashCode(): Int = bytes.contentHashCode()

    companion object {
        internal fun clearDecodedPixels() = Pixels.evictAll()

        internal fun sampleFor(sourceEdge: Int, targetEdge: Int): Int =
            Integer.highestOneBit((sourceEdge / targetEdge.coerceAtLeast(1)).coerceAtLeast(1))

        internal const val MAX_ICON_BYTES = 256 * 1024
        private const val MAX_ENCODED_LENGTH = ((MAX_ICON_BYTES + 2) / 3) * 4

        fun fromBase64(encoded: String): IconAsset {
            // Validate bounds without allocating pixels. A malformed image rejects the whole
            // catalog before it can reach a notification callback.
            val bytes = decodeBase64(encoded)
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            require(options.outWidth in 1..MAX_ICON_DIMENSION) {
                "Icon width must be between 1 and $MAX_ICON_DIMENSION pixels"
            }
            require(options.outHeight in 1..MAX_ICON_DIMENSION) {
                "Icon height must be between 1 and $MAX_ICON_DIMENSION pixels"
            }
            return IconAsset(bytes, maxOf(options.outWidth, options.outHeight))
        }

        internal fun fromBytesForTest(bytes: ByteArray): IconAsset = IconAsset(bytes.copyOf())

        internal fun decodeBase64(encoded: String): ByteArray {
            require(encoded.length <= MAX_ENCODED_LENGTH) { "Icon payload is too large" }
            require(encoded.isNotBlank()) { "Icon payload is empty" }
            val bytes = try {
                val compact = if (encoded.any(Char::isWhitespace)) encoded.filterNot(Char::isWhitespace) else encoded
                Base64.getDecoder().decode(compact)
            } catch (exception: IllegalArgumentException) {
                throw IconDecodeException("Icon payload is not valid Base64", exception)
            }
            // Several adjacent byte lengths have the same padded Base64 length.
            require(bytes.size <= MAX_ICON_BYTES) { "Icon payload is too large" }
            return bytes
        }

        private const val MAX_ICON_DIMENSION = 512
    }
}

class IconDecodeException(
    message: String,
    cause: Exception? = null,
) : IllegalArgumentException(message, cause)

/** Definition supplied by the rule library, independent of user overrides. */
data class RuleDefinition(
    val appName: String,
    val packageName: String,
    val icon: IconAsset,
    val iconColor: Int,
    val contributorName: String,
    val enabledByDefault: Boolean,
    val enabledAllByDefault: Boolean,
)

/** A definition resolved with the current per-package overrides. */
data class IconRule(
    val definition: RuleDefinition,
    val isEnabled: Boolean = definition.enabledByDefault,
    val isEnabledAll: Boolean = definition.enabledAllByDefault,
    /** Requested donor package; null means the catalog match for [packageName]. */
    val iconSourcePackage: String? = null,
    /** Catalog definition that supplies the icon; looked up once, never through another override. */
    val sourcedFrom: RuleDefinition? = null,
    val isLibraryEntry: Boolean = true,
) {
    val appName: String get() = definition.appName
    val packageName: String get() = definition.packageName
    val iconAsset: IconAsset get() = sourcedFrom?.icon ?: definition.icon
    val iconBitmap: Bitmap get() = iconAsset.bitmap
    val iconColor: Int get() = sourcedFrom?.iconColor ?: definition.iconColor
    val contributorName: String get() = definition.contributorName
    val hasManualIcon: Boolean get() = !iconSourcePackage.isNullOrBlank()
}
