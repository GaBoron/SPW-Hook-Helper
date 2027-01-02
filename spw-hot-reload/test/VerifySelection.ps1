# Run the real script in an isolated session with a simulated Gradle task and inbox.
$ErrorActionPreference = 'Stop'
$testRoot = [IO.Directory]::CreateTempSubdirectory('spw-selection-').FullName
$inbox = [IO.Directory]::CreateDirectory((Join-Path $testRoot '.spw-modkit')).FullName
$output = Join-Path $testRoot 'build output'
[IO.File]::WriteAllText((Join-Path $inbox 'projects.txt'), "demo=$output")
$job = Start-ThreadJob -ArgumentList $testRoot, $output, "$PSScriptRoot/../reload.ps1" -ScriptBlock {
    param($sandbox, $outDir, $scriptPath)
    $ErrorActionPreference = 'Stop'
    Set-Variable -Name HOME -Value $sandbox -Force
    Set-Location -LiteralPath $sandbox

    function Write-TestPackage([string]$Name, [string]$PluginId) {
        [void][IO.Directory]::CreateDirectory($outDir)
        $path = Join-Path $outDir $Name
        $stream = [IO.File]::Create($path)
        $zip = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Create)
        try {
            $writer = [IO.StreamWriter]::new($zip.CreateEntry('classes/META-INF/MANIFEST.MF').Open())
            $writer.Write("Manifest-Version: 1.0`r`nPlugin-Id: $PluginId`r`n`r`n")
            $writer.Dispose()
        } finally {
            $zip.Dispose()
        }
    }

    function gradle {
        $global:LASTEXITCODE = 0
        switch ($args[0]) {
            'first' { Write-TestPackage 'old.spmod' 'demo' }
            'upgrade' {
                Write-TestPackage 'renamed-2.0.spmod' "de`r`n mo"
                Write-TestPackage 'different.spmod' 'Demo'
            }
            'repeat' { Write-TestPackage 'renamed-2.0.spmod' 'demo' }
            'unrelated' { Write-TestPackage 'other.spmod' 'other' }
            'ambiguous' {
                Write-TestPackage 'a.spmod' 'demo'
                Write-TestPackage 'b.spmod' 'demo'
            }
            'failed' {
                Write-TestPackage 'failed.spmod' 'demo'
                $global:LASTEXITCODE = 1
            }
        }
    }

    & $scriptPath demo -Task first
    [IO.File]::SetLastWriteTimeUtc((Join-Path $outDir 'old.spmod'), [DateTime]::UtcNow.AddDays(1))
    & $scriptPath demo -Task upgrade
    & $scriptPath demo -Task repeat
    foreach ($case in @{ unchanged = 'found 0'; unrelated = 'found 0'; ambiguous = 'found 2'; failed = 'Gradle failed' }.GetEnumerator()) {
        try {
            & $scriptPath demo -Task $case.Key
            throw "Unexpected success for $($case.Key)"
        } catch {
            if (!$_.Exception.Message.Contains($case.Value)) { throw }
        }
    }
}
try {
    $expected = [Collections.Generic.Queue[string]]::new()
    foreach ($name in 'old.spmod', 'renamed-2.0.spmod', 'renamed-2.0.spmod') { $expected.Enqueue($name) }
    $deadline = [DateTime]::UtcNow.AddSeconds(20)
    while ($job.State -in 'NotStarted', 'Running') {
        if ([DateTime]::UtcNow -gt $deadline) { throw 'Script test timed out' }
        foreach ($request in Get-ChildItem -LiteralPath $inbox -Filter '*.request') {
            $lines = [IO.File]::ReadAllLines($request.FullName)
            if ($lines.Count -ne 3 -or $lines[0] -cne 'demo' -or $lines[1] -cne $expected.Dequeue() -or
                    $lines[2] -notmatch '^[0-9a-f]{64}$') { throw "Unexpected request: $lines" }
            [IO.File]::WriteAllText($request.FullName, 'OK')
            [IO.File]::Move($request.FullName, [IO.Path]::ChangeExtension($request.FullName, 'result'))
        }
        Start-Sleep -Milliseconds 50
    }
    Receive-Job $job -ErrorAction Stop
    if ($expected.Count -ne 0) { throw 'Missing build request' }
} finally {
    Stop-Job $job
    Remove-Job $job
    Remove-Item -LiteralPath $testRoot -Recurse
}
