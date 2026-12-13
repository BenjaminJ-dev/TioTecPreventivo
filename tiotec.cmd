@echo off
setlocal
set "accion=estado"
if /i "%~1"=="iniciar" set "accion=iniciar"
if /i "%~1"=="detener" set "accion=detener"
powershell.exe -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0Servicios-TioTec.ps1" %accion%
exit /b %errorlevel%
