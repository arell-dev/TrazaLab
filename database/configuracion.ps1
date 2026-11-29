function Get-TrazaLabSecretos {
    if ([string]::IsNullOrWhiteSpace($env:LOCALAPPDATA)) {
        throw 'LOCALAPPDATA debe identificar la carpeta local del usuario de Windows.'
    }

    $raiz = Join-Path $env:LOCALAPPDATA 'TrazaLab'
    return @{
        Base = Join-Path $raiz 'db'
        Jwt = Join-Path $raiz 'jwt'
    }
}

function Invoke-TrazaLabMaven {
    param([string[]]$Argumentos)

    $raiz = Split-Path -Parent $PSScriptRoot
    $base = (Get-TrazaLabSecretos).Base
    foreach ($archivo in @('url', 'username', 'password')) {
        if (-not (Test-Path -LiteralPath (Join-Path $base "spring.datasource.$archivo") -PathType Leaf)) {
            throw 'Ejecuta database/nuevo-secretos.ps1 para preparar la conexión a PostgreSQL.'
        }
    }

    $importacionAnterior = $env:SPRING_CONFIG_IMPORT
    $env:SPRING_CONFIG_IMPORT = 'configtree:' + $base.Replace('\', '/') + '/'
    Push-Location -LiteralPath $raiz
    try {
        & (Join-Path $raiz 'mvnw.cmd') @Argumentos
        if ($LASTEXITCODE -ne 0) {
            throw "Maven finalizó con código $LASTEXITCODE."
        }
    }
    finally {
        Pop-Location
        $env:SPRING_CONFIG_IMPORT = $importacionAnterior
    }
}
