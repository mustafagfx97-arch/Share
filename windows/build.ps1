$ErrorActionPreference = 'Stop'
$compiler = (& "${env:ProgramFiles(x86)}\Microsoft Visual Studio\Installer\vswhere.exe" -latest -products '*' -find 'MSBuild\**\Bin\Roslyn\csc.exe' | Select-Object -First 1)
if (-not $compiler) { throw 'Roslyn compiler missing' }
$common = @('/nologo','/unsafe','/langversion:latest','/platform:x64','/optimize+','/deterministic','/r:System.dll','/r:System.Core.dll','/r:System.Xml.dll','/r:System.Security.dll','windows/Wire.cs','windows/Host.cs','windows/Quick.cs','windows/WifiJoin.cs')
& $compiler @common /out:Interop.exe windows/Interop.cs
if ($LASTEXITCODE) { throw 'Interop build failed' }
$src = 'app/src/main/java/com/directlink'
javac -encoding UTF-8 -d . "$src/Control.java" "$src/Wire.java" "$src/DeskWire.java" "$src/Transfer.java" "$src/PairPassword.java" windows/Interop.java
if ($LASTEXITCODE) { throw 'Java build failed' }
$server = Start-Process -FilePath .\Interop.exe -PassThru -NoNewWindow
try {
    for ($i=0; $i -lt 300; $i++) {
        if (Test-Path host.ready) { break }
        if ($server.HasExited) { throw 'Test server failed' }
        Start-Sleep -Milliseconds 100
    }
    java -cp . com.directlink.Interop
    if ($LASTEXITCODE) { throw 'Protocol checks failed' }
    if (-not $server.WaitForExit(30000) -or $server.ExitCode -ne 0) { throw 'No Windows receipt' }
} finally {
    if (-not $server.HasExited) { $server.Kill() }
}
$meta = (Get-ChildItem "${env:ProgramFiles(x86)}\Windows Kits\10\UnionMetadata\10.*\Windows.winmd" | Sort-Object FullName -Descending | Select-Object -First 1).FullName
if (-not $meta) { throw 'Windows 10 SDK metadata missing' }
$facade = "${env:ProgramFiles(x86)}\Reference Assemblies\Microsoft\Framework\.NETFramework\v4.8\Facades"
& $compiler @common "/r:$meta" "/r:$facade\System.Runtime.dll" "/r:$facade\System.Runtime.InteropServices.WindowsRuntime.dll" windows/Phones.cs /debug:pdbonly /target:winexe /r:System.Windows.Forms.dll /r:System.Drawing.dll /out:DirectLink-Windows-x64.exe windows/Desktop.cs
if ($LASTEXITCODE) { throw 'Windows desktop build failed' }
$check=Start-Process .\DirectLink-Windows-x64.exe -ArgumentList '--smoke' -PassThru -Wait
if ($check.ExitCode -ne 0) {
    if(Test-Path ui-error.txt){ Get-Content ui-error.txt }
    throw 'Windows smoke test failed'
}
Write-Host "PASS Windows forms, WinRT buffers, phone picker, DPAPI, file choice, tray background and restore"
Get-FileHash DirectLink-Windows-x64.exe | Format-List
