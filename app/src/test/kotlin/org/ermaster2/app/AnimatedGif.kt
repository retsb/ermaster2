package org.ermaster2.app

import java.awt.image.BufferedImage
import java.awt.image.IndexColorModel
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageTypeSpecifier
import javax.imageio.metadata.IIOMetadataNode

/**
 * Writes an endless animated GIF with the JDK alone. One palette for all frames, the most frequent colors of the clip; a
 * frame holds only the rectangle that differs from the one before, so that a clip in which little moves stays small.
 */
class AnimatedGif {
    /** The part of the picture that changed, at ([left], [top]). */
    private class Frame(val left: Int, val top: Int, val width: Int, val pixels: IntArray, var millis: Int)

    private val frames = mutableListOf<Frame>()

    /** The whole last picture; of the others only the changed part is kept, a clip of full pictures would fill the memory. */
    private var last: IntArray? = null
    val millis get() = frames.sumOf { it.millis }

    /** Shows [image] for [millis]; the same picture again only stays longer. */
    fun add(image: BufferedImage, millis: Int) {
        val width = image.width
        val now = pixels(image)
        val changed = last?.let { before -> now.indices.filter { now[it] != before[it] } } ?: now.indices.toList()
        last = now
        if (changed.isEmpty()) {
            frames.last().millis += millis
            return
        }
        val left = changed.minOf { it % width }
        val top = changed.first() / width
        val partWidth = changed.maxOf { it % width } - left + 1
        val partHeight = changed.last() / width - top + 1
        frames += Frame(left, top, partWidth, IntArray(partWidth * partHeight) { now[(top + it / partWidth) * width + left + it % partWidth] }, millis)
    }

    fun write(file: Path) {
        val palette = palette()
        val nearest = HashMap<Int, Byte>()
        fun index(rgb: Int): Byte = nearest.getOrPut(rgb) { palette.indices.minBy { distance(palette[it], rgb) }.toByte() }
        val colors = IndexColorModel(8, palette.size, IntArray(palette.size) { palette[it] or (0xFF shl 24) }, 0, false, -1, java.awt.image.DataBuffer.TYPE_BYTE)
        val writer = ImageIO.getImageWritersByFormatName("gif").next()
        Files.deleteIfExists(file)
        ImageIO.createImageOutputStream(file.toFile()).use { out ->
            writer.output = out
            writer.prepareWriteSequence(null)
            for ((number, frame) in frames.withIndex()) {
                val part = BufferedImage(frame.width, frame.pixels.size / frame.width, BufferedImage.TYPE_BYTE_INDEXED, colors)
                part.raster.setDataElements(0, 0, part.width, part.height, ByteArray(frame.pixels.size) { index(frame.pixels[it]) })
                val metadata = writer.getDefaultImageMetadata(ImageTypeSpecifier(part), null)
                val root = metadata.getAsTree(FORMAT) as IIOMetadataNode
                root.child("ImageDescriptor").apply { setAttribute("imageLeftPosition", "${frame.left}"); setAttribute("imageTopPosition", "${frame.top}") }
                root.child("GraphicControlExtension").apply {
                    setAttribute("disposalMethod", "doNotDispose")
                    setAttribute("userInputFlag", "FALSE")
                    setAttribute("transparentColorFlag", "FALSE")
                    setAttribute("transparentColorIndex", "0")
                    setAttribute("delayTime", "${frame.millis / 10}")
                }
                if (number == 0) root.child("ApplicationExtensions").appendChild(
                    // 0 = repeat for ever
                    IIOMetadataNode("ApplicationExtension").apply { setAttribute("applicationID", "NETSCAPE"); setAttribute("authenticationCode", "2.0"); userObject = byteArrayOf(1, 0, 0) },
                )
                metadata.setFromTree(FORMAT, root)
                writer.writeToSequence(IIOImage(part, null, metadata), null)
            }
            writer.endWriteSequence()
        }
        writer.dispose()
    }

    private fun palette(): IntArray {
        val count = HashMap<Int, Int>()
        frames.forEach { f -> f.pixels.forEach { count.merge(it, 1, Int::plus) } }
        val frequent = count.entries.sortedWith(compareByDescending<Map.Entry<Int, Int>> { it.value }.thenBy { it.key }).map { it.key }
        // the areas of the user interface keep their exact color; of the many shades of smoothed letters similar ones share an entry
        val chosen = frequent.take(EXACT).toMutableList()
        for (near in listOf(300, 80, 0)) {
            for (color in frequent) {
                if (chosen.size == 256) break
                if (chosen.none { distance(it, color) <= near }) chosen += color
            }
        }
        return chosen.toIntArray()
    }

    private fun distance(a: Int, b: Int): Int {
        fun part(shift: Int) = ((a shr shift) and 0xFF) - ((b shr shift) and 0xFF)
        return part(16) * part(16) + part(8) * part(8) + part(0) * part(0)
    }

    private fun pixels(image: BufferedImage): IntArray =
        image.getRGB(0, 0, image.width, image.height, null, 0, image.width).also { p -> for (i in p.indices) p[i] = p[i] and 0xFFFFFF }

    private fun IIOMetadataNode.child(name: String): IIOMetadataNode =
        (0 until length).map { item(it) as IIOMetadataNode }.firstOrNull { it.nodeName == name } ?: IIOMetadataNode(name).also { appendChild(it) }

    private companion object {
        const val EXACT = 48
        const val FORMAT = "javax_imageio_gif_image_1.0"
    }
}
