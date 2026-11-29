param(
    [ValidateNotNullOrEmpty()]
    [string]$Usuario = 'trazalab_app',

    [ValidateRange(1, 65535)]
    [int]$Puerto = 5433
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'configuracion.ps1')

function Protect-Directory {
    param([string]$Ruta)

    New-Item -ItemType Directory -Force -Path $Ruta | Out-Null
    $directorio = Get-Item -LiteralPath $Ruta
    if ($directorio.Attributes.HasFlag([IO.FileAttributes]::ReparsePoint)) {
        throw "La carpeta de secretos no puede ser un enlace: $Ruta"
    }

    $identidad = [Security.Principal.WindowsIdentity]::GetCurrent().User
    $permisos = Get-Acl -LiteralPath $Ruta
    $permisos.SetAccessRuleProtection($true, $false)
    foreach ($anterior in $permisos.Access) {
        $permisos.RemoveAccessRuleSpecific($anterior)
    }
    $regla = [Security.AccessControl.FileSystemAccessRule]::new(
        $identidad, 'FullControl', 'ContainerInherit,ObjectInherit', 'None', 'Allow'
    )
    $permisos.AddAccessRule($regla)
    if ($PSVersionTable.PSEdition -eq 'Core') {
        [IO.FileSystemAclExtensions]::SetAccessControl($directorio, $permisos)
    }
    else {
        $directorio.SetAccessControl($permisos)
    }
}

function Write-SecretFile {
    param([string]$Ruta, [string]$Valor)

    $archivo = [IO.File]::Open($Ruta, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write)
    try {
        $escritor = [IO.StreamWriter]::new($archivo, [Text.UTF8Encoding]::new($false))
        try {
            $escritor.Write($Valor)
        }
        finally {
            $escritor.Dispose()
        }
    }
    finally {
        $archivo.Dispose()
    }
}

$secretos = Get-TrazaLabSecretos
Protect-Directory -Ruta $secretos.Base
Protect-Directory -Ruta $secretos.Jwt

$archivos = @{
    Url = Join-Path $secretos.Base 'spring.datasource.url'
    Usuario = Join-Path $secretos.Base 'spring.datasource.username'
    Clave = Join-Path $secretos.Base 'spring.datasource.password'
    UbicacionJwt = Join-Path $secretos.Base 'trazalab.security.jwt.private-key'
    ClaveJwt = Join-Path $secretos.Jwt 'private.pem'
}

if (Test-Path -LiteralPath $archivos.Clave) {
    Write-Output 'Se conservó la contraseña PostgreSQL existente.'
}
else {
    $entrada = Read-Host 'Contraseña del rol PostgreSQL (la vigente si existe el volumen)' -AsSecureString
    $cadena = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($entrada)
    try {
        $clave = [Runtime.InteropServices.Marshal]::PtrToStringBSTR($cadena)
        if ([string]::IsNullOrEmpty($clave) -or $clave -match '[\r\n\x00]') {
            throw 'La contraseña debe contener al menos un carácter y ocupar una sola línea.'
        }
        Write-SecretFile -Ruta $archivos.Clave -Valor $clave
    }
    finally {
        $clave = $null
        [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($cadena)
        $entrada.Dispose()
    }
}

if (-not (Test-Path -LiteralPath $archivos.Usuario)) {
    Write-SecretFile -Ruta $archivos.Usuario -Valor $Usuario
}
if (-not (Test-Path -LiteralPath $archivos.Url)) {
    Write-SecretFile -Ruta $archivos.Url -Valor "jdbc:postgresql://localhost:${Puerto}/trazalab"
}

if (-not (Test-Path -LiteralPath $archivos.ClaveJwt)) {
    if ($PSVersionTable.PSEdition -eq 'Core') {
        $rsa = [Security.Cryptography.RSA]::Create(3072)
        try {
            $der = $rsa.ExportPkcs8PrivateKey()
            $base64 = [Convert]::ToBase64String($der, [Base64FormattingOptions]::InsertLineBreaks)
            Write-SecretFile -Ruta $archivos.ClaveJwt -Valor "-----BEGIN PRIVATE KEY-----`n$base64`n-----END PRIVATE KEY-----`n"
        }
        finally {
            if ($null -ne $der) {
                [Array]::Clear($der, 0, $der.Length)
            }
            $rsa.Dispose()
        }
    }
    else {
        $openssl = Get-Command openssl -CommandType Application -ErrorAction Stop
        $provisional = Join-Path $secretos.Jwt ([Guid]::NewGuid().ToString('N') + '.pem')
        try {
            & $openssl.Source genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out $provisional
            if ($LASTEXITCODE -ne 0) {
                throw 'OpenSSL no pudo generar la clave privada JWT.'
            }
            [IO.File]::Move($provisional, $archivos.ClaveJwt)
        }
        finally {
            if (Test-Path -LiteralPath $provisional) {
                Remove-Item -LiteralPath $provisional
            }
        }
    }
}

if (-not (Test-Path -LiteralPath $archivos.UbicacionJwt)) {
    $ubicacion = ([Uri]$archivos.ClaveJwt).AbsoluteUri
    Write-SecretFile -Ruta $archivos.UbicacionJwt -Valor $ubicacion
}

Write-Output 'Configuración de PostgreSQL y JWT disponible bajo %LOCALAPPDATA%\TrazaLab.'
