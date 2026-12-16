@echo off
rem Guided update of Watube Extrato, the extractor: see ExtratoUbdater.ps1
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0ExtratoUbdater.ps1" %*
set "result=%ERRORLEVEL%"
if "%~1"=="" pause
exit /b %result%
