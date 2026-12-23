@echo off

:: Thin wrapper around jeka.ps1 to be friendly called from command line

:: use script present in distrib
set script="%~dp0jeka.ps1"

:: PowerShell 7 passes the path of its own modules, which Windows PowerShell can't load (e.g. Get-FileHash not found):
:: without it, Windows PowerShell uses its default one
setlocal
set "PSModulePath="
powershell.exe -ExecutionPolicy ByPass -File "%script%" %*