<?php
// Layer 2 for PHP: load every generated file, then check that each defines its class.
// Run by `./gradlew :php:buildCheck` (after `php -l` on each file):
//
//   php build-check.php <namespace>

require __DIR__ . '/vendor/autoload.php';

$namespace = $argv[1] ?? 'PcapngFormats';
$files = glob(__DIR__ . '/generated/*.php');
if (!$files) {
    fwrite(STDERR, "no generated PHP files; run: ./gradlew :php:kscCompile\n");
    exit(1);
}
foreach ($files as $f) {
    require_once $f;
}
foreach ($files as $f) {
    $class = '\\' . $namespace . '\\' . basename($f, '.php');
    if (!class_exists($class)) {
        fwrite(STDERR, "no class $class\n");
        exit(1);
    }
}
echo 'loaded ', count($files), " files\n";
