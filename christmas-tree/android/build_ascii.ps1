# 圣诞树手机版 · 手工构建（纯 ASCII 构建区，规避 aapt2 中文路径失败）
# 源：D:\AI-代码-skill-软件\Android\圣诞树手机版   构建区：D:\xmasbuild
$ErrorActionPreference = 'Stop'

$Root  = 'D:\AI-代码-skill-软件\Android'
$Proj  = Join-Path $Root '圣诞树手机版'
$Work  = 'D:\xmasbuild'
$BT    = Join-Path $Root 'sdk\build-tools\34.0.0'
$AJar  = Join-Path $Root 'sdk\platforms\android-34\android.jar'
$JHome = 'D:\AI-代码-skill-软件\Android\jdk\jdk-17.0.21.1+2'
if (-not (Test-Path -LiteralPath (Join-Path $JHome 'bin\javac.exe'))) { throw "JDK 不在 $JHome" }
$env:JAVA_HOME = $JHome

foreach ($p in @($BT, $AJar, $Proj)) { if (-not (Test-Path -LiteralPath $p)) { throw "缺少：$p" } }

# --- 同步源到 ASCII 工作区 ---
if (-not (Test-Path -LiteralPath $Work)) { New-Item -ItemType Directory -Path $Work -Force | Out-Null }
robocopy $Proj $Work /MIR /XD build /XF '*.apk' '*.keystore' /NFL /NDL /NJH /NJS /NP /R:1 /W:1 | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy 失败($LASTEXITCODE)" }
& robocopy $Proj $Work /MIR /XD build /XF '*.apk' '*.keystore' /NFL /NDL /NJH /NJS /NP /R:1 /W:1 | Out-Null
$Build = Join-Path $Work 'build'
foreach ($d in @($Build, "$Build\gen", "$Build\classes", "$Build\dex")) {
  if (Test-Path -LiteralPath $d) { Remove-Item -LiteralPath $d -Recurse -Force }
  New-Item -ItemType Directory -Path $d -Force | Out-Null
}

Write-Host '=== 1/6 aapt2 compile ==='
& (Join-Path $BT 'aapt2.exe') compile --dir (Join-Path $Work 'res') -o (Join-Path $Build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败($LASTEXITCODE)" }
# 把 res.zip 解开成 .flat 目录，供 link 作为主资源（-R 只能用于 overlay）
$flat = Join-Path $Build 'flat'
if (Test-Path -LiteralPath $flat) { Remove-Item -LiteralPath $flat -Recurse -Force }
Expand-Archive -LiteralPath (Join-Path $Build 'res.zip') -DestinationPath $flat -Force
Write-Host ("flat 文件 {0} 个" -f (Get-ChildItem -LiteralPath $flat -Recurse -File).Count)

Write-Host '=== 2/6 aapt2 link ==='
$flatFiles = @(Get-ChildItem -LiteralPath $flat -Recurse -File | ForEach-Object { $_.FullName })
$linkArgs = @('link', '-o', (Join-Path $Build 'base.apk'), '-I', $AJar,
  '--manifest', (Join-Path $Work 'AndroidManifest.xml'),
  '--java', (Join-Path $Build 'gen'),
  '--min-sdk-version', '24', '--target-sdk-version', '34',
  '--auto-add-overlay') + $flatFiles
& (Join-Path $BT 'aapt2.exe') @linkArgs
# 注意：不用 aapt2 的 -A 打包 assets —— Windows 版会把路径分隔符写成反斜杠，
# 导致 APK 内条目变成 "assets/webroot\index.html"，Android AssetManager 找不到。
# 改为下一步用 ZipArchive 按正斜杠手工写入。
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败($LASTEXITCODE)" }
Write-Host ("base.apk = {0:N0} B" -f (Get-Item (Join-Path $Build 'base.apk')).Length)

Write-Host '=== 3/6 javac ==='
$srcs = @((Join-Path $Work 'src\com\xmas\tree\MainActivity.java'))
$rjava = Join-Path $Build 'gen\com\xmas\tree\R.java'
if (Test-Path -LiteralPath $rjava) { $srcs += $rjava }
& (Join-Path $JHome 'bin\javac.exe') -encoding UTF-8 -source 8 -target 8 -nowarn `
  -bootclasspath $AJar -d (Join-Path $Build 'classes') $srcs
if ($LASTEXITCODE -ne 0) { throw "javac 失败($LASTEXITCODE)" }

Write-Host '=== 4/6 d8 ==='
$classes = Get-ChildItem -LiteralPath (Join-Path $Build 'classes') -Recurse -Filter *.class | ForEach-Object { $_.FullName }
$d8args = @('--min-api', '24', '--lib', $AJar, '--output', (Join-Path $Build 'dex')) + $classes
& (Join-Path $BT 'd8.bat') @d8args
if ($LASTEXITCODE -ne 0) { throw "d8 失败($LASTEXITCODE)" }

Write-Host '=== 5/6 pack dex + assets + zipalign ==='
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = Join-Path $Build 'base.apk'
$zip = [System.IO.Compression.ZipFile]::Open($apk, 'Update')
$e = $zip.GetEntry('classes.dex'); if ($e) { $e.Delete() }
[void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile($zip, (Join-Path $Build 'dex\classes.dex'), 'classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
# assets 手工写入，条目名统一用 '/'（mp3 已是压缩格式，直接 store）
$assetBase = Join-Path $Work 'assets'
$n = 0
foreach ($f in (Get-ChildItem -LiteralPath $assetBase -Recurse -File)) {
  $rel = $f.FullName.Substring($assetBase.Length + 1).Replace('\', '/')
  $name = "assets/$rel"
  $old = $zip.GetEntry($name); if ($old) { $old.Delete() }
  $lvl = if ($f.Extension -in @('.mp3', '.task', '.wasm', '.png')) { [System.IO.Compression.CompressionLevel]::NoCompression } else { [System.IO.Compression.CompressionLevel]::Optimal }
  $entry = $zip.CreateEntry($name, $lvl)
  $es = $entry.Open()
  $fs = [System.IO.File]::OpenRead($f.FullName)
  $fs.CopyTo($es); $fs.Dispose(); $es.Dispose()
  $n++
}
$zip.Dispose()
Write-Host "assets 写入 $n 个文件"
& (Join-Path $BT 'zipalign.exe') -f -p 4 $apk (Join-Path $Build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败($LASTEXITCODE)" }

Write-Host '=== 6/6 签名 ==='
$ks = Join-Path $Work 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
  & (Join-Path $JHome 'bin\keytool.exe') -genkeypair -keystore $ks -storepass android -keypass android `
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
    -dname 'CN=Xmas Tree Debug, O=Personal, C=CN'
  if ($LASTEXITCODE -ne 0) { throw "keytool 失败($LASTEXITCODE)" }
}
$out = Join-Path $Work 'xmas-tree.apk'
if (Test-Path -LiteralPath $out) { Remove-Item -LiteralPath $out -Force }
& (Join-Path $BT 'apksigner.bat') sign --ks $ks --ks-pass pass:android --key-pass pass:android `
  --ks-key-alias androiddebugkey --min-sdk-version 24 --out $out (Join-Path $Build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw "apksigner 失败($LASTEXITCODE)" }
& (Join-Path $BT 'apksigner.bat') verify --print-certs $out
Write-Host ("APK = {0}  ({1:N0} B)" -f $out, (Get-Item $out).Length)

# 拷回用户目录
$final = Join-Path $Proj '圣诞树-手机版_v1.apk'
Copy-Item -LiteralPath $out -Destination $final -Force
Copy-Item -LiteralPath $ks -Destination (Join-Path $Proj 'debug.keystore') -Force
Write-Host ("已拷贝 -> {0}  ({1:N0} B)" -f $final, (Get-Item $final).Length)
