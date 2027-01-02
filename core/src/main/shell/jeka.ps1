#Requires -Version 5

#
# Copyright 2014-2024  the original author or authors.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#       https://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
#  limitations under the License.
#

#
# Author : Jérôme Angibaud
#
# Execute JeKa by Downloading requiered potentialy missing dependencies (JDK, JeKa version)
# The passed arguments are interpolated then passed to JeKA engine.
#
# To know how to use JeKa, don't read this script: run 'jeka --help', or 'jeka --llms' if you are an AI agent.
#

function MessageInfo {
  param([string]$msg)
  if ($global:QuietFlag -ne $true) {
    [Console]::Error.WriteLine($msg)
  }

}

function MessageVerbose {
  param([string]$msg)

  if (($VerbosePreference -eq "Continue") -and ($global:QuietFlag -ne $true)) {
    [Console]::Error.WriteLine("Verbose: " + $msg)
  }

}

# Writes to stderr, as 'msg' does in the bash script, so callers collecting stderr get the message
function Write-ErrorLine {
  param([string]$msg)

  $previousColor = $null
  try {
    $previousColor = [Console]::ForegroundColor
    [Console]::ForegroundColor = 'Red'
  } catch {
    # No console attached: write without color
  }
  [Console]::Error.WriteLine($msg)
  if ($null -ne $previousColor) {
    [Console]::ForegroundColor = $previousColor
  }
}

function Exit-Error {
  param([string]$msg)

  Write-ErrorLine $msg
  exit 1
}

function Get-JekaUserHome {
  if ([string]::IsNullOrEmpty($env:JEKA_USER_HOME)) {
    return "$env:USERPROFILE\.jeka"
  }
  else {
    return $env:JEKA_USER_HOME
  }
}

function Get-CacheDir([string]$jekaUserHome) {
  if ([string]::IsNullOrEmpty($env:JEKA_CACHE_DIR)) {
    return $jekaUserHome + "\cache"
  }
  else {
    return $env:JEKA_CACHE_DIR
  }
}

class BaseDirResolver {
  [string]$url
  [string]$cacheDir
  [bool]$updateFlag

  static [string[]] $Protocols = @('https://', 'ssh://', 'git://', 'git@')

  BaseDirResolver([string]$url, [string]$cacheDir, [bool]$updateFlag) {
    $this.url = $url
    $this.cacheDir = $cacheDir
    $this.updateFlag = $updateFlag
  }

  [string] GetPath() {
    if ($this.url -eq '') {
      return $PWD.Path
    }
    if ($this.IsGitRemote() -eq $false) {
      return $this.url
    }
    $path = $this.cacheDir + "\git\" + $this.FolderName()
    # git clones into an empty directory: the one a failed clone left, or that Windows doesn't delete because it is the
    # current directory of a program
    if ($this.HasContent($path)) {
      if ($this.updateFlag) {
        MessageInfo "Deleting the cached clone $path, to clone $($this.SubstringBeforeHash()) again (-u option)"
        Remove-Item -Path $path -Recurse -Force -ErrorAction SilentlyContinue
        if ($this.HasContent($path)) {
          Exit-Error ("Cannot delete $path. Close the programs that use it (terminal, IDE, Gradle daemon...), " +
                  "then try again.")
        }
        $this.GitClone($path)
      }
    } else {
      $this.GitClone($path)
    }
    return $path
  }

  hidden [bool] HasContent([string]$path) {
    return [System.IO.Directory]::Exists($path) -and
            [System.IO.Directory]::GetFileSystemEntries($path).Length -gt 0
  }

  hidden [void] GitClone([string]$path) {
    $branch = $this.SubstringAfterHash()
    $repoUrl = $this.SubstringBeforeHash()
    MessageInfo "Git clone $repoUrl"

    # Arguments as arrays, not command strings: a path with spaces stays one argument
    if ($branch -match '^[0-9a-fA-F]{40}$') {
      # A single commit: 'git clone' accepts branches and tags only
      $gitCommands = @(
        @('init', '--quiet', $path),
        @('-C', $path, 'remote', 'add', 'origin', $repoUrl),
        @('-C', $path, 'fetch', '--quiet', '--no-tags', '--depth', '1', 'origin', $branch),
        @('-C', $path, '-c', 'advice.detachedHead=false', 'checkout', '--quiet', 'FETCH_HEAD')
      )
    } else {
      $gitArgs = @('clone', '--quiet', '-c', 'advice.detachedHead=false', '--depth', '1')
      if (-not [string]::IsNullOrEmpty($branch)) {
        $gitArgs += @('--branch', $branch)
      }
      $gitArgs += @($repoUrl, $path)
      $gitCommands = @(,$gitArgs)
    }

    # Windows PowerShell 5.1 turns what a native command writes on stderr into errors, which stop the script as
    # $ErrorActionPreference is 'Stop': a git warning would make the clone fail. The exit code of git tells it.
    # Assigned here, the preference applies to this method only.
    $ErrorActionPreference = 'Continue'
    # Lines of stderr come as error records: an empty one would print as its exception type
    $exitCode = 0
    foreach ($gitCommand in $gitCommands) {
      & git @gitCommand 2>&1 | ForEach-Object {
        if ($_ -is [System.Management.Automation.ErrorRecord]) { MessageInfo $_.Exception.Message } else { MessageInfo "$_" }
      }
      $exitCode = $LASTEXITCODE
      if ($exitCode -ne 0) {
        break
      }
    }
    if ($exitCode -ne 0) {
      # Otherwise, the next run would take the partial clone as the cached one
      Remove-Item -Path $path -Recurse -Force -ErrorAction SilentlyContinue
      if ($branch -match '^[0-9a-fA-F]{7,39}$') {
        MessageInfo "If '$branch' is a commit, give its full hash (40 characters)."
      }
      throw "Git clone of $repoUrl failed with exit code $exitCode."
    }
  }

  hidden [bool] IsGitRemote() {
    return [BaseDirResolver]::IsGitRemote($this.url)
  }

  hidden [string] SubstringBeforeHash() {
    return $this.url.Split('#')[0]
  }

  hidden [string] SubstringAfterHash() {
    return $this.url.Split('#')[1]
  }

  hidden [string] FolderName() {
    $trimmedUrl = [BaseDirResolver]::ProtocolLess($this.url)

    # replace '/' by '_'
    $folderName = $trimmedUrl -replace '/', '_'
    return $folderName
  }

  static [string] ProtocolLess([string]$url) {
    $trimmedUrl = $url
    foreach ($protocol in [BaseDirResolver]::Protocols) {
      $trimmedUrl = $trimmedUrl -replace [regex]::Escape($protocol), ''
    }
    return $trimmedUrl
  }

  static [bool] IsGitRemote([string]$remoteArg) {
    $gitUrlRegex = '(https?://*)|^(ssh://*)|^(git://*)|^(git@[^:]+:*)$'
    $myUrl = $remoteArg
    if ($myUrl -match $gitUrlRegex) {
      return $true;
    } else {
      return $false;
    }
  }

}

class CmdLineArgs {
  [Array]$args

  CmdLineArgs([Array]$arguments) {
    $this.args = $arguments
  }

  [string] GetSystemProperty([string]$propName) {
    $prefix = "-D$propName="
    foreach ($arg in $this.args) {
      if ($arg -eq $null) {
        continue
      }
      if ( $arg.StartsWith($prefix) ) {
        return $arg.Replace($prefix, "")
      }
    }
    return $null
  }

 [int] GetIndexOfFirstOf([Array]$candidates) {
    foreach ($arg in $candidates) {
      $index = $this.args.IndexOf($arg)
      if ($index -ne -1) {
        return $index
      }
    }
    return -1
  }

  [string] GetRemoteBaseDirArg() {
    $remoteArgs= @("-r", "--remote", "-ru", "-ur")
    $remoteIndex= $this.GetIndexOfFirstOf($remoteArgs)
    if ($remoteIndex -eq -1) {
      return $null
    }
    $candidate = $this.args[$remoteIndex + 1]
    if ($candidate -eq "-u" -or $candidate -eq "--update") {
      $candidate = $this.args[$remoteIndex + 2]
    }
    return $candidate
  }

  [array] GetProgramArgs() {
    $index = $this.GetProgramArgIndex() + 1
    return $this.args[$index..$this.args.Length]
  }

  [array] GetPriorProgramArgs() {
    $index = $this.GetProgramArgIndex() - 1
    if ($index -lt 0) {
      return @()
    }
    return $this.args[0..$index]
  }

  [bool] IsUpdateFlagPresent() {
    $remoteArgs= @("-ru", "-ur", "-u", "--update")
    $remoteIndex= $this.GetIndexOfFirstOf($remoteArgs)
    return ($remoteIndex -ne -1)
  }

  [bool] IsQuietFlagPresent() {
    return $this.IsFlagBeforeProgram(@("-q", "--quiet"))
  }

  [bool] IsVerboseFlagPresent() {
    return $this.IsFlagBeforeProgram(@("-v", "--verbose", "--debug"))
  }

  # Arguments after '-p' belong to the program
  [bool] IsFlagBeforeProgram([array]$flags) {
    $flagIndex = -1
    foreach ($flag in $flags) {
      $index = $this.args.IndexOf($flag)
      if (($index -ne -1) -and (($flagIndex -eq -1) -or ($index -lt $flagIndex))) {
        $flagIndex = $index
      }
    }
    if ($flagIndex -eq -1) {
      return $false
    }
    $programIndex = $this.GetProgramArgIndex()
    return ($programIndex -eq -1) -or ($flagIndex -lt $programIndex)
  }

  [bool] IsProgramFlagPresent() {
    $remoteIndex= $this.GetProgramArgIndex()
    return ($remoteIndex -ne -1)
  }

  [bool] IsCleanFlagPresent() {
    return $this.IsFlagBeforeProgram(@("-c", "--clean"))
  }

  [array] FilterOutSysProp() {
    $result = @()
    foreach ($item in $this.args) {
      if (!($item.StartsWith("-D") -AND ($item.Contains("="))) ) {
        $result += $item
      }
    }
    return $result
  }

  [array] FilterInSysProp() {
    $result = @()
    foreach ($item in $this.args) {
      if ($item.StartsWith("-D") -AND ($item.Contains("=")) ) {
        $result += $item
      }
    }
    return $result
  }

  hidden [Int16] GetProgramArgIndex() {
    $remoteArgs= @("-p", "--program")
    return $this.GetIndexOfFirstOf($remoteArgs)
  }

}

class Props {
  [CmdLineArgs]$cmdLineArgs
  [string]$baseDir
  [string]$globalPropFile

  Props([CmdLineArgs]$cmdLineArgs, [string]$baseDir, [string]$globalPropFile ) {
    $this.cmdLineArgs = $cmdLineArgs
    $this.baseDir = $baseDir
    $this.globalPropFile = $globalPropFile
  }

  [string] GetValue([string]$propName) {
    return $this.GetValue($propName, $true)
  }

  # 'withLocal': whether to look in the jeka.local.properties of the build root (the topmost dir of the
  # jeka.properties chain), after the command line and the environment, before the jeka.properties files.
  [string] GetValue([string]$propName, [bool]$withLocal) {
    $cmdArgsValue = $this.cmdLineArgs.GetSystemProperty($propName)
    if ($cmdArgsValue -ne '') {
      return $cmdArgsValue
    }
    $envValue = [Environment]::GetEnvironmentVariable($propName)
    if ($envValue) {
      return $envValue
    }
    $envVarName = [Props]::ToEnvironmentVariable($propName)
    $envValue = [Environment]::GetEnvironmentVariable($envVarName)
    if ($envValue) {
      return $envValue
    }

    if ($withLocal) {
      $rootDir = $this.baseDir
      while (-not [Props]::IsDeclaredRoot($rootDir) -and (Test-Path ($rootDir + '\..\jeka.properties'))) {
        $rootDir = $rootDir + '\..'
      }
      $localValue = [Props]::GetValueFromFile($rootDir + '\jeka.local.properties', $propName)
      if (-not [string]::IsNullOrEmpty($localValue)) {
        return $localValue
      }
    }

    $jekaPropertyFilePath = $this.baseDir + '\jeka.properties'
    $value = [Props]::GetValueFromFile($jekaPropertyFilePath, $propName)
    if ('' -eq $value) {
      $parentDir = $this.baseDir + '\..'
      $parentJekaPropsFile = $parentDir + '\jeka.properties'
      if (-not [Props]::IsDeclaredRoot($this.baseDir) -and (Test-Path $parentJekaPropsFile)) {
        $parentDirProps = [Props]::new($this.cmdLineArgs, $parentDir, $this.globalPropFile)
        $value = $parentDirProps.GetValue($propName, $false)
      } else {
        $value = [Props]::GetValueFromFile($this.globalPropFile, $propName)
      }
    }
    return $value
  }

  # True if the jeka.properties file of the directory declares 'jeka.root=true': the directory inherits nothing from
  # the jeka.properties of its parents, and is the root of its build.
  static [bool] IsDeclaredRoot([string]$dir) {
    $file = $dir + '\jeka.properties'
    $value = [Props]::GetValueFromFile($file, 'jeka.root')
    if ([string]::IsNullOrEmpty($value)) {
      $value = [Props]::GetValueFromFile($file, '_jeka.root')
    }
    return ($null -ne $value) -and ($value.Trim() -eq 'true')
  }

  # Same as GetValue, with the '${NAME}' references replaced as Interpolate does.
  [string] GetInterpolatedValue([string]$propName) {
    return $this.Interpolate($propName, $this.GetValue($propName))
  }

  # Replaces the '${NAME}' references of a value by the value of the property or environment variable NAME, as
  # JeKa does. An undefined reference is replaced by nothing, with a warning. Several passes, as a referenced value
  # may hold references too; the limit stops cycles.
  [string] Interpolate([string]$propName, [string]$value) {
    for ($pass = 0; $pass -lt 10 -and $value -match '\$\{[^}]*\}'; $pass++) {
      $result = New-Object System.Text.StringBuilder
      $rest = $value
      while ($true) {
        $start = $rest.IndexOf('${')
        if ($start -lt 0) {
          break
        }
        $end = $rest.IndexOf('}', $start + 2)
        if ($end -lt 0) {
          break
        }
        [void]$result.Append($rest.Substring(0, $start))
        $token = $rest.Substring($start + 2, $end - $start - 2)
        $tokenValue = $this.GetValue($token)
        if ([string]::IsNullOrEmpty($tokenValue)) {
          Write-ErrorLine "Property '$propName' references '`${$token}' which is not defined: ignored."
        }
        [void]$result.Append($tokenValue)
        $rest = $rest.Substring($end + 1)
      }
      $value = $result.ToString() + $rest
    }
    return $value
  }

  [string] GetValueOrDefault([string]$propName, [string]$defaultValue) {
    $value = $this.GetValue($propName)
    if ($value -eq '') {
      return $defaultValue
    } else {
      return $value
    }
  }

  [CmdLineArgs] InterpolatedCmdLine() {
    $result = @()
    foreach ($arg in $this.cmdLineArgs.args) {
      if ($arg -like "::*") {
        $propKey= ( "jeka.cmd." + $arg.Substring(2) )
        $propValue= $this.GetValue($propKey)
        if ('' -ne $propValue) {
          $valueArray= [Props]::ParseCommandLine($propValue)
          $result += $valueArray
        } else {
          $result += $arg
        }
      } else {
        $result += $arg
      }
    }
    return [CmdLineArgs]::new($result)
  }

  # Splits a line in words, as the JeKa engine does (StringUtils.parseCommandline): spaces separate words,
  # unless they are in single or double quotes, which are removed. Nothing else is interpreted.
  static [array] ParseCommandLine([string]$cmdLine) {
    $words = New-Object System.Collections.Generic.List[string]
    $word = New-Object System.Text.StringBuilder
    $quote = [char]0
    $hasWord = $false
    foreach ($c in $cmdLine.ToCharArray()) {
      if ($quote -ne [char]0) {
        if ($c -eq $quote) {
          $quote = [char]0
        } else {
          [void]$word.Append($c)
        }
      } elseif ($c -eq [char]"'" -or $c -eq [char]'"') {
        $quote = $c
        $hasWord = $true
      } elseif ($c -eq [char]' ') {
        if ($hasWord) {
          $words.Add($word.ToString())
          [void]$word.Clear()
          $hasWord = $false
        }
      } else {
        [void]$word.Append($c)
        $hasWord = $true
      }
    }
    if ($hasWord) {
      $words.Add($word.ToString())
    }
    return $words.ToArray()
  }

  static [string] GetValueFromFile([string]$filePath, [string]$propertyName) {
    if (! [System.IO.File]::Exists($filePath)) {
      return $null
    }
    $data = [System.IO.File]::ReadAllLines($filePath)
    # As java.util.Properties: 'key=value', 'key = value', 'key: value' or 'key value', possibly indented
    $pattern = '^\s*' + [regex]::Escape($propertyName) + '(\s*[=:]\s*|\s+)(.*)$'
    foreach ($line in $data) {
      if ($line -match $pattern) {
        return $Matches[2]
      }
    }
    return $null
  }

  static [string] ToEnvironmentVariable([string]$propertyName) {
    return $propertyName.ToUpper().Replace(".", "_").Replace("-", "_")
  }

  static addOrAppendProperty([string]$file, [string]$propName, [string]$value) {
    $lines = Get-Content $file
    $updated = $false

    for ($i = 0; $i -lt $lines.Count; $i++) {
      if ($lines[$i] -match "^\s*${propName}\s*=") {
        $parts = $lines[$i] -split '=', 2
        $currentValue = $parts[1].Trim()
        if (-not ($currentValue -match "(^|\s)$([regex]::Escape($value))($|\s)")) {
          $newValue = "$currentValue $value".Trim()
          $lines[$i] = "$propName=$newValue"
        }
        $updated = $true
        break
      }
    }
    if (-not $updated) {
      $lines += "$propName=$value"
    }
    Set-Content -Path $file -Value $lines
  }

}

class Jdks {
  [Props]$Props
  [string]$CacheDir
  [bool]$forProg
  [string]$cachedJavaVersion

  Jdks([Props]$props, [string]$cacheDir) {
    $this.Props = $props
    $this.CacheDir = $cacheDir
    $this.forProg = $false
  }

  [string] GetJavaCmd() {
    $javaHome = $this.JavaHome()
    $javaExe = $this.JavaExe($javaHome)
    return $javaExe
  }

  SetForProg([bool]$forProg) {
    $this.forProg = $forProg
  }

  [string] getDeclaredJavaVersion() {
      if (![string]::IsNullOrEmpty($this.cachedJavaVersion)) {
          return $this.cachedJavaVersion
      }
      $this.cachedJavaVersion = ($this.Props.GetValueOrDefault("jeka.java.version", "21"));
      if ($this.cachedJavaVersion.StartsWith(".")) {
          Exit-Error "Invalid jeka.java.version: cannot be '.'. Please, change it in jeka.properties file."
      }
      if ($this.cachedJavaVersion -notmatch '^[0-9]') {
          Exit-Error "Error: jeka.java.version='$($this.cachedJavaVersion)' must start with a digit. Please check your jeka.properties file."
      }
      return $this.cachedJavaVersion
  }

  hidden Install([string]$distrib, [string]$version, [string]$targetDir) {
    MessageInfo "Downloading JDK $distrib $version. It may take a while..."
    $query="distro=$distrib&javafx_bundled=false&libc_type=c_std_lib&archive_type=zip&operating_system=windows&package_type=jdk&version=$version&architecture=x64&latest=available"
    $jdkurl="https://api.foojay.io/disco/v3.0/directuris?$query"

    # The JDK is verified against the checksum foojay publishes for it, if any
    $package = $this.FindPackage($query)
    if ($null -ne $package) {
      $jdkurl = $package.url
    } else {
      MessageInfo "No checksum available for this JDK: it is downloaded without verification."
    }
    MessageVerbose "Downloading from $jdkurl"
    $zipExtractor = [ZipExtractor]::new($jdkurl, $targetDir)
    if ($null -ne $package) {
      $zipExtractor.checksum = $package.checksum
      $zipExtractor.checksumAlgo = $package.algo
    }
    $zipExtractor.ExtractRootContent()
  }

  # Asks foojay for the JDK package matching the query: its download url and the checksum foojay publishes for it.
  # The checksum comes from foojay, when the JDK itself is served by the site of its vendor.
  # Returns $null if the package or its checksum is unknown.
  # Keep in sync with 'find_jdk_package' of the jeka bash script
  hidden [hashtable] FindPackage([string]$query) {
    $webClient = New-Object System.Net.WebClient
    $webClient.Headers.Add("User-Agent", "jeka")  # the snapshot repository of Maven Central refuses requests without it
    try {
      $packages = $webClient.DownloadString("https://api.foojay.io/disco/v3.0/packages?$query") | ConvertFrom-Json
      $id = [string]$packages.result[0].id
      if ($id -notmatch '^[0-9a-f]+$') {
        return $null
      }
      $info = ($webClient.DownloadString("https://api.foojay.io/disco/v3.0/ids/$id") | ConvertFrom-Json).result[0]
      $uri = [string]$info.direct_download_uri
      $checksum = ([string]$info.checksum).ToLowerInvariant()
      $algo = ([string]$info.checksum_type).ToLowerInvariant()
      if ($uri -notmatch '^https://\S+$') {
        return $null
      }

      # Some vendors (graalvm, oracle) publish the checksum in a file next to the JDK: foojay gives its url only.
      # It is taken only from the host serving the JDK.
      $checksumUri = [string]$info.checksum_uri
      if ([String]::IsNullOrEmpty($checksum) -and ($checksumUri -match '^https://\S+$') -and
          (([Uri]$checksumUri).Authority -eq ([Uri]$uri).Authority)) {
        $content = [string]$webClient.DownloadString($checksumUri)
        $checksum = ($content.Trim() -split '\s+', 2)[0].ToLowerInvariant()
      }
      if ((($algo -eq 'sha256') -and ($checksum -match '^[0-9a-f]{64}$')) -or
          (($algo -eq 'sha1') -and ($checksum -match '^[0-9a-f]{40}$'))) {
        return @{ url = $uri; checksum = $checksum; algo = $algo }
      }
    } catch {
      MessageVerbose "Cannot get the JDK checksum from foojay: $($_.Exception.Message)"
    } finally {
      $webClient.Dispose()
    }
    return $null
  }

  hidden [string] CachedJdkDir([string]$version, [string]$distrib) {
    return $this.CacheDir + "\jdks\" + $distrib + "-" + $version
  }

  hidden [string] JavaExe([string]$javaHome) {
    $exePath = $javaHome + "\bin\java.exe"
    if ([System.IO.File]::Exists($exePath)) {
      return $exePath
    }
    return $javaHome + "\jre\bin\java.exe"
  }

  hidden [string] JavaHome() {
    $explicitPath = ($this.Props.GetValue("jeka.jdk.home"))
    if (![string]::IsNullOrEmpty($explicitPath)) {
      return $explicitPath
    }
    $version = ($this.getDeclaredJavaVersion())
    if ($this.forProg) {
      $version = ($this.Props.GetValueOrDefault("@project.javaVersion", $version))
    }

    $distib = ($this.Props.GetValueOrDefault("jeka.java.distrib", "temurin"))

    # The jeka.jdk.xx=path has been explicitly specified in properties
    $explicitPath = ($this.Props.GetValue("jeka.jdk." + $version))
    if (![string]::IsNullOrEmpty($explicitPath)) {
      $javaExeFile = $this.JavaExe($explicitPath)
      if (! [System.IO.File]::Exists($javaExeFile)) {
        Exit-Error "Path for JDK $version does not contain java exe file: $javaExeFile"
      }
      return $explicitPath
    }

    $cachedJdkDir =  $this.CachedJdkDir($version, $distib)
    $javaExeFile = $this.JavaExe($cachedJdkDir)
    if (! [System.IO.File]::Exists($javaExeFile)) {
      $this.Install($distib, $version, $cachedJdkDir)
    }
    return $cachedJdkDir
  }


}

class JekaDistrib {
  [Props]$props
  [String]$cacheDir

  # Set by GetBinDir: true if the distribution was there before this run, and not set by hand
  [bool]$kept = $false

  JekaDistrib([Props]$props, [string]$cacheDir) {
    $this.props = $props
    $this.cacheDir = $cacheDir
  }

  [string] GetBinDir() {
    $specificLocation = $this.props.GetValue("jeka.distrib.location")
    if ($specificLocation -ne '') {
      return $specificLocation
    }
    $jekaVersion = $this.props.GetValue("jeka.version")

    # If version not specified, use jeka jar present in running distrib
    if ($jekaVersion -eq '' -or $jekaVersion -eq '.') {
      $dir = $PSScriptRoot
      $jarFile = $dir + "\dev.jeka.jeka-core.jar"
      if (! [System.IO.File]::Exists($jarFile)) {
        Write-ErrorLine "No Jeka jar file found at $jarFile"
        Write-ErrorLine "This is due that neither jeka.distrib.location nor jeka.version are specified in properties, "
        Write-ErrorLine "and you are probably invoking local 'jeka.ps1'"
        Write-ErrorLine "Specify one the mentionned above properties or invoke 'jeka' if JeKa is installed on host machine."
        exit 1
      }
      $this.kept = $true
      return $dir
    }

    $distDir = $this.cacheDir + "\distributions\" + $jekaVersion
    if ( [System.IO.Directory]::Exists($distDir)) {
      $this.kept = $true
      return "$distDir\bin"
    }

    # 'jeka.distrib.repo' prevails, with the credentials of 'jeka.repos.download'. Otherwise, it is the first
    # repository of 'jeka.repos.download': a URL, with the credentials of 'jeka.repos.download', or a name, with the
    # URL and the credentials of 'jeka.repos.<name>', as JeKa reads them.
    $distRepo = "https://repo.maven.apache.org/maven2"
    $isSnapshot = $jekaVersion.EndsWith("-SNAPSHOT")
    if ($isSnapshot) {
      $distRepo = "https://central.sonatype.com/repository/maven-snapshots"
    }
    $credPrefix = "jeka.repos.download"
    $specificDistRepo = $this.props.GetInterpolatedValue("jeka.distrib.repo")
    if (![String]::IsNullOrWhiteSpace($specificDistRepo)) {
      $distRepo = $specificDistRepo.Trim()
    } else {
      $firstRepo = $this.props.GetInterpolatedValue("jeka.repos.download").Split(',')[0].Trim()
      if ($firstRepo -match '^(http|https|file):') {
        $distRepo = $firstRepo
      } elseif ($firstRepo -ne '' -and $firstRepo -ne 'mavenCentral' -and $firstRepo -ne 'jekaGithub') {
        $credPrefix = "jeka.repos.$firstRepo"
        $distRepo = $this.props.GetInterpolatedValue($credPrefix).Trim()
        if ([String]::IsNullOrWhiteSpace($distRepo)) {
          Exit-Error ("Property jeka.repos.download refers to repository '$firstRepo', which is not defined. " +
                  "Define it with $credPrefix=<url>, or set jeka.distrib.repo=<url>.")
        }
      }
    }
    $distRepo = $distRepo.TrimEnd('/')  # 'https://host/' would give 'https://host//dev/...'
    $versionUrl = "$distRepo/dev/jeka/jeka-core/$jekaVersion"
    $zipExtractor = [ZipExtractor]::new("$versionUrl/jeka-core-$jekaVersion-distrib.zip", $distDir)

    # When set, the distribution is used only if it has this checksum
    $distSha256 = $this.props.GetValue("jeka.distrib.sha256")
    if (![String]::IsNullOrWhiteSpace($distSha256)) {
      $distSha256 = $distSha256.Trim()
      if ($distSha256 -notmatch '^[0-9a-fA-F]{64}$') {
        Exit-Error "Invalid jeka.distrib.sha256 '$distSha256': 64 hexadecimal characters expected."
      }
      $zipExtractor.checksum = $distSha256
      $zipExtractor.checksumAlgo = 'sha256'
    }

    # Manage authorization
    $repoAuthHeader = $this.props.GetInterpolatedValue("$credPrefix.headers.Authorization")
    if (![String]::IsNullOrWhiteSpace($repoAuthHeader)) {
      $zipExtractor.authorisationHeader = $repoAuthHeader
    }
    else {
      $repoUsername = $this.props.GetInterpolatedValue("$credPrefix.username")
      $repoPwd = $this.props.GetInterpolatedValue("$credPrefix.password")
      if (![string]::IsNullOrWhiteSpace($repoUsername) -or ![string]::IsNullOrWhiteSpace($repoPwd)) {
        $credentials = $repoUsername + ":" + $repoPwd
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($credentials)
        $encodedCredential = [Convert]::ToBase64String($bytes)
        $zipExtractor.authorisationHeader  = "Basic " + $encodedCredential
      }
    }

    if ($isSnapshot) {
      $fileVersion = $this.SnapshotFileVersion($versionUrl, $jekaVersion, $zipExtractor.authorisationHeader)
      $zipExtractor.url = "$versionUrl/jeka-core-$fileVersion-distrib.zip"
    }

    $zipExtractor.Extract()
    return "$distDir\bin"
  }

  # Version in the file names of a SNAPSHOT: 'master-SNAPSHOT' gives 'master-20261222.093000-1' in a repository that
  # stores its snapshots with timestamped file names, as its maven-metadata.xml says. Otherwise, the version itself.
  hidden [string] SnapshotFileVersion([string]$versionUrl, [string]$version, [string]$authHeader) {
    $webClient = [System.Net.WebClient]::new()
    $webClient.Headers.Add("User-Agent", "jeka")  # the snapshot repository of Maven Central refuses requests without it
    try {
      if (![String]::IsNullOrWhiteSpace($authHeader)) {
        $webClient.Headers.Add("Authorization", $authHeader)
      }
      [xml]$metadata = $webClient.DownloadString("$versionUrl/maven-metadata.xml").TrimStart([char]0xFEFF)
      $snapshot = $metadata.metadata.versioning.snapshot
      if ($snapshot.timestamp -and $snapshot.buildNumber) {
        return $version.Substring(0, $version.Length - "SNAPSHOT".Length) + $snapshot.timestamp + "-" + $snapshot.buildNumber
      }
    } catch {
      # No metadata: file names are not timestamped
    } finally {
      $webClient.Dispose()
    }
    return $version
  }

  [string] GetJar() {
    return $this.GetBinDir() + "\dev.jeka.jeka-core.jar"
  }
}

class ZipExtractor {
  [string]$url
  [string]$dir
  [string]$authorisationHeader

  # Optional checksum the downloaded file must have, in hexadecimal. Nothing is extracted if it differs.
  [string]$checksum

  # 'sha256' (default) or 'sha1'
  [string]$checksumAlgo

  ZipExtractor([string]$url, [string]$dir) {
    $this.url = $url
    $this.dir = $dir
  }

  # The content is extracted in a temporary directory, moved into place once complete:
  # an interrupted extraction leaves no partial directory.
  ExtractRootContent() {
    $zipFile = $this.Download()
    $partDir = $this.PartDir()
    Expand-Archive -Path $zipFile -DestinationPath $partDir -Force
    Remove-Item -Path $zipFile
    $subDirs = Get-ChildItem -Path $partDir -Directory
    # FullName: as a string, a directory is its name in Windows PowerShell 5.1, but its full path in PowerShell 7
    $root = $subDirs[0].FullName
    MessageVerbose "Moving downloaded JDK $root to $($this.dir)"
    $this.MoveIntoPlace($root)
    Remove-Item -Path $partDir -Recurse -Force
  }

  Extract() {
    $zipFile = $this.Download()
    $partDir = $this.PartDir()
    Expand-Archive -Path $zipFile -DestinationPath $partDir -Force
    Remove-Item -Path $zipFile
    $this.MoveIntoPlace($partDir)
  }

  hidden [string] PartDir() {
    $partDir = "$($this.dir).part-$([System.Diagnostics.Process]::GetCurrentProcess().Id)"
    if (Test-Path -LiteralPath $partDir) {
      Remove-Item -LiteralPath $partDir -Recurse -Force
    }
    return $partDir
  }

  hidden MoveIntoPlace([string]$source) {
    if (Test-Path -LiteralPath $this.dir) {
      Remove-Item -LiteralPath $this.dir -Recurse -Force
    }
    $parent = Split-Path -Parent $this.dir
    if (-not (Test-Path -LiteralPath $parent)) {
      New-Item -ItemType Directory -Path $parent | Out-Null
    }
    Move-Item -LiteralPath $source -Destination $this.dir
  }

  hidden [string] Download() {
    $downloadFile = [System.IO.Path]::GetTempFileName() + ".zip"
    $webClient = New-Object System.Net.WebClient
    $webClient.Headers.Add("User-Agent", "jeka")  # the snapshot repository of Maven Central refuses requests without it
    if (![String]::IsNullOrWhiteSpace($this.authorisationHeader)) {
      $webClient.Headers.Add("Authorization", $this.authorisationHeader)
    }
    # Retries HTTP 408, 429 and 5xx as the jeka script does: waits 1 s, then twice as long at each retry, 6 times
    $delay = 1
    for ($retry = 0; ; $retry++) {
      try {
        $webClient.DownloadFile($this.url, $downloadFile)
        break
      } catch [System.Net.WebException] {
        $webEx = $_.Exception
        $status = 0
        if ($webEx.Response -ne $null) {
          $status = [int]$webEx.Response.StatusCode
        }
        if (($retry -lt 6) -and (($status -eq 408) -or ($status -eq 429) -or (($status -ge 500) -and ($status -le 599)))) {
          MessageVerbose "HTTP $status, retry in $delay s"
          Start-Sleep -Seconds $delay
          $delay = $delay * 2
          continue
        }
        $msg = "Error while downloading : " + $this.url
        Write-Host $msg
        Exit-Error $webEx.Message
      }
    }
    $webClient.Dispose()
    if (![String]::IsNullOrWhiteSpace($this.checksum)) {
      $algo = 'SHA256'
      if ($this.checksumAlgo -eq 'sha1') {
        $algo = 'SHA1'
      }
      $expected = $this.checksum.Trim().ToLowerInvariant()
      $actual = (Get-FileHash -LiteralPath $downloadFile -Algorithm $algo).Hash.ToLowerInvariant()
      if ($actual -ne $expected) {
        Remove-Item -LiteralPath $downloadFile
        Write-ErrorLine "Checksum mismatch for $($this.url)"
        Write-ErrorLine "  expected ${algo}: $expected"
        Write-ErrorLine "  actual   ${algo}: $actual"
        Exit-Error "The file is not the expected one: it has been discarded."
      }
      MessageVerbose "$algo checksum verified for $($this.url)"
    }
    return $downloadFile
  }
}

# Keep in sync with SecurityChecker.java
class TrustedUrl {

  # Returns the git url as [host]/[path], without protocol, user info and tag.
  static [string] Normalize([string]$gitUrl) {
    $u = ($gitUrl.Trim() -split '#', 2)[0]
    $protocolIndex = $u.IndexOf('://')
    $scpLike = $protocolIndex -lt 0
    if (-not $scpLike) {
      $u = $u.Substring($protocolIndex + 3)
    }
    $slashIndex = $u.IndexOf('/')
    $authority = $u
    $path = ''
    if ($slashIndex -ge 0) {
      $authority = $u.Substring(0, $slashIndex)
      $path = $u.Substring($slashIndex)
    }

    # In the 'user@host:path' notation, Git takes the host before the first ':'. What follows is the path,
    # even if it contains a '@': 'git@evil.com:x@github.com/owner/repo' is located on evil.com.
    $hostPart = $authority
    $afterHost = ''
    $scpColonIndex = -1
    if ($scpLike) {
      $scpColonIndex = $authority.IndexOf(':')
    }
    if ($scpColonIndex -ge 0) {
      $hostPart = $authority.Substring(0, $scpColonIndex)
      $afterHost = $authority.Substring($scpColonIndex)
    }

    # The user info is removed only when unambiguous. Otherwise, the '@' is kept and the url is not trusted.
    $atIndex = $hostPart.IndexOf('@')
    if (($atIndex -ge 0) -and ($atIndex -eq $hostPart.LastIndexOf('@'))) {
      $hostPart = $hostPart.Substring($atIndex + 1)
    }
    $authority = $hostPart + $afterHost

    # 'host:owner/repo' notation. The owner must be kept. A port number is part of the host.
    $colonIndex = $authority.IndexOf(':')
    if (($colonIndex -ge 0) -and ($authority.Substring($colonIndex + 1) -notmatch '^[0-9]+$')) {
      $path = '/' + $authority.Substring($colonIndex + 1) + $path
      if ($path.StartsWith('//')) {
        $path = $path.Substring(1)
      }
      $authority = $authority.Substring(0, $colonIndex)
    }
    return $authority.ToLowerInvariant() + $path
  }

  # Matches on whole path segments
  static [bool] IsTrustedBy([string]$gitUrl, [string]$trustedEntry) {
    $u = [TrustedUrl]::Normalize($gitUrl).TrimEnd('/')
    $entry = [TrustedUrl]::Normalize($trustedEntry).TrimEnd('/')
    if ($entry -eq '') {
      return $false
    }
    # Such urls can be resolved by Git to another location than the one they start with
    if ($u.Contains('%') -or $u.Contains('\') -or $u.Contains('//') -or $u.Contains('@') -or ($u -match '[\s\p{Cc}]')) {
      return $false
    }
    if ("/$u/".Contains('/../') -or "/$u/".Contains('/./')) {
      return $false
    }
    if (($u -replace '\.git$', '') -ceq ($entry -replace '\.git$', '')) {
      return $true
    }
    return (-not $entry.EndsWith('.git')) -and $u.StartsWith("$entry/", [System.StringComparison]::Ordinal)
  }

  # Exits if the url is not trusted
  static [void] Check([string]$gitUrl, [string]$globalPropFile) {
    $isGit = [BaseDirResolver]::IsGitRemote($gitUrl)
    if ( -not $isGit) {
      return
    }
    $domain = [TrustedUrl]::Normalize($gitUrl)
    if ([TrustedUrl]::IsTrustedBy($gitUrl, "github.com/jeka-dev/")) {
      return
    }
    $propName = "jeka.app.url.trusted"
    $trustedUrlProp = [Props]::GetValueFromFile($globalPropFile, $propName);
    $trustedEnVar = $env:JEKA_APP_URL_TRUSTED
    if ( -not [string]::IsNullOrEmpty($trustedEnVar)) {
      $trustedUrlProp = $trustedEnVar
    }
    $trustedUrls = $trustedUrlProp.Trim() -split '\s+'
    $found = $false
    foreach ($prefix in $trustedUrls) {
      if ([string]::IsNullOrWhiteSpace($prefix)) {
        continue
      }
      if ([TrustedUrl]::IsTrustedBy($gitUrl, $prefix)) {
        $found = $true
        break
      }
    }
    if ($found) {   # the url is part of the trusted domains
      return
    }
    Write-Host
    $response = Read-Host "Domain '$domain' is not trusted. Add to trusted? [N/y]"

    if ($response -match '^[Yy]') {
      [Props]::addOrAppendProperty($globalPropFile, $propName, $domain)
    } else {
      Write-Host "Execution aborted: '$domain' is not trusted."
      exit 1
    }
  }
}

class ProgramExecutor {
  [string]$folder
  [array]$cmdLineArgs   # only args passed after -p
  [string]$url          # to check if url is trusted
  [string]$globalPropFile

  ProgramExecutor([string]$folder, [array]$cmdLineArgs, [string]$url, [string]$globalPropFile) {
    $this.folder = $folder
    $this.cmdLineArgs = $cmdLineArgs
    $this.url = $url
    $this.globalPropFile = $globalPropFile
  }

  Exec([string]$javaCmd, [string]$progFile) {
    if ($progFile.EndsWith('.exe')) {
      & "$progFile" $this.cmdLineArgs
    } else {
      & "$javaCmd" -jar "$progFile" $this.cmdLineArgs
    }
  }

  [string] FindProg() {
    $dir = $this.folder
    if (-not (Test-Path $dir)) {
      return $null
    }
    $exeFile = $this.findFile(".exe")
    if ($exeFile -ne '') {
      return $exeFile
    }
    return $this.findFile(".jar")
  }

  hidden [string] findFile([string]$extension) {
    # Sources and javadoc jars, created when publishing, are not runnable, nor are the jars left
    # by maven-shade-plugin (original-*.jar) and Spring Boot Gradle plugin (*-plain.jar)
    $files = Get-ChildItem -Path $this.folder -Filter "*$extension" |
        Where-Object { $_.Name -notlike "*-sources.jar" -and $_.Name -notlike "*-javadoc.jar" `
            -and $_.Name -notlike "*-plain.jar" -and $_.Name -notlike "original-*.jar" }
    if ($files) {
      $firstFile = $files | Select-Object -First 1
      return $firstFile.FullName
    }
    return $null
  }
}

# A jar left by 'project: pack' may have no Main-Class
function IsRunnableJar([string]$jarFile) {
  Add-Type -AssemblyName System.IO.Compression.FileSystem
  $zip = [System.IO.Compression.ZipFile]::OpenRead($jarFile)
  try {
    $entry = $zip.GetEntry("META-INF/MANIFEST.MF")
    if ($null -eq $entry) {
      return $false
    }
    $reader = New-Object System.IO.StreamReader($entry.Open())
    try {
      return $reader.ReadToEnd() -match '(?im)^Main-Class:'
    } finally {
      $reader.Dispose()
    }
  } finally {
    $zip.Dispose()
  }
}

# Both encodings: Java takes the one of the input for its output
function Set-ConsoleEncoding([System.Text.Encoding]$encoding) {
  try { [Console]::OutputEncoding = $encoding } catch { }
  try { [Console]::InputEncoding = $encoding } catch { }
}

# Returns the encoding to put back, or $null if there is no console to change
function Set-Utf8Console {
  if ([Console]::IsOutputRedirected) {
    return $null
  }
  try {
    # Not read from [Console]::OutputEncoding: it ignores a 'chcp' run before in the same session
    $current = [System.Text.Encoding]::GetEncoding([int]((chcp.com) -replace '\D', ''))
  } catch {
    return $null
  }
  Set-ConsoleEncoding (New-Object System.Text.UTF8Encoding $false)
  return $current
}

# Returns the JVM options to start JeKa from its CDS archive, which holds its classes already parsed. If the archive
# doesn't exist yet, the options let JeKa create it, at the end of the first build compiling Java.
# There is one archive per JDK build, next to the JeKa jar: it disappears with the distribution. The projects which compile
# Kotlin have another one, with the classes of their compiler: '<name>+kotlin-<version>.jsa'. JeKa writes this end of the
# name in '.jeka-work/cds-profile'. Any archive is better than none.
# Without a usable archive, JeKa just starts slower.
# The archive is created only if $distribKept: a distribution just downloaded means a new machine, or no cache, so the
# archive would probably be thrown away with it. JEKA_CDS=on creates it anyway. JEKA_CDS=off uses no archive.
# Keep in sync with 'compute_CDS_ARGS' of the jeka bash script
function Get-CdsOpts([string]$javaCmd, [string]$jekaJar, [bool]$distribKept, [string]$baseDir) {
  if (($Env:JEKA_CDS -in @('off', 'false')) -or -not [System.IO.File]::Exists($jekaJar)) {
    return @()
  }

  # Options that conflict with ours, or agents, which change the classes
  if ($Env:JEKA_OPTS -cmatch '-Xshare|SharedArchive|ArchiveClasses|DynamicDump|AOT|-javaagent|-agent') {
    return @()
  }

  # Only HotSpot has this default archive, on top of which ours is created
  $jdkHome = Split-Path (Split-Path $javaCmd)
  $releaseFile = "$jdkHome\release"
  if (-not [System.IO.File]::Exists($releaseFile) -or -not [System.IO.File]::Exists("$jdkHome\bin\server\classes.jsa")) {
    return @()
  }

  $release = @{}
  foreach ($line in [System.IO.File]::ReadAllLines($releaseFile)) {
    $key, $value = $line -split '=', 2
    $release[$key] = "$value".Trim().Trim('"')
  }
  $runtimeVersion = [string]$release['JAVA_RUNTIME_VERSION']
  if ($runtimeVersion -notmatch '^(\d+)') {
    return @()
  }
  $major = [int]$Matches[1]
  $archiveName = "$($release['IMPLEMENTOR'])-$runtimeVersion-$($release['OS_ARCH'])" -replace '[^a-zA-Z0-9._-]', '_'
  $cdsDir = "$(Split-Path $jekaJar)\cds"
  $cdsProfile = ''
  $profileFile = [System.IO.Path]::Combine((Get-Location).Path, $baseDir, '.jeka-work\cds-profile')
  if ([System.IO.File]::Exists($profileFile)) {
    $cdsProfile = [System.IO.File]::ReadAllText($profileFile).Trim()
    if ($cdsProfile -match '[^a-zA-Z0-9._+-]') {
      $cdsProfile = ''
    }
  }
  $archive = "$cdsDir\$archiveName$cdsProfile.jsa"
  $jarTime = [System.IO.File]::GetLastWriteTimeUtc($jekaJar)

  # The time of a missing file is in 1601
  $candidates = @($archive, "$cdsDir\$archiveName.jsa")
  if ([System.IO.Directory]::Exists($cdsDir)) {
    $candidates += [System.IO.Directory]::GetFiles($cdsDir, "$archiveName+*.jsa")
  }
  $usable = $candidates | Where-Object { [System.IO.File]::GetLastWriteTimeUtc($_) -gt $jarTime } | Select-Object -First 1
  $create = ($distribKept -or ($Env:JEKA_CDS -in @('on', 'true'))) -and
      -not ([System.IO.File]::GetLastWriteTimeUtc("$archive.failed") -gt $jarTime)

  # Without profile, nothing tells that a better one is needed
  if ($usable -and (($usable -eq $archive) -or -not $cdsProfile -or -not $create)) {
    $opts = @("-XX:SharedArchiveFile=$usable")
  } elseif (-not $create) {
    return @()
  } else {
    $opts = @("-XX:+RecordDynamicDumpInfo", "-Djeka.internal.cds.archive=$archive")
  }

  # The JVM would warn on the output of JeKa when it can't use the archive, and for each class it can't archive
  $opts += "-Xlog:cds*=off"
  if ($major -ge 25) {
    $opts += "-Xlog:aot*=off"
  }
  return $opts
}

function ExecJekaEngine {
  param(
    [string]$baseDir,
    [string]$cacheDir,
    [Props]$props,
    [string]$javaCmd,
    [array]$cmdLineArgs,
    [Parameter(Mandatory=$false)][bool]$stderr = $false
  )

  $jekaDistrib = [JekaDistrib]::new($props, $cacheDir)
  $jekaJar = $jekaDistrib.GetJar()
  $classpath = $jekaJar
  $cdsOpts = @()
  if ([System.IO.Directory]::Exists("$baseDir\jeka-boot")) {
    $classpath = "$baseDir\jeka-boot\*;$jekaJar"
  } else {
    # The archive only suits a classpath starting with the JeKa jar
    $cdsOpts = @(Get-CdsOpts $javaCmd $jekaJar $jekaDistrib.kept $baseDir)
  }

  # JeKa runs with the C1 compiler only, as most commands are too short for C2 to pay off. The option comes first, so that
  # JEKA_OPTS can override it: the JVM keeps the last value.
  # With C1 only, the JVM reserves 48 MB for the compiled code instead of 240 MB: too little for the compilers of a big project.
  $jekaOpts = @("-XX:TieredStopAtLevel=1", "-XX:ReservedCodeCacheSize=240m")
  if ($Env:JEKA_OPTS) {
    $jekaOpts += [Props]::ParseCommandLine($Env:JEKA_OPTS)
  }
  $baseDirProp = "-Djeka.current.basedir=$baseDir"
  # JeKa writes in UTF-8. The programs run with '-p' don't always: they get the encoding of the console back.
  $consoleEncoding = Set-Utf8Console
  try {
    & "$javaCmd" @cdsOpts @jekaOpts "$baseDirProp" -cp "$classpath" "dev.jeka.core.tool.Main" $cmdLineArgs
  } finally {
    if ($null -ne $consoleEncoding) {
      Set-ConsoleEncoding $consoleEncoding
    }
  }
}

function ReadJvmOptions{
  param(
      [string]$progDir
  )
  $filePath = $progDir + "\run.jvmoptions"
  if (Test-Path $FilePath -PathType Leaf) {
    return Get-Content -Path $FilePath
  } else {
    return @()
  }
}

function ExecProg {
  param(
    [string]$javaCmd,
    [string]$progFile,
    [string]$progDir,
    [array]$cmdLineArgs
  )

  $argLine = $cmdLineArgs -join ' '
  if ($progFile.EndsWith('.exe')) {
    Write-Verbose "Run native program $progFile with args $argLine"
    & "$progFile" $cmdLineArgs
  } else {
    $cmdLineArgs = [CmdLineArgs]::new($cmdLineArgs)
    $sypPropArgs = $cmdLineArgs.FilterInSysProp()
    $sanitizedProgArgs = $cmdLineArgs.FilterOutSysProp()
    [array]$jvmOptions = ReadJvmOptions -progDir $progDir
    Write-Verbose "Run Java program $progFile with args $argLine"

    # Not quoted: PowerShell 7 passes an empty string as an argument, and several properties would become a single one
    & "$javaCmd" $jvmOptions $sypPropArgs -jar "$progFile" $sanitizedProgArgs
  }
}

# When called from PowerShell code, as in a console, PowerShell splits an unquoted argument starting with '-' at its
# first dot, or after its first colon: '-Djeka.java.version=25' is received as '-Djeka' and '.java.version=25'.
# This joins the parts again. PowerShell marks the first part with a '<CommandParameterName>' property. The text of
# the call tells '-cp=lib.jar' from '-r ./dir', where the space is in the command line.
function Join-SplitArgs {
  param(
    [array]$arguments,
    [string]$callText
  )

  $result = @()
  for ($i = 0; $i -lt $arguments.Count; $i++) {
    $arg = $arguments[$i]
    if (($null -ne $arg) -and ($i + 1 -lt $arguments.Count) -and $arg.PSObject.Properties['<CommandParameterName>']) {
      $next = $arguments[$i + 1] -join ','   # PowerShell turns 'a,b' into an array
      $escapedArg = [regex]::Escape($arg)
      if (($next.StartsWith('.') -and ($callText -cmatch "$escapedArg\.")) -or
          ($arg.EndsWith(':') -and ($callText -cmatch "$escapedArg\S"))) {
        $arg = "$arg$next"
        $i++
      }
    }
    $result += $arg
  }
  return ,$result
}

function Main {
  param(
    [array]$arguments
  )

  #$argLine = $arguments -join '|'
  #MessageInfo "Raw arguments |$argLine|"
  $jekaUserHome = Get-JekaUserHome
  $cacheDir = Get-CacheDir($jekaUserHome)
  $globalPropFile = $jekaUserHome + "\global.properties"

  # Get interpolated cmdLine, while ignoring Base dir
  $rawCmdLineArgs = [CmdLineArgs]::new($arguments)
  if ($rawCmdLineArgs.IsQuietFlagPresent()) {
    $global:QuietFlag = $true
  }
  $rawProps = [Props]::new($rawCmdLineArgs, $PWD.Path, $globalPropFile)
  $cmdLineArgs = $rawProps.InterpolatedCmdLine()

  # Resolve basedir and interpolate cmdLine according props declared in base dir
  $remoteArg = $cmdLineArgs.GetRemoteBaseDirArg()
  $updateArg = $cmdLineArgs.IsUpdateFlagPresent()
  $baseDirResolver = [BaseDirResolver]::new($remoteArg, $cacheDir, $updateArg)

  # Must be done before cloning, and whatever is executed : jeka-src code from the repo may run even without '-p' option
  [TrustedUrl]::Check($remoteArg, $globalPropFile)
  $baseDir = $baseDirResolver.GetPath()

  # The base dir may differ from the working dir, as with '-r'
  $jekaOutputDir = Join-Path $baseDir "jeka-output"
  if (($cmdLineArgs.IsCleanFlagPresent()) -and (Test-Path $jekaOutputDir)) {
    Remove-Item $jekaOutputDir -Recurse -Force -ErrorAction SilentlyContinue
  }
  $props = [Props]::new($cmdLineArgs, $baseDir, $globalPropFile)
  $cmdLineArgs = $props.InterpolatedCmdLine()
  $joinedArgs = $cmdLineArgs.args -join " "
  if ($cmdLineArgs.IsVerboseFlagPresent()) {
    $VerbosePreference = 'Continue'
  }
  MessageVerbose "Interpolated cmd line : $joinedArgs"

  # Compute Java command
  $jdks = [Jdks]::new($props, $cacheDir)

  # JeKa needs Java 21+: say it before a JDK is downloaded, instead of a JVM crash
  $theJavaVersion = ($jdks.getDeclaredJavaVersion())
  if (-not [string]::IsNullOrEmpty($theJavaVersion)) {
      $ver = 0
      if ([int]::TryParse($theJavaVersion.Split('.')[0].Split('-')[0], [ref]$ver) -and $ver -lt 21) {
          Exit-Error ("jeka.java.version is set to $theJavaVersion, but JeKa needs Java 21 or higher. " +
                  "Set jeka.java.version=21 (or higher). To compile a project for Java $ver, set @project.javaVersion=$ver.")
      }
  }
  $javaCmd = $jdks.GetJavaCmd()

  # -p option present : try to execute program directly, bypassing jeka engine
  if ($cmdLineArgs.IsProgramFlagPresent()) {
    $progArgs = $cmdLineArgs.GetProgramArgs()  # arguments metionned after '-p'
    $progDir = $baseDir + "\jeka-output"
    $prog = [ProgramExecutor]::new($progDir, $progArgs, $remoteArg, $globalPropFile)
    $progFile = $prog.FindProg()
    $progJdk = [Jdks]::new($props, $cacheDir)
    $progJdk.SetForProg($true)
    $progJavaCmd = $progJdk.GetJavaCmd()
    if ($progFile -ne '') {
      if ($progFile.EndsWith(".jar") -and -not (IsRunnableJar $progFile)) {
        Exit-Error "$progFile has no Main-Class, so it cannot be run with -p. Use 'jeka -c -p ...' to rebuild it as a runnable jar."
      }
      ExecProg -javaCmd $progJavaCmd -progFile $progFile -progDir $progDir -cmdLineArgs $progArgs
      exit $LASTEXITCODE
    }

    # No executable or Jar found : launch a build
    $buildCmd = $props.GetValue("jeka.program.build")
    MessageInfo "jeka.program.build=$buildCmd"
    if (!$buildCmd) {
      $srcDir = $baseDir + "\src"
      if ([System.IO.Directory]::Exists($srcDir)) {
        $buildCmd = "project: pack pack.jarType=FAT pack.detectMainClass=true -Djeka.test.skip=true --stderr"
      } else {
        $buildCmd = "jekasrc: pack -Djeka.test.skip=true --stderr"
      }
    }
    $buildArgs = [Props]::ParseCommandLine($buildCmd)
    $leadingArgs = $cmdLineArgs.GetPriorProgramArgs()
    $effectiveArgs = $leadingArgs + $buildArgs
    MessageInfo "Building with command : $effectiveArgs"
    ExecJekaEngine -baseDir $baseDir -cacheDir $cacheDir -props $props -javaCmd $javaCmd -cmdLineArgs $effectiveArgs
    if ($LASTEXITCODE -ne 0) {
      Exit-Error "Build exited with error code $LASTEXITCODE. Cannot execute program"
    }
    $progFile = $prog.FindProg()
    if ($progFile -eq '') {
      Exit-Error "No program found to be executed in $progDir"
    }
    ExecProg -javaCmd $progJavaCmd -progFile $progFile -progDir $progDir -cmdLineArgs $progArgs
    exit $LASTEXITCODE

  # Execute Jeke engine
  } else {

    ExecJekaEngine -javaCmd $javaCmd -baseDir $baseDir -cacheDir $cacheDir -props $props -cmdLineArgs $cmdLineArgs.args
    exit $LASTEXITCODE
  }

}

$ErrorActionPreference = "Stop"

# No caller when the script is run with 'powershell -File', as jeka.bat does: the arguments are not split
$callStack = @(Get-PSCallStack)
$callText = ""
if (($callStack.Count -gt 1) -and ($null -ne $callStack[1].Position)) {
  $callText = $callStack[1].Position.Text
}
Main -arguments (Join-SplitArgs -arguments $args -callText $callText)