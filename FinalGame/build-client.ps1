param(
    [string]$JdkHome,
    [string]$OutputDirectory = (Join-Path $PSScriptRoot 'build/client-artifact'),
    [ValidatePattern('\A[a-f0-9]{40}\z')]
    [string]$Commit
)
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'build-common.ps1')

if (!$Commit) {
    $Commit = & git -C $PSScriptRoot rev-parse HEAD
    if ($LASTEXITCODE -ne 0) { throw 'Could not identify the client build commit.' }
}
$jdk = Resolve-GameJdk -JdkHome $JdkHome -RequiredTools @('javac', 'jar', 'jdeps')
$work = New-GameBuildDirectory -ProjectRoot $PSScriptRoot -Purpose 'client-jar'
$classes = Join-Path $work 'classes'
$jar = Join-Path $work 'network-game.jar'
Invoke-GameCompile -JdkHome $jdk -ProjectRoot $PSScriptRoot -OutputPath $classes
New-GameClientJar -JdkHome $jdk -ClassesPath $classes -JarPath $jar -StagingPath (Join-Path $work 'client')

New-Item -ItemType Directory -Path $OutputDirectory -Force | Out-Null
Copy-Item -LiteralPath $jar -Destination $OutputDirectory -Force
$hash = (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash.ToLowerInvariant()
@("commit=$Commit", "sha256=$hash") | Set-Content -LiteralPath (Join-Path $OutputDirectory 'client-build.properties') -Encoding ASCII
Write-Output "Client artifact: $OutputDirectory ($Commit)"
