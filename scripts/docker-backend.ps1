function Get-DockerOutput {
    param([string[]]$Arguments, [switch]$AllowFailure)

    # Capture config and inspect output because they can contain secrets.
    $dockerCommand = Get-Command -Name 'docker' -CommandType Application -ErrorAction Stop |
        Select-Object -First 1
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        $global:LASTEXITCODE = 0
        $output = @(& $dockerCommand.Source @Arguments 2>$null)
        $commandExit = $global:LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorAction
    }
    if ($commandExit -ne 0) {
        if ($AllowFailure) { return $null }
        throw 'Docker inspection failed. Check that Docker Desktop is running.'
    }
    return ($output -join "`n")
}

function Get-ComposeArguments {
    param([string]$ProjectName, [string[]]$Files)

    $arguments = @('compose', '--project-directory', $ProjectRoot,
        '--env-file', (Join-Path $ProjectRoot '.env'))
    if ($ProjectName) { $arguments += @('--project-name', $ProjectName) }
    foreach ($file in $Files) { $arguments += @('--file', (Join-Path $ProjectRoot $file)) }
    return $arguments
}

function Test-ComposeOwnership {
    param([string]$ProjectName, [string]$VolumeName, [string]$WorkspaceId)

    $expectedDirectory = Get-CanonicalWorkspacePath -Path $ProjectRoot
    $verifiedDatabaseContainer = $false
    $containerIds = Get-DockerOutput -Arguments @('ps', '--all', '--quiet', '--filter',
        "label=com.docker.compose.project=$ProjectName")
    if ($containerIds) {
        foreach ($containerId in ($containerIds -split "`n")) {
            $container = @(Get-DockerOutput -Arguments @('inspect', $containerId) |
                ConvertFrom-Json)[0]
            $workingDirectory = [string]$container.Config.Labels.'com.docker.compose.project.working_dir'
            if (-not $workingDirectory -or
                (Get-CanonicalWorkspacePath -Path $workingDirectory) -cne $expectedDirectory) {
                throw "Refusing to reset '$ProjectName': a container belongs to another directory."
            }
            $activeProfiles = @($container.Config.Env | Where-Object {
                $_ -match '^SPRING_PROFILES_ACTIVE=.*\b(prod|production)\b'
            })
            $productionArguments = @($container.Config.Cmd | Where-Object {
                $_ -match '--spring.profiles.active=.*\b(prod|production)\b'
            })
            if ($activeProfiles.Count -gt 0 -or $productionArguments.Count -gt 0) {
                throw 'Refusing to reset a project with a production-profile container.'
            }
            if ($container.Config.Labels.'com.docker.compose.service' -eq 'db') {
                $mounts = @($container.Mounts | Where-Object {
                    $_.Destination -eq '/var/lib/postgresql'
                })
                if ($mounts.Count -ne 1 -or $mounts[0].Type -ne 'volume' -or
                    $mounts[0].Name -ne $VolumeName) {
                    throw 'Refusing to reset a database mounted from an unexpected location.'
                }
                $verifiedDatabaseContainer = $true
            }
        }
    }

    $existingVolume = Get-DockerOutput -Arguments @('volume', 'ls', '--quiet', '--filter',
        "name=^${VolumeName}$")
    if ($existingVolume) {
        $volume = @(Get-DockerOutput -Arguments @('volume', 'inspect', $VolumeName) |
            ConvertFrom-Json)[0]
        if ($volume.Labels.'com.docker.compose.project' -ne $ProjectName -or
            $volume.Labels.'com.docker.compose.volume' -ne 'postgres_data') {
            throw 'Refusing to delete a PostgreSQL volume owned by another Compose project.'
        }
        $workspaceLabel = $volume.Labels.PSObject.Properties['org.unswsoc.workspace']
        if ($workspaceLabel) {
            if ([string]$workspaceLabel.Value -ne $WorkspaceId) {
                throw 'Refusing to delete a PostgreSQL volume owned by another workspace.'
            }
        } elseif (-not $verifiedDatabaseContainer) {
            # Legacy volumes require a matching database container to prove ownership.
            throw 'Refusing to delete an unmarked PostgreSQL volume without a verified workspace container.'
        }
        $mountingContainers = Get-DockerOutput -Arguments @('ps', '--all', '--quiet',
            '--filter', "volume=$VolumeName")
        if ($mountingContainers) {
            foreach ($containerId in ($mountingContainers -split "`n")) {
                $container = @(Get-DockerOutput -Arguments @('inspect', $containerId) |
                    ConvertFrom-Json)[0]
                if ($container.Config.Labels.'com.docker.compose.project' -ne $ProjectName) {
                    throw 'Refusing to delete a PostgreSQL volume used by another project.'
                }
            }
        }
    }
    return [bool]$existingVolume
}

function Wait-DockerMockReady {
    param([string[]]$ComposeArguments, [string]$Database, [string]$Username, [int]$Port)

    $sql = 'SELECT (SELECT count(*) FROM users), (SELECT count(*) FROM societies), ' +
        '(SELECT count(*) FROM memberships), (SELECT count(*) FROM roles), ' +
        '(SELECT count(*) FROM role_assignments), (SELECT count(*) FROM membership_applications), ' +
        '(SELECT count(*) FROM credential_verification_results), (SELECT count(*) FROM events), ' +
        '(SELECT count(*) FROM event_registrations), (SELECT count(*) FROM attendance_records), ' +
        '(SELECT count(*) FROM votes), (SELECT count(*) FROM vote_options), ' +
        '(SELECT count(*) FROM vote_ballots);'
    $deadline = (Get-Date).AddMinutes(3)
    while ((Get-Date) -lt $deadline) {
        $backendId = Get-DockerOutput -Arguments ($ComposeArguments + @('ps', '--all', '--quiet', 'backend'))
        if ($backendId) {
            $backend = @(Get-DockerOutput -Arguments @('inspect', $backendId) | ConvertFrom-Json)[0]
            if ($backend.State.Status -in @('exited', 'dead')) {
                Invoke-CheckedNative -Command 'docker' -Arguments ($ComposeArguments + @('logs', '--tail', '80', 'backend'))
                throw 'The backend stopped before mock data was ready.'
            }
        }
        $counts = Get-DockerOutput -Arguments ($ComposeArguments + @('exec', '--no-TTY', 'db',
            'psql', '-U', $Username, '-d', $Database, '-tAc', $sql)) -AllowFailure
        if ($counts -and $counts.Trim() -eq '4|3|3|3|5|2|7|2|3|2|2|4|3') {
            try {
                $response = Invoke-WebRequest -Uri "http://localhost:$Port/" -UseBasicParsing -TimeoutSec 3
                if ([int]$response.StatusCode -eq 200) { return }
            } catch {
                if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 401) { return }
            }
        }
        Start-Sleep -Seconds 2
    }
    Invoke-CheckedNative -Command 'docker' -Arguments ($ComposeArguments + @('logs', '--tail', '80', 'backend'))
    throw 'Timed out waiting for the backend and committed mock data.'
}

function Invoke-DockerMock {
    param([hashtable]$Settings)

    $canonicalDirectory = Get-CanonicalWorkspacePath -Path $ProjectRoot
    $hasher = [Security.Cryptography.SHA256]::Create()
    try {
        $digest = $hasher.ComputeHash([Text.Encoding]::UTF8.GetBytes($canonicalDirectory))
    } finally {
        $hasher.Dispose()
    }
    $workspaceId = ([BitConverter]::ToString($digest).Replace('-', '').ToLowerInvariant()).Substring(0, 12)
    $previousWorkspaceId = [Environment]::GetEnvironmentVariable('UNSWSOC_WORKSPACE_ID', 'Process')
    $env:UNSWSOC_WORKSPACE_ID = $workspaceId
    try {
        $files = @('compose.yaml', 'compose.mock.yaml')
        $baseArguments = Get-ComposeArguments -Files $files
        $config = Get-DockerOutput -Arguments ($baseArguments + @('config', '--format', 'json')) |
            ConvertFrom-Json
        $projectName = [string]$config.name
        $database = [string]$config.services.db.environment.POSTGRES_DB
        if (-not $projectName -or $projectName -match '(^|[-_])(prod|production)([-_]|$)' -or
            $database -notmatch '^unswsoc(?:_(?:dev|demo|mock|local_mock))?$') {
            throw 'Mock reset is restricted to the UNSWSoc development database and a development Compose project.'
        }
        $databaseMounts = @($config.services.db.volumes | Where-Object {
            $_.target -eq '/var/lib/postgresql'
        })
        if ($databaseMounts.Count -ne 1 -or $databaseMounts[0].type -ne 'volume' -or
            $databaseMounts[0].source -ne 'postgres_data') {
            throw 'Mock reset requires the existing postgres_data named volume.'
        }
        $volumeDefinition = $config.volumes.postgres_data
        if ($volumeDefinition.PSObject.Properties['external'] -and $volumeDefinition.external) {
            throw 'Mock reset cannot delete an external volume.'
        }
        $volumeName = [string]$volumeDefinition.name
        if (-not $volumeName) { throw 'Cannot resolve the PostgreSQL volume name.' }
        $volumeExists = Test-ComposeOwnership -ProjectName $projectName -VolumeName $volumeName -WorkspaceId $workspaceId
        $composeArguments = Get-ComposeArguments -ProjectName $projectName -Files $files

        Write-Host "Resetting development database '$database' in Compose project '$projectName'."
        Invoke-CheckedNative -Command 'docker' -Arguments ($composeArguments + @('down', '--remove-orphans'))
        if ($volumeExists) {
            Invoke-CheckedNative -Command 'docker' -Arguments @('volume', 'rm', $volumeName)
        }
        Invoke-CheckedNative -Command 'docker' -Arguments ($composeArguments + @('up', '--detach', '--build', 'db', 'backend'))
        $backendPort = @($config.services.backend.ports | Where-Object { $_.target -eq 8080 })[0].published
        Wait-DockerMockReady -ComposeArguments $composeArguments -Database $database `
            -Username ([string]$config.services.db.environment.POSTGRES_USER) -Port ([int]$backendPort)
        Write-Host "Mock data is ready. Backend: http://localhost:$backendPort"
        Write-Host "Swagger UI: http://localhost:$backendPort/swagger-ui/index.html"
    } finally {
        [Environment]::SetEnvironmentVariable('UNSWSOC_WORKSPACE_ID', $previousWorkspaceId, 'Process')
    }
}

function Invoke-DockerTests {
    param([hashtable]$Settings)

    # A fresh Compose project has no ports or connection to the demo database.
    $projectName = 'unswsoc-check-' + [Guid]::NewGuid().ToString('N')
    $composeArguments = Get-ComposeArguments -ProjectName $projectName -Files @('compose.test.yaml')
    Write-Host 'Running clean backend checks and all JUnit tests in an isolated PostgreSQL database.'
    try {
        Invoke-CheckedNative -Command 'docker' -Arguments ($composeArguments + @('up', '--build',
            '--abort-on-container-exit', '--exit-code-from', 'backend', '--attach', 'backend'))
    } finally {
        # Only this newly generated test project and its disposable volume are removed.
        Invoke-CheckedNative -Command 'docker' -Arguments ($composeArguments + @('down', '--volumes'))
    }
}
