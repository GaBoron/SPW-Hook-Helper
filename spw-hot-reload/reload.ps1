param(
    [Parameter(Mandatory, Position=0)]
    [ValidatePattern('^[A-Za-z0-9_.-]+$')]
    [string]$Id,
    [string[]]$GradleArgs = @(),
    [string]$Task = 'plugin'
)
$ErrorActionPreference = 'Stop'
$root = Join-Path $HOME '.spw-modkit'
$projects = Join-Path $root 'projects.txt'
$entries = @(Get-Content -LiteralPath $projects -Encoding UTF8 | Where-Object { $_.StartsWith("$Id=") })
if ($entries.Count -ne 1 -or $Id -eq 'spw-hot-reload') { throw "Expected one target for $Id" }
$file = $entries[0].Substring($Id.Length + 1)
if (![IO.Path]::IsPathFullyQualified($file) -or !$file.EndsWith('.spmod')) {
    throw "Expected an absolute .spmod path for $Id"
}
$before = [IO.File]::GetLastWriteTimeUtc($file)
if (Test-Path -LiteralPath './gradlew.bat') {
    & ./gradlew.bat $Task --rerun @GradleArgs
} else {
    & gradle $Task --rerun @GradleArgs
}
if ($LASTEXITCODE -ne 0) { throw "Gradle failed ($LASTEXITCODE). No update submitted." }
if (!(Test-Path -LiteralPath $file -PathType Leaf) -or [IO.File]::GetLastWriteTimeUtc($file) -eq $before) {
    throw "Build did not refresh $file"
}
$token = [Guid]::NewGuid().ToString('N')
$base = Join-Path $root $token
$hash = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash
[IO.File]::WriteAllLines("$base.tmp", [string[]]@($Id, $hash))
[IO.File]::Move("$base.tmp", "$base.request")
$deadline = [DateTime]::UtcNow.AddSeconds(90)
while (![IO.File]::Exists("$base.result")) {
    if ([DateTime]::UtcNow -gt $deadline) {
        if ([IO.File]::Exists("$base.request")) { Remove-Item -LiteralPath "$base.request" }
        throw "No reply. Check SPW Hot Reload and plugin state before retrying. Request $token"
    }
    Start-Sleep -Milliseconds 250
}
$result = [IO.File]::ReadAllText("$base.result")
Remove-Item -LiteralPath "$base.result"
if ($result -ne 'OK') { throw $result }
Write-Output "Reloaded $Id"
