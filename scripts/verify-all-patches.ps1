<#
.SYNOPSIS
    Apply every patch in the bundle and reject partial or unsuccessful output.

.DESCRIPTION
    The per-patch check with --exclusive answers one patch at a time. This applies all of
    them in a single run and validates the desktop CLI process, result report, patch names,
    target version and saved APK. A result file can be written from a finally block after a
    failed compile, so a zero failed-patch count is not enough to call the run successful.

    The bundle declares one compatible version, and the CLI refuses any other APK unless it is
    told to go ahead with -f. -Force does that for a retained newer build: the stock APK's own
    version is read with aapt2 and the result is held to that instead of the catalog's, so the
    run answers "which patches still apply on this build" rather than being refused before it
    starts. The package still has to be the catalog's.

    A patch that makes a second app (Install next to Instagram, see Split-SecondAppPatches) is left
    out of that run, since its result is no longer Instagram, and applied in a run of its own once
    the rest pass; that one has to save a package other than Instagram's.
    A split bundle is merged into one APK first, with the CLI's own merger (Get-MergedApk), and
    the CLI patches that merge. Both runs pass --verify-with-sdk with the Android SDK from
    -AndroidSdk, local.properties or ANDROID_HOME (Resolve-AndroidSdk): the CLI checks the dex it
    wrote with the SDK's dexdump and d8 and the class hierarchy across every DEX file, and fails on
    a problem the original APK doesn't have. A run whose log shows no such check fails too
    (Get-SdkVerification), and so does a patched APK that SDK's zipalign finds misaligned
    (Add-ZipalignCheck), the check the CLI never reaches. A clean run reads the manifests of the merge and the patched APK
    with aapt2 and prints what patching changed: permissions asked for or dropped, components
    exported or no longer. A change scripts/manifest-delta-allowlist.txt doesn't approve stops
    the run there. It then holds the patched APK's resource table to the merge's with
    ResourceTableCheck.java: every resource of every package has to resolve by its id with its
    type and each configuration's value, and every file and reference the patched values name
    has to be there. A failure names the id. What the patches rewrote, what the rebuild renamed
    and what was added go in a report beside the result file.

    Last, verify-injected-registers.ps1 holds the patched dex to the stock dex with DexDiff.java:
    register counts, branch targets, invoke registers, parameter kinds and try ranges in every
    changed and added method, the merge held to base.apk's classes*.dex byte for byte, and the
    call sites scripts/injected-mutation-contracts.txt pins, one guard per hot method among them.
    Its report goes beside the result file too. The device half of that script (dex2oat on a
    phone or emulator) runs only when it's called with -Serial, which this script never passes.

    With -KeepIn, a run that passes every check moves the patched APK and the merge it was
    patched from into that folder, copies the result report beside them, and writes a stamp of
    what made them: the bundle, the APK, the patch list and the CLI by SHA-256, and whether it was
    forced, and what the Android SDK check found. The push gate keeps its runs this way, and
    build-release-receipt.ps1 -FromGate reads one back instead of patching the same build again
    when every hash in the stamp still matches.

.EXAMPLE
    scripts/verify-all-patches.ps1 -Apk C:\path\to\native-fixture.apk `
        -DesktopJar C:\path\to\morphe-desktop.jar -WorkDir C:\path\to\scratch

.EXAMPLE
    scripts/verify-all-patches.ps1 -Apk C:\fixtures\instagram-older.apk -Force `
        -DesktopJar C:\path\to\morphe-desktop.jar -WorkDir C:\path\to\scratch

.NOTES
    Taken from Hushfacebook's scripts/verify-all-patches.ps1
    (https://github.com/SysAdminDoc/Hushfacebook, commit c15d4f7930505824789684d35039d3c78c8b0903).
    GPL-3.0-only. Modified for HushGram (Instagram), 2026.
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)][string]$Apk,
    [Parameter(Mandatory = $true)][string]$DesktopJar,
    [Parameter(Mandatory = $true)][string]$WorkDir,
    [string]$Bundle,
    [string]$PatchList,
    [string]$Java,
    [switch]$Force,
    [string]$Aapt2,
    # Where a passing run is kept, stamped, for the release scripts to read back.
    [string]$KeepIn,
    # The SDK --verify-with-sdk checks the patched dex with; local.properties or ANDROID_HOME when left out.
    [string]$AndroidSdk
)

$ErrorActionPreference = 'Stop'

. (Join-Path $PSScriptRoot 'Resolve-Java.ps1')
$Java = Resolve-Java -Explicit $Java
$root = Split-Path -Parent $PSScriptRoot
. (Join-Path $PSScriptRoot 'patch-report.ps1')
. (Join-Path $PSScriptRoot 'patch-target.ps1')
. (Join-Path $PSScriptRoot 'common.ps1')
. (Join-Path $PSScriptRoot 'build-jobs.ps1')
. (Join-Path $PSScriptRoot 'gate-evidence.ps1')

if (-not $Bundle) {
    $version = Get-BundleVersion -Root $root
    $Bundle = Get-ReleaseBundlePath -Root $root -Version $version
    if (-not (Test-Path -LiteralPath $Bundle -PathType Leaf)) {
        throw "No bundle for version $version at $Bundle. Run :patches:generatePatchesList then :patches:buildAndroid."
    }
}
if (-not $PatchList) { $PatchList = Join-Path $root 'patches-list.json' }
if (-not $Bundle -or -not (Test-Path -LiteralPath $Bundle -PathType Leaf)) { throw "No bundle found. Run :patches:buildAndroid first." }
if (-not (Test-Path -LiteralPath $PatchList -PathType Leaf)) { throw "No patch list found: $PatchList" }
if (-not (Test-Path -LiteralPath $Apk -PathType Leaf)) { throw "APK not found: $Apk" }
if (-not (Test-Path -LiteralPath $DesktopJar -PathType Leaf)) { throw "Desktop CLI jar not found: $DesktopJar" }

try {
    $catalog = ConvertFrom-PatchJson (Get-Content -LiteralPath $PatchList -Raw)
    $split = Split-SecondAppPatches -PatchList $catalog
    $names = @($split.SameApp)
    $secondAppNames = @($split.SecondApp)
} catch {
    throw "Could not read patch list ${PatchList}: $($_.Exception.Message)"
}
$expectedTarget = Get-PatchTarget -PatchList $catalog
if ($names.Count -eq 0 -or @($names | Where-Object { [string]::IsNullOrWhiteSpace($_) }).Count -ne 0) {
    throw "No valid patches listed in $PatchList."
}
$dependencyNames = @(Get-PatchDependencyNames -PatchList $catalog -RequestedNames $names)
Write-Host "[verify] $($names.Count) patches from $(Split-Path -Leaf $Bundle)"
if ($secondAppNames.Count -gt 0) { Write-Host "[verify] then on their own, since they make a second app: $($secondAppNames -join ', ')" }

New-Item -ItemType Directory -Force -Path $WorkDir | Out-Null
$workRoot = (Resolve-Path -LiteralPath $WorkDir).Path
$runId = [guid]::NewGuid().ToString('N')
$runDir = Join-Path $workRoot "verify-$runId"
New-Item -ItemType Directory -Force -Path $runDir | Out-Null

# Instagram's Play install is a split bundle. aapt2 reads the version facts off one APK, the base,
# which holds the manifest.
$stockApk = Get-BaseApk -Apk $Apk -Destination (Resolve-WithinRoot -Path (Join-Path $runDir 'stock-base.apk') -Root $workRoot)

# The version the result is held to: the stock APK's own. A declared build (its version name and the code the
# catalog pins it to) is patched as a user's Manager patches it, and any other only with -Force,
# which tells the CLI to go ahead with -f.
. (Join-Path $PSScriptRoot 'apk-facts.ps1')
$Aapt2 = Resolve-Aapt2 -Explicit $Aapt2 -Root $root
$AndroidSdk = Resolve-AndroidSdk -Explicit $AndroidSdk -Root $root
$zipalign = Resolve-Zipalign -AndroidSdk $AndroidSdk
$stock = Get-ApkManifestFacts -Apk $stockApk -Aapt2 $Aapt2
if ($stock.package -ne $expectedTarget.PackageName) {
    throw "$(Split-Path -Leaf $Apk) is $($stock.package), not the catalog's target $($expectedTarget.PackageName)."
}
if ([string]::IsNullOrWhiteSpace($stock.versionName)) {
    throw "$(Split-Path -Leaf $Apk) carries no versionName, so there is nothing to hold the result to."
}
$expectedVersion = $stock.versionName
# A declared build by version code too: another arm64 build of a declared version has its own dex.
$forced = -not (Test-DeclaredBuild -Target $expectedTarget -VersionName ([string]$stock.versionName) `
    -VersionCode ([string]$stock.versionCode))
if ($forced -and -not $Force) {
    throw ("$(Split-Path -Leaf $Apk) is $($stock.versionName), which the bundle does not declare, at version code " +
        "$($stock.versionCode). It declares $(Format-DeclaredBuilds -Target $expectedTarget). Pass -Force to patch it anyway.")
}
if ($forced) {
    Write-Host ("[verify] forcing the bundle onto $($stock.package) $($stock.versionName) ($($stock.versionCode)); " +
        "it declares $(Format-DeclaredBuilds -Target $expectedTarget)")
} else {
    Write-Host "[verify] $($stock.package) $($stock.versionName) is a declared target, so nothing is forced"
}

$out = Resolve-WithinRoot -Path (Join-Path $runDir 'verify-all.apk') -Root $workRoot
$temp = Resolve-WithinRoot -Path (Join-Path $runDir 'verify-all-tmp') -Root $workRoot
$result = Resolve-WithinRoot -Path (Join-Path $workRoot "verify-all-result-$runId.json") -Root $workRoot
$exitCode = 1

# The merge, the patch run and the checks after it hold a slot in the machine's build queue
# (build-jobs.ps1). Started from the push gate, which holds one already, this doesn't queue again.
$patchJob = $null
try {
    $patchJob = Enter-HeavyJob -Label "verify $(Split-Path -Leaf $Apk)"
    # What the CLI patches: a bundle's merge, made here because the CLI deletes its own, or the APK
    # itself. A bundle that won't merge stops the run.
    $mergedApk = Resolve-WithinRoot -Path (Join-Path $runDir 'stock-merged.apk') -Root $workRoot
    $patchInput = Get-MergedApk -Apk $Apk -Destination $mergedApk -Java $Java -DesktopJar $DesktopJar
    if ($patchInput -eq $mergedApk) { Write-Host "[verify] merged $(Split-Path -Leaf $Apk) into one APK for the CLI" }
    $enable = @()
    foreach ($name in $names) { $enable += '-e'; $enable += $name }
    $arguments = @('patch', '--exclusive', '--continue-on-error', '--unsigned', (Get-SdkVerifyArgument -AndroidSdk $AndroidSdk),
        '-p', $Bundle, '-o', $out, '-t', $temp, '-r', $result)
    if ($forced) { $arguments += '-f' }
    $arguments = $arguments + $enable + @($patchInput)

    # Continue for the call alone: the CLI logs WARNING and SEVERE on stderr, which Windows
    # PowerShell 5.1 turns into a terminating error under Stop. The report and the exit code decide.
    $preference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $global:LASTEXITCODE = -1
        $cliOutput = @(& $Java '-jar' $DesktopJar @arguments 2>&1)
        $cliExitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $preference
    }
    # The CLI writes its own and the patcher's warnings as WARN: lines. The patches log through Java's
    # console handler: each line comes under one naming the time and the patch's class. Their notes
    # are INFO lines, a part of a patch this build lacks while the rest goes in, so the line after
    # such a class line is shown too, whatever its level.
    $afterPatchClass = $false
    $cliOutput | ForEach-Object {
        $line = [string]$_
        if ($afterPatchClass -or $line -match 'SEVERE|ERROR|WARN|Exception|result saved|Saved to|^\[\d+,\d+\] ') { Write-Host "[verify] $line" }
        $afterPatchClass = $line -match ' app\.morphe\.patches\.\S+( \S+)?$'
    }

    $report = $null
    if (Test-Path -LiteralPath $result -PathType Leaf) {
        try { $report = ConvertFrom-PatchJson (Get-Content -LiteralPath $result -Raw) }
        catch { Write-Warning "Could not parse result JSON: $($_.Exception.Message)" }
    }
    $validation = Test-PatchingReport -Report $report -ExpectedNames $names `
        -AllowedDependencyNames $dependencyNames -OutputPath $out `
        -ExpectedPackageName $expectedTarget.PackageName -ExpectedPackageVersion $expectedVersion
    $dropped = Select-DroppedSmali -Lines $cliOutput
    if ($dropped.Count -and $validation.Valid) {
        $validation = [pscustomobject]@{ Valid = $false; Reason = ("the inline assembler left $($dropped.Count) " +
            "instruction(s) out, and ART would reject the class: $($dropped -join '; ')") }
    }
    $sdkVerification = Add-ZipalignCheck -Verification (Get-SdkVerification -Lines $cliOutput -CliExitCode $cliExitCode) `
        -Apk $out -Zipalign $zipalign
    Write-Host ("[verify] Android SDK check: $(if ($sdkVerification.passed) { 'passed, APK aligned' } else { $sdkVerification.problem }); " +
        "$($sdkVerification.dexFiles) DEX files, $($sdkVerification.ignoredHierarchyIssues) class hierarchy issues the original " +
        "already has, d8 can't check $(if ($sdkVerification.uncheckedByD8.Count) { $sdkVerification.uncheckedByD8 -join ', ' } else { 'none' })")
    if (-not $sdkVerification.passed -and $validation.Valid) {
        $validation = [pscustomobject]@{ Valid = $false; Reason = $sdkVerification.problem }
    }
    $reportApplied = if ($null -ne $report) { @($report.appliedPatches).Count } else { 0 }
    $reportFailed = if ($null -ne $report) { @($report.failedPatches).Count } else { 0 }
    $target = if ($null -ne $report) { "$($report.packageName) $($report.packageVersion)" } else { 'unknown target' }
    Write-Host "[verify] ${target}: applied $reportApplied, failed $reportFailed, CLI exit $cliExitCode"
    if ($null -ne $report) {
        foreach ($failure in @($report.failedPatches)) {
            $patchName = if ($null -ne $failure.patch) { $failure.patch.name } else { 'unknown patch' }
            Write-Host "[verify] FAILED ${patchName}: $($failure.reason -split "`n" | Select-Object -First 1)"
        }
    }
    Write-Host "[verify] result file: $result"
    if ($cliExitCode -ne 0) { Write-Warning "The desktop CLI exited with $cliExitCode." }
    if (-not $validation.Valid) { Write-Warning "[verify] $($validation.Reason)" }
    $unapprovedChanges = @()
    $unmade = @()
    if ($cliExitCode -eq 0 -and $validation.Valid) {
        $coverage = @(Get-ApkTargetCoverage -Apk $out -Java $Java -DesktopJar $DesktopJar -Names $names)
        $coverageVerdict = Test-TargetCoverage -Coverage $coverage -Names $names -Package $stock.package `
            -VersionName $stock.versionName -VersionCode $stock.versionCode
        if (-not $coverageVerdict.Valid -or (-not $forced -and -not $coverageVerdict.Reviewed)) {
            throw "[verify] Target coverage failed: $($coverageVerdict.Reason)"
        }
        $coveragePath = Join-Path $workRoot "verify-all-coverage-$runId.json"
        [ordered]@{ reviewed = $coverageVerdict.Reviewed; families = $coverage } | ConvertTo-Json -Depth 6 |
            Set-Content -LiteralPath $coveragePath -Encoding UTF8
        foreach ($entry in $coverage) {
            Write-Host "[verify] $($entry.family): $($entry.matched)/$($entry.expected) targets; missing: $($entry.missing -join ', ')"
        }
        if ($coverageVerdict.Reason) { Write-Warning $coverageVerdict.Reason }
        Write-Host "[verify] coverage report: $coveragePath"
        # What patching did to the manifest, against the APK the CLI patched, held to the allowlist.
        $inputManifest = Get-ApkManifestFacts -Apk $patchInput -Aapt2 $Aapt2
        $outputManifest = Get-ApkManifestFacts -Apk $out -Aapt2 $Aapt2
        Assert-HushgramRuntimeFloor -Manifest $outputManifest -Stock $stock
        $manifestChanges = @(ConvertTo-ManifestDeltaEntries -Delta (Get-ManifestDelta `
            -Stock $inputManifest -Patched $outputManifest))
        $approvedChanges = @(Read-ManifestDeltaAllowlist -Path (Join-Path $PSScriptRoot 'manifest-delta-allowlist.txt') |
            Where-Object { $_ })
        $unapprovedChanges = @($manifestChanges | Where-Object { $approvedChanges -cnotcontains $_ })
        Write-Host "[verify] manifest delta: $($manifestChanges.Count) change(s), $($unapprovedChanges.Count) not approved"
        foreach ($change in $manifestChanges) {
            $mark = if ($approvedChanges -ccontains $change) { 'approved' } else { 'NOT APPROVED' }
            Write-Host "[verify]   $change ($mark)"
        }
        # Every patch is applied here, so each approved change is one this run should have made. One
        # left out means the patch that makes it no longer does, which the patch's own status row
        # can't show: that comes from its bytecode half.
        # The SDK change is conditional: an input already at API 28 needs no change, but the
        # paired assertion above still proves its exact output floor.
        $unmade = @($approvedChanges | Where-Object { $_ -cne 'min-sdk 28' -and $manifestChanges -cnotcontains $_ })
        if ($unmade.Count -gt 0) { Write-Host "[verify] approved but not made: $($unmade -join ', ')" }
    }
    if ($cliExitCode -eq 0 -and $validation.Valid -and ($unapprovedChanges.Count -gt 0 -or $unmade.Count -gt 0)) {
        if ($unapprovedChanges.Count -gt 0) {
            Write-Warning ('[verify] the patched manifest changed in ways scripts/manifest-delta-allowlist.txt ' +
                "doesn't approve: $($unapprovedChanges -join ', ')")
        }
        if ($unmade.Count -gt 0) {
            Write-Warning ('[verify] scripts/manifest-delta-allowlist.txt approves changes every patch together ' +
                "should make, and the patched manifest doesn't have them: $($unmade -join ', ')")
        }
    } elseif ($cliExitCode -eq 0 -and $validation.Valid) {
        # The rebuilt resource table against the stock one. A resource patch has Morphe decode and
        # rebuild the app's whole table, and an id the rebuild loses only fails when the app
        # inflates it. The stock side is the APK the CLI patched, the split bundle's merge: that is
        # the table the patched APK was rebuilt from, and base.apk alone lacks every resource the
        # splits carry.
        $resourceReport = Resolve-WithinRoot -Path (Join-Path $workRoot "verify-all-resources-$runId.txt") -Root $workRoot
        # Continue for the call alone, as for the CLI: a JDK note or a stack trace on stderr would
        # otherwise end the run under Windows PowerShell 5.1 before the exit code is read.
        $preference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $global:LASTEXITCODE = -1
            $resourceOutput = @(& $Java '-Xmx4g' '-cp' $DesktopJar (Join-Path $PSScriptRoot 'ResourceTableCheck.java') `
                $patchInput $out $resourceReport 2>&1)
            $resourceExitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $preference
        }
        $resourceOutput | ForEach-Object { Write-Host "[verify] $_" }
        Write-Host "[verify] resource report: $resourceReport"
        if ($resourceExitCode -eq 0) {
            # The injected code against Instagram's: registers, branches, invokes, parameters and
            # try ranges, the shapes that pass the CLI and fail on a device, and the call sites
            # injected-mutation-contracts.txt pins, which the device verifier doesn't check.
            $registerReport = Resolve-WithinRoot -Path (Join-Path $workRoot "verify-all-registers-$runId.txt") -Root $workRoot
            $global:LASTEXITCODE = 0
            & (Join-Path $PSScriptRoot 'verify-injected-registers.ps1') -CleanApk $stockApk -CleanMerged $patchInput `
                -PatchedApk $out -ReportPath $registerReport -Java $Java -DesktopJar $DesktopJar -Aapt2 $Aapt2
            $registerExitCode = $LASTEXITCODE
            Write-Host "[verify] register report: $registerReport"
            if ($registerExitCode -eq 0) {
                Write-Host ('[verify] success: every requested patch applied to a valid APK whose manifest changes ' +
                    'are all approved, whose resource table holds every stock resource and whose injected code ' +
                    'passes the structural and contract checks.')
                $exitCode = 0
            } else {
                Write-Warning "[verify] the injected code failed its structural or contract checks (exit $registerExitCode)."
            }
        } else {
            Write-Warning "[verify] the patched resource table failed its check against the stock one (exit $resourceExitCode)."
        }
    }
    if ($exitCode -eq 0 -and $secondAppNames.Count -gt 0) {
        # A patch that makes a second app, on its own: it has to apply to this build, and what it
        # saves has to be another package, or it would install over the Instagram already there.
        $exitCode = 1
        $secondOut = Resolve-WithinRoot -Path (Join-Path $runDir 'verify-second-app.apk') -Root $workRoot
        $secondTemp = Resolve-WithinRoot -Path (Join-Path $runDir 'verify-second-app-tmp') -Root $workRoot
        $secondResult = Resolve-WithinRoot -Path (Join-Path $workRoot "verify-second-app-result-$runId.json") -Root $workRoot
        $secondArguments = @('patch', '--exclusive', '--continue-on-error', '--unsigned', (Get-SdkVerifyArgument -AndroidSdk $AndroidSdk),
            '-p', $Bundle, '-o', $secondOut, '-t', $secondTemp, '-r', $secondResult)
        if ($forced) { $secondArguments += '-f' }
        foreach ($name in $secondAppNames) { $secondArguments += '-e'; $secondArguments += $name }
        $secondArguments += $patchInput
        $preference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            $global:LASTEXITCODE = -1
            $secondOutput = @(& $Java '-jar' $DesktopJar @secondArguments 2>&1)
            $secondExitCode = $LASTEXITCODE
        } finally {
            $ErrorActionPreference = $preference
        }
        $secondOutput | ForEach-Object {
            $line = [string]$_
            if ($line -match 'SEVERE|ERROR|Exception') { Write-Host "[verify] $line" }
        }
        $secondReport = $null
        if (Test-Path -LiteralPath $secondResult -PathType Leaf) {
            try { $secondReport = ConvertFrom-PatchJson (Get-Content -LiteralPath $secondResult -Raw) }
            catch { Write-Warning "Could not parse the second app's result JSON: $($_.Exception.Message)" }
        }
        $secondValidation = Test-PatchingReport -Report $secondReport -ExpectedNames $secondAppNames `
            -AllowedDependencyNames @(Get-PatchDependencyNames -PatchList $catalog -RequestedNames $secondAppNames) `
            -OutputPath $secondOut -ExpectedPackageName $expectedTarget.PackageName -ExpectedPackageVersion $expectedVersion
        $secondLabel = $secondAppNames -join ', '
        $secondSdk = Add-ZipalignCheck -Verification (Get-SdkVerification -Lines $secondOutput -CliExitCode $secondExitCode) `
            -Apk $secondOut -Zipalign $zipalign
        if ($secondValidation.Valid -and -not $secondSdk.passed) {
            $secondValidation = [pscustomobject]@{ Valid = $false; Reason = $secondSdk.problem }
        }
        if ($secondExitCode -ne 0 -or -not $secondValidation.Valid) {
            Write-Warning "[verify] $secondLabel did not apply on its own: $($secondValidation.Reason) (CLI exit $secondExitCode)"
        } else {
            $secondPackage = (Get-ApkManifestFacts -Apk $secondOut -Aapt2 $Aapt2).package
            if ($secondPackage -ceq $stock.package) {
                Write-Warning "[verify] $secondLabel saved $secondPackage, which would install over Instagram."
            } else {
                Write-Host "[verify] $secondLabel applied on its own and saved $secondPackage, beside $($stock.package)"
                $exitCode = 0
            }
        }
        Write-Host "[verify] second app result file: $secondResult"
    }
    if ($KeepIn -and $exitCode -eq 0) {
        # A keep that fails costs the release a second patch run, not this one its verdict.
        $keepExisted = Test-Path -LiteralPath $KeepIn
        try {
            Write-GateKeptRun -KeepIn $KeepIn -PatchedApk $out -Result $result `
                -MergedApk $(if ($patchInput -eq $mergedApk) { $mergedApk } else { $null }) -Apk $Apk -Bundle $Bundle `
                -PatchList $PatchList -DesktopJar $DesktopJar -VersionName ([string]$stock.versionName) `
                -VersionCode ([string]$stock.versionCode) -Forced ([bool]$forced) -SdkVerification $sdkVerification
            Write-Host "[verify] kept the patched APK and its stamp in $KeepIn"
        } catch {
            Write-Warning "[verify] could not keep the run in ${KeepIn}: $($_.Exception.Message)"
            # Only the keep's own files go, stamp first; anything else in the folder isn't ours.
            foreach ($kept in 'stamp.json', 'patched.apk', 'stock-merged.apk', 'result.json') {
                Remove-Item -LiteralPath (Join-Path $KeepIn $kept) -Force -ErrorAction SilentlyContinue
            }
            if (-not $keepExisted -and (Test-Path -LiteralPath $KeepIn) -and
                -not (Get-ChildItem -LiteralPath $KeepIn -Force | Select-Object -First 1)) {
                Remove-Item -LiteralPath $KeepIn -Force -ErrorAction SilentlyContinue
            }
        }
    }
} finally {
    Remove-GeneratedPath -Path $runDir -Root $workRoot
    Exit-HeavyJob $patchJob
}

exit $exitCode
