package no.nav.tiltakspenger.soknad.api.vedlegg.infra.validering

import io.kotest.matchers.shouldBe
import no.nav.tiltakspenger.soknad.api.testutils.syntetiskPng
import org.junit.jupiter.api.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class BildeValideringTest {

    @Test
    fun `leser dimensjoner fra gyldig lite PNG`() {
        val png = lagBilde(bredde = 12, høyde = 34, format = "png")

        lesBildeDimensjoner(png) shouldBe (12 to 34)
    }

    @Test
    fun `leser dimensjoner fra gyldig lite JPEG`() {
        val jpeg = lagBilde(bredde = 45, høyde = 23, format = "jpg")

        lesBildeDimensjoner(jpeg) shouldBe (45 to 23)
    }

    @Test
    fun `leser store dimensjoner fra syntetisk PNG-header uten å dekode pikseldata`() {
        val png = syntetiskPng(bredde = 20_000, høyde = 20_000)

        lesBildeDimensjoner(png) shouldBe (20_000 to 20_000)
    }

    @Test
    fun `returnerer null for korrupt byte-array`() {
        lesBildeDimensjoner("ikke et bilde".toByteArray()) shouldBe null
    }

    @Test
    fun `returnerer null for tom byte-array`() {
        lesBildeDimensjoner(ByteArray(0)) shouldBe null
    }

    @Test
    fun `returnerer null for PNG-header med bredde eller høyde lik null`() {
        lesBildeDimensjoner(syntetiskPng(bredde = 0, høyde = 100)) shouldBe null
        lesBildeDimensjoner(syntetiskPng(bredde = 100, høyde = 0)) shouldBe null
    }

    private fun lagBilde(bredde: Int, høyde: Int, format: String): ByteArray {
        val bilde = BufferedImage(bredde, høyde, BufferedImage.TYPE_INT_RGB)
        val ut = ByteArrayOutputStream()
        ImageIO.write(bilde, format, ut)
        return ut.toByteArray()
    }
}
