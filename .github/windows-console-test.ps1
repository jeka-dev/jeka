# Checks what JeKa shows in real Windows consoles, by reading their screen: the output of a CI step is redirected, so it
# tells nothing about encodings. Needs the JeKa distribution to be built. Run by windows.yml.
param([string]$jekaBin = "$PSScriptRoot\..\core\jeka-output\distrib\bin")

$ErrorActionPreference = "Stop"
$jekaBin = (Resolve-Path $jekaBin).Path
$dir = Join-Path ([System.IO.Path]::GetTempPath()) "jeka-console-test"
if (Test-Path $dir) { Remove-Item -Recurse -Force $dir }
New-Item -ItemType Directory "$dir\jeka-src" | Out-Null

# '\u00e9' is an e with an acute accent
Set-Content -Encoding ascii "$dir\jeka-src\HelloKBean.java" @'
import dev.jeka.core.api.system.JkLog;
import dev.jeka.core.tool.KBean;
class HelloKBean extends KBean {
    public void hi() {
        JkLog.startTask("log");
        JkLog.info("logged [\u00e9]");
        JkLog.endTask();
        System.out.println("direct [\u00e9]");
    }
}
'@

# A program run with '-p', which writes in the encoding of the console
Set-Content -Encoding ascii "$dir\Prog.java" @'
public class Prog {
    public static void main(String[] args) {
        System.out.println("program [\u00e9]");
    }
}
'@
New-Item -ItemType Directory "$dir\classes", "$dir\jeka-output" | Out-Null
& "$env:JAVA_HOME\bin\javac" -d "$dir\classes" "$dir\Prog.java"
& "$env:JAVA_HOME\bin\jar" cfe "$dir\jeka-output\prog.jar" Prog -C "$dir\classes" .
if ($LASTEXITCODE -ne 0) { throw "Can't build the program" }

# Writes the text of the screen of its console, then the code page
Set-Content -Encoding ascii "$dir\dump.ps1" @'
param([string]$file)
$ui = $Host.UI.RawUI
$rect = New-Object System.Management.Automation.Host.Rectangle 0, 0, ($ui.BufferSize.Width - 1), $ui.CursorPosition.Y
$cells = $ui.GetBufferContents($rect)
$lines = for ($y = 0; $y -lt $cells.GetLength(0); $y++) {
  (-join (0..($cells.GetLength(1) - 1) | ForEach-Object { $cells[$y, $_].Character })).TrimEnd()
}
$lines += "codepage=" + ((chcp.com) -replace '\D', '')
[System.IO.File]::WriteAllLines($file, [string[]]$lines)
'@

$jekaArgs = "hello: hi --duration"
Set-Content -Encoding ascii "$dir\cmd.bat" "@chcp 850 >nul`r`n@call `"$jekaBin\jeka.bat`" $jekaArgs`r`n@call `"$jekaBin\jeka.bat`" -p`r`n@powershell -ExecutionPolicy Bypass -File `"$dir\dump.ps1`" `"$dir\out.txt`""
Set-Content -Encoding ascii "$dir\ps.ps1" "chcp 850 | Out-Null`r`n& `"$jekaBin\jeka.ps1`" $jekaArgs`r`n& `"$jekaBin\jeka.ps1`" -p`r`n& `"$dir\dump.ps1`" `"$dir\out.txt`""

$accent = [string][char]0xe9
$stopwatch = [string][char]0x23f1
$failures = 0
foreach ($shell in "cmd", "powershell", "pwsh") {
  foreach ($windowsTerminal in $true, $false) {
    if ($windowsTerminal) { $env:WT_SESSION = "test" } else { Remove-Item Env:WT_SESSION -ErrorAction SilentlyContinue }
    Remove-Item "$dir\out.txt" -ErrorAction SilentlyContinue
    if ($shell -eq "cmd") {
      $process = Start-Process cmd -ArgumentList "/c", "$dir\cmd.bat" -WorkingDirectory $dir -PassThru
    } else {
      $process = Start-Process $shell -ArgumentList "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", "$dir\ps.ps1" -WorkingDirectory $dir -PassThru
    }
    if (-not $process.WaitForExit(120000)) { $process.Kill() }
    $text = if (Test-Path "$dir\out.txt") { [System.IO.File]::ReadAllText("$dir\out.txt") } else { "" }
    $duration = if ($windowsTerminal) { "Total Duration $stopwatch" } else { "Total Duration: " }
    $missing = @("logged [$accent]", "direct [$accent]", "program [$accent]", $duration, "codepage=850") | Where-Object { -not $text.Contains($_) }
    $name = "$shell, Windows Terminal: $windowsTerminal"
    if ($missing) {
      $failures++
      Write-Host "FAILED - $name - missing: $($missing -join ' | ')"
    } else {
      Write-Host "OK - $name"
    }
    # Non-ASCII characters as codes: this output is not a console
    Write-Host ([regex]::Replace($text, '[^\x00-\x7F]', { param($m) '<U+{0:X4}>' -f [int]$m.Value[0] }))
  }
}
Remove-Item Env:WT_SESSION -ErrorAction SilentlyContinue
if ($failures -gt 0) { throw "$failures console(s) show wrong characters" }
