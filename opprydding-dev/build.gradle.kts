plugins {
    id("no.nav.sykepenger.gradle-plugins.deployable")
}

sykepengerDeployable {
    mainClass = "no.nav.helse.sykepenger.sykepengegrunnlag.opprydding_dev.AppKt"
}

dependencies {
    implementation(libs.hikaricp)
    implementation(libs.kotliquery)
    implementation(libs.postgresql)
    implementation(libs.cloud.sql.postgres.socket.factory)
    implementation(libs.rapids.and.rivers)
    implementation(libs.sp.libs.logging)

    testImplementation(project(":migreringer"))
    testImplementation(libs.tbd.libs.rapids.and.rivers.test)
    testImplementation(testFixtures(libs.sp.libs.postgres))
    testImplementation(libs.sp.libs.testing)
    testImplementation(libs.flyway.database.postgresql)
}
