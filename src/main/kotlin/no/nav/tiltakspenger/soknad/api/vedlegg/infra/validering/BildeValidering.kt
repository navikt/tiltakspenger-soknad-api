package no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering

import javax.imageio.ImageIO

/**
 * Leser bredde og høyde fra bildeheaderen uten å dekode pikseldataene.
 * Brukes til å avvise dekompresjonsbomber og ødelagte bildefiler før de lagres og sendes til tiltakspenger-pdfgenrs.
 */
fun lesBildeDimensjoner(dokument: ByteArray): Pair<Int, Int>? = try {
    ImageIO.createImageInputStream(dokument.inputStream())?.use { stream ->
        val readers = ImageIO.getImageReaders(stream)
        if (!readers.hasNext()) return null
        val reader = readers.next()
        try {
            reader.setInput(stream, true, true)
            val bredde = reader.getWidth(0)
            val høyde = reader.getHeight(0)
            if (bredde > 0 && høyde > 0) bredde to høyde else null
        } finally {
            reader.dispose()
        }
    }
} catch (_: Exception) {
    null
}
