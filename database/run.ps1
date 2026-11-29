param(
    [string[]]$Argumentos = @('spring-boot:run')
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'configuracion.ps1')

Invoke-TrazaLabMaven -Argumentos $Argumentos
