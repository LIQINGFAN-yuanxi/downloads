# 圣诞树手机版 · 手工构建脚本（不依赖 Gradle）
# 用法：pwsh -File build.ps1
$ErrorActionPreference = 'Stop'

$Root   = 'D:\AI-代码-skill-软件\Android'
$Proj   = Join-Path $Root '圣诞树手机版'
$BT     = Join-Path $Root 'sdk\build-tools\34.0.0'
$AJar   = Join-Path $Root 'sdk\platforms\android-34\android.jar'

# JDK：目录名随版本变化，自动找
$jdkDir = Get-ChildItem -LiteralPath (Join-Path $Root 'jdk') -Directory -ErrorAction SilentlyContinue |
          Where-Object { Test-Path (Join-Path $_.FullName 'bin\javac.exe') } | Select-Object -First 1
if (-not $jdkDir) { throw "找不到 JDK（$Root\jdk）" }
$JHome = $jdkDir.FullName
$env:JAVA_HOME = $JHome
$JavaC  = Join-Path $JHome 'bin\javac.exe'
$KeyTool= Join-Path $JHome 'bin\keytool.exe'

foreach ($p in @($BT, $AJar, $Proj)) { if (-not (Test-Path -LiteralPath $p)) { throw "缺少：$p" } }
Write-Host "JDK  = $JHome"
Write-Host "BT   = $BT"

$Build = Join-Path $Proj 'build'
foreach ($d in @($Build, "$Build\gen", "$Build\classes", "$Build\dex")) {
  if (Test-Path -LiteralPath $d) { Remove-Item -LiteralPath $d -Recurse -Force }
  New-Item -ItemType Directory -Path $d -Force | Out-Null
}

# 1) 资源编译
Write-Host '--- aapt2 compile ---'
& (Join-Path $BT 'aapt2.exe') compile --dir (Join-Path $Proj 'res') -o (Join-Path $Build 'res.zip')
if ($LASTEXITCODE -ne 0) { throw "aapt2 compile 失败($LASTEXITCODE)" }

# 2) 链接（生成未签名 APK + R.java；-A assets 把网页资源整包塞进去）
Write-Host '--- aapt2 link ---'
& (Join-Path $BT 'aapt2.exe') link `
  -o (Join-Path $Build 'base.apk') `
  -I $AJar `
  --manifest (Join-Path $Proj 'AndroidManifest.xml') `
  -R (Join-Path $Build 'res.zip') `
  --java (Join-Path $Build 'gen') `
  --min-sdk-version 24 `
  --target-sdk-version 34 `
  -A (Join-Path $Proj 'assets') `
  --auto-add-overlay
if ($LASTEXITCODE -ne 0) { throw "aapt2 link 失败($LASTEXITCODE)" }
Write-Host ("base.apk = {0:N0} B" -f (Get-Item (Join-Path $Build 'base.apk')).Length)

# 3) 编译 Java
Write-Host '--- javac ---'
$srcs = @((Join-Path $Proj 'src\com\xmas\tree\MainActivity.java'))
$rjava = Join-Path $Build 'gen\com\xmas\tree\R.java'
if (Test-Path -LiteralPath $rjava) { $srcs += $rjava }
& $JavaC -encoding UTF-8 -source 8 -target 8 -nowarn -bootclasspath $AJar -d (Join-Path $Build 'classes') $srcs
if ($LASTEXITCODE -ne 0) { throw "javac 失败($LASTEXITCODE)" }

# 4) dex
Write-Host '--- d8 ---'
$classes = Get-ChildItem -LiteralPath (Join-Path $Build 'classes') -Recurse -Filter *.class | ForEach-Object { $_.FullName }
$d8args = @('--min-api', '24', '--lib', $AJar, '--output', (Join-Path $Build 'dex')) + $classes
& (Join-Path $BT 'd8.bat') @d8args
if ($LASTEXITCODE -ne 0) { throw "d8 失败($LASTEXITCODE)" }

# 5) 把 classes.dex 塞进 APK
Write-Host '--- pack dex ---'
Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem
$apk = Join-Path $Build 'base.apk'
$zip = [System.IO.Compression.ZipFile]::Open($apk, 'Update')
$entry = $zip.GetEntry('classes.dex')
if ($entry) { $entry.Delete() }
[void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
  $zip, (Join-Path $Build 'dex\classes.dex'), 'classes.dex',
  [System.IO.Compression.CompressionLevel]::Optimal)
$zip.Dispose()

# 6) 对齐
Write-Host '--- zipalign ---'
& (Join-Path $BT 'zipalign.exe') -f -p 4 $apk (Join-Path $Build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw "zipalign 失败($LASTEXITCODE)" }

# 7) 签名（首次自动生成 debug keystore）
$ks = Join-Path $Proj 'debug.keystore'
if (-not (Test-Path -LiteralPath $ks)) {
  Write-Host '--- 生成 keystore ---'
  & $KeyTool -genkeypair -keystore $ks -storepass android -keypass android `
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 `
    -dname 'CN=Xmas Tree Debug, O=Personal, C=CN'
  if ($LASTEXITCODE -ne 0) { throw "keytool 失败($LASTEXITCODE)" }
}
Write-Host '--- apksigner ---'
$outApk = Join-Path $Proj '圣诞树-手机版_v1.apk'
if (Test-Path -LiteralPath $outApk) { Remove-Item -LiteralPath $outApk -Force }
& (Join-Path $BT 'apksigner.bat') sign `
  --ks $ks --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey `
  --min-sdk-version 24 `
  --out $outApk (Join-Path $Build 'aligned.apk')
if ($LASTEXITCODE -ne 0) { throw "apksigner 失败($LASTEXITCODE)" }

Write-Host '--- verify ---'
& (Join-Path $BT 'apksigner.bat') verify --print-certs $outApk
Write-Host ("APK = {0}  ({1:N0} B)" -f $outApk, (Get-Item $outApk).Length)
