package no.nav.helse.sykepenger.sykepengegrunnlag.domain

internal enum class Hovedkategori {
    ARBEIDSTAKER,
    SELVSTENDIG_NAERINGSDRIVENDE,
    ARBEIDSTAKER_OG_SELVSTENDIG_NAERINGSDRIVENDE,
    ;

    companion object {
        fun fraString(hovedkategori: String) = requireNotNull(entries.find { it.name == hovedkategori }) { "Ukjent hovedkategori: $hovedkategori" }
    }
}
