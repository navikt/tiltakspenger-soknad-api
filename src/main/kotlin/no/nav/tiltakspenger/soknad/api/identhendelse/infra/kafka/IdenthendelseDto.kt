package no.nav.tiltakspenger.soknad.api.identhendelse.infra.kafka

data class IdenthendelseDto(
    val gammeltFnr: String,
    val nyttFnr: String,
)
