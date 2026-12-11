package no.nav.tiltakspenger.soknad.api.testutils

import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.zip.CRC32

/**
 * En ekte, minimal PDF.
 * Vi genererer den i stedet for å bruke oppdiktede bytes, fordi både Tika-gjenkjenningen og pdfbox skal kjøre for ekte i testene.
 */
fun enkelPdf(antallSider: Int = 1): ByteArray {
    PDDocument().use { dokument ->
        repeat(antallSider) { dokument.addPage(PDPage()) }
        val baos = ByteArrayOutputStream()
        dokument.save(baos)
        return baos.toByteArray()
    }
}

/**
 * En syntetisk PNG med gyldig signatur, IHDR-chunk og IEND-chunk, men uten pikseldata.
 * Gjør det mulig å teste store dimensjoner uten å allokere pikseldata i minnet.
 */
fun syntetiskPng(bredde: Int, høyde: Int): ByteArray {
    val ihdrData = ByteBuffer.allocate(13)
        .putInt(bredde)
        .putInt(høyde)
        .put(8.toByte())
        .put(2.toByte())
        .put(0.toByte())
        .put(0.toByte())
        .put(0.toByte())
        .array()

    val ut = ByteArrayOutputStream()
    ut.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
    ut.skrivPngChunk("IHDR", ihdrData)
    ut.skrivPngChunk("IEND", ByteArray(0))
    return ut.toByteArray()
}

private fun ByteArrayOutputStream.skrivPngChunk(type: String, data: ByteArray) {
    val typeBytes = type.toByteArray(Charsets.US_ASCII)
    val crc = CRC32().apply {
        update(typeBytes)
        update(data)
    }.value.toInt()
    write(ByteBuffer.allocate(4).putInt(data.size).array())
    write(typeBytes)
    write(data)
    write(ByteBuffer.allocate(4).putInt(crc).array())
}
