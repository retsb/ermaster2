package org.ermaster2.app

import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.extension
import kotlin.io.path.name
import kotlin.test.Test
import kotlin.test.assertTrue

/** The screenshots of the manual are copied from UI tests; a test without a `Surface` leaves the panels transparent. */
class ManualImagesTest {

    @Test
    fun `manual screenshots have no transparent pixels`() {
        val images = Files.list(Path.of("../docs/images")).use { s -> s.filter { it.extension == "png" }.sorted().toList() }
        assertTrue(images.isNotEmpty())
        val transparent = images.filter { file ->
            val image = ImageIO.read(file.toFile())
            image.colorModel.hasAlpha() && (0 until image.height step 2).any { y -> (0 until image.width step 2).any { x -> image.getRGB(x, y) ushr 24 != 0xFF } }
        }
        assertTrue(transparent.isEmpty(), "transparent areas in ${transparent.map { it.name }} – wrap the content in a Surface")
    }
}
