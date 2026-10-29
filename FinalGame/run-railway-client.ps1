$ErrorActionPreference = 'Stop'
$configPath = Join-Path $PSScriptRoot '.env.railway.ps1'
if (Test-Path -LiteralPath $configPath) { . $configPath }
foreach ($name in @('NETWORK_GAME_HOST', 'NETWORK_GAME_PORT', 'NETWORK_GAME_SERVER_FINGERPRINT')) {
    if ([string]::IsNullOrWhiteSpace([Environment]::GetEnvironmentVariable($name))) {
        throw "Set $name in the environment or FinalGame/.env.railway.ps1 before starting."
    }
}
& (Join-Path $PSScriptRoot 'run.ps1') -Mode client
