<#
.SYNOPSIS
Compares, on this machine, the two ways the Windows window can show a step of an edge drag.

.DESCRIPTION
"bound" commits a step's picture together with its size, through Windows 11's own resize
synchronization. "current" is the way the window does it now: the size first, the picture a
moment later. Both are dragged by the same recorded moves, turn about, so what else the machine
does falls on both alike. Every frame Windows composes is read back and judged against the
window's border: the picture slid, the desktop showed inside the window, or the picture was
drawn for another size.

It needs win32_resize_probe.exe beside it (the workflow's drag-compare-windows-x64 artifact) and
compiles nothing. Nothing is installed and nothing is sent anywhere: the logs and
drag-compare-summary.txt stay in this folder.

.PARAMETER Runs
How many times each drag runs each way. 3 unless given.

.PARAMETER Fast
One drag, once each way: what CI runs, so the script keeps working.

.PARAMETER Pictures
Also saves faulty frames as BMP files. They are pictures of the whole screen, and large.
#>
param(
    [int]$Runs = 3,
    [switch]$Fast,
    [switch]$Pictures
)

$ErrorActionPreference = 'Stop'
$out = $PSScriptRoot
$probe = Join-Path $out 'win32_resize_probe.exe'
if (-not (Test-Path $probe)) {
    Write-Host "win32_resize_probe.exe is not beside this script. Unzip the whole folder first."
    exit 2
}

$modes = @('drag-left', 'drag-bottomright', 'drag-mixed')
# 0 is the window as it is. 30 holds it that long between a step's size and its picture, which is
# what a slow frame does.
$stalls = @(0, 30)
if ($Fast) { $Runs = 1; $modes = @('drag-left'); $stalls = @(0) }
$ways = @(
    @{ Name = 'current'; Unbound = '1' },
    @{ Name = 'bound'; Unbound = '0' }
)

function Find([string[]]$lines, [string]$pattern) {
    foreach ($line in $lines) {
        $match = [regex]::Match($line, $pattern)
        if ($match.Success) { return $match }
    }
    return $null
}

$rows = @()
$reasons = @()
$unfinished = 0
$total = $Runs * $modes.Count * $stalls.Count * 2
$done = 0
for ($run = 1; $run -le $Runs; $run++) {
    foreach ($mode in $modes) {
        foreach ($stall in $stalls) {
            # The way that goes first changes with the run.
            $order = if ($run % 2 -eq 1) { $ways } else { @($ways[1], $ways[0]) }
            foreach ($way in $order) {
                $done++
                Write-Host ("drag compare: {0} of {1} ({2}, {3}, held {4} ms)" -f $done, $total, $mode, $way.Name, $stall)
                $name = "{0}-{1}-{2}-{3}" -f $way.Name, $stall, $mode, $run
                $log = Join-Path $out "compare-$name.log"
                $env:PROBE_UNBOUND = $way.Unbound
                $env:PROBE_STALL_MS = "$stall"
                $env:PROBE_SAVE = if ($Pictures) { Join-Path $out "pictures-$name" } else { $null }
                # Through cmd, so the probe's standard error is written to the log as text.
                cmd /c "`"$probe`" $mode > `"$log`" 2>&1"
                $lines = @(Get-Content $log)
                $verdict = Find $lines 'probe: verdict ([A-Z]+(?: [A-Z]+)?) \('
                $anchor = Find $lines 'probe: anchor \S+ judged (\d+) faulty (\d+) max shift (\d+) px'
                $see = Find $lines 'probe: see-through \S+ judged (\d+) faulty (\d+) max (\d+) px at the (\w+) \(see-through (\d+), frame of another size (\d+), size code unreadable (\d+)\)'
                $missed = Find $lines 'probe: verdict .* (\d+) missed by the capture'
                $follow = Find $lines 'probe: follow .*lag moves=\d+ px median (\d+) p95 (\d+) max (\d+)'
                if (-not $verdict -or -not $anchor) { $unfinished++ }
                $steps = 0; $ms = 0.0; $bound = 0
                foreach ($line in $lines) {
                    $pace = [regex]::Match($line, 'drag pace steps=(\d+) over ([0-9.]+) ms')
                    if ($pace.Success) {
                        $steps += [int]$pace.Groups[1].Value
                        $ms += [double]::Parse($pace.Groups[2].Value, [Globalization.CultureInfo]::InvariantCulture)
                    }
                    $held = [regex]::Match($line, 'drag steps bound to their size=(\d+) ')
                    if ($held.Success) { $bound += [int]$held.Groups[1].Value }
                    if ($way.Name -eq 'bound' -and $line -match 'dcomp: (drag steps not bound|no resize token)') { $reasons += $line }
                }
                # One frame can be counted by both judges, so the larger of the two is taken.
                $faulty = 0
                if ($anchor) { $faulty = [int]$anchor.Groups[2].Value }
                if ($see -and [int]$see.Groups[2].Value -gt $faulty) { $faulty = [int]$see.Groups[2].Value }
                $rows += [pscustomobject]@{
                    Way = $way.Name
                    HeldMs = $stall
                    Drag = $mode
                    Run = $run
                    Judged = if ($anchor) { [int]$anchor.Groups[1].Value } else { 0 }
                    Faulty = $faulty
                    Slid = if ($anchor) { [int]$anchor.Groups[2].Value } else { 0 }
                    WorstPx = if ($anchor) { [int]$anchor.Groups[3].Value } else { 0 }
                    OtherSize = if ($see) { [int]$see.Groups[6].Value } else { 0 }
                    Unreadable = if ($see) { [int]$see.Groups[7].Value } else { 0 }
                    Missed = if ($missed) { [int]$missed.Groups[1].Value } else { 0 }
                    Steps = $steps
                    DragMs = $ms
                    BoundSteps = $bound
                    LagMedianPx = if ($follow) { [int]$follow.Groups[1].Value } else { 0 }
                    Finished = [bool]($verdict -and $anchor)
                }
            }
        }
    }
}
$env:PROBE_UNBOUND = $null
$env:PROBE_STALL_MS = $null
$env:PROBE_SAVE = $null

$totals = foreach ($stall in $stalls) {
    foreach ($way in $ways) {
        $these = @($rows | Where-Object { $_.Way -eq $way.Name -and $_.HeldMs -eq $stall })
        $judged = ($these | Measure-Object Judged -Sum).Sum
        $faulty = ($these | Measure-Object Faulty -Sum).Sum
        $steps = ($these | Measure-Object Steps -Sum).Sum
        $ms = ($these | Measure-Object DragMs -Sum).Sum
        [pscustomobject]@{
            Way = $way.Name
            HeldMs = $stall
            Judged = $judged
            Faulty = $faulty
            FaultyPercent = if ($judged -gt 0) { '{0:0.0}' -f (100.0 * $faulty / $judged) } else { '-' }
            StepsPerSecond = if ($ms -gt 0) { '{0:0.0}' -f (1000.0 * $steps / $ms) } else { '-' }
            WorstPx = ($these | Measure-Object WorstPx -Maximum).Maximum
            Missed = ($these | Measure-Object Missed -Sum).Sum
            BoundSteps = ($these | Measure-Object BoundSteps -Sum).Sum
        }
    }
}

$gpus = (Get-CimInstance Win32_VideoController | ForEach-Object {
    "$($_.Name) ($($_.CurrentHorizontalResolution)x$($_.CurrentVerticalResolution) at $($_.CurrentRefreshRate) Hz)"
}) -join '; '
$version = Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Windows NT\CurrentVersion'
$boundSteps = ($rows | Where-Object { $_.Way -eq 'bound' } | Measure-Object BoundSteps -Sum).Sum
$strayed = ($rows | Where-Object { $_.Way -eq 'current' } | Measure-Object BoundSteps -Sum).Sum
$compared = $boundSteps -gt 0 -and $strayed -eq 0 -and $unfinished -eq 0
$notes = @()
if ($boundSteps -eq 0) { $notes += 'NOT COMPARED: this Windows committed no step with its size, so both rows are the current way.' }
if ($strayed -gt 0) { $notes += "NOT COMPARED: $strayed steps of the current way were bound." }
if ($unfinished -gt 0) { $notes += "NOT COMPARED: $unfinished runs did not finish or judged nothing; see their logs." }
$notes += @($reasons | Sort-Object -Unique)

$summary = Join-Path $out 'drag-compare-summary.txt'
$text = @(
    "windows-shared drag compare, $(Get-Date -Format 'yyyy-MM-dd HH:mm')",
    "Windows build $($version.CurrentBuildNumber).$($version.UBR) ($($version.DisplayVersion))",
    "GPU: $gpus",
    "Runs of each drag, each way: $Runs",
    '',
    'bound: a step''s picture and size committed together. current: the size first, then the picture.',
    'Faulty: frames whose picture did not match the window. HeldMs: a slow picture, made on purpose.',
    'Missed: frames the capture did not see, so nothing is known about them.',
    ''
) + $notes + @(
    ($totals | Format-Table -AutoSize | Out-String -Width 200),
    'Each run:',
    ($rows | Format-Table -AutoSize | Out-String -Width 240)
)
$text | Set-Content -Path $summary -Encoding utf8
Get-Content $summary
if (-not $compared) { exit 1 }
exit 0
