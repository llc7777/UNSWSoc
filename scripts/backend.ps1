param(
    [Parameter(Mandatory = $true, Position = 0)]
    [ValidateSet('mock-docker', 'mock-local', 'test-docker', 'test-local')]
    [string]$Mode
)

$ErrorActionPreference = 'Stop'
$ProjectRoot = [System.IO.Path]::GetFullPath((Split-Path -Parent $PSScriptRoot))
Set-Location -LiteralPath $ProjectRoot

try {
    . (Join-Path $PSScriptRoot 'backend-common.ps1')
    $settings = Ensure-Environment
    foreach ($key in $settings.Keys) {
        [Environment]::SetEnvironmentVariable($key, $settings[$key], 'Process')
    }
    # Explicit development commands must not inherit unrelated config or JVM overrides.
    foreach ($key in @('SPRING_APPLICATION_JSON', 'SPRING_CONFIG_LOCATION',
            'SPRING_CONFIG_ADDITIONAL_LOCATION', 'SPRING_CONFIG_IMPORT',
            'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS')) {
        [Environment]::SetEnvironmentVariable($key, $null, 'Process')
    }

    if ($Mode.EndsWith('-docker')) {
        . (Join-Path $PSScriptRoot 'docker-backend.ps1')
        if ($Mode -eq 'mock-docker') {
            Invoke-DockerMock $settings
        } else {
            Invoke-DockerTests $settings
        }
    } else {
        . (Join-Path $PSScriptRoot 'local-backend.ps1')
        if ($Mode -eq 'mock-local') {
            Invoke-LocalMock $settings
        } else {
            Invoke-LocalTests $settings
        }
    }
    exit 0
} catch {
    [Console]::Error.WriteLine($_.Exception.Message)
    exit 1
}
