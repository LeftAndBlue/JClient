$env:JAVA_HOME = 'C:\SoftWare\tools\jdk-25.0.5.1+2'
$env:ANDROID_HOME = 'C:\SoftWare\tools\android-sdk'
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$toolsPaths = @(
    "$env:JAVA_HOME\bin",
    "$env:ANDROID_HOME\platform-tools",
    "$env:ANDROID_HOME\cmdline-tools\latest\bin"
)
foreach ($p in $toolsPaths) {
    if (($env:Path -split ';') -notcontains $p) {
        $env:Path = "$p;$env:Path"
    }
}
