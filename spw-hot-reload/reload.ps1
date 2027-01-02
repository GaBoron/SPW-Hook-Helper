param(
    [Parameter(Mandatory, Position=0)]
    [ValidatePattern('^[A-Za-z0-9_.-]+$')]
    [string]$Id,
    [string[]]$GradleArgs = @(),
    [string]$Task = 'plugin'
)
$ErrorActionPreference = 'Stop'

function Get-SpwPackages([string]$Directory) {
    if (Test-Path -LiteralPath $Directory -PathType Container) {
        Get-ChildItem -LiteralPath $Directory -File -Filter '*.spmod' |
            Where-Object { !($_.Attributes -band [IO.FileAttributes]::ReparsePoint) }
    }
}

function Get-SpwCandidate([IO.FileInfo]$Package, [string]$PluginId) {
    # Read the manifest and digest from the same open file.
    $stream = $Package.OpenRead()
    try {
        $zip = [IO.Compression.ZipArchive]::new($stream, [IO.Compression.ZipArchiveMode]::Read, $true)
        try {
            $entry = $zip.GetEntry('classes/META-INF/MANIFEST.MF')
            if (!$entry) { return }
            $reader = [IO.StreamReader]::new($entry.Open())
            try {
                # Unfold continuation lines in the main section only.
                $main = ($reader.ReadToEnd() -split '\r?\n\r?\n', 2)[0] -replace '\r?\n ', ''
                if ($main -notmatch '(?im)^Plugin-Id: ([^\r\n]+)' -or $Matches[1] -cne $PluginId) { return }
            } finally {
                $reader.Dispose()
            }
        } finally {
            $zip.Dispose()
        }
        $stream.Position = 0
        [pscustomobject]@{ Name = $Package.Name; Hash = (Get-FileHash -InputStream $stream -Algorithm SHA256).Hash }
    } finally {
        $stream.Dispose()
    }
}

$root = Join-Path $HOME '.spw-modkit'
$projects = Join-Path $root 'projects.txt'
$entries = @(Get-Content -LiteralPath $projects -Encoding UTF8 | Where-Object { $_.StartsWith("$Id=") })
if ($entries.Count -ne 1 -or $Id -eq 'spw-hot-reload') { throw "Expected one target for $Id" }
$directory = $entries[0].Substring($Id.Length + 1)
if (![IO.Path]::IsPathFullyQualified($directory) -or $directory -like '*.spmod' -or [IO.File]::Exists($directory)) {
    throw "Expected an absolute build directory for $Id in $projects"
}
$before = @{}
foreach ($package in Get-SpwPackages $directory) {
    $before[$package.Name] = $package.LastWriteTimeUtc.Ticks, $package.Length
}
if (Test-Path -LiteralPath './gradlew.bat') {
    & ./gradlew.bat $Task --rerun @GradleArgs
} else {
    & gradle $Task --rerun @GradleArgs
}
if ($LASTEXITCODE -ne 0) { throw "Gradle failed ($LASTEXITCODE). No update submitted." }
$candidates = @(foreach ($package in Get-SpwPackages $directory) {
    $old = $before[$package.Name]
    if ($old -and $old[0] -eq $package.LastWriteTimeUtc.Ticks -and $old[1] -eq $package.Length) { continue }
    Get-SpwCandidate $package $Id
})
if ($candidates.Count -ne 1) {
    throw "Expected one new or refreshed .spmod for $Id in $directory, found $($candidates.Count): $($candidates.Name -join ', ')"
}
$file = $candidates[0]
Write-Output "Selected $($file.Name)"
$token = [Guid]::NewGuid().ToString('N')
$base = Join-Path $root $token
[IO.File]::WriteAllLines("$base.tmp", [string[]]@($Id, $file.Name, $file.Hash))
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
