# sp-sykepengegrunnlag

Fastsetter sykepengegrunnlaget og tar vare på alle versjonene av det.

## Hva appen gjør

Når Spleis trenger et sykepengegrunnlag, fastsetter appen det og svarer med en ID for grunnlaget. For arbeidstakere bygger grunnlaget på inntektsmeldinger og inntekter fra a-ordningen. For selvstendig næringsdrivende bygger det på den pensjonsgivende inntekten i søknaden. Med ID-en kan andre spørre appen om selve grunnlaget.

Når saksbehandleren skjønnsfastsetter, overstyrer inntekt eller overstyrer arbeidsforhold, eller når grunnbeløpet reguleres, lager appen et nytt grunnlag og forteller at grunnlaget er endret. Grunnlagene og opplysningene de bygger på, lagres i appens egen database. Appen lagrer ikke kopier av inntektsmeldingene eller søknadene.

Appen er i skyggedrift. Den sammenligner grunnlaget sitt med grunnlaget Spleis har regnet ut, men svarer ikke på godkjenningsbehovet.

Speil viser alle grunnlagene for et skjæringstidspunkt i utviklerfanen. Kallet krever at saksbehandleren har lesetilgang og tilgang til personen.

## Integrasjoner

- **Mottar** behovene `Sykepengegrunnlag` fra Spleis og `SykepengegrunnlagResultat` på rapiden.
- **Mottar** korrigerte inntektsmeldinger fra Spleis, skjønnsfastsettelser og overstyringer av inntekt og arbeidsforhold fra Spesialist, og grunnbeløpsreguleringer fra spregulering.
- **Mottar** godkjenningsbehovet fra Spleis for å sammenligne grunnlagene.
- **Henter** historiske sykepengegrunnlag fra Spleis for å fylle ut sin egen historikk.
- **Henter** inntektsmeldinger og søknader fra Spedisjon, inntekter fra a-ordningen fra inntektskomponenten og rettighetskategorien fra sp-rettighetskategori.
- **Henter** tilgangen til personen fra tilgangsmaskinen.
- **Svarer** med løsningene på rapiden, og sender `endret_sykepengegrunnlag` på rapiden når grunnlaget er endret.
- **Svarer** Speil på REST-kall. OpenAPI-specen ligger på `/api/openapi.json`, og Swagger UI på `/api/swagger`.

## Kjøre lokalt

For å kjøre API-et lokalt for Speil kjører du `main` i `LocalApp.kt` (under `src/test`). Appen starter på port 8686 med eksempeldata i minnet.

Bygg og kjør testene:

```shell
./gradlew build -x addKtlintFormatGitPreCommitHook
```

## Moduler

- `sp-sykepengegrunnlag`: selve appen.
- `migreringer`: Flyway-migreringer for databasen.
- `opprydding-dev`: sletter persondata i dev når det kommer `slett_person` på rapiden, og svarer med `person_slettet`.

## Henvendelser

Spørsmål knyttet til koden eller prosjektet kan stilles som issues her på GitHub.

### For Nav-ansatte

Interne henvendelser kan sendes via Slack i
kanalen [#sykepenger-værsågod](https://nav-it.slack.com/archives/C019637N90X).

## Kode generert av GitHub Copilot

Dette repoet bruker GitHub Copilot til å generere kode.
