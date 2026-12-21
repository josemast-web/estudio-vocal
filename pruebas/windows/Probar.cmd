@echo off
setlocal
pushd "%~dp0"
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0Probar.ps1"
if errorlevel 1 echo Prueba incompleta. Revisa el mensaje anterior.
popd
pause
