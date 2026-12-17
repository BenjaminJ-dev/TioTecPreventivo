param([ValidateSet('iniciar','estado','detener')] [string]$Accion = 'estado')
$ErrorActionPreference = 'Stop'
$servicios = @(
    @{ Puerto = 8081; Carpeta = 'backend-usuarios'; Jar = 'backend-usuarios-*.jar' }
    @{ Puerto = 8080; Carpeta = 'backend'; Jar = 'tiotec-backend-*.jar' }
)

function Obtener-Escucha($puerto) {
    $filas = @(Get-NetTCPConnection -State Listen -LocalPort $puerto -ErrorAction SilentlyContinue)
    if ($filas.Count -gt 1) { throw "Hay varias escuchas en $puerto. Revisa los procesos." }
    if ($filas.Count) { return $filas[0].OwningProcess }
}

function Comprobar-Servicio($puerto) {
    if ($puerto -eq 8081) {
        $roles = Invoke-RestMethod http://127.0.0.1:8081/api/v1/roles -TimeoutSec 5
        if ($roles.Count -ne 4 -or $roles.nombre -notcontains 'ESPECIALISTA') { throw 'Respuesta de roles inesperada' }
        return 'HTTP 200, cuatro roles'
    }
    try {
        $null = Invoke-RestMethod http://127.0.0.1:8080/api/v1/preguntas -TimeoutSec 5 -Headers @{ Authorization = 'Bearer comprobacion.invalida.local' }
    } catch {
        if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 401) {
            return 'HTTP 401 esperado, JWT invalido rechazado'
        }
        throw
    }
    throw 'Se esperaba HTTP 401 en preguntas'
}

if ($Accion -eq 'estado') {
    foreach ($s in $servicios) {
        $proceso = Obtener-Escucha $s.Puerto
        if (!$proceso) { Write-Output "$($s.Puerto) sin escucha"; continue }
        Write-Output "$($s.Puerto) PID $proceso - $(Comprobar-Servicio $s.Puerto)"
    }
    return
}

if ($Accion -eq 'detener') {
    # Solo enviar Ctrl+C a una consola propia con una JVM y ningun otro proceso.
    $enviarControlC = {
    param($numero)
    Add-Type @'
using System;
using System.Runtime.InteropServices;
public static class ConsolaTioTec {
    [DllImport("kernel32.dll")] static extern bool FreeConsole();
    [DllImport("kernel32.dll")] static extern bool AttachConsole(uint pid);
    [DllImport("kernel32.dll")] static extern uint GetConsoleProcessList(uint[] ids, uint size);
    [DllImport("kernel32.dll")] static extern bool SetConsoleCtrlHandler(IntPtr handler, bool ignore);
    [DllImport("kernel32.dll")] static extern bool GenerateConsoleCtrlEvent(uint ev, uint group);
    public static bool Cerrar(uint pid) {
        uint propia = (uint)System.Diagnostics.Process.GetCurrentProcess().Id;
        FreeConsole();
        try {
            if (!AttachConsole(pid)) return false;
            uint[] ids = new uint[2];
            if (GetConsoleProcessList(ids,2)!=2 || Array.IndexOf(ids,pid)<0 || Array.IndexOf(ids,propia)<0)
                return false;
            if (!SetConsoleCtrlHandler(IntPtr.Zero,true)) return false;
            return GenerateConsoleCtrlEvent(0,0);
        } finally {
            FreeConsole();
        }
    }
}
'@
    [ConsolaTioTec]::Cerrar($numero)
    }
    [array]::Reverse($servicios)
    foreach ($s in $servicios) {
        $numero = Obtener-Escucha $s.Puerto
        if (!$numero) { continue }
        $java = Get-Process -Id $numero
        $proc = Get-CimInstance Win32_Process -Filter "ProcessId=$numero"
        $patron = Join-Path $PSScriptRoot "$($s.Carpeta)\target\$($s.Jar)"
        $ruta = @((Get-Item -Path $patron).FullName)
        if ($proc.Name -ne 'java.exe' -or $ruta.Count -ne 1 -or
            !$proc.CommandLine.TrimEnd().EndsWith(('-Dtiotec.local=true -jar "' + $ruta[0] + '"')) -or
            $java.HasExited) {
            throw "No se pudo verificar la consola propia del PID $numero. Usa Ctrl+C en su terminal."
        }
        # El proceso auxiliar cambia de consola sin desconectar la terminal del usuario.
        $auxiliar = Start-Job -ScriptBlock $enviarControlC -ArgumentList $numero
        $enviado = Receive-Job -Job $auxiliar -Wait -AutoRemoveJob
        if (!$enviado) { throw "El PID $numero no tiene una consola exclusiva. No se envio Ctrl+C." }
        if (!$java.WaitForExit(20000)) { throw "El PID $numero sigue cerrando. No se forzo la salida." }
        Write-Output "$($s.Puerto) detenido"
    }
    return
}

# Si los dos servicios de ESTA carpeta ya estan arriba, no hay nada que hacer.
$activos = 0
foreach ($s in $servicios) {
    $s.Raiz = Join-Path $PSScriptRoot $s.Carpeta
    $numero = Obtener-Escucha $s.Puerto
    if (!$numero) { continue }
    $linea = (Get-CimInstance Win32_Process -Filter "ProcessId=$numero").CommandLine
    $prefijo = '-Dtiotec.local=true -jar "' + (Join-Path $s.Raiz 'target') + '\'
    if (!$linea -or !$linea.Contains($prefijo)) {
        throw "Puerto $($s.Puerto) ocupado por otro programa u otra carpeta (PID $numero). Cierralo y reintenta."
    }
    $activos++
}
if ($activos -eq $servicios.Count) {
    foreach ($s in $servicios) { Write-Output "$($s.Puerto) ya estaba activo - $(Comprobar-Servicio $s.Puerto)" }
    return
}
# Ambos comparten un token interno, por eso deben iniciarse juntos.
if ($activos) { throw 'Solo hay un backend activo. Ejecuta .\tiotec.cmd detener y vuelve a iniciar.' }

# JDK: JAVA_HOME, luego .jdks y por ultimo el que trae Android Studio.
$candidatos = @($env:JAVA_HOME)
$candidatos += Get-ChildItem "$HOME\.jdks" -Directory -Filter 'ms-17*' -ErrorAction SilentlyContinue |
    Sort-Object LastWriteTime -Descending | ForEach-Object { $_.FullName }
$candidatos += "$env:ProgramFiles\Android\Android Studio\jbr"
$jdk = $candidatos | Where-Object { $_ -and (Test-Path "$_\bin\javac.exe") } | Select-Object -First 1
if (!$jdk) { throw 'Configura JAVA_HOME con un JDK 17 o superior.' }
$env:JAVA_HOME = $jdk

# Compilar solo si falta el .jar.
foreach ($s in $servicios) {
    $destino = Join-Path $s.Raiz 'target'
    $archivos = @(Get-ChildItem -Path $destino -Filter $s.Jar -File -ErrorAction SilentlyContinue)
    if (!$archivos.Count) {
        Write-Output "Compilando $($s.Carpeta)..."
        Push-Location $s.Raiz
        try {
            & .\mvnw.cmd -B -q package -DskipTests
            if ($LASTEXITCODE -ne 0) { throw "Fallo la compilacion de $($s.Carpeta)." }
        } finally { Pop-Location }
        $archivos = @(Get-ChildItem -Path $destino -Filter $s.Jar -File)
    }
    if ($archivos.Count -ne 1) { throw "Se esperaba un solo .jar en $($s.Carpeta)\target." }
    $s.Archivo = $archivos[0].FullName
}

# Secreto JWT: se genera una vez y se reutiliza. No debe subirse a Git.
$archivoSecreto = Join-Path $PSScriptRoot '.tiotec-local.env'
if (!$env:TIOTEC_JWT_SECRET) {
    if (!(Test-Path -LiteralPath $archivoSecreto)) {
        $generador = [Security.Cryptography.RandomNumberGenerator]::Create()
        $clave = New-Object byte[] 32
        $generador.GetBytes($clave)
        $generador.Dispose()
        Set-Content -LiteralPath $archivoSecreto -Value ([Convert]::ToBase64String($clave)) -Encoding Ascii
    }
    $env:TIOTEC_JWT_SECRET = (Get-Content -LiteralPath $archivoSecreto -Raw).Trim()
}
try { $valida = [Convert]::FromBase64String($env:TIOTEC_JWT_SECRET).Length -ge 32 } catch { $valida = $false }
if (!$valida) { throw 'Secreto invalido. Borra .tiotec-local.env y reintenta.' }

$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$bytes = New-Object byte[] 48
$anterior = $env:TIOTEC_INTERNAL_TOKEN
$firma = $env:TIOTEC_JWT_SECRET
try {
    $rng.GetBytes($bytes)
    $env:TIOTEC_INTERNAL_TOKEN = [Convert]::ToBase64String($bytes)
    foreach ($s in $servicios) {
        if ($s.Puerto -eq 8080) { $env:TIOTEC_JWT_SECRET = $null }
        $proceso = Start-Process -FilePath "$jdk\bin\java.exe" -WorkingDirectory $s.Raiz -WindowStyle Hidden -PassThru -ArgumentList ('-Dtiotec.local=true -jar "' + $s.Archivo + '"')
        $limite = (Get-Date).AddSeconds(60)
        do {
            Start-Sleep -Milliseconds 700
            if ($proceso.HasExited) { throw "Fallo el arranque de $($s.Carpeta). Revisa estado y el bloqueo de H2." }
            if ((Get-Date) -gt $limite) { throw "Tiempo agotado en $($s.Puerto). Revisa estado antes de reintentar." }
        } until ((Obtener-Escucha $s.Puerto) -eq $proceso.Id)
        Write-Output "$($s.Puerto) PID $($proceso.Id) - $(Comprobar-Servicio $s.Puerto)"
    }
} finally {
    $env:TIOTEC_INTERNAL_TOKEN = $anterior
    $env:TIOTEC_JWT_SECRET = $firma
    $rng.Dispose()
    [array]::Clear($bytes,0,$bytes.Length)
}