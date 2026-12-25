package com.example.looma.core.media

data class ImageSizePx(
    val width: Int,
    val height: Int,
) {
    val aspectRatio: Float get() = width.toFloat() / height.toFloat()
}

expect object ImageDimensions {
    fun readLocalFile(path: String): ImageSizePx?
    fun readBytes(bytes: ByteArray): ImageSizePx?
}
