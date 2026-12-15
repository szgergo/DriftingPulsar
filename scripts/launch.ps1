$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$session = 'driftingpulsar-4173'
$image = 'driftingpulsar:local'
$verb = $args[0]
if ($verb -eq 'install') {
    Write-Output "Add $root to your user PATH, then open a new terminal."
    exit 0
}
if (!(Get-Command docker -ErrorAction SilentlyContinue)) { throw 'Docker is required to play.' }
docker info | Out-Null
if ($LASTEXITCODE) { throw 'Start Docker with Linux containers, then retry.' }

$active = docker ps --filter "name=^/$session$" --format '{{.ID}}'
if ($LASTEXITCODE) { exit $LASTEXITCODE }
if ($active) {
    if ($verb -eq 'connect') { throw 'Port 4173 is busy. Check for an existing server.' }
    $image = docker inspect --type container -f '{{.Image}}' $active
} elseif ($verb -in @('status', 'reset', 'sync', 'scan', 'watch')) {
    throw 'Start driftingpulsar connect first and leave it running.'
} elseif ($env:DRIFTINGPULSAR_OFFLINE -eq '1') {
    docker image inspect $image | Out-Null
    if ($LASTEXITCODE) { throw 'Build the game online first.' }
} else {
    [Console]::Error.WriteLine('Preparing Drifting Pulsar in Docker...')
    $image = docker build -q -t $image $root
}
if ($LASTEXITCODE) { exit $LASTEXITCODE }

$options = @('run', '--rm', '--init')
if (![Console]::IsInputRedirected -and ![Console]::IsOutputRedirected) { $options += '-it' }
if ($verb -in @('init', 'watch', 'run') -or ($verb -eq 'connect' -and $args -contains '--watch')) {
    $folder = (Get-Location).Path
    if ($verb -in @('watch', 'run') -and $args.Length -gt 1) {
        $file = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($args[1])
        $folder = Split-Path -Parent $file
        $args = @($verb, (Split-Path -Leaf $file))
    }
    $displayFolder = $folder.Replace('\', '/')
    $options += @('--mount', "type=bind,src=$folder,dst=/missions", '-e', "PULSAR_FOLDER=$displayFolder/")
}
$browser = $null
if ($verb -eq 'connect') {
    $options += @('--name', $session, '-p', '127.0.0.1:4173:4173')
    if ($args -notcontains '--no-open') {
        $browser = Start-Job -ArgumentList $session -ScriptBlock {
            param($name)
            for ($i = 0; $i -lt 10; $i++) {
                Start-Sleep -Seconds 1
                if (docker logs $name 2>$null | Select-String 'Alternative address:') {
                    Start-Process 'http://driftingpulsar.localhost:4173/mothership'
                    return
                }
            }
        }
    }
} elseif ($active) {
    $options += @('--network', "container:$session")
} else {
    $options += @('--network', 'none')
}
try {
    docker @options $image @args
    exit $LASTEXITCODE
} finally {
    if ($browser) { Remove-Job $browser -Force }
}
