param(
    [ValidateSet("auto", "round", "square")]
    [string]$ScreenVariant = "auto",
    [string]$KeystorePath = "",
    [string]$StorePass = "",
    [string]$KeyPass = "",
    [string]$KeyAlias = "watchhw",
    [string]$AndroidSdk = "",
    [string]$JavaHomeDir = ""
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$AppDir = Join-Path $ProjectRoot "app"
$BuildDir = Join-Path $ProjectRoot "build_out"
$DistDir = Join-Path $ProjectRoot "dist"
$VersionCode = 4
$VersionName = "1.2.0"

# Resolve JDK 17+
$JdkBin = $null
if ($JavaHomeDir -and (Test-Path (Join-Path $JavaHomeDir "bin\javac.exe"))) {
    $JdkBin = Join-Path $JavaHomeDir "bin"
} elseif ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\javac.exe")) {
    $JdkBin = "$env:JAVA_HOME\bin"
} elseif (Test-Path "$env:LOCALAPPDATA\Android\jdk-17\bin\javac.exe") {
    $JdkBin = "$env:LOCALAPPDATA\Android\jdk-17\bin"
} else {
    $javacCmd = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javacCmd) { $JdkBin = Split-Path -Parent $javacCmd.Source }
}
if (-not $JdkBin) { throw "JDK (javac.exe) not found. Set JAVA_HOME or pass -JavaHomeDir." }
$env:JAVA_HOME = Split-Path -Parent $JdkBin
$env:PATH = "$JdkBin;$env:PATH"

$Javac = Join-Path $JdkBin "javac.exe"
$Java  = Join-Path $JdkBin "java.exe"
$JarTool = Join-Path $JdkBin "jar.exe"
$Keytool = Join-Path $JdkBin "keytool.exe"

# Resolve Android SDK
$SdkDir = $null
if ($AndroidSdk -and (Test-Path $AndroidSdk)) {
    $SdkDir = $AndroidSdk
} elseif ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) {
    $SdkDir = $env:ANDROID_HOME
} elseif ($env:ANDROID_SDK_ROOT -and (Test-Path $env:ANDROID_SDK_ROOT)) {
    $SdkDir = $env:ANDROID_SDK_ROOT
} elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk") {
    $SdkDir = "$env:LOCALAPPDATA\Android\Sdk"
}
if (-not $SdkDir) { throw "Android SDK not found. Set ANDROID_HOME or pass -AndroidSdk." }

$BuildToolsDir = Get-ChildItem (Join-Path $SdkDir "build-tools") -Directory | Sort-Object Name -Descending | Select-Object -First 1
if (-not $BuildToolsDir) { throw "Android build-tools not found under $SdkDir\build-tools" }
$BuildTools = $BuildToolsDir.FullName
$PlatformDir = Get-ChildItem (Join-Path $SdkDir "platforms") -Directory | Where-Object { Test-Path (Join-Path $_.FullName "android.jar") } | Sort-Object Name -Descending | Select-Object -First 1
if (-not $PlatformDir) { throw "Android platform android.jar not found under $SdkDir\platforms" }
$AndroidJar = Join-Path $PlatformDir.FullName "android.jar"

$Aapt2 = Join-Path $BuildTools "aapt2.exe"
$D8 = Join-Path $BuildTools "d8.bat"
$Zipalign = Join-Path $BuildTools "zipalign.exe"
$Apksigner = Join-Path $BuildTools "apksigner.bat"

$VariantXmlPath = Join-Path $AppDir "src\main\res\values\screen_variant.xml"
$OrigVariantXml = Get-Content -Raw -Encoding UTF8 $VariantXmlPath
$ModeInt = switch ($ScreenVariant) { "round" { 1 } "square" { 2 } default { 0 } }
$Suffix = switch ($ScreenVariant) { "round" { "-round" } "square" { "-square" } default { "" } }

try {
    @"
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <integer name="watch_screen_mode">$ModeInt</integer>
</resources>
"@ | Set-Content -Encoding UTF8 $VariantXmlPath

    if (Test-Path $BuildDir) { Remove-Item -Recurse -Force $BuildDir }
    New-Item -ItemType Directory -Force -Path $BuildDir, "$BuildDir\gen", "$BuildDir\classes", "$BuildDir\dex", $DistDir | Out-Null

    Write-Host "[1/6] Compiling Android resources ($ScreenVariant)..."
    $ResZip = Join-Path $BuildDir "res_compiled.zip"
    & $Aapt2 compile --dir (Join-Path $AppDir "src\main\res") -o $ResZip
    if ($LASTEXITCODE -ne 0) { throw "aapt2 compile failed" }

    Write-Host "[2/6] Linking resources + offline Chinese handwriting models..."
    $UnsignedResApk = Join-Path $BuildDir "app-res.apk"
    & $Aapt2 link `
        -I $AndroidJar `
        -A (Join-Path $AppDir "src\main\assets") `
        --manifest (Join-Path $AppDir "src\main\AndroidManifest.xml") `
        --java (Join-Path $BuildDir "gen") `
        --min-sdk-version 21 `
        --target-sdk-version 34 `
        --version-code $VersionCode `
        --version-name $VersionName `
        -o $UnsignedResApk `
        $ResZip
    if ($LASTEXITCODE -ne 0) { throw "aapt2 link failed" }

    Write-Host "[3/6] Compiling Java sources..."
    $JavaFiles = @(
        Get-ChildItem (Join-Path $BuildDir "gen") -Filter "*.java" -Recurse | Select-Object -ExpandProperty FullName
        Get-ChildItem (Join-Path $AppDir "src\main\java") -Filter "*.java" -Recurse | Select-Object -ExpandProperty FullName
    )
    $SourcesArgFile = Join-Path $BuildDir "sources.txt"
    $JavaFiles | ForEach-Object { "`"$($_.Replace('\', '/'))`"" } | Set-Content -Encoding ASCII $SourcesArgFile

    & $Javac "-J-Duser.language=en" -source 8 -target 8 -encoding UTF-8 -classpath $AndroidJar -d (Join-Path $BuildDir "classes") "@$SourcesArgFile"
    if ($LASTEXITCODE -ne 0) { throw "javac failed" }

    Write-Host "[4/6] Converting bytecode to DEX with d8..."
    $ClassesJar = Join-Path $BuildDir "classes.jar"
    & $JarTool cf $ClassesJar -C (Join-Path $BuildDir "classes") .
    if ($LASTEXITCODE -ne 0) { throw "jar failed" }
    & $D8 --min-api 21 --lib $AndroidJar --output (Join-Path $BuildDir "dex") $ClassesJar
    if ($LASTEXITCODE -ne 0) { throw "d8 failed" }

    Write-Host "[5/6] Packaging & zipaligning APK (normalizing POSIX asset paths)..."
    $AddDexJava = Join-Path $BuildDir "AddDex.java"
@"
import java.io.*;
import java.nio.file.*;
import java.util.zip.*;
public class AddDex {
    public static void main(String[] args) throws Exception {
        File inApk = new File(args[0]);
        File dexFile = new File(args[1]);
        File outApk = new File(args[2]);
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(inApk));
             ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outApk))) {
            byte[] buf = new byte[16384];
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String normalizedName = entry.getName().replace('\\', '/');
                if ("classes.dex".equals(normalizedName)) continue;
                ZipEntry copy = new ZipEntry(normalizedName);
                if (entry.getMethod() == ZipEntry.STORED) {
                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                    int r;
                    while ((r = zis.read(buf)) != -1) baos.write(buf, 0, r);
                    byte[] data = baos.toByteArray();
                    copy.setMethod(ZipEntry.STORED);
                    copy.setSize(data.length);
                    copy.setCompressedSize(data.length);
                    CRC32 crc = new CRC32();
                    crc.update(data);
                    copy.setCrc(crc.getValue());
                    zos.putNextEntry(copy);
                    zos.write(data);
                } else {
                    zos.putNextEntry(copy);
                    int r;
                    while ((r = zis.read(buf)) != -1) zos.write(buf, 0, r);
                }
                zos.closeEntry();
            }
            ZipEntry dexEntry = new ZipEntry("classes.dex");
            zos.putNextEntry(dexEntry);
            Files.copy(dexFile.toPath(), zos);
            zos.closeEntry();
        }
    }
}
"@ | Set-Content -Encoding ASCII $AddDexJava
    & $Javac "-J-Duser.language=en" $AddDexJava
    $CombinedApk = Join-Path $BuildDir "app-combined.apk"
    & $Java -cp $BuildDir AddDex $UnsignedResApk (Join-Path $BuildDir "dex\classes.dex") $CombinedApk
    if ($LASTEXITCODE -ne 0) { throw "AddDex failed" }

    $AlignedApk = Join-Path $BuildDir "app-aligned.apk"
    & $Zipalign -f -p 4 $CombinedApk $AlignedApk
    if ($LASTEXITCODE -ne 0) { throw "zipalign failed" }

    Write-Host "[6/6] Signing APK (v1 + v2 + v3)..."
    if (-not $KeystorePath) {
        if ($env:WATCH_KEYSTORE_PATH) { $KeystorePath = $env:WATCH_KEYSTORE_PATH }
        else { $KeystorePath = Join-Path $ProjectRoot "local-signing.jks" }
    }
    if (-not $StorePass) { $StorePass = if ($env:WATCH_KEYSTORE_PASS) { $env:WATCH_KEYSTORE_PASS } else { "android" } }
    if (-not $KeyPass) { $KeyPass = $StorePass }
    if (-not (Test-Path $KeystorePath)) {
        & $Keytool -genkeypair -v `
            -keystore $KeystorePath `
            -storepass $StorePass `
            -keypass $KeyPass `
            -alias $KeyAlias `
            -keyalg RSA -keysize 2048 -validity 10000 `
            -dname "CN=WatchHandwriteIME, OU=OpenSource, O=WatchApps, L=Local, ST=Local, C=CN"
        if ($LASTEXITCODE -ne 0) { throw "keytool failed" }
    }

    $FinalApk = Join-Path $DistDir "WatchHandwriteIME-v$VersionName$Suffix.apk"
    & cmd /c "`"$Apksigner`" sign --ks `"$KeystorePath`" --ks-pass pass:$StorePass --key-pass pass:$KeyPass --ks-key-alias $KeyAlias --v1-signing-enabled true --v2-signing-enabled true --v3-signing-enabled true --out `"$FinalApk`" `"$AlignedApk`""
    if ($LASTEXITCODE -ne 0) { throw "apksigner sign failed" }

    & cmd /c "`"$Apksigner`" verify --verbose `"$FinalApk`""
    if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

    $SizeKB = [math]::Round((Get-Item $FinalApk).Length / 1KB, 1)
    Write-Host ""
    Write-Host "SUCCESS! APK built at: $FinalApk ($SizeKB KB)"
} finally {
    Set-Content -Encoding UTF8 -NoNewline -Path $VariantXmlPath -Value $OrigVariantXml
}
