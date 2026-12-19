param(
    [string]$Sdk = "$env:LOCALAPPDATA\Android\Sdk",
    [string]$BuildTools = "36.0.0"
)
$ErrorActionPreference = 'Stop'
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    $platform = Join-Path $Sdk 'platforms/android-35/android.jar'
    $d8 = Join-Path $Sdk "build-tools/$BuildTools/lib/d8.jar"
    $versions = Get-Content 'gradle/libs.versions.toml' -Raw -Encoding UTF8
    if ($versions -notmatch '(?m)^kotlin = "([^"]+)"') { throw '未找到 Kotlin 版本' }
    $version = $Matches[1]
    $cache = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { "$env:USERPROFILE\.gradle" }
    $runtime = Get-ChildItem "$cache/caches/modules-2/files-2.1/org.jetbrains.kotlin/kotlin-stdlib/$version/*/kotlin-stdlib-$version.jar" |
        Select-Object -First 1 -ExpandProperty FullName
    $classes = 'app/build/tmp/kotlin-classes/debug'
    $root = "$classes/com/coloros16/liquidglass"
    $sf = Get-ChildItem "$root/sf" -Filter '*.class' | Where-Object Name -Match '^Sf(Band|BlurCall|RegionMask)'
    $island = Get-ChildItem "$root/engine","$root/ui" -Filter 'Seedling*.class' |
        Where-Object Name -Match '^Seedling(Capsule|Activity|Kind|Element|Progress|Compact|Expanded|Template|Action|Layout|Cutout|Timer|OpenSource|Demo)'
    if (!$runtime -or !$island -or !$sf) { throw '请先通过统一构建入口编译 Debug 代码' }
    $out = New-Item -ItemType Directory -Force -Path '_logs/graphics-probes'
    javac.exe --release 11 -encoding UTF-8 -cp "$platform;$classes;$runtime" -d $out.FullName scripts/SfRegionProbe.java scripts/SeedlingCapsuleProbe.java
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    $inputs = @("$out/SfRegionProbe.class", "$out/SeedlingCapsuleProbe.class") + $sf.FullName + $island.FullName
    java.exe -cp $d8 com.android.tools.r8.D8 --min-api 33 --lib $platform --output "$out/probes.zip" $inputs $runtime
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    Get-Item "$out/probes.zip" | Select-Object FullName, Length
} finally {
    Pop-Location
}
