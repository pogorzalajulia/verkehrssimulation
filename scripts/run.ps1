# Startet die Anwendung (vorher .\scripts\build.ps1).
Set-Location (Join-Path $PSScriptRoot "..")
java -cp build/main de.verkehrssimulation.app.Main @args
