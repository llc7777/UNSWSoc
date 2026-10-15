function Test-WindowsPlatform {
    return [Environment]::OSVersion.Platform -eq [PlatformID]::Win32NT
}

function Get-CanonicalWorkspacePath {
    param([string]$Path)

    $canonicalPath = [IO.Path]::GetFullPath($Path)
    if (Test-WindowsPlatform) {
        return $canonicalPath.Replace('\', '/').TrimEnd('/').ToLowerInvariant()
    }
    # Unix paths retain case, including on case-sensitive macOS volumes.
    return $canonicalPath.TrimEnd('/')
}

function Ensure-Environment {
    $envPath = Join-Path $ProjectRoot '.env'
    if (-not (Test-Path -LiteralPath $envPath)) {
        Copy-Item -LiteralPath (Join-Path $ProjectRoot '.env.example') -Destination $envPath
        Write-Host 'Created .env from .env.example.'
    }

    $settings = @{}
    foreach ($path in @((Join-Path $ProjectRoot '.env.example'), $envPath)) {
        foreach ($line in [System.IO.File]::ReadAllLines($path)) {
            $entry = [regex]::Match($line, '^([A-Z][A-Z0-9_]*)=(.*)$')
            if ($entry.Success) {
                $settings[$entry.Groups[1].Value] = $entry.Groups[2].Value
            }
        }
    }
    foreach ($key in @('POSTGRES_DB', 'POSTGRES_USER', 'POSTGRES_PASSWORD')) {
        if (-not $settings.ContainsKey($key) -or [string]::IsNullOrWhiteSpace($settings[$key])) {
            throw "Set $key in .env."
        }
    }
    return $settings
}

function Invoke-CheckedNative {
    param([string]$Command, [string[]]$Arguments)

    $nativeCommand = Get-Command -Name $Command -CommandType Application -ErrorAction Stop |
        Select-Object -First 1
    $savedPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $global:LASTEXITCODE = 0
        & $nativeCommand.Source @Arguments
        $commandExitCode = $global:LASTEXITCODE
    } finally {
        $ErrorActionPreference = $savedPreference
    }
    if ($commandExitCode -ne 0) {
        throw "$Command exited with code $commandExitCode."
    }
}
