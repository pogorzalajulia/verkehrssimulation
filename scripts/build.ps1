# Sauberer Build mit Tests (Windows PowerShell). Aufruf: .\scripts\build.ps1
# Vorläufige Prüfung ohne JDK 27:  $env:JAVA_RELEASE = "21"; .\scripts\build.ps1
$ErrorActionPreference = "Stop"
Set-Location (Join-Path $PSScriptRoot "..")
$release = if ($env:JAVA_RELEASE) { $env:JAVA_RELEASE } else { "27" }

Write-Host "== Java-Umgebung =="
java -version
javac -version

foreach ($dir in @("build/main", "build/test")) {
    if (Test-Path $dir) { Remove-Item -Recurse -Force $dir }
    New-Item -ItemType Directory -Force -Path $dir | Out-Null
}

function Write-SourceList($root, $target) {
    $files = Get-ChildItem -Path $root -Recurse -Filter *.java |
        ForEach-Object { (Resolve-Path -Relative $_.FullName) -replace '\\', '/' } |
        Sort-Object -CaseSensitive
    $quoted = $files | ForEach-Object { '"' + ($_ -replace '"', '\"') + '"' }
    [System.IO.File]::WriteAllLines((Join-Path (Get-Location) $target), $quoted, (New-Object System.Text.UTF8Encoding($false)))
}
Write-SourceList "src/main/java" "build/main-sources.txt"
Write-SourceList "src/test/java" "build/test-sources.txt"

Write-Host "== Kompilieren (--release $release) =="
javac --release $release -encoding UTF-8 -Xlint:all -Xlint:-serial -d build/main '@build/main-sources.txt'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
javac --release $release -encoding UTF-8 -cp build/main -d build/test '@build/test-sources.txt'
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (Test-Path src/main/resources) { Copy-Item -Recurse -Force src/main/resources/* build/main/ }
if (Test-Path src/test/resources) { Copy-Item -Recurse -Force src/test/resources/* build/test/ -ErrorAction SilentlyContinue }

if ($env:SKIP_TESTS -ne "1") {
    Write-Host "== Tests =="
    java -ea "-Djava.awt.headless=true" "-Dstdout.encoding=UTF-8" -cp "build/main;build/test" de.verkehrssimulation.tests.AllTests
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}
Write-Host "== Build erfolgreich =="
