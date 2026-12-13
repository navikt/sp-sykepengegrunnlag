plugins {
    id("no.nav.sykepenger.gradle-plugins.deployable")
}

sykepengerDeployable {
    mainClass = "no.nav.helse.sykepenger.sykepengegrunnlag.AppKt"
}

dependencies {
    implementation(libs.kotliquery)
    implementation(libs.cloud.sql.postgres.socket.factory)
    implementation(libs.rapids.and.rivers)
    implementation(libs.sp.libs.logging)
    implementation(libs.sp.libs.leader.election)
    implementation(libs.sp.libs.outbox)
    implementation(libs.sp.libs.postgres)
    implementation(libs.tbd.libs.azure.token.client.default)
    implementation(libs.tbd.libs.spedisjon.client)
    implementation(libs.sp.libs.ktor.auth)
    implementation(libs.sp.libs.ktor.openapi)
    implementation(libs.ktor.server.content.negotiation)
    implementation(libs.ktor.server.status.pages)
    implementation(libs.ktor.serialization.jackson3)
    implementation(libs.tbd.libs.access.token.provider.texas)
    implementation(libs.tbd.libs.person.pseudo.id)
    implementation(libs.tbd.libs.populasjonstilgangskontroll.provider.api)
    implementation(libs.tbd.libs.populasjonstilgangskontroll.provider.tilgangsmaskinen)
    implementation(project(":migreringer"))

    testImplementation(libs.tbd.libs.mock.http.client)
    testImplementation(libs.tbd.libs.rapids.and.rivers.test)
    testImplementation(libs.sp.libs.kafka.test)
    testImplementation(testFixtures(libs.sp.libs.postgres))
    testImplementation(libs.sp.libs.testing)
    testImplementation(testFixtures(libs.sp.libs.ktor.openapi))
    testImplementation(libs.ktor.server.test.host)
    testImplementation(libs.ktor.server.cio)
}
