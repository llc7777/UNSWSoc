# Local commands never use Docker or the shared demo database.
function Invoke-LocalNativeCapture {
    param([string]$Command, [string[]]$Arguments)

    $nativeCommand = Get-Command -Name $Command -CommandType Application -ErrorAction Stop |
        Select-Object -First 1
    $previousPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $global:LASTEXITCODE = 0
        $output = & $nativeCommand.Source @Arguments 2>&1
        $result = $global:LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousPreference
    }
    $text = ($output | ForEach-Object { $_.ToString() }) -join "`n"
    if ($result -ne 0) {
        throw "Command failed with exit code ${result}: $text"
    }
    return $text.Trim()
}

function Get-LocalJava {
    $javaBinary = if (Test-WindowsPlatform) { 'java.exe' } else { 'java' }
    $javacBinary = if (Test-WindowsPlatform) { 'javac.exe' } else { 'javac' }
    $candidates = @()
    if ($env:JAVA_HOME) {
        $candidates += Join-Path (Join-Path $env:JAVA_HOME 'bin') $javaBinary
    } else {
        $command = Get-Command java -CommandType Application -ErrorAction SilentlyContinue |
            Select-Object -First 1
        if ($command) { $candidates += $command.Source }
        if (-not (Test-WindowsPlatform) -and (Test-Path -LiteralPath '/usr/libexec/java_home')) {
            try {
                $macJavaHome = Invoke-LocalNativeCapture -Command '/usr/libexec/java_home' -Arguments @('-v', '21')
                $candidates += Join-Path $macJavaHome 'bin/java'
            } catch {
                # Homebrew JDKs may be available without macOS Java registration.
            }
        }
        if (-not (Test-WindowsPlatform)) {
            $candidates += @('/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java',
                '/usr/local/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home/bin/java')
        }
        $toolsPath = Join-Path $ProjectRoot '.local-tools/jdk21'
        if (Test-Path -LiteralPath $toolsPath) {
            $candidates += Get-ChildItem -LiteralPath $toolsPath -Directory |
                ForEach-Object { Join-Path (Join-Path $_.FullName 'bin') $javaBinary }
        }
    }
    foreach ($candidate in $candidates) {
        if (-not (Test-Path -LiteralPath $candidate)) { continue }
        try {
            $details = Invoke-LocalNativeCapture -Command $candidate -Arguments @('-XshowSettings:properties', '-version')
        } catch {
            if ($env:JAVA_HOME) { throw }
            continue
        }
        if ($details -match '(?m)^\s*java\.specification\.version\s*=\s*21\s*$') {
            $javaHome = Split-Path -Parent (Split-Path -Parent $candidate)
            if ($details -match '(?m)^\s*java\.home\s*=\s*(.+)$') {
                $reportedHome = $Matches[1].Trim()
                if ((Test-Path -LiteralPath (Join-Path (Join-Path $reportedHome 'bin') $javacBinary)) -and
                    (Test-Path -LiteralPath (Join-Path (Join-Path $reportedHome 'bin') $javaBinary))) {
                    # macOS /usr/bin/java and javac are launchers, not the actual JDK.
                    $javaHome = $reportedHome
                }
            }
            if ((Test-Path -LiteralPath (Join-Path (Join-Path $javaHome 'bin') $javacBinary)) -and
                ((Test-WindowsPlatform) -or $javaHome -ne '/usr')) {
                return @{ Command = (Join-Path (Join-Path $javaHome 'bin') $javaBinary); Home = $javaHome }
            }
        }
    }
    throw 'Local commands require Java 21. Set JAVA_HOME to your Java 21 JDK.'
}

function Get-LocalDatabaseSettings {
    param($Settings)

    $dbHost = [string]$Settings['LOCAL_DB_HOST']
    if ($dbHost -notin @('localhost', '127.0.0.1', '::1')) {
        throw 'LOCAL_DB_HOST must be localhost, 127.0.0.1, or ::1. Remote databases are not allowed.'
    }
    $dbPort = 0
    if (-not [int]::TryParse([string]$Settings['LOCAL_DB_PORT'], [ref]$dbPort) -or
        $dbPort -lt 1 -or $dbPort -gt 65535) {
        throw 'LOCAL_DB_PORT must be a valid TCP port.'
    }
    if ([string]$Settings['LOCAL_MOCK_DB'] -cne 'unswsoc_local_mock') {
        throw 'LOCAL_MOCK_DB must be unswsoc_local_mock. Other databases cannot be reset.'
    }
    if (-not $Settings['LOCAL_DB_USER'] -or -not $Settings['LOCAL_DB_PASSWORD']) {
        throw 'Set LOCAL_DB_USER and LOCAL_DB_PASSWORD in your private .env.'
    }
    $psqlCommand = Get-Command psql -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    $psqlCandidates = @()
    if ($psqlCommand) { $psqlCandidates += $psqlCommand.Source }
    if (Test-WindowsPlatform) {
        $psqlCandidates += Join-Path $env:ProgramFiles 'PostgreSQL/18/bin/psql.exe'
    } else {
        $psqlCandidates += @('/opt/homebrew/opt/postgresql@18/bin/psql',
            '/usr/local/opt/postgresql@18/bin/psql')
    }
    $psql = $null
    foreach ($candidate in $psqlCandidates) {
        if (-not (Test-Path -LiteralPath $candidate)) { continue }
        $clientVersion = Invoke-LocalNativeCapture -Command $candidate -Arguments @('--version')
        if ($clientVersion -match 'PostgreSQL\) 18\.') { $psql = $candidate; break }
    }
    if (-not $psql) { throw 'Local commands require PostgreSQL 18 and its psql client.' }
    return @{
        Host = $dbHost; Port = $dbPort; User = [string]$Settings['LOCAL_DB_USER']
        Password = [string]$Settings['LOCAL_DB_PASSWORD']; Psql = $psql
    }
}

function Invoke-LocalPsql {
    param($Database, [string]$Sql, [string]$DatabaseName = 'postgres')

    $previousPassword = $env:PGPASSWORD
    $previousTimeout = $env:PGCONNECT_TIMEOUT
    try {
        $env:PGPASSWORD = $Database.Password
        $env:PGCONNECT_TIMEOUT = '10'
        return Invoke-LocalNativeCapture -Command $Database.Psql -Arguments @(
            '-X', '--no-password', '-h', $Database.Host, '-p', [string]$Database.Port,
            '-U', $Database.User, '-d', $DatabaseName, '-v', 'ON_ERROR_STOP=1',
            '--tuples-only', '--no-align', '--command', $Sql
        )
    } finally {
        $env:PGPASSWORD = $previousPassword
        $env:PGCONNECT_TIMEOUT = $previousTimeout
    }
}

function Assert-LocalPostgres {
    param($Database)

    $version = Invoke-LocalPsql -Database $Database -Sql 'SHOW server_version_num;'
    if ($version -notmatch '^18[0-9]{4}$') {
        throw 'The local PostgreSQL server must be version 18.'
    }
}

function Get-LocalEnvironmentSnapshot {
    $snapshot = @{}
    foreach ($name in @('JAVA_HOME', 'SPRING_DATASOURCE_URL', 'SPRING_DATASOURCE_USERNAME',
            'SPRING_DATASOURCE_PASSWORD', 'SPRING_PROFILES_ACTIVE', 'SPRING_JPA_HIBERNATE_DDL_AUTO',
            'APP_SEED_ENABLED', 'SERVER_PORT')) {
        $snapshot[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
    }
    return $snapshot
}

function Restore-LocalEnvironment {
    param($Snapshot)
    foreach ($name in $Snapshot.Keys) {
        [Environment]::SetEnvironmentVariable($name, $Snapshot[$name], 'Process')
    }
}

function Set-LocalApplicationEnvironment {
    param($Database, [string]$DatabaseName, [bool]$Seed)

    $jdbcHost = if ($Database.Host -eq '::1') { '[::1]' } else { $Database.Host }
    $env:SPRING_DATASOURCE_URL = "jdbc:postgresql://${jdbcHost}:$($Database.Port)/$DatabaseName"
    $env:SPRING_DATASOURCE_USERNAME = $Database.User
    $env:SPRING_DATASOURCE_PASSWORD = $Database.Password
    $env:SPRING_PROFILES_ACTIVE = if ($Seed) { 'dev' } else { 'test' }
    $env:SPRING_JPA_HIBERNATE_DDL_AUTO = 'update'
    $env:APP_SEED_ENABLED = if ($Seed) { 'true' } else { 'false' }
}

function Assert-LocalBackendPort {
    param([int]$Port)
    $listener = New-Object Net.Sockets.TcpListener([Net.IPAddress]::Any, $Port)
    try { $listener.Start() } catch {
        throw "Port $Port is occupied by another process. The database has not been reset."
    } finally { $listener.Stop() }
}

function Invoke-LocalGradle {
    param([string[]]$Arguments)

    $wrapper = Join-Path $ProjectRoot $(if (Test-WindowsPlatform) { 'backend/gradlew.bat' } else { 'backend/gradlew' })
    if (-not (Test-Path -LiteralPath $wrapper)) { throw 'The backend Gradle wrapper is missing.' }
    if (Test-WindowsPlatform) {
        Invoke-CheckedNative -Command $wrapper -Arguments $Arguments
    } else {
        # Running the wrapper through sh does not require an executable Git file mode.
        Invoke-CheckedNative -Command '/bin/sh' -Arguments (@($wrapper) + $Arguments)
    }
}

function Get-LocalProcessIdentity {
    param([int]$ProcessId)

    if (Test-WindowsPlatform) {
        $process = Get-CimInstance Win32_Process -Filter "ProcessId = $ProcessId"
        if (-not $process) { return $null }
        return @{ Name = $process.Name; CommandLine = $process.CommandLine }
    }
    if (-not (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)) { return $null }
    try {
        $name = Invoke-LocalNativeCapture -Command '/bin/ps' -Arguments @('-ww', '-p', [string]$ProcessId, '-o', 'comm=')
        $commandLine = Invoke-LocalNativeCapture -Command '/bin/ps' -Arguments @('-ww', '-p', [string]$ProcessId, '-o', 'args=')
    } catch {
        if (-not (Get-Process -Id $ProcessId -ErrorAction SilentlyContinue)) { return $null }
        throw
    }
    return @{ Name = [IO.Path]::GetFileName($name.Trim()); CommandLine = $commandLine }
}

function Get-LocalManagedProcess {
    param([string]$PidFile, [string]$WorkspaceHash)

    if (-not (Test-Path -LiteralPath $PidFile)) { return $null }
    $record = Get-Content -LiteralPath $PidFile -Raw | ConvertFrom-Json
    $runtimeJar = Get-CanonicalWorkspacePath -Path (Join-Path $ProjectRoot '.local-tools/backend-local/backend.jar')
    $recordJar = Get-CanonicalWorkspacePath -Path ([string]$record.jar)
    if ($record.workspace -cne $WorkspaceHash -or [int]$record.pid -lt 1 -or
        $recordJar -cne $runtimeJar) {
        throw 'Refusing to use an invalid or foreign local backend PID file.'
    }
    $process = Get-LocalProcessIdentity -ProcessId ([int]$record.pid)
    if (-not $process) { return $null }
    $javaName = if (Test-WindowsPlatform) { 'java.exe' } else { 'java' }
    $pathComparison = if (Test-WindowsPlatform) { [StringComparison]::OrdinalIgnoreCase } else { [StringComparison]::Ordinal }
    $markerPattern = '(?:^|\s)' + [Regex]::Escape("-Dunswsoc.workspace=$WorkspaceHash") + '(?:\s|$)'
    if ($process.Name -ine $javaName -or $process.CommandLine -notmatch $markerPattern -or
        $process.CommandLine.IndexOf([string]$record.jar, $pathComparison) -lt 0) {
        throw 'Refusing to stop a process that is not this workspace''s managed local backend.'
    }
    return $record
}

function Stop-LocalManagedProcess {
    param([string]$PidFile, [string]$WorkspaceHash)

    $record = Get-LocalManagedProcess -PidFile $PidFile -WorkspaceHash $WorkspaceHash
    if ($record) {
        Stop-Process -Id ([int]$record.pid) -Force
        $deadline = [DateTime]::UtcNow.AddSeconds(15)
        while (Get-Process -Id ([int]$record.pid) -ErrorAction SilentlyContinue) {
            if ([DateTime]::UtcNow -ge $deadline) { throw 'The managed local backend did not stop.' }
            Start-Sleep -Milliseconds 200
        }
    }
}

function Start-LocalBackendProcess {
    param([string]$JavaCommand, [string[]]$Arguments, [string]$Directory, [string]$Stdout, [string]$Stderr)

    if (Test-WindowsPlatform) {
        $quotedArguments = @($Arguments | ForEach-Object {
            if ($_ -match '\s') { '"' + $_ + '"' } else { $_ }
        })
        return Start-Process -FilePath $JavaCommand -ArgumentList $quotedArguments -WorkingDirectory $Directory `
            -WindowStyle Hidden -RedirectStandardOutput $Stdout -RedirectStandardError $Stderr -PassThru
    }

    # Pass separate argv tokens; only this fixed launcher text is interpreted by sh.
    $startInfo = New-Object Diagnostics.ProcessStartInfo
    $startInfo.FileName = '/bin/sh'
    $startInfo.UseShellExecute = $false
    $startInfo.WorkingDirectory = $Directory
    $startInfo.Environment['UNSWSOC_LOCAL_STDOUT'] = $Stdout
    $startInfo.Environment['UNSWSOC_LOCAL_STDERR'] = $Stderr
    $startInfo.ArgumentList.Add('-c')
    $startInfo.ArgumentList.Add('exec /usr/bin/nohup "$@" > "$UNSWSOC_LOCAL_STDOUT" 2> "$UNSWSOC_LOCAL_STDERR" < /dev/null')
    $startInfo.ArgumentList.Add('unswsoc-local')
    $startInfo.ArgumentList.Add($JavaCommand)
    foreach ($argument in $Arguments) { $startInfo.ArgumentList.Add($argument) }
    return [Diagnostics.Process]::Start($startInfo)
}

function Wait-LocalMockReady {
    param($Database, [string]$DatabaseName, $Process, [int]$Port, [string]$Stdout, [string]$Stderr)

    $deadline = [DateTime]::UtcNow.AddSeconds(120)
    $seedSql = @'
SELECT ((SELECT count(*) FROM users) = 4
    AND (SELECT count(*) FROM societies) = 3
    AND (SELECT count(*) FROM memberships) = 3
    AND (SELECT count(*) FROM roles) = 3
    AND (SELECT count(*) FROM role_assignments) = 5
    AND (SELECT count(*) FROM membership_applications) = 2
    AND (SELECT count(*) FROM credential_verification_results) = 7
    AND (SELECT count(*) FROM events) = 2
    AND (SELECT count(*) FROM event_registrations) = 3
    AND (SELECT count(*) FROM attendance_records) = 2
    AND (SELECT count(*) FROM votes) = 2
    AND (SELECT count(*) FROM vote_options) = 4
    AND (SELECT count(*) FROM vote_ballots) = 3)::int;
'@
    while ([DateTime]::UtcNow -lt $deadline) {
        $Process.Refresh()
        if ($Process.HasExited) { break }
        try {
            $seeded = Invoke-LocalPsql -Database $Database -DatabaseName $DatabaseName -Sql $seedSql
            if ($seeded -eq '1') {
                $response = Invoke-WebRequest -UseBasicParsing -Uri "http://localhost:$Port/v3/api-docs" -TimeoutSec 2
                if ($response.StatusCode -eq 200) { return }
            }
        } catch {
            # Hibernate and the seeder may still be starting.
        }
        Start-Sleep -Seconds 1
    }
    foreach ($log in @($Stdout, $Stderr)) {
        if (Test-Path -LiteralPath $log) { Get-Content -LiteralPath $log -Tail 25 | Write-Host }
    }
    throw 'Local backend did not become ready with the expected mock data within 120 seconds.'
}

function Invoke-LocalMock {
    param($Settings)

    $java = Get-LocalJava
    $database = Get-LocalDatabaseSettings -Settings $Settings
    Assert-LocalPostgres -Database $database
    if (-not (Test-WindowsPlatform)) {
        foreach ($command in @('/bin/sh', '/bin/ps', '/usr/bin/nohup')) {
            if (-not (Test-Path -LiteralPath $command)) { throw "Local mock startup requires $command." }
        }
    }
    $backendPort = 0
    if (-not [int]::TryParse([string]$Settings['LOCAL_BACKEND_PORT'], [ref]$backendPort) -or
        $backendPort -lt 1 -or $backendPort -gt 65535) {
        throw 'LOCAL_BACKEND_PORT must be a valid TCP port.'
    }
    $databaseName = 'unswsoc_local_mock'
    $hashAlgorithm = [Security.Cryptography.SHA256]::Create()
    try {
        $hashRoot = Get-CanonicalWorkspacePath -Path $ProjectRoot
        # Preserve ownership markers created by the original Windows command.
        if (Test-WindowsPlatform) { $hashRoot = $hashRoot.Replace('/', '\') }
        $rootBytes = [Text.Encoding]::UTF8.GetBytes($hashRoot)
        $workspaceHash = ([BitConverter]::ToString($hashAlgorithm.ComputeHash($rootBytes))).Replace('-', '').Substring(0, 12)
    } finally { $hashAlgorithm.Dispose() }
    $marker = "UNSWSoc local mock $workspaceHash"
    $runtimeDirectory = [IO.Path]::GetFullPath((Join-Path $ProjectRoot '.local-tools/backend-local'))
    $rootPrefix = (Get-CanonicalWorkspacePath -Path $ProjectRoot) + '/'
    if (-not (Get-CanonicalWorkspacePath -Path $runtimeDirectory).StartsWith($rootPrefix, [StringComparison]::Ordinal)) {
        throw 'Local runtime files must stay inside the project workspace.'
    }
    $pidFile = Join-Path $runtimeDirectory 'server.json'
    $managedProcess = Get-LocalManagedProcess -PidFile $pidFile -WorkspaceHash $workspaceHash
    if (-not $managedProcess -or [int]$managedProcess.port -ne $backendPort) {
        Assert-LocalBackendPort -Port $backendPort
    }
    $exists = Invoke-LocalPsql -Database $database -Sql "SELECT count(*) FROM pg_database WHERE datname = '$databaseName';"
    if ($exists -eq '1') {
        $existingMarker = Invoke-LocalPsql -Database $database -Sql "SELECT coalesce(shobj_description(oid, 'pg_database'), '') FROM pg_database WHERE datname = '$databaseName';"
        $ownerMatches = Invoke-LocalPsql -Database $database -Sql "SELECT (datdba = (SELECT oid FROM pg_roles WHERE rolname = current_user))::int FROM pg_database WHERE datname = '$databaseName';"
        if ($existingMarker -cne $marker -or $ownerMatches -ne '1') {
            throw 'Refusing to reset an existing unswsoc_local_mock database that is not managed by this workspace and DB user.'
        }
    }

    $snapshot = Get-LocalEnvironmentSnapshot
    Push-Location -LiteralPath (Join-Path $ProjectRoot 'backend')
    try {
        $env:JAVA_HOME = $java.Home
        # Finish compilation before deleting the managed mock database.
        Invoke-LocalGradle -Arguments @('--no-daemon', 'bootJar')
        $jars = @(Get-ChildItem -LiteralPath './build/libs' -Filter '*.jar' |
            Where-Object { $_.Name -notlike '*-plain.jar' })
        if ($jars.Count -ne 1) { throw 'Expected one Spring Boot executable JAR in backend/build/libs.' }
        Stop-LocalManagedProcess -PidFile $pidFile -WorkspaceHash $workspaceHash
        Assert-LocalBackendPort -Port $backendPort
        if ($exists -eq '1') {
            $null = Invoke-LocalPsql -Database $database -Sql "DROP DATABASE $databaseName WITH (FORCE);"
        }
        $null = Invoke-LocalPsql -Database $database -Sql "CREATE DATABASE $databaseName;"
        $null = Invoke-LocalPsql -Database $database -Sql "COMMENT ON DATABASE $databaseName IS '$marker';"
        Set-LocalApplicationEnvironment -Database $database -DatabaseName $databaseName -Seed $true
        $env:SERVER_PORT = [string]$backendPort
        $null = New-Item -ItemType Directory -Path $runtimeDirectory -Force
        # A private runtime copy lets tests clean backend/build while this server runs.
        $runtimeJar = Join-Path $runtimeDirectory 'backend.jar'
        Copy-Item -LiteralPath $jars[0].FullName -Destination $runtimeJar -Force
        $stdout = Join-Path $runtimeDirectory 'server.log'
        $stderr = Join-Path $runtimeDirectory 'server-error.log'
        $arguments = @("-Dunswsoc.workspace=$workspaceHash", '-jar', $runtimeJar,
            '--spring.profiles.active=dev', '--app.seed.enabled=true',
            '--spring.jpa.hibernate.ddl-auto=update', "--server.port=$backendPort")
        Write-Host 'Starting local backend and waiting for the mock data and API documentation.'
        $server = Start-LocalBackendProcess -JavaCommand $java.Command -Arguments $arguments `
            -Directory (Get-Location).Path -Stdout $stdout -Stderr $stderr
        @{ pid = $server.Id; workspace = $workspaceHash; jar = $runtimeJar; port = $backendPort } |
            ConvertTo-Json | Set-Content -LiteralPath $pidFile -Encoding UTF8
        try {
            Wait-LocalMockReady -Database $database -DatabaseName $databaseName -Process $server `
                -Port $backendPort -Stdout $stdout -Stderr $stderr
        } catch {
            Stop-LocalManagedProcess -PidFile $pidFile -WorkspaceHash $workspaceHash
            throw
        }
        Write-Host "Mock backend ready: http://localhost:$backendPort"
        Write-Host "Swagger UI: http://localhost:$backendPort/swagger-ui/index.html"
        Write-Host "Startup log: $stdout"
    } finally {
        Pop-Location
        Restore-LocalEnvironment -Snapshot $snapshot
    }
}

function Invoke-LocalTests {
    param($Settings)

    $java = Get-LocalJava
    $database = Get-LocalDatabaseSettings -Settings $Settings
    Assert-LocalPostgres -Database $database
    $databaseName = 'unswsoc_test_' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
    $created = $false
    $snapshot = Get-LocalEnvironmentSnapshot
    Push-Location -LiteralPath (Join-Path $ProjectRoot 'backend')
    try {
        $env:JAVA_HOME = $java.Home
        $null = Invoke-LocalPsql -Database $database -Sql "CREATE DATABASE $databaseName;"
        $created = $true
        Set-LocalApplicationEnvironment -Database $database -DatabaseName $databaseName -Seed $false
        Write-Host "Running backend checks against isolated PostgreSQL database $databaseName."
        Invoke-LocalGradle -Arguments @('--no-daemon', 'clean', 'check', 'build')
    } finally {
        try {
            if ($created) {
                $null = Invoke-LocalPsql -Database $database -Sql "DROP DATABASE $databaseName WITH (FORCE);"
            }
        } finally {
            Pop-Location
            Restore-LocalEnvironment -Snapshot $snapshot
        }
    }
}
