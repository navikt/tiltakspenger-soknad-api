package no.nav.tiltakspenger.soknad.api.testutils

import no.nav.tiltakspenger.libs.common.personopplysning.Fnr
import no.nav.tiltakspenger.libs.texas.IdentityProvider
import no.nav.tiltakspenger.libs.texas.client.TexasIntrospectionResponse
import no.nav.tiltakspenger.soknad.api.util.lagTestToken
import java.time.Clock
import no.nav.tiltakspenger.libs.texas.client.TexasClientFake as LibsTexasClientFake

/**
 * Utvider felles [no.nav.tiltakspenger.libs.texas.client.TexasClientFake] med hjelpemetoder som genererer og registrerer test-tokens for rute-testene.
 */
class TexasClientFake(
    clock: Clock,
) : LibsTexasClientFake(clock) {
    /**
     * Lager et test-token for [fnr] og registrerer det som gyldig.
     * Returnerer den serialiserte tokenstrengen, som er det testen sender i `Authorization`-headeren.
     */
    fun leggTilBrukertoken(fnr: String, acr: String = "idporten-loa-high"): String {
        val token = lagTestToken(mapOf("acr" to acr, "pid" to fnr)).serialize()
        leggTilInnbygger(token = token, fnr = Fnr.fromString(fnr), acr = acr)
        return token
    }

    /**
     * Lager et Azure AD-token for en annen app, som saksbehandling-api, og registrerer det som gyldig.
     * Med [erSystembruker] lik false later tokenet som det tilhører en innlogget ansatt.
     */
    fun leggTilAzureToken(
        azpName: String = "dev-gcp:tpts:tiltakspenger-saksbehandling-api",
        erSystembruker: Boolean = true,
    ): String {
        val token = lagTestToken(mapOf("azp_name" to azpName, "idtyp" to if (erSystembruker) "app" else "user")).serialize()
        if (erSystembruker) {
            leggTilSystembruker(token = token, klientnavn = azpName, klientId = "$azpName-id")
        } else {
            leggTilToken(
                token = token,
                identityProvider = IdentityProvider.AZUREAD,
                svar = TexasIntrospectionResponse(
                    active = true,
                    error = null,
                    groups = null,
                    roles = emptyList(),
                    other = mapOf(
                        "azp_name" to azpName,
                        "azp" to "$azpName-id",
                    ),
                ),
            )
        }
        return token
    }
}
