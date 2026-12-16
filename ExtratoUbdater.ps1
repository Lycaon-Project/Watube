<#
.SYNOPSIS
    Met à jour Watube Extrato, l'extracteur, dans l'application.
.DESCRIPTION
    Affiche le commit que l'application connaît, puis applique celui que l'on colle (ou le dernier
    de la branche) : attend que JitPack l'ait construit, calcule les empreintes SHA-256 de ses
    fichiers, met à jour gradle/libs.versions.toml et gradle/verification-metadata.xml, puis
    compile l'application. En cas d'échec, les deux fichiers sont remis comme avant.
.PARAMETER Commit
    Applique ce commit sans afficher le menu.
#>
param([string]$Commit)

$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12

$Repository = 'Lycaon-Project/WatubeExtrato'
$Branch = 'kotlin_Extrato'
$VersionsFile = Join-Path $PSScriptRoot 'gradle\libs.versions.toml'
$ChecksumsFile = Join-Path $PSScriptRoot 'gradle\verification-metadata.xml'
$PinPattern = '(?m)^newpipeextractor = "([0-9a-f]{40})"'
$ComponentPattern = '(?s)[ \t]*<component group="com\.github\.Lycaon-Project" name="WatubeExtrato".*?</component>'
$JitPackMinutes = 15

function Read-Text([string]$Path) { [IO.File]::ReadAllText($Path) }
function Write-Text([string]$Path, [string]$Text) {
    [IO.File]::WriteAllText($Path, $Text, (New-Object Text.UTF8Encoding $false))
}

function Get-PinnedCommit {
    $match = [regex]::Match((Read-Text $VersionsFile), $PinPattern)
    if (-not $match.Success) { throw "Commit de l'extracteur introuvable dans $VersionsFile" }
    $match.Groups[1].Value
}

function Get-LatestCommit {
    $refs = (Invoke-WebRequest -UseBasicParsing -TimeoutSec 15 `
        "https://github.com/$Repository.git/info/refs?service=git-upload-pack").Content
    if ($refs -is [byte[]]) { $refs = [Text.Encoding]::ASCII.GetString($refs) }
    $match = [regex]::Match($refs, "([0-9a-f]{40}) refs/heads/$Branch\n")
    if (-not $match.Success) { throw "Branche $Branch introuvable sur GitHub" }
    $match.Groups[1].Value
}

# JitPack and GitHub also answer for a commit that only exists in somebody's fork: only a commit of
# the extractor's own branch is accepted.
function Get-BranchCommit([string]$Sha) {
    try {
        $comparison = Invoke-RestMethod -TimeoutSec 20 `
            "https://api.github.com/repos/$Repository/compare/$Sha...${Branch}?per_page=1"
    } catch {
        throw "Commit $Sha introuvable sur GitHub (a-t-il été poussé ?) : $($_.Exception.Message)"
    }
    if ($comparison.status -notin 'ahead', 'identical') {
        throw "Le commit $Sha n'appartient pas à la branche $Branch"
    }
    $comparison.base_commit
}

function Wait-JitPack([string]$Sha) {
    $base = "https://jitpack.io/com/github/$Repository/$Sha"
    $deadline = (Get-Date).AddMinutes($JitPackMinutes)
    while ((Get-Date) -lt $deadline) {
        # the first request starts the build; JitPack answers it once built, or lets it time out
        try {
            Invoke-WebRequest -UseBasicParsing -TimeoutSec 60 "$base/WatubeExtrato-$Sha.pom" | Out-Null
            return
        } catch { }
        $status = try {
            (Invoke-RestMethod -TimeoutSec 20 `
                "https://jitpack.io/api/builds/com.github.$Repository/$Sha").status
        } catch { 'inconnu' }
        if ($status -eq 'Error') { throw "JitPack n'a pas pu construire ce commit : $base/build.log" }
        Write-Host "  JitPack construit le commit... ($status)"
        Start-Sleep -Seconds 10
    }
    throw "JitPack n'a pas répondu en $JitPackMinutes minutes : $base/build.log"
}

function Get-Checksum([string]$Sha, [string]$Extension) {
    $file = [IO.Path]::GetTempFileName()
    try {
        Invoke-WebRequest -UseBasicParsing -TimeoutSec 120 -OutFile $file `
            "https://jitpack.io/com/github/$Repository/$Sha/WatubeExtrato-$Sha.$Extension"
        (Get-FileHash -Algorithm SHA256 $file).Hash.ToLowerInvariant()
    } finally {
        Remove-Item $file
    }
}

function Set-Pin([string]$Sha, [string]$Description) {
    $text = Read-Text $VersionsFile
    $newLine = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }
    $text = [regex]::Replace($text, '(?m)^# Pinned commit: .*\r?\n', '')
    $pin = "# Pinned commit: $Description" + $newLine + "newpipeextractor = `"$Sha`""
    Write-Text $VersionsFile ([regex]::Replace($text, $PinPattern, $pin.Replace('$', '$$')))
}

# $Checksums is empty when JitPack failed: no file of that commit is then accepted from it, and the
# build uses the local checkout.
function Set-Checksums([string]$Sha, $Checksums) {
    $text = Read-Text $ChecksumsFile
    $newLine = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }
    $lines = @("      <component group=`"com.github.Lycaon-Project`" name=`"WatubeExtrato`" version=`"$Sha`">")
    foreach ($extension in $Checksums.Keys) {
        $lines += "         <artifact name=`"WatubeExtrato-$Sha.$extension`">"
        $lines += "            <sha256 value=`"$($Checksums[$extension])`" origin=`"Computed by ExtratoUbdater`"/>"
        $lines += '         </artifact>'
    }
    $lines += '      </component>'
    if (-not [regex]::IsMatch($text, $ComponentPattern)) { throw "Extracteur introuvable dans $ChecksumsFile" }
    Write-Text $ChecksumsFile ([regex]::Replace($text, $ComponentPattern, ($lines -join $newLine)))
}

function Invoke-Build {
    if (-not $env:JAVA_HOME) {
        $studio = Join-Path $env:ProgramFiles 'Android\Android Studio\jbr'
        if (Test-Path $studio) { $env:JAVA_HOME = $studio }
    }
    Push-Location $PSScriptRoot
    try {
        # Out-Host: the output is shown, and not taken for the result of the function
        & .\gradlew.bat --console=plain :app:compileDebugKotlin | Out-Host
        $LASTEXITCODE -eq 0
    } finally {
        Pop-Location
    }
}

function Get-LocalCheckout {
    $file = Join-Path $PSScriptRoot 'local.properties'
    if (-not (Test-Path $file)) { return $null }
    $match = [regex]::Match((Read-Text $file), '(?m)^watube\.extractor\.dir=(.+?)\s*$')
    if ($match.Success) { $match.Groups[1].Value }
}

function Update-Extractor([string]$Sha) {
    $Sha = $Sha.Trim().ToLowerInvariant()
    if ($Sha -notmatch '^[0-9a-f]{40}$') { throw 'Un commit complet compte 40 caractères (0-9, a-f).' }

    Write-Host "`n[1/4] Vérification du commit sur GitHub"
    $info = Get-BranchCommit $Sha
    $subject = ($info.commit.message -split "`n")[0] -replace '[^\x20-\x7E]', ''
    # PowerShell 7 already reads the date as a DateTime
    $date = ([datetime]$info.commit.committer.date).ToString('yyyy-MM-dd')
    Write-Host "  $($Sha.Substring(0, 8)) ($date) $subject"

    Write-Host '[2/4] Construction par JitPack (quelques minutes pour un nouveau commit)'
    $checksums = [ordered]@{}
    try {
        Wait-JitPack $Sha
        foreach ($extension in 'jar', 'module') { $checksums[$extension] = Get-Checksum $Sha $extension }
        foreach ($extension in $checksums.Keys) { Write-Host "  $extension : $($checksums[$extension])" }
    } catch {
        $checksums.Clear()
        Write-Host "  $($_.Exception.Message)" -ForegroundColor Yellow
        $checkout = Get-LocalCheckout
        if (-not $checkout -or $Commit) { throw "Mise à jour abandonnée, rien n'a été modifié." }
        $answer = Read-Host "  Appliquer quand même, en compilant le dépôt local $checkout ? (o/N)"
        if ($answer -ne 'o') { throw "Mise à jour abandonnée, rien n'a été modifié." }
    }

    $before = @{ $VersionsFile = Read-Text $VersionsFile; $ChecksumsFile = Read-Text $ChecksumsFile }
    $done = $false
    try {
        Write-Host '[3/4] Mise à jour du commit et des empreintes'
        Set-Pin $Sha "$($Sha.Substring(0, 8)) ($date) $subject"
        Set-Checksums $Sha $checksums

        Write-Host "[4/4] Compilation de l'application"
        $done = Invoke-Build
    } finally {
        # also reached by Ctrl+C
        if (-not $done) {
            foreach ($path in $before.Keys) { Write-Text $path $before[$path] }
            Write-Host "Échec : l'application garde la version précédente." -ForegroundColor Red
        }
    }
    if (-not $done) { throw 'La compilation a échoué (voir les messages ci-dessus).' }
    Write-Host "`nL'application utilise maintenant l'extracteur $Sha" -ForegroundColor Green
}

try {
    $pinned = Get-PinnedCommit
    Write-Host '=== ExtratoUbdater ==='
    Write-Host "Version connue de l'application : $pinned"
    if ($Commit) {
        Update-Extractor $Commit
        exit 0
    }

    $latest = try { Get-LatestCommit } catch { $null }
    if (-not $latest) {
        Write-Host 'Dernière version sur GitHub      : inconnue (GitHub ne répond pas)' -ForegroundColor Yellow
    } elseif ($latest -eq $pinned) {
        Write-Host "Dernière version sur GitHub      : la même, l'application est à jour" -ForegroundColor Green
    } else {
        Write-Host "Dernière version sur GitHub      : $latest" -ForegroundColor Yellow
    }

    Write-Host "`n  1. Changer de version : coller le SHA d'un commit"
    if ($latest -and $latest -ne $pinned) { Write-Host '  2. Appliquer la dernière version' }
    Write-Host '  Entrée. Quitter'
    switch (Read-Host "`nChoix") {
        '1' { Update-Extractor (Read-Host 'SHA complet du commit') }
        '2' { if ($latest -and $latest -ne $pinned) { Update-Extractor $latest } }
    }
} catch {
    Write-Host "`n$($_.Exception.Message)" -ForegroundColor Red
    exit 1
}
