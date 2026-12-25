package com.example.looma.core.media

data class CompressedImage(
    val bytes: ByteArray,
    val extension: String,
    val mimeType: String,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is CompressedImage) return false
        return bytes.contentEquals(other.bytes) &&
            extension == other.extension &&
            mimeType == other.mimeType
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + extension.hashCode()
        result = 31 * result + mimeType.hashCode()
        return result
    }
}

expect class ImageCompressor() {
    fun compress(
        bytes: ByteArray,
        extension: String,
        mimeType: String,
        quality: Int,
        convertToWebp: Boolean,
    ): CompressedImage
}
