# 交叉编译 TinyASR 原生库（Rust cdylib + JNI 桥接）到 Android。
#
# 用法：
#   powershell -ExecutionPolicy Bypass -File native\build-android.ps1                 # 只编 arm64-v8a（真机）
#   powershell -ExecutionPolicy Bypass -File native\build-android.ps1 -Abi x86_64     # 只编 x86_64（模拟器）
#   powershell -ExecutionPolicy Bypass -File native\build-android.ps1 -Abi all        # 两个都编
#
# 产物：
#   app/src/main/jniLibs/<abi>/libtinyasr_android.so  <- Rust 运行时（tinyasr crate 的 C ABI 封装）
#   app/src/main/jniLibs/<abi>/libtinyasr_jni.so   <- JNI 桥接层
#
# 说明：本机 SDK 未安装 CMake，所以这里直接调用 NDK 的 clang++，不走 externalNativeBuild。
[CmdletBinding()]
param(
    [ValidateSet('arm64-v8a', 'x86_64', 'all')]
    [string]$Abi = 'arm64-v8a',

    [string]$NdkPath
)

$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$crateDir = Join-Path $PSScriptRoot 'tinyasr-android'
$includeDir = Join-Path $crateDir 'include'
$jniCpp = Join-Path $root 'app\src\main\cpp\tinyasr_jni.cpp'
$jniLibsRoot = Join-Path $root 'app\src\main\jniLibs'

$abiMap = @{
    'arm64-v8a' = @{ RustTarget = 'aarch64-linux-android'; Triple = 'aarch64-linux-android'; EnvToken = 'AARCH64_LINUX_ANDROID' }
    'x86_64'    = @{ RustTarget = 'x86_64-linux-android'; Triple = 'x86_64-linux-android'; EnvToken = 'X86_64_LINUX_ANDROID' }
}

function Resolve-NdkPath {
    if ($NdkPath) { return (Resolve-Path $NdkPath).Path }
    if ($env:ANDROID_NDK_HOME -and (Test-Path $env:ANDROID_NDK_HOME)) {
        return (Resolve-Path $env:ANDROID_NDK_HOME).Path
    }

    $sdkCandidates = @()
    if ($env:ANDROID_SDK_ROOT) { $sdkCandidates += $env:ANDROID_SDK_ROOT }
    if ($env:ANDROID_HOME) { $sdkCandidates += $env:ANDROID_HOME }

    $localProps = Join-Path $root 'local.properties'
    if (Test-Path $localProps) {
        $line = Get-Content $localProps | Where-Object { $_ -match '^sdk\.dir=' } | Select-Object -First 1
        if ($line) {
            # local.properties 里 Windows 路径是转义的 C\:\\Users\\...
            $sdkCandidates += $line.Substring(8).Trim().Replace('\:', ':').Replace('\\', '\')
        }
    }

    foreach ($sdk in $sdkCandidates) {
        $ndkRoot = Join-Path $sdk 'ndk'
        if (Test-Path $ndkRoot) {
            $latest = Get-ChildItem $ndkRoot -Directory | Sort-Object Name -Descending | Select-Object -First 1
            if ($latest) { return $latest.FullName }
        }
    }
    throw '找不到 Android NDK：请设置 ANDROID_NDK_HOME，或用 -NdkPath 指定。'
}

$ndk = Resolve-NdkPath
$toolBin = Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$clangxx = Join-Path $toolBin 'clang++.exe'
$strip = Join-Path $toolBin 'llvm-strip.exe'
if (-not (Test-Path $clangxx)) { throw "NDK 工具链不完整：$clangxx" }

$installedTargets = (& rustup target list --installed --toolchain stable) -join ' '
$cliAbis = if ($Abi -eq 'all') { @('arm64-v8a', 'x86_64') } else { @($Abi) }

Write-Host "NDK      : $ndk" -ForegroundColor DarkGray
Write-Host "目标 ABI : $($cliAbis -join ', ')" -ForegroundColor DarkGray

foreach ($currentAbi in $cliAbis) {
    $cfg = $abiMap[$currentAbi]
    Write-Host "==> [$currentAbi] 编译 Rust 运行时（$($cfg.RustTarget)）" -ForegroundColor Cyan

    if ($installedTargets -notmatch [regex]::Escape($cfg.RustTarget)) {
        Write-Warning "rustup 未安装 $($cfg.RustTarget)，先执行：rustup target add $($cfg.RustTarget)"
        continue
    }

    $linkerEnv = "CARGO_TARGET_$($cfg.EnvToken)_LINKER"
    Set-Item -Path "env:$linkerEnv" -Value (Join-Path $toolBin "$($cfg.Triple)26-clang.cmd")

    # 官方 tinyasr 用了 AVX-512 / AVX-VNNI 的 target_feature，需要 Rust >= 1.89（这里固定用 stable）
    & cargo +stable build --release --target $cfg.RustTarget --manifest-path (Join-Path $crateDir 'Cargo.toml')
    if ($LASTEXITCODE -ne 0) { throw "cargo build 失败（$currentAbi）" }

    $jniLibDir = Join-Path $jniLibsRoot $currentAbi
    New-Item -ItemType Directory -Force -Path $jniLibDir | Out-Null

    $rustSo = Join-Path $crateDir "target\$($cfg.RustTarget)\release\libtinyasr_android.so"
    if (-not (Test-Path $rustSo)) { throw "未找到 Rust 产物：$rustSo" }
    Copy-Item $rustSo (Join-Path $jniLibDir 'libtinyasr_android.so') -Force

    Write-Host "==> [$currentAbi] 编译 JNI 桥接层" -ForegroundColor Cyan
    $jniSo = Join-Path $jniLibDir 'libtinyasr_jni.so'
    $clangArgs = @(
        "--target=$($cfg.Triple)26",
        '-std=c++17', '-O2', '-fPIC', '-shared', '-fvisibility=hidden',
        # 静态链 libc++，否则产物会依赖 APK 里并不存在的 libc++_shared.so
        '-static-libstdc++',
        '-I', $includeDir,
        '-o', $jniSo, $jniCpp,
        '-L', $jniLibDir, '-ltinyasr_android', '-llog',
        '-Wl,-soname,libtinyasr_jni.so',
        '-Wl,--no-undefined'
    )
    & $clangxx @clangArgs
    if ($LASTEXITCODE -ne 0) { throw "JNI 桥接层编译失败（$currentAbi）" }

    if (Test-Path $strip) {
        & $strip --strip-unneeded $jniSo 2>$null
    }

    foreach ($artifact in @('libtinyasr_android.so', 'libtinyasr_jni.so')) {
        $file = Join-Path $jniLibDir $artifact
        $sizeKb = [math]::Round((Get-Item $file).Length / 1KB, 1)
        Write-Host ("    {0,-18} {1,8} KB" -f $artifact, $sizeKb) -ForegroundColor Green
    }
}

Write-Host ''
Write-Host '完成。真机（arm64-v8a）安装包会包含以上 .so；模拟器（x86_64）需要 -Abi all 才会带上对应库。' -ForegroundColor DarkGray
Write-Host '把约 35MB 的中文模型 model.tzf.gz 放到 app\src\main\assets\tinyasr\ 后，App 会自动从 Mock 切到原生引擎。' -ForegroundColor DarkGray
