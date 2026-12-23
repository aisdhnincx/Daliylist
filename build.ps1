param(
    [string]$Sdk = $env:ANDROID_HOME,
    [string]$Jdk = $env:JAVA_HOME,
    [switch]$SkipTests
)
$ErrorActionPreference = 'Stop'
if (!(Test-Path "$Sdk/platforms")) { throw 'Set -Sdk to your Android SDK directory.' }
if (!(Test-Path "$Jdk/bin/javac.exe")) { throw 'Set -Jdk to JDK 17.' }
$env:JAVA_HOME = $Jdk
$env:Path = "$Jdk/bin;$env:Path"
$platform = Get-ChildItem "$Sdk/platforms" -Directory | Where-Object { $_.Name -match '^android-(\d+)$' -and [int]$Matches[1] -ge 35 } | Sort-Object { [int]($_.Name.Split('-')[1]) } -Descending | Select-Object -First 1
$bt = (Get-ChildItem "$Sdk/build-tools" -Directory | Where-Object { $_.Name -match '^\d+\.\d+\.\d+$' } | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1).FullName
$android = Join-Path $platform.FullName 'android.jar'
$src = Join-Path $PSScriptRoot 'app/src/main'
$out = Join-Path $PSScriptRoot 'build'
$tmp = Join-Path $out ([guid]::NewGuid().ToString())
New-Item "$tmp/classes","$tmp/dex","$tmp/gen","$tmp/tests" -ItemType Directory -Force | Out-Null
function Run($exe, [string[]]$params) { & $exe @params; if ($LASTEXITCODE -ne 0) { throw "$exe failed ($LASTEXITCODE)" } }
Run "$bt/aapt2.exe" @('compile','--dir',"$src/res",'-o',"$tmp/res.zip")
Run "$bt/aapt2.exe" @('link','-o',"$tmp/base.apk",'-I',$android,'--manifest',"$src/AndroidManifest.xml",'-A',"$src/assets",'--java',"$tmp/gen",'--version-code','9','--version-name','1.5.1',"$tmp/res.zip")
$files = @(Get-ChildItem "$src/java","$tmp/gen" -Recurse -Filter *.java | ForEach-Object FullName)
Run "$Jdk/bin/javac.exe" (@('-encoding','UTF-8','-source','8','-target','8','-classpath',$android,'-d',"$tmp/classes") + $files)
Run "$Jdk/bin/jar.exe" @('cf',"$tmp/app.jar",'-C',"$tmp/classes",'.')
Run "$bt/d8.bat" @('--min-api','26','--lib',$android,'--output',"$tmp/dex","$tmp/app.jar")
Run "$Jdk/bin/jar.exe" @('uf',"$tmp/base.apk",'-C',"$tmp/dex",'classes.dex')
Run "$bt/zipalign.exe" @('-f','4',"$tmp/base.apk","$tmp/aligned.apk")
$key = "$out/debug.jks"
if (!(Test-Path $key)) { Run "$Jdk/bin/keytool.exe" @('-genkeypair','-keystore',$key,'-storepass','android','-keypass','android','-alias','androiddebugkey','-dname','CN=Android Debug','-keyalg','RSA','-validity','10000') }
Run "$bt/apksigner.bat" @('sign','--ks',$key,'--ks-pass','pass:android','--out',"$out/daliylist-debug.apk","$tmp/aligned.apk")
Run "$bt/apksigner.bat" @('verify','--verbose',"$out/daliylist-debug.apk")
if (!$SkipTests) {
    Run "$Jdk/bin/javac.exe" @('-encoding','UTF-8','-classpath',"$tmp/classes",'-d',"$tmp/tests","$PSScriptRoot/tests/RulesTest.java")
    Run "$Jdk/bin/java.exe" @('-classpath',"$tmp/classes;$tmp/tests",'app.daliylist.RulesTest')
}
Write-Output "$out/daliylist-debug.apk"
