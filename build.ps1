param(
    [string]$HostHome = $env:SPW_HOME,
    [string]$JdkHome = $env:JAVA_HOME,
    [string]$PythonExe = '',
    [switch]$Standalone,
    [switch]$TestOnly
)

$ErrorActionPreference = 'Stop'

if (-not $JdkHome) {
    $jdkCandidates = @(
        'D:\Program Files (x86)\JDK-27',
        'C:\Program Files\Java\jdk-25'
    )
    foreach ($candidate in $jdkCandidates) {
        if (Test-Path "$candidate\bin\javac.exe") {
            $JdkHome = $candidate
            break
        }
    }
}

if (-not $JdkHome) {
    $candidates = @(
        Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue |
            Where-Object {
                $_.Name -like '*25*' -or $_.Name -like '*27*' -or ($TestOnly -and $_.Name -like '*21*')
            } |
            Sort-Object Name -Descending
    )
    if ($candidates.Count) {
        $JdkHome = $candidates[0].FullName
    }
}

if (-not $JdkHome -or -not (Test-Path "$JdkHome\bin\javac.exe")) {
    throw 'Set JAVA_HOME or -JdkHome to JDK 25+ (JDK 21 is allowed for -TestOnly).'
}

if (-not $HostHome -and -not $Standalone -and -not $TestOnly) {
    $spwCandidates = @(
        'D:\Program Files (x86)\Steam\steamapps\common\Salt Player for Windows',
        'C:\Program Files (x86)\Steam\steamapps\common\Salt Player for Windows'
    )
    foreach ($candidate in $spwCandidates) {
        if (Test-Path "$candidate\app\ffmpeg-x64.dll") {
            $HostHome = $candidate
            break
        }
    }
}

if (-not $PythonExe) {
    $pyCmd = Get-Command python -ErrorAction SilentlyContinue
    if ($pyCmd) {
        $PythonExe = $pyCmd.Source
    } elseif (Test-Path "$env:LOCALAPPDATA\Python\pythoncore-3.15-64\python.exe") {
        $PythonExe = "$env:LOCALAPPDATA\Python\pythoncore-3.15-64\python.exe"
    } else {
        $PythonExe = 'python'
    }
}

$buildArgs = @("$PSScriptRoot\tools\build.py", '--jdk', $JdkHome)

if ($Standalone) {
    $buildArgs += '--standalone'
} elseif ($HostHome) {
    $buildArgs += @('--host', $HostHome)
}

if ($TestOnly) {
    $buildArgs += '--test-only'
}

& $PythonExe @buildArgs

if ($LASTEXITCODE -ne 0) {
    throw "Build failed: $LASTEXITCODE"
}
