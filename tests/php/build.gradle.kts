// Decodes the samples with the PHP code that ksc generates (kscCompile -> generated/).
//
//   ./gradlew :php:buildCheck    php -l and load every generated file
//   ./gradlew :php:test          PHPUnit

plugins {
    id("pcapng.php")
}

tasks.kscCompile {
    extraArgs = listOf("--php-namespace", "PcapngFormats")
}
